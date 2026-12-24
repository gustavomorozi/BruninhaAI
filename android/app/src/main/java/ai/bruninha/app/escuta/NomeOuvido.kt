package ai.bruninha.app.escuta

import java.text.Normalizer
import kotlin.math.max

/**
 * Decide se um texto ouvido chama a assistente e separa o pedido dito junto. O som é comparado, e não
 * a escrita: "Edith" vale como "edite" ou "etith". Chamar é diferente de citar ("a Edith é legal"):
 * essa parte segue as mesmas regras de src/ultron/chamado.py, com uma cópia da tabela de casos de lá.
 */
class NomeOuvido(nome: String, apelidos: String = "", sensibilidade: Int = 3) {
    private class Alvo(val som: String, val palavras: Int, val primos: Set<String>)

    private class Achado(val i: Int, val f: Int, val nota: Float, val palavras: Int)

    private val minimo = MINIMOS[sensibilidade.coerceIn(1, 5) - 1]
    private val alvos = (listOf(nome) + apelidos.split(','))
        .map { it.trim() }
        .filter { som(it).length >= 2 }
        .map { Alvo(som(it), PALAVRA.findAll(it).count(), primos(plano(it))) }
        .distinctBy { it.som }

    /** O pedido sem o nome ("" quando só chamaram), ou null se não é com ela. */
    fun chamado(frase: String): String? {
        val texto = Normalizer.normalize(frase.take(MAIOR_FALA), Normalizer.Form.NFC)
        val p = plano(texto)
        for (a in achados(texto)) {
            pedidoEm(texto, p, a.i, a.f)?.let { return semNomeNasPontas(it) }
        }
        return null
    }

    /** O nome aparece, mesmo que só citado. */
    fun tem(frase: String): Boolean = achados(frase.take(MAIOR_FALA)).isNotEmpty()

    /** Como o nome e os apelidos de uma palavra podem estar escritos no vocabulário do reconhecedor. */
    private val grafias = (listOf(nome) + apelidos.split(','))
        .map { it.trim().lowercase() }
        .filter { PALAVRA.matches(it) && som(it).length >= 3 }
        .flatMap { n ->
            val simples = plano(n)
            var falada = simples.replace("th", "t").replace("ph", "f").replace('y', 'i').replace('w', 'v').replace(DOBRADA, "$1")
            if (falada.last() in "tdkgpbf") falada += "e"
            listOf(n, simples, falada)
        }.toSet()

    /** O que a escuta dedicada pode ouvir: o nome, palavras comuns para ele não ganhar tudo, e "outra coisa". */
    val gramatica: String = (grafias + ISCAS.filter { isca -> alvos.none { parecido(it.som, som(isca)) >= 0.7f } } + "[unk]")
        .joinToString(",", "[", "]") { "\"$it\"" }

    private val minimoSom = MINIMOS_SOM[sensibilidade.coerceIn(1, 5) - 1]

    private fun ondeSoa(alvo: List<Palavra>) = alvo.indexOfFirst { it.texto in grafias && it.certeza >= minimoSom }

    fun soa(dito: Dito): Boolean = ondeSoa(dito.alvo) >= 0

    /**
     * O chamado que só a escuta dedicada percebeu. Ela confunde "edita" com "Edith": sem muita certeza, só vale
     * com o nome sozinho ou seguido de um pedido claro. null = não é com ela.
     */
    fun chamadoPeloSom(dito: Dito): List<Palavra>? {
        val i = ondeSoa(dito.alvo)
        if (i < 0) return null
        val n = dito.alvo[i]
        val certo = n.certeza >= CERTEZA_DO_SOM
        fun texto(p: List<Palavra>) = plano(p.joinToString(" ") { it.texto })
        if (dito.alvo.take(i).all { it.texto in CUMPRIMENTOS }) {
            val depois = dito.livre.filter { (it.de + it.ate) / 2 > n.ate }.dropWhile { plano(it.texto) in RESTOS }
            if (depois.isEmpty()) return depois.takeIf { i == dito.alvo.lastIndex }
            return depois.takeIf { pede(texto(it)) || certo && !FALA_DELA.containsMatchIn(texto(it)) }
        }
        if (!certo || i != dito.alvo.lastIndex) return null
        return dito.livre.filter { (it.de + it.ate) / 2 < n.de }.takeIf { it.isNotEmpty() && pede(texto(it)) }
    }

