package ai.bruninha.app.sistema

import ai.bruninha.app.AppBruninha
import ai.bruninha.app.nucleo.Fase
import ai.bruninha.app.ui.MotorOrbe
import ai.bruninha.app.ui.Paleta
import ai.bruninha.app.ui.Pinceis
import ai.bruninha.app.ui.aneis
import ai.bruninha.app.ui.corDoHex
import ai.bruninha.app.ui.esfera
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toArgb
import kotlin.math.min
import androidx.compose.ui.graphics.Color as Cor

/** O fundo do app como papel de parede: grade, a cor escolhida e o orbe se mexendo. Só desenha, sem ouvir nada. */
class PapelDeParede : WallpaperService() {
    override fun onCreateEngine(): Engine = Desenho()

    private inner class Desenho : Engine() {
        private val tela = Handler(Looper.getMainLooper())
        private val energia = getSystemService(PowerManager::class.java)
        private val orbe = MotorOrbe().apply { escolher(true) } // a malha leve poupa bateria
        private var visivel = false
        private var antes = 0L
        private var largura = 0
        private var altura = 0
        private var fundo: Fundo? = null
        private val quadro = Runnable { desenhar() }

        override fun onVisibilityChanged(visible: Boolean) {
            visivel = visible
            antes = 0L
            tela.removeCallbacks(quadro)
            if (visible) desenhar()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            largura = width
            altura = height
            fundo = null
            tela.removeCallbacks(quadro)
            if (visivel) desenhar()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visivel = false
            tela.removeCallbacks(quadro)
        }

        override fun onDestroy() {
            visivel = false
            tela.removeCallbacks(quadro)
        }

        private fun desenhar() {
            if (!visivel || largura <= 0 || altura <= 0) return
            val inicio = SystemClock.uptimeMillis()
            // Economia de bateria ou animações desligadas: a figura fica parada.
            val parado = energia.isPowerSaveMode ||
                Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
            val cor = corDoHex((application as AppBruninha).guarda.ajustes.value.cor)
            val f = fundo?.takeIf { it.cor == cor } ?: Fundo(cor).also { fundo = it }
            val dt = if (antes == 0L) 0.042f else min((inicio - antes) / 1000f, 0.1f)
            antes = inicio
            if (!parado) orbe.andar(dt, Fase.ESPERA, 0f) else orbe.andar(0f, Fase.ESPERA, 0f)
            val alvo = surfaceHolder
            val c = runCatching { alvo.lockHardwareCanvas() }.getOrNull()
            if (c != null) {
                try {
                    f.pintar(c)
                } finally {
                    runCatching { alvo.unlockCanvasAndPost(c) }
                }
            }
            tela.removeCallbacks(quadro)
            // ~24 quadros por segundo; parado, só confere de tempos em tempos se voltou ao normal.
            val espera = if (parado) 5_000L else (42L - (SystemClock.uptimeMillis() - inicio)).coerceAtLeast(8L)
            tela.postDelayed(quadro, espera)
        }

        /** O que depende só da cor e do tamanho. */
        private inner class Fundo(val cor: Int) {
            private val p = Paleta(Cor(cor))
            private val lado = min(largura, altura) * 0.82f
            private val pinceis = Pinceis(Size(lado, lado), p.cor)
            private val raio = (altura * 0.78f).coerceAtLeast(1f)
            private val luz = Paint().apply {
                shader = RadialGradient(
                    largura / 2f, altura * 0.45f, raio,
                    intArrayOf(p.centro.toArgb(), p.meio.toArgb(), Color.BLACK), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
                )
            }
            private val fio = Paint().apply {
                strokeWidth = resources.displayMetrics.density
                val aceso = p.acento.copy(alpha = 0.07f).toArgb()
                shader = RadialGradient(
                    largura / 2f, altura / 2f, raio,
                    intArrayOf(aceso, aceso, Color.TRANSPARENT), floatArrayOf(0f, 0.25f, 0.8f), Shader.TileMode.CLAMP,
                )
            }

            fun pintar(c: Canvas) {
                c.drawColor(Color.BLACK)
                c.drawRect(0f, 0f, largura.toFloat(), altura.toFloat(), luz)
                val passo = 56 * resources.displayMetrics.density
                var x = passo
                while (x < largura) {
                    c.drawLine(x, 0f, x, altura.toFloat(), fio)
                    x += passo
                }
                var y = passo
                while (y < altura) {
                    c.drawLine(0f, y, largura.toFloat(), y, fio)
                    y += passo
                }
                c.save()
                c.translate((largura - lado) / 2, altura * 0.45f - lado / 2)
                aneis(c, orbe, pinceis)
                esfera(c, orbe.esfera, pinceis)
                c.restore()
            }
        }
    }

    companion object {
        /** A tela do Android que mostra a prévia e põe este papel de parede. */
        fun escolher(c: Context) = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(c, PapelDeParede::class.java))
    }
}
