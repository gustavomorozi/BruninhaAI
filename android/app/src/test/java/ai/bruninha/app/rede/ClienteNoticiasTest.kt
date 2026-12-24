package ai.bruninha.app.rede

import ai.bruninha.app.habilidades.Manchete
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.xmlpull.v1.XmlPullParser
import java.io.IOException

class ClienteNoticiasTest {
    private val server = MockWebServer()

    @Before fun ligar() = server.start()

    @After fun desligar() = server.close()

    // O XmlPullParser do android.jar é vazio nos testes: usa o kxml2, se o Gradle o trouxer.
    private val kxml = runCatching { Class.forName("org.kxml2.io.KXmlParser") }.getOrNull()

    private fun cliente() = ClienteNoticias(server.url("/").toString().trimEnd('/')) {
        kxml!!.getDeclaredConstructor().newInstance() as XmlPullParser
    }

    private fun responder(corpo: String, codigo: Int = 200) =
        server.enqueue(MockResponse.Builder().code(codigo).body(corpo).build())

    private fun ler(assunto: String = "") = runBlocking { cliente().manchetes(assunto) }

    @Test fun leTitulosEFontes() {
        assumeTrue(kxml != null)
        responder(
            "<rss><channel><title>Canal</title><item><title>Fato um - Jornal Exemplo</title>" +
                "<source url=\"https://example.com\">Jornal Exemplo</source></item></channel></rss>",
        )
        assertEquals(listOf(Manchete("Fato um", "Jornal Exemplo")), ler("tecnologia"))
        val url = server.takeRequest().url
        assertEquals("/rss/search", url.encodedPath)
        assertEquals("tecnologia", url.queryParameter("q"))
    }

    @Test fun recusaDtdEErro() {
        responder("""<!DOCTYPE rss [<!ENTITY x SYSTEM "file:///nada">]><rss/>""")
        assertThrows(IOException::class.java) { ler() }
        responder("erro", 500)
        assertThrows(IOException::class.java) { ler() }
    }

    @Test fun recusaRespostaGrande() {
        responder("x".repeat(1_600_000))
        assertThrows(IOException::class.java) { ler() }
    }
}
