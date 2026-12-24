package ai.bruninha.app.ia

import ai.bruninha.app.base.AcessoIa
import ai.bruninha.app.base.Fala
import ai.bruninha.app.base.FalhaIa
import ai.bruninha.app.base.Inteligencia
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate

class LimitesTest {
    private class Memoria : GuardaUso {
        val mapa = HashMap<String, Uso>()
        override fun ler(provedor: String) = mapa[provedor]
        override fun gravar(provedor: String, uso: Uso) {
            mapa[provedor] = uso
        }
    }

    private var dia = LocalDate.of(2026, 1, 1)
    private val contador = Contador(Memoria()) { dia }

    @Test fun padroesDoPc() {
        assertEquals(Teto(1500, 20_000_000), Limites.teto(Destino.GRATIS, ConfigLimites()))
        assertEquals(Teto(3000, 40_000_000), Limites.teto(Destino.ASSINATURA, ConfigLimites()))
        assertEquals(Teto(0, 7), Limites.teto(Destino.GRATIS, ConfigLimites(pedidosDia = 0, letrasDia = 7)))
    }

    @Test fun contaEViraODia() {
        val teto = Teto(2, 100)
        assertTrue(contador.reservar("p", 10, teto))
        assertFalse(contador.reservar("p", 91, teto))
        assertTrue(contador.reservar("p", 10, teto))
        assertFalse(contador.reservar("p", 1, teto))
        assertEquals(2, contador.uso("p").pedidos)
        dia = dia.plusDays(1)
        assertEquals(0, contador.uso("p").pedidos)
        assertTrue(contador.reservar("p", 1, teto))
    }

    @Test fun envolveOCliente() = runBlocking {
        var visto = ""
        val falso = object : Inteligencia {
            override suspend fun modelos(acesso: AcessoIa) = emptyList<String>()
            override suspend fun conversar(acesso: AcessoIa, instrucoes: String, conversa: List<Fala>): String {
                visto = instrucoes + conversa.joinToString { it.texto }
                return "Primeira frase. ".repeat(40)
            }
        }
        val ia = IaComLimites(falso, contador, { ConfigLimites(pedidosDia = 1, letrasResposta = 200) }, { it == "local" })
        val fora = AcessoIa("gemini", "fora", "m", "chave-falsa")
        val resposta = ia.conversar(fora, "senha: abacaxi", listOf(Fala(false, "a chave é chave-falsa")))
        assertTrue(resposta.length <= 200 && resposta.endsWith("."))
        assertFalse("abacaxi" in visto || "chave-falsa" in visto)
        try {
            ia.conversar(fora, "", listOf(Fala(true, "oi")))
            fail()
        } catch (e: FalhaIa) {
            assertTrue("limite" in e.message.orEmpty())
        }
        // Na rede própria não há limite nem limpeza.
        ia.conversar(AcessoIa("personalizado", "local", "m", ""), "senha: abacaxi", listOf(Fala(true, "oi")))
        assertTrue("abacaxi" in visto)
    }
}
