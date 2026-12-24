package ai.bruninha.app.rede

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.IOException

class ClienteTempoTest {
    private val server = MockWebServer()

    @Before fun ligar() = server.start()

    @After fun desligar() = server.close()

    private fun cliente() = server.url("/").toString().trimEnd('/').let { ClienteTempo(it, it) }

    private fun responder(corpo: String, codigo: Int = 200) =
        server.enqueue(MockResponse.Builder().code(codigo).body(corpo).build())

    private fun prever() = runBlocking { cliente().prever("Cidade Exemplo, UF") }

    @Test fun buscaACidadeEDepoisAPrevisao() {
        responder("""{"results":[{"name":"Cidade Exemplo","latitude":1.5,"longitude":-2.5}]}""")
        responder(
            """{"current":{"temperature_2m":25.0},"daily":{"time":["2027-01-07","2027-01-08"],"weather_code":[0,61],
                "temperature_2m_max":[30,28],"temperature_2m_min":[20,19],"precipitation_probability_max":[null,70]}}""",
        )
        val p = prever()!!
        assertEquals("Cidade Exemplo", p.cidade)
        assertEquals(listOf(null, 70), p.dias.map { it.chuva })
        assertEquals(25.0, p.agora!!, 0.0)
        assertEquals("Cidade Exemplo", server.takeRequest().url.queryParameter("name"))
        assertEquals("1.5", server.takeRequest().url.queryParameter("latitude"))
    }

    @Test fun cidadeDesconhecida() {
        responder("{}")
        assertNull(prever())
    }

    @Test fun falhasViramIOException() {
        responder("erro", 500)
        assertThrows(IOException::class.java) { prever() }
        responder("isto não é json")
        assertThrows(IOException::class.java) { prever() }
    }
}
