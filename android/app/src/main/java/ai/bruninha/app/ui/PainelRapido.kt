package ai.bruninha.app.ui

import ai.bruninha.app.nucleo.EstadoTela
import ai.bruninha.app.nucleo.Fase
import ai.bruninha.app.nucleo.Origem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.dp

/** Cartão no rodapé, para uma janela transparente sobre o aplicativo aberto. Tocar fora fecha. */
@Composable
fun PainelRapido(
    estado: EstadoTela,
    nome: String,
    cor: Color,
    travada: Boolean,
    aoDesbloquear: () -> Unit,
    aoMicrofone: () -> Unit,
    aoEnviar: (String) -> Unit,
    aoParar: () -> Unit,
    aoAbrirApp: () -> Unit,
    aoFechar: () -> Unit,
) = TemaBruninha(hexDaCor(cor.toArgb())) {
    var teclado by rememberSaveable { mutableStateOf(false) }
    // Só para o dedo: o TalkBack usa o botão Fechar.
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = pretoDaChamada(ajustes().transparencia))).clearAndSetSemantics { }
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = aoFechar),
    )
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.ime)), contentAlignment = Alignment.BottomCenter) {
        val baixa = maxHeight < 480.dp
        val lado = if (baixa) (maxHeight * 0.4f).coerceIn(48.dp, 132.dp) else minOf(maxWidth * 0.62f, maxHeight * 0.36f, 280.dp)
        Column(
            Modifier.fillMaxWidth().heightIn(max = maxHeight)
                .pointerInput(Unit) { detectTapGestures { } } // toque aqui não fecha
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(start = 16.dp, end = 16.dp, top = if (baixa) 10.dp else 44.dp, bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Chamada(estado, nome, lado, baixa) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (estado.fase == Fase.ESPERA || estado.fase == Fase.OUVINDO) {
                        val ouvindo = estado.fase == Fase.OUVINDO
                        BotaoIcone(Icones.Microfone, if (ouvindo) "Enviar fala" else "Falar", aoMicrofone, aceso = ouvindo)
                    }
                    if (estado.fase != Fase.ESPERA) BotaoIcone(Icones.Parar, "Parar", aoParar)
                    // Com a tela bloqueada só dá para falar: o resto aparece depois de desbloquear.
                    if (!travada) BotaoIcone(
                        Icones.Teclado, if (teclado) "Esconder o teclado" else "Digitar",
                        {
                            if (estado.fase == Fase.OUVINDO) aoParar()
                            teclado = !teclado
                        },
                        aceso = teclado,
                    )
                    if (travada) {
                        BotaoIcone(Icones.Cadeado, "Desbloquear para ver mais", aoDesbloquear)
                    } else {
                        BotaoIcone(Icones.Abrir, "Abrir o aplicativo", aoAbrirApp)
                    }
                    BotaoIcone(Icones.Fechar, "Fechar", aoFechar)
                }
            }
            Dito(estado, nome, Modifier.widthIn(max = 560.dp).weight(1f, fill = false))
            if (teclado && !travada) {
                val foco = remember { FocusRequester() }
                LaunchedEffect(foco) { foco.requestFocus() }
                Digitar(aoEnviar, estado.fase, aoMicrofone, Modifier.widthIn(max = 560.dp).focusRequester(foco))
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
