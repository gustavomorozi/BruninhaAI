package ai.bruninha.app.nucleo

import ai.bruninha.app.base.Acesso
import ai.bruninha.app.base.AcessoIa
import ai.bruninha.app.base.Ajustes
import ai.bruninha.app.base.Casa
import ai.bruninha.app.base.Cofre
import ai.bruninha.app.base.Escuta
import ai.bruninha.app.base.Fala
import ai.bruninha.app.base.FalhaIa
import ai.bruninha.app.base.GuardaAjustes
import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.Inteligencia
import ai.bruninha.app.base.Ouvido
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaCasa
import ai.bruninha.app.base.RespostaLocal
import ai.bruninha.app.base.Segredos
import ai.bruninha.app.base.Voz
import ai.bruninha.app.casa.Falas
import ai.bruninha.app.ia.Provedores
import ai.bruninha.app.rede.Enderecos
import ai.bruninha.app.seguranca.FiltroTrancas
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Fase { ESPERA, OUVINDO, PENSANDO, FALANDO }

/** De onde veio a resposta; a tela mostra em letra pequena. */
enum class Origem { PESSOA, CASA, IA, APP }

data class Mensagem(val id: Long, val origem: Origem, val texto: String)

data class EstadoTela(
    val fase: Fase = Fase.ESPERA,
    val nivel: Float = 0f,
    val parcial: String = "",
    val mensagens: List<Mensagem> = emptyList(),
    val aviso: String? = null,
    /** Pedido que espera a tela ser desbloqueada; o painel pede o desbloqueio e o reenvia. */
    val aguardaDesbloqueio: String? = null,
)

/**
 * O caminho de um pedido: trava de portões, o que o celular faz sozinho, casa e só então a conversa por IA. A IA não tem
 * ferramenta nenhuma: ela nunca aciona nada, e pedido da casa nunca chega a ela.
 * Tudo roda na thread principal; a rede fica nos clientes.
 */
