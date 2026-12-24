package ai.bruninha.app.seguranca

import java.text.Normalizer

/**
 * A única passagem da trava de portões, desligada de fábrica: a frase dita de uma vez, com abrir ou fechar, "portão", um
 * lado e a palavra-chave. Quem confere a palavra é a automação do Home Assistant; aqui ela não é guardada nem mostrada,
 * e nenhum modelo de IA participa. Mesmas regras do programa do PC, com código próprio.
 */
class PassePortao(private val agora: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val erros = ArrayDeque<Long>()
    private var presoAte = Long.MIN_VALUE

    /** Frases erradas demais: por um tempo, nem a certa passa. */
    fun preso() = agora() < presoAte

    fun errou() {
        val t = agora()
        erros.addLast(t)
        while (erros.first() < t - JANELA) erros.removeFirst()
        if (erros.size < TENTATIVAS) return
        presoAte = t + JANELA
        erros.clear()
    }

    fun acertou() = erros.clear()

    companion object {
        /** O que aparece na tela e no histórico no lugar da frase. */
        const val RESUMO = "Pedido do portão (a palavra-chave não aparece aqui)"
        const val COMO = "Para o portão, diga tudo de uma vez: abrir ou fechar o portão, o lado e a palavra-chave."
        const val INTEIRA = "Nada foi feito no portão. Para tentar de novo, diga a frase inteira."
        const val DESBLOQUEIE = "Para o portão, desbloqueie o celular e peça de novo."
        const val PRESO = "Foram muitas tentativas erradas no portão. Espere dez minutos; nada foi feito."
        const val ERRADA = "A casa não reconheceu a frase do portão; nada foi feito."
        const val SEM_CERTEZA = "Mandei o pedido do portão, mas a casa não confirmou. Olhe o portão antes de pedir de novo."
        const val MANDEI = "Pedido do portão enviado."

        private const val JANELA = 600_000L
        private const val TENTATIVAS = 5

        private val ACENTO = Regex("""\p{M}+""")
        private val PALAVRA = Regex("""[a-z]+|\p{Nd}+""")
        private val VERBOS = "abre abra abrir fecha feche fechar".split(" ").toSet()
        private val LADOS = setOf("esquerdo", "direito", "esquerda", "direita")
        private val ENCHE = ("hey ola oi ei ok por favor pode voce o a do da de e lado com pra mim palavra chave senha codigo").split(" ").toSet()
        /** Negação, condição, hora marcada, "os dois": nada disso é um pedido simples de agora. */
        private val FORA = ("nao nunca nem sem se quando depois antes amanha hoje daqui todos todas dois ambos tudo portoes " +
            "garagem porta portas cadeado sera como porque ja").split(" ").toSet()

        private fun palavras(texto: String): List<String> =
            PALAVRA.findAll(ACENTO.replace(Normalizer.normalize(texto.lowercase(), Normalizer.Form.NFD), "")).map { it.value }.toList()

        /** Fala de portão: pode trazer a palavra-chave. */
        fun cita(texto: String) = palavras(texto).any { it.startsWith("portao") || it == "portoes" }

        /** Pede para mexer no portão, mesmo que falte uma parte. */
        fun pede(texto: String) = cita(texto) && palavras(texto).any { it in VERBOS }

        private fun chave(p: List<String>) = p.filter { it !in VERBOS && it !in LADOS && it !in ENCHE && it != "portao" }

        /** A frase pronta para a casa, sem o nome da assistente; null = falta ou sobra alguma coisa. */
        fun completa(texto: String, nome: String): String? {
            if ('?' in texto || texto.length > 120) return null
            val limpo = semNome(texto, nome)
            val p = palavras(limpo)
            val certa = p.count { it == "portao" } == 1 && p.count { it in VERBOS } == 1 && p.count { it in LADOS } == 1 &&
                p.none { it in FORA } && chave(p).size in 1..4
            return limpo.takeIf { certa }
        }

        /** A resposta da casa repete a palavra-chave? Então não é mostrada nem falada. */
        fun revela(resposta: String, frase: String) = palavras(resposta).toSet().let { r -> chave(palavras(frase)).any { it in r } }

        private fun semNome(texto: String, nome: String): String {
            val t = texto.trim().trimEnd('.', '!', ',', ' ')
            val n = nome.trim()
            if (n.isEmpty()) return t
            return t.replace(Regex("""^(?:(?:hey|ol[aá]|oi|ei|ok)[\s,]+)?${Regex.escape(n)}[\s,.!:]+""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""[\s,.!]+${Regex.escape(n)}$""", RegexOption.IGNORE_CASE), "")
        }
    }
}
