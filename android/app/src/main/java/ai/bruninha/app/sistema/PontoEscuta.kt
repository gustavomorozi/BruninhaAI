package ai.bruninha.app.sistema

import ai.bruninha.app.AppBruninha
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Um pontinho na barra de cima, na borda ao lado da bateria: verde = esperando o nome, vermelho = parada ou em pausa.
 * O ícone que o Android põe ali não aceita cor; por isso é uma janelinha, que não recebe toque nenhum.
 * Do Android 12 em diante o verde é o do próprio sistema, que marca ali o microfone aberto: o daqui aparece só no vermelho,
 * porque com ele na tela o Android mantém uma notificação ("exibido sobre outros apps") que ninguém consegue desligar.
 * Se o Android encerrar o app, o ponto some junto: sem ponto também é "não está ouvindo".
 */
class PontoEscuta(private val app: AppBruninha, private val telas: StateFlow<Int>) {
    private var ponto: Ponto? = null
    private var gerente: WindowManager? = null

    fun observar() {
        app.escopo.launch {
            // As telas entram na conta porque a permissão de sobrepor é dada fora do app: na volta, tenta de novo.
            combine(app.guarda.ajustes, EscutaService.estado, telas) { a, e, _ -> if (a.pontoEscuta) e.escutando else null }
                .collectLatest {
                    if (it == null || it && Build.VERSION.SDK_INT >= 31) return@collectLatest tirar()
                    if (!it) delay(FIRME_MS) // trocar de estado passa por paradas de um instante
                    mostrar(it)
                }
        }
    }

    private fun mostrar(escutando: Boolean) {
        ponto?.let {
            it.escutando = escutando
            return
        }
        if (!Settings.canDrawOverlays(app)) return
        val contexto: Context = if (Build.VERSION.SDK_INT >= 30) {
            val tela = app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            app.createDisplayContext(tela).createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else {
            app
        }
        val densidade = contexto.resources.displayMetrics.density
        val janelas = contexto.getSystemService(WindowManager::class.java)
        val lado = (LADO * densidade).roundToInt()
        val p = LayoutParams(
            lado, lado, LayoutParams.TYPE_APPLICATION_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            @SuppressLint("RtlHardcoded") // a bateria fica à direita em português
            gravity = Gravity.TOP or Gravity.RIGHT
            x = (BORDA * densidade).roundToInt()
            y = (alturaDaBarra(contexto, janelas) - lado) / 2
            alpha = 0.8f // acima disso o Android descarta o toque no que está por baixo
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        }
        val novo = Ponto(contexto).also { it.escutando = escutando }
        runCatching { janelas.addView(novo, p) }.onSuccess {
            ponto = novo
            gerente = janelas
        }
    }

    private fun tirar() {
        val v = ponto ?: return
        ponto = null
        runCatching { gerente?.removeView(v) }
    }

    @SuppressLint("InternalInsetResource", "DiscouragedApi") // antes do Android 11 não há outro jeito
    private fun alturaDaBarra(c: Context, janelas: WindowManager): Int {
        if (Build.VERSION.SDK_INT >= 30) {
            return janelas.maximumWindowMetrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        }
        val id = c.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id != 0) c.resources.getDimensionPixelSize(id) else (24 * c.resources.displayMetrics.density).roundToInt()
    }

    private class Ponto(c: Context) : View(c) {
        private val tinta = Paint(Paint.ANTI_ALIAS_FLAG)
        /** Num vídeo em tela cheia a barra some, e o ponto vai com ela. */
        private var barra = true

        var escutando = false
            set(v) {
                if (field == v) return
                field = v
                invalidate()
            }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
            if (Build.VERSION.SDK_INT >= 30) {
                barra = insets.isVisible(WindowInsets.Type.statusBars())
                invalidate()
            }
            return insets
        }

        override fun onDraw(canvas: Canvas) {
            if (!barra) return
            tinta.color = if (escutando) VERDE else VERMELHO
            canvas.drawCircle(width / 2f, height / 2f, width / 2f, tinta)
        }
    }

    private companion object {
        const val FIRME_MS = 3_000L
        const val LADO = 6
        const val BORDA = 2
        const val VERDE = 0xFF2FD574.toInt()
        const val VERMELHO = 0xFFFF3B3B.toInt()
    }
}
