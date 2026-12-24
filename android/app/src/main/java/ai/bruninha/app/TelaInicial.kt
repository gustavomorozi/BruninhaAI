package ai.bruninha.app

import android.view.View
import ai.bruninha.app.nucleo.Fase
import ai.bruninha.app.sistema.EscutaService
import ai.bruninha.app.sistema.IconeApp
import ai.bruninha.app.sistema.Sistema
import ai.bruninha.app.ui.BoasVindas
import ai.bruninha.app.ui.TelaAjustes
import ai.bruninha.app.ui.TelaPaineis
import ai.bruninha.app.ui.TelaCasa
import ai.bruninha.app.ui.TelaPrincipal
import ai.bruninha.app.ui.TelaVisao
import ai.bruninha.app.ui.TemaBruninha
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class TelaInicial : ComponentActivity() {
    private val app get() = application as AppBruninha

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val transparente = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(transparente, transparente)
        // Senão o Samsung Pass ou o Google se oferecem para guardar as chaves, fora do cofre.
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        setContent {
            val ajustes by app.guarda.ajustes.collectAsStateWithLifecycle()
            val estado by app.assistente.estado.collectAsStateWithLifecycle()
            var tela by rememberSaveable { mutableStateOf("") }
            val vendo by app.modoVisao.ligado.collectAsStateWithLifecycle()
            TemaBruninha(ajustes.cor) {
                when {
                    !ajustes.primeiroUsoFeito -> BoasVindas {
                        tela = ""
                        app.guarda.mudar { it.copy(primeiroUsoFeito = true) }
                    }
                    vendo && ajustes.visao -> TelaVisao(estado, ajustes, app.modoVisao) { app.modoVisao.ligado.value = false }
                    tela == "ajustes" -> TelaAjustes { tela = "" }
                    tela == "paineis" -> TelaPaineis(app.caminho, app.assistente::limpar) { tela = "" }
                    tela == "casa" -> TelaCasa(ajustes.haEndereco) { tela = "" }
                    else -> TelaPrincipal(estado, ajustes, aoPaineis = { tela = "paineis" }, aoCasa = { tela = "casa" }) { tela = "ajustes" }
                }
            }
        }
        window.decorView.filterTouchesWhenObscured = true
    }

    override fun onResume() {
        super.onResume()
        if (app.guarda.ajustes.value.bolha) Sistema.ligarBolha(this)
        if (app.guarda.ajustes.value.porNome) EscutaService.ligar(this)
    }

    override fun onStop() {
        super.onStop()
        // Resposta em andamento continua; só o microfone não fica aberto fora da tela.
        if (!isChangingConfigurations && app.assistente.estado.value.fase == Fase.OUVINDO) app.assistente.parar()
        // Só ao sair: alguns celulares fecham o aplicativo na troca do ícone.
        if (!isChangingConfigurations) app.guarda.ajustes.value.let { IconeApp.aplicar(this, it.nome, it.cor) }
    }
}
