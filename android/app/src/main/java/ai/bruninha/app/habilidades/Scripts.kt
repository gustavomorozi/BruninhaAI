package ai.bruninha.app.habilidades

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaCasa
import ai.bruninha.app.base.RespostaLocal
import ai.bruninha.app.seguranca.FiltroTrancas
import java.text.Normalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** Modo "script temporário" do programa do PC (scripts_temporarios.py): frases da casa, com esperas, guardadas no celular. */
data class Script(val nome: String, val passos: List<String>)

interface GuardaDeScripts {
    fun ler(): List<Script>
    /** false = não gravou. */
    fun gravar(lista: List<Script>): Boolean
}

/** Travas e leitura dos passos. Valem ao criar e de novo ao rodar. */
object RegrasScripts {
    const val MAX_PASSOS = 10
    const val MAX_SCRIPTS = 50
    const val MAX_ESPERA = 600
    private const val MAX_LETRAS = 90

    private val SENSIVEL = Regex(
        """\b(?:alarmes?|sirenes?|cameras?|fechaduras?|trancas?|destranc\w*|cofres?|cadeados?|gas|fogao|forno|aquecedor\w*|""" +
            """geladeiras?|freezer|roteador\w*|modem|internet|wi ?-?fi|servidor\w*|disjuntor\w*|nvr|senhas?|tokens?|codigos?|pix|compr\w+|""" +
            """pag(?:a|ar|amento)|arquivos?|formata\w*|todos? os aparelhos|a casa toda|a casa inteira)\b|https?://|www\.|@""",
    )
    private val PORTA = Regex("""\bport(?:ao|oes|as?)\b""")
    private val GRAUS = Regex("""\bar\b.*?\b(\d{1,2})(?: graus)?$""")
    internal const val VERBO =
        """(?:lig(?:a|ar|ue)|deslig(?:a|ar|ue)|acend(?:e|er|a)|apag(?:a|ar|ue)|aument(?:a|ar|e)|diminu(?:i|ir|a)|""" +
            """abaix(?:a|ar|e)|coloc(?:a|ar)|coloque|bot(?:a|ar|e)|poe|por(?= (?:o|a|os|as) )|mud(?:a|ar|e)|deix(?:a|ar|e)|""" +
            """ajust(?:a|ar|e)|toc(?:a|ar)|toque|paus(?:a|ar|e)|abr(?:e|ir|a)|fech(?:a|ar|e)|ativ(?:a|ar|e)|desativ(?:a|ar|e)|""" +
            """inici(?:a|ar|e)|rod(?:a|ar|e)|esper(?:a|ar|e)|aguard(?:a|ar|e)|""" +
            """entr(?:a|ar|e)|procur(?:a|ar|e)|pesquis(?:a|ar|e)|busc(?:a|ar)|busque|assist(?:e|ir))"""
    private val QUANDO = Regex(
        """\b(?:quando (?:eu|voce|ele|ela|a|o|as|os|for|der|chegar)|(?:se|caso) (?:eu|voce|ele|ela|a|o|estiver|tiver|for)|sempre que|""" +
            """tod[oa]s? (?:o |a |os |as )?(?:dia|noite|manha|hora|segunda|sexta|domingo)\w*|amanha|daqui a|""" +
            """as \d+|as (?:uma|duas|tres|quatro|cinco|seis|sete|oito|nove|dez|onze|doze) horas|ate as)\b""",
    )
    private val ENCHE = Regex("""^(?:e|ai|entao|depois|em seguida|por fim|por favor|quero que|que|para|pra|voce|ela|tambem|primeiro|agora|quero|vai|pode)\s+""")
    private val CORTE = Regex("""(?<!\d)[,.;:]|[,.;:](?!\d)|\b(?:e )?(?:depois|em seguida|por fim)\b|\be (?=(?:o|a|os|as) )""")
    private val VERBOS = Regex("""\b$VERBO\b""")
    private val COMECA_COM_VERBO = Regex("""^$VERBO\b""")
    private val ARTIGO = Regex("""^(?:o|a|os|as) \w""")
    private val VERBO_E_ARTIGO = Regex("""^$VERBO\b\s*(?:(?:o|a|os|as)\b\s*)?""")
    private val SOBRA = Regex("""\s+(?:e|por favor|que)$""", RegexOption.IGNORE_CASE)
    private val ESPERA = Regex("""^(?:esper|aguard)\w*(?: por| uns| mais)* (\d+|[a-z]+) (segundo|minuto)s?\W*$""")
    private val NUMEROS: Map<String, Double> =
        "zero um dois tres quatro cinco seis sete oito nove dez".split(" ").mapIndexed { i, n -> n to i.toDouble() }.toMap() +
            mapOf(
                "uma" to 1.0, "duas" to 2.0, "quinze" to 15.0, "vinte" to 20.0, "trinta" to 30.0, "quarenta" to 40.0, "cinquenta" to 50.0,
                "sessenta" to 60.0, "meio" to 0.5, "dezesseis" to 16.0, "dezessete" to 17.0, "dezoito" to 18.0, "dezenove" to 19.0,
            )
    private val MARCAS = Regex("""\p{M}+""")
    private val INVISIVEL = Regex("""\p{Cf}""")

