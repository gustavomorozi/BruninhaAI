package ai.bruninha.app.ia

import ai.bruninha.app.base.AcessoIa
import ai.bruninha.app.base.Fala
import ai.bruninha.app.base.FalhaIa
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ClienteIaTest {
    private val server = MockWebServer()
    private val ia = ClienteIa()
    private val oi = listOf(Fala(true, "oi"))

    @Before fun ligar() = server.start()

    @After fun desligar() = server.close()

    private fun acesso(provedor: String = "personalizado", chave: String = "chave-falsa") =
        AcessoIa(provedor, server.url("/v1").toString(), "modelo-1", chave)

    private fun responder(corpo: String, codigo: Int = 200) =
        server.enqueue(MockResponse.Builder().code(codigo).body(corpo).build())

    private fun resposta(texto: String) =
        """{"choices":[{"message":{"content":${JSONObject.quote(texto)}}}]}"""

    private fun conversar(a: AcessoIa = acesso(), conversa: List<Fala> = oi) =
        runBlocking { ia.conversar(a, "regras", conversa) }

    private fun falha(a: AcessoIa = acesso()): String {
        val erro = assertThrows(FalhaIa::class.java) { conversar(a) }
        val mensagem = erro.message.orEmpty()
        assertFalse(mensagem, "falsa" in mensagem || "corpo-secreto" in mensagem)
        return mensagem
    }

    @Test fun openAi() {
        responder(resposta("**Olá!**"))
        val conversa = listOf(
            Fala(false, "antes"), Fala(true, "minha senha é abacaxi"), Fala(true, "oi"), Fala(false, "diga"), Fala(true, "fim"),
        )
        assertEquals("Olá!", conversar(conversa = conversa))
        val p = server.takeRequest()
        assertEquals("POST", p.method)
        assertEquals("/v1/chat/completions", p.url.encodedPath)
        assertEquals("Bearer chave-falsa", p.headers["Authorization"])
        val corpo = JSONObject(p.body?.utf8().orEmpty())
        assertEquals("modelo-1", corpo.getString("model"))
        assertFalse(corpo.getBoolean("stream"))
        assertFalse(corpo.has("temperature") || corpo.has("max_tokens"))
        val m = corpo.getJSONArray("messages")
        assertEquals(listOf("system", "user", "assistant", "user"), (0 until m.length()).map { m.getJSONObject(it).getString("role") })
        assertFalse("abacaxi" in m.toString())
    }

    @Test fun openRouterRespondeSemRaciocinar() {
        fun raciocinio() = JSONObject(server.takeRequest().body?.utf8().orEmpty()).optJSONObject("reasoning")
        responder("caiu", 502)
        responder(resposta("Manga."))
        assertEquals("Manga.", conversar(acesso("openrouter")))
        repeat(2) { assertFalse(raciocinio()!!.getBoolean("enabled")) }
        // Modelo que só responde raciocinando: tenta sem o campo e não esquece.
        responder("obrigatório", 400)
        repeat(2) { responder(resposta("Uva.")) }
        repeat(2) { assertEquals("Uva.", conversar(acesso("openrouter"))) }
        assertFalse(raciocinio()!!.getBoolean("enabled"))
        repeat(2) { assertNull(raciocinio()) }
        responder("caiu", 503)
        responder("caiu", 503)
        assertTrue("fora do ar" in falha(acesso("openrouter")))
    }

    @Test fun semChaveNaoMandaCabecalho() {
        responder(resposta("Oi."))
        conversar(acesso(chave = ""))
        assertNull(server.takeRequest().headers["Authorization"])
    }

    @Test fun anthropic() {
        responder("""{"content":[{"type":"thinking","thinking":"x"},{"type":"text","text":"Olá."}]}""")
        assertEquals("Olá.", conversar(acesso("claude")))
        val p = server.takeRequest()
        assertEquals("/v1/messages", p.url.encodedPath)
        assertEquals("chave-falsa", p.headers["x-api-key"])
        assertEquals("2023-06-01", p.headers["anthropic-version"])
        assertNull(p.headers["Authorization"])
        val corpo = JSONObject(p.body?.utf8().orEmpty())
        assertEquals(1024, corpo.getInt("max_tokens"))
        assertEquals("regras", corpo.getString("system"))
        assertEquals(1, corpo.getJSONArray("messages").length())
    }

    @Test fun modelosFiltradosEOrdenados() {
        responder(
            """{"data":[{"id":"models/z"},{"id":"a"},{"id":"a"},{"id":"text-embedding"},{"id":"whisper-1"},
                {"id":"tts-1"},{"id":"dall-e-3"},{"id":"${"x".repeat(201)}"}]}""",
        )
        assertEquals(listOf("a", "z"), runBlocking { ia.modelos(acesso()) })
        assertEquals("/v1/models", server.takeRequest().url.encodedPath)
        responder("""{"data":[{"id":"claude-x"}]}""")
        assertEquals(listOf("claude-x"), runBlocking { ia.modelos(acesso("claude")) })
        assertEquals("100", server.takeRequest().url.queryParameter("limit"))
    }

    @Test fun cadaErroTemMensagemSemCorpo() {
        val esperado = mapOf(
            401 to "chave", 403 to "chave", 402 to "crédito", 404 to "modelo", 429 to "limite", 503 to "fora do ar", 400 to "400",
        )
        for ((codigo, trecho) in esperado) {
            responder("corpo-secreto", codigo)
            assertTrue("$codigo", trecho in falha())
        }
    }

    @Test fun respostasRuins() {
        responder("corpo-secreto")
        assertTrue("entender" in falha())
        responder("""{"choices":[]}""")
        assertTrue("vazio" in falha())
        responder(resposta("<think>só pensou</think>"))
        assertTrue("vazio" in falha())
        responder("""{"choices":[{"message":{"content":null,"refusal":"corpo-secreto"}}]}""")
        assertTrue("recusou" in falha())
        responder("""{"stop_reason":"refusal","content":[]}""")
        assertTrue("recusou" in falha(acesso("claude")))
    }

    @Test fun naoSegueRedirecionamento() {
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", server.url("/outro").toString()).build())
        assertTrue("endereço" in falha())
        assertEquals(1, server.requestCount)
    }

    @Test fun chaveInvalidaNemSaiDoAparelho() {
        assertTrue("inválido" in falha(acesso(chave = "chave\nfalsa")))
        assertEquals(0, server.requestCount)
    }

    @Test fun semConexao() {
        val a = acesso()
        server.close()
        assertTrue("conectar" in falha(a))
    }
}
