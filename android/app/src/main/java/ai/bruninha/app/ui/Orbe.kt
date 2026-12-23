package ai.bruninha.app.ui

import ai.bruninha.app.nucleo.Fase
import android.content.Context
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.provider.Settings
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Esfera de fios em 3D com anéis de reator. Só desenha; o estado também aparece em texto. */
@Composable
fun Orbe(fase: Fase, nivel: Float, cor: Color, modifier: Modifier) {
    val contexto = LocalContext.current
    val ciclo = LocalLifecycleOwner.current
    val orbe = remember { MotorOrbe(fase) }
    val quadro = remember { mutableIntStateOf(0) }
    var visivel by remember { mutableStateOf(true) }
    var parado by remember { mutableStateOf(semAnimacao(contexto)) }
    val faseAgora by rememberUpdatedState(fase)
    val nivelAgora by rememberUpdatedState(nivel)

    LifecycleStartEffect(contexto) {
        parado = semAnimacao(contexto)
        onStopOrDispose { }
    }
    if (parado) {
        LaunchedEffect(fase) {
            orbe.saltar(fase)
            quadro.intValue++
        }
    } else if (visivel) {
        LaunchedEffect(ciclo) {
            ciclo.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                var antes = 0L
                while (true) {
                    withInfiniteAnimationFrameNanos { agora ->
                        // Tela de 120 Hz: 60 quadros já bastam e gastam a metade.
                        if (agora - antes >= 15_000_000L) {
                            val dt = if (antes == 0L) 0.016f else min((agora - antes) / 1e9f, 0.1f)
                            antes = agora
                            orbe.andar(dt, faseAgora, nivelAgora)
                            quadro.intValue++
                        }
                    }
                    if (faseAgora == Fase.ESPERA && orbe.calmo) delay(50)
                }
            }
        }
    }

    Spacer(
        modifier
            .onGloballyPositioned { visivel = !it.boundsInWindow().isEmpty }
            .drawWithCache {
                val pinceis = Pinceis(size, cor)
                onDrawBehind {
                    quadro.intValue // ler aqui redesenha sem recompor
                    desenhar(orbe, pinceis)
                }
            },
    )
}

private fun semAnimacao(c: Context) =
    Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

private const val GIRO = 0
private const val RITMO = 1
private const val BRILHO = 2
private const val NUCLEO = 3
private const val FORMA = 4
private const val TAMANHO = 5
private const val ESCUTA = 6
private const val VARRE = 7
private const val ONDA = 8

private val ALVOS = mapOf(
    //                       giro ritmo brilho núcleo forma tam. escuta varre onda
    Fase.ESPERA to floatArrayOf(.07f, .25f, .60f, .60f, .60f, .95f, 0f, 0f, 0f),
    Fase.OUVINDO to floatArrayOf(.22f, .80f, .95f, .75f, .70f, 1.0f, 1f, 0f, 0f),
    Fase.PENSANDO to floatArrayOf(1.6f, 1.8f, 1.0f, 1.0f, 1.0f, .82f, 0f, 1f, 0f),
    Fase.FALANDO to floatArrayOf(.45f, 1.0f, 1.05f, 1.1f, .85f, 1.03f, 0f, 0f, 1f),
)

private const val CASCA = 270
private const val MIOLO = 60
private const val PONTOS = CASCA + MIOLO
private const val FAISCAS = 26

private class Malha(val pontos: FloatArray, val semente: FloatArray, val fios: IntArray)

