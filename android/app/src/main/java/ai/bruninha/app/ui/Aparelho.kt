package ai.bruninha.app.ui

import ai.bruninha.app.AppBruninha
import ai.bruninha.app.base.Ajustes
import ai.bruninha.app.base.Cofre
import ai.bruninha.app.base.Segredos
import ai.bruninha.app.ia.Provedores
import ai.bruninha.app.rede.Enderecos
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

@Composable
fun app(): AppBruninha = LocalContext.current.applicationContext as AppBruninha

@Composable
fun ajustes(): Ajustes {
    val a by app().guarda.ajustes.collectAsStateWithLifecycle()
    return a
}

/** O que falta para cada parte funcionar; null = pronta (não quer dizer que já foi testada). */
class Ligacoes(val faltaCasa: String?, val faltaConversa: String?)

/** null enquanto o cofre é lido. */
@Composable
fun ligacoes(): Ligacoes? {
    val cofre = app().cofre
    val a = ajustes()
    var lidas by remember { mutableStateOf<Ligacoes?>(null) }
    LaunchedEffect(a.haEndereco, a.provedor, a.modelo, a.enderecoIa) {
        lidas = withContext(Dispatchers.IO) {
            fun tem(nome: String, destino: String?) = destino != null && runCatching { cofre.tem(nome, destino) }.getOrDefault(false)
            val p = Provedores.de(a.provedor)
            val destinoIa = p?.let { Enderecos.destinoDe(it.endereco(a.enderecoIa)) }
            Ligacoes(
                faltaCasa = when {
                    a.haEndereco.isEmpty() -> "a casa não está conectada"
                    !tem(Segredos.CASA, Enderecos.destinoDe(a.haEndereco)) -> "falta a chave da casa"
                    else -> null
                },
                faltaConversa = when {
                    p == null -> "nenhum provedor de conversa foi escolhido"
                    destinoIa == null -> "falta o endereço do serviço de conversa"
                    p.exigeChave && !tem(Segredos.ia(p.id), destinoIa) -> "falta a chave de ${p.nome}"
                    a.modelo.isBlank() -> "falta escolher o modelo da conversa"
                    else -> null
                },
            )
        }
    }
    return lidas
}

/** Sem captura de tela nem preenchimento automático enquanto houver campo de chave à vista. */
@Composable
fun TelaSegura() {
    val janela = LocalActivity.current?.window
    val vista = LocalView.current
    DisposableEffect(janela, vista) {
        janela?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        vista.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        onDispose {
            janela?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            vista.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_AUTO
        }
    }
}

/** [permitido] acompanha a volta das configurações do sistema. */
class Microfone(val permitido: Boolean, val pedir: () -> Unit)

/** Explica, pede a permissão e, se ela foi negada de vez, leva às configurações do sistema. */
@Composable
fun microfone(aoPermitir: () -> Unit): Microfone {
    val contexto = LocalContext.current
    val atividade = LocalActivity.current
    var permitido by remember { mutableStateOf(temMicrofone(contexto)) }
    var explicar by remember { mutableStateOf(false) }
    var negado by remember { mutableStateOf(false) }
    val pedido = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { deu ->
        permitido = deu
        if (deu) {
            aoPermitir()
        } else {
            negado = atividade?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == false
        }
    }
    LifecycleResumeEffect(contexto) {
        permitido = temMicrofone(contexto)
        onPauseOrDispose { }
    }
    if (explicar) {
        Confirmar(
            "Usar o microfone",
            "O microfone só escuta depois que você toca no botão e para quando você termina de falar. O aplicativo não guarda o áudio.",
            "Continuar", { explicar = false }, { pedido.launch(Manifest.permission.RECORD_AUDIO) }, Tipo.PRINCIPAL,
        )
    }
    if (negado) {
        Confirmar(
            "Microfone bloqueado",
            "Para falar, libere o microfone em Permissões, nas configurações do aplicativo. Sem ele, você ainda pode digitar.",
            "Abrir configurações", { negado = false }, { contexto.abrir(telaDoApp(contexto)) }, Tipo.PRINCIPAL,
        )
    }
    return Microfone(permitido) { if (temMicrofone(contexto)) aoPermitir() else explicar = true }
}

private fun temMicrofone(c: Context) =
    c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** Informações deste aplicativo, nas configurações do sistema. */
fun telaDoApp(c: Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", c.packageName, null))

/** false = o aparelho não tem essa tela. */
fun Context.abrir(tela: Intent): Boolean = try {
    startActivity(tela)
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

/** Cofre fora da thread principal; null = falhou. */
suspend fun <T> noCofre(bloco: () -> T): T? = withContext(Dispatchers.IO) { runCatching(bloco).getOrNull() }

/** Devolve o motivo da falha, ou null se salvou. */
suspend fun Cofre.salvar(nome: String, destino: String, valor: String): String? = withContext(Dispatchers.IO) {
    try {
        guardar(nome, destino, valor)
        if (tem(nome, destino)) null else FALHA_COFRE
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        e.message ?: FALHA_COFRE
    } catch (_: Exception) {
        FALHA_COFRE
    }
}

private const val FALHA_COFRE = "Não consegui salvar a chave neste aparelho. Tente de novo."
