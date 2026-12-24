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

/** [mensagem] pode ir para a tela. */
class FalhaModelo(mensagem: String) : Exception(mensagem)

/** O modelo que entende português dentro do celular: baixado uma vez, a pedido da pessoa. */
object ModeloVoz {
    const val TAMANHO_MB = 31
    private const val ENDERECO = "https://alphacephei.com/vosk/models/vosk-model-small-pt-0.3.zip"
    private const val TAMANHO = 32_453_112L
    /** O site oficial não publica a soma: esta é a do espelho do Rhasspy, de mesmo tamanho. O CI confere com o original. */
    private const val SHA256 = "6e1ce909032e1afa7a88e68a3d628ecafff302bdf195befab308826c395e93b7"
    private const val MAXIMO_ABERTO = 300_000_000L

    fun pasta(c: Context) = File(c.noBackupFilesDir, "voz-pt-0.3")

    /** A pasta só ganha o nome final depois de conferida e aberta por inteiro. */
    fun pronto(c: Context) = pasta(c).isDirectory

    fun apagar(c: Context) {
        pasta(c).deleteRecursively()
    }

    /** [ao]: de 0 a 1. @throws FalhaModelo */
    suspend fun baixar(c: Context, ao: (Float) -> Unit) = withContext(Dispatchers.IO) {
        if (pronto(c)) return@withContext
        val zip = File(c.cacheDir, "voz.zip")
        val nova = File(c.noBackupFilesDir, "voz-nova")
        try {
            nova.deleteRecursively()
            if (c.noBackupFilesDir.usableSpace < MAXIMO_ABERTO) throw FalhaModelo("Falta espaço livre no celular para baixar a voz.")
            val url = ENDERECO.toHttpUrl()
            val chamada = Rede.para(url).newCall(Request.Builder().url(url).build())
            chamada.timeout().timeout(20, TimeUnit.MINUTES) // o prazo comum não basta em rede lenta
            val soma = MessageDigest.getInstance("SHA-256")
            chamada.aguardar().use { r ->
                if (r.code != 200) throw FalhaModelo("O site da voz não respondeu como esperado. Tente mais tarde.")
                r.body.byteStream().use { de ->
                    zip.outputStream().use { para ->
                        val bloco = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            ensureActive()
                            val n = de.read(bloco)
                            if (n < 0) break
                            total += n
                            if (total > TAMANHO) throw FalhaModelo(DIFERENTE)
                            soma.update(bloco, 0, n)
                            para.write(bloco, 0, n)
                            ao(total.toFloat() / TAMANHO)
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
            throw FalhaModelo("Não consegui baixar a voz. Confira a internet e tente de novo.")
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
