package ai.bruninha.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

/** O que o celular faz sozinho: cidade da previsão, acesso à agenda e exemplos. */
@Composable
fun SecaoHabilidades() {
    val app = app()
    val contexto = LocalContext.current
    val a = ajustes()
    fun temAgenda() = contexto.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
    var cidade by remember { mutableStateOf(a.cidade) }
    var agenda by remember { mutableStateOf(temAgenda()) }
    var negado by remember { mutableStateOf(false) }
    val pedido = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { deu ->
        agenda = deu
        negado = !deu
    }
    LifecycleResumeEffect(contexto) {
        agenda = temAgenda()
        onPauseOrDispose { }
    }
    Painel("Previsão do tempo") {
        Campo(cidade, { novo ->
            cidade = novo.take(100)
            app.guarda.mudar { it.copy(cidade = cidade.trim()) }
        }, "Sua cidade", dica = "Deixe vazio para eu perguntar")
        Nota("Só o nome da cidade é enviado ao serviço Open-Meteo. A localização do celular não é usada.")
    }
    Painel("Agenda") {
        if (agenda) {
            Nota("Posso ler seus compromissos. Para criar um, abro a agenda preenchida e você salva.")
        } else {
            Botao("Permitir ver a agenda", { pedido.launch(Manifest.permission.READ_CALENDAR) }, tipo = Tipo.PRINCIPAL)
            if (negado) {
                Recado("A permissão não foi dada. Libere Agenda nas configurações do aplicativo.")
                Botao("Abrir configurações", { contexto.abrir(telaDoApp(contexto)) })
            }
        }
    }
    Painel("O que dizer") {
        listOf(
            "Abre o YouTube",
            "Aumenta o volume do celular",
            "Próxima música",
            "Liga a lanterna",
            "Quanto de bateria?",
            "Vai chover amanhã?",
            "Notícias de hoje",
            "O que tenho hoje?",
            "Resumo do dia",
            "Pesquisa na internet receita de bolo",
            "Cria um evento amanhã às 15 horas, dentista",
            "Leia meus e-mails",
            "Acha a foto da viagem",
            "Resume o que eu copiei",
            "Quanto usei o celular hoje?",
            "Brilho em 30",
        ).forEach { Nota("\"$it\"") }
        Nota("Portões, portas, garagens e fechaduras continuam bloqueados.")
    }
}
