package ai.bruninha.app.ui

import ai.bruninha.app.nucleo.EstadoTela
import ai.bruninha.app.nucleo.Fase
import ai.bruninha.app.nucleo.Origem
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Cartão no rodapé, para uma janela transparente sobre o aplicativo aberto. Tocar fora fecha. */
@Composable
fun PainelRapido(
    estado: EstadoTela,
    nome: String,
    cor: Color,
    aoMicrofone: () -> Unit,
    aoEnviar: (String) -> Unit,
    aoParar: () -> Unit,
    aoAbrirApp: () -> Unit,
    aoFechar: () -> Unit,
) = TemaBruninha(hexDaCor(cor.toArgb())) {
    val p = LocalPaleta.current
    var teclado by rememberSaveable { mutableStateOf(false) }
    // Só para o dedo: o TalkBack usa o botão Fechar.
    Box(
        Modifier.fillMaxSize().clearAndSetSemantics { }
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = aoFechar),
    )
    BoxWithConstraints(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(10.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val apertado = maxHeight < 360.dp
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = maxHeight)
                .pointerInput(Unit) { detectTapGestures { } } // toque no cartão não fecha
                .fundoDoPainel(p).moldura(p, 22.dp).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Orbe(estado.fase, estado.nivel, if (estado.falhou) p.erro else cor, Modifier.size(if (apertado) 48.dp else 76.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        nome, Modifier.semantics { heading() }, color = p.acento, style = Letra.titulo,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    TextoEstado(estado.fase, resta = estado.resta)
                }
                BotaoIcone(Icones.Abrir, "Abrir o aplicativo", aoAbrirApp)
                BotaoIcone(Icones.Fechar, "Fechar", aoFechar)
            }
            Ultimas(estado, nome, Modifier.weight(1f, fill = false))
            if (!teclado || !apertado || estado.fase != Fase.ESPERA) Controles(estado.fase, aoMicrofone, aoParar)
            if (teclado) {
                val foco = remember { FocusRequester() }
                LaunchedEffect(foco) { foco.requestFocus() }
                Digitar(aoEnviar, estado.fase, aoMicrofone, Modifier.focusRequester(foco))
            } else {
                Botao("Digitar", {
                    if (estado.fase == Fase.OUVINDO) aoParar()
                    teclado = true
                }, Modifier.fillMaxWidth(), icone = Icones.Teclado)
            }
        }
    }
}

/** Só a última pergunta e o que veio depois dela. */
@Composable
internal fun Ultimas(estado: EstadoTela, nome: String, modifier: Modifier) {
    val anunciar = !ajustes().falarRespostas
    val ultimas = estado.mensagens.drop(estado.mensagens.indexOfLast { it.origem == Origem.PESSOA }.coerceAtLeast(0))
    if (ultimas.isEmpty() && estado.parcial.isEmpty() && estado.aviso == null) return
    Box(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            estado.aviso?.let { Recado(it) }
            if (estado.parcial.isNotEmpty()) {
                Parcial(estado.parcial)
            } else {
                ultimas.forEach { m -> Balao(m, nome, anunciar && m.id == ultimas.last().id) }
                if (estado.fase == Fase.PENSANDO) Pontinhos(nome)
            }
        }
    }
}
