package ai.bruninha.app.voz

private val LINK = Regex("!?\\[([^\\]]{0,300})\\]\\([^)]{0,2000}\\)")
private val URL = Regex("<?(https?://|www\\.)[^\\s)>\\]]*[^\\s)>\\].,;:!?]>?")
private val INICIO = Regex("^(#{1,6}\\s+|>\\s*|[-*+•]\\s+)")
private const val MAXIMO = 8000
private const val PARTE_MINIMA = 12
private val SUBLINHA = Regex("(?<![\\p{L}\\p{N}])_+|_+(?![\\p{L}\\p{N}])")
private val MARCAS = Regex("\\*+|`+|~~")
private val ESPACOS = Regex("\\s+")
private val ESPACO_ANTES = Regex(" +([.,;:!?])")
private val FIM_DE_FRASE = Regex("(?<=[.!?…;:])\\s+")

/** Tira o que não se lê em voz alta: marcação, endereços de internet e emojis. */
fun limparParaFala(texto: String): String {
    // Linha a linha: uma regra só para o texto todo levava minutos com milhares de hifens ou linhas vazias.
    val limpo = texto.take(MAXIMO).lineSequence()
        .map { it.trim() }
        .filterNot { it.isEmpty() || it.startsWith("```") || ("---" in it && it.all { c -> c in " \t|:-" }) }
        .joinToString("\n") { INICIO.replace(it, "") }
        .replace(LINK, "$1")
        .replace(URL, "")
        .replace(MARCAS, "")
        .replace(SUBLINHA, "")
        .replace('|', ' ')
    return semEmojis(limpo)
        .lines()
        .map { it.replace(ESPACOS, " ").trim() }
        .filter { it.isNotEmpty() }
        // Cada linha vira uma frase, para a voz fazer a pausa.
        .fold("") { antes, linha ->
            when {
                antes.isEmpty() -> linha
                antes.last() in ".!?…:;," -> "$antes $linha"
                else -> "$antes. $linha"
            }
        }
        .replace(ESPACO_ANTES, "$1")
}

private fun semEmojis(texto: String): String {
    val saida = StringBuilder(texto.length)
    var i = 0
    while (i < texto.length) {
        val c = texto.codePointAt(i)
        val emoji = c in 0x1F000..0x1FAFF || c in 0x2600..0x27BF || c in 0x2300..0x23FF ||
            c in 0x2B00..0x2BFF || c in 0xFE00..0xFE0F || c == 0x200D || c == 0x20E3 || c in 0xE0020..0xE007F
        if (!emoji) saida.appendCodePoint(c)
        i += Character.charCount(c)
    }
    return saida.toString()
}

/**
 * A primeira frase e o resto: a casa gera os dois ao mesmo tempo, e a fala começa quando a primeira fica pronta.
 * Pedaço curto demais não vale a emenda.
 */
fun emDuasPartes(texto: String): List<String> {
    val corte = FIM_DE_FRASE.findAll(texto).firstOrNull { it.range.first >= PARTE_MINIMA && texto.length - it.range.last > PARTE_MINIMA }
        ?: return listOf(texto)
    return listOf(texto.substring(0, corte.range.first), texto.substring(corte.range.last + 1))
}

/** Pedaços de até [maximo] letras, cortando entre frases; só em último caso no meio delas. */
fun dividir(texto: String, maximo: Int): List<String> {
    require(maximo > 0)
    val partes = mutableListOf<String>()
    var atual = ""
    for (frase in texto.trim().split(FIM_DE_FRASE)) {
        var resto = frase
        if (atual.isNotEmpty() && atual.length + 1 + resto.length <= maximo) {
            atual = "$atual $resto"
            continue
        }
        if (atual.isNotEmpty()) partes += atual
        while (resto.length > maximo) {
            val espaco = resto.lastIndexOf(' ', maximo)
            val corte = if (espaco > 0) espaco else maximo
            partes += resto.substring(0, corte).trimEnd()
            resto = resto.substring(corte).trimStart()
        }
        atual = resto
    }
    if (atual.isNotEmpty()) partes += atual
    return partes
}
