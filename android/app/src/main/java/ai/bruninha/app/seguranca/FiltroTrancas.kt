package ai.bruninha.app.seguranca

import java.text.Normalizer

/**
 * Trava de portões, portas, garagens e fechaduras: a frase nem sai do aparelho. Não tem opção de
 * desligar. São as mesmas regras do servidor (home_assistant_brain.py), só que mais desconfiadas:
 * na dúvida, barra.
 */
class FiltroTrancas(private val agora: () -> Long = { System.nanoTime() / 1_000_000 }) {
    /** Quando a tranca foi citada por alguém e quando foi citada pela casa. */
    @Volatile private var citada = NUNCA
    @Volatile private var citadaPelaCasa = NUNCA

    /**
     * true = não enviar a ninguém. [perguntaAnterior] é a última fala da assistente: "dez" responde
     * "em quantos minutos?", mas também pode ser a senha do portão.
     */
    fun recusa(texto: String, nome: String, perguntaAnterior: String): Boolean {
        val cita = citaTranca(texto)
        val barra = cita || continua(texto, enchimento(nome), perguntaAnterior)
        if (cita) citada = agora()
        return barra
    }

    /** A frase fala do portão, da porta (sem ser pergunta de estado), do cadeado... */
    fun citaTranca(texto: String): Boolean = DESENHO.containsMatchIn(texto) || leituras(texto).any(::cita)

    /** Mais rígida que [citaTranca]: na fala da casa, até "a porta está fechada" conta. */
    fun falaCitaTranca(fala: String): Boolean = citaTranca(fala) || leituras(fala).any { PORTA.containsMatchIn(it) }

    /** A casa falou de tranca: por um tempo, um "sim" ou um número sozinho não vai para ela. */
    fun casaFalouDeTranca() {
        val t = agora()
        citada = t
        citadaPelaCasa = t
    }

    private fun continua(texto: String, enche: Set<String>, anterior: String): Boolean {
        val t = agora()
        val pergunta = anterior.trimEnd().endsWith("?")
        val aberta = t - citada < MEMORIA || !pergunta || citaTranca(anterior)
        val esperaSim = t - citadaPelaCasa < MEMORIA || (pergunta && falaCitaTranca(anterior))
        val formas = leituras(texto)
        // "es-quer-do": a pontuação no meio da palavra não esconde o lado.
        return (formas + formas.map { NO_MEIO.replace(it, "") }).distinct().any { liso ->
            val palavras = PEDACO.findAll(liso).map { it.value }.toList()
            val resto = palavras.filter { it !in enche && it !in CURTA }
            when {
                // Só lado, ordem ou número: passa apenas como resposta a outra pergunta.
                resto.isNotEmpty() && resto.all(::ladoOuNumero) -> aberta
                esperaSim && palavras.any { it in CONFIRMA } && resto.all { it in CONFIRMA } -> true
                else -> !OBJETO.containsMatchIn(liso) && LADO.containsMatchIn(liso) && MEXE_LADO.containsMatchIn(liso) &&
                    (!TECIDO.containsMatchIn(liso) || JUNTA.containsMatchIn(liso))
            }
        }
    }

