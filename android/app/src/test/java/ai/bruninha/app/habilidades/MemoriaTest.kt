package ai.bruninha.app.habilidades

import ai.bruninha.app.base.RespostaLocal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoriaTest {
    private val guarda = MemoriaFalsa()
    private val m = Memoria(guarda)

    @Test
    fun guardaOsCasosComuns() {
        val lista = casos().getJSONArray("guardar")
        for (i in 0 until lista.length()) {
            val c = lista.getJSONObject(i)
            val frase = c.getString("frase")
            guarda.fatos = emptyList()
            m.dizer(frase)
            val quer = if (c.isNull("fato")) emptyList() else listOf(c.getString("fato"))
            assertEquals(frase, quer, guarda.fatos)
        }
    }

    @Test
    fun contaEEsquece() {
        m.dizer("lembre que eu moro em apartamento")
        m.dizer("lembre que meu gato se chama Bolinha")
        assertTrue(m.dizer("o que você sabe sobre mim")!!.fala.contains("Bolinha"))
        assertEquals("Esqueci.", m.dizer("esqueça que meu gato se chama Bolinha")!!.fala)
        assertTrue(m.dizer("esqueça tudo")!!.espera)
        assertNull(m.dizer("que horas são", continua = true))
        assertEquals(1, guarda.fatos.size)
        m.dizer("esqueça tudo")
        m.dizer("sim", continua = true)
        assertTrue(guarda.fatos.isEmpty())
        assertNull(m.dizer("esquece isso"))
    }

    @Test
    fun telaBloqueadaNaoLeNemGrava() {
        guarda.fatos = listOf("meu gato se chama Bolinha")
        for (frase in listOf("lembre que eu gosto de azul", "o que você sabe sobre mim", "esqueça tudo", "esqueça o gato")) {
            assertEquals(frase, RespostaLocal.DESBLOQUEIE, m.dizer(frase, bloqueado = true))
        }
        assertNull(m.dizer("que horas são", bloqueado = true))
        m.dizer("esqueça tudo")
        assertEquals(RespostaLocal.DESBLOQUEIE, m.dizer("sim", continua = true, bloqueado = true))
        assertEquals(1, guarda.fatos.size)
    }

    @Test
    fun limites() {
        guarda.fatos = List(40) { "fato $it" }
        m.dizer("lembre que eu gosto de azul")
        assertEquals(40, m.fatos().size)
        guarda.fatos = emptyList()
        m.dizer("lembre que " + "a".repeat(10) + " bem".repeat(60))
        assertTrue(guarda.fatos.isEmpty())
    }
}
