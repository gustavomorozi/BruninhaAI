package ai.bruninha.app.ui

import ai.bruninha.app.base.Ajustes
import ai.bruninha.app.habilidades.ModoVisao
import ai.bruninha.app.ia.Provedores
import ai.bruninha.app.nucleo.EstadoTela
import ai.bruninha.app.nucleo.Fase
import ai.bruninha.app.nucleo.Origem
import ai.bruninha.app.sistema.CameraVisao
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

/** A câmera em tela cheia. Sai dela e a câmera é solta na hora. */
@Composable
fun TelaVisao(estado: EstadoTela, a: Ajustes, modo: ModoVisao, aoSair: () -> Unit) {
    val contexto = LocalContext.current
    val assistente = app().assistente
    val p = LocalPaleta.current
    val dono = LocalLifecycleOwner.current
    val escopo = rememberCoroutineScope()
    val mic = microfone { assistente.tocarMicrofone() }
    val camera = remember { CameraVisao(contexto) }
    val acesa by camera.acesa.collectAsStateWithLifecycle()
    var permitida by remember {
        mutableStateOf(contexto.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var falhou by remember { mutableStateOf(false) }
    val pedido = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permitida = it }
    LaunchedEffect(Unit) { if (!permitida) pedido.launch(Manifest.permission.CAMERA) }

    LifecycleStartEffect(camera, permitida) {
        // Voltando das configurações, a permissão pode ter mudado.
        permitida = contexto.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (permitida) {
            camera.abrir(dono) { abriu ->
                falhou = !abriu
                modo.camera.value = if (abriu) camera else null
            }
        }
        onStopOrDispose {
            modo.camera.value = null
            camera.fechar()
        }
    }
    val tela = LocalView.current
    DisposableEffect(tela) {
        tela.keepScreenOn = true
        onDispose { tela.keepScreenOn = false }
    }
    BackHandler(onBack = aoSair)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (permitida) AndroidView({ camera.previa }, Modifier.fillMaxSize())
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth().fundoDoPainel(p).moldura(p, 22.dp).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Orbe(estado.fase, estado.nivel, if (estado.falhou) p.erro else p.cor, Modifier.size(56.dp))
                Column(Modifier.weight(1f)) {
                    Rotulo("Visão")
                    TextoEstado(estado.fase, resta = estado.resta)
                }
                BotaoIcone(Icones.Fechar, "Sair do Modo Visão", aoSair)
            }
            if (!permitida) {
                Recado("Para ver, o aplicativo precisa da permissão da câmera.")
                Botao("Permitir nas configurações", { contexto.abrir(telaDoApp(contexto)) }, Modifier.fillMaxWidth(), Tipo.PRINCIPAL)
            } else if (falhou) {
                Recado("Não consegui abrir a câmera. Outro aplicativo pode estar usando.")
            }
            Box(Modifier.weight(1f))
            Aviso(estado.aviso, assistente::fecharAviso)
            val resposta = estado.mensagens.lastOrNull { it.origem != Origem.PESSOA }?.texto
            val dito = when {
                estado.parcial.isNotEmpty() -> "${estado.parcial}…"
                estado.fase != Fase.PENSANDO -> resposta
                else -> null
            }
            Column(
                Modifier.fillMaxWidth().fundoDoPainel(p).moldura(p, 22.dp).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (dito != null) Text(dito, Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()), color = p.texto)
                val provedor = Provedores.de(a.provedor)?.nome ?: "provedor de IA"
                Nota("Só quando você pergunta, uma foto vai para: $provedor. Ela não é guardada.")
                Controles(estado.fase, mic.pedir, assistente::parar) {
                    BotaoIcone(TROCAR, "Trocar de câmera", { escopo.launch { camera.trocar() } }, habilitado = permitida)
                    BotaoIcone(
                        LANTERNA, if (acesa) "Apagar a lanterna" else "Acender a lanterna",
                        { escopo.launch { camera.lanterna(!acesa) } }, habilitado = permitida, aceso = acesa,
                    )
                }
            }
        }
    }
}

private fun traco(desenho: String): ImageVector =
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            pathData = addPathNodes(desenho), stroke = SolidColor(Color.White), strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        ).build()

private val TROCAR = traco("M4 9a8 8 0 0 1 14 -3M18 3v3h-3M20 15a8 8 0 0 1 -14 3M6 21v-3h3")
private val LANTERNA = traco("M8 3h8v4l-2 3v11h-4v-11l-2 -3zM8 7h8M12 13v2")
