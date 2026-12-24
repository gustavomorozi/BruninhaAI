package ai.bruninha.app.ui

import ai.bruninha.app.habilidades.Lembrete
import ai.bruninha.app.habilidades.TipoAviso
import ai.bruninha.app.habilidades.descreverQuando
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.LocalDateTime

@Composable
fun SecaoLembretes() {
    val app = app()
    val contexto = LocalContext.current
    var lista by remember { mutableStateOf(emptyList<Lembrete>()) }
    var fatos by remember { mutableStateOf(emptyList<String>()) }
    var podeAvisar by remember { mutableStateOf(true) }
    var exatos by remember { mutableStateOf(true) }
    var apagarLembrete by remember { mutableStateOf<Lembrete?>(null) }
    var apagarFato by remember { mutableStateOf<String?>(null) }
    var apagarMemoria by remember { mutableStateOf(false) }
    var recado by remember { mutableStateOf("") }
    fun reler() {
        lista = app.agenda.todos().sortedBy { it.quando }
        fatos = app.memoria.fatos()
        podeAvisar = app.agenda.podeAvisar()
        exatos = app.agenda.alarmesExatos()
    }
    LifecycleResumeEffect(Unit) {
        reler()
        onPauseOrDispose { }
    }
    val permissao = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { deu ->
        // negada de vez o Android não pergunta mais: só pelas configurações
        if (!deu) contexto.abrir(telaDosAvisos(contexto.packageName))
        reler()
    }

    Painel("Lembretes e alarmes") {
        if (!podeAvisar) {
            Recado("As notificações estão desligadas: os lembretes não vão aparecer.")
            Botao("Permitir notificações", {
                if (Build.VERSION.SDK_INT >= 33) permissao.launch(Manifest.permission.POST_NOTIFICATIONS)
                else contexto.abrir(telaDosAvisos(contexto.packageName))
            }, Modifier.fillMaxWidth())
        }
        if (!exatos && Build.VERSION.SDK_INT >= 31) {
            Nota("Sem a permissão de alarmes exatos, o aviso pode atrasar alguns minutos.")
            Botao("Permitir alarmes exatos", {
                val tela = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", contexto.packageName, null))
                if (!contexto.abrir(tela)) contexto.abrir(telaDoApp(contexto))
            }, Modifier.fillMaxWidth())
        }
        Recado(recado)
        if (lista.isEmpty()) {
            Nota("Nada marcado. Diga, por exemplo: \"me lembra às 6 de ligar para a mamãe\" ou \"timer de 5 minutos\".")
        }
        for (l in lista) {
            val nome = when (l.tipo) {
                TipoAviso.LEMBRETE -> l.texto
                TipoAviso.ALARME -> if (l.texto == "Alarme" || l.texto == "Alarm") "Alarme" else "Alarme: ${l.texto}"
                TipoAviso.TEMPORIZADOR -> "Timer"
            }
            Item(nome, descreverQuando(l.quando, l.repete, LocalDateTime.now())) { apagarLembrete = l }
        }
    }

    Painel("O que ela sabe sobre você") {
        if (fatos.isEmpty()) {
            Nota("Nada guardado. Diga, por exemplo: \"lembre que eu prefiro café sem açúcar\". Senhas e chaves não são guardadas.")
        } else {
            Nota("Estes fatos vão junto nas conversas com a inteligência artificial.")
            for (f in fatos) Item(f, "") { apagarFato = f }
            Botao("Apagar tudo", { apagarMemoria = true }, Modifier.fillMaxWidth(), Tipo.PERIGO)
        }
    }

    apagarLembrete?.let { l ->
        Confirmar("Apagar?", l.texto, "Apagar", { apagarLembrete = null }, {
            app.agenda.cancelar(l.id)
            recado = if (app.agenda.apagar(l.id)) "" else "Não consegui apagar."
            reler()
        })
    }
    apagarFato?.let { f ->
        Confirmar("Esquecer isto?", f, "Esquecer", { apagarFato = null }, {
            recado = if (app.memoria.esquecer(f)) "" else "Não consegui apagar."
            reler()
        })
    }
    if (apagarMemoria) {
        Confirmar("Esquecer tudo?", "Tudo o que ela guardou sobre você será apagado.", "Esquecer tudo", { apagarMemoria = false }, {
            recado = if (app.memoria.esquecerTudo()) "" else "Não consegui apagar."
            reler()
        })
    }
}

@Composable
private fun Item(titulo: String, detalhe: String, aoApagar: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(titulo)
            if (detalhe.isNotEmpty()) Nota(detalhe)
        }
        Botao("Apagar", aoApagar)
    }
}

private fun telaDosAvisos(pacote: String) =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pacote)
