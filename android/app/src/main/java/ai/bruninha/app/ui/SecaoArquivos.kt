package ai.bruninha.app.ui

import ai.bruninha.app.sistema.ArquivosAndroid
import ai.bruninha.app.sistema.UsoAndroid
import ai.bruninha.app.sistema.VisorAndroid
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

/** Pastas em que pode procurar e as permissões de tempo de uso e brilho. Tudo começa fechado. */
@Composable
fun SecaoArquivos() {
    val contexto = LocalContext.current
    val arquivos = remember { ArquivosAndroid(contexto) }
    val uso = remember { UsoAndroid(contexto) }
    val visor = remember { VisorAndroid(contexto) }
    var pastas by remember { mutableStateOf(arquivos.pastas()) }
    var temUso by remember { mutableStateOf(uso.permitido()) }
    var brilho by remember { mutableStateOf(visor.podeMudarBrilho()) }
    val escolher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { pasta: Uri? ->
        if (pasta != null) {
            runCatching { contexto.contentResolver.takePersistableUriPermission(pasta, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            pastas = arquivos.pastas()
        }
    }
    LifecycleResumeEffect(contexto) {
        temUso = uso.permitido()
        brilho = visor.podeMudarBrilho()
        onPauseOrDispose { }
    }

    Painel("Arquivos") {
        Nota("Procuro pelo nome, só nas pastas que você escolher, e abro por número. Nunca apago, movo nem envio arquivos.")
        pastas.forEach { p ->
            Nota("Pasta: ${p.lastPathSegment?.substringAfter(':').orEmpty()}")
            Botao("Tirar esta pasta", {
                runCatching { contexto.contentResolver.releasePersistableUriPermission(p, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                pastas = arquivos.pastas()
            }, Modifier.fillMaxWidth())
        }
        Botao("Escolher uma pasta (fotos, documentos)", { escolher.launch(null) }, Modifier.fillMaxWidth())
    }
    Painel("Tempo de uso e brilho") {
        if (temUso) Nota("Tempo de uso: liberado.")
        else Botao("Liberar o acesso de uso", { contexto.abrir(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }, Modifier.fillMaxWidth())
        if (brilho) Nota("Brilho da tela: liberado.")
        else Botao("Liberar a mudança de brilho", {
            contexto.abrir(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", contexto.packageName, null)))
        }, Modifier.fillMaxWidth())
    }
}
