package ai.bruninha.app.voz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FimDeFalaTest {
    /** Passa blocos de 64 ms até pedir para parar; devolve quantos ms passaram, ou null. */
    private fun FimDeFala.passar(volume: Float, ms: Int): Int? {
        var t = 0
        while (t < ms) {
            t += 64
            if (bloco(volume, 64)) return t
        }
        return null
    }

    @Test
    fun paraDepoisDoSilencioQueSegueAFala() {
        val f = FimDeFala()
        assertEquals(null, f.passar(0.05f, 640))
        assertEquals(null, f.passar(0.7f, 2000))
        assertTrue(f.houveFala)
        val t = f.passar(0.05f, 3000)!!
        assertTrue(t in FimDeFala.SILENCIO..FimDeFala.SILENCIO + 64)
    }

    @Test
    fun desisteSemFalaNenhuma() {
        val f = FimDeFala()
        val t = f.passar(0.05f, 20_000)!!
        assertTrue(t in FimDeFala.ESPERA..FimDeFala.ESPERA + 64)
        assertFalse(f.houveFala)
    }

    @Test
    fun estaloCurtoNaoContaComoFala() {
        val f = FimDeFala()
        f.passar(0.05f, 640)
        f.bloco(0.9f, 64)
        f.passar(0.05f, 640)
        assertFalse(f.houveFala)
    }

    @Test
    fun paraNoTempoMaximo() {
        val t = FimDeFala().passar(0.8f, 20_000)!!
        assertTrue(t in FimDeFala.TOTAL..FimDeFala.TOTAL + 64)
    }

    @Test
    fun volumeVaiDeZeroAUm() {
        assertEquals(0f, FimDeFala.volume(ByteArray(2048)), 0f)
        assertEquals(0f, FimDeFala.volume(ByteArray(0)), 0f)
        val alto = ByteArray(2048) { if (it % 2 == 0) 0xff.toByte() else 0x7f }
        assertEquals(1f, FimDeFala.volume(alto), 0f)
    }
}
