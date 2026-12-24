package ai.bruninha.app.sistema

import ai.bruninha.app.ui.CORES
import ai.bruninha.app.ui.corDoHex
import ai.bruninha.app.ui.matiz
import kotlin.math.abs

/** O nome em [CORES] da cor pronta de matiz mais próximo. Cinza, preto e branco não têm matiz: ficam no padrão. */
fun corProntaDoIcone(hex: String): String {
    val cor = corDoHex(hex)
    val canais = listOf((cor shr 16) and 0xff, (cor shr 8) and 0xff, cor and 0xff)
    val maior = canais.max()
    val faixa = maior - canais.min()
    if (faixa < 24 || faixa * 100 < maior * 15) return CORES.first().first
    val h = matiz(cor)
    return CORES.minBy { (_, pronta) ->
        val d = abs(h - matiz(corDoHex(pronta)))
        minOf(d, 360f - d) // o matiz dá a volta: 359 é vizinho de 0
    }.first
}

/** "Edith" -> "EdithAI". */
fun rotuloDoIcone(nome: String): String = nome.trim().let { if (it.endsWith("AI")) it else "${it}AI" }
