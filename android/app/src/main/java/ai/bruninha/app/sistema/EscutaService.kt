package ai.bruninha.app.sistema

import ai.bruninha.app.AppBruninha
import ai.bruninha.app.TelaInicial
import ai.bruninha.app.R
import ai.bruninha.app.escuta.Amostra
import ai.bruninha.app.escuta.CadastroVoz
import ai.bruninha.app.escuta.DetectaFala
import ai.bruninha.app.escuta.Dito
import ai.bruninha.app.escuta.ModeloVoz
import ai.bruninha.app.escuta.ModeloVozDono
import ai.bruninha.app.escuta.MotorNome
import ai.bruninha.app.escuta.MotorVosk
import ai.bruninha.app.escuta.NomeOuvido
import ai.bruninha.app.escuta.Veredito
import ai.bruninha.app.escuta.VozDono
import ai.bruninha.app.escuta.certeza
import ai.bruninha.app.nucleo.Fase
import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.distinctUntilChanged

/** [texto] aparece nos ajustes: nunca o que foi ouvido. */
enum class EstadoEscuta(val texto: String) {
    DESLIGADA("Desligada"),
    ABRINDO("Preparando"),
    OUVINDO("Esperando o nome"),
    OCUPADA("Em pausa enquanto a conversa acontece"),
    LIGACAO("Em pausa por causa de uma ligação"),
    BLOQUEADO("Em pausa com a tela bloqueada"),
    ECONOMIA("Em pausa pela economia de bateria do celular"),
    SEM_MICROFONE("O microfone não está disponível. Tentando de novo"),
    FALHOU("Não consegui abrir o reconhecimento no celular"),
    ;

    /** Durante a conversa também: quem chamou está sendo ouvido. */
    val escutando get() = this == OUVINDO || this == OCUPADA
}

/** O que o teste da tela ouviu. */
data class OuvidoNoTeste(val texto: String, val nome: Boolean)

/** Uma fala ouvida para o cadastro ou o teste da voz; [amostra] null = não deu para medir. */
class VozOuvida(val amostra: Amostra?)

/**
 * Fica com o microfone aberto à espera do nome. O som é reconhecido aqui mesmo: não é gravado, não sai do
 * celular e não vai para log. Só depois do nome a conversa comum começa, por [aoChamar].
 */
class EscutaService : Service() {
    private val app get() = application as AppBruninha
    private val principal = Handler(Looper.getMainLooper())
    private var observacoes: List<Job> = emptyList()
    private var trabalho: Thread? = null

