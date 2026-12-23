package ai.bruninha.app.nucleo

import java.text.Normalizer

/** Decide se a frase é um pedido da casa. Na dúvida é: a IA não aciona nada e poderia fingir que sim. */
object Rota {
    private val APARELHO = Regex(
        """\b(luz|luzes|lampadas?|lustres?|abajur(?:es)?|tv|televis(?:ao|oes|or|ores)|ar[ -]condicionado|o ar|projetor|fitas?|led|""" +
            """neon|tomadas?|interruptor(?:es)?|aspirador|robo|persianas?|cortinas?|toldos?|ventilador(?:es)?|climatizador|""" +
            """aquecedor|umidificador|cafeteira|chuveiro|som|caixa de som|alarme|sirene|camera|bomba|piscina|irrigacao|""" +
            """termostato|temperatura d[aeo]|modo \w+|cena \w+|lights?|lamps?|fan|air conditioner|thermostat|blinds?|curtains?|""" +
            """vacuum|plug|switch|heater)\b""",
    )
    private val ORDEM = Regex(
        """\b(lig(?:a|ar|ue|uem)|deslig(?:a|ar|ue)|relig(?:a|ar|ue)|acend(?:e|er|a)|apag(?:a|ar|ue)|ativ(?:a|ar|e)|desativ(?:a|ar|e)|""" +
            """aument(?:a|ar|e)|abaix(?:a|ar|e)|diminu(?:i|ir|a)|sob(?:e|ir)|suba|desc(?:e|er|a)|paus(?:a|ar|e)|par(?:a|ar|e)|""" +
            """coloc(?:a|ar)|coloque|bot(?:a|ar|e)|poe|por|mud(?:a|ar|e)|troc(?:a|ar)|troque|deix(?:a|ar|e)|ajust(?:a|ar|e)|""" +
            """abr(?:e|ir|a)|fech(?:a|ar|e)|inici(?:a|ar|e)|toc(?:a|ar)|toque|regul(?:a|ar|e)|turn|switch|dim|set|open|close|start|stop|play|pause)\b""",
    )
    private val ESTADO = Regex("""\b(esta|estao|ta|tao|ficou|ficaram|tem|quantos graus|qual|is|are)\b""")

    /** Ordens que só fazem sentido com um aparelho, mesmo que ele não esteja na lista. */
    private val ORDEM_FORTE = Regex(
        """^\W*(?:(?:oi|ola|ei|e|agora|entao|por favor|please|voce pode|pode|poderia|quero que(?: voce)?|da para|\w+,)\W+)*""" +
            """(?:me\s+)?(?:lig(?:a|ar|ue)|deslig(?:a|ar|ue)|relig(?:a|ar|ue)|acend(?:e|er|a)|apag(?:a|ar|ue)|(?:des)?ativ(?:a|ar|e)|""" +
            """turn (?:on|off)|switch (?:on|off))\b""",
    )
    private val NAO_E_CASA = Regex(
        """\b(o que (?:e|significa|sao)|como (?:funciona|se diz|fazer|eu)|por que|porque|explic\w+|me cont\w+|historia|poema|""" +
            """curiosidade|receita|traduz\w*|escrev\w+|what is|how do(?:es)?|why|explain|tell me|translate|write)\b""",
    )

    fun simples(texto: String): String =
        Normalizer.normalize(texto.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    fun pedeCasa(texto: String): Boolean {
        val t = simples(texto)
        if (ORDEM_FORTE.containsMatchIn(t)) return true
        if (!APARELHO.containsMatchIn(t)) return false
        if (ORDEM.containsMatchIn(t)) return !NAO_E_CASA.containsMatchIn(t) || ORDEM_NO_FIM.containsMatchIn(t)
        return ESTADO.containsMatchIn(t) && !NAO_E_CASA.containsMatchIn(t)
    }

    /** "me explica buracos negros e apaga a luz": conversa e ordem juntas contam como ordem. */
    private val ORDEM_NO_FIM = Regex("""(?:[,.;!?]|\be\b|\bdepois\b|\band\b)\s*(?:\w+\s+)?(?:${ORDEM.pattern})""")
}
