package ai.bruninha.app

import ai.bruninha.app.base.Ajustes
import ai.bruninha.app.base.Pronuncia
import ai.bruninha.app.seguranca.FiltroTrancas
import ai.bruninha.app.ui.Secao
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Percorre as telas sem casa nem IA configuradas: nada aqui usa a rede. */
@RunWith(AndroidJUnit4::class)
class TelasTest {
    @get:Rule
    val tela = createAndroidComposeRule<TelaInicial>()
    private val app get() = tela.activity.application as AppBruninha
    private lateinit var antes: Ajustes

    @Before
    fun comecarDoZero() {
        antes = app.guarda.ajustes.value
        trocar(Ajustes(falarRespostas = false))
    }

    @After
    fun devolver() {
        if (::antes.isInitialized) trocar(antes)
    }

    private fun trocar(novo: Ajustes) {
        tela.runOnUiThread {
            app.assistente.limpar()
            app.guarda.mudar { novo }
        }
        tela.waitForIdle()
    }

    private fun esperar(marca: String) =
        tela.waitUntil(10_000) { tela.onAllNodesWithTag(marca).fetchSemanticsNodes().isNotEmpty() }

    /** Tela com campo de chave é protegida contra captura; nela, falhar é o esperado. */
    private fun capturar(nome: String) {
        tela.waitForIdle()
        runCatching {
            val pasta = checkNotNull(tela.activity.getExternalFilesDir("capturas"))
            val imagem = tela.onRoot().captureToImage().asAndroidBitmap()
            File(pasta, "$nome.png").outputStream().use { imagem.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** Nada que se possa tocar cita portão, porta, garagem ou fechadura, a não ser a chave que liga a palavra-chave, em Casa. */
    private fun nadaTocavelDePortao(onde: String) {
        tela.waitForIdle()
        listOf(hasClickAction(), isToggleable()).forEach { tipo ->
            tela.onAllNodes(tipo).fetchSemanticsNodes().forEach { no ->
                val texto = no.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text } + " " +
                    no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString(" ")
                if (onde == Secao.CASA.titulo && texto.startsWith("Portão com palavra-chave")) return@forEach
                assertFalse("$onde: $texto", PROIBIDO.containsMatchIn(texto))
            }
        }
    }

    private fun percorrerAjustes(sufixo: String) {
        esperar("texto")
        tela.onNodeWithContentDescription("Ajustes").performClick()
        esperar("secao-CASA")
        capturar("ajustes$sufixo")
        Secao.entries.forEach { s ->
            esperar("secao-${s.name}")
            tela.onNodeWithTag("secao-${s.name}").performScrollTo().performClick()
            capturar("ajustes-${s.name.lowercase()}$sufixo")
            nadaTocavelDePortao(s.titulo)
            if (s == Secao.CASA) tela.onNodeWithText("Portão com palavra-chave").assertExists()
            tela.onNodeWithContentDescription("Voltar").performClick()
        }
    }

    @Test
    fun primeiroUsoDoComecoAoFim() {
        esperar("passo-0")
        tela.onNodeWithTag("nome").performTextReplacement("Aurora")
        for (passo in 0..5) {
            esperar("passo-$passo")
            capturar("primeiro-uso-$passo")
            nadaTocavelDePortao("passo $passo")
            tela.onNodeWithTag("avancar").performClick()
        }
        esperar("texto")
        assertEquals("Aurora", app.guarda.ajustes.value.nome)
        assertEquals(true, app.guarda.ajustes.value.primeiroUsoFeito)
        capturar("principal-vazia")
    }

    @Test
    fun ajustesNaoLiberamPortoes() {
        trocar(Ajustes(primeiroUsoFeito = true, falarRespostas = false))
        percorrerAjustes("")
    }

    /** Só o endereço, sem tocar em Testar: nada vai à rede. */
    @Test
    fun ajustesComCasaNaoLiberamPortoes() {
        trocar(Ajustes(primeiroUsoFeito = true, falarRespostas = false, haEndereco = "http://homeassistant.local:8123"))
        percorrerAjustes("-com-casa")
    }

    @Test
    fun ensinaUmaPronuncia() {
        trocar(Ajustes(primeiroUsoFeito = true, falarRespostas = false, pronuncias = emptyList()))
        esperar("texto")
        tela.onNodeWithContentDescription("Ajustes").performClick()
        esperar("secao-VOZ")
        tela.onNodeWithTag("secao-VOZ").performScrollTo().performClick()
        esperar("pronuncia-nova")
        tela.onNodeWithTag("pronuncia-nova").performScrollTo().performClick()
        esperar("escrita")
        tela.onNodeWithTag("escrita").performScrollTo().performTextReplacement("Edith")
        tela.onNodeWithTag("fala").performScrollTo().performTextReplacement("Edíti")
        tela.onNodeWithText("Salvar").performScrollTo().performClick()
        tela.waitUntil(5_000) { app.guarda.ajustes.value.pronuncias == listOf(Pronuncia("Edith", "Edíti")) }
        tela.onNodeWithText("Apagar").performScrollTo()
        capturar("ajustes-pronuncia")
        tela.onNodeWithText("Apagar").performClick()
        tela.waitUntil(5_000) { app.guarda.ajustes.value.pronuncias.isEmpty() }
    }

    /** A chave colada e ainda não salva não pode sumir quando o celular gira. */
    @Test
    fun girarNaoApagaAChaveColada() {
        trocar(Ajustes(primeiroUsoFeito = true, falarRespostas = false, provedor = "openrouter"))
        esperar("texto")
        tela.onNodeWithContentDescription("Ajustes").performClick()
        esperar("secao-CONVERSA")
        tela.onNodeWithTag("secao-CONVERSA").performScrollTo().performClick()
        esperar("chave")
        tela.onNodeWithTag("chave").performScrollTo().performTextInput("chave-falsa")
        tela.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        tela.waitUntil(10_000) { tela.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        val digitado = tela.onNodeWithTag("chave").fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        tela.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        assertEquals("chave-falsa".length, digitado.length)
    }

    @Test
    fun pedidoDePortaoERecusado() {
        trocar(Ajustes(primeiroUsoFeito = true, falarRespostas = false))
        esperar("texto")
        tela.onNodeWithTag("texto").performTextInput("abre o portão")
        tela.onNodeWithContentDescription("Enviar").performClick()
        val recusa = hasText(FiltroTrancas.RECUSA, substring = true)
        tela.waitUntil(10_000) { tela.onAllNodes(recusa).fetchSemanticsNodes().isNotEmpty() }
        capturar("principal-recusa")
    }

    private companion object {
        val PROIBIDO = Regex("""\b(port(a|as|ão|ões)|garage(m|ns)|fechaduras?|trancas?)\b""", RegexOption.IGNORE_CASE)
    }
}
