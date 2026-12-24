package ai.bruninha.app.ui

import ai.bruninha.app.base.Acesso
import ai.bruninha.app.rede.Endereco
import ai.bruninha.app.rede.Enderecos
import ai.bruninha.app.rede.Rede
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private class Entrada(val acesso: Acesso?)

/**
 * O Home Assistant da pessoa, aqui dentro e já com a chave do cofre. A chave só é entregue à página principal do
 * próprio endereço da casa. Portões e trancas continuam barrados: quem confere cada pedido é assets/casa.js.
 */
@Composable
fun TelaCasa(endereco: String, aoFechar: () -> Unit) {
    val contexto = LocalContext.current
    val app = app()
    val casa = remember(endereco) { Enderecos.conferir(endereco) as? Endereco.Valido }
    var entrada by remember { mutableStateOf<Entrada?>(null) }
    var pagina by remember { mutableStateOf<WebView?>(null) }
    var falha by remember { mutableStateOf(if (casa == null) "O endereço da sua casa não é válido. Confira em Ajustes, Casa." else "") }
    var tentativa by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) { entrada = Entrada(withContext(Dispatchers.IO) { app.assistente.acessoCasa() }) }
    // Fora do Wi-Fi, um endereço sem criptografia pode ser de outra pessoa: a chave não vai.
    LifecycleResumeEffect(tentativa) {
        if (casa?.semCriptografia == true && !Rede.naRedeLocal()) falha = "Para abrir a casa por este endereço, conecte o celular ao Wi-Fi dela."
        onPauseOrDispose { }
    }
    BackHandler { pagina?.takeIf { it.canGoBack() && falha.isEmpty() }?.goBack() ?: aoFechar() }

    Column(Modifier.fillMaxSize().background(Color(FUNDO)).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BotaoIcone(Icones.Voltar, "Voltar", aoFechar)
            Text("Casa", Modifier.weight(1f).padding(horizontal = 12.dp), color = LocalPaleta.current.texto)
            BotaoIcone(Icones.Abrir, "Abrir a casa fora do aplicativo", { abrirCasaFora(contexto, endereco) })
        }
        val e = entrada
        if (falha.isNotEmpty()) {
            Column(Modifier.padding(16.dp)) {
                Recado(falha)
                if (casa != null) {
                    Botao("Tentar de novo", {
                        falha = ""
                        tentativa++
                    }, Modifier.fillMaxWidth())
                }
            }
        } else if (casa != null && e != null) {
            AndroidView(
                factory = { c -> paginaDaCasa(WebView(c), casa, e.acesso) { falha = it }.also { pagina = it } },
                onRelease = {
                    pagina = null
                    it.stopLoading()
                    it.destroy()
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

/** Sem estes recursos (WebView muito antigo) não há como conferir os pedidos: a casa abre fora daqui. */
fun podeAbrirCasaAqui() = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
    WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)

/** No aplicativo oficial do Home Assistant ou, sem ele, no navegador. */
fun abrirCasaFora(c: Context, endereco: String) {
    val oficial = listOf("io.homeassistant.companion.android", "io.homeassistant.companion.android.minimal")
        .firstNotNullOfOrNull { c.packageManager.getLaunchIntentForPackage(it) }
    c.abrir(oficial ?: Intent(Intent.ACTION_VIEW, Uri.parse(endereco)))
}

@SuppressLint("SetJavaScriptEnabled", "RequiresFeature") // conferidos em podeAbrirCasaAqui
private fun paginaDaCasa(v: WebView, casa: Endereco.Valido, acesso: Acesso?, aoFalhar: (String) -> Unit): WebView = v.apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.mediaPlaybackRequiresUserGesture = false // câmeras ao vivo
    setBackgroundColor(FUNDO)
    webViewClient = SoDaCasa(casa, aoFalhar)
    val origem = setOf(casa.destino)
    // Sem chave, a página pede a entrada como em qualquer navegador.
    if (acesso != null) {
        WebViewCompat.addWebMessageListener(this, "bruninha", origem) { _, mensagem, _, principal, resposta ->
            val pedido = runCatching { JSONObject(mensagem.data.orEmpty()) }.getOrNull()
            if (!principal || pedido == null) return@addWebMessageListener
            if (pedido.optBoolean("sair")) return@addWebMessageListener aoFalhar("Para sair da casa, apague a chave em Ajustes, Casa.")
            // "force" = a casa recusou a chave que acabou de receber.
            if (pedido.optBoolean("force")) {
                resposta.postMessage(JSONObject().put("ok", false).toString())
                return@addWebMessageListener aoFalhar("Sua casa não aceitou a chave guardada. Entre de novo em Ajustes, Casa.")
            }
            val dados = JSONObject().put("access_token", acesso.token).put("expires_in", VALE_S)
            resposta.postMessage(JSONObject().put("ok", true).put("dados", dados).toString())
        }
    }
    val roteiro = context.assets.open("casa.js").use { it.readBytes().decodeToString() }
    WebViewCompat.addDocumentStartJavaScript(this, roteiro, origem)
    loadUrl(casa.url + "/")
}

/** Só o endereço da casa abre aqui; o resto vai para o navegador. */
private class SoDaCasa(private val casa: Endereco.Valido, private val aoFalhar: (String) -> Unit) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (!request.isForMainFrame) return false
        val url = request.url
        val limpo = url.buildUpon().clearQuery().fragment(null).build().toString()
        if (Enderecos.destinoDe(limpo) == casa.destino) return false
        if (url.scheme == "https" && request.hasGesture()) view.context.abrir(Intent(Intent.ACTION_VIEW, url))
        return true
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) aoFalhar("Não consegui abrir sua casa. Confira o endereço e se o celular está na rede dela.")
    }
}

private const val VALE_S = 86_400