/** Montada uma vez: nós na casca e no miolo, cada um ligado aos vizinhos mais próximos. */
private val malha: Malha by lazy {
    val pts = FloatArray(PONTOS * 3)
    val semente = FloatArray(PONTOS)
    var s = 7L
    fun sorteio(): Float {
        s = s * 16807 % 2147483647
        return s / 2147483647f
    }
    val ouro = PI.toFloat() * (3 - sqrt(5f))
    for (i in 0 until PONTOS) {
        val y: Float
        val a: Float
        val r: Float
        if (i < CASCA) {
            y = 1 - i / (CASCA - 1f) * 2
            a = ouro * i
            r = 0.74f + sorteio() * 0.3f
        } else {
            y = sorteio() * 2 - 1
            a = sorteio() * 2 * PI.toFloat()
            r = 0.1f + sorteio() * 0.5f
        }
        val anel = sqrt((1 - y * y).coerceAtLeast(0f))
        pts[i * 3] = cos(a) * anel * r
        pts[i * 3 + 1] = y * r
        pts[i * 3 + 2] = sin(a) * anel * r
        semente[i] = sorteio() * 2 * PI.toFloat()
    }
    fun distancia(i: Int, j: Int): Float {
        val x = pts[i * 3] - pts[j * 3]
        val y = pts[i * 3 + 1] - pts[j * 3 + 1]
        val z = pts[i * 3 + 2] - pts[j * 3 + 2]
        return x * x + y * y + z * z
    }
    val fios = LinkedHashSet<Int>()
    for (i in 0 until PONTOS) {
        (0 until PONTOS).filter { it != i }.sortedBy { distancia(i, it) }.take(3)
            .forEach { fios += min(i, it) * PONTOS + maxOf(i, it) }
    }
    Malha(pts, semente, fios.flatMap { listOf(it / PONTOS, it % PONTOS) }.toIntArray())
}

/** Posição e humor da esfera; todos os vetores são reaproveitados a cada quadro. */
private class MotorOrbe(fase: Fase) {
    val v: FloatArray = ALVOS.getValue(fase).copyOf()
    var tempo = 20f
        private set
    var angulo = 0f
        private set
    var forca = 0f
        private set
    var calmo = true
        private set
    val tela = FloatArray(PONTOS * 3)
    // Por profundidade (longe, meio, perto); cada fio são dois segmentos, para parecer curvo.
    val linhas = Array(3) { FloatArray(malha.fios.size / 2 * 8) }
    val usados = IntArray(3)
    val faiscas = FloatArray(FAISCAS * 2)

    fun saltar(fase: Fase) {
        ALVOS.getValue(fase).copyInto(v)
        forca = if (fase == Fase.OUVINDO || fase == Fase.FALANDO) 0.35f else 0f
    }

    fun andar(dt: Float, fase: Fase, nivel: Float) {
        val alvo = ALVOS.getValue(fase)
        val k = 1 - exp(-dt / 0.25f)
        var falta = 0f
        for (i in v.indices) {
            falta = maxOf(falta, abs(alvo[i] - v[i]))
            v[i] += (alvo[i] - v[i]) * k
        }
        calmo = falta < 0.03f
        tempo += dt * v[RITMO]
        angulo += dt * v[GIRO]
        // A voz do aparelho não informa volume: ao falar, um balanço de sílabas faz as vezes dele.
        val som = if (fase == Fase.FALANDO && nivel <= 0f) {
            abs(sin(tempo * 9f)) * (0.45f + 0.3f * sin(tempo * 3.1f))
        } else {
            nivel.coerceIn(0f, 1f)
        }
        forca += (som - forca) * (1 - exp(-dt / 0.07f))
    }

