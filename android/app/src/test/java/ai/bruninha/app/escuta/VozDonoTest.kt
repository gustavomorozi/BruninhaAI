package ai.bruninha.app.escuta

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VozDonoTest {
    private fun vetor(vararg v: Float) = FloatArray(VozDono.DIMENSAO) { v.getOrElse(it) { 0f } }

    private val dono = vetor(1f)

    /** Um vetor com o cosseno [c] em relação ao dono. */
    private fun comCosseno(c: Float, quadros: Int = 300) = Amostra(vetor(c, kotlin.math.sqrt(1 - c * c)), quadros)

    @Test
    fun cossenoIgnoraOVolume() {
        assertEquals(1f, VozDono.cosseno(vetor(1f, 2f), vetor(2f, 4f)), 1e-6f)
        assertEquals(0f, VozDono.cosseno(vetor(1f), vetor(0f, 1f)), 1e-6f)
        assertEquals(0f, VozDono.cosseno(vetor(), dono), 0f)
        assertEquals(0f, VozDono.cosseno(floatArrayOf(1f), dono), 0f)
    }

    @Test
    fun mediaDaOMesmoPesoACadaFrase() {
        val m = VozDono.media(listOf(vetor(10f), vetor(0f, 1f)))
        assertEquals(m[0], m[1], 1e-6f)
        assertEquals(1f, VozDono.cosseno(m, m), 1e-6f)
        assertEquals(1f, m[0] * m[0] + m[1] * m[1], 1e-5f)
    }

    @Test
    fun juntaPedacosPeloTamanho() {
        val j = VozDono.juntar(Amostra(vetor(1f), 30), Amostra(vetor(0f, 1f), 90))!!
        assertEquals(120, j.quadros)
        assertEquals(3f, j.vetor[1] / j.vetor[0], 1e-5f)
        val so = Amostra(dono, 10)
        assertEquals(so, VozDono.juntar(null, so))
        assertEquals(so, VozDono.juntar(so, null))
        assertNull(VozDono.juntar(null, null))
    }

    @Test
    fun decidePeloRigorEPeloTamanho() {
        assertEquals(Veredito.DONO, VozDono.julgar(dono, comCosseno(0.5f), 3))
        assertEquals(Veredito.OUTRO, VozDono.julgar(dono, comCosseno(0.4f), 3))
        assertEquals(Veredito.OUTRO, VozDono.julgar(dono, comCosseno(0.5f), 1))
        assertEquals(Veredito.DONO, VozDono.julgar(dono, comCosseno(0.35f), 5))
        // Fala curta aceita um pouco menos parecida; curtíssima ou sem vetor não se julga.
        assertEquals(Veredito.DONO, VozDono.julgar(dono, comCosseno(0.4f, 100), 3))
        assertEquals(Veredito.CURTO, VozDono.julgar(dono, comCosseno(1f, 40), 3))
        assertEquals(Veredito.CURTO, VozDono.julgar(dono, null, 3))
        assertEquals(Veredito.DONO, VozDono.julgar(dono, comCosseno(0.9f), 99))
    }

    @Test
    fun cadastroVaiEVoltaERecusaTextoEstragado() {
        val v = vetor(0.25f, -1.5f, 1e-7f)
        assertArrayEquals(v, VozDono.ler(VozDono.escrever(v)), 0f)
        assertNull(VozDono.ler(""))
        assertNull(VozDono.ler("1,2,3"))
        assertNull(VozDono.ler(VozDono.escrever(v).replace("0.25", "NaN")))
        assertNull(VozDono.ler(VozDono.escrever(v).replace("0.25", "x")))
    }
}
