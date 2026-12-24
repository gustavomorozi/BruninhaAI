package ai.bruninha.app.ui

import ai.bruninha.app.nucleo.EstadoTela
import ai.bruninha.app.nucleo.Fase
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** A rede por cima de outro aplicativo enquanto ela ouve, pensa ou fala. Arrastar muda a altura. */
@OptIn(ExperimentalLayoutApi::class)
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
    Column(
        Modifier.fillMaxWidth().padding(10.dp).fundoDoPainel(p).moldura(p, 22.dp)
            .pointerInput(Unit) { detectVerticalDragGestures { _, dy -> aoArrastar(dy) } }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Orbe(estado.fase, estado.nivel, if (estado.falhou) p.erro else p.cor, Modifier.size(orbeDp.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(nome, color = p.acento, style = Letra.titulo, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextoEstado(estado.fase, resta = estado.resta)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (estado.fase == Fase.ESPERA || estado.fase == Fase.OUVINDO) {
                        val ouvindo = estado.fase == Fase.OUVINDO
                        BotaoIcone(Icones.Microfone, if (ouvindo) "Enviar fala" else "Falar", aoMicrofone, aceso = ouvindo)
                    }
                    BotaoIcone(Icones.Abrir, "Abrir o aplicativo", aoAbrirApp)
                    BotaoIcone(Icones.Fechar, "Parar e fechar", aoFechar)
                }
            }
        }
        Ultimas(estado, nome, Modifier.heightIn(max = 170.dp))
    }
}
