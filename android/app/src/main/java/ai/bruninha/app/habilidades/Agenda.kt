package ai.bruninha.app.habilidades

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import java.time.LocalDate
import java.time.LocalTime

/** [inicio] null = o dia inteiro. */
data class Evento(val titulo: String, val inicio: LocalTime?)

interface Calendario {
    fun permitido(): Boolean
    /** null = não deu para ler. */
    suspend fun eventos(dia: LocalDate): List<Evento>?
}

/** Compromissos de hoje e de amanhã (só leitura) e o resumo da manhã. */
class Agenda(
    private val calendario: Calendario,
    private val tempo: Tempo,
    private val cidade: () -> String,
    /** Os lembretes de hoje, já prontos para falar. */
    private val lembretes: suspend () -> List<String> = { emptyList() },
    private val hoje: () -> LocalDate = LocalDate::now,
) : Habilidade {
    override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
        val t = normalizar(pedido.texto, pedido.nome)
        val chamada = normalizar(pedido.nome, "")
        if (RESUMO.matches(if (chamada.isEmpty()) t else t.replace("bom dia $chamada ", "bom dia "))) return if (pedido.bloqueado) RespostaLocal.DESBLOQUEIE else RespostaLocal(resumo())
        if (PEDIDOS.none { it.matches(t) }) return null
        if (pedido.bloqueado) return RespostaLocal.DESBLOQUEIE
        if (!calendario.permitido()) return RespostaLocal(SEM_PERMISSAO)
        val amanha = "amanha" in t
        return RespostaLocal(compromissos(if (amanha) hoje().plusDays(1) else hoje(), if (amanha) "Amanhã" else "Hoje"))
    }

    private suspend fun compromissos(dia: LocalDate, rotulo: String): String {
        val eventos = calendario.eventos(dia) ?: return "Não consegui ler a agenda."
        if (eventos.isEmpty()) return "$rotulo não há nada na agenda."
        val ditos = eventos.sortedBy { it.inicio ?: LocalTime.MIN }.take(MAXIMO).joinToString("; ") { e ->
            val titulo = e.titulo.replace(Regex("""[\p{Cc}\p{Cf}\s]+"""), " ").trim().take(80).trimEnd('.', '?', '!', ' ')
                .ifEmpty { "compromisso sem título" }
            val hora = e.inicio?.let { if (it.minute == 0) "à${if (it.hour <= 1) "" else "s"} ${it.hour} ${if (it.hour <= 1) "hora" else "horas"}" else "às ${it.hour} e ${it.minute}" } ?: "o dia todo"
            "$titulo, $hora"
        }
        val mais = if (eventos.size > MAXIMO) " E mais ${eventos.size - MAXIMO}." else ""
        return "$rotulo você tem: $ditos.$mais"
    }

    private suspend fun resumo(): String {
        val partes = mutableListOf("Bom dia.")
        val onde = cidade().trim()
        partes += if (onde.isEmpty()) "Para eu dizer o tempo, escreva sua cidade nos ajustes." else tempo.hoje(onde)
        partes += if (calendario.permitido()) compromissos(hoje(), "Hoje") else "Ainda não posso ver sua agenda."
        val avisos = lembretes()
        if (avisos.isNotEmpty()) partes += "Lembretes: ${avisos.take(MAXIMO).joinToString("; ")}."
        return partes.joinToString(" ")
    }

    private companion object {
        const val MAXIMO = 5
        const val SEM_PERMISSAO =
            "Ainda não posso ver sua agenda. Abra os ajustes da assistente e toque em permitir a agenda."
        private const val DIA = """(?:(?:para|pra|de) )?(?:hoje|amanha)"""
        val RESUMO = Regex(
            """(?:bom dia )?(?:(?:me (?:da|diz|fala) )?(?:o )?(?:meu )?resumo (?:do dia|da manha|de hoje)|(?:o )?meu resumo)|bom dia resumo""",
        )
        val PEDIDOS = listOf(
            Regex("""o que (?:e que )?(?:eu )?tenho (?:(?:marcado|na agenda) )?$DIA(?: na agenda)?"""),
            Regex("""$DIA o que (?:eu )?tenho"""),
            Regex("""o que (?:tem|ha) na (?:minha )?agenda(?: $DIA)?"""),
            Regex("""(?:(?:qual(?: e)?|como (?:esta|ta)|ver|le|leia|me (?:diz|fala)) )?(?:a )?minha agenda(?: $DIA)?"""),
            Regex("""(?:eu )?tenho (?:(?:algum|alguma) )?(?:compromissos?|reuniao|evento)(?: marcad[oa])? $DIA"""),
            Regex("""(?:quais (?:sao )?)?(?:os )?meus compromissos(?: $DIA)?|(?:a )?agenda $DIA|compromissos $DIA"""),
        )
    }
}