class Assistente(
    private val escopo: CoroutineScope,
    private val guarda: GuardaAjustes,
    private val cofre: Cofre,
    private val filtro: FiltroTrancas,
    private val casa: Casa,
    private val ia: Inteligencia,
    private val ouvido: Ouvido,
    private val voz: Voz,
    private val habilidades: List<Habilidade> = emptyList(),
    private val bloqueado: () -> Boolean = { false },
    private val fundo: CoroutineDispatcher = Dispatchers.IO,
    private val agora: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val _estado = MutableStateFlow(EstadoTela())
    val estado: StateFlow<EstadoTela> = _estado
    private var tarefa: Job? = null
    private var ultimoAviso: Job? = null
    private var proximo = 0L
    private var casaFora: Pair<Acesso, Long>? = null
    private val conversa = ArrayDeque<Fala>()
    private var numeroDaConversa = 0
    private var conversaBloqueada = false
    /** Fez uma pergunta ("Para quando?") e espera a próxima fala. */
    private var esperando: Habilidade? = null
    private var limite: Job? = null

    fun tocarMicrofone() {
        when (_estado.value.fase) {
            Fase.OUVINDO -> ouvido.terminar()
            else -> {
                parar()
                ouvir()
            }
        }
    }

    /** Chamada pelo nome. Com o pedido na mesma frase, responde direto. */
    fun chamar(pedido: String?) {
        if (_estado.value.fase == Fase.OUVINDO || _estado.value.fase == Fase.PENSANDO) return
        if (!pedido.isNullOrBlank()) {
            enviar(pedido, porVoz = true)
        } else {
            parar()
            ouvir()
        }
    }

    /** [seguindo]: continua a conversa sem toque; o silêncio encerra sem aviso. */
    private fun ouvir(seguindo: Boolean = false) {
        if (!ouvido.disponivel()) {
            if (!seguindo) avisar("Este aparelho não tem reconhecimento de voz. Você pode digitar.")
            return
        }
        val a = guarda.ajustes.value
        _estado.update { it.copy(fase = Fase.OUVINDO, parcial = "", nivel = 0f, aviso = null) }
        avisarEscuta(true)
        limite?.cancel()
        limite = if (!seguindo) null else escopo.launch {
            delay(a.seguirS * 1000L)
            if (_estado.value.fase == Fase.OUVINDO && _estado.value.parcial.isBlank()) parar()
        }
        ouvido.ouvir(a.idioma, a.ouvirSemInternet) { e ->
            if (_estado.value.fase != Fase.OUVINDO) return@ouvir
            when (e) {
                is Escuta.Nivel -> _estado.update { it.copy(nivel = e.valor) }
                is Escuta.Parcial -> _estado.update { it.copy(parcial = e.texto) }
                is Escuta.Erro -> {
                    avisarEscuta(false)
                    descansar()
                    if (!seguindo) avisar(e.mensagem)
                }
                is Escuta.Final -> {
                    avisarEscuta(false, e.texto.length)
                    descansar()
                    if (e.texto.isNotBlank()) {
                        enviar(e.texto, porVoz = true)
                    } else if (!seguindo) {
                        avisar("Não ouvi nada. Toque no microfone e fale de novo.")
                    }
                }
            }
        }
    }

    fun enviar(texto: String, porVoz: Boolean = false) {
        val pedido = texto.trim().take(MAXIMO)
        if (pedido.isEmpty()) return
        parar()
        val ultima = _estado.value.mensagens.lastOrNull()?.takeIf { it.origem != Origem.PESSOA }
        // "Qual luz?" ... "a da sala": a resposta volta para quem perguntou.
        val respondeACasa = ultima?.origem == Origem.CASA && ultima.texto.trimEnd().endsWith("?")
        mostrar(Origem.PESSOA, pedido)
        _estado.update { it.copy(fase = Fase.PENSANDO, aviso = null, aguardaDesbloqueio = null) }
        tarefa = escopo.launch {
            val (origem, resposta) = try {
                responder(pedido, ultima?.texto.orEmpty(), respondeACasa, porVoz)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Origem.APP to "Algo deu errado aqui no aplicativo. Tente de novo."
            }
            mostrar(origem, resposta)
            val a = guarda.ajustes.value
            if (a.falarRespostas) {
                _estado.update { it.copy(fase = Fase.FALANDO) }
                if (!voz.falar(resposta, a.idioma, a.voz, a.velocidade)) avisar("Não consegui falar em voz alta. Confira a voz nos ajustes.")
            }
            descansar()
            if (porVoz && a.falarRespostas && a.seguirS > 0 && _estado.value.aguardaDesbloqueio == null) {
                tarefa = null // senão ouvir() e parar() cancelariam a si mesmos
                ouvir(seguindo = true)
            }
        }
    }

    /** Cala, para de ouvir e desiste da resposta. */
    fun parar() {
        val pensando = _estado.value.fase == Fase.PENSANDO
        if (_estado.value.fase == Fase.OUVINDO) avisarEscuta(false)
        tarefa?.cancel()
        tarefa = null
        limite?.cancel()
        ouvido.cancelar()
        voz.calar()
        descansar()
        // No histórico, e não como aviso: o próximo pedido apagaria o aviso.
        if (pensando) mostrar(Origem.APP, PAREI)
    }

    fun limpar() {
        parar()
        esquecer()
        _estado.update { EstadoTela() }
    }

    private fun esquecer() {
        conversa.clear()
        numeroDaConversa++
        esperando = null
        casa.esquecerConversa()
    }

    fun desistirDoDesbloqueio() = _estado.update { it.copy(aguardaDesbloqueio = null) }

    fun fecharAviso() = _estado.update { it.copy(aviso = null) }

    private suspend fun responder(pedido: String, anterior: String, respondeACasa: Boolean, porVoz: Boolean): Pair<Origem, String> {
        val a = guarda.ajustes.value
        val preso = bloqueado()
        if (preso != conversaBloqueada) {
            // Quem pega o celular bloqueado não continua a conversa de quem o desbloqueou.
            conversaBloqueada = preso
            esquecer()
        }
        if (withContext(fundo) { filtro.recusa(pedido, a.nome, anterior) }) return Origem.APP to FiltroTrancas.RECUSA
        if (preso && !a.casaBloqueada) return Origem.APP to desbloqueie(pedido)
        Personalidade.direta(pedido)?.let {
            esperando = null
            return Origem.APP to it
        }
        noCelular(PedidoLocal(pedido, a.nome, a.idioma, porVoz, numeroDaConversa, preso), respondeACasa)?.let { return Origem.APP to it }
        val (acesso, acessoIa) = withContext(fundo) { acessoCasa() to lerAcessoIa(a, a.provedor, a.modelo) }

        if (respondeACasa || Rota.pedeCasa(pedido, a.nome)) {
            acesso ?: return Origem.APP to SEM_CASA
            return Origem.CASA to dizer(casa.pedir(acesso, pedido, a.idioma, a.haAgente))
        }
        if (acesso != null && acessoIa == null) {
            return Origem.CASA to dizer(casa.pedir(acesso, pedido, a.idioma, a.haAgente))
        }
        if (acesso != null && casaFora?.let { (qual, ate) -> qual == acesso && agora() < ate } != true) {
            // Pode ser uma frase que a pessoa criou na casa ("hora do filme").
            when (val r = casa.fraseFixa(acesso, pedido, a.idioma)) {
                // Fora de casa, a conversa não espera a casa a cada fala.
                RespostaCasa.NaoConectou -> casaFora = acesso to agora() + DESCANSO
                RespostaCasa.NaoEntendeu, RespostaCasa.ChaveRecusada -> Unit
                else -> return Origem.CASA to dizer(r)
            }
        }
        acessoIa ?: return Origem.APP to SEM_IA
        return try {
            val recente = (conversa.toList() + Fala(true, pedido))
            val instrucoes = Instrucoes.montar(
                a.nome, a.idioma, estilo = a.personalidade, tom = Personalidade.tom(pedido),
                fatos = if (preso) emptyList() else habilidades.flatMap { it.fatos() },
            )
            val resposta = try {
                ia.conversar(acessoIa, instrucoes, recente)
            } catch (e: FalhaIa) {
                val outro = withContext(fundo) { lerAcessoIa(a, a.reserva, a.reservaModelo) }?.takeIf { it != acessoIa } ?: throw e
                ia.conversar(outro, instrucoes, recente)
            }
            conversa += Fala(true, pedido)
            conversa += Fala(false, resposta)
            while (conversa.size > MEMORIA) conversa.removeFirst()
            Origem.IA to if (Falas.fingeAcao(pedido, resposta)) "${resposta.trimEnd()} $NADA_FEITO" else resposta
        } catch (e: FalhaIa) {
            Origem.APP to e.message.orEmpty()
        }
    }

    /** A habilidade que perguntou responde primeiro; se a fala não for para ela, vale para qualquer uma. */
    private suspend fun noCelular(pedido: PedidoLocal, respondeACasa: Boolean): String? {
        val quem = esperando
        esperando = null
        if (quem == null && respondeACasa) return null
        val ordem = listOfNotNull(quem?.let { it to true }) + habilidades.map { it to false }
        for ((h, continua) in ordem) {
            val r = withContext(fundo) { h.tentar(pedido, continua) } ?: continue
            if (r.precisaDesbloquear) return desbloqueie(pedido.texto)
            if (r.espera) esperando = h
            return r.fala
        }
        return null
    }

    private fun desbloqueie(pedido: String): String {
        _estado.update { it.copy(aguardaDesbloqueio = pedido) }
        return RespostaLocal.DESBLOQUEIE.fala
    }

    private fun avisarEscuta(ouvindo: Boolean, letras: Int = 0) {
        if (!guarda.ajustes.value.avisarCasa) return
        val antes = ultimoAviso
        ultimoAviso = escopo.launch {
            antes?.join() // na ordem: senão a luz ficaria em "ouvindo"
            withContext(fundo) { acessoCasa() }?.let { casa.avisarEscuta(it, ouvindo, letras) }
        }
    }

    /** Lê o cofre: fora da thread principal. */
    fun acessoCasa(): Acesso? {
        val a = guarda.ajustes.value
        val destino = Enderecos.destinoDe(a.haEndereco) ?: return null
        return cofre.ler(Segredos.CASA, destino)?.let { Acesso(a.haEndereco, it) }
    }

    private fun lerAcessoIa(a: Ajustes, provedor: String, modelo: String): AcessoIa? {
        val p = Provedores.de(provedor) ?: return null
        val endereco = p.endereco(a.enderecoIa)
        val destino = Enderecos.destinoDe(endereco) ?: return null
        val chave = cofre.ler(Segredos.ia(p.id), destino)
        if ((chave == null && p.exigeChave) || modelo.isBlank()) return null
        return AcessoIa(p.id, endereco, modelo, chave.orEmpty())
    }

    private fun mostrar(origem: Origem, texto: String) = _estado.update {
        it.copy(mensagens = (it.mensagens + Mensagem(proximo++, origem, texto)).takeLast(100))
    }

    private fun avisar(texto: String) = _estado.update { it.copy(aviso = texto) }

    private fun descansar() = _estado.update { it.copy(fase = Fase.ESPERA, nivel = 0f, parcial = "") }

    companion object {
        const val MAXIMO = 1000
        private const val MEMORIA = 16
        private const val DESCANSO = 180_000L
        const val NADA_FEITO = "Atenção: aqui eu só converso, e nada foi acionado na casa."
        const val PAREI = "Parei de esperar. Se era um pedido da casa, confira se ele já foi feito."
        const val SEM_CASA = "O Home Assistant ainda não está configurado, então nada foi feito. Abra os ajustes, em Casa."
        const val SEM_IA = "Ainda não tenho um provedor de IA para conversar. Abra os ajustes, em Conversa."

        fun dizer(r: RespostaCasa): String = when (r) {
            is RespostaCasa.Respondeu ->
                if (r.confirmado) r.fala else "${r.fala.trimEnd()} Mas a casa não confirmou essa ação; confira."
            RespostaCasa.NaoEntendeu -> "O Home Assistant não entendeu; nada foi feito."
            RespostaCasa.NaoConectou -> "Não consegui falar com o Home Assistant; nada foi feito."
            RespostaCasa.ChaveRecusada -> "O Home Assistant recusou a chave; nada foi feito. Confira nos ajustes, em Casa."
            RespostaCasa.SemConfirmacao -> "Mandei o pedido, mas o Home Assistant não confirmou. Confira antes de repetir."
            RespostaCasa.Bloqueado -> FiltroTrancas.RECUSA
        }
    }
}