    /** Onde o nome aparece, na ordem do texto. As palavras vizinhas também são tentadas juntas ("é dite"). */
    private fun achados(texto: String): List<Achado> {
        val palavras = PALAVRA.findAll(texto).toList()
        val todos = ArrayList<Achado>()
        for (alvo in alvos) {
            val maior = if (alvo.som.length < 4) alvo.palavras else alvo.palavras + 1
            for (i in palavras.indices) {
                for (n in 1..maior) {
                    val ultima = palavras.getOrNull(i + n - 1) ?: break
                    val trecho = texto.substring(palavras[i].range.first, ultima.range.last + 1)
                    val nota = nota(alvo, trecho, n) ?: continue
                    todos += Achado(palavras[i].range.first, ultima.range.last + 1, nota, n)
                }
            }
        }
        val escolhidos = ArrayList<Achado>()
        for (a in todos.sortedWith(compareBy({ -it.nota }, { it.palavras }, { it.i }))) {
            if (escolhidos.none { a.i < it.f && it.i < a.f }) escolhidos += a
        }
        return escolhidos.sortedBy { it.i }
    }

    /** null = não soa como o nome. */
    private fun nota(alvo: Alvo, trecho: String, palavras: Int): Float? {
        val s = som(trecho)
        if (s.isEmpty()) return null
        if (s == alvo.som) return 1f
        if (plano(trecho) in alvo.primos) return null
        // Bruninha não atende por Bruninho.
        val (a, b) = alvo.som.last() to s.last()
        if (a != b && a in VOGAIS && b in VOGAIS && (a == 'a' || b == 'a')) return null
        val curto = alvo.som.length <= 4
        val exigido = when {
            palavras > alvo.palavras -> if (curto) 0.97f else max(minimo, 0.9f)
            curto -> max(minimo, if (minimo < MINIMOS[2]) 0.85f else 0.9f)
            else -> minimo
        }
        val nota = parecido(alvo.som, s)
        return nota.takeIf { it >= exigido }
    }

    /** O pedido, se o nome em [i], [f] é um chamado; null se é só citação. */
    private fun pedidoEm(texto: String, p: String, i: Int, f: Int): String? {
        fun inicioDaFrase(ate: Int) = p.substring(0, ate).lastIndexOfAny(FIM_DE_FRASE) + 1
        val corte = inicioDaFrase(i)
        val antes = p.substring(corte, i)
        val depois = p.substring(f)
        val virgulaAntes = VIRGULA_ANTES.containsMatchIn(antes)
        val virgulaDepois = VIRGULA_DEPOIS.containsMatchIn(depois)
        val pergunta = p.trimEnd().endsWith("?")
        val nadaDepois = FIM_EDUCADO.matches(depois)

        // "Acende a luz. Bruninha.": a transcrição pôs ponto onde havia vírgula.
        if (nadaDepois && antes.isBlank() && corte > 1) {
            val frase = inicioDaFrase(corte - 1)
            if (pede(p.substring(frase, corte))) return texto.substring(frase, corte)
        }
        val cumprimento = CUMPRIMENTO.matches(antes)
        if (cumprimento || SO_CHAMA.matches(antes)) {
            if (nadaDepois) return if (cumprimento) texto.substring(corte, i) else ""
            val vale = virgulaDepois || pergunta || PERGUNTA.containsMatchIn(depois) || SEM_PONTO.containsMatchIn(depois) ||
                ME_ESCUTA.matches(depois) || !FALA_DELA.containsMatchIn(depois)
            return if (vale) texto.substring(f) else null
        }
        if (ARTIGO.containsMatchIn(antes) && SO_CHAMA.matches(ARTIGO.replace(antes, ""))) {
            return if ((virgulaDepois && pede(depois)) || PERGUNTA.containsMatchIn(depois)) texto.substring(f) else null
        }
        if (CITA.containsMatchIn(antes)) return null
        if (nadaDepois) {
            if (!virgulaAntes && !pergunta && !pede(antes)) return null
            return texto.substring(corte, i).trimEnd(*PONTA) + if (pergunta) "?" else ""
        }
        if (virgulaAntes && virgulaDepois && pede(antes)) {
            return texto.substring(corte, i).trimEnd(*PONTA) + " " + texto.substring(f).trimStart(*PONTA)
        }
        return if (pede(depois)) texto.substring(f) else null
    }

