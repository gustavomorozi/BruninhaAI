package ai.bruninha.app.escuta

import kotlin.math.sqrt

/** O "jeito da voz" de uma fala: 128 números do modelo de falante e quantos quadros (10 ms) com voz entraram neles. */
class Amostra(val vetor: FloatArray, val quadros: Int)

/** CURTO = não dá para saber quem é. */
enum class Veredito { DONO, OUTRO, CURTO }

/**
 * Compara a voz ouvida com a cadastrada. Serve para não atender televisão e visita; não é trava de
 * segurança: gravação e voz parecida passam.
 */
object VozDono {
    const val DIMENSAO = 128
    const val FRASES = 5
    /** Cada frase do cadastro precisa de 1 s de voz. */
    const val MINIMO_CADASTRO = 100
    /** Abaixo de meio segundo o número não diz nada. */
    private const val MINIMO_JULGAR = 50
    /** Fala curta compara pior: exige menos dela. */
    private const val CURTA = 150
    private const val FOLGA_CURTA = 0.10f
    // ponytail: valores de partida, sem medição; ajustar com fala real no aparelho.
    private val LIMIARES = floatArrayOf(0.60f, 0.52f, 0.45f, 0.38f, 0.30f)

    fun cosseno(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return 0f
        var ab = 0.0
        var aa = 0.0
        var bb = 0.0
        for (i in a.indices) {
            ab += a[i].toDouble() * b[i]
            aa += a[i].toDouble() * a[i]
            bb += b[i].toDouble() * b[i]
        }
        return if (aa == 0.0 || bb == 0.0) 0f else (ab / sqrt(aa * bb)).toFloat()
    }

    private fun normal(v: FloatArray): FloatArray {
        val n = sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
        return if (n == 0f) v.copyOf() else FloatArray(v.size) { v[it] / n }
    }

    /** O cadastro: cada frase com o mesmo peso, qualquer que seja o volume dos números. */
    fun media(vetores: List<FloatArray>): FloatArray {
        val soma = FloatArray(vetores.first().size)
        for (v in vetores) normal(v).forEachIndexed { i, x -> soma[i] += x }
        return normal(soma)
    }

    /** Pedaços da mesma fala viram um só, pesando o tamanho de cada um. */
    fun juntar(a: Amostra?, b: Amostra?): Amostra? {
        if (a == null || b == null) return a ?: b
        return Amostra(FloatArray(a.vetor.size) { a.vetor[it] * a.quadros + b.vetor[it] * b.quadros }.let(::normal), a.quadros + b.quadros)
    }

    /** [rigor] de 1 (muito rígido) a 5 (aceita fácil). */
    fun julgar(cadastro: FloatArray, amostra: Amostra?, rigor: Int): Veredito {
        if (amostra == null || amostra.quadros < MINIMO_JULGAR) return Veredito.CURTO
        var limiar = LIMIARES[rigor.coerceIn(1, 5) - 1]
        if (amostra.quadros < CURTA) limiar -= FOLGA_CURTA
        return if (cosseno(cadastro, amostra.vetor) >= limiar) Veredito.DONO else Veredito.OUTRO
    }

    fun escrever(v: FloatArray): String = v.joinToString(",")

    /** null = não há cadastro ou o texto está estragado. */
    fun ler(texto: String): FloatArray? {
        val partes = texto.split(',')
        if (partes.size != DIMENSAO) return null
        val v = FloatArray(DIMENSAO)
        for (i in v.indices) v[i] = partes[i].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        return v
    }
}
