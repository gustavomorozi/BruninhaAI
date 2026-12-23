package ai.bruninha.app.rede

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException

class EnderecosTest {
    private fun valido(t: String) = Enderecos.conferir(t) as Endereco.Valido

    @Test fun httpLocalPassaComAviso() {
        for (t in listOf("http://homeassistant.local:8123", "http://10.0.0.5:8123/", "http://casa:8123",
            "http://192.168.1.100:8123", "http://172.16.0.1", "http://127.0.0.1:11434", "http://[fd00::1]:8123")) {
            assertTrue(t, valido(t).semCriptografia)
        }
    }

    @Test fun httpDeForaNuncaPassa() {
        for (t in listOf("http://example.com", "http://8.8.8.8:8123", "http://172.32.0.1", "http://100.64.0.1",
            "http://homeassistant.local.example.com", "http://2130706433", "http://192.168.1", "http://0x7f.0.0.1",
            "http://[2001:4860:4860::8888]", "http://lan.example.com")) {
            assertTrue(t, Enderecos.conferir(t) is Endereco.Invalido)
        }
    }

    @Test fun semEsquemaEscolheOSeguro() {
        assertEquals("https://casa.example.com", valido("casa.example.com").url)
        assertEquals("http://homeassistant.local:8123", valido("homeassistant.local:8123").url)
    }

    @Test fun recusaLixo() {
        for (t in listOf("", "ftp://casa", "http://", "https://ana:segredo@example.com", "https://example.com/?a=1")) {
            assertTrue(t, Enderecos.conferir(t) is Endereco.Invalido)
        }
    }

    @Test fun destinoSeparaPortaEEsquema() {
        assertEquals("https://casa.example.com:443", Enderecos.destinoDe("https://CASA.example.com/"))
        assertEquals("http://casa:8123", Enderecos.destinoDe("http://casa:8123/x"))
    }

    private fun dns(vararg ips: String) = DnsLocal(object : Dns {
        override fun lookup(hostname: String) = ips.map(InetAddress::getByName)
    })

    @Test fun nomeLocalSoLigaEmIpLocal() {
        assertThrows(UnknownHostException::class.java) { dns("8.8.8.8").lookup("casa.local") }
        // A casa pode anunciar também um IPv6 público: ele é ignorado, nunca usado.
        assertEquals(listOf(InetAddress.getByName("10.0.0.5")), dns("2001:4860:4860::8888", "10.0.0.5").lookup("casa.local"))
    }

    @Test fun semRedeLocalNaoMandaHttp() {
        val url = "http://192.168.77.77/".toHttpUrl()
        Rede.naRedeLocal = { false }
        try {
            assertThrows(UnknownHostException::class.java) { Rede.para(url).newCall(Request.Builder().url(url).build()).execute() }
        } finally {
            Rede.naRedeLocal = { true }
        }
    }

    @Test fun clienteBarraHttpDeForaENaoSegueRedirecionamento() {
        val url = "http://8.8.8.8/".toHttpUrl()
        val erro = assertThrows(IOException::class.java) {
            Rede.para(url).newCall(Request.Builder().url(url).build()).execute()
        }
        assertEquals("http fora da rede local", erro.message)
        assertFalse(Rede.para(url).followRedirects)
        assertFalse(Rede.para("https://example.com".toHttpUrl()).followSslRedirects)
    }
}