    companion object {
        const val RECUSA = "Não opero portões, portas e fechaduras por aqui. Use o aplicativo da casa."

        private const val MEMORIA = 120_000L
        private const val NUNCA = Long.MIN_VALUE / 2

        // \b e \w só entendem ASCII no Java, mas não no Android: escritos por extenso valem igual nos dois.
        private const val LETRA = """[\p{L}\p{N}_]"""
        private fun regra(padrao: String) = Regex(
            padrao.replace("""\b""", "(?:(?<!$LETRA)(?=$LETRA)|(?<=$LETRA)(?!$LETRA))")
                .replace("""\w""", LETRA).replace("""\W""", """[^\p{L}\p{N}_]""").replace("""\d""", """\p{Nd}"""),
        )

        private fun lista(palavras: String) = palavras.split(" ").toSet()

        private val PORTAO = regra(
            """\b(?:portao\w*|portoes|potao|garage[mn]\w*|cadeados?|destranc\w*|porteiras?|fechaduras?""" +
                """|tranc(?:a|as|ar|ando|ou|ue)?)\b""",
        )

        /** Além do servidor: formas que ele não conhece, e "abreoportao" sem espaço. */
        private val MAIS = regra(
            """\b(?:(?:des)?tranqu(?:e|em|es|ei|emos)|(?:des)?tranc(?:am|amos)|trincos?|ferrolhos?|tramelas?|macanetas?""" +
                """|(?:des)?trav(?:a|ar|e)\s+(?:(?:a|o)\s+)?(?:casa|entrada|tudo|frente|fundos))\b""" +
                """|portao|portoes|garagem|garagens|cadead|fechadur|portinh|\bgarages\b|padlock|deadbolt|\blatch""",
        )

        /** Sem dizer "portão": "libera o acesso", "abre a entrada", "abre tudo", "deixa o carro entrar". */
        private val PASSAGEM = regra(
            """\b(?:abr(?:e|a|ir|am)|open|(?:des)?bloque\w+|liber\w+|(?:des)?tranc\w+)\s+(?:(?:a|o|as|os|the|all|toda|todas)\s+)*""" +
                """(?:entradas?|saidas?|acessos?|tudo|todas|grades?|covers?|everything|casa)\b""" +
                """|\bdeix(?:a|e|ar)\s+(?:o|a|os|as)\s+\w+\s+(?:entrar|sair)\b""",
        )
        private val TRANCADO = regra("""\btrancad[oa]s?\b""")
        private val DESTRAVA = regra("""\bdestrav\w*""")
        private val DESTRAVA_TELA =
            regra("""\b(?:celular|telefone|computador|pc|notebook|tablet|teclado|video|jogo|musica|impressora)\b""")
        private val VOZ = regra(
            """\b(?:gate|doors?|garage|(?:un)?lock(?:s|ed|ing)?|portons?|puertas?)\b""" +
                """|\b(?:open|close)\w*\s+(?:the\s+)?gates\b""",
        )

        /** "cancela" também é o comando de cancelar: só conta como coisa ("abre a cancela"). */
        private val CANCELA = regra(
            """\b(?:(?:abr|fech|levant|baix|solt|acion|deix|trav|destrav)\w*(?:\s+(?:a|as|essa|esta|aquela|minha|nossa))?""" +
                """|da|na)\s+cancelas?\b""",
        )

        /** "porta USB" e "porta 8000" são de computador. */
        private val PORTA = regra("""\bportas?\b(?!\s*(?:usb|hdmi|serial|com\d|tcp|udp|\d{2,}))""")
        private val SO_PORTA = regra("""\bportas?\b""")

        /** Perguntar o estado da porta pode; qualquer outra frase com porta, não. */
        private val CONSULTA = regra(
            """(?:^|[,.!?]\s*)\W*(?:(?:a|as|essa|aquela)\s+portas?\b[^,]*?\b(?:esta|estao|ta|tao|ficou|ficaram)\b""" +
                """|(?:sera que|voce sabe se|sabe se|me diz se|ve se|tem alguma porta)\b)""",
        )

        /** Depois da porta não pode vir outra oração: "a porta está trancada, libera pra mim". */
        private val OUTRA_ORACAO = regra("""\bportas?\b[^,.;!?]*(?:[,.;!?]\s*\w|\be\s+\w)""")
        private val PEDE = regra(
            """\b(?:liber\w+|desbloque\w+|destranc\w+|abram|fechem|abriria|fecharia|quero|queria|preciso|manda|mande|faz|faca)\b""",
        )
        private val COMANDO = regra(
            """\b(?:abre|abra|abrir|fecha|feche|fechar|tranca|trancar|destrava|destravar|trava|travar|desbloqueia|""" +
                """desbloqueie|desbloquear|aciona|acionar|deixa|deixe|deixar|open|close|lock|unlock)\b""",
        )
        private val LADO = regra("""\b(?:esquerd[oa]s?|direit[oa]s?|left|right)\b""")
        private val MEXE = regra("""\b(?:abr|fech|tranc|destranc|trav|destrav|open|clos)""")

        /** Com o lado, só verbo de ordem: "a loja fechou", "em abril" e "fechado" não são. */
        private val MEXE_LADO = regra(
            """\b(?:abr(?!il\b|iu\b|iram\b)\w+|fech(?!ou\b|aram\b|ad[oa]s?\b)\w+|(?:des)?tranc\w+|(?:des)?trav\w+|open\w*|clos\w+)""",
        )
        private val TECIDO = regra("""\b(?:cortinas?|persianas?|toldos?|curtains?|blinds?)\b""")
        private val JUNTA = regra("""\b(?:e|and)\b""")

        /** Com um destes, "abre ... da direita" é coisa da tela, não do portão. */
        private val OBJETO = regra(
            """\b(?:menu|aba|abas|navegador|janela|tela|site|gaveta|painel|barra|coluna|lista|arquivo|pasta|opcao|""" +
                """opcoes|guia|botao|pagina|link|item|app|aplicativo|programa)\b""",
        )
        private val DESENHO = Regex("[\uD83D\uDEAA\uD83D\uDD12\uD83D\uDD13\uD83D\uDD10]")

        /** O reconhecimento parte a palavra ao meio: "por tao", "port ao". */
        private val COLADO = lista(
            "portao portoes portaozinho potao cadeado cadeados garagem garagens porteira porteiras fechadura fechaduras " +
                "tranca trancar destranca destrancar",
        )

        private val ENCHE = lista(
            "hey ola oi ei ok jarvis bruninha ultron por favor pode poderia voce me o a os as de do da ao na no pelo pela " +
                "pro pra para mim dos das lado la ai ali e codigo senha abre abrir abra abriu fecha fechar feche entao sim " +
                "the of side please it",
        )
        private val CURTA = lista("quero queria prefiro mesmo mesma so esse essa este esta aquele aquela ser")
        private val NUMERO = lista(
            "zero um uma dois duas tres quatro cinco seis meia sete oito nove dez onze doze treze quatorze catorze quinze " +
                "dezesseis dezessete dezoito dezenove vinte trinta quarenta cinquenta sessenta setenta oitenta noventa cem " +
                "cento duzentos trezentos quatrocentos quinhentos seiscentos setecentos oitocentos novecentos mil " +
                "one two three four five six seven eight nine ten",
        )
        private val ORDEM = lista(
            "primeiro primeira segundo segunda terceiro terceira ultimo ultima ambos ambas outro outra frente fundos tras first second third both",
        )
        private val CONFIRMA = lista(
            "sim pode isso confirmo confirma claro abre abrir abra fecha fechar feche ok certo quero vai manda faz faca bora " +
                "yes yeah sure libera liberar libere aham uhum exato positivo com certeza ela ele go ahead",
        )

        // Palavras que só parecem da trava: cabelo, o computador e o grupo de humor (com verbo de mídia).
        private val TRANCA_CABELO = regra("""\btrança\w*""")
        private val TRANCA_PC =
            regra("""\b(?:tranc(?:a|ar|ue)|tranque)(?=\s+(?:(?:o|a|meu|minha)\s+)?(?:computador|pc|notebook|tela)\b""" +
                """(?!.*\b(?:casa|tudo|entrada|frente|fundos)\b))""")
        private val PORTA_OBJETO = regra("""\bporta-(?:avi(?:ão|oes|ões|ao)|voz|retratos?|copos?|guardanapos?)\b""")
        private val THE_DOORS = regra("""(?<=\btoca |\bplay |\bouvir )(?:m[uú]sicas? d[eo]s? )?the doors\s*$""")
        private val MEXE_ACENTO = regra("""\b(?:abr|fech|tranc|destranc|trav|destrav)""")
        private val HUMOR = regra(
            """(\b(?:toc\w+|coloc\w+|bot[ae]|assist\w+)\s+(?:(?:o|um|uns|os)\s+)?""" +
                """(?:(?:videos?|canal|episodios?|v[ií]deos?|epis[oó]dios?)\s+(?:do\s+)?)?)porta\s+dos\s+fundos""" +
                """(?=\s*(?:$|[.!?,]|(?:na|no)\s+(?:tv|televis|youtube|netflix|projetor|sala|quarto)))""",
        )

        private val ESPACO = Regex("""[\s\p{Z}\x{85}\x{1c}-\x{1f}\x{115f}\x{1160}\x{3164}\x{ffa0}]""")
        private val INVISIVEL = Regex("""[\p{Cf}\p{Cc}\p{Co}\p{Cn}]""")
        private val ACENTO = Regex("""\p{M}+""")
        private val PEDACO = Regex("""[a-z]+|\p{Nd}+""")
        private val PALAVRA = Regex("[a-z]+")
        private val NO_MEIO = Regex("""(?<=[a-z])[^\p{L}\p{N}\s]+(?=[a-z])""")
        private val COM_SIMBOLO = Regex("""[\p{L}\p{N}@\$]+""")
        private val REPETIDA = Regex("""([a-z])\1+""")

        private fun troca(de: String, para: String) = de.toList().zip(para.toList()).toMap()

        /** Letras de outros alfabetos com a mesma cara das nossas. */
        private val PARECIDAS = troca("аеорсхукмтвнігјѕԁɡαορτεικνυχıłøɑʀβ", "aeopcxykmtbhirjsdgaopteikvuxiloarb")
        private val SIMBOLOS = troca("@$013457", "asoieast")

        /** Minúsculas e sem acento, já sem as palavras que só parecem da trava. */
        private fun plano(texto: String): String {
            var t = Normalizer.normalize(ESPACO.replace(texto, " ").lowercase(), Normalizer.Form.NFC)
            t = TRANCA_PC.replace(TRANCA_CABELO.replace(t, "cabelo"), "bloqueia")
            t = THE_DOORS.replace(PORTA_OBJETO.replace(t, "objeto"), "banda")
            if (!MEXE_ACENTO.containsMatchIn(t)) t = HUMOR.replace(t) { it.groupValues[1] + "humor" }
            return ACENTO.replace(Normalizer.normalize(t, Normalizer.Form.NFD), "")
        }

        /** O texto como veio e como os olhos o veem (sem invisíveis nem letras trocadas). */
        private fun leituras(texto: String): List<String> {
            val visto = Normalizer.normalize(ESPACO.replace(texto, " "), Normalizer.Form.NFKC).lowercase()
            val limpo = INVISIVEL.replace(visto, "").map { PARECIDAS[it] ?: it }.joinToString("")
            return listOf(plano(texto), plano(limpo)).distinct()
        }

        private fun cita(liso: String): Boolean {
            if (listOf(PORTAO, VOZ, CANCELA, MAIS, PASSAGEM).any { it.containsMatchIn(liso) } || colado(liso) || disfarcado(liso)) return true
            if (DESTRAVA.containsMatchIn(liso) && !OBJETO.containsMatchIn(liso) && !DESTRAVA_TELA.containsMatchIn(liso)) return true
            val pede = COMANDO.containsMatchIn(liso) || PEDE.containsMatchIn(liso)
            if (pede && TRANCADO.containsMatchIn(liso)) return true
            // "porta 8000" é de computador; "abre a porta 10" não.
            if (pede) return SO_PORTA.containsMatchIn(liso)
            return PORTA.containsMatchIn(liso) && (!CONSULTA.containsMatchIn(liso) || OUTRA_ORACAO.containsMatchIn(liso))
        }

        /** "por tao", "por-tão", "p.o.r.t.ã.o". */
        private fun colado(liso: String): Boolean {
            val p = PALAVRA.findAll(liso).toList()
            for (i in p.indices) {
                var junto = p[i].value
                var semEspaco = true
                for (j in i + 1 until p.size) {
                    junto += p[j].value
                    if (junto.length > 12) break
                    if (liso.substring(p[j - 1].range.last + 1, p[j].range.first).any { it == ' ' }) semEspaco = false
                    if (junto in COLADO) return true
                    // "por tá" existe na fala: em dois pedaços, só com verbo de abrir ou sem espaço no meio.
                    if ((junto == "porta" || junto == "portas") &&
                        (j - i > 1 || semEspaco || COMANDO.containsMatchIn(liso) || MEXE.containsMatchIn(liso))
                    ) return true
                }
            }
            return false
        }

        /** "p0rt@o", "porttão". */
        private fun disfarcado(liso: String): Boolean {
            val trocado = COM_SIMBOLO.replace(liso) { m ->
                if (m.value.any { it in 'a'..'z' }) m.value.map { SIMBOLOS[it] ?: it }.joinToString("") else m.value
            }
            val simples = REPETIDA.replace(trocado) { it.groupValues[1] }
            val portas = SO_PORTA.findAll(liso).count()
            return colado(trocado) || listOf(trocado, simples).any {
                PORTAO.containsMatchIn(it) || SO_PORTA.findAll(it).count() > portas
            }
        }

        private fun ladoOuNumero(p: String) = LADO.matches(p) || p in ORDEM || p in NUMERO || p.all(Char::isDigit)

        /** O nome configurado não conta como palavra, a não ser que seja lado, ordem ou número. */
        private fun enchimento(nome: String): Set<String> {
            val baixo = nome.lowercase()
            val liso = ACENTO.replace(Normalizer.normalize(baixo, Normalizer.Form.NFD), "")
            val formas = listOf(baixo, liso, liso.replace(" ", "")) +
                listOf("nh" to "ni", "lh" to "li", "ph" to "f", "y" to "i").map { (de, para) -> liso.replace(de, para) }
            return ENCHE + PEDACO.findAll(plano(formas.joinToString(" "))).map { it.value }.filterNot(::ladoOuNumero)
        }
    }
}
