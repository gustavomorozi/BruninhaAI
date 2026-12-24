package ai.bruninha.app.habilidades

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import java.time.LocalDateTime

interface GuardaMemoria {
    fun ler(): List<String>
    /** false = não conseguiu gravar. */
    fun salvar(fatos: List<String>): Boolean
}

private const val MAXIMO = 40
private const val LETRAS = 200

private val GUARDAR = setOf(
    "lembre", "lembra", "anota", "anote", "guarda", "guarde", "memoriza", "memorize", "grava", "grave", "remember",
)
private val ESQUECER = setOf("esqueca", "esquece", "esquecer", "forget", "apaga", "apague")
private val SECRETAS = setOf(
    "senha", "senhas", "password", "passwords", "passcode", "pin", "token", "tokens", "chave", "chaves", "cvv",
    "segredo", "credencial",
)
private val VAZIAS = setOf(
    "que", "de", "do", "da", "dos", "das", "o", "a", "os", "as", "um", "uma", "eu", "meu", "minha", "meus", "minhas",
    "e", "em", "no", "na", "sobre", "isso", "disso", "the", "my", "i", "that", "about", "is", "am", "are", "me",
)

/** Senha, PIN, chave ou número de cartão/documento: não se guarda. */
internal fun pareceSegredo(texto: String): Boolean {
    val p = palavras(texto).map { it.n }
    if (p.any { it in SECRETAS }) return true
    if (p.any { it.startsWith("cart") || it == "card" } && p.count { w -> w.any(Char::isDigit) } > 0) return true
    if (p.any { it == "codigo" || it == "code" } && p.any { it in setOf("seguranca", "acesso", "alarme", "portao", "security", "access", "alarm") }) return true
    // número comprido (cartão, documento), mesmo dito em grupos
    var digitos = 0
    for (c in texto) {
        if (c.isDigit()) digitos++ else if (c != ' ' && c != '-' && c != '.' && c != '/') digitos = 0
        if (digitos >= 11) return true
    }
    // sequência longa de letras e números misturados
    return texto.split(' ').any { w -> w.length >= 20 && w.any(Char::isDigit) && w.any(Char::isLetter) }
}

