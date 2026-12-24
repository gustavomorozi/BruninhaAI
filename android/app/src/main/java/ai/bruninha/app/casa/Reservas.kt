package ai.bruninha.app.casa

import ai.bruninha.app.base.RespostaCasa

/** Assistentes reservas do Home Assistant (HOME_ASSISTANT_FALLBACK_AGENTS no programa do PC). */
object Reservas {
    const val MAXIMO = 5
    private val LOCAIS = setOf("conversation.home_assistant", "homeassistant")

    /** Lê o que foi guardado ("a,b,c"). */
    fun lista(guardado: String): List<String> =
        guardado.split(',').map { it.trim() }.filter { it.isNotEmpty() && it !in LOCAIS }.distinct().take(MAXIMO)

    fun guardar(lista: List<String>): String = lista(lista.joinToString(",")).joinToString(",")

    /** O principal e depois os reservas, sem repetir. O local fica de fora: as frases prontas já foram tentadas. */
    fun fila(principal: String, reservas: String): List<String> =
        (listOf(principal.trim()) + lista(reservas)).filter { it.isNotEmpty() && it !in LOCAIS }.distinct()

    /**
     * Passa ao próximo só quando a casa disse que nada foi feito (não entendeu, ou recusou antes de agir).
     * Sem confirmação, resposta sem prova, chave ou conexão: para ali, para não fazer duas vezes.
     */
    suspend fun tentar(agentes: List<String>, pedir: suspend (String) -> RespostaCasa): RespostaCasa {
        var resposta: RespostaCasa = RespostaCasa.NaoEntendeu
        for (agente in agentes) {
            resposta = pedir(agente)
            if (resposta != RespostaCasa.NaoEntendeu) break
        }
        return resposta
    }
}
