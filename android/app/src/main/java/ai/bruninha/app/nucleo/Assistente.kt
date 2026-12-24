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
import ai.bruninha.app.base.VOZ_DA_CASA
import ai.bruninha.app.base.Voz
import ai.bruninha.app.casa.Falas
import ai.bruninha.app.dados.GuardaConversa
import ai.bruninha.app.ia.Privacidade
import ai.bruninha.app.ia.Provedores
import ai.bruninha.app.rede.Enderecos
import ai.bruninha.app.seguranca.FiltroTrancas
import ai.bruninha.app.seguranca.PassePortao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class Fase { ESPERA, OUVINDO, PENSANDO, FALANDO }

/** De onde veio a resposta; a tela mostra em letra pequena. */
enum class Origem { PESSOA, CASA, IA, APP }

/** [bloqueada]: o pedido foi feito com a tela bloqueada; só essas aparecem sobre ela. */
data class Mensagem(val id: Long, val origem: Origem, val texto: String, val bloqueada: Boolean = false)

data class EstadoTela(
    val fase: Fase = Fase.ESPERA,
    val nivel: Float = 0f,
    val parcial: String = "",
    val mensagens: List<Mensagem> = emptyList(),
    val aviso: String? = null,
    /** Pedido que espera a tela ser desbloqueada; o painel pede o desbloqueio e o reenvia. */
    val aguardaDesbloqueio: String? = null,
    /** Segundos que faltam para falar sem dizer o nome; 0 = sem prazo correndo. */
    val resta: Int = 0,
    /** De quantos segundos [resta] partiu. */
    val prazo: Int = 0,
    /** A última resposta é um erro, enquanto ela o diz: a rede muda de cor. */
    val falhou: Boolean = false,
    /** Um comando acabou de ser cumprido e ninguém espera resposta: a tela da chamada pode se fechar. */
    val cumprido: Boolean = false,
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
    /** Há tela do app na frente? Sem ela, o microfone não reabre sozinho. */
    private val podeSeguir: () -> Boolean = { true },
    private val fundo: CoroutineDispatcher = Dispatchers.IO,
    private val agora: () -> Long = { System.nanoTime() / 1_000_000 },
    private val caminho: Caminho = Caminho(),
    /** null = a conversa some ao fechar. */
    private val historico: GuardaConversa? = null,
    /** Trechos das notas da pessoa que têm a ver com o pedido, já marcados como não confiáveis. */
    private val notas: suspend (String) -> String = { "" },
) {
    private val antigas = historico?.carregar().orEmpty()
    private val _estado = MutableStateFlow(EstadoTela(mensagens = antigas))
    val estado: StateFlow<EstadoTela> = _estado
    private var tarefa: Job? = null
    private var ultimoAviso: Job? = null
    private var proximo = antigas.size.toLong()
    private var casaFora: Pair<Acesso, Long>? = null
    private val conversa = ArrayDeque<Fala>()
    private var numeroDaConversa = 0
    private var conversaBloqueada = false
    /** Fez uma pergunta ("Para quando?") e espera a próxima fala. */
    private var esperando: Habilidade? = null
    private var limite: Job? = null
    /** Vezes seguidas que o microfone reabriu sem ninguém tocar nem chamar: uma TV ligada não conversa para sempre. */
    private var voltas = 0
    /** O que já foi dito à casa enquanto ela só pergunta de volta. */
    private var ditoACasa = ""
    /** A última resposta da casa foi conversa: a próxima fala volta a passar pelas funções do celular. */
    private var soConversaNaCasa = false
    /** Ordem que parou no meio ("liga o..."), à espera do resto. */
    private var metade = ""
    private var jaRepetiu = false
    private var falha = false
    /** A casa confirmou, ou uma função do celular atendeu: só isso vale como comando cumprido. */
    private var feito = false
    private val passe = PassePortao(agora)
    /** O pedido que espera o desbloqueio e até quando ele vale. */
    private var preso: Pedido? = null

    private class Pedido(val texto: String, val porVoz: Boolean, val ate: Long)

    fun tocarMicrofone() {
        when (_estado.value.fase) {
            Fase.OUVINDO -> ouvido.terminar()
            else -> {
                voltas = 0
                parar()
                ouvir(segundos = Conversa.CHAMADA_S)
            }
        }
    }

    /** Chamada pelo nome. Com o pedido na mesma frase, responde direto. */
    fun chamar(pedido: String?) {
        if (_estado.value.fase == Fase.OUVINDO || _estado.value.fase == Fase.PENSANDO) return
        voltas = 0
        val nome = guarda.ajustes.value.nome
        if (!pedido.isNullOrBlank()) {
            when {
                Conversa.mandaCalar(pedido, nome) -> parar()
                // O reconhecedor do nome é pequeno: palavra-chave errada contaria como tentativa.
                guarda.ajustes.value.portaoComSenha && PassePortao.cita(pedido) && PassePortao.completa(pedido, nome) == null -> {
                    parar()
                    ouvir(segundos = Conversa.CHAMADA_S)
                }
                Conversa.pelaMetade(pedido, nome) -> {
                    parar()
                    esperarResto(pedido)
                }
                else -> enviar(pedido, porVoz = true)
            }
        } else {
            parar()
            ouvir(segundos = Conversa.CHAMADA_S)
        }
    }

    private fun esperarResto(comeco: String) {
        metade = comeco
        ouvir(seguindo = true, segundos = Conversa.RESTO_S)
        _estado.update { it.copy(parcial = semSegredo(comeco)) }
    }

    /**
     * [seguindo]: continua a conversa sem toque, e o silêncio encerra sem aviso.
     * Se o reconhecimento desistir antes dos [segundos], abre de novo.
     */
    private fun ouvir(seguindo: Boolean = false, segundos: Int) {
        if (!ouvido.disponivel()) {
            if (!seguindo) avisar("Este aparelho não tem reconhecimento de voz. Você pode digitar.")
            return
        }
        val a = guarda.ajustes.value
        _estado.update { it.copy(fase = Fase.OUVINDO, parcial = "", nivel = 0f, aviso = null) }
        avisarEscuta(true)
        limite?.cancel()
        limite = escopo.launch {
            for (s in segundos downTo 1) {
                _estado.update { it.copy(resta = s, prazo = segundos) }
                delay(1000)
            }
            if (_estado.value.fase == Fase.OUVINDO) acabouOPrazo(seguindo)
        }
        abrirOuvido(a, seguindo)
    }

    /** Ninguém completou a ordem: vai como estava. */
    private fun acabouOPrazo(seguindo: Boolean) {
        val m = metade
        if (m.isNotEmpty()) return enviar(m, porVoz = true)
        parar()
        if (!seguindo) avisar(NAO_OUVI)
    }

    private fun comecouAFalar() {
        limite?.cancel() // só o silêncio encerra; quem está falando termina
        _estado.update { it.copy(resta = 0) }
    }

    private fun abrirOuvido(a: Ajustes, seguindo: Boolean) {
        ouvido.ouvir(a.idioma, a.ouvirSemInternet) { e ->
            if (_estado.value.fase != Fase.OUVINDO) return@ouvir
            when (e) {
                is Escuta.Nivel -> _estado.update { it.copy(nivel = e.valor) }
                Escuta.Comecou -> comecouAFalar()
                is Escuta.Parcial -> {
                    comecouAFalar()
                    _estado.update { it.copy(parcial = semSegredo("$metade ${e.texto}".trim())) }
                }
                is Escuta.Erro -> {
                    avisarEscuta(false)
                    descansar()
                    if (!seguindo) avisar(e.mensagem)
                }
                is Escuta.Final -> ouviu(e.texto, a, seguindo)
            }
        }
    }

    private fun ouviu(texto: String, a: Ajustes, seguindo: Boolean) {
        if (texto.isBlank() && limite?.isActive == true) {
            abrirOuvido(a, seguindo) // o reconhecimento do Android desiste antes do prazo
            return
        }
        limite?.cancel()
        avisarEscuta(false, texto.length)
        val antes = metade
        metade = ""
        descansar()
        val fala = "$antes $texto".trim()
        when {
            fala.isEmpty() -> if (!seguindo) avisar(NAO_OUVI)
            // Com uma pergunta em aberto, "cancela" é resposta para quem perguntou.
            esperando == null && Conversa.mandaCalar(fala, a.nome) -> Unit
            antes.isEmpty() && esperando == null && Conversa.pelaMetade(fala, a.nome) -> esperarResto(fala)
            else -> enviar(fala, porVoz = true)
        }
    }

    fun enviar(texto: String, porVoz: Boolean = false) {
        val pedido = texto.trim().take(MAXIMO)
        if (pedido.isEmpty()) return
        parar()
        if (!porVoz) voltas = 0
        val travada = bloqueado()
        // Uma pergunta de antes de o app fechar não captura este pedido.
        val ultima = _estado.value.mensagens.lastOrNull()?.takeIf { it.origem != Origem.PESSOA && it.id >= antigas.size }
        // "Qual luz?" ... "a da sala": a resposta volta para quem perguntou.
        val respondeACasa = ultima?.origem == Origem.CASA && ultima.texto.trimEnd().endsWith("?")
        mostrar(Origem.PESSOA, semSegredo(pedido), travada)
        _estado.update { it.copy(fase = Fase.PENSANDO, aviso = null) }
        val turno = caminho.comecar(porVoz, if (guarda.ajustes.value.ouvirPelaCasa) "Casa" else "Android")
        falha = false
        feito = false
        tarefa = escopo.launch {
            val (origem, resposta) = try {
                responder(pedido, ultima?.texto.orEmpty(), respondeACasa, porVoz, travada)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                falha = true
                Origem.APP to "Algo deu errado aqui no aplicativo. Tente de novo."
            }
            mostrar(origem, resposta, travada)
            val a = guarda.ajustes.value
            var falou = false
            val completo = feito && !falha && esperando == null && preso == null && Falas.comandoCumprido(pedido, resposta)
            val qualVoz = if (completo && a.confirmaRapida && a.voz.startsWith(VOZ_DA_CASA)) "" else a.voz
            // Bloqueou enquanto eu pensava: da resposta só sai em voz alta o que a casa fez.
            if (a.falarRespostas && (travada || origem == Origem.CASA || !bloqueado())) {
                _estado.update { it.copy(fase = Fase.FALANDO, falhou = falha) }
                // A rede acompanha a voz dela, como no PC.
                val medidor = launch {
                    while (isActive) {
                        voz.nivel.let { n -> if (n != _estado.value.nivel) _estado.update { it.copy(nivel = n) } }
                        delay(50)
                    }
                }
                falou = caminho.etapa(TipoEtapa.FALA, "Voz", { ok: Boolean -> if (ok) Resultado.OK else Resultado.ERRO }) {
                    voz.falar(resposta, if (origem == Origem.IA) a.idiomaResposta.ifEmpty { a.idioma } else a.idioma, qualVoz, a.velocidade)
                }
                medidor.cancel()
                if (!falou) avisar("Não consegui falar em voz alta. Confira a voz nos ajustes.")
            }
            caminho.fim(turno)
            val cumprido = a.fecharRapido && completo && (falou || !a.falarRespostas)
            descansar(cumprido)
            val segundos = prazoParaResponder(resposta, a)
            val basta = voltas >= if (esperando != null) VOLTAS_MONTANDO else VOLTAS
            val liberada = a.casaBloqueada || !bloqueado()
            if (!cumprido && porVoz && falou && segundos > 0 && !basta && liberada && preso == null && podeSeguir()) {
                voltas++
                tarefa = null // senão ouvir() e parar() cancelariam a si mesmos
                ouvir(seguindo = true, segundos = segundos)
            } else if (cumprido) {
                // Só um sinal: a tela aberta mais tarde não pode se fechar por causa dele.
                delay(2 * Conversa.CUMPRIDO_MS)
                _estado.update { it.copy(cumprido = false) }
            }
        }
    }

    /** Por quantos segundos a próxima fala vale sem o nome. Quem ouviu uma pergunta ganha mais tempo. */
    private fun prazoParaResponder(resposta: String, a: Ajustes): Int {
        val repetir = Conversa.pedeRepetir(resposta) && !jaRepetiu // uma vez só: com barulho, pediria para sempre
        jaRepetiu = Conversa.pedeRepetir(resposta)
        return when {
            resposta == Conversa.PODE_FALAR -> Conversa.ESCUTA_S
            a.respostaS > 0 && esperando != null -> maxOf(a.respostaS, Conversa.MONTANDO_S)
            Conversa.terminaEmPergunta(resposta) || repetir -> maxOf(a.respostaS, a.seguirS)
            else -> a.seguirS
        }
    }

    /** Cala, para de ouvir e desiste da resposta. */
    fun parar() {
        val pensando = _estado.value.fase == Fase.PENSANDO
        if (_estado.value.fase == Fase.OUVINDO) avisarEscuta(false)
        tarefa?.cancel()
        tarefa = null
        limite?.cancel()
        metade = ""
        ouvido.cancelar()
        voz.calar()
        caminho.parar()
        desistirDoDesbloqueio()
        descansar()
        // No histórico, e não como aviso: o próximo pedido apagaria o aviso.
        if (pensando) mostrar(Origem.APP, PAREI)
    }

    fun limpar() {
        parar()
        esquecer()
        historico?.apagar()
        _estado.update { EstadoTela() }
    }

    private fun esquecer() {
        conversa.clear()
        numeroDaConversa++
        esperando = null
        ditoACasa = ""
        soConversaNaCasa = false
        casa.esquecerConversa()
    }

    fun desistirDoDesbloqueio() {
        preso = null
        _estado.update { it.copy(aguardaDesbloqueio = null) }
    }

    /** A tela abriu: faz, uma única vez, o pedido que esperava por isso. false = não havia, ou já passou da hora. */
    fun desbloqueou(): Boolean {
        val p = preso
        desistirDoDesbloqueio()
        if (p == null || agora() > p.ate) return false
        enviar(p.texto, p.porVoz)
        return true
    }

    fun fecharAviso() = _estado.update { it.copy(aviso = null) }

    private suspend fun responder(pedido: String, anterior: String, perguntaDaCasa: Boolean, porVoz: Boolean, travada: Boolean): Pair<Origem, String> {
        val a = guarda.ajustes.value
        if (travada != conversaBloqueada) {
            // Quem pega o celular bloqueado não continua a conversa de quem o desbloqueou.
            conversaBloqueada = travada
            esquecer()
        }
        val antes = if (perguntaDaCasa) ditoACasa else ""
        val respondeACasa = perguntaDaCasa && !soConversaNaCasa
        ditoACasa = ""
        soConversaNaCasa = false
        if (a.portaoComSenha) {
            if (PassePortao.pede(pedido)) return Origem.APP to abrirPortao(pedido, a, travada)
            if (soAPalavra(pedido, anterior)) return Origem.APP to PassePortao.INTEIRA
        }
        // A ordem partida ("abre o..." "Qual?" "o da esquerda") vale pela frase inteira.
        val partida = antes.isNotEmpty() && withContext(fundo) { filtro.recusa("$antes $pedido", a.nome, "") }
        if (partida || withContext(fundo) { filtro.recusa(pedido, a.nome, anterior) }) {
            return caminho.etapa(TipoEtapa.TRAVA, "Trava de portões") { Origem.APP to FiltroTrancas.RECUSA }
        }
        if (travada && !a.casaBloqueada) return Origem.APP to desbloqueie(pedido, porVoz)
        Personalidade.direta(pedido)?.let {
            esperando = null
            return Origem.APP to it
        }
        if (Conversa.querNova(pedido, a.nome)) {
            esquecer()
            return Origem.APP to Conversa.NOVA
        }
        if (porVoz && esperando == null && Conversa.pedeEscuta(pedido, a.nome)) return Origem.APP to Conversa.PODE_FALAR
        noCelular(PedidoLocal(pedido, a.nome, a.idioma, porVoz, numeroDaConversa, travada), respondeACasa)?.let { return Origem.APP to it }
        val (acesso, acessoIa) = withContext(fundo) { acessoCasa() to lerAcessoIa(a, a.provedor, a.modelo) }

        if (respondeACasa || Rota.pedeCasa(pedido, a.nome)) {
            acesso ?: return Origem.APP to SEM_CASA
            return pedirACasa(acesso, pedido, antes, a)
        }
        if (acesso != null && acessoIa == null && !a.conversaPelaCasa) return pedirACasa(acesso, pedido, antes, a)
        val casaResponde = acesso != null && casaFora?.let { (qual, ate) -> qual == acesso && agora() < ate } != true
        if (a.conversaPelaCasa && acesso != null && casaResponde) {
            val r = naCasa(acesso, pedido, antes, a)
            // A IA daqui não aciona nada: passar a conversa para ela não repete o que a casa possa ter feito.
            if (r is RespostaCasa.Respondeu || r == RespostaCasa.Bloqueado || acessoIa == null) {
                soConversaNaCasa = true
                return Origem.CASA to dizer(r)
            }
            if (r == RespostaCasa.NaoConectou) casaFora = acesso to agora() + DESCANSO
        } else if (acesso != null && casaResponde) {
            // Pode ser uma frase que a pessoa criou na casa ("hora do filme").
            when (val r = caminho.etapa(TipoEtapa.CASA, "Frases da casa", ::daCasa) { casa.fraseFixa(acesso, pedido, a.idioma) }) {
                // Fora de casa, a conversa não espera a casa a cada fala.
                RespostaCasa.NaoConectou -> casaFora = acesso to agora() + DESCANSO
                RespostaCasa.NaoEntendeu, RespostaCasa.ChaveRecusada -> Unit
                else -> {
                    feito = r is RespostaCasa.Respondeu && r.confirmado
                    return Origem.CASA to dizer(r)
                }
            }
        }
        acessoIa ?: return Origem.APP to SEM_IA
        return try {
            falha = false // a casa pode ter falhado antes
            val recente = (conversa.toList() + Fala(true, pedido))
            val instrucoes = Instrucoes.montar(
                a.nome, a.idiomaResposta.ifEmpty { a.idioma }, estilo = a.personalidade, tom = Personalidade.tom(pedido),
                fatos = if (travada) emptyList() else habilidades.flatMap { it.fatos() },
            ) + if (travada) "" else notas(pedido)
            val resposta = try {
                caminho.etapa(TipoEtapa.MODELO, acessoIa.modelo) { ia.conversar(acessoIa, instrucoes, recente) }
            } catch (e: FalhaIa) {
                val outro = withContext(fundo) { lerAcessoIa(a, a.reserva, a.reservaModelo) }?.takeIf { it != acessoIa } ?: throw e
                caminho.etapa(TipoEtapa.MODELO, outro.modelo) { ia.conversar(outro, instrucoes, recente) }
            }
            conversa += Fala(true, pedido)
            conversa += Fala(false, resposta)
            while (conversa.size > MEMORIA) conversa.removeFirst()
            Origem.IA to if (Falas.fingeAcao(pedido, resposta)) "${resposta.trimEnd()} $NADA_FEITO" else resposta
        } catch (e: FalhaIa) {
            falha = true
            Origem.APP to e.message.orEmpty()
        }
    }

    /** Com a opção ligada, a palavra-chave pode estar em qualquer frase do portão: nenhuma vai para a tela nem para o histórico. */
    private fun semSegredo(texto: String) = when {
        !guarda.ajustes.value.portaoComSenha -> texto
        PassePortao.cita(texto) || soAPalavra(texto, _estado.value.mensagens.lastOrNull()?.texto.orEmpty()) -> PassePortao.RESUMO
        else -> texto
    }

    /** Logo depois de "diga tudo de uma vez", uma fala curta pode ser só a palavra-chave: não vai a ninguém. */
    private fun soAPalavra(texto: String, anterior: String) = anterior == PassePortao.COMO && texto.trim().split(' ').size <= 6

    /** Nada daqui vira conversa: um "sim" ou um número dito depois não continua o pedido. */
    private suspend fun abrirPortao(pedido: String, a: Ajustes, travada: Boolean): String {
        esquecer()
        filtro.casaFalouDeTranca()
        val frase = PassePortao.completa(pedido, a.nome) ?: return PassePortao.COMO
        if (travada) return PassePortao.DESBLOQUEIE
        if (passe.preso()) return PassePortao.PRESO
        val acesso = withContext(fundo) { acessoCasa() } ?: return SEM_CASA
        return when (val r = caminho.etapa(TipoEtapa.CASA, "Frases da casa", ::daCasa) { casa.portao(acesso, frase, a.idioma) }) {
            is RespostaCasa.Respondeu -> {
                passe.acertou()
                feito = r.confirmado
                if (r.fala.isEmpty() || PassePortao.revela(r.fala, frase)) PassePortao.MANDEI else dizer(r)
            }
            RespostaCasa.NaoEntendeu -> {
                passe.errou()
                PassePortao.ERRADA
            }
            RespostaCasa.SemConfirmacao -> PassePortao.SEM_CERTEZA
            else -> dizer(r)
        }
    }

    /** A habilidade que perguntou responde primeiro; se a fala não for para ela, vale para qualquer uma. */
    private suspend fun noCelular(pedido: PedidoLocal, respondeACasa: Boolean): String? {
        val quem = esperando
        esperando = null
        if (quem == null && respondeACasa) return null
        val ordem = listOfNotNull(quem?.let { it to true }) + habilidades.map { it to false }
        return caminho.etapa(TipoEtapa.CELULAR, "Funções do celular", { r: String? -> if (r == null) Resultado.PASSOU else Resultado.OK }) {
            tentarCada(ordem, pedido)
        }
    }

    private suspend fun tentarCada(ordem: List<Pair<Habilidade, Boolean>>, pedido: PedidoLocal): String? {
        for ((h, continua) in ordem) {
            val r = withContext(fundo) { h.tentar(pedido, continua) } ?: continue
            if (r.precisaDesbloquear) return desbloqueie(pedido.texto, pedido.porVoz)
            if (r.espera) esperando = h
            feito = !r.espera
            return r.fala
        }
        return null
    }

    private suspend fun pedirACasa(acesso: Acesso, pedido: String, antes: String, a: Ajustes): Pair<Origem, String> =
        Origem.CASA to dizer(naCasa(acesso, pedido, antes, a))

    private suspend fun naCasa(acesso: Acesso, pedido: String, antes: String, a: Ajustes): RespostaCasa {
        val r = caminho.etapa(TipoEtapa.CASA, a.haAgente.ifEmpty { "Assistente da casa" }, ::daCasa) {
            casa.pedir(acesso, pedido, a.idioma, a.haAgente)
        }
        feito = r is RespostaCasa.Respondeu && r.confirmado
        falha = r == RespostaCasa.NaoConectou || r == RespostaCasa.ChaveRecusada
        ditoACasa = "$antes $pedido".trim().takeLast(MAXIMO)
        return r
    }

    private fun desbloqueie(pedido: String, porVoz: Boolean): String {
        preso = Pedido(pedido, porVoz, agora() + VALE_DESBLOQUEIO)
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

    /**
     * Um trabalho avulso para a IA, fora da conversa. [pessoal]: dado da pessoa, que só vai a serviço grátis se ela
     * deixar. @throws FalhaIa
     */
    suspend fun pensar(instrucoes: String, texto: String, pessoal: Boolean = false): String {
        val a = guarda.ajustes.value
        val acesso = withContext(fundo) { lerAcessoIa(a, a.provedor, a.modelo) } ?: throw FalhaIa(SEM_IA)
        val local = acesso.endereco.toHttpUrlOrNull()?.host?.let(Enderecos::hostLocal) == true
        if (pessoal && !Privacidade.podeEnviarPrivado(Privacidade.destino(acesso.provedor, acesso.modelo, local), a.privadoGratis)) {
            throw FalhaIa("Não mandei: é um dado seu, e o modelo de IA é grátis. Para permitir, abra os ajustes, em Conversa.")
        }
        return caminho.etapa(TipoEtapa.MODELO, acesso.modelo) { ia.conversar(acesso, instrucoes, listOf(Fala(true, texto))) }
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

    private fun mostrar(origem: Origem, texto: String, travada: Boolean = bloqueado()) {
        val m = Mensagem(proximo++, origem, texto, travada)
        _estado.update { it.copy(mensagens = (it.mensagens + m).takeLast(500)) }
        historico?.registrar(m)
    }

    private fun daCasa(r: RespostaCasa) = when (r) {
        is RespostaCasa.Respondeu -> Resultado.OK
        RespostaCasa.NaoEntendeu -> Resultado.PASSOU
        else -> Resultado.ERRO
    }

    private fun avisar(texto: String) = _estado.update { it.copy(aviso = texto) }

    private fun descansar(cumprido: Boolean = false) =
        _estado.update { it.copy(fase = Fase.ESPERA, nivel = 0f, parcial = "", resta = 0, falhou = false, cumprido = cumprido) }

    companion object {
        const val MAXIMO = 1000
        private const val MEMORIA = 16
        private const val DESCANSO = 180_000L
        private const val VALE_DESBLOQUEIO = 60_000L
        private const val VOLTAS = 5
        private const val VOLTAS_MONTANDO = 30
        const val NADA_FEITO = "Atenção: aqui eu só converso, e nada foi acionado na casa."
        private const val NAO_OUVI = "Não ouvi nada. Toque no microfone e fale de novo."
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