    fun projetar(cx: Float, cy: Float, raio: Float) {
        val p = malha.pontos
        val s = malha.semente
        val forma = v[FORMA]
        val t = tempo
        val inclina = 0.35f + sin(t * 0.07f) * 0.25f
        val ci = cos(inclina)
        val si = sin(inclina)
        for (i in 0 until PONTOS) {
            val x = p[i * 3]
            val y = p[i * 3 + 1]
            val z = p[i * 3 + 2]
            val k = 1 + forma * (0.18f * sin(x * 5.2f + t * 0.7f) * cos(y * 4.1f - t * 0.55f) + 0.11f * sin(z * 6.3f + y * 2 + t * 0.9f)) +
                forca * (0.1f + 0.14f * sin(t * 11f + s[i] * 3))
            val g = angulo + 0.6f * sin(t * 0.31f + y * 2.4f)
            val cg = cos(g)
            val sg = sin(g)
            val x1 = (x * cg + z * sg) * k
            val z1 = (z * cg - x * sg) * k
            val y2 = y * k * ci - z1 * si
            val z2 = y * k * si + z1 * ci
            val perto = 3.2f / (3.2f - z2)
            tela[i * 3] = cx + x1 * raio * perto
            tela[i * 3 + 1] = cy + y2 * raio * perto
            tela[i * 3 + 2] = z2
        }
        usados.fill(0)
        val fios = malha.fios
        var e = 0
        while (e < fios.size) {
            val a = fios[e] * 3
            val b = fios[e + 1] * 3
            val z = (tela[a + 2] + tela[b + 2]) / 2
            val camada = if (z < -0.3f) 0 else if (z < 0.3f) 1 else 2
            val l = linhas[camada]
            var n = usados[camada]
            val curva = 0.17f * sin(s[fios[e]] * 5 + s[fios[e + 1]] + t * 0.6f)
            val mx = (tela[a] + tela[b]) / 2 - (tela[b + 1] - tela[a + 1]) * curva
            val my = (tela[a + 1] + tela[b + 1]) / 2 + (tela[b] - tela[a]) * curva
            l[n++] = tela[a]
            l[n++] = tela[a + 1]
            l[n++] = mx
            l[n++] = my
            l[n++] = mx
            l[n++] = my
            l[n++] = tela[b]
            l[n++] = tela[b + 1]
            usados[camada] = n
            e += 2
        }
        for (i in 0 until FAISCAS) {
            val f = (i * 37 % (fios.size / 2)) * 2
            val a = fios[f] * 3
            val b = fios[f + 1] * 3
            val u = (t * 0.5f + i * 0.137f) % 1f
            faiscas[i * 2] = tela[a] + (tela[b] - tela[a]) * u
            faiscas[i * 2 + 1] = tela[a + 1] + (tela[b + 1] - tela[a + 1]) * u
        }
    }
}

/** O que depende só do tamanho e da cor. */
private class Pinceis(tamanho: Size, val cor: Color) {
    val centro = Offset(tamanho.width / 2, tamanho.height / 2)
    val meio = tamanho.minDimension / 2
    val fino = (meio / 190f).coerceAtLeast(0.8f)
    private val clara = Color(misturar(cor.toArgb(), Color.White.toArgb(), 0.55f))
    val halo = Brush.radialGradient(
        0f to cor.copy(alpha = 0.34f), 0.5f to cor.copy(alpha = 0.10f), 1f to Color.Transparent,
        center = centro, radius = meio.coerceAtLeast(1f),
    )
    val raioNucleo = meio * 0.2f
    val nucleo = Brush.radialGradient(
        0f to Color.White, 0.28f to clara.copy(alpha = 0.85f), 0.6f to cor.copy(alpha = 0.33f), 1f to Color.Transparent,
        center = centro, radius = raioNucleo.coerceAtLeast(1f),
    )
    val traco = Stroke(fino)
    val medio = Stroke(fino * 2.4f, cap = StrokeCap.Round)
    val grosso = Stroke(fino * 5f)
    val coresFio = intArrayOf(cor.toArgb(), cor.toArgb(), clara.toArgb())
    val lapis = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    val marcas = FloatArray(72 * 4).also { m ->
        for (i in 0 until 72) {
            val a = i * 2 * PI.toFloat() / 72
            val dentro = meio * if (i % 6 == 0) 0.90f else 0.93f
            m[i * 4] = centro.x + cos(a) * dentro
            m[i * 4 + 1] = centro.y + sin(a) * dentro
            m[i * 4 + 2] = centro.x + cos(a) * meio * 0.965f
            m[i * 4 + 3] = centro.y + sin(a) * meio * 0.965f
        }
    }
}

