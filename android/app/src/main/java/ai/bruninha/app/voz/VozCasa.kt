package ai.bruninha.app.voz

import ai.bruninha.app.base.Acesso
import ai.bruninha.app.base.Casa
import ai.bruninha.app.base.FalhaCasa
import ai.bruninha.app.base.Voz
import ai.bruninha.app.base.VozDisponivel
import android.content.Context
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.media.audiofx.Visualizer
import kotlin.math.pow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Modo satélite: a casa gera o áudio; se ela falhar, fala a [reserva]. */
class VozCasa(
    private val casa: Casa,
    private val acesso: () -> Acesso?,
    contexto: Context,
    private val reserva: Voz,
) : Voz {
    private val contexto = contexto.applicationContext
    private var geracao = 0
    private var tocando: CompletableDeferred<Boolean>? = null
    private var medidor: Visualizer? = null
    private val medida = Visualizer.MeasurementPeakRms()
    private var mediu = false

    /** Só do áudio que este app toca. Aparelho que não mede fica em 0, e a rede usa o balanço de sempre. */
    override val nivel: Float
        get() {
            val v = medidor ?: return 0f
            if (runCatching { v.getMeasurementPeakRms(medida) }.getOrNull() != Visualizer.SUCCESS) return 0f
            val n = (10f.pow(medida.mRms / 2000f) * 4).coerceIn(0f, 1f) // em centésimos de decibel
            if (n > 0.05f) mediu = true
            return if (mediu) n.coerceAtLeast(0.02f) else 0f
        }

    private fun medir(sessao: Int) {
        mediu = false
        medidor = runCatching {
            Visualizer(sessao).apply {
                measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS
                enabled = true
            }
        }.getOrNull()
    }

    private fun pararDeMedir() {
        medidor?.let { runCatching { it.release() } }
        medidor = null
    }

    @Volatile override var usouReserva = false
        private set

    /** Vazia se não há casa ou se ela não respondeu. */
    override suspend fun vozes(idioma: String): List<VozDisponivel> = try {
        withContext(Dispatchers.IO) { acesso() }?.let { casa.vozes(it, idioma) }.orEmpty()
    } catch (_: FalhaCasa) {
        emptyList()
    }

    override suspend fun falar(texto: String, idioma: String, voz: String, velocidade: Float): Boolean {
        val minha = geracao
        usouReserva = false
        val limpo = limparParaFala(texto)
        if (limpo.isEmpty()) return true
        val a = withContext(Dispatchers.IO) { acesso() }
        val partes = emDuasPartes(limpo)
        val faltou = coroutineScope {
            val audios = partes.map { async { if (a == null) null else gerar(a, it, idioma, voz) } }
            val falhou = partes.indices.firstOrNull { i ->
                val audio = audios[i].await()
                minha == geracao && !(audio != null && audio.isNotEmpty() && tocar(audio, velocidade)) && minha == geracao
            }
            audios.forEach { it.cancel() }
            falhou
        }
        if (faltou == null || minha != geracao) return true
        usouReserva = true
        // Só o que ainda não foi dito.
        return reserva.falar(partes.drop(faltou).joinToString(" "), idioma, "", velocidade)
    }

    private suspend fun gerar(a: Acesso, texto: String, idioma: String, voz: String): ByteArray? = try {
        withTimeoutOrNull(PRAZO_GERAR) { casa.sintetizar(a, texto, idioma, voz) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** O áudio fica só na memória: nada é gravado no aparelho. */
    private suspend fun tocar(audio: ByteArray, velocidade: Float): Boolean {
        val pronto = CompletableDeferred<Boolean>()
        val fim = CompletableDeferred<Boolean>()
        val tocador = MediaPlayer()
        tocando = fim
        try {
            tocador.setAudioAttributes(ATRIBUTOS_FALA)
            tocador.setOnPreparedListener { pronto.complete(true) }
            tocador.setOnCompletionListener { fim.complete(true) }
            tocador.setOnErrorListener { _, _, _ ->
                pronto.complete(false)
                fim.complete(false)
                true
            }
            tocador.setDataSource(Memoria(audio))
            tocador.prepareAsync()
            if (withTimeoutOrNull(PRAZO_PREPARAR) { pronto.await() } != true) return false
            // calar() durante o preparo já encerrou o fim.
            if (fim.isCompleted) return fim.await()
            return comFoco(contexto, ::calar) {
                if (velocidade != 1f) {
                    runCatching { tocador.playbackParams = PlaybackParams().setSpeed(velocidade) }
                }
                tocador.start()
                medir(tocador.audioSessionId)
                val prazo = (tocador.duration.coerceAtLeast(0) / velocidade.coerceIn(0.25f, 1f)).toLong() + 15_000L
                withTimeoutOrNull(prazo) { fim.await() } ?: false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        } finally {
            if (tocando === fim) tocando = null
            pararDeMedir()
            tocador.release()
        }
    }

    override fun calar() {
        geracao++
        tocando?.complete(true)
        // Quem esperava o fim acorda e solta o tocador.
        reserva.calar()
    }

    override fun fechar() {
        calar()
        reserva.fechar()
    }

    private class Memoria(private val dados: ByteArray) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (size == 0) return 0
            if (position >= dados.size) return -1
            val inicio = position.toInt()
            val n = minOf(size, dados.size - inicio)
            dados.copyInto(buffer, offset, inicio, inicio + n)
            return n
        }

        override fun getSize(): Long = dados.size.toLong()

        override fun close() = Unit
    }

    private companion object {
        const val PRAZO_GERAR = 30_000L
        const val PRAZO_PREPARAR = 10_000L
    }
}