    @Volatile private var ativo = true
    @Volatile private var ocupada = false
    @Volatile private var gravador: AudioRecord? = null
    @Volatile private var nome = NomeOuvido("")
    /** Última resposta falada, para não se ouvir. */
    @Volatile private var falado = ""
    /** Ela está falando e pode ser interrompida: o microfone fica aberto, e o que soa como ela mesma não conta. */
    @Volatile private var falando = false
    @Volatile private var calouEm = Long.MIN_VALUE / 2
    /** Voz dos pedaços já ouvidos da fala atual; só na thread da escuta. */
    private var vozDaFala: Amostra? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Primeiro o primeiro plano: quem chamou startForegroundService exige isto mesmo para parar.
        val aviso = aviso()
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(AVISO, aviso, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(AVISO, aviso)
            }
        } catch (_: Exception) {
            // Religado pelo Android em segundo plano: o microfone só volta com um toque da pessoa.
            stopSelf()
            lembrar(this)
            return START_NOT_STICKY
        }
        if (intent?.action == DESLIGAR) desligar(this)
        if (!app.guarda.ajustes.value.porNome || !temMicrofone(this) || !ModeloVoz.pronto(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java).cancel(LEMBRETE)
        if (trabalho == null) {
            observar()
            trabalho = thread(name = "escuta-nome") { synchronized(UM_POR_VEZ) { trabalhar() } }
        }
        return START_STICKY
    }

    private fun observar() {
        observacoes = listOf(
            app.escopo.launch {
                app.guarda.ajustes.collect {
                    if (it.porNome) nome = NomeOuvido(it.nome, it.apelidos, it.sensibilidade) else stopSelf()
                }
            },
            app.escopo.launch {
                // O volume muda muitas vezes por segundo e não interessa aqui.
                app.assistente.estado.distinctUntilChanged { x, y -> x.fase == y.fase && x.mensagens.size == y.mensagens.size }.collect { e ->
                    if (e.fase == Fase.FALANDO) falado = e.mensagens.lastOrNull()?.texto.orEmpty()
                    // Se a resposta cita o nome, ela se interromperia sozinha.
                    val antes = falando
                    falando = e.fase == Fase.FALANDO && app.guarda.ajustes.value.interromper && !nome.tem(falado)
                    val agora = e.fase != Fase.ESPERA && !falando
                    if (!agora && (ocupada || antes && !falando)) calouEm = SystemClock.elapsedRealtime()
                    ocupada = agora
                    // Na hora: o reconhecimento da conversa vai abrir o microfone em seguida.
                    if (agora) runCatching { gravador?.stop() }
                }
            },
        )
    }

    override fun onDestroy() {
        ativo = false
        observacoes.forEach { it.cancel() }
        runCatching { gravador?.stop() }
        trabalho?.interrupt()
        if (_estado.value != EstadoEscuta.FALHOU) _estado.value = EstadoEscuta.DESLIGADA // a tela mostra o motivo
        super.onDestroy()
    }

    // -- na thread própria -------------------------------------------------------

    @SuppressLint("WakelockTimeout") // vale enquanto a escuta estiver ligada
    private fun trabalhar() {
        val acordado = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bruninha:nome")
        acordado.setReferenceCounted(false)
        var motor: MotorNome? = null
        var pausadaDesde = 0L
        try {
            while (ativo) {
                val pausa = pausa()
                if (pausa != null) {
                    avisar(pausa)
                    val agora = SystemClock.elapsedRealtime()
                    if (pausadaDesde == 0L) pausadaDesde = agora
                    // Estas duas só acabam com a pessoa mexendo no celular: até lá, ele pode dormir.
                    if (pausa == EstadoEscuta.BLOQUEADO || pausa == EstadoEscuta.ECONOMIA) {
                        if (agora - pausadaDesde > SOLTA_MODELO_MS) {
                            motor?.close()
                            motor = null
                        }
                        acordado.soltar()
                    }
                    Thread.sleep(ENTRE_CONFERENCIAS_MS)
                    continue
                }
                pausadaDesde = 0L
                runCatching { acordado.acquire() }
                val pronto = motor ?: run {
                    avisar(EstadoEscuta.ABRINDO)
                    try {
                        MotorVosk(ModeloVoz.pasta(this)).also { motor = it }
                    } catch (e: IOException) {
                        ModeloVoz.apagar(this) // estragado: ao ligar de novo, baixa outro
                        throw e
                    }
                }
                if (!escutar(pronto)) {
                    avisar(EstadoEscuta.SEM_MICROFONE)
                    Thread.sleep(SEM_MICROFONE_MS)
                }
            }
        } catch (_: InterruptedException) {
            // desligada
        } catch (_: Throwable) { // inclui UnsatisfiedLinkError, se a biblioteca não servir neste aparelho
            if (ativo) {
                avisar(EstadoEscuta.FALHOU)
                principal.post { stopSelf() }
            }
        } finally {
            runCatching { motor?.close() }
            acordado.soltar()
        }
    }

    private fun PowerManager.WakeLock.soltar() {
        if (isHeld) runCatching { release() }
    }

    /** null = pode ouvir. */
    private fun pausa(): EstadoEscuta? = when {
        ocupada || SystemClock.elapsedRealtime() - calouEm < FOLGA_MS -> EstadoEscuta.OCUPADA
        getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL -> EstadoEscuta.LIGACAO
        !app.guarda.ajustes.value.casaBloqueada && getSystemService(KeyguardManager::class.java).isKeyguardLocked -> EstadoEscuta.BLOQUEADO
        getSystemService(PowerManager::class.java).isPowerSaveMode -> EstadoEscuta.ECONOMIA
        else -> null
    }

    /** Ouve até precisar pausar ou alguém chamar. false = o microfone não abriu ou parou de responder. */
    private fun escutar(motor: MotorNome): Boolean {
        val g = abrirMicrofone() ?: return false
        try {
            gravador = g
            if (ocupada || !ativo) return true // mudou enquanto abria
            prepararVoz(motor)
            motor.procurar(nome.gramatica)
            vozDaFala = null
            g.startRecording()
            if (g.recordingState != AudioRecord.RECORDSTATE_RECORDING) return false
            avisar(EstadoEscuta.OUVINDO)
            val fala = DetectaFala()
            val antes = ArrayDeque<ShortArray>()
            val bloco = ShortArray(AMOSTRAS)
            var conferir = 0
            while (ativo && !ocupada) {
                val n = g.read(bloco, 0, bloco.size)
                if (n <= 0) return ocupada || !ativo
                val falava = fala.falando
                val acabou = fala.bloco(DetectaFala.volume(bloco, n), n * 1000 / MotorVosk.TAXA)
                if (!fala.falando && !acabou) {
                    // O começo do nome costuma ser baixo: guarda o último meio segundo, só na memória.
                    antes.addLast(bloco.copyOf(n))
                    if (antes.size > BLOCOS_ANTES) antes.removeFirst()
                } else {
                    if (!falava) while (antes.isNotEmpty()) antes.removeFirst().let { b -> motor.ouvir(b, b.size) }
                    val frase = motor.ouvir(bloco, n)
                    if (frase != null && decidir(frase)) return true
                    if (acabou) {
                        motor.terminar()?.let { if (decidir(it)) return true }
                        if (SystemClock.elapsedRealtime() < vozAte) _vozOuvida.value = VozOuvida(vozDaFala)
                        vozDaFala = null
                    }
                }
                if (++conferir >= BLOCOS_ENTRE_CONFERENCIAS) {
                    conferir = 0
                    if (pausa() != null) return true
                    if (!fala.falando) { // o nome e a voz podem ter mudado nos ajustes
                        prepararVoz(motor)
                        motor.procurar(nome.gramatica)
                    }
                }
            }
            return true
        } finally {
            gravador = null
            runCatching { g.stop() }
            g.release()
            // Joga fora o resto da frase, para não emendar com a próxima.
            motor.terminar()
        }
    }

    /** O modelo de falante só ocupa memória e processador quando serve: cadastrando, ou filtrando com voz cadastrada. */
    private fun prepararVoz(motor: MotorNome) {
        val quer = SystemClock.elapsedRealtime() < vozAte || app.guarda.ajustes.value.soDono && CadastroVoz.ler(this) != null
        try {
            motor.falante(if (quer && ModeloVozDono.pronto(this)) ModeloVozDono.pasta(this) else null)
        } catch (_: IOException) {
            ModeloVozDono.apagar(this) // estragado: a tela volta a oferecer baixar
        }
    }

    @SuppressLint("MissingPermission") // conferida antes de ligar; se a pessoa tirar depois, dá erro e tenta de novo
    private fun abrirMicrofone(): AudioRecord? = try {
        val minimo = AudioRecord.getMinBufferSize(MotorVosk.TAXA, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val g = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, MotorVosk.TAXA, AudioFormat.CHANNEL_IN_MONO,
            // Dois segundos de folga: o modelo pode atrasar um pouco sem perder som.
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minimo, MotorVosk.TAXA * 2 * 2),
        )
        if (g.state == AudioRecord.STATE_INITIALIZED) g else null.also { g.release() }
    } catch (_: Exception) {
        null
    }

    /** true = chamou, e o microfone deve ser solto. */
    private fun decidir(dito: Dito): Boolean {
        val voz = VozDono.juntar(vozDaFala, dito.voz)
        vozDaFala = voz
        if (SystemClock.elapsedRealtime() < vozAte) return false // cadastrando: nada é chamado
        if (SystemClock.elapsedRealtime() < testeAte) {
            _teste.value = OuvidoNoTeste(dito.texto, nome.soa(dito) || nome.tem(dito.texto))
            return false
        }
        var certeza = dito.certeza
        val pedido = nome.chamado(dito.texto) ?: nome.chamadoPeloSom(dito)?.let { p ->
            certeza = p.certeza()
            p.joinToString(" ") { it.texto }
        } ?: return false
        // Sem cadastro ou sem modelo, atende como sempre.
        val cadastro = if (app.guarda.ajustes.value.soDono && ModeloVozDono.pronto(this)) CadastroVoz.ler(this) else null
        val quem = cadastro?.let { VozDono.julgar(it, voz, CadastroVoz.rigor(this)) }
        if (quem == Veredito.OUTRO) return false
        if ((falando || SystemClock.elapsedRealtime() - calouEm < ECO_MS) && NomeOuvido.eEco(dito.texto, falado)) return false
        // Este reconhecedor é pequeno e erra bastante: na dúvida, a conversa comum ouve o pedido de novo.
        // Curto demais para saber quem é: atende, mas não aproveita o pedido ouvido aqui.
        val junto = pedido.takeIf { it.isNotBlank() && certeza >= CERTEZA_DO_PEDIDO && quem != Veredito.CURTO }
        calouEm = SystemClock.elapsedRealtime() // segura o microfone fechado até a conversa começar
        principal.postDelayed({ if (ativo) aoChamar(junto) }, SOLTAR_MS)
        return true
    }

    // -- notificação ---------------------------------------------------------------

    private fun avisar(novo: EstadoEscuta) {
        if (!ativo || _estado.value == novo) return
        _estado.value = novo // sem tocar na notificação: quem a dispensou não a quer de volta
    }

    /** O Android exige este aviso para abrir o microfone sem tela. Dá para dispensar ou esconder de vez ([telaDoAviso]). */
    private fun aviso(): Notification {
        criarCanal(this)
        val parar = PendingIntent.getService(
            this, 11, Intent(this, EscutaService::class.java).setAction(DESLIGAR), PendingIntent.FLAG_IMMUTABLE,
        )
        val icone = Icon.createWithResource(this, R.drawable.ic_notificacao)
        return Notification.Builder(this, CANAL)
            .setSmallIcon(icone)
            .setContentTitle("Chamar pelo nome")
            .setContentText("Esperando o nome")
            .setContentIntent(abrirApp(this))
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(icone, "Desligar", parar).build())
            .build()
    }

    companion object {
        /** Só dos avisos que o Android obriga a ter; o nome é antigo para quem já o escondeu não o ver voltar. */
        const val CANAL = "escuta"
        private const val CANAL_PAROU = "escuta-parou"
        private const val AVISO = 900_021 // longe dos números dos lembretes
        private const val LEMBRETE = 900_022
        private const val DESLIGAR = "ai.bruninha.app.DESLIGAR_ESCUTA"

        private const val AMOSTRAS = MotorVosk.TAXA / 10 // 100 ms
        private const val BLOCOS_ANTES = 5
        private const val BLOCOS_ENTRE_CONFERENCIAS = 10
        private const val ENTRE_CONFERENCIAS_MS = 500L
        private const val SEM_MICROFONE_MS = 5_000L
        /** Entre a conversa terminar e voltar a ouvir: o fim da voz dela ainda ecoa. */
        private const val FOLGA_MS = 1_200L
        private const val ECO_MS = 5_000L
        private const val SOLTAR_MS = 150L
        private const val SOLTA_MODELO_MS = 60_000L
        // ponytail: valor inicial, sem medição; ajustar com fala real no aparelho.
        private const val CERTEZA_DO_PEDIDO = 0.8f

        /** O modelo não aceita dois donos: ao desligar e ligar depressa, o novo espera o antigo sair. */
        private val UM_POR_VEZ = Any()

        /** Na thread principal. Recebe o pedido dito junto com o nome, ou null se é para ouvir. Definida no AppBruninha. */
        @Volatile var aoChamar: (pedidoJunto: String?) -> Unit = {}

        private val _estado = MutableStateFlow(EstadoEscuta.DESLIGADA)
        val estado: StateFlow<EstadoEscuta> = _estado
        /** O serviço está de pé, então o microfone pode reabrir mesmo sem tela. */
        val ouvindo get() = _estado.value != EstadoEscuta.DESLIGADA && _estado.value != EstadoEscuta.FALHOU
        private val _teste = MutableStateFlow<OuvidoNoTeste?>(null)
        /** Só na memória e só durante o teste. */
        val teste: StateFlow<OuvidoNoTeste?> = _teste
        @Volatile private var testeAte = 0L

        /** Durante o teste o nome não chama a assistente: só aparece na tela. */
        fun testar(ms: Long) {
            _teste.value = null
            testeAte = SystemClock.elapsedRealtime() + ms
        }

        fun pararTeste() {
            testeAte = 0L
            _teste.value = null
        }

        private val _vozOuvida = MutableStateFlow<VozOuvida?>(null)
        /** Só na memória e só durante o cadastro ou o teste da voz. */
        val vozOuvida: StateFlow<VozOuvida?> = _vozOuvida
        @Volatile private var vozAte = 0L

        /** Por [ms], cada fala vai para [vozOuvida] em vez de chamar a assistente. */
        fun ouvirVoz(ms: Long) {
            _vozOuvida.value = null
            vozAte = SystemClock.elapsedRealtime() + ms
        }

        fun pararVoz() {
            vozAte = 0L
            _vozOuvida.value = null
        }

        fun temMicrofone(c: Context) =
            c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        /** Só com o app na tela ou pelo assistente completo: fora disso o Android recusa o microfone. false = falta algo ou foi recusado. */
        fun ligar(c: Context): Boolean {
            if (!temMicrofone(c) || !ModeloVoz.pronto(c)) return false
            (c.applicationContext as AppBruninha).guarda.mudar { if (it.porNome) it else it.copy(porNome = true) }
            return try {
                c.startForegroundService(Intent(c, EscutaService::class.java))
                true
            } catch (_: Exception) {
                false // ForegroundServiceStartNotAllowedException
            }
        }

        /** Chamada pelo assistente completo, a quem o Android deixa abrir o microfone sem tela. */
        fun voltar(c: Context) {
            val quer = (c.applicationContext as AppBruninha).guarda.ajustes.value.porNome
            if (quer && !ouvindo && !ligar(c)) lembrar(c)
        }

        /** Só muda a preferência: o serviço a observa e para sozinho. */
        fun desligar(c: Context) {
            (c.applicationContext as AppBruninha).guarda.mudar { it.copy(porNome = false) }
            c.getSystemService(NotificationManager::class.java).cancel(LEMBRETE)
        }

        /**
         * Depois de reiniciar o celular, atualizar o app ou o Android encerrar a escuta: o microfone não pode
         * voltar sozinho, mas o toque numa notificação conta como a pessoa ligando.
         */
        fun lembrar(c: Context) {
            val app = c.applicationContext as AppBruninha
            if (!app.guarda.ajustes.value.porNome || !temMicrofone(c) || !ModeloVoz.pronto(c)) return
            // Canal próprio: quem esconde o aviso de sempre ainda precisa saber que ela parou.
            c.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CANAL_PAROU, "A escuta parou", NotificationManager.IMPORTANCE_LOW))
            val ligar = PendingIntent.getForegroundService(
                c, 12, Intent(c, EscutaService::class.java), PendingIntent.FLAG_IMMUTABLE,
            )
            val n = Notification.Builder(c, CANAL_PAROU)
                .setSmallIcon(Icon.createWithResource(c, R.drawable.ic_notificacao))
                .setContentTitle("A escuta pelo nome parou")
                .setContentText("Toque para voltar a ouvir")
                .setContentIntent(ligar)
                .setAutoCancel(true)
                .build()
            runCatching { c.getSystemService(NotificationManager::class.java).notify(LEMBRETE, n) }
        }

        fun avisoEscondido(c: Context): Boolean {
            val avisos = c.getSystemService(NotificationManager::class.java)
            return !avisos.areNotificationsEnabled() ||
                avisos.getNotificationChannel(CANAL)?.importance == NotificationManager.IMPORTANCE_NONE
        }

        /** Só a pessoa pode esconder o aviso de um microfone aberto; a escuta continua sem ele. */
        fun telaDoAviso(c: Context): Intent {
            criarCanal(c)
            return Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, CANAL)
        }

        private fun abrirApp(c: Context) =
            PendingIntent.getActivity(c, 10, Intent(c, TelaInicial::class.java), PendingIntent.FLAG_IMMUTABLE)

        fun criarCanal(c: Context) = c.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CANAL, "Aviso fixo do Android", NotificationManager.IMPORTANCE_LOW))
    }
}
