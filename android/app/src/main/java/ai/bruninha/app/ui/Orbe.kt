package ai.bruninha.app.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.bruninha.app.dados.GuardaTela
import ai.bruninha.app.nucleo.Fase
import android.app.ActivityManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.delay

/** O mesmo orbe do programa do PC: esfera de fios em 3D e anéis. Só desenha; o estado também aparece em texto. */
@Composable
fun Orbe(fase: Fase, nivel: Float, cor: Color, modifier: Modifier) {
    val contexto = LocalContext.current
    val ciclo = LocalLifecycleOwner.current
    val orbe = remember { MotorOrbe() }
    val poucaMemoria = remember { contexto.getSystemService(ActivityManager::class.java).isLowRamDevice }
    val leve by remember { GuardaTela.de(contexto) }.ajustes.collectAsStateWithLifecycle()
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
            orbe.andar(1f, fase, 0f)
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
                    if (faseAgora == Fase.ESPERA) delay(if (leve.leve) 80 else 34)
                }
            }
        }
    }

    Spacer(
        modifier
            .onGloballyPositioned { visivel = !it.boundsInWindow().isEmpty }
            .drawWithCache {
                val pinceis = Pinceis(size, cor)
                orbe.escolher(leve.leve || poucaMemoria || size.minDimension < 140.dp.toPx())
                onDrawBehind {
                    quadro.intValue // ler aqui redesenha sem recompor
                    desenhar(orbe, pinceis)
                }
            },
    )
}

internal fun semAnimacao(c: Context) =
    Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/** Esfera, giro dos anéis e as passagens suaves entre os estados. */
internal class MotorOrbe {
    lateinit var esfera: Esfera
        private set
    val giros = FloatArray(6)
    /** Quanto dos anéis aparece: 0,12 em espera e 0,22 ativa, como no PC. */
    var aneis = 0.12f
        private set
    var varre = 0f
        private set

    fun escolher(leve: Boolean) {
        val malha = if (leve) Malha.leve else Malha.cheia
        if (!::esfera.isInitialized || esfera.malha !== malha) esfera = Esfera(malha)
    }

    fun andar(dt: Float, fase: Fase, nivel: Float) {
        if (!::esfera.isInitialized) return
        esfera.andar(dt, fase, nivel)
        val k = 1 - exp(-dt / 0.13f)
        aneis += ((if (fase == Fase.ESPERA) 0.12f else 0.22f) - aneis) * k
        val pensa = fase == Fase.PENSANDO
        varre += ((if (pensa) 1f else 0f) - varre) * k
        giros[0] += dt * 360 / 120
        giros[1] -= dt * 360 / if (pensa) 6 else 40
        giros[2] += dt * 360 / 70
        giros[3] -= dt * 360 / if (pensa) 6 else 22
        giros[4] += dt * 360 / 30
        giros[5] += dt * 360 / 1.1f
        for (i in giros.indices) giros[i] %= 360f
    }
}

private const val LADO = 100f

/** O que depende só do tamanho e da cor. */
internal class Pinceis(tamanho: Size, escolhida: Color) {
    val cx = tamanho.width / 2
    val cy = tamanho.height / 2
    val lado = tamanho.minDimension
    /** Um ponto do desenho original, de 400 de lado. */
    val u = lado / 400
    val cor = escolhida.toArgb()
    val clara = misturar(cor, BRANCO, 0.5f)
    val quase = misturar(cor, BRANCO, 0.65f)

    private fun tinta(vararg paradas: Pair<Float, Int>) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            0f, 0f, LADO, IntArray(paradas.size) { paradas[it].second }, FloatArray(paradas.size) { paradas[it].first }, Shader.TileMode.CLAMP,
        )
        xfermode = SOMA
    }

    val halo = tinta(0f to com(cor, 0x55), 0.5f to com(cor, 0x18), 1f to com(cor, 0))
    val fumaca = tinta(0f to com(cor, 0x55), 0.55f to com(cor, 0x14), 1f to com(cor, 0))
    val clarao = tinta(0f to BRANCO, 0.3f to misturar(cor, BRANCO, 0.25f), 1f to com(cor, 0))
    val nucleo = tinta(
        0f to BRANCO, 0.25f to com(misturar(cor, BRANCO, 0.75f), 0xcc), 0.6f to com(cor, 0x55), 1f to com(cor, 0),
    )
    val lapis = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        xfermode = SOMA
    }
    val anel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = escolhida.toArgb()
    }
    val riscos = riscos(180, 187.5f, 196.5f)
    val marcos = riscos(12, 184f, 200f)

    private fun riscos(quantos: Int, de: Float, ate: Float) = FloatArray(quantos * 4).also { m ->
        for (i in 0 until quantos) {
            val a = i * 2 * PI / quantos
            m[i * 4] = (cos(a) * de * u).toFloat()
            m[i * 4 + 1] = (sin(a) * de * u).toFloat()
            m[i * 4 + 2] = (cos(a) * ate * u).toFloat()
            m[i * 4 + 3] = (sin(a) * ate * u).toFloat()
        }
    }

    private companion object {
        const val BRANCO = -1
        val SOMA = PorterDuffXfermode(PorterDuff.Mode.ADD)
        fun com(cor: Int, alfa: Int) = (cor and 0xffffff) or (alfa shl 24)
    }
}

private fun Paint.alfa(a: Float) = apply { alpha = (a * 255).toInt().coerceIn(0, 255) }

private fun DrawScope.desenhar(o: MotorOrbe, p: Pinceis) {
    if (p.lado < 8f) return
    drawIntoCanvas { tela ->
        val c = tela.nativeCanvas
        aneis(c, o, p)
        esfera(c, o.esfera, p)
    }
}

