package ai.bruninha.app.casa

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ProvasTest {
    @Test fun falaQueAfirmaPrecisaDeProva() {
        for ((pedido, fala) in listOf(
            "liga a luz da sala" to "Pronto, liguei a luz da sala.",
            "liga a luz da sala" to "Luz da sala ligada.",
            "liga a luz da sala" to "Pronto, liguei! Quer mais alguma coisa?",
            "liga a luz da sala" to "A luz foi ligada. Algo mais?",
            "liga a luz da sala" to "Liguei a da sala, mas não consegui a do quarto.",
            "liga a luz da sala" to "Claro!",
            "boa noite" to "Luzes apagadas. Boa noite!",
            "a da sala" to "Certo, liguei a luz da sala.",
            "turn on the light" to "Done!",
        )) assertFalse(fala, Falas.naoAfirmaAcao(pedido, fala))
    }

    @Test fun perguntaNegacaoEConversaNaoPrecisam() {
        for ((pedido, fala) in listOf(
            "liga a luz" to "Qual luz você quer ligar?",
            "liga a luz da sala" to "Não consegui ligar a luz da sala.",
            "liga a luz da sala" to "Desculpe, não encontrei esse aparelho.",
            "a luz da sala está ligada?" to "Sim, a luz da sala está ligada.",
            "quem descobriu o Brasil" to "Pedro Álvares Cabral.",
            "turn on the light" to "Sorry, I couldn't find that light.",
        )) assertTrue(fala, Falas.naoAfirmaAcao(pedido, fala))
    }

    @Test fun erroDoProvedorERecusa() {
        assertTrue(Falas.erroDeProvedor("Sorry, I had a problem talking to the provider"))
        assertTrue(Falas.erroDeProvedor("Error code: 429 - {'type': 'error'}"))
        assertTrue(Falas.erroDeProvedor("rate_limit_error: you exceeded"))
        assertFalse(Falas.erroDeProvedor("Liguei a luz da sala"))
        assertTrue(Falas.recusou("Desculpe, não reconheço este comando."))
        assertFalse(Falas.recusou("Não reconheço essa música."))
    }

    @Test fun cortesiaSaiEOPedidoFica() {
        assertEquals("desliga o ar", Falas.semCortesia("e desliga também o ar por favor"))
        assertEquals("liga a luz", Falas.semCortesia("Por favor, liga a luz pra mim, obrigado!"))
        assertEquals("acende a luz", Falas.semCortesia("então acende a luz"))
        assertEquals("por favor", Falas.semCortesia("por favor"))
        assertTrue(Falas.variosPedidos("liga a luz e desliga o ar"))
        assertFalse(Falas.variosPedidos("liga a luz da varanda"))
    }

    @Test fun relogioFicaComOMenorTeto() {
        var t = 100L
        val r = Relogio { t }
        assertNull(r.inicioNaCasa())
        r.amostra(50_000, 100)
        assertEquals(51_000L, r.inicioNaCasa())
        r.amostra(50_000, 400)
        assertEquals(50_700L, r.inicioNaCasa())
        r.amostra(60_000, 400)
        assertEquals(50_700L, r.inicioNaCasa())
    }

    @Test fun soMudancaPedidaNaHoraCertaEDeAparelhoControlavelProva() {
        val agora = Instant.parse("2026-01-01T12:00:00.500Z")
        val desde = Instant.parse("2026-01-01T12:00:00Z").toEpochMilli()
        fun prova(id: String, nome: String, quando: Instant = agora, dono: String? = "u1") =
            Mudancas.houve(JSONArray().put(CasaFalsa.aparelho(id, nome, quando, dono)), desde, "liga as luzes da sala", "Pronto")
        assertTrue(prova("light.a", "Luz do teto"))
        assertTrue(prova("scene.a", "Sala aconchegante"))
        assertFalse(prova("light.a", "Abajur"))
        assertFalse(prova("light.a", "Luz do teto", agora.minusSeconds(1)))
        assertFalse(prova("light.a", "Luz do teto", dono = null))
        for (d in listOf("lock", "cover", "sensor")) assertFalse(prova("$d.a", "Sala"))
    }
}
