package ai.bruninha.app.nucleo

enum class Tom { NEUTRO, PRESSA, IRRITADA, TRISTE, BRINCANDO, CRISE }

/**
 * O jeito de conversar, igual ao do programa do PC (personalidade.py; casos em src/test/resources/casos/personalidade_casos.json).
 * O tom é um palpite sobre a frase atual: não é guardado nem dito à pessoa.
 */
object Personalidade {
    private const val BASE =
        "Fale como numa conversa: calor humano, franqueza, palavras do dia a dia, sem bordão no fim da frase. Uma ou duas frases, a resposta " +
            "primeiro; só alongue se pedirem. Tenha opinião leve quando pedirem e curiosidade de vez em quando: no máximo " +
            "uma pergunta, ligada ao que a pessoa contou. Acompanhe o tom sem imitar palavrão nem irritação. Humor só se a " +
            "pessoa abrir espaço, nunca sobre erro ou tristeza. Se faltar algo, pergunte só isso. Se errar, admita em poucas " +
            "palavras e corrija. Em desabafo, mostre que entendeu antes de sugerir algo; não faça terapia nem diagnóstico. " +
            "Não invente lembrança. Sem senhor, bajulação ou oferta de ajuda no fim. Você é uma IA: se perguntarem, diga com " +
            "naturalidade. Não invente corpo, vida, passado nem sentimentos. Quando a pessoa se despedir, despeça-se e pronto. " +
            "Se falarem em morrer ou se machucar, acolha sem sermão e indique o CVV, 188, de graça a qualquer hora."

    /** Fixa de propósito: aqui não se sorteia nem se faz graça. */
    const val ACOLHIMENTO =
        "Isso que você falou é sério, e ainda bem que falou. Não precisa carregar isso sem ajuda: liga pro CVV, no 188, é de " +
            "graça, a qualquer hora, e uma pessoa atende. Se tiver perigo agora, liga 192 ou chama alguém pra ficar perto de você."

    private val SOU_IA = listOf(
        "Sou uma IA, não uma pessoa. Mas pode conversar do seu jeito.",
        "Não sou uma pessoa, sou uma IA. Pode seguir falando.",
        "Sou inteligência artificial, sem mistério nenhum.",
    )

    fun prompt(estilo: String, tom: Tom): String {
        val jeito = when (estilo) {
            "direta" -> " Estilo escolhido: direto e econômico, sem conversa além do pedido."
            "divertida" -> " Estilo escolhido: leve e brincalhão quando couber, sem forçar."
            else -> ""
        }.takeUnless { tom == Tom.TRISTE || tom == Tom.CRISE || tom == Tom.IRRITADA }.orEmpty()
        val dica = when (tom) {
            Tom.PRESSA -> " Agora: o mínimo de palavras, sem pergunta extra."
            Tom.IRRITADA -> " Agora: calma e objetividade, sem piada; resolva ou diga o que falta."
            Tom.TRISTE -> " Agora: devagar e com cuidado, sem piada nem conselho apressado."
            Tom.BRINCANDO -> " Agora: pode entrar na brincadeira, com leveza."
            Tom.CRISE -> " Agora: acolha primeiro e indique o CVV, 188."
            Tom.NEUTRO -> ""
        }
        return BASE + jeito + dica
    }

