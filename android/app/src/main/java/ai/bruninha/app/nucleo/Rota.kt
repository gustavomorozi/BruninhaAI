package ai.bruninha.app.nucleo

import java.text.Normalizer

/** Decide se a frase é um pedido da casa. Na dúvida é: a IA não aciona nada e poderia fingir que sim. */
object Rota {
    private val APARELHO = Regex(
        """\b(luz|luzes|lampadas?|lustres?|abajur(?:es)?|tv|televis(?:ao|oes|or|ores)|ar[ -]condicionado|o ar|projetor|fitas?|led|""" +
            """neon|tomadas?|interruptor(?:es)?|aspirador|robo|persianas?|cortinas?|toldos?|ventilador(?:es)?|climatizador|""" +
            """aquecedor|umidificador|cafeteira|chuveiro|som|caixa de som|alarme|sirene|camera|bomba|piscina|irrigacao|""" +
            """volume|musica|janelas?|impressora|lava[ -]lou[cç]as|maquina de lavar|geladeira|forno|""" +
            """termostato|temperatura d[aeo]|modo \w+|cena \w+|lights?|lamps?|fan|air conditioner|thermostat|blinds?|curtains?|""" +
            """vacuum|plug|switch|heater)\b""",
    )
    private val ORDEM = Regex(
        """\b(lig(?:a|ar|ue|uem)|deslig(?:a|ar|ue)|relig(?:a|ar|ue)|acend(?:e|er|a)|apag(?:a|ar|ue)|ativ(?:a|ar|e)|desativ(?:a|ar|e)|""" +
            """aument(?:a|ar|e)|abaix(?:a|ar|e)|diminu(?:i|ir|a)|sob(?:e|ir)|suba|desc(?:e|er|a)|paus(?:a|ar|e)|par(?:a|ar|e)|""" +
            """coloc(?:a|ar)|coloque|bot(?:a|ar|e)|poe|por(?! que)|mud(?:a|ar|e)|troc(?:a|ar)|troque|deix(?:a|ar|e)|ajust(?:a|ar|e)|""" +
            """abr(?:e|ir|a)|fech(?:a|ar|e)|inici(?:a|ar|e)|toc(?:a|ar)|toque|regul(?:a|ar|e)|escurec(?:e|er|a)|clare(?:ia|ar|ie)|silenci(?:a|ar|e)|reduz(?:a|ir)?|esquent(?:a|ar|e)|esfri(?:a|ar|e)|turn|switch|dim|set|open|close|start|stop|play|pause)\b""",
    )
    private val ESTADO = Regex("""\b(esta|estao|ta|tao|ficou|ficaram|tem|quantos graus|qual|is|are)\b""")

    /** Ordens que só fazem sentido com um aparelho, mesmo que ele não esteja na lista. */
    private val ORDEM_FORTE = Regex(
        // Repetição com limite e sem dois jeitos de ler a mesma palavra: senão um texto repetido travaria a tela.
        """^\W*(?:\w+,\W*)?(?:(?:oi|ola|ei|hey|e|agora|entao|por favor|please|voce|pode|poderia|quero que|da para)\b\W*){0,6}""" +
            """(?:lig(?:a|ar|ue)|deslig(?:a|ar|ue)|relig(?:a|ar|ue)|acend(?:e|er|a)|apag(?:a|ar|ue)|(?:des)?ativ(?:a|ar|e)|""" +
            """abr(?:e|ir|a)|fech(?:a|ar|e)|aument(?:a|ar|e)|abaix(?:a|ar|e)|diminu(?:i|ir|a)|paus(?:a|ar|e)|esquent(?:a|ar|e)|""" +
            """esfri(?:a|ar|e)|resfri(?:a|ar|e)|aquec(?:e|er|a)|toc(?:a|ar)|toque|escurec(?:e|er|a)|clare(?:ia|ar|ie)|silenci(?:a|ar|e)|""" +
            """turn (?:it |this |the \w+ )?(?:on|off|up|down)|switch (?:on|off)|open|close|pause|dim)\b""",
    )
    /** "está frio na sala?" */
    private val CLIMA_NO_COMODO = Regex(
        """\b(?:frio|quente|calor|temperatura|umidade|graus)\b.*\b(?:sala|quarto|cozinha|banheiro|casa|escritorio|varanda|corredor|quintal)\b""",
    )
    private val NAO_E_CASA = Regex(
        """\b(o que (?:e|significa|sao)|como (?:funciona|se diz|fazer|eu)|por que|velocidade d[ao]|anos?[ -]luz|melhor|comprar|preco|mais ouvid\w+|explic\w+|me cont\w+|historia|poema|""" +
            """curiosidade|receita|traduz\w*|escrev\w+|what is|how do(?:es)?|why|explain|tell me|translate|write)\b""",
    )

    fun simples(texto: String): String =
        Normalizer.normalize(texto.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    fun citaAparelho(texto: String): Boolean = APARELHO.containsMatchIn(simples(texto))

    /** [nome] da assistente: a voz escreve "Bruninha apaga tudo", sem vírgula. */
    fun pedeCasa(texto: String, nome: String = ""): Boolean {
        val chamada = simples(nome).trim()
        var t = simples(texto).trim()
        if (chamada.isNotEmpty()) t = t.replace(Regex("""^\W*(?:(?:oi|ola|ei|hey)\W+)?${Regex.escape(chamada)}\b\W*"""), "")
        if (ORDEM_FORTE.containsMatchIn(t)) return true
        if (CLIMA_NO_COMODO.containsMatchIn(t) && !NAO_E_CASA.containsMatchIn(t)) return true
        if (!APARELHO.containsMatchIn(t)) return false
        if (ORDEM.containsMatchIn(t)) return !NAO_E_CASA.containsMatchIn(t) || ORDEM_NO_FIM.containsMatchIn(t)
        return ESTADO.containsMatchIn(t) && !NAO_E_CASA.containsMatchIn(t)
    }

    /** "me explica buracos negros e apaga a luz": conversa e ordem juntas contam como ordem. */
    private val ORDEM_NO_FIM = Regex("""(?:[,.;!?]|\be\b|\bdepois\b|\band\b)\s*(?:\w+\s+)?(?:${ORDEM.pattern})""")
}
