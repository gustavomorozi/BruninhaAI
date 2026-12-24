package ai.bruninha.app.habilidades

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import kotlinx.coroutines.CancellationException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * "Meu resumo do dia": data, tempo, agenda, lembretes, e-mails não lidos e três manchetes, cada um vindo de quem
 * já sabe fazer. Um "bom dia" sozinho continua sendo só um cumprimento. Fica antes de [Agenda] na lista.
 */
class Resumo(
    private val tempo: suspend () -> String?,
    private val agenda: suspend () -> String?,
    private val lembretes: suspend () -> List<String>,
    /** null = leitura de e-mail desligada. */
    private val naoLidos: suspend () -> String?,
    private val manchetes: suspend () -> List<String>,
    private val agora: () -> LocalDateTime = LocalDateTime::now,
) : Habilidade {
    override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
        val t = normalizar(pedido.texto, pedido.nome)
        val chamada = normalizar(pedido.nome, "")
        if (!PEDIDO.matches(if (chamada.isEmpty()) t else t.replace("bom dia $chamada ", "bom dia "))) return null
        if (pedido.bloqueado) return RespostaLocal.DESBLOQUEIE
        val hora = agora()
        val partes = mutableListOf(
            when (hora.hour) {
                in 5..11 -> "Bom dia."
                in 12..17 -> "Boa tarde."
                else -> "Boa noite."
            },
            "Hoje é ${hora.format(DATA)}.",
        )
        tentando { tempo() }?.let { partes += it }
        tentando { agenda() }?.let { partes += it }
        val avisos = tentando { lembretes() }.orEmpty()
        if (avisos.isNotEmpty()) partes += "Lembretes: ${avisos.take(5).joinToString("; ")}."
        tentando { naoLidos() }?.let { partes += it }
        val noticias = tentando { manchetes() }.orEmpty().take(3)
        if (noticias.isNotEmpty()) partes += "Manchetes: " + noticias.joinToString(" ") { "${textoDeFora(it, 160).trimEnd('.', '?', '!')}." }
        return RespostaLocal(partes.joinToString(" "))
    }

    /** Uma parte que falha não derruba o resto. */
    private suspend fun <T> tentando(parte: suspend () -> T): T? = try {
        parte()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private companion object {
        val DATA: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", Locale.forLanguageTag("pt-BR"))
        val PEDIDO = Regex(
            """(?:bom dia )?(?:(?:me (?:da|diz|fala|faz) )?(?:(?:o|um) )?(?:meu )?resumo (?:do (?:meu )?dia|da manha|de hoje)|""" +
                """(?:me (?:da|diz|fala|faz) )?(?:o )?meu resumo|como (?:esta|vai ser|sera) (?:o )?meu dia(?: hoje)?)|bom dia resumo""",
        )
    }
}
