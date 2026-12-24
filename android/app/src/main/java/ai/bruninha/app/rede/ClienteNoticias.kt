package ai.bruninha.app.rede

import ai.bruninha.app.habilidades.FonteNoticias
import ai.bruninha.app.habilidades.Manchete
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import java.io.StringReader

/** RSS do Google News em português. */
class ClienteNoticias(
    private val base: String = "https://news.google.com",
    private val leitor: () -> XmlPullParser = { Xml.newPullParser() },
) : FonteNoticias {
    override suspend fun manchetes(assunto: String): List<Manchete> = withContext(Dispatchers.IO) {
        val url = "$base/rss".toHttpUrl().newBuilder().apply {
            if (assunto.isNotBlank()) addPathSegment("search").addQueryParameter("q", assunto.trim().take(40))
        }.addQueryParameter("hl", "pt-BR").addQueryParameter("gl", "BR").addQueryParameter("ceid", "BR:pt-419").build()
        val xml = Rede.para(url).newCall(Request.Builder().url(url).build()).aguardar().use {
            if (!it.isSuccessful) throw IOException("erro ${it.code}")
            it.textoLimitado(1_500_000)
        }
        // Um feed não precisa de DTD: recusar fecha a porta a entidades externas ou que se multiplicam.
        if ("<!DOCTYPE" in xml || "<!ENTITY" in xml) throw IOException("resposta inesperada")
        try {
            ler(leitor().apply { setInput(StringReader(xml)) })
        } catch (_: XmlPullParserException) {
            throw IOException("resposta inesperada")
        }
    }

    private fun ler(p: XmlPullParser): List<Manchete> {
        val lista = mutableListOf<Manchete>()
        var item = false
        var titulo = ""
        var fonte = ""
        var evento = p.eventType
        while (evento != XmlPullParser.END_DOCUMENT && lista.size < 5) {
            if (evento == XmlPullParser.START_TAG) {
                when {
                    p.name == "item" -> {
                        item = true
                        titulo = ""
                        fonte = ""
                    }
                    item && p.name == "title" -> titulo = limpar(p.nextText(), 160)
                    item && p.name == "source" -> fonte = limpar(p.nextText(), 40)
                }
            } else if (evento == XmlPullParser.END_TAG && p.name == "item") {
                item = false
                // O Google repete a fonte no fim do título.
                val curto = titulo.removeSuffix(" - $fonte").trim()
                if (curto.isNotEmpty()) lista += Manchete(curto, fonte)
            }
            evento = p.next()
        }
        return lista
    }

    private fun limpar(texto: String, maximo: Int) =
        texto.replace(Regex("""<[^>]*>|[\p{Cc}\p{Cf}\s]+"""), " ").replace(Regex(" {2,}"), " ").trim().take(maximo)
}
