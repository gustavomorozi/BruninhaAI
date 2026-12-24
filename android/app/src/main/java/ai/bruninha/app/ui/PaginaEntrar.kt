package ai.bruninha.app.ui

import ai.bruninha.app.casa.EntradaCasa
import ai.bruninha.app.casa.EntradaCasa.Passo
import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy

/** A página de entrada da própria casa. [aoSair]: o código, ou null se desistiu, com o motivo quando houver. */
@SuppressLint("SetJavaScriptEnabled") // a página do Home Assistant não abre sem isso, e só a dele abre aqui
@Composable
fun PaginaEntrar(entrada: EntradaCasa, aoSair: (codigo: String?, motivo: String) -> Unit) {
    Dialog({ aoSair(null, "") }, DialogProperties(securePolicy = SecureFlagPolicy.SecureOn, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color(FUNDO)).systemBarsPadding().imePadding()) {
            AndroidView(
                factory = { c ->
                    WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        webViewClient = Guia(entrada, aoSair)
                        loadUrl(entrada.pagina)
                    }
                },
                onRelease = {
                    it.stopLoading()
                    it.destroy()
                    // Nada da sessão fica no celular: só a chave, no cofre.
                    CookieManager.getInstance().removeAllCookies(null)
                    WebStorage.getInstance().deleteAllData()
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            Botao("Cancelar", { aoSair(null, "") }, Modifier.fillMaxWidth().padding(16.dp))
        }
    }
}

private class Guia(private val entrada: EntradaCasa, private val aoSair: (String?, String) -> Unit) : WebViewClient() {
    private var saiu = false

    private fun sair(codigo: String?, motivo: String = "") {
        if (saiu) return
        saiu = true
        aoSair(codigo, motivo)
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (!request.isForMainFrame) return false
        when (val p = entrada.conferir(request.url.toString())) {
            Passo.Segue -> return false
            Passo.Barra -> Unit
            is Passo.Chegou -> sair(p.codigo)
            Passo.Recusou -> sair(null, "O Home Assistant não liberou a entrada. Tente de novo.")
        }
        return true
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) sair(null, "Não consegui abrir a página da sua casa. Confira o endereço e se o celular está na rede dela.")
    }
}
