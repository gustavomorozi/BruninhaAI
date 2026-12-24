package ai.bruninha.app.nucleo

import java.text.Normalizer

/** O jeito de conversar do programa do PC (UltronPage.tsx, lib/voz.ts, lib/emenda.ts e lib/somNome.ts), com código próprio. */
object Conversa {
    const val PODE_FALAR = "Pode falar."
    const val NOVA = "Certo, conversa nova."

    /** Só o nome, ou o toque no microfone: quanto ela espera o pedido. */
    const val CHAMADA_S = 8

    /** Comando cumprido: só o tempo de ver o "feito" antes de a tela da chamada se fechar. */
    const val CUMPRIDO_MS = 1_500L

    /** "Me escuta": por quanto tempo ela fica ouvindo. */
    const val ESCUTA_S = 15
    /** Montando algo por partes (lembrete, script), a pessoa pensa entre uma fala e outra. */
    const val MONTANDO_S = 45
    /** Quanto esperar o resto de uma ordem que parou no meio. */
    const val RESTO_S = 5

    private val ESPACOS = Regex("""\s+""")
    private fun simples(texto: String) = Rota.simples(texto).replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim().replace(ESPACOS, " ")

    private fun semNome(texto: String, nome: String): String {
        val n = simples(nome)
        val t = simples(texto)
        return if (n.isEmpty()) t else t.removePrefix("$n ").removeSuffix(" $n").trim()
    }

    // Só a frase inteira: "para que serve isso?" não cala ninguém.
    private val CALAR = Regex(
        """(?:ok(?:ay)? )?(?:stop|wait|hold on|enough|shut up|quiet|pare|para|parar|chega|silencio|cala a boca|cancela|espera)(?: por favor| please)?""",
    )
    private val COMECAR = Regex(
        """(?:(?:comecar|comece|iniciar|inicie|start) )?(?:uma |a )?(?:nova conversa|conversa nova|new conversation|new chat)|""" +
            """(?:esqueca|esquece|apague|apaga) (?:essa|esta|a nossa|nossa) conversa|forget (?:this|our) conversation""",
    )
    private val ESCUTAR = Regex(
        """(?:me )?(?:escuta|escute|escutar|ouve|ouca)(?: (?:aqui|ai|so|um pouco|uma coisa))*|fica (?:me )?(?:ouvindo|escutando)|presta atencao(?: em mim)?""",
    )

    fun mandaCalar(texto: String, nome: String) = CALAR.matches(semNome(texto, nome))
    fun querNova(texto: String, nome: String) = COMECAR.matches(semNome(texto, nome))
    fun pedeEscuta(texto: String, nome: String) = ESCUTAR.matches(semNome(texto, nome))

    // O modelo às vezes esquece o "?": vale a última frase sem pontuação no fim que começa perguntando.
    private val SEM_SINAL = Regex(
        """(?:^|[.!?…\n]\s*)(?:e |então |mas )?(?:quer|prefere|posso|qual|quais|quem|onde|o que|que tal)\s[^.!?…\n]*[^.!?…\s"'”’)]\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val COM_SINAL = Regex("""\?["'”’)\s]*$""")
    fun terminaEmPergunta(resposta: String) = COM_SINAL.containsMatchIn(resposta) || SEM_SINAL.containsMatchIn(resposta)

    private val REPETIR = Regex(
        """(?:^|[.!?]\s*)(?:desculp\S*\s+)?(?:eu )?não (?:entendi|compreendi|peguei|ouvi)(?: (?:direito|bem|o que você disse))?""" +
            """(?:[,.;!]?\s*(?:por favor,? )?(?:(?:você )?pode )?(?:repit[ae]|repetir|(?:diga|diz|dizer|fale|fala|falar|tente|tenta|tentar) """ +
            """(?:de novo|outra vez|novamente))(?:,? por favor)?)?[.!…\s]*$""",
        RegexOption.IGNORE_CASE,
    )
    /** Ela não entendeu: a pessoa vai repetir, e não deve precisar do nome de novo. */
    fun pedeRepetir(resposta: String) = REPETIR.containsMatchIn(Normalizer.normalize(resposta, Normalizer.Form.NFC))

    private const val VERBO =
        """(?:(?:des)?lig(?:a|ar|ue)|acend(?:e|er|a)|apag(?:a|ar|ue)|abr(?:e|ir|a)|fech(?:a|ar|e)|coloc(?:a|ar)|coloque|bot(?:a|ar|e)|poe|""" +
            """mud(?:a|ar|e)|troc(?:a|ar)|troque|deix(?:a|ar|e)|ajust(?:a|ar|e))"""
    private val FALTA_O_QUE = Regex("(?:por favor )?$VERBO")
    private val NO_MEIO = Regex("(?:por favor )?$VERBO .*(?<= )(?:o|a|os|as|do|da|dos|das|de|no|na|em|para|pra|e)")
    /** "ligar", "desliga o", "acende a luz do": a pessoa parou para pensar, ainda falta dizer o quê. */
    fun pelaMetade(pedido: String, nome: String): Boolean = semNome(pedido, nome).let { FALTA_O_QUE.matches(it) || NO_MEIO.matches(it) }
}
