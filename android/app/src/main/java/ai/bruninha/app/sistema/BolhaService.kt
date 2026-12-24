package ai.bruninha.app.sistema

import ai.bruninha.app.AppBruninha
import ai.bruninha.app.TelaInicial
import ai.bruninha.app.R
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Botão flutuante sobre os outros aplicativos. Não usa o microfone: o toque abre a
 * [AssistenteActivity], e é ela, visível, que ouve.
 */
class BolhaService : Service() {
    private val app get() = application as AppBruninha
    private val principal = Handler(Looper.getMainLooper())

    private val contexto: Context by lazy {
        if (Build.VERSION.SDK_INT >= 30) {
            val tela = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            createDisplayContext(tela).createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else {
            this
        }
    }
    private val janelas by lazy { contexto.getSystemService(WindowManager::class.java) }
    private val lugar by lazy { getSharedPreferences("bolha", MODE_PRIVATE) }

    private var botao: Botao? = null
    private var alvo: Alvo? = null
    private var observacao: Job? = null
    private val permissaoMudou = AppOpsManager.OnOpChangedListener { _, _ ->
        // O aviso chega antes de a permissão nova valer.
        principal.postDelayed({ if (!Settings.canDrawOverlays(this)) stopSelf() }, 500)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(AppOpsManager::class.java)
            .startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, permissaoMudou)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Primeiro o primeiro plano: quem chamou startForegroundService exige isto mesmo para parar.
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(AVISO, aviso(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(AVISO, aviso())
            }
        } catch (_: Exception) {
            // ForegroundServiceStartNotAllowedException (religado em segundo plano): volta ao abrir o app.
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == DESLIGAR) {
            desligar()
            return START_NOT_STICKY
        }
        if (!app.guarda.ajustes.value.bolha || !Settings.canDrawOverlays(this) || !mostrar()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (observacao == null) {
            observacao = app.escopo.launch {
                app.guarda.ajustes.collect {
                    if (!it.bolha) {
                        stopSelf()
                    } else {
                        botao?.cor = corDoTema(it.cor)
                        botao?.contentDescription = "Abrir ${it.nome}"
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        observacao?.cancel()
        principal.removeCallbacksAndMessages(null)
        getSystemService(AppOpsManager::class.java).stopWatchingMode(permissaoMudou)
        esconderAlvo()
        botao?.let(::tirar)
        botao = null
        super.onDestroy()
    }

    private fun desligar() {
        app.guarda.mudar { it.copy(bolha = false) }
        stopSelf()
    }

    private fun aviso(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CANAL, "Botão flutuante", NotificationManager.IMPORTANCE_LOW),
        )
        val abrir = PendingIntent.getActivity(
            this, 0, Intent(this, TelaInicial::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val parar = PendingIntent.getService(
            this, 1, Intent(this, BolhaService::class.java).setAction(DESLIGAR), PendingIntent.FLAG_IMMUTABLE,
        )
        val icone = Icon.createWithResource(this, R.drawable.ic_notificacao)
        return Notification.Builder(this, CANAL)
            .setSmallIcon(icone)
            .setContentTitle("Botão flutuante ligado")
            .setContentIntent(abrir)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(icone, "Desligar", parar).build())
            .build()
    }

    // -- janelas --------------------------------------------------------------

    private fun dp(v: Int) = (v * contexto.resources.displayMetrics.density).roundToInt()

    private fun parametros(tamanho: Int, extra: Int = 0) = LayoutParams(
        tamanho,
        tamanho,
        LayoutParams.TYPE_APPLICATION_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or extra,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        if (Build.VERSION.SDK_INT >= 30) {
            // Coordenadas da tela inteira; barras e recortes são descontados em area().
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
    }

    /** Parte da tela livre de barras e recortes. */
    private fun area(): Rect {
        if (Build.VERSION.SDK_INT >= 30) {
            val m = janelas.currentWindowMetrics
            val i = m.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            return Rect(i.left, i.top, m.bounds.width() - i.right, m.bounds.height() - i.bottom)
        }
        val t = contexto.resources.displayMetrics
        return Rect(0, dp(24), t.widthPixels, t.heightPixels)
    }

    private fun mostrar(): Boolean {
        if (botao != null) return true
        val novo = Botao(contexto).apply {
            val a = app.guarda.ajustes.value
            cor = corDoTema(a.cor)
            contentDescription = "Abrir ${a.nome}"
            setOnClickListener { abrirPainel() }
        }
        val p = parametros(dp(TAMANHO))
        posicionar(p)
        novo.setOnTouchListener(Arraste(p))
        novo.aoGirar = {
            novo.post {
                if (novo.isAttachedToWindow) {
                    posicionar(p)
                    janelas.updateViewLayout(novo, p)
                }
            }
        }
        return try {
            janelas.addView(novo, p)
            botao = novo
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Encostado na borda lembrada, na mesma altura relativa (vale após girar a tela). */
    private fun posicionar(p: LayoutParams) {
        val a = area()
        p.x = if (lugar.getBoolean("direita", true)) a.right - p.width else a.left
        p.y = a.top + (lugar.getFloat("altura", 0.4f).coerceIn(0f, 1f) * (a.height() - p.height)).roundToInt()
    }

    private fun tirar(v: View) {
        if (v.isAttachedToWindow) janelas.removeView(v)
    }

    private fun mostrarAlvo() {
        if (alvo != null) return
        val novo = Alvo(contexto)
        val a = area()
        val p = parametros(dp(ALVO), LayoutParams.FLAG_NOT_TOUCHABLE).apply {
            x = a.centerX() - width / 2
            y = a.bottom - height - dp(MARGEM_ALVO)
        }
        runCatching {
            janelas.addView(novo, p)
            alvo = novo
        }
    }

    private fun esconderAlvo() {
        alvo?.let(::tirar)
        alvo = null
    }

    private fun sobreOAlvo(p: LayoutParams): Boolean {
        val a = area()
        val dx = p.x + p.width / 2 - a.centerX()
        val dy = p.y + p.height / 2 - (a.bottom - dp(MARGEM_ALVO) - dp(ALVO) / 2)
        return hypot(dx.toFloat(), dy.toFloat()) < dp(ALVO) * 0.75f
    }

    private fun abrirPainel() {
        Sistema.marcarToque()
        runCatching {
            startActivity(Intent(this, AssistenteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private inner class Arraste(private val p: LayoutParams) : View.OnTouchListener {
        private var toqueX = 0f
        private var toqueY = 0f
        private var origemX = 0
        private var origemY = 0
        private var arrastando = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    toqueX = e.rawX
                    toqueY = e.rawY
                    origemX = p.x
                    origemY = p.y
                    arrastando = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - toqueX
                    val dy = e.rawY - toqueY
                    if (!arrastando && hypot(dx, dy) > ViewConfiguration.get(contexto).scaledTouchSlop) {
                        arrastando = true
                        mostrarAlvo()
                    }
                    if (arrastando && v.isAttachedToWindow) {
                        val a = area()
                        p.x = (origemX + dx.roundToInt()).coerceIn(a.left, a.right - p.width)
                        p.y = (origemY + dy.roundToInt()).coerceIn(a.top, a.bottom - p.height)
                        janelas.updateViewLayout(v, p)
                        alvo?.ativo = sobreOAlvo(p)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val soltou = e.actionMasked == MotionEvent.ACTION_UP
                    esconderAlvo()
                    if (!arrastando) {
                        if (soltou) v.performClick()
                    } else if (soltou && sobreOAlvo(p)) {
                        desligar()
                    } else if (v.isAttachedToWindow) {
                        val a = area()
                        val livre = (a.height() - p.height).coerceAtLeast(1)
                        lugar.edit()
                            .putBoolean("direita", p.x + p.width / 2 > a.centerX())
                            .putFloat("altura", (p.y - a.top).toFloat() / livre)
                            .apply()
                        posicionar(p)
                        janelas.updateViewLayout(v, p)
                    }
                }
            }
            return true
        }
    }

    private class Botao(context: Context) : View(context) {
        var cor = Color.BLUE
            set(valor) {
                field = valor
                invalidate()
            }
        var aoGirar: () -> Unit = {}
        private val tinta = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onConfigurationChanged(newConfig: Configuration) {
            super.onConfigurationChanged(newConfig)
            aoGirar()
        }

        override fun onDraw(canvas: Canvas) {
            val c = width / 2f
            tinta.style = Paint.Style.FILL
            tinta.color = cor
            canvas.drawCircle(c, c, c, tinta)
            tinta.color = Color.WHITE
            canvas.drawCircle(c, c, c * 0.22f, tinta)
            tinta.style = Paint.Style.STROKE
            tinta.strokeWidth = c * 0.09f
            canvas.drawCircle(c, c, c * 0.52f, tinta)
        }
    }

    /** O "X" de baixo: soltar o botão nele desliga. */
    private class Alvo(context: Context) : View(context) {
        var ativo = false
            set(valor) {
                if (field != valor) {
                    field = valor
                    invalidate()
                }
            }
        private val tinta = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            val c = width / 2f
            tinta.style = Paint.Style.FILL
            tinta.color = if (ativo) 0xCCD32F2F.toInt() else 0x99000000.toInt()
            canvas.drawCircle(c, c, c, tinta)
            tinta.style = Paint.Style.STROKE
            tinta.strokeCap = Paint.Cap.ROUND
            tinta.strokeWidth = c * 0.08f
            tinta.color = Color.WHITE
            val r = c * 0.3f
            canvas.drawLine(c - r, c - r, c + r, c + r, tinta)
            canvas.drawLine(c - r, c + r, c + r, c - r, tinta)
        }
    }

    private companion object {
        const val CANAL = "bolha"
        const val AVISO = 900_001 // longe dos números dos lembretes
        const val DESLIGAR = "ai.bruninha.app.DESLIGAR_BOLHA"
        const val TAMANHO = 56
        const val ALVO = 72
        const val MARGEM_ALVO = 24
    }
}
