package ai.bruninha.app.habilidades

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import java.io.IOException

data class Manchete(val titulo: String, val fonte: String)

interface FonteNoticias {
    /** [assunto] vazio = as principais. @throws IOException */
    suspend fun manchetes(assunto: String): List<Manchete>
}

/** Só lê os títulos em voz alta: o que vem de fora nunca é tratado como pedido. */
class Noticias(private val fonte: FonteNoticias) : Habilidade {
    override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
        val m = PEDIDO.matchEntire(normalizar(pedido.texto, pedido.nome)) ?: return null
        val assunto = m.groupValues[1].ifEmpty { m.groupValues[2] }
        val lista = try {
            fonte.manchetes(assunto).take(4)
        } catch (_: IOException) {
            return RespostaLocal("Não consegui buscar as notícias agora.")
        }
        if (lista.isEmpty()) return RespostaLocal("Não achei notícias agora.")
        val texto = lista.joinToString(" ") { n ->
            val titulo = n.titulo.trimEnd('.', '?', '!', ' ')
            if (n.fonte.isEmpty()) "$titulo." else "$titulo, segundo ${n.fonte}."
        }
        return RespostaLocal("Manchetes do Google Notícias. $texto")
    }

    private companion object {
        val PEDIDO = Regex(
            """(?:(?:(?:me )?(?:conta|diz|diga|fala|le|leia|mostra|da)|quero (?:ouvir|saber)|quais (?:sao )?|quais|ler|ouvir) )?""" +
                """(?:(?:as|a) )?(?:(?:ultimas|principais) )?(?:noticias?|manchetes)(?: de hoje| do dia| hoje| agora)?""" +
                """(?: (?:sobre|de|do|da) ([a-z0-9 ]{2,40}?))?(?: hoje)?|""" +
                """o que (?:esta|ta) acontecendo n[oa] (brasil|mundo)""",
        )
    }
}
