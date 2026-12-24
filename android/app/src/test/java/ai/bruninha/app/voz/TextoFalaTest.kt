package ai.bruninha.app.voz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextoFalaTest {
    @Test
    fun tiraMarcacao() {
        assertEquals("Título. um. dois", limparParaFala("## Título\n\n- **um**\n- `dois`"))
        assertEquals("Veja o guia.", limparParaFala("Veja o [guia](https://example.com/a)."))
    }

    @Test
    fun tiraEnderecosEEmojis() {
        assertEquals("Abra. Pronto!", limparParaFala("Abra https://example.com/x?y=1. Pronto! \uD83D\uDE00✅"))
        assertEquals("", limparParaFala("\uD83D\uDC4D"))
    }

    @Test(timeout = 5_000)
    fun textoHostilNaoTrava() {
        assertEquals("a. b", limparParaFala("a\n|---|:--|\nb"))
        for (t in listOf("-", "\n", "[", "_", "*", " ", "www.", "```\n")) limparParaFala(t.repeat(20_000) + "x")
    }

    @Test
    fun mantemGrausENumeros() {
        assertEquals("Faz 25 °C e 3-4 mm.", limparParaFala("Faz 25 °C e 3-4 mm."))
    }

    @Test
    fun textoCurtoFicaInteiro() {
        assertEquals(listOf("Oi. Tudo bem?"), dividir("Oi. Tudo bem?", 100))
        assertEquals(emptyList<String>(), dividir("  ", 10))
    }

    @Test
    fun divideEntreFrases() {
        assertEquals(listOf("Uma frase.", "Outra frase."), dividir("Uma frase. Outra frase.", 15))
    }

    @Test
    fun cortaFraseLongaNoEspacoOuNoMeio() {
        assertEquals(listOf("aaaa bbbb", "cccc"), dividir("aaaa bbbb cccc", 10))
        assertEquals(listOf("abcde", "fgh"), dividir("abcdefgh", 5))
        assertTrue(dividir("palavra ".repeat(100), 30).all { it.length <= 30 })
    }

    @Test
    fun comecaAFalarPelaPrimeiraFrase() {
        assertEquals(listOf("Oi! Tudo ótimo, graças.", "E com você, como está?"), emDuasPartes("Oi! Tudo ótimo, graças. E com você, como está?"))
        for (inteira in listOf("Banana.", "Oi! Tudo bem?", "São 9 e 5.", "")) assertEquals(listOf(inteira), emDuasPartes(inteira))
        val longa = "A primeira frase termina aqui. Depois vem outra. E mais uma, bem no fim."
        assertEquals(longa, emDuasPartes(longa).joinToString(" "))
    }
}
