package ai.bruninha.app

import ai.bruninha.app.base.Ajustes
import ai.bruninha.app.base.Segredos
import ai.bruninha.app.rede.Enderecos
import ai.bruninha.app.rede.Rede
import ai.bruninha.app.ui.podeAbrirCasaAqui
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/** Uma casa de mentira, dentro do próprio aparelho: nada aqui alcança um Home Assistant de verdade. */
@RunWith(AndroidJUnit4::class)
class TelaCasaTest {
    @get:Rule
    val tela = createAndroidComposeRule<TelaInicial>()
    private val app get() = tela.activity.application as AppBruninha
    private val servidor = MockWebServer()
    private lateinit var antes: Ajustes
    private val redeAntes = Rede.naRedeLocal

    @Before
    fun preparar() {
        antes = app.guarda.ajustes.value
        Rede.naRedeLocal = { true }
        servidor.start()
    }

    @After
    fun devolver() {
        tela.runOnUiThread { app.guarda.mudar { antes } }
        app.cofre.apagar(Segredos.CASA)
        Rede.naRedeLocal = redeAntes
        servidor.close()
    }

    @Test
    fun abreAquiJaConectadaESemPortao() {
        assumeTrue(podeAbrirCasaAqui())
        servidor.enqueue(
            MockResponse.Builder().addHeader("Content-Type", "text/html").body(
                """<script>
                window.externalAuthSetToken = async (ok, d) => {
                  const r = await fetch('/api/services/cover/open_cover', {method: 'POST', body: '{"entity_id":"cover.portao"}'});
                  fetch('/fim?' + [ok, d.access_token, r.status].join('-'));
                };
                window.externalApp.getExternalAuth('{"callback":"externalAuthSetToken"}');
                </script>""",
            ).build(),
        )
        repeat(3) { servidor.enqueue(MockResponse(code = 404)) }
        val endereco = "http://127.0.0.1:${servidor.port}"
        app.cofre.guardar(Segredos.CASA, checkNotNull(Enderecos.destinoDe(endereco)), "chave-de-mentira")
        tela.runOnUiThread { app.guarda.mudar { Ajustes(primeiroUsoFeito = true, falarRespostas = false, haEndereco = endereco) } }
        tela.waitForIdle()
        tela.onNodeWithContentDescription("Abrir a tela da casa").performClick()
        tela.waitForIdle()

        val pedidos = generateSequence { servidor.takeRequest(15, TimeUnit.SECONDS)?.url }.map { it.encodedPath + "?" + it.query }
            .filter { "favicon" !in it }.take(2).toList()
        assertEquals(listOf("/?null", "/fim?true-chave-de-mentira-403"), pedidos)
    }
}