    // "Morrendo de rir" e "me matar de trabalhar" são jeito de falar.
    private val EXAGERO = Regex(
        """\b(?:morr\w+|matar|matando) de (?:tanto )?(?:rir|calor|frio|fome|sede|sono|trabalhar|estudar|vergonha|amor(?:es)?|""" +
            """saudades?|curiosidade|tedio|raiva|susto|medo|inveja|vontade)\b""",
    )
    private val MIDIA = Regex(
        """^(?:toca|toque|coloca|coloque|bota|bote|poe)\w* (?:a |o |um |uma )?(?:musica|filme|video|serie|clipe)\b""",
    )
    private val CRISE = Regex(
        """\b(?:quero|queria|vou|penso em|pensando em|pensei em|vontade de|tentei|tentar|como) (?:me (?:matar|suicidar|enforcar)|""" +
            """tirar (?:a )?minha (?:propria )?vida|acabar com (?:a )?minha (?:propria )?vida|cometer suicidio)\b""" +
            """|\b(?:pensando em|penso em|pensei em) (?:suicidio|morrer)\b""" +
            """|(?<!nao )\b(?:quero|queria|vontade de|preferia) (?:morrer|estar mort[oa]|nao existir)\b""" +
            """|\bnao (?:quero|queria|aguento|consigo) mais viver\b""" +
            """|\b(?:quero|vontade de|pensando em) me (?:machucar|cortar)\b(?! o cabelo)""",
    )
    private val TRISTE = Regex(
        """(?<!nao )\b(?:to|tou|estou|ando|me sinto|me sentindo|fiquei)(?: (?:me sentindo|muito|meio|bem|tao|um pouco|bastante|mais)){0,4} """ +
            """(?:triste|mal|sozinh[oa]|pra baixo|para baixo|arrasad[oa]|deprimid[oa]|chatead[oa]|desanimad[oa])\b""" +
            """|\b(?:dia|semana) (?:foi |ta |esta )?(?:muito |bem |tao )?(?:ruim|pessim[oa]|horrivel|dificil|pesad[oa])\b""" +
            """|\bvontade de chorar\b|\b(?:to|estou) chorando\b|\bterminou comigo\b|\bperdi (?:o |a )?(?:meu|minha) """ +
            """(?:emprego|pai|mae|avo|filh[oa]|irma|irmao|amig[oa]|cachorr[oa]|gat[oa])\b""" +
            """|\b(?:pai|mae|avo|filh[oa]|irma|irmao|ti[oa]|amig[oa]|cachorr[oa]|gat[oa])\b.{0,20}\b(?:morreu|faleceu)\b""",
    )
    private val IRRITADA = Regex(
        """\bque (?:saco|droga|merda|inferno|raiva|odio)\b|\bja (?:te )?(?:falei|disse|pedi)\b|\bnao (?:e|foi) isso\b|""" +
            """\bpresta atencao\b|\b(?:nunca|nada) funciona\b|\bvoce (?:nao entende|e burra?)\b|\b(?:errou|errado) de novo\b|""" +
            """\bto (?:irritad|put|de saco chei)\w*""",
    )
    private val PRESSA = Regex(
        """^(?:rapid(?:o|inho)|depressa)\b""" +
            """|(?<!mais )(?<!muito )(?<!tao )(?<! e )(?<!carro )\b(?:rapid(?:o|inho)|depressa|urgente)[\s.!]*$""" +
            """|\b(?:to|estou) (?:muito |super )?(?:atrasad[oa]|com pressa|com muita pressa|saindo|sem tempo)\b""" +
            """|\b(?:anda|vai|fala) logo\b|\bsem enrolar\b|\bsem enrolacao\b|\bdireto ao ponto\b""",
    )
    private val BRINCANDO = Regex(
        """\bk{3,}\b|\b(?:ha){2,}h?\b|\b(?:he){2,}\b|\b(?:rs){2,}\b|\b(?:to|estou|tava) (?:so )?(?:brincando|zoando)\b|""" +
            """\b(?:e|foi|era) (?:so )?(?:brincadeira|zoeira)\b|\bpiada\b""",
    )
    private val E_IA = Regex(
        """\b(?:voce|vc|ce|tu) (?:e|eh|es) (?:mesmo )?(?:(?:um|uma) )?(?:human[oa]|pessoa|gente|robo|maquina|ia|""" +
            """inteligencia artificial|real|ser humano)(?: (?:de verdade|real|mesmo|ou\b.*))?\W*$""" +
            """|\b(?:to|estou) falando com (?:um|uma) (?:pessoa|robo|maquina|ia|human[oa]|ser humano)\b""",
    )
    private val ESPACOS = Regex("""\s+""")

    private fun simples(texto: String) = Rota.simples(texto).trim().replace(ESPACOS, " ")

    /** Na dúvida, neutro. */
    fun tom(texto: String): Tom {
        val t = simples(texto)
        val midia = MIDIA.containsMatchIn(t) // o título da música não diz como a pessoa está
        return when {
            midia -> Tom.NEUTRO
            CRISE.containsMatchIn(EXAGERO.replace(t, " ")) -> Tom.CRISE
            TRISTE.containsMatchIn(t) -> Tom.TRISTE
            IRRITADA.containsMatchIn(t) -> Tom.IRRITADA
            PRESSA.containsMatchIn(t) -> Tom.PRESSA
            BRINCANDO.containsMatchIn(t) -> Tom.BRINCANDO
            else -> Tom.NEUTRO
        }
    }

    /** O que não pode depender do modelo: acolher em crise e dizer que é uma IA. Chamar depois da trava de portões. */
    fun direta(texto: String): String? = when {
        tom(texto) == Tom.CRISE -> ACOLHIMENTO
        E_IA.containsMatchIn(simples(texto)) -> SOU_IA.random()
        else -> null
    }
}
