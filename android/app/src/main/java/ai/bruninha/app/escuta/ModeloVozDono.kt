package ai.bruninha.app.escuta

import ai.bruninha.app.rede.Rede
import ai.bruninha.app.rede.aguardar
import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** O modelo que distingue quem fala (Vosk, Apache 2.0): baixado uma vez, a pedido da pessoa. */
object ModeloVozDono {
    const val TAMANHO_MB = 13
    private const val ENDERECO = "https://alphacephei.com/vosk/models/vosk-model-spk-0.4.zip"
    /** Conferida em 24/12/2026 no arquivo oficial; o CI confere de novo a cada compilação. */
    private const val SHA256 = "a74d8f51144484813e16af689bb0f916b7a111e2347f467c4933c1166097b5a7"
    private const val MAXIMO_ZIP = 20_000_000L
    private const val MAXIMO_ABERTO = 60_000_000L

    val disponivel get() = SHA256.isNotEmpty()

    fun pasta(c: Context) = File(c.noBackupFilesDir, "falante-0.4")

    /** A pasta só ganha o nome final depois de conferida e aberta por inteiro. */
    fun pronto(c: Context) = pasta(c).isDirectory

    fun apagar(c: Context) {
        pasta(c).deleteRecursively()
    }

    /** [ao]: de 0 a 1. @throws FalhaModelo */
    suspend fun baixar(c: Context, ao: (Float) -> Unit) = withContext(Dispatchers.IO) {
        if (pronto(c)) return@withContext
        if (!disponivel) throw FalhaModelo("O reconhecimento de voz ainda não está disponível nesta versão.")
        val zip = File(c.cacheDir, "falante.zip")
        val nova = File(c.noBackupFilesDir, "falante-novo")
        try {
            nova.deleteRecursively()
            if (c.noBackupFilesDir.usableSpace < MAXIMO_ABERTO) throw FalhaModelo("Falta espaço livre no celular.")
            val url = ENDERECO.toHttpUrl()
            val chamada = Rede.para(url).newCall(Request.Builder().url(url).build())
            chamada.timeout().timeout(10, TimeUnit.MINUTES)
            val soma = MessageDigest.getInstance("SHA-256")
            chamada.aguardar().use { r ->
                if (r.code != 200) throw FalhaModelo("O site do projeto Vosk não respondeu como esperado. Tente mais tarde.")
                r.body.byteStream().use { de ->
                    zip.outputStream().use { para ->
                        val bloco = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            ensureActive()
                            val n = de.read(bloco)
                            if (n < 0) break
                            total += n
                            if (total > MAXIMO_ZIP) throw FalhaModelo(DIFERENTE)
                            soma.update(bloco, 0, n)
                            para.write(bloco, 0, n)
                            ao((total / (TAMANHO_MB * 1_048_576f)).coerceAtMost(1f))
                        }
                    }
                }
            }
            if (soma.digest().joinToString("") { "%02x".format(it) } != SHA256) throw FalhaModelo(DIFERENTE)
            abrir(zip, nova)
            if (!nova.renameTo(pasta(c))) throw IOException()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw FalhaModelo("Não consegui baixar. Confira a internet e tente de novo.")
        } finally {
            zip.delete()
            nova.deleteRecursively()
        }
    }

    private fun abrir(zip: File, destino: File) {
        val raiz = destino.canonicalPath + File.separator
        var total = 0L
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val item = z.nextEntry ?: break
                val nome = item.name.substringAfter('/', "") // sem a pasta de fora
                if (item.isDirectory || nome.isEmpty()) continue
                val arquivo = File(destino, nome)
                if (!arquivo.canonicalPath.startsWith(raiz)) throw FalhaModelo(DIFERENTE)
                arquivo.parentFile?.mkdirs()
                arquivo.outputStream().use { total += z.copyTo(it) }
                if (total > MAXIMO_ABERTO) throw FalhaModelo(DIFERENTE)
            }
        }
        if (total == 0L) throw FalhaModelo(DIFERENTE)
    }

    private const val DIFERENTE = "O arquivo baixado não é o esperado, então não foi usado."
}

/** A voz cadastrada: só os números, em preferências privadas deste celular. Nunca o áudio. */
object CadastroVoz {
    private fun guardado(c: Context) = c.getSharedPreferences("voz_dono", Context.MODE_PRIVATE)

    fun ler(c: Context): FloatArray? = guardado(c).getString("vetor", null)?.let(VozDono::ler)

    fun salvar(c: Context, vetor: FloatArray) = guardado(c).edit().putString("vetor", VozDono.escrever(vetor)).apply()

    fun rigor(c: Context) = guardado(c).getInt("rigor", 3)

    fun mudarRigor(c: Context, rigor: Int) = guardado(c).edit().putInt("rigor", rigor).apply()

    fun apagar(c: Context) = guardado(c).edit().clear().apply()
}
