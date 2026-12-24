package ai.bruninha.app.voz

import ai.bruninha.app.base.Pronuncia
import ai.bruninha.app.base.Voz
import java.text.Normalizer

const val MAXIMO_PRONUNCIAS = 100
const val MAXIMO_TERMO = 60
private val ESPACO = Regex("\\s+")

/** Só o que dá para usar: sem linhas vazias, sem letras de controle, com limite de tamanho e de quantidade. */
fun limparPronuncias(lista: List<Pronuncia>): List<Pronuncia> = lista.asSequence()
    .map { Pronuncia(limparTermo(it.escrita), limparTermo(it.fala), it.ativa) }
    .filter { chave(it.escrita).isNotEmpty() && it.fala.any(Char::isLetterOrDigit) }
    .distinctBy { chave(it.escrita) }
    .take(MAXIMO_PRONUNCIAS)
    .toList()

private fun limparTermo(texto: String) = Normalizer.normalize(texto, Normalizer.Form.NFC)
    .map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().replace(ESPACO, " ").take(MAXIMO_TERMO).trim()

/** O mesmo termo, com ou sem acento e maiúscula. */
fun chave(escrita: String): String = dobrar(escrita).first.trim().replace(ESPACO, " ")

/** A lista com a [fala] de [escrita] trocada; fala vazia tira a linha. */
fun List<Pronuncia>.com(escrita: String, fala: String): List<Pronuncia> {
    val i = indexOfFirst { chave(it.escrita) == chave(escrita) }
    val nova = Pronuncia(escrita, fala)
    return when {
        fala.isBlank() -> filterIndexed { n, _ -> n != i }
        i < 0 -> listOf(nova) + this
        else -> mapIndexed { n, p -> if (n == i) nova else p }
    }
}

/** Sem acento e em minúsculas, com a posição de cada letra no texto original. */
private fun dobrar(texto: String): Pair<String, IntArray> {
    val saida = StringBuilder(texto.length)
    val posicoes = ArrayList<Int>(texto.length)
    texto.forEachIndexed { i, c ->
        val simples = if (c.code < 128) c.lowercase() else Normalizer.normalize(c.lowercase(), Normalizer.Form.NFD).filterNot(::acento)
        simples.forEach {
            saida.append(it)
            posicoes += i
        }
    }
    return saida.toString() to posicoes.toIntArray()
}

private fun acento(c: Char) = c.category == CharCategory.NON_SPACING_MARK

/**
 * Troca cada termo inteiro pela forma falada, o mais longo primeiro e numa passada só: o que entrou não é trocado
 * de novo. Só para o texto que vai à voz; tela, histórico e pedidos nunca passam por aqui.
 */
fun pronunciar(texto: String, lista: List<Pronuncia>): String {
    val falas = limparPronuncias(lista.filter { it.ativa }).associate { chave(it.escrita) to it.fala }
    if (falas.isEmpty()) return texto
    val (dobrado, posicoes) = dobrar(texto)
    val termos = Regex(falas.keys.sortedByDescending { it.length }.joinToString("|", transform = ::termoInteiro))
    val saida = StringBuilder(texto.length)
    var ate = 0
    for (m in termos.findAll(dobrado)) {
        saida.append(texto, ate, posicoes[m.range.first]).append(falas.getValue(m.value.replace(ESPACO, " ")))
        ate = posicoes[m.range.last] + 1
        while (ate < texto.length && acento(texto[ate])) ate++
    }
    return saida.append(texto, ate, texto.length).toString()
}

private fun termoInteiro(termo: String): String {
    val meio = termo.split(' ').joinToString("\\s+") { Regex.escape(it) }
    val antes = if (termo.first().isLetterOrDigit()) "(?<![\\p{L}\\p{N}])" else ""
    val depois = if (termo.last().isLetterOrDigit()) "(?![\\p{L}\\p{N}])" else ""
    return "$antes$meio$depois"
}

/** Qualquer voz, falando os termos da lista do jeito combinado. */
class VozComPronuncia(private val voz: Voz, private val lista: () -> List<Pronuncia>) : Voz by voz {
    override suspend fun falar(texto: String, idioma: String, voz: String, velocidade: Float): Boolean {
        // As formas faladas são escritas para uma voz brasileira.
        if (idioma != "pt-BR") return this.voz.falar(texto, idioma, voz, velocidade)
        // Primeiro sai a marcação: "**Edith**" e endereços não podem atrapalhar. Defeito na lista não deixa ninguém mudo.
        val falado = runCatching { pronunciar(limparParaFala(texto), lista()) }.getOrDefault(texto)
        return this.voz.falar(falado, idioma, voz, velocidade)
    }
}
