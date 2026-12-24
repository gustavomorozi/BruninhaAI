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
            "diminui a luz" to "Reduzi a luz para 20%. Quer mais alguma coisa?",
            "coloca o ar em 22" to "Defini o ar em 22 graus. Posso ajudar em algo mais?",
            "liga a luz" to "A sala está clara agora. Algo mais?",
            "turn on the light" to "I switched on the light. Anything else?",
            "escurece a sala" to "Sala escurecida.",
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

    @Test fun iaQueFingeAcionar() {
        assertTrue(Falas.fingeAcao("abaixa a luz", "Pronto, abaixei a luz."))
        assertFalse(Falas.fingeAcao("abaixa a luz", "Não consigo mexer nos aparelhos por aqui."))
        assertFalse(Falas.fingeAcao("me conta uma história", "Então abri o livro e pronto."))
    }

    @Test(timeout = 5_000) fun textoLongoNaoTrava() {
        for (t in listOf("rate limit ", "nao ", "e ", ", ", "\n", "por favor ")) {
            val longo = t.repeat(4000 / t.length)
            Falas.erroDeProvedor(longo)
            Falas.naoAfirmaAcao("liga a luz", longo)
            Falas.semCortesia(longo.take(1000))
        }
    }

    @Test fun jsonHostilNaoDerruba() {
        json("{\"a\":".repeat(200_000))
        assertNull(json("[["))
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
        assertTrue(prova("light.a", "Teto da sala"))
        assertFalse("outra luz não prova", prova("light.a", "Luz do quarto"))
        assertFalse("a TV não é a luz", prova("media_player.a", "TV da sala"))
        assertTrue(prova("scene.a", "Sala aconchegante"))
        assertFalse(prova("light.a", "Abajur"))
        assertFalse(prova("light.a", "Luz da sala", agora.minusSeconds(1)))
        assertFalse(prova("light.a", "Luz da sala", dono = null))
        for (d in listOf("lock", "cover", "sensor")) assertFalse(prova("$d.a", "Sala"))
    }

    @Test fun ladoErradoNaoProva() {
        assertEquals(true, Falas.querLigado("liga a luz"))
        assertEquals(false, Falas.querLigado("desliga a luz"))
        assertEquals(false, Falas.querLigado("turn the kitchen light off"))
        assertNull(Falas.querLigado("liga a luz e desliga a TV"))
        assertNull(Falas.querLigado("aumenta o brilho"))
        val quando = Instant.parse("2026-01-01T12:00:01Z")
        fun prova(estado: String, pedido: String): Boolean {
            val a = CasaFalsa.aparelho("light.a", "Luz da sala", quando, "u1").put("state", estado)
            return Mudancas.houve(JSONArray().put(a), quando.toEpochMilli(), pedido, "Pronto")
        }
        assertTrue(prova("off", "desliga a luz da sala"))
        assertFalse(prova("on", "desliga a luz da sala"))
        assertTrue(prova("on", "liga a luz"))
        assertFalse(prova("off", "liga a luz da sala"))
    }

    @Test fun soComandoCumpridoFechaATela() {
        for ((p, f) in listOf("liga a luz da sala" to "Luz ligada.", "pode apagar a luz?" to "Feito.", "timer de dez minutos" to "Timer de 10 minutos.",
            "me lembra de beber água às seis" to "Combinado, às seis.")) assertTrue(p, Falas.comandoCumprido(p, f))
        for ((p, f) in listOf("liga a luz" to "Qual luz?", "liga a luz" to "Não encontrei essa luz.", "como está o tempo" to "Vai chover.",
            "quem descobriu o Brasil" to "Foi Cabral.", "liga a luz e me diz qual é a temperatura" to "Luz ligada, 24 graus.",
            "toca uma música" to "a".repeat(200))) assertFalse(p, Falas.comandoCumprido(p, f))
    }

    @Test fun avisaDeTrancaPeloNomeTambem() {
        fun conta(id: String, nome: String) = Mudancas.trancas(
            JSONArray().put(CasaFalsa.aparelho(id, nome, Instant.EPOCH, null)), ai.bruninha.app.seguranca.FiltroTrancas())
        for ((id, nome) in listOf("lock.a" to "X", "switch.a" to "Portão", "button.garagem" to "Botão 1", "script.a" to "Abre a porta"))
            assertEquals(id, 1, conta(id, nome))
        for ((id, nome) in listOf("light.a" to "Luz da garagem", "switch.a" to "Cafeteira")) assertEquals(id, 0, conta(id, nome))
    }
}
