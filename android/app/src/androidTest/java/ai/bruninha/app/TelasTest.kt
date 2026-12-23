package ai.bruninha.app

import ai.bruninha.app.base.Ajustes
import ai.bruninha.app.seguranca.FiltroTrancas
import ai.bruninha.app.ui.Secao
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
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
    val tela = createAndroidComposeRule<MainActivity>()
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

    private fun semInterruptorDePortao(onde: String) {
        val proibido = Regex("port[aãõ]|garage|fechadura|tranca", RegexOption.IGNORE_CASE)
        tela.onAllNodes(isToggleable()).fetchSemanticsNodes().forEach { no ->
            val texto = no.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text }
            assertFalse("$onde: $texto", proibido.containsMatchIn(texto))
        }
    }

    @Test
    fun primeiroUsoDoComecoAoFim() {
        esperar("passo-0")
        tela.onNodeWithTag("nome").performTextReplacement("Aurora")
        for (passo in 0..5) {
            esperar("passo-$passo")
            capturar("primeiro-uso-$passo")
            semInterruptorDePortao("passo $passo")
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
        esperar("texto")
        tela.onNodeWithContentDescription("Ajustes").performClick()
        capturar("ajustes")
        Secao.entries.forEach { s ->
            esperar("secao-${s.name}")
            tela.onNodeWithTag("secao-${s.name}").performScrollTo().performClick()
            capturar("ajustes-${s.name.lowercase()}")
            semInterruptorDePortao(s.titulo)
            if (s == Secao.CASA) tela.onNodeWithText("Sempre bloqueados").assertExists()
            tela.onNodeWithContentDescription("Voltar").performClick()
        }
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
}
