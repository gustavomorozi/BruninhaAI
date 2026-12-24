package ai.bruninha.app.voz

import ai.bruninha.app.base.Acesso
import ai.bruninha.app.base.Casa
import ai.bruninha.app.base.Escuta
import ai.bruninha.app.base.FalhaCasa
import ai.bruninha.app.base.Ouvido
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Modo satélite: grava aqui e a casa (Assist) transcreve. */
class OuvidoCasa(
    private val casa: Casa,
    private val acesso: () -> Acesso?,
    private val escopo: CoroutineScope,
    contexto: Context,
) : Ouvido {
    private val contexto = contexto.applicationContext
    private val principal = Handler(Looper.getMainLooper())
    private var atual: Gravacao? = null

    private class Gravacao(val ao: (Escuta) -> Unit) {
        @Volatile var parar = false
        @Volatile var gravador: AudioRecord? = null
        @Volatile var falhaMicrofone: String? = null
        var tarefa: Job? = null
    }

    override fun disponivel() =
        contexto.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)

    override fun ouvir(idioma: String, semInternet: Boolean, ao: (Escuta) -> Unit) {
        cancelar()
        if (contexto.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ao(Escuta.Erro(SEM_MICROFONE))
            return
        }
        val g = Gravacao(ao)
        atual = g
        g.tarefa = escopo.launch {
            val fim = try {
                val destino = withContext(Dispatchers.IO) { acesso() }
                    ?: throw FalhaCasa("Falta a chave do Home Assistant para ouvir pela casa. Abra os ajustes, em Casa, ou desligue essa opção em Voz.")
                val texto = comFoco(contexto) { withTimeoutOrNull(PRAZO) { casa.transcrever(destino, idioma, gravar(g)) } }
                if (texto == null) Escuta.Erro("A casa demorou demais para transcrever.") else Escuta.Final(texto)
            } catch (e: CancellationException) {
                throw e
            } catch (e: FalhaCasa) {
                Escuta.Erro(e.message.orEmpty())
            } catch (_: Exception) {
                Escuta.Erro("Não consegui transcrever pela casa.")
            }
            if (atual !== g) return@launch
            atual = null
            g.ao(g.falhaMicrofone?.let { Escuta.Erro(it) } ?: fim)
        }
    }

    override fun terminar() {
        val g = atual ?: return
        g.parar = true
        // Já: com a casa lenta, quem grava pode estar parado esperando vaga.
        runCatching { g.gravador?.stop() }
    }

    override fun cancelar() {
        val g = atual ?: return
        atual = null
        g.parar = true
        g.tarefa?.cancel()
    }

    private fun gravar(g: Gravacao): Flow<ByteArray> = flow {
        val gravador = abrirMicrofone()
        if (gravador == null) {
            g.falhaMicrofone = OCUPADO
            return@flow
        }
        g.gravador = gravador
        try {
            val bloco = ByteArray(BLOCO)
            val fim = FimDeFala()
            while (!g.parar && currentCoroutineContext().isActive) {
                val lidos = gravador.read(bloco, 0, bloco.size)
                if (g.parar && lidos <= 0) break
                if (lidos <= 0) {
                    g.falhaMicrofone = OCUPADO
                    break
                }
                val volume = FimDeFala.volume(bloco, lidos)
                principal.post { if (atual === g) g.ao(Escuta.Nivel(volume)) }
                emit(bloco.copyOf(lidos))
                // 32 bytes por milissegundo.
                val calado = !fim.houveFala
                val acabou = fim.bloco(volume, lidos / 32)
                if (calado && fim.houveFala) principal.post { if (atual === g) g.ao(Escuta.Comecou) }
                if (acabou) break
            }
        } finally {
            g.gravador = null
            runCatching { gravador.stop() }
            gravador.release()
        }
    }.flowOn(Dispatchers.IO)

    /** Já gravando, ou null se o microfone não abriu. A permissão é conferida em ouvir(). */
    @SuppressLint("MissingPermission")
    private fun abrirMicrofone(): AudioRecord? {
        var gravador: AudioRecord? = null
        try {
            val minimo = AudioRecord.getMinBufferSize(TAXA, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            gravador = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                TAXA,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minimo, BLOCO * 8),
            )
            gravador.startRecording()
            if (gravador.recordingState == AudioRecord.RECORDSTATE_RECORDING) return gravador
        } catch (_: IllegalArgumentException) {
        } catch (_: IllegalStateException) {
        }
        gravador?.release()
        return null
    }

    private companion object {
        const val TAXA = 16_000
        const val BLOCO = 2048 // 64 ms
        const val PRAZO = 45_000L
        const val OCUPADO = "Não consegui usar o microfone. Outro aplicativo pode estar usando."
    }
}