    /** Minúsculas e sem acento, com o mesmo tamanho do original em NFC. */
    internal fun plano(texto: String): String = buildString {
        for (c in Normalizer.normalize(texto, Normalizer.Form.NFC)) {
            append(Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0].lowercaseChar())
        }
    }

    /** Para as travas: sem caracteres invisíveis nem formas "enfeitadas" de letras. */
    private fun visto(texto: String): String {
        val t = Normalizer.normalize(INVISIVEL.replace(texto, ""), Normalizer.Form.NFKC).lowercase()
        return MARCAS.replace(Normalizer.normalize(t, Normalizer.Form.NFD), "")
    }

    fun segundos(passo: String): Int? {
        val m = ESPERA.find(plano(passo.trim())) ?: return null
        val n = m.groupValues[1].toDoubleOrNull() ?: NUMEROS[m.groupValues[1]] ?: return null
        val s = n * (if (m.groupValues[2] == "minuto") 60 else 1)
        return if (s >= 1 && s <= MAX_ESPERA) s.toInt() else null
    }

    /** Palavra proibida no texto (um passo, um nome, uma fala ou os passos juntos). */
    fun proibido(texto: String, nome: String): String? {
        val q = visto(texto)
        // Um filtro novo a cada vez: aqui não há conversa anterior para lembrar.
        if (FiltroTrancas().recusa(texto, nome, "") || PORTA.containsMatchIn(q)) return "Portão, porta e fechadura não entram em script."
        SENSIVEL.find(q)?.let { return "Por segurança, “${it.value}” fica de fora dos scripts." }
        if (q.any { it.isLetter() && it !in 'a'..'z' }) return "Há letras que eu não reconheço. Escreva de novo."
        return null
    }

    /** Por que este passo não pode; null quando pode. */
    fun motivo(passo: String, nome: String): String? {
        val p = passo.trim()
        val q = plano(p)
        if (p.length > MAX_LETRAS) return "O passo está comprido demais."
        if (q.startsWith("esper") || q.startsWith("aguard")) {
            return if (segundos(p) == null) "Não entendi a espera. Use segundos ou minutos, até dez minutos." else null
        }
        proibido(p, nome)?.let { return it }
        if (!COMECA_COM_VERBO.containsMatchIn(q)) return "Cada passo começa com a ação, como “ligar” ou “apagar”."
        if (QUANDO.containsMatchIn(q)) return "Script temporário não tem horário nem condição."
        val graus = GRAUS.find(q)?.groupValues?.get(1)?.toInt()
        if (graus != null && graus !in 16..30) return "O ar vai de 16 a 30 graus."
        return null
    }

    /** A lista inteira: cada passo e os comandos juntos, para uma ordem proibida não ser partida em dois. */
    fun motivoDaLista(passos: List<String>, nome: String): String? {
        if (passos.isEmpty()) return "Falta pelo menos um passo."
        if (passos.size > MAX_PASSOS) return "Cabem até $MAX_PASSOS passos."
        passos.forEachIndexed { i, p -> motivo(p, nome)?.let { return "Passo ${i + 1}: $it" } }
        val comandos = passos.filter { segundos(it) == null }.map { it.trim() }
        if (comandos.isEmpty()) return null
        // Também emendados sem o verbo e o artigo dos seguintes: "desliga todos os" + "liga aparelhos".
        val emendados = comandos.drop(1).fold(comandos[0]) { junto, p -> "$junto ${p.drop(VERBO_E_ARTIGO.find(plano(p))?.value?.length ?: 0)}" }
        return proibido(comandos.joinToString(" "), nome) ?: proibido(emendados, nome)
    }

    class Separados(val passos: List<String>, val recusa: String?)

    /** As ações ditas, na ordem. Nada é inventado: cada passo é um pedaço da própria fala. */
    fun separar(fala: String, nome: String): Separados {
        val texto = Normalizer.normalize(fala.trim().replace(Regex("""\s+"""), " "), Normalizer.Form.NFC)
        val liso = plano(texto)
        fun recusa(motivo: String) = Separados(emptyList(), motivo)
        // A fala inteira primeiro: um pedaço descartado não pode esconder uma ordem proibida.
        proibido(texto, nome)?.let { return recusa(it) }
        if (QUANDO.containsMatchIn(liso)) return recusa("Script temporário não tem horário nem condição, só ações na hora.")
        if (Regex("""\b(?:nao|nunca)\b""").containsMatchIn(liso)) return recusa("Não entendi bem. Diga uma ação de cada vez.")
        val cortes = sortedSetOf(0, texto.length)
        CORTE.findAll(liso).forEach {
            cortes.add(it.range.first)
            cortes.add(it.range.last + 1)
        }
        VERBOS.findAll(liso).forEach { cortes.add(it.range.first) }
        val saida = mutableListOf<String>()
        var verbo = ""
        for ((de, ate) in cortes.toList().zipWithNext()) {
            var p = texto.substring(de, ate).trim { it in " ,.;:!?" }
            while (true) {
                val m = ENCHE.find(plano(p) + " ") ?: break
                p = p.drop(m.value.length).trim()
            }
            p = SOBRA.replace(p, "")
            val q = plano(p)
            if (q.isEmpty() || q in listOf("e", "depois", "em seguida", "por fim")) continue
            val m = COMECA_COM_VERBO.find(q)
            if (m != null) {
                verbo = p.take(m.value.length)
                if (q.length == m.value.length) continue // "liga" solto, sem dizer o quê
            } else if (verbo.isNotEmpty() && ARTIGO.containsMatchIn(q) && !plano(verbo).let { it.startsWith("esper") || it.startsWith("aguard") }) {
                p = "$verbo $p" // "apaga a luz e a fita"
            } else {
                continue // conversa no meio da fala
            }
            saida.add(p)
        }
        saida.forEach { x -> motivo(x, nome)?.let { return recusa(it) } }
        return Separados(saida, null)
    }

    /** Como o nome é comparado: sem acento, sem "modo", sem "o". */
    fun chave(nome: String): String {
        val palavras = Regex("[a-z0-9]+").findAll(plano(nome)).map { it.value }.toList()
        val sobra = setOf("o", "a", "um", "uma", "modo", "script", "roteiro", "temporario", "de")
        return palavras.dropWhile { it in sobra }.joinToString(" ")
    }

    private val PREFIXO_DE_NOME = Regex("""^(?:(?:o nome (?:e|dele e|vai ser)|(?:pode )?cham\w+(?: de)?|se chama|nome)\s+)?(?:(?:o|a|modo|script|roteiro)\s+)*""")
    private val NOME_QUE_E_RESPOSTA = Regex("""^(?:sim|nao|pode|isso|ok|certo|claro|cancel\w*|desist\w*|pronto|terminei)$""")

    fun limparNome(dito: String): String {
        var n = Normalizer.normalize(dito, Normalizer.Form.NFC).replace(Regex("""[^\p{L}\p{M}\p{N}_\s-]"""), " ")
        n = n.trim().replace(Regex("""\s+"""), " ")
        n = n.drop(PREFIXO_DE_NOME.find(plano(n))?.value?.length ?: 0).trim()
        return n.replaceFirstChar { it.uppercase() }
    }

    fun motivoDoNome(limpo: String, assistente: String): String? {
        val k = chave(limpo)
        if (proibido(limpo, assistente) != null || proibido("abre $limpo", assistente) != null) return "Esse nome eu não uso, por segurança. Escolha outro."
        if (k.split(" ").size > 8 || k.length !in 3..60 || NOME_QUE_E_RESPOSTA.matches(k)) return "Use um nome curto, de até oito palavras."
        if (COMECA_COM_VERBO.containsMatchIn(k) || k == chave(assistente)) return "Esse nome se confunde com um pedido. Escolha outro."
        return null
    }
}

