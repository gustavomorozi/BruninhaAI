package ai.bruninha.app.voz

import ai.bruninha.app.base.Ajustes
import ai.bruninha.app.base.Pronuncia
import ai.bruninha.app.base.Voz
import ai.bruninha.app.base.VozDisponivel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PronunciasTest {
    private fun falar(texto: String, vararg pares: Pair<String, String>) = pronunciar(texto, pares.map { Pronuncia(it.first, it.second) })

    @Test
    fun trocaPalavraInteiraSemLigarParaAcentoNemMaiuscula() {
        assertEquals("Oi! Eu sou Editi.", falar("Oi! Eu sou Edith.", "Edith" to "Editi"))
        assertEquals("Editi, Editi e Editi", falar("EDITH, édith e e\u0301dith", "Edith" to "Editi"))
        assertEquals("Edithe e Meredith", falar("Edithe e Meredith", "Edith" to "Editi"))
        assertEquals("(uai fai) 5", falar("(Wi-Fi) 5", "wi-fi" to "uai fai"))
        assertEquals("ação à parte", falar("ação à parte", "acao x" to "nada"))
    }

    @Test
    fun maisLongaPrimeiroENumaPassadaSo() {
        assertEquals("casa e lar", falar("home  assistant e home", "home" to "lar", "home assistant" to "casa"))
        assertEquals("b a", falar("a b", "a" to "b", "b" to "a"))
    }

    @Test
    fun simbolosNaoViramRegra() {
        assertEquals("25graus e 3 graus", falar("25°C e 3 °C", "°C" to "graus"))
        assertEquals("ce mais e axb", falar("C++ e axb", "c++" to "ce mais", "a.b" to "ruim"))
        assertEquals("pago \$1 \\", falar("pago x", "x" to "\$1 \\"))
    }

    @Test
    fun desligadaOuInvalidaNaoMudaNada() {
        assertEquals("Edith", pronunciar("Edith", listOf(Pronuncia("Edith", "Editi", false))))
        assertEquals("oi Edith", falar("oi Edith", "" to "x", "  " to "y", "Edith" to " ", "oi" to "!!", "\u0301" to "z"))
        assertEquals("", falar("", "a" to "b"))
    }

    @Test
    fun limites() {
        val muitas = limparPronuncias(List(500) { Pronuncia("p$it" + "x".repeat(200), "f") })
        assertEquals(MAXIMO_PRONUNCIAS, muitas.size)
        assertTrue(muitas.all { it.escrita.length <= MAXIMO_TERMO })
        assertEquals(1, limparPronuncias(listOf(Pronuncia("Édith", "a"), Pronuncia("edith", "b"))).size)
    }

    @Test
    fun falaDoNome() {
        val l = listOf(Pronuncia("led", "lédi")).com("Edith", "Editi")
        assertEquals("Editi", l.first().fala)
        assertEquals("Édit", l.com("EDITH", "Édit").first().fala)
        assertEquals(listOf(Pronuncia("led", "lédi")), l.com("edith", ""))
    }

    @Test
    fun soAVozRecebeATroca() = runBlocking {
        val ditas = mutableListOf<String>()
        val voz = object : Voz {
            override suspend fun vozes(idioma: String) = emptyList<VozDisponivel>()
            override suspend fun falar(texto: String, idioma: String, voz: String, velocidade: Float) = ditas.add(texto)
            override fun calar() = Unit
            override fun fechar() = Unit
        }
        val v = VozComPronuncia(voz) { listOf(Pronuncia("Edith", "Editi")) }
        v.falar("Eu sou **Edith**.", "pt-BR", "", 1f)
        v.falar("I am Edith.", "en-US", "", 1f)
        assertEquals(listOf("Eu sou Editi.", "I am Edith."), ditas)
    }

    @Test
    fun exemplosDeFabricaValem() {
        assertEquals(Ajustes().pronuncias, limparPronuncias(Ajustes().pronuncias))
    }
}