    /** "Bruninha, Bruninha, acende a luz, Bruninha" vira "acende a luz". */
    private fun semNomeNasPontas(pedido: String): String {
        var s = pedido.trimStart(*PONTA, '?').trimEnd(*PONTA)
        while (true) {
            val a = achados(s).firstOrNull()?.takeIf { it.i == 0 } ?: break
            s = s.substring(a.f).trimStart(*PONTA, '?')
        }
        val u = achados(s).lastOrNull() ?: return s
        val sobra = s.substring(u.f).trim(*PONTA, '?')
        return if (sobra.isEmpty() && s.substring(0, u.i).trimEnd().endsWith(",")) s.substring(0, u.i).trimEnd(*PONTA) else s
    }

    companion object {
        /** Quanto o som precisa coincidir em cada sensibilidade, de 1 (só com certeza) a 5 (atende fácil). */
        private val MINIMOS = floatArrayOf(0.97f, 0.92f, 0.86f, 0.81f, 0.76f)
        /** O mesmo para a escuta dedicada, na certeza que o Vosk dá. */
        private val MINIMOS_SOM = floatArrayOf(0.9f, 0.7f, 0.4f, 0.3f, 0.2f)
        /** Medido com voz sintética: o nome bem dito passa de 0,9; "edita" e "é de tarde" ficam abaixo de 0,8. */
        private const val CERTEZA_DO_SOM = 0.9f
        private val CUMPRIMENTOS = setOf("ei", "oi", "olá")
        /** Pedaços do próprio nome que a escuta livre deixa antes do pedido. */
        private val RESTOS = setOf("e", "de", "di", "a", "te", "dita")
        private val DOBRADA = Regex("""(.)\1+""")
        private val ISCAS = (
            "ei oi olá acredite acredito limite medite admite pediu decide crédito débito dívida tinta quente gente tarde diga " +
                "disse digo isso esse este ele ela quem então ainda até antes entre muito também agora depois porque como mais " +
                "bem hoje casa tempo nome vez coisa fazer estava tinha você não sim uma dois três cinco sete vinte trinta aqui " +
                "ali assim sempre nunca pode vai vamos foi ser estar minha meu seu sua nosso para com sem sobre tudo todo toda " +
                "nada alguém ninguém mesmo outro outra primeiro grande novo dia noite semana ano mundo vida gosto acho sabe " +
                "olha falar ouvir ver dizer deixa pessoa criança senhor senhora evite existe insiste permite repete bonito " +
                "elite leite"
            ).split(' ')
        private const val MAIOR_FALA = 2000
        private const val VOGAIS = "aeiou"
        private val PALAVRA = Regex("""[\p{L}\p{M}\p{N}]+""")
        private val PONTA = " \t\r\n,.;:!…-–—\"'“”".toCharArray()
        private val FIM_DE_FRASE = ".!?;…\n".toCharArray()

        /** Vale guardar como jeito de chamar: curto, mas não uma palavra solta qualquer. */
        fun serveDeApelido(ouvido: String): Boolean =
            PALAVRA.findAll(ouvido).count() in 1..4 && som(ouvido).length in 4..24

        /**
         * O que o microfone pegou é a própria voz da assistente. Só vale para fala de três palavras ou mais:
         * a pessoa pode chamar pelo nome logo depois de uma resposta que o contém.
         */
        fun eEco(ouvido: String, falado: String): Boolean {
            val dito = PALAVRA.findAll(plano(ouvido)).map { it.value }.toList()
            if (dito.size < 3) return false
            val dela = PALAVRA.findAll(plano(falado)).map { it.value }.toSet()
            return dito.count { it in dela } >= dito.size * 0.7f
        }

        /** Minúsculas sem acento, letra por letra: uma posição achada aqui vale no original. */
        internal fun plano(s: String): String = buildString(s.length) {
            for (c in s) append(if (c.code < 128) c.lowercaseChar() else Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0].lowercaseChar())
        }

        /** Como a palavra soa em português, uma letra por som. N = nh, L = lh, x = ch. */
        internal fun som(escrita: String): String {
            var s = plano(escrita.replace('ç', 's').replace('Ç', 's')).filter { it.isLetterOrDigit() }
            for ((de, para) in SONS) s = de.replace(s, para)
            if (s.length > 1) {
                s = when (s.last()) {
                    'e' -> s.dropLast(1) + "i"
                    'o' -> s.dropLast(1) + "u"
                    'm' -> s.dropLast(1) + "n"
                    else -> s
                }
            }
            // "Edit" e "edite" soam igual em português.
            return if (s.length >= 4 && s.last() == 'i' && s[s.length - 2] in "tdkgpbf") s.dropLast(1) else s
        }

