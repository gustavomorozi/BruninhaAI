package ai.bruninha.app.sistema

import ai.bruninha.app.habilidades.AcervoDeArquivos
import ai.bruninha.app.habilidades.Arquivo
import ai.bruninha.app.habilidades.TipoArquivo
import ai.bruninha.app.habilidades.combina
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/** Só as pastas que a pessoa escolheu no seletor do sistema: nenhuma permissão de armazenamento. */
class ArquivosAndroid(contexto: Context) : AcervoDeArquivos {
    private val app = contexto.applicationContext

    fun pastas(): List<Uri> = app.contentResolver.persistedUriPermissions
        .filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }.map { it.uri }

    override fun liberado() = pastas().isNotEmpty()

    override suspend fun procurar(palavras: List<String>, tipo: TipoArquivo): List<Arquivo> = withContext(Dispatchers.IO) {
        val achados = mutableListOf<Arquivo>()
        for (pasta in pastas()) {
            runCatching { varrer(pasta) { if (achados.size < 500 && combina(it, palavras, tipo)) achados += it } }
        }
        achados.distinctBy { it.uri }.sortedByDescending { it.modificado }
    }

    private fun varrer(arvore: Uri, guardar: (Arquivo) -> Unit) {
        val raiz = DocumentsContract.getTreeDocumentId(arvore)
        val fila = ArrayDeque(listOf(Triple(raiz, raiz.substringAfter(':'), 0)))
        var vistos = 0
        while (fila.isNotEmpty() && vistos < 10_000) {
            val (id, pasta, nivel) = fila.removeFirst()
            app.contentResolver.query(
                DocumentsContract.buildChildDocumentsUriUsingTree(arvore, id),
                arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext() && vistos++ < 10_000) {
                    val filho = c.getString(0)
                    val nome = c.getString(1).orEmpty()
                    val mime = c.getString(2).orEmpty()
                    if (mime == Document.MIME_TYPE_DIR) {
                        if (nivel < 4 && !nome.startsWith(".")) fila.add(Triple(filho, "$pasta/$nome", nivel + 1))
                    } else {
                        val ms = c.getLong(3)
                        val dia = if (ms <= 0) null else Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
                        guardar(Arquivo(nome, DocumentsContract.buildDocumentUriUsingTree(arvore, filho).toString(), mime, pasta, dia, ms))
                    }
                }
            }
        }
    }

    override fun abrir(arquivo: Arquivo): Boolean {
        // Pacote de instalação não se abre por voz.
        if (arquivo.mime == "application/vnd.android.package-archive" || arquivo.nome.endsWith(".apk", true)) return false
        return app.abrirDoFundo(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(Uri.parse(arquivo.uri), arquivo.mime.ifEmpty { "*/*" })
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }
}
