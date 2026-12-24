package ai.bruninha.app.ui

import ai.bruninha.app.nucleo.EstadoTela
import ai.bruninha.app.nucleo.Fase
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

/** A rede por cima de outro aplicativo enquanto ela ouve, pensa ou fala. Arrastar muda a altura. */
@Composable
fun RedeSobreposta(
    estado: EstadoTela,
    nome: String,
    orbeDp: Int,
    aoMicrofone: () -> Unit,
    aoAbrirApp: () -> Unit,
    aoFechar: () -> Unit,
    aoArrastar: (Float) -> Unit,
) {
    val p = LocalPaleta.current
    TelaAcesa(estado.fase)
    val baixa = LocalConfiguration.current.screenHeightDp < 480
    Column(
        Modifier.fillMaxWidth().luzDaChamada(p, ateOFim = false)
            .pointerInput(Unit) { detectVerticalDragGestures { _, dy -> aoArrastar(dy) } }
            .padding(start = 14.dp, end = 14.dp, top = 28.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // No meio da tela a rede cabe maior do que ao lado do texto.
        Chamada(estado, nome, if (baixa) orbeDp.dp else (orbeDp * 1.55f).dp, baixa) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (estado.fase == Fase.ESPERA || estado.fase == Fase.OUVINDO) {
                    val ouvindo = estado.fase == Fase.OUVINDO
                    BotaoIcone(Icones.Microfone, if (ouvindo) "Enviar fala" else "Falar", aoMicrofone, aceso = ouvindo)
                }
                BotaoIcone(Icones.Abrir, "Abrir o aplicativo", aoAbrirApp)
                BotaoIcone(Icones.Fechar, "Parar e fechar", aoFechar)
            }
        }
        Dito(estado, nome, Modifier.heightIn(max = if (baixa) 90.dp else 170.dp))
    }
}