        private val SONS = listOf(
            "ph" to "f", "th" to "t", "[cs]h" to "x", "nh" to "N", "lh" to "L", "h" to "",
            "([qg])u(?=[eiy])" to "$1", "q" to "k", "s?c(?=[eiy])" to "s", "c" to "k", "g(?=[eiy])" to "j",
            "y" to "i", "w" to "v", "z" to "s", """(.)\1+""" to "$1",
        ).map { (de, para) -> Regex(de) to para }

        private val TROCAS = buildMap {
            for ((par, custo) in listOf(
                "td" to .35f, "pb" to .35f, "kg" to .35f, "fv" to .35f, "xj" to .4f, "sx" to .5f, "sj" to .5f, "ei" to .3f,
                "ou" to .3f, "nN" to .4f, "lL" to .4f, "mn" to .4f, "rl" to .6f, "ae" to .7f, "uv" to .5f, "lu" to .5f,
            )) {
                put(par, custo)
                put(par.reversed(), custo)
            }
        }

        private fun custo(c: Char) = when (c) {
            in VOGAIS, 'r' -> .8f
            else -> 1f
        }

        private fun parecido(a: String, b: String) = 1 - distancia(a, b) / max(a.length, b.length)

        /** Letras a trocar, pôr ou tirar; sons vizinhos (t e d, e e i) custam menos. */
        private fun distancia(a: String, b: String): Float {
            var linha = FloatArray(b.length + 1)
            for (j in b.indices) linha[j + 1] = linha[j] + custo(b[j])
            for (c in a) {
                val nova = FloatArray(b.length + 1)
                nova[0] = linha[0] + custo(c)
                for (j in b.indices) {
                    val troca = if (c == b[j]) 0f else TROCAS["$c${b[j]}"] ?: 1f
                    nova[j + 1] = minOf(linha[j] + troca, linha[j + 1] + custo(c), nova[j] + custo(b[j]))
                }
                linha = nova
            }
            return linha.last()
        }

        /** Outros nomes que o diminutivo esconde: Bruninha não atende por Bruna nem Bruno. */
        private fun primos(nome: String): Set<String> {
            val base = nome.replace(Regex("z?inh[ao]$"), "")
            if (base == nome) return emptySet()
            return listOf("", "a", "o", "ao", "e").flatMap { listOf(base + it, base + it + "s") }.toSet()
        }

        private fun pede(p: String) = ORDEM.containsMatchIn(p) || PERGUNTA.containsMatchIn(p) || ME_ESCUTA.matches(p)

