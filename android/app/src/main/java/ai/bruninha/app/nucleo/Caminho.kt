package ai.bruninha.app.nucleo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/*
 * O caminho do último pedido, para o desenho da tela (caminho.py do PC): quem tentou, quem resolveu e em quanto tempo.
 * Só nomes fixos, tempos e resultado. Nunca o que foi dito nem o que foi respondido.
 */

enum class TipoEtapa(val nome: String) {
    VOZ("Sua voz virou texto"), TEXTO("Entrada"), CASA("Casa"), MODELO("Modelo"), CELULAR("Celular"),
    FALA("Texto para voz"), REGRA("Resposta direta"), TRAVA("Segurança"),
}

/** PASSOU = não era com ele, o pedido seguiu adiante. */
enum class Resultado { AGORA, OK, PASSOU, ERRO }

/** [nome]: quem fez (motor, agente, modelo). [inicio] é do relógio do [Caminho]. */
data class Etapa(val tipo: TipoEtapa, val nome: String, val resultado: Resultado, val ms: Long, val inicio: Long)

/** [terminou]: quando acabou, no mesmo relógio; a tela apaga o desenho depois de um silêncio. */
data class Trajeto(val id: Int = 0, val andando: Boolean = false, val etapas: List<Etapa> = emptyList(), val terminou: Long = 0)

class Caminho(private val relogio: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val _estado = MutableStateFlow(Trajeto())
    val estado: StateFlow<Trajeto> = _estado

    /** Uma etapa aberta: de qual pedido e em que posição. */
    class Marca internal constructor(internal val turno: Int, internal val posicao: Int)

    fun agora(): Long = relogio()

    /** Um pedido novo. [quem]: o reconhecedor de voz. [msOuvindo]: quanto durou a escuta. Devolve o número para [fim]. */
    fun comecar(porVoz: Boolean, quem: String = "", msOuvindo: Long = 0): Int {
        val t = relogio()
        val entrada = if (porVoz) {
            Etapa(TipoEtapa.VOZ, curto(quem.ifBlank { "Voz" }), Resultado.OK, msOuvindo.coerceAtLeast(0), t)
        } else {
            Etapa(TipoEtapa.TEXTO, "Texto digitado", Resultado.OK, 0, t)
        }
        _estado.update { Trajeto(it.id + 1, true, listOf(entrada)) }
        return _estado.value.id
    }

    /** null = não há pedido andando, ou já são etapas demais. */
    fun abrir(tipo: TipoEtapa, nome: String): Marca? {
        val antes = _estado.value
        if (!antes.andando || antes.etapas.size >= MAXIMO) return null
        _estado.update { it.copy(etapas = it.etapas + Etapa(tipo, curto(nome), Resultado.AGORA, 0, relogio())) }
        return Marca(antes.id, antes.etapas.size)
    }

    /** A primeira resposta vale; etapa de um pedido antigo não mexe no novo. */
    fun fechar(marca: Marca?, resultado: Resultado = Resultado.OK, nome: String = "") {
        marca ?: return
        _estado.update { t ->
            val e = t.etapas.getOrNull(marca.posicao)
            if (t.id != marca.turno || e == null || e.resultado != Resultado.AGORA) return@update t
            val nova = e.copy(nome = if (nome.isBlank()) e.nome else curto(nome), resultado = resultado, ms = relogio() - e.inicio)
            t.copy(etapas = t.etapas.toMutableList().also { it[marca.posicao] = nova })
        }
    }

    /** Envolve um passo do pedido. Erro (ou desistência) marca ERRO e segue subindo. [como] lê o resultado. */
    inline fun <T> etapa(tipo: TipoEtapa, nome: String, como: (T) -> Resultado = { Resultado.OK }, bloco: () -> T): T {
        val marca = abrir(tipo, nome)
        var certo = false
        try {
            val r = bloco()
            fechar(marca, como(r))
            certo = true
            return r
        } finally {
            if (!certo) fechar(marca, Resultado.ERRO)
        }
    }

    /** Fecha o pedido; um mais novo que já começou não é mexido. */
    fun fim(turno: Int) = _estado.update { t ->
        if (t.id != turno || !t.andando) return@update t
        val agora = relogio()
        var etapas = t.etapas.map { if (it.resultado == Resultado.AGORA) it.copy(resultado = Resultado.OK, ms = agora - it.inicio) else it }
        if (etapas.size == 1) etapas = etapas + Etapa(TipoEtapa.REGRA, "Resposta pronta", Resultado.OK, 0, agora)
        t.copy(andando = false, etapas = etapas, terminou = agora)
    }

    /** Fecha o que estiver andando: "Parar" ou um pedido interrompido. */
    fun parar() = fim(_estado.value.id)

    fun limpar() = _estado.update { Trajeto(it.id + 1) }

    private fun curto(nome: String) = nome.substringAfterLast('/').take(60)

    companion object {
        const val MAXIMO = 8
        /** Silêncio que encerra a interação: o desenho volta ao começo. */
        const val SILENCIO_MS = 30_000L

        fun tempo(ms: Long): String = if (ms < 1000) "$ms ms" else "${ms / 1000},${ms % 1000 / 100} s"
    }
}

/** Um pedido e a resposta dele, para o painel Agora. */
data class Acao(val pedido: String, val resposta: String, val origem: Origem?)

/** Da mais nova para a mais antiga. Pedido sem resposta ainda fica com [Acao.origem] nula. */
fun ultimasAcoes(mensagens: List<Mensagem>, quantas: Int = 5): List<Acao> {
    val saida = ArrayList<Acao>()
    for (m in mensagens) {
        if (m.origem == Origem.PESSOA) {
            saida += Acao(m.texto, "", null)
        } else {
            val ultima = saida.lastOrNull()
            if (ultima != null && ultima.origem == null) {
                saida[saida.lastIndex] = ultima.copy(resposta = m.texto, origem = m.origem)
            } else {
                saida += Acao("", m.texto, m.origem)
            }
        }
    }
    return saida.takeLast(quantas).reversed()
}