internal fun aneis(c: Canvas, o: MotorOrbe, p: Pinceis) {
    fun girado(i: Int, desenho: () -> Unit) {
        c.save()
        c.translate(p.cx, p.cy)
        c.rotate(o.giros[i])
        desenho()
        c.restore()
    }

    /** Arcos de [abre] a cada [passo] graus. O traço largo e fraco por baixo é o brilho. */
    fun arcos(i: Int, raio: Float, largura: Float, abre: Float, passo: Float, forca: Float) = girado(i) {
        val r = raio * p.u
        val area = RectF(-r, -r, r, r)
        for (volta in 0..1) {
            p.anel.strokeWidth = (largura + if (volta == 0) 7f else 0f) * p.u
            p.anel.alfa(forca * if (volta == 0) 0.22f else 1f)
            var a = 0f
            while (a < 359.5f) {
                c.drawArc(area, a, min(abre, 360 - a), false, p.anel)
                a += passo
            }
        }
    }

    girado(0) {
        p.anel.strokeWidth = 1.4f * p.u
        c.drawLines(p.riscos, p.anel.alfa(o.aneis * 0.55f))
        p.anel.strokeWidth = 2.5f * p.u
        c.drawLines(p.marcos, p.anel.alfa(o.aneis))
    }
    arcos(1, 172f, 2.5f, 96.6f, 119.9f, o.aneis)
    arcos(2, 156f, 7f, 14f, 18.95f, o.aneis * 0.3f)
    arcos(3, 140f, 1.5f, 85.9f, 180f, o.aneis)
    arcos(4, 124f, 3f, 27.7f, 90f, o.aneis * 0.8f)
    if (o.varre > 0.02f) arcos(5, 132f, 4f, 39f, 360f, o.varre * 0.9f)
}

internal fun esfera(c: Canvas, e: Esfera, p: Pinceis) {
    e.projetar(p.cx, p.cy, p.lado * 0.26f)
    val t = e.tempo
    val r = e.raio
    fun mancha(x: Float, y: Float, raio: Float, tinta: Paint, alfa: Float = 1f) {
        if (raio <= 0f) return
        c.save()
        c.translate(x, y)
        c.scale(raio / LADO, raio / LADO)
        c.drawCircle(0f, 0f, LADO, tinta.alfa(alfa))
        c.restore()
    }

    mancha(p.cx, p.cy, r * 1.25f, p.halo)
    for (i in 0 until 7) {
        val a = t * 0.00022f * (if (i % 2 == 1) 1 else -1) + i * 0.9f
        val d = r * 0.42f * (0.55f + 0.45f * sin(t * 0.0004f + i * 1.7f))
        mancha(e.cx + cos(a) * d, e.cy + sin(a) * d * 0.8f, r * (0.42f + 0.18f * sin(t * 0.0005f + i * 2) + e.voz * 0.15f), p.fumaca)
    }

    val fino = (r / 260).coerceAtLeast(0.6f)
    val l = p.lapis
    for (camada in 0..2) {
        if (e.malha.brilho) {
            l.color = p.cor
            l.strokeWidth = fino * (2.2f + camada * 0.8f)
            c.drawLines(e.linhas[camada], 0, e.usados[camada], l.alfa((0.10f + camada * 0.12f) * (0.8f + e.voz * 0.6f)))
        }
        l.color = if (camada == 2) p.clara else p.cor
        l.strokeWidth = fino * (0.45f + camada * 0.3f)
        c.drawLines(e.linhas[camada], 0, e.usados[camada], l.alfa((0.25f + camada * 0.25f) * (0.85f + e.voz * 0.5f)))
    }

    l.color = -1
    for (i in 0 until e.faiscas.size / 3) {
        val z = e.faiscas[i * 3 + 2]
        l.strokeWidth = (fino * (1.2f + z) * 2).coerceAtLeast(0.1f)
        c.drawPoint(e.faiscas[i * 3], e.faiscas[i * 3 + 1], l.alfa(0.35f + 0.25f * (z + 1)))
    }

    for (m in e.impulsos) {
        val ax = e.tela[m.a * 3]
        val ay = e.tela[m.a * 3 + 1]
        val dx = e.tela[m.b * 3] - ax
        val dy = e.tela[m.b * 3 + 1] - ay
        val u = m.u.coerceAtMost(1f)
        val u0 = (u - 0.8f).coerceAtLeast(0f)
        val perto = 0.55f + 0.225f * (e.tela[m.b * 3 + 2] + 1)
        l.color = p.cor
        l.strokeWidth = fino * 6
        c.drawLine(ax + dx * u0, ay + dy * u0, ax + dx * u, ay + dy * u, l.alfa(0.75f * perto))
        l.color = p.quase
        l.strokeWidth = fino * 2
        c.drawLine(ax + dx * u0, ay + dy * u0, ax + dx * u, ay + dy * u, l.alfa(0.95f * perto))
        l.color = -1
        l.strokeWidth = fino * 6.4f
        c.drawPoint(ax + dx * u, ay + dy * u, l.alfa(0.95f * perto))
    }
    for (i in e.clarao.indices) {
        val f = e.clarao[i]
        if (f > 0f) mancha(e.tela[i * 3], e.tela[i * 3 + 1], fino * 9 * f, p.clarao, f)
    }
    mancha(e.cx, e.cy, r * (0.22f + e.voz * 0.25f + 0.02f * sin(t / 500)), p.nucleo, 0.9f)
}