        // As mesmas listas de src/ultron/chamado.py e frontend/src/lib/marca.ts, sobre texto sem acento.
        private const val CHAMA = "(?:ei|oi|ola|opa|alo|hey|hi|he|ok|okay|o|oh|ah|psiu|e ai|entao|escuta|olha|por favor)"
        private val VIRGULA_ANTES = Regex("""[,:–—-]\s*$""")
        private val VIRGULA_DEPOIS = Regex("""^\s*[,:!?.…–—-]""")
        private val SO_CHAMA = Regex("""\W*(?:$CHAMA\b\W*)*""")
        private val CUMPRIMENTO = Regex("""\W*(?:(?:oi|ola|opa)\W+)?(?:bom dia|boa tarde|boa noite)\W*""")
        private val ARTIGO = Regex("""(?:^|\W)(?:a|as|os|uma?)\s*$""")
        private val CITA = Regex(
            """(?<!\w)(?:as?|os?|uma?|d[aeo]s?|n[ao]s?|em|com|sem|pr[ao]|para|pel[ao]|por|sobre|que|se|e|eh|era|foi|""" +
                """ou|nem|sou|minha|meu|nossa|sua|tua|essa|esta|aquela|tal|tia|dona|nome|chama|chamo|chamad[ao]|chamei|""" +
                """falei|falou|falar|disse|dizer|digo|gritei|escrevi|gosto|igual|como|ela|ele|entre|ate|so|vi|ouvi)\s*$""",
        )
        private val ORDEM = Regex(
            """^\W*(?:(?:por favor|agora|entao|me|ja|voce|vc|pode|podes|poderia|consegue|da pra|da para|sera que)\b\W*)*""" +
                """(?:(?:des)?lig(?:a|ue|ar)|acend(?:e|a|er)|apag(?:a|ue|ar)|abr(?:e|a|ir)|fech(?:a|e|ar)|""" +
                """aument(?:a|e|ar)|abaix(?:a|e|ar)|baix(?:a|e|ar)|diminu(?:i|a|ir)|coloc(?:a|ar)|coloque|poe|ponha|""" +
                """por|bot(?:a|e|ar)|toc(?:a|ar)|toque|paus(?:a|e|ar)|par(?:a|e|ar)|continu(?:a|e|ar)|volt(?:a|e|ar)|""" +
                """mand(?:a|e|ar)|envi(?:a|e|ar)|mostr(?:a|e|ar)|diz(?:er)?|diga|fal(?:a|e|ar)|cont(?:a|e|ar)|""" +
                """expli(?:ca|que|car)|lembr(?:a|e|ar)|marc(?:a|ar)|marque|anot(?:a|e|ar)|cri(?:a|e|ar)|faz(?:er)?|faca|""" +
                """busc(?:a|ar)|busque|procur(?:a|e|ar)|pesquis(?:a|e|ar)|calcul(?:a|e|ar)|traduz(?:a|ir)?|le|leia|ler|""" +
                """(?:des)?ativ(?:a|e|ar)|avis(?:a|e|ar)|acord(?:a|e|ar)|cancel(?:a|e|ar)|repet(?:e|ir)|repita|""" +
                """escrev(?:e|a|er)|respond(?:e|a|er)|troc(?:a|ar)|troque|mud(?:a|e|ar)|deix(?:a|e|ar)|tir(?:a|e|ar)|""" +
                """agend(?:a|e|ar)|cham(?:a|e|ar)|ajud(?:a|e|ar)|esper(?:a|e|ar)|chega|silencio|quiet[ao]|""" +
                """tranc(?:a|ar)|tranque|reinici(?:a|e|ar)|minimiz(?:a|e|ar)|maximiz(?:a|e|ar)|""" +
                """quero|queria|preciso|vamos|obrigad[ao]|valeu|tchau|bom dia|boa tarde|boa noite|proxim[ao]|tudo bem)\b""",
        )
        private val PERGUNTA = Regex(
            """^\W*(?:e\s+)?(?:que (?:horas?|dia)|qual|quais|quant[ao]s?|quem|onde|cade|por ?que|o que|oque|""" +
                """como (?:e|esta|ta|vai|faz|faco|eu|se|foi|ficou)|quando (?:e|vai|foi|eu)|""" +
                """vai (?:chover|fazer|ter|esfriar|esquentar)|e (?:verdade|possivel)|tem como|sera que|voce)\b""",
        )
        private val SEM_PONTO = Regex(
            """^\s*(?:(?:e|eh) (?:feriado|verdade|possivel)|(?:esta|ta) (?:chovendo|frio|quente|calor)|""" +
                """tem (?:como|alguem|algo|algum(?:a|as|ns)?|e-?mails?|mensage(?:m|ns)|compromissos?|reuni(?:ao|oes)|""" +
                """lembretes?|recados?|avisos?|notificac(?:ao|oes)))\b""",
        )
        private val ME_ESCUTA = Regex(
            """\W*(?:me (?:escuta|escute|ouve|ouca)|fica (?:me )?(?:ouvindo|escutando)|""" +
                """presta atencao(?: em mim)?)(?: (?:aqui|ai|so|um pouco))*\W*""",
        )
        private val FALA_DELA = Regex(
            """^\s*(?:nao\s+|ja\s+|tambem\s+|so\s+|nunca\s+|sempre\s+|ainda\s+|me\s+|se\s+|te\s+)*(?:e|eh|foi|era|esta|""" +
                """ta|tava|estava|tem|tinha|vai|vem|ia|fica|fez|disse|quer|queria|sabe|pode|veio|mora|gosta|parece|""" +
                """nao|que|do|da|dos|das|dela|dele|com|entende|funciona|ouve|escuta|responde|sao|foram|""" +
                """(?!valeu\b|estou\b)\w{2,}(?:ou|eu|iu)|\w{2,}(?:ava|aram|eram|iram))\b""",
        )
        private val FIM_EDUCADO = Regex("""\W*(?:(?:por favor|ta(?: bom)?|ne|hein|viu|por gentileza|obrigad[ao])\W*)?""")
    }
}