/** O que a pessoa pediu para guardar sobre ela. */
class Memoria(
    private val guarda: GuardaMemoria,
    private val agora: () -> LocalDateTime = { LocalDateTime.now() },
) : Habilidade {
    private class Espera(val conversa: Int, val expira: LocalDateTime, val apagar: List<String>)

    private var espera: Espera? = null

    override fun fatos(): List<String> = guarda.ler().takeLast(MAXIMO)

    /** Para a tela de Ajustes. false = não conseguiu gravar. */
    fun esquecer(fato: String): Boolean = guarda.salvar(guarda.ler() - fato)
    fun esquecerTudo(): Boolean = guarda.salvar(emptyList())

    override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
        if (pedido.bloqueado) return ensaio().tentar(pedido.copy(bloqueado = false), continua)?.let { RespostaLocal.DESBLOQUEIE }
        val anterior = espera
        espera = null
        val ingles = pedido.idioma.startsWith("en")
        val p = semCortesia(palavras(pedido.texto), pedido.nome)
        if (p.isEmpty()) return null
        if (anterior != null && continua && anterior.conversa == pedido.conversa && !agora().isAfter(anterior.expira)) {
            if (confirmou(p)) return apagar(anterior.apagar, ingles)
            if (desistiu(p, ingles)) {
                return RespostaLocal(if (ingles) "Okay, I kept everything." else "Tudo bem, não apaguei nada.")
            }
        }
        return contar(p, ingles) ?: esquecer(p, pedido.conversa, ingles) ?: guardar(p, ingles)
    }

    /** Cópia sem fatos e que não grava: com a tela bloqueada, só para saber se o pedido é daqui. */
    private fun ensaio(): Memoria {
        val copia = Memoria(
            object : GuardaMemoria {
                override fun ler() = emptyList<String>()
                override fun salvar(fatos: List<String>) = false
            },
            agora,
        )
        copia.espera = espera
        return copia
    }

    private fun guardar(p: List<Palavra>, ingles: Boolean): RespostaLocal? {
        fun n(i: Int) = p.getOrNull(i)?.n.orEmpty()
        if (n(0) !in GUARDAR) return null
        var i = 1
        if (n(i) == "se") i++
        // "guarde na memória que..."
        if (n(i) == "na" && n(i + 1) == "memoria" || n(i) == "in" && n(i + 1) == "mind") i += 2
        val disso = n(i) == "disso" || n(i) == "isso" || n(i) == "this"
        if (disso) i++
        if (n(i) == "de") i++
        i += when {
            n(i) == "que" || n(i) == "that" -> 1
            disso -> 0
            // em inglês: "remember I live in X", "remember my ..."
            n(0) == "remember" && n(i) in setOf("i", "my", "im") -> 0
            else -> return null
        }
        if (p.any { it.n in setOf("lembrete", "lembretes", "reminder", "alarme", "alarm", "timer") }) return null
        val fato = p.drop(i).joinToString(" ") { it.original }.trim(' ', ',', '.', ';', ':', '!')
        if (fato.isEmpty() || fato.endsWith("?")) return null
        if (pareceSegredo(fato)) {
            return RespostaLocal(
                if (ingles) "I don't store passwords, codes, keys or card numbers. Nothing was saved."
                else "Não guardo senha, código, chave nem número de cartão. Nada foi salvo.",
            )
        }
        if (fato.length > LETRAS) {
            return RespostaLocal(
                if (ingles) "That is too long. Say it in a shorter way. Nothing was saved."
                else "Ficou comprido demais. Diga de um jeito mais curto. Não salvei.",
            )
        }
        val fatos = guarda.ler()
        if (fatos.any { simples(it) == simples(fato) }) {
            return RespostaLocal(if (ingles) "I already knew that." else "Isso eu já tinha anotado.")
        }
        if (fatos.size >= MAXIMO) {
            return RespostaLocal(
                if (ingles) "I already keep $MAXIMO things. Ask me to forget one first."
                else "Já guardo $MAXIMO coisas. Peça para eu esquecer alguma antes.",
            )
        }
        val ok = guarda.salvar(fatos + fato)
        return RespostaLocal(
            if (ok) (if (ingles) "Saved: $fato." else "Anotado: $fato.")
            else if (ingles) "I couldn't save it." else "Não consegui salvar.",
        )
    }

    private fun contar(p: List<Palavra>, ingles: Boolean): RespostaLocal? {
        val frase = p.joinToString(" ") { it.n }.replace("voce ", "").replace("vc ", "")
        val perguntas = listOf(
            "o que sabe sobre mim", "o que sabes sobre mim", "o que sabe de mim", "o que lembra sobre mim",
            "o que lembra de mim", "o que se lembra de mim", "o que se lembra sobre mim", "minhas memorias",
            "quais sao minhas memorias", "what do know about me", "what do remember about me", "what do you know about me",
            "what do you remember about me", "what do you remember",
        )
        if (frase !in perguntas) return null
        val fatos = fatos()
        if (fatos.isEmpty()) {
            return RespostaLocal(
                if (ingles) "You haven't asked me to remember anything yet." else "Você ainda não me pediu para guardar nada.",
            )
        }
        return RespostaLocal((if (ingles) "You told me: " else "Você me contou: ") + fatos.joinToString("; ") + ".")
    }

    private fun esquecer(p: List<Palavra>, conversa: Int, ingles: Boolean): RespostaLocal? {
        val verbo = p.first().n
        if (verbo !in ESQUECER) return null
        if (p.any { it.n in setOf("lembrete", "lembretes", "alarme", "alarmes", "timer", "reminder", "reminders", "alarm") }) return null
        var resto = p.drop(1).map { it.n }
        val memoria = resto.any { it.startsWith("memoria") || it == "memory" || it == "memories" }
        // "apaga" só é comigo quando fala da memória
        if ((verbo == "apaga" || verbo == "apague") && !memoria) return null
        resto = resto.filter { !it.startsWith("memoria") && it != "memory" && it != "memories" }
        val tudo = resto.any { it == "tudo" || it == "everything" || it == "all" } || memoria
        val termos = resto.filter { it !in VAZIAS && it !in setOf("tudo", "everything", "all", "sabe", "voce", "contei", "disse", "falei") }
        val fatos = guarda.ler()
        if (tudo && termos.isEmpty()) {
            if (fatos.isEmpty()) return RespostaLocal(if (ingles) "I have nothing saved." else "Não tenho nada guardado.")
            return confirmar(
                fatos, conversa,
                if (ingles) "Forget all ${fatos.size} things? Say yes to confirm."
                else "Esquecer tudo o que guardei (${fatos.size})? Diga sim para confirmar.",
            )
        }
        // "esquece isso", "esquece, deixa": desistência, não é memória
        if (termos.isEmpty() || termos.all { it in NAO }) return null
        val achados = fatos.filter { fato ->
            val tem = palavras(fato).map { it.n.take(5) }
            termos.all { it.take(5) in tem }
        }
        return when (achados.size) {
            0 -> RespostaLocal(if (ingles) "I had nothing like that saved." else "Eu não tinha nada parecido guardado.")
            1 -> apagar(achados, ingles)
            else -> confirmar(
                achados, conversa,
                (if (ingles) "Forget these ${achados.size}? " else "Esquecer estes ${achados.size}? ") +
                    achados.joinToString("; ") + if (ingles) ". Say yes to confirm." else ". Diga sim para confirmar.",
            )
        }
    }

    private fun confirmar(apagar: List<String>, conversa: Int, fala: String): RespostaLocal {
        espera = Espera(conversa, agora().plusMinutes(2), apagar)
        return RespostaLocal(fala, espera = true)
    }

    private fun apagar(quais: List<String>, ingles: Boolean): RespostaLocal {
        val ok = guarda.salvar(guarda.ler().filter { it !in quais })
        return RespostaLocal(
            if (!ok) (if (ingles) "I couldn't delete it." else "Não consegui apagar.")
            else if (quais.size == 1) (if (ingles) "Forgotten." else "Esqueci.")
            else if (ingles) "Forgot ${quais.size} things." else "Esqueci ${quais.size} coisas.",
        )
    }
}
