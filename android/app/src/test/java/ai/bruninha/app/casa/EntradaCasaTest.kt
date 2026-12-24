package ai.bruninha.app.casa

import ai.bruninha.app.base.FalhaCasa
import ai.bruninha.app.casa.CasaFalsa.Companion.CHAVE
import ai.bruninha.app.casa.CasaFalsa.Companion.PASSE
import ai.bruninha.app.casa.CasaFalsa.Companion.codigo
import ai.bruninha.app.casa.CasaFalsa.Companion.responde
import ai.bruninha.app.casa.EntradaCasa.Passo
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EntradaCasaTest {
    private val casa = CasaFalsa()
    private val entrada = EntradaCasa(casa.acesso.endereco)

    @After fun fechar() = casa.close()

    private fun corpo(caminho: String) = casa.pedidos.filter { it.url.encodedPath == caminho }.map { it.body!!.utf8() }

    @Test fun soAPaginaDaCasaAbreESoAVoltaCertaVale() {
        val pagina = entrada.pagina.toHttpUrl()
        val volta = pagina.queryParameter("redirect_uri")!!
        val estado = pagina.queryParameter("state")!!
        assertEquals("/auth/authorize", pagina.encodedPath)
        assertEquals(32, estado.length)
        assertEquals(Passo.Segue, entrada.conferir(entrada.pagina))
        assertEquals(Passo.Chegou("abc"), entrada.conferir("$volta?code=abc&state=$estado"))
        for (ruim in listOf("$volta?code=abc", "$volta?code=abc&state=outro", "$volta?state=$estado", "$volta?error=x&state=$estado")) {
            assertEquals(ruim, Passo.Recusou, entrada.conferir(ruim))
        }
        for (fora in listOf("https://example.com/", "http://127.0.0.1:1/", "intent://x", "javascript:alert(1)", "file:///a")) {
            assertEquals(fora, Passo.Barra, entrada.conferir(fora))
        }
    }

    @Test fun trocaOCodigoPelaChaveEEncerraASessao() = runBlocking {
        casa.chaveCriada = CHAVE
        casa.rotas["/auth/token"] = { responde("""{"access_token":"$PASSE","refresh_token":"r1"}""") }
        casa.rotas["/auth/revoke"] = { codigo(200) }
        assertEquals(CHAVE, entrada.chave("abc", "Celular"))
        assertTrue(corpo("/auth/token").single().let { "code=abc" in it && "grant_type=authorization_code" in it })
        assertEquals(listOf("token=r1"), corpo("/auth/revoke"))
        assertEquals("Celular", casa.comandos.single().getString("client_name"))
        assertEquals(listOf(PASSE), casa.chavesDeEntrada.toList())
    }

    @Test fun falhasViramMensagemSemSegredo() {
        fun falha(): String = runCatching { runBlocking { entrada.chave("abc", "Celular") } }.exceptionOrNull().let { (it as FalhaCasa).message!! }
        casa.rotas["/auth/token"] = { codigo(400) }
        assertTrue("não liberou" in falha())
        casa.rotas["/auth/token"] = { responde("""{"access_token":"$PASSE","refresh_token":"r1"}""") }
        assertTrue("não liberou" in falha()) // a casa não devolveu a chave
        assertEquals(listOf("token=r1"), corpo("/auth/revoke"))
    }
}