private fun DrawScope.desenhar(o: MotorOrbe, p: Pinceis) {
    if (p.meio < 4f) return
    val v = o.v
    val brilho = v[BRILHO]
    val giro = o.angulo * 57.3f

    scale(0.85f + 0.12f * o.forca, p.centro) {
        drawCircle(p.halo, p.meio, p.centro, alpha = brilho.coerceAtMost(1f), blendMode = BlendMode.Plus)
    }

    // Anéis do reator
    val anel = 0.22f + 0.2f * brilho
    drawCircle(p.cor, p.meio * 0.985f, p.centro, alpha = anel * 0.4f, style = p.traco)
    arco(p, 0.86f, giro * 0.6f, 250f, anel, p.traco)
    arco(p, 0.86f, giro * 0.6f + 275f, 45f, anel, p.medio)
    for (i in 0 until 12) arco(p, 0.78f, -giro * 0.4f + i * 30f, 17f, anel * 0.45f, p.grosso)
    arco(p, 0.70f, -giro + 40f, 95f, anel * 0.9f, p.traco)
    arco(p, 0.70f, -giro + 220f, 95f, anel * 0.9f, p.traco)

    // Ouvindo: o anel de dentro abre com a voz. Pensando: um arco varre. Falando: ondas saem.
    if (v[ESCUTA] > 0.02f) {
        drawCircle(p.cor, p.meio * (0.72f + 0.12f * o.forca), p.centro, alpha = v[ESCUTA] * (0.5f + 0.4f * o.forca), style = p.medio)
    }
    if (v[VARRE] > 0.02f) {
        arco(p, 0.86f, giro * 2.6f, 80f, v[VARRE] * 0.95f, p.medio)
        arco(p, 0.70f, -giro * 3.1f, 50f, v[VARRE] * 0.8f, p.medio)
    }
    if (v[ONDA] > 0.02f) {
        for (i in 0..1) {
            val u = (o.tempo * 0.7f + i * 0.5f) % 1f
            drawCircle(p.cor, p.meio * (0.5f + 0.47f * u), p.centro, alpha = v[ONDA] * (1 - u) * 0.6f, style = p.medio)
        }
    }

    o.projetar(p.centro.x, p.centro.y, p.meio * 0.52f * v[TAMANHO])
    drawIntoCanvas { tela ->
        val c = tela.nativeCanvas
        val lapis = p.lapis
        lapis.color = p.coresFio[0]
        lapis.alpha = (anel * 150).toInt().coerceIn(0, 255)
        lapis.strokeWidth = p.fino
        c.drawLines(p.marcas, lapis)
        for (camada in 0..2) {
            lapis.color = p.coresFio[camada]
            lapis.alpha = (255 * (0.24f + camada * 0.24f) * (brilho + o.forca * 0.3f)).toInt().coerceIn(0, 255)
            lapis.strokeWidth = p.fino * (0.55f + camada * 0.3f)
            c.drawLines(o.linhas[camada], 0, o.usados[camada], lapis)
        }
        lapis.color = -1
        lapis.alpha = (200 * brilho).toInt().coerceIn(0, 255)
        lapis.strokeWidth = p.fino * 2.6f
        c.drawPoints(o.faiscas, lapis)
    }

    val pulso = v[NUCLEO] * (1 + 0.06f * sin(o.tempo * 2f)) + o.forca * 0.6f
    scale(pulso.coerceAtLeast(0.1f), p.centro) {
        drawCircle(p.nucleo, p.raioNucleo, p.centro, alpha = (0.35f + 0.6f * brilho).coerceAtMost(1f), blendMode = BlendMode.Plus)
    }
}

private fun DrawScope.arco(p: Pinceis, raio: Float, inicio: Float, abre: Float, alfa: Float, traco: Stroke) {
    val r = p.meio * raio
    drawArc(
        color = p.cor, startAngle = inicio, sweepAngle = abre, useCenter = false,
        topLeft = Offset(p.centro.x - r, p.centro.y - r), size = Size(r * 2, r * 2),
        alpha = alfa.coerceIn(0f, 1f), style = traco,
    )
}
