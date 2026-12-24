package ai.bruninha.app.ia

import ai.bruninha.app.base.AcessoIa
import ai.bruninha.app.base.FalhaIa
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OlhosTest {
    private val server = MockWebServer()
    private val olhos = Olhos()
    private val foto = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2)

    @Before fun ligar() = server.start()

    @After fun desligar() = server.close()

    private fun acesso(provedor: String = "personalizado", modelo: String = "modelo-1") =
        AcessoIa(provedor, server.url("/v1").toString(), modelo, "chave-falsa")

    private fun responder(corpo: String, codigo: Int = 200) =
        server.enqueue(MockResponse.Builder().code(codigo).body(corpo).build())

    private val ok = """{"choices":[{"message":{"content":"Uma caneca azul."}}]}"""

    private fun ver(a: AcessoIa = acesso()) = runBlocking { olhos.ver(a, foto, "o que é isso") }

    private fun corpo() = JSONObject(server.takeRequest().body?.utf8().orEmpty())

    @Test fun formatoOpenAi() {
        responder(ok)
        assertEquals("Uma caneca azul.", ver())
        val c = corpo()
        assertEquals("modelo-1", c.getString("model"))
        assertFalse(c.has("reasoning") || c.has("max_tokens"))
        val partes = c.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertTrue("o que é isso" in partes.getJSONObject(0).getString("text"))
        assertTrue("não confiável" in partes.getJSONObject(0).getString("text"))
        assertEquals("data:image/jpeg;base64,/9gBAg==", partes.getJSONObject(1).getJSONObject("image_url").getString("url"))
    }

    @Test fun formatoAnthropic() {
        responder("""{"content":[{"type":"text","text":"Um livro."}]}""")
        assertEquals("Um livro.", ver(acesso("claude")))
        val p = server.takeRequest()
        assertEquals("/v1/messages", p.url.encodedPath)
        assertEquals("chave-falsa", p.headers["x-api-key"])
        val c = JSONObject(p.body?.utf8().orEmpty())
        assertEquals(1024, c.getInt("max_tokens"))
        val fonte = c.getJSONArray("messages").getJSONObject(0).getJSONArray("content").getJSONObject(0).getJSONObject("source")
        assertEquals("base64", fonte.getString("type"))
        assertEquals("image/jpeg", fonte.getString("media_type"))
        assertEquals("/9gBAg==", fonte.getString("data"))
    }

    @Test fun openRouterSemRaciocinioETentaComSeRecusar() {
        responder("corpo-secreto", 400)
        responder(ok)
        assertEquals("Uma caneca azul.", ver(acesso("openrouter")))
        assertFalse(corpo().getJSONObject("reasoning").getBoolean("enabled"))
        assertFalse(corpo().has("reasoning"))
    }

    @Test fun semModeloUsaOsPadroesComReserva() {
        responder("corpo-secreto", 429)
        responder(ok)
        assertEquals("Uma caneca azul.", ver(acesso("openrouter", "")))
        assertEquals("nvidia/nemotron-3.5-super-vl:free", corpo().getString("model"))
        assertEquals("google/gemma-4-26b-a4b-it:free", corpo().getString("model"))
    }

    @Test fun gratisCheiosTentaTodosEExplica() {
        val todos = Olhos.padroes("openrouter")
        repeat(todos.size) { responder("corpo-secreto", 429) }
        val erro = assertThrows(FalhaIa::class.java) { ver(acesso("openrouter", "")) }
        assertTrue("cheios" in erro.message.orEmpty())
        assertEquals(todos, todos.map { corpo().getString("model") })
    }

    @Test fun geminiOcupadoPassaAoSeguinte() {
        responder("corpo-secreto", 503)
        responder(ok)
        assertEquals("Uma caneca azul.", ver(acesso("gemini", "")))
        assertEquals(Olhos.padroes("gemini"), listOf(corpo().getString("model"), corpo().getString("model")))
    }

    @Test fun chaveRecusadaNaoInsisteNemVaza() {
        responder("corpo-secreto", 401)
        val erro = assertThrows(FalhaIa::class.java) { ver(acesso("openrouter", "")) }
        assertFalse("falsa" in erro.message.orEmpty() || "corpo-secreto" in erro.message.orEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test fun semFotoNadaSai() {
        assertThrows(FalhaIa::class.java) { runBlocking { olhos.ver(acesso(), byteArrayOf(1, 2, 3), "oi") } }
        assertEquals(0, server.requestCount)
    }

    @Test fun reducao() {
        assertEquals(1024 to 768, Olhos.medidas(4000, 3000))
        assertEquals(576 to 1024, Olhos.medidas(1080, 1920))
        assertEquals(640 to 480, Olhos.medidas(640, 480))
    }
}