class Scripts(
    private val guarda: GuardaDeScripts,
    private val pedir: suspend (String) -> RespostaCasa,
    private val agora: () -> Long = { System.nanoTime() / 1_000_000 },
    private val esperar: suspend (Long) -> Unit = { delay(it) },
) : Habilidade {
    private enum class Fase { MONTANDO, NOMEANDO, CONFIRMANDO, APAGANDO }

    private data class Modo(val fase: Fase, val conversa: Int, val ate: Long, val passos: List<String> = emptyList(), val nome: String = "")

    private var modo: Modo? = null
    private val rodando = mutableSetOf<String>()

    fun lista(): List<Script> = guarda.ler()

    private fun achar(nome: String): Script? {
        val k = RegrasScripts.chave(nome)
        return lista().firstOrNull { RegrasScripts.chave(it.nome) == k }
    }

    /** null = guardou; senão, o motivo. [antigo] é o nome do script que está sendo editado. */
    fun salvar(nome: String, passos: List<String>, assistente: String, antigo: String? = null): String? {
        val limpo = RegrasScripts.limparNome(nome)
        RegrasScripts.motivoDoNome(limpo, assistente)?.let { return it }
        val ditos = passos.map { it.trim() }.filter { it.isNotEmpty() }
        RegrasScripts.motivoDaLista(ditos, assistente)?.let { return it }
        val k = RegrasScripts.chave(limpo)
        val velho = antigo?.let(RegrasScripts::chave)
        val todos = lista()
        if (k != velho && todos.any { RegrasScripts.chave(it.nome) == k }) return "Já existe um script com esse nome."
        val novo = Script(limpo, ditos)
        val onde = todos.indexOfFirst { RegrasScripts.chave(it.nome) == velho }
        if (onde < 0 && todos.size >= RegrasScripts.MAX_SCRIPTS) return "Cabem até ${RegrasScripts.MAX_SCRIPTS} scripts. Apague um antes."
        val nova = if (onde < 0) todos + novo else todos.toMutableList().also { it[onde] = novo }
        return if (guarda.gravar(nova)) null else "Não consegui guardar."
    }

    fun apagar(nome: String): Boolean {
        val k = RegrasScripts.chave(nome)
        val todos = lista()
        val resto = todos.filter { RegrasScripts.chave(it.nome) != k }
        return resto.size < todos.size && guarda.gravar(resto)
    }

    /** Um passo por vez; para no primeiro que não for confirmado. Cancelar a coroutine interrompe na hora. */
    suspend fun rodar(nome: String, assistente: String): String {
        val script = achar(nome) ?: return "Não tenho um script temporário chamado $nome."
        RegrasScripts.motivoDaLista(script.passos, assistente)?.let { return "Não rodei ${script.nome}, nenhum passo foi feito. $it" }
        val k = RegrasScripts.chave(script.nome)
        if (!synchronized(rodando) { rodando.add(k) }) return "${script.nome} já está rodando."
        try {
            var confirmados = 0
            script.passos.forEachIndexed { i, passo ->
                currentCoroutineContext().ensureActive()
                val falha = RegrasScripts.motivo(passo, assistente) ?: run {
                    val s = RegrasScripts.segundos(passo)
                    if (s != null) {
                        esperar(s * 1000L)
                        null
                    } else {
                        falhaDe(mandar(passo)).also { if (it == null) confirmados++ }
                    }
                }
                if (falha != null) {
                    val antes = when (confirmados) {
                        0 -> "Antes dele, nenhum comando foi confirmado."
                        1 -> "Antes dele, 1 comando foi confirmado."
                        else -> "Antes dele, $confirmados comandos foram confirmados."
                    }
                    val depois = if (i < script.passos.lastIndex) " Os passos seguintes não foram feitos." else ""
                    return "Parei ${script.nome} no passo ${i + 1}, “$passo”: $falha $antes$depois"
                }
            }
            return if (confirmados == 0) "${script.nome} terminou; só tinha esperas." else "Pronto: a casa confirmou os comandos de ${script.nome}."
        } finally {
            synchronized(rodando) { rodando.remove(k) }
        }
    }

    private suspend fun mandar(passo: String): RespostaCasa = try {
        pedir(passo)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        RespostaCasa.SemConfirmacao
    }

    /** null = a casa confirmou. */
    private fun falhaDe(r: RespostaCasa): String? = when (r) {
        is RespostaCasa.Respondeu ->
            if (r.confirmado && !r.fala.trimEnd().endsWith("?")) null else "a casa respondeu, mas não confirmou."
        RespostaCasa.NaoEntendeu -> "a casa não entendeu, e ele não foi feito."
        RespostaCasa.NaoConectou -> "não consegui falar com a casa, e ele não foi feito."
        RespostaCasa.ChaveRecusada -> "a casa recusou a chave, e ele não foi feito."
        RespostaCasa.SemConfirmacao -> "a casa não respondeu; não dá para saber se ele foi feito."
        RespostaCasa.Bloqueado -> "ele é bloqueado por segurança e não foi enviado."
    }

    // -- por voz ----------------------------------------------------------------

    override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
        val texto = pedido.texto.trim()
        val liso = RegrasScripts.plano(texto)
        if (pedido.bloqueado) {
            // Sobre a tela bloqueada só roda; o que mostra ou muda a lista espera, sem perder o que estava sendo montado.
            val meu = (continua && modo != null) || listOf(CRIAR, LISTAR, APAGAR).any { it.containsMatchIn(liso) }
            if (meu) return RespostaLocal.DESBLOQUEIE
        }
        val m = modo
        if (m != null && (!continua || m.conversa != pedido.conversa || agora() > m.ate)) modo = null
        modo?.let { atual -> return seguir(atual, texto, liso, pedido) }

        CRIAR.find(liso)?.let {
            val resto = Normalizer.normalize(texto, Normalizer.Form.NFC).drop(it.value.length)
                .trim { c -> c in " ,.;:!?" }
            val inicio = montar(emptyList(), pedido)
            return if (resto.isEmpty()) {
                inicio.copy(fala = "Vamos lá. Diga os passos, um de cada vez. No fim, diga “pronto”.")
            } else {
                juntar(emptyList(), resto, pedido)
            }
        }
        if (LISTAR.containsMatchIn(liso)) {
            val nomes = lista().map { it.nome }
            return RespostaLocal(
                if (nomes.isEmpty()) "Você ainda não tem scripts temporários." else "Seus scripts: ${nomes.joinToString(", ")}.",
            )
        }
        RODAR.find(liso)?.let {
            // Nome que não é daqui pode ser um script da casa: deixa seguir.
            val script = achar(it.groupValues[1]) ?: return null
            return RespostaLocal(rodar(script.nome, pedido.nome))
        }
        APAGAR.find(liso)?.let {
            val script = achar(it.groupValues[1])
                ?: return RespostaLocal("Não tenho um script temporário chamado ${it.groupValues[1]}.")
            modo = Modo(Fase.APAGANDO, pedido.conversa, agora() + VALIDADE, nome = script.nome)
            return RespostaLocal("Apago o script ${script.nome}?", espera = true)
        }
        return null
    }

    private fun seguir(m: Modo, texto: String, liso: String, pedido: PedidoLocal): RespostaLocal? {
        if (DESISTE.containsMatchIn(liso)) {
            modo = null
            return RespostaLocal(if (m.fase == Fase.APAGANDO) "Não apaguei." else "Cancelado. Não guardei nada.")
        }
        return when (m.fase) {
            Fase.APAGANDO -> {
                modo = null
                when {
                    SIM.matches(liso) -> RespostaLocal(if (apagar(m.nome)) "Apaguei ${m.nome}." else "Não consegui apagar.")
                    NAO.containsMatchIn(liso) -> RespostaLocal("Não apaguei.")
                    else -> null // mudou de assunto
                }
            }
            Fase.MONTANDO -> when {
                TIRAR.containsMatchIn(liso) -> {
                    val resto = m.passos.dropLast(1)
                    montar(resto, pedido).copy(
                        fala = if (m.passos.isEmpty()) "Não há passo para tirar." else "Tirei “${m.passos.last()}”. O que mais?",
                    )
                }
                PRONTO.containsMatchIn(liso) -> {
                    val motivo = RegrasScripts.motivoDaLista(m.passos, pedido.nome)
                    if (motivo != null) {
                        montar(m.passos, pedido).copy(fala = "$motivo O que você quer fazer?")
                    } else {
                        modo = m.copy(fase = Fase.NOMEANDO, ate = agora() + MONTANDO)
                        RespostaLocal("Que nome eu dou a esse script?", espera = true)
                    }
                }
                else -> juntar(m.passos, texto, pedido)
            }
            Fase.NOMEANDO -> {
                val nome = RegrasScripts.limparNome(texto)
                val motivo = RegrasScripts.motivoDoNome(nome, pedido.nome)
                    ?: if (achar(nome) != null) "Já existe um script com esse nome." else null
                if (motivo != null) {
                    modo = m.copy(ate = agora() + MONTANDO)
                    RespostaLocal("$motivo Qual vai ser o nome?", espera = true)
                } else {
                    modo = m.copy(fase = Fase.CONFIRMANDO, ate = agora() + VALIDADE, nome = nome)
                    RespostaLocal("$nome: ${m.passos.joinToString("; ")}. Posso guardar?", espera = true)
                }
            }
            Fase.CONFIRMANDO -> when {
                SIM.matches(liso) -> {
                    modo = null
                    val erro = salvar(m.nome, m.passos, pedido.nome)
                    RespostaLocal(erro ?: "Guardei ${m.nome}. Para usar, diga “roda o script ${m.nome}”.")
                }
                NAO.containsMatchIn(liso) -> montar(m.passos, pedido).copy(
                    fala = "Não guardei. Mude os passos e diga “pronto”, ou diga “cancela”.",
                )
                else -> {
                    modo = m.copy(ate = agora() + VALIDADE)
                    RespostaLocal("Guardo o script ${m.nome}? Diga sim, não ou cancela.", espera = true)
                }
            }
        }
    }

    private fun montar(passos: List<String>, pedido: PedidoLocal): RespostaLocal {
        modo = Modo(Fase.MONTANDO, pedido.conversa, agora() + MONTANDO, passos)
        return RespostaLocal("", espera = true)
    }

    private fun juntar(antes: List<String>, texto: String, pedido: PedidoLocal): RespostaLocal {
        val s = RegrasScripts.separar(texto, pedido.nome)
        val todos = antes + s.passos
        val motivo = s.recusa
            ?: (if (s.passos.isEmpty()) "Não entendi como ação. Diga um passo, “pronto” ou “cancela”." else null)
            ?: RegrasScripts.motivoDaLista(todos, pedido.nome)
        if (motivo != null) return montar(antes, pedido).copy(fala = "$motivo O que mais eu coloco?")
        return montar(todos, pedido).copy(fala = "Anotei: ${s.passos.joinToString("; ")}. O que mais?")
    }

    private companion object {
        const val MONTANDO = 7_200_000L
        const val VALIDADE = 180_000L

        // "clipes temporário" é como o reconhecedor de voz às vezes escreve "script temporário".
        val CRIAR = Regex(
            """^\W*(?:eu )?(?:quero |vamos |pode |vou )?(?:cri(?:a|ar|e)|faz(?:er)?|faca|mont(?:a|ar|e)) (?:um |uns |o |os )?(?:novo )?""" +
                """(?:e?scripts?|iscripts?|roteiros?|e?scrip|e?strips?|clip(?:e|es|s)?|crip\w*|scritp?s?|esquip\w*) temporarios?\b""",
        )
        val LISTAR = Regex("""^\W*(?:quais|que|lista\w*|me (?:diz|fala|mostra)|mostra\w*|fala)\b.{0,25}\b(?:e?scripts?|roteiros?)\b(?!.*\b(?:home|cri\w+)\b)""")
        private const val O_SCRIPT = """(?:o |meu )?(?:e?scripts?|iscripts?|roteiros?)(?: temporario)?(?: chamado| do| da| de)? (.+?)\W*$"""
        val RODAR = Regex("""^\W*(?:rod(?:a|ar|e)|execut(?:a|ar|e))\s+$O_SCRIPT""")
        val APAGAR = Regex("""^\W*(?:apag\w+|exclu\w+|remov\w+|delet\w+|esquec\w+)\s+$O_SCRIPT""")
        val DESISTE = Regex("""^\W*(?:cancel\w*|desist\w*|esquece|deixa (?:pra|para) la|sair|sai|para)(?: (?:isso|tudo|o modo|do modo|o script))?\W*$""")
        val TIRAR = Regex("""^\W*(?:tir(?:a|ar|e)|remov\w+|apag(?:a|ar|ue))\s+(?:o )?ultim[oa](?: passo)?\W*$""")
        val PRONTO = Regex("""^\W*(?:pronto|terminei|e so(?: isso)?|so isso|salv(?:a|ar|e)|pode salvar)\W*$""")
        val SIM = Regex("""^\W*(?:(?:sim|pode|isso|salva\w*|salve|confirm\w+|ok|certo|claro|perfeito|quero|guarda\w*|pode salvar)\b[\s,.!]*)+(?:mesmo|por favor)?\W*$""")
        val NAO = Regex("""^\W*(?:nao|errado|errou|muda|mudar|troca|trocar|refaz|de novo)\b""")
    }
}
