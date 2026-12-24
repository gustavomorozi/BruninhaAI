package ai.bruninha.app.ui

import ai.bruninha.app.nucleo.EstadoTela
import ai.bruninha.app.nucleo.Fase
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sin

/**
 * Fundo das telas de chamada: a luz da cor escolhida nasce atrás da rede e some para cima, sem caixa em volta.
 * [ateOFim]: vai até a borda de baixo da tela; senão some também embaixo.
 */
@Composable
internal fun Modifier.luzDaChamada(p: Paleta, ateOFim: Boolean): Modifier {
    val forca = 1 - ajustes().transparencia / 100f
    return drawWithCache {
        val escuro = p.meio.copy(alpha = forca)
        val sombra = Brush.verticalGradient(
            0f to Color.Transparent, 0.16f to escuro.copy(alpha = forca * 0.8f), 0.45f to escuro,
            0.94f to escuro, 1f to if (ateOFim) escuro else Color.Transparent,
        )
        val luz = Brush.radialGradient(
            0f to p.cor.copy(alpha = 0.26f), 0.5f to p.cor.copy(alpha = 0.08f), 1f to Color.Transparent,
            center = Offset(size.width / 2, size.height * 0.34f), radius = (size.width * 0.62f).coerceAtLeast(1f),
        )
        val grade = Brush.verticalGradient(0.1f to Color.Transparent, 0.5f to p.acento.copy(alpha = 0.09f), 1f to Color.Transparent)
        val passo = 34.dp.toPx()
        val fio = 1.dp.toPx()
        onDrawBehind {
            drawRect(sombra)
            drawRect(luz)
            var x = (size.width / 2) % passo
            while (x < size.width) {
                drawLine(grade, Offset(x, 0f), Offset(x, size.height), fio)
                x += passo
            }
        }
    }
}

/** O anel que esvazia em volta da rede: quanto falta para falar sem dizer o nome. */
@Composable
internal fun Modifier.anelDoPrazo(estado: EstadoTela): Modifier {
    val p = LocalPaleta.current
    val contando = estado.fase == Fase.OUVINDO && estado.resta > 0 && estado.prazo > 0
    // Cada segundo anda até o seguinte: o anel esvazia sem pulos.
    val falta by animateFloatAsState(
        if (contando) (estado.resta - 1f) / estado.prazo else 1f, tween(if (contando) 1000 else 0, easing = LinearEasing), label = "prazo",
    )
    return drawBehind {
        if (!contando) return@drawBehind
        val traco = 3.dp.toPx()
        val lado = size.minDimension - traco * 3
        val area = Size(lado, lado)
        val canto = Offset((size.width - lado) / 2, (size.height - lado) / 2)
        drawArc(p.acento.copy(alpha = 0.16f), 0f, 360f, false, canto, area, style = Stroke(traco))
        for ((largura, alfa) in listOf(traco * 3 to 0.25f, traco to 1f)) {
            drawArc(p.acento.copy(alpha = alfa), -90f, 360 * falta, false, canto, area, style = Stroke(largura, cap = StrokeCap.Round))
        }
    }
}

/** A rede com o anel do prazo. Cresce ao aparecer. */
@Composable
internal fun RedeViva(estado: EstadoTela, lado: Dp, modifier: Modifier = Modifier) {
    val p = LocalPaleta.current
    val cresce = remember { Animatable(0.3f) }
    LaunchedEffect(Unit) { cresce.animateTo(1f, tween(450, easing = CubicBezierEasing(0.2f, 1.3f, 0.4f, 1f))) }
    Orbe(
        estado.fase, estado.nivel, if (estado.falhou) p.erro else p.cor,
        modifier.size(lado).graphicsLayer {
            scaleX = cresce.value
            scaleY = cresce.value
        }.anelDoPrazo(estado).padding(8.dp),
    )
}

/** A onda da voz: a de quem fala entra pela direita e corre para a esquerda, como no PC. */
@Composable
internal fun Onda(fase: Fase, nivel: Float, modifier: Modifier) {
    val cor = LocalPaleta.current.acento
    val faseAgora by rememberUpdatedState(fase)
    val nivelAgora by rememberUpdatedState(nivel)
    val barras = remember { FloatArray(BARRAS) }
    val quadro = remember { mutableIntStateOf(0) }
    val contexto = LocalContext.current
    if (!remember { semAnimacao(contexto) }) {
        LaunchedEffect(Unit) {
            var antes = 0L
            while (true) {
                withInfiniteAnimationFrameNanos { agora ->
                    if (agora - antes < 33_000_000L) return@withInfiniteAnimationFrameNanos
                    antes = agora
                    val t = (agora / 1_000_000L % 1_000_000L).toFloat()
                    val v = when (faseAgora) {
                        Fase.OUVINDO -> nivelAgora
                        Fase.FALANDO -> if (nivelAgora > 0f) nivelAgora else 0.35f + 0.25f * sin(t / 90) * sin(t / 233)
                        Fase.PENSANDO -> 0.10f + 0.14f * abs(sin(t / 260))
                        Fase.ESPERA -> 0f
                    }
                    barras.copyInto(barras, 0, 1)
                    barras[BARRAS - 1] = v.coerceIn(0f, 1f)
                    quadro.intValue++
                }
            }
        }
    }
    Spacer(
        modifier.drawBehind {
            quadro.intValue // ler aqui redesenha sem recompor
            val passo = size.width / BARRAS
            for (i in 0 until BARRAS) {
                val alto = (barras[i] * size.height).coerceAtLeast(2.dp.toPx())
                drawRect(
                    cor, Offset(i * passo, (size.height - alto) / 2), Size(passo * 0.55f, alto),
                    alpha = 0.25f + 0.75f * i / BARRAS,
                )
            }
        },
    )
}

private const val BARRAS = 48

/** O miolo comum às duas telas de chamada. [baixa]: tela sem altura, com a rede ao lado do texto. */
@Composable
internal fun Chamada(estado: EstadoTela, nome: String, lado: Dp, baixa: Boolean, botoes: @Composable () -> Unit) {
    if (baixa) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RedeViva(estado, lado)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Nome(nome)
                TextoEstado(estado.fase, resta = estado.resta)
                botoes()
            }
        }
    } else {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RedeViva(estado, lado)
            Nome(nome)
            TextoEstado(estado.fase, resta = estado.resta)
            Onda(estado.fase, estado.nivel, Modifier.fillMaxWidth(0.72f).height(30.dp))
            botoes()
        }
    }
}

@Composable
private fun Nome(nome: String) = Text(
    nome, Modifier.semantics { heading() }, color = LocalPaleta.current.acento, style = Letra.titulo,
    maxLines = 1, overflow = TextOverflow.Ellipsis,
)

/** O que foi dito, num painel do HUD. Some enquanto não há nada. */
@Composable
internal fun Dito(estado: EstadoTela, nome: String, modifier: Modifier) {
    if (estado.mensagens.isEmpty() && estado.parcial.isEmpty() && estado.aviso == null) return
    Ultimas(estado, nome, modifier.fillMaxWidth().moldura(LocalPaleta.current).padding(horizontal = 14.dp, vertical = 12.dp))
}
