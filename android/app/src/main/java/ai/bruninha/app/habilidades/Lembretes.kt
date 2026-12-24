package ai.bruninha.app.habilidades

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import ai.bruninha.app.nucleo.Rota
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

enum class TipoAviso { LEMBRETE, ALARME, TEMPORIZADOR }

/** [id] 0 = ainda não guardado. [relativo]: contado a partir da hora do pedido, não muda com o fuso. */
data class Lembrete(
    val id: Int,
    val texto: String,
    val quando: LocalDateTime,
    val repete: Repeticao = Repeticao.NENHUMA,
    val tipo: TipoAviso = TipoAviso.LEMBRETE,
    val relativo: Boolean = false,
)

interface GuardaLembretes {
    fun todos(): List<Lembrete>
    /** Devolve o lembrete com o id definitivo; null = não conseguiu gravar. */
    fun salvar(lembrete: Lembrete): Lembrete?
    fun apagar(id: Int): Boolean
}

/** NO_HORARIO e PODE_ATRASAR: agendado. SEM_AVISO: agendado, mas as notificações estão desligadas. */
enum class Agendado { NO_HORARIO, PODE_ATRASAR, SEM_AVISO, FALHOU }

interface AgendaDeAvisos {
    fun agendar(lembrete: Lembrete): Agendado
    fun cancelar(id: Int)
}

/** Primeira repetição depois de [agora]; null se não repete. */
fun proximaVez(quando: LocalDateTime, repete: Repeticao, agora: LocalDateTime): LocalDateTime? {
    val dias = when (repete) {
        Repeticao.NENHUMA -> return null
        Repeticao.DIARIA -> 1L
        Repeticao.SEMANAL -> 7L
    }
    var q = quando
    while (!q.isAfter(agora)) q = q.plusDays(dias)
    return q
}

private val DIAS_PT = listOf("segunda", "terça", "quarta", "quinta", "sexta", "sábado", "domingo")
private val DIAS_EN = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
private val HORA = DateTimeFormatter.ofPattern("HH:mm")

/** "hoje às 18:00", "todo dia às 07:00", "dia 25/12 às 09:00". */
fun descreverQuando(quando: LocalDateTime, repete: Repeticao, agora: LocalDateTime, ingles: Boolean = false): String {
    val hora = quando.format(HORA)
    val semana = quando.dayOfWeek.value - 1
    val dias = quando.toLocalDate().toEpochDay() - agora.toLocalDate().toEpochDay()
    val dia = when {
        repete == Repeticao.DIARIA -> if (ingles) "every day" else "todo dia"
        repete == Repeticao.SEMANAL ->
            if (ingles) "every ${DIAS_EN[semana]}" else "${if (semana >= 5) "todo" else "toda"} ${DIAS_PT[semana]}"
        dias == 0L -> if (ingles) "today" else "hoje"
        dias == 1L -> if (ingles) "tomorrow" else "amanhã"
        dias in 2..6 -> if (ingles) "on ${DIAS_EN[semana]}" else DIAS_PT[semana]
        ingles -> "on ${quando.monthValue}/${quando.dayOfMonth}"
        else -> "dia %02d/%02d".format(quando.dayOfMonth, quando.monthValue)
    }
    return "$dia ${if (ingles) "at" else "às"} $hora"
}

internal fun descreverDuracao(d: Duration, ingles: Boolean): String {
    val s = d.seconds
    fun parte(v: Long, pt: String, en: String) = if (v == 0L) null else "$v ${if (ingles) en else pt}${if (v == 1L) "" else "s"}"
    return listOfNotNull(
        parte(s / 3600, "hora", "hour"), parte(s % 3600 / 60, "minuto", "minute"), parte(s % 60, "segundo", "second"),
    ).joinToString(if (ingles) " and " else " e ")
}

// Palavras que podem vir antes do pedido sem mudar o sentido.
private val CORTESIA = setOf(
    "ei", "hey", "oi", "ola", "ok", "entao", "ai", "por", "favor", "please", "voce", "vc", "pode", "poderia",
    "can", "could", "you",
)

/** Tira o nome da assistente e os "por favor" do começo. */
internal fun semCortesia(p: List<Palavra>, nome: String): List<Palavra> {
    val nomes = palavras(nome).map { it.n }.toSet()
    var i = 0
    while (i < p.size && (p[i].n in CORTESIA || p[i].n in nomes)) i++
    var f = p.size
    while (f > i && p[f - 1].n in setOf("por", "favor", "please", "obrigado", "obrigada")) f--
    return p.subList(i, f)
}

internal val SIM = setOf("sim", "pode", "confirmo", "confirma", "confirmado", "isso", "claro", "yes", "yeah", "sure", "confirm", "apagar", "apaga")
internal val NAO = setOf("nao", "cancela", "cancelar", "deixa", "esquece", "no", "nope", "cancel", "nevermind", "nada")

/** "deixa pra lá", "não". "no sábado" não é desistência. */
internal fun desistiu(p: List<Palavra>, ingles: Boolean): Boolean =
    p.size <= 4 && p.first().n in NAO && (ingles || p.size == 1 || p.first().n != "no")

/** Só "sim" e palavras de reforço: "sim, pode apagar". */
internal fun confirmou(p: List<Palavra>): Boolean =
    p.isNotEmpty() && p.all { it.n in SIM || it.n in setOf("tudo", "todos", "do", "it", "please", "por", "favor", "mesmo") } &&
        p.any { it.n in SIM }

private val SUBSTANTIVOS = mapOf(
    "lembrete" to TipoAviso.LEMBRETE, "lembretes" to TipoAviso.LEMBRETE, "reminder" to TipoAviso.LEMBRETE,
    "reminders" to TipoAviso.LEMBRETE, "alarme" to TipoAviso.ALARME, "alarmes" to TipoAviso.ALARME,
    "alarm" to TipoAviso.ALARME, "alarms" to TipoAviso.ALARME, "despertador" to TipoAviso.ALARME,
    "despertadores" to TipoAviso.ALARME, "timer" to TipoAviso.TEMPORIZADOR, "timers" to TipoAviso.TEMPORIZADOR,
    "temporizador" to TipoAviso.TEMPORIZADOR, "temporizadores" to TipoAviso.TEMPORIZADOR,
    "cronometro" to TipoAviso.TEMPORIZADOR,
)
private val CRIAR = setOf(
    "cria", "crie", "criar", "coloca", "coloque", "colocar", "bota", "bote", "poe", "ponha", "adiciona", "adicione",
    "define", "defina", "programa", "programe", "marca", "marque", "agenda", "agende", "anota", "anote",
    "faz", "faca", "inicia", "inicie", "liga", "ligue", "set", "create", "add", "start",
)
private val APAGAR = setOf(
    "apaga", "apague", "apagar", "cancela", "cancele", "cancelar", "exclui", "exclua", "excluir", "remove", "remova",
    "remover", "deleta", "delete", "deletar", "tira", "tire", "desmarca", "desmarque", "esquece", "esqueca",
    "limpa", "limpe", "cancel", "clear",
)
// "desliga o alarme" costuma ser o alarme da casa: estes verbos não valem para "alarme".
private val PARAR = setOf("para", "pare", "parar", "desliga", "desligue", "stop")
private val LISTAR = setOf(
    "quais", "qual", "que", "liste", "listar", "lista", "mostra", "mostre", "mostrar", "ver", "meus", "minhas", "tenho",
    "tem", "quantos", "quanto", "what", "whats", "list", "show", "my", "do", "any", "how", "lembretes", "alarmes", "timers",
)
private val ANTES_DO_PEDIDO = setOf("eu", "quero", "queria", "preciso", "que", "voce", "i", "want", "to", "need", "you")
private val VAZIAS = setOf(
    "o", "a", "os", "as", "de", "do", "da", "das", "dos", "para", "pra", "que", "um", "uma", "meu", "meus", "minha",
    "the", "my", "for", "to", "of", "about", "sobre", "numero", "number", "esse", "este", "aquele", "that", "one",
)

/** O que pode ficar entre o verbo e "timer": "cria um timer", "apaga esse alarme". "Liga a luz com timer" é da casa. */
private val LIGACAO = VAZIAS + setOf(
    "novo", "nova", "outro", "me", "mim", "ai", "todos", "todas", "tudo", "all", "ultimo", "primeiro", "a", "an", "new", "essa", "esta", "aquela",
    "proximo", "agora", "up",
)

private const val LIMITE = 50

private enum class Falta { QUANDO, O_QUE, DURACAO, CONFIRMA, QUAL }

private data class Espera(
    val falta: Falta,
    val conversa: Int,
    val expira: LocalDateTime,
    val tipo: TipoAviso = TipoAviso.LEMBRETE,
    val texto: String = "",
    /** As palavras de tempo já ditas. */
    val trecho: String = "",
    val ids: List<Int> = emptyList(),
    val tentativas: Int = 0,
)

/** Lembretes, alarmes e temporizadores do próprio celular. */
class Lembretes(
    private val guarda: GuardaLembretes,
    private val agenda: AgendaDeAvisos,
    private val agora: () -> LocalDateTime = { LocalDateTime.now() },
) : Habilidade {
    private var espera: Espera? = null

    override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
        if (pedido.bloqueado) return ensaio().tentar(pedido.copy(bloqueado = false), continua)?.let { RespostaLocal.DESBLOQUEIE }
        val anterior = espera
        espera = null
        val ingles = pedido.idioma.startsWith("en")
        val p = semCortesia(palavras(pedido.texto), pedido.nome)
        if (p.isEmpty()) return null
        novo(p, pedido.conversa, ingles)?.let { return it }
        if (anterior == null || !continua || anterior.conversa != pedido.conversa || agora().isAfter(anterior.expira)) return null
        // "Para quando?" ... "apaga a luz": mudou de assunto, e quem atende é a casa.
        val daCasa = when (anterior.falta) {
            Falta.O_QUE -> false
            Falta.QUANDO, Falta.DURACAO -> Rota.pedeCasa(pedido.texto, pedido.nome)
            Falta.QUAL, Falta.CONFIRMA -> Rota.pedeCasa(pedido.texto, pedido.nome) && Rota.citaAparelho(pedido.texto)
        }
        if (daCasa) return null
        return responder(anterior, p, ingles)
    }

    /** Cópia que não grava nem agenda: com a tela bloqueada, só para saber se o pedido é daqui. */
    private fun ensaio(): Lembretes {
        val real = guarda
        val copia = Lembretes(
            object : GuardaLembretes {
                override fun todos() = real.todos()
                override fun salvar(lembrete: Lembrete): Lembrete? = null
                override fun apagar(id: Int) = false
            },
            object : AgendaDeAvisos {
                override fun agendar(lembrete: Lembrete) = Agendado.FALHOU
                override fun cancelar(id: Int) = Unit
            },
            agora,
        )
        copia.espera = espera
        return copia
    }

    private fun perguntar(fala: String, e: Espera): RespostaLocal {
        espera = e
        return RespostaLocal(fala, espera = true)
    }

    private fun esperar(falta: Falta, conversa: Int) = Espera(falta, conversa, agora().plusMinutes(2))

    private fun novo(p: List<Palavra>, conversa: Int, ingles: Boolean): RespostaLocal? =
        apagar(p, conversa, ingles) ?: listar(p, ingles) ?: criar(p, conversa, ingles)

    // -- criar -----------------------------------------------------------------

    private class Gatilho(val de: Int, val ate: Int, val tipo: TipoAviso, val exigeHora: Boolean = false)

    private fun gatilho(p: List<Palavra>): Gatilho? {
        fun n(i: Int) = p.getOrNull(i)?.n.orEmpty()
        /** Entre as posições só há artigo, tempo ("5 minute timer") ou jeito de pedir. */
        fun livre(de: Int, ate: Int): Boolean {
            val meio = p.subList(de, ate).joinToString(" ") { it.original }
            return palavras(QuandoFalado.ler(meio, agora(), Modo.TIMER).resto).all { it.n in LIGACAO || it.n in ANTES_DO_PEDIDO || it.n in CRIAR }
        }
        for (i in p.indices) {
            val a = n(i)
            val b = n(i + 1)
            val lembrar = setOf("lembra", "lembre", "lembrar")
            if (a == "me" && b in lembrar || a in lembrar && b == "me" || a == "remind" && b == "me") {
                return Gatilho(i, i + 2, TipoAviso.LEMBRETE)
            }
            val avisar = setOf("avisa", "avise", "avisar")
            if (a == "me" && b in avisar || a in avisar && b == "me") return Gatilho(i, i + 2, TipoAviso.LEMBRETE, true)
            val acordar = setOf("acorda", "acorde", "acordar", "desperta", "desperte")
            if (a == "me" && b in acordar || a in acordar && b == "me") return Gatilho(i, i + 2, TipoAviso.ALARME)
            if (a == "wake" && b == "me") return Gatilho(i, if (n(i + 2) == "up") i + 3 else i + 2, TipoAviso.ALARME)
            if (a in CRIAR) {
                for (j in i + 1..i + 4) {
                    val tipo = SUBSTANTIVOS[n(j)] ?: continue
                    // "liga o alarme" é o da casa.
                    if (!livre(i + 1, j) || a.startsWith("lig") && n(j).startsWith("alarm")) return null
                    return Gatilho(i, j + 1, tipo)
                }
            }
        }
        // sem verbo de criar: "timer de 5 minutos", "5 minute timer", "alarme para as 7"
        for (i in p.indices) {
            val tipo = SUBSTANTIVOS[n(i)] ?: continue
            if (tipo == TipoAviso.TEMPORIZADOR) return if (livre(0, i)) Gatilho(i, i + 1, tipo, true) else null
            val inicio = i == 0 || i == 1 && n(0) in setOf("um", "uma", "novo", "a", "new")
            if (inicio && n(i + 1) in setOf("para", "pra", "as", "de", "for", "at", "to", "daqui", "em", "amanha")) {
                return Gatilho(0, i + 1, tipo, tipo == TipoAviso.ALARME)
            }
        }
        // "lembrar de tirar o lixo às 8": só com horário, para não engolir pergunta nem fato
        if (n(0) in setOf("lembra", "lembre", "lembrar") && n(1) == "de") return Gatilho(0, 1, TipoAviso.LEMBRETE, true)
        return null
    }

    private fun criar(p: List<Palavra>, conversa: Int, ingles: Boolean): RespostaLocal? {
        val g = gatilho(p) ?: return null
        fun junta(l: List<Palavra>) = l.joinToString(" ") { it.original }
        val depois = p.drop(g.ate)
        val antes = QuandoFalado.ler(junta(p.take(g.de)), agora())
        val sobra = palavras(antes.resto).map { it.n }
        val alarmeOuTimer = g.tipo != TipoAviso.LEMBRETE
        if (g.tipo != TipoAviso.TEMPORIZADOR && sobra.any { it !in ANTES_DO_PEDIDO }) return null
        if (g.tipo == TipoAviso.ALARME && p.any { it.n == "casa" }) return null
        val primeira = depois.firstOrNull()?.n.orEmpty()
        if (primeira in setOf("qual", "quais", "quem", "onde", "como", "quando", "se", "when", "if", "what", "who", "where")) return null
        if (primeira == "o" && depois.getOrNull(1)?.n == "que") return null

        // Em "set a 5 minute timer" a duração vem antes do nome.
        if (g.tipo == TipoAviso.TEMPORIZADOR) return temporizador(junta(p.take(g.ate - 1) + depois), conversa, ingles, g.exigeHora)
        val frase = junta(p.take(g.de) + depois)
        val l = QuandoFalado.ler(frase, agora(), acordar = g.tipo == TipoAviso.ALARME)
        if (l.semSuporte) return semRepeticao(ingles)
        if (g.exigeHora && l.trecho.isEmpty()) return null
        var texto = limpar(l.resto)
        if (alarmeOuTimer && texto.isEmpty()) texto = if (ingles) "Alarm" else "Alarme"
        return completar(esperar(Falta.QUANDO, conversa).copy(tipo = g.tipo, texto = texto, trecho = l.trecho), l, ingles)
    }

    /** Tira "de", "que", "para"... do começo e o que mais sobrou do jeito de pedir. */
    private fun limpar(texto: String): String {
        var p = palavras(texto)
        val inicio = setOf("de", "que", "para", "pra", "to", "that", "about", "of", "sobre", "eu", "quero", "queria", "preciso", "i", "need", "want", "me")
        while (p.isNotEmpty() && p.first().n in inicio) p = p.drop(1)
        return p.joinToString(" ") { it.original }.trim(' ', ',', '.', ';', ':', '!', '?').take(200)
    }

    private fun semRepeticao(ingles: Boolean) = RespostaLocal(
        if (ingles) "I can set one day and one time per reminder, repeating daily or weekly. Nothing was scheduled."
        else "Em cada aviso cabe um dia e um horário, repetindo todo dia ou toda semana. Não agendei nada.",
    )

    /** Pergunta o que faltar; com tudo em mãos, agenda. */
    private fun completar(e: Espera, l: Leitura, ingles: Boolean): RespostaLocal {
        if (e.texto.isEmpty()) {
            return perguntar(if (ingles) "Remind you about what?" else "Lembrar do quê?", e.copy(falta = Falta.O_QUE))
        }
        val quando = l.quando ?: return perguntar(
            when {
                e.tipo == TipoAviso.ALARME -> if (ingles) "For what time?" else "Para que horas?"
                else -> if (ingles) "When?" else "Para quando?"
            },
            e.copy(falta = Falta.QUANDO),
        )
        return agendar(Lembrete(0, e.texto, quando, l.repete, e.tipo, l.relativo), null, ingles)
    }

    private fun temporizador(frase: String, conversa: Int, ingles: Boolean, semVerbo: Boolean): RespostaLocal? {
        val l = QuandoFalado.ler(frase, agora(), Modo.TIMER)
        val d = l.duracao
        if (d != null && l.quando != null) {
            return agendar(Lembrete(0, "Timer", l.quando, tipo = TipoAviso.TEMPORIZADOR, relativo = true), d, ingles)
        }
        // "timer" solto numa conversa não vira pergunta
        if (semVerbo && palavras(frase).isNotEmpty()) return null
        return perguntar(if (ingles) "For how long?" else "De quanto tempo?", esperar(Falta.DURACAO, conversa))
    }

    private fun agendar(novo: Lembrete, duracao: Duration?, ingles: Boolean): RespostaLocal {
        if (guarda.todos().size >= LIMITE) {
            return RespostaLocal(
                if (ingles) "You already have $LIMITE reminders. Delete some first."
                else "Já há $LIMITE lembretes. Apague algum antes.",
            )
        }
        val falhou = RespostaLocal(
            if (ingles) "I couldn't schedule it. Nothing was saved." else "Não consegui agendar. Nada foi marcado.",
        )
        val salvo = guarda.salvar(novo) ?: return falhou
        val resultado = agenda.agendar(salvo)
        if (resultado == Agendado.FALHOU) {
            guarda.apagar(salvo.id)
            return falhou
        }
        val quando = descreverQuando(salvo.quando, salvo.repete, agora(), ingles)
        if (resultado == Agendado.SEM_AVISO) {
            return RespostaLocal(
                if (ingles) "I saved it for $quando, but notifications are off, so I won't be able to show it. Turn them on in Settings."
                else "Anotei para $quando, mas as notificações estão desligadas e não vou conseguir mostrar o aviso. Ligue nos Ajustes.",
            )
        }
        var fala = when {
            duracao != null -> descreverDuracao(duracao, ingles).let {
                if (ingles) "Timer started: $it." else "Timer de $it iniciado."
            }
            salvo.tipo == TipoAviso.ALARME -> if (ingles) "Alarm set for $quando." else "Alarme marcado para $quando."
            ingles -> "Okay, I'll remind you to ${salvo.texto} $quando."
            else -> "Combinado, vou te lembrar de ${salvo.texto} $quando."
        }
        if (resultado == Agendado.PODE_ATRASAR) {
            fala += if (ingles) " Without the exact alarm permission it may be a few minutes late."
            else " Sem a permissão de alarmes exatos, o aviso pode atrasar alguns minutos."
        }
        return RespostaLocal(fala)
    }

    // -- listar e apagar -------------------------------------------------------

    private fun ordenados() = guarda.todos().sortedBy { it.quando }

    private fun dizer(l: Lembrete, ingles: Boolean): String {
        val quando = descreverQuando(l.quando, l.repete, agora(), ingles)
        return when (l.tipo) {
            TipoAviso.LEMBRETE -> "${l.texto}, $quando"
            TipoAviso.ALARME -> "${if (ingles) "alarm" else "alarme"} $quando" +
                if (l.texto == "Alarme" || l.texto == "Alarm") "" else " (${l.texto})"
            TipoAviso.TEMPORIZADOR -> {
                val falta = descreverDuracao(Duration.between(agora(), l.quando).let { if (it.isNegative) Duration.ZERO else it }, ingles)
                if (ingles) "timer with $falta left" else "timer faltando $falta"
            }
        }
    }

    private fun listar(p: List<Palavra>, ingles: Boolean): RespostaLocal? {
        val frase = p.joinToString(" ") { it.n }
        val paraLembrar = frase.startsWith("o que tenho para lembrar") || frase.startsWith("o que voce tem para me lembrar")
        val nome = p.firstOrNull { it.n in SUBSTANTIVOS }?.n
        if (!paraLembrar) {
            if (nome == null || p.first().n !in LISTAR || p.size > 9) return null
            val meu = nome.endsWith("s") || p.any { it.n in setOf("meu", "meus", "tenho", "quanto", "my", "tem", "have") }
            if (!meu || p.any { it.n == "casa" || it.n in CRIAR }) return null
        }
        val tipo = nome?.let { SUBSTANTIVOS[it] } ?: TipoAviso.LEMBRETE
        val lista = ordenados().filter { tipo == TipoAviso.LEMBRETE || it.tipo == tipo }
        // "tenho alarme?" sem nenhum meu pode ser o alarme da casa
        if (lista.isEmpty() && nome == "alarme" && p.none { it.n in setOf("meu", "meus") }) return null
        if (lista.isEmpty()) {
            return RespostaLocal(
                when (tipo) {
                    TipoAviso.LEMBRETE -> if (ingles) "You have no reminders." else "Você não tem lembretes."
                    TipoAviso.ALARME -> if (ingles) "You have no alarms." else "Você não tem alarmes."
                    TipoAviso.TEMPORIZADOR -> if (ingles) "No timer is running." else "Não há timer rodando."
                },
            )
        }
        val itens = lista.take(5).joinToString("; ") { dizer(it, ingles) }
        val mais = lista.size - 5
        val fim = if (mais <= 0) "." else if (ingles) "; and $mais more." else "; e mais $mais."
        return RespostaLocal((if (ingles) "You have ${lista.size}: " else "Você tem ${lista.size}: ") + itens + fim)
    }

    private fun apagar(p: List<Palavra>, conversa: Int, ingles: Boolean): RespostaLocal? {
        val verbo = p.first().n
        if (verbo !in APAGAR && verbo !in PARAR) return null
        val i = p.indexOfFirst { it.n in SUBSTANTIVOS }
        if (i < 1 || i > 4 || p.any { it.n == "casa" } || p.subList(1, i).any { it.n !in LIGACAO }) return null
        val nome = p[i].n
        val tipo = SUBSTANTIVOS.getValue(nome)
        if (verbo in PARAR && tipo == TipoAviso.LEMBRETE) return null
        if (verbo in PARAR && nome.startsWith("alarm")) return null
        val lista = ordenados().filter {
            if (tipo == TipoAviso.LEMBRETE) it.tipo != TipoAviso.TEMPORIZADOR else it.tipo == tipo
        }
        if (lista.isEmpty()) {
            if (tipo == TipoAviso.ALARME) return null // deve ser o alarme da casa
            return RespostaLocal(if (ingles) "There is nothing to delete." else "Não há nada para apagar.")
        }
        val plural = nome.endsWith("s")
        val todos = p.take(i).any { it.n in setOf("todos", "todas", "tudo", "all") } || plural
        val chave = p.drop(i + 1)
        if (todos && chave.all { it.n in VAZIAS || it.n in setOf("todos", "tudo") }) {
            val n = lista.size
            return perguntar(
                if (ingles) "Delete all $n? Say yes to confirm."
                else "Apagar ${if (n == 1) "o único" else "todos os $n"}? Diga sim para confirmar.",
                esperar(Falta.CONFIRMA, conversa).copy(ids = lista.map { it.id }),
            )
        }
        return escolher(lista, chave, conversa, ingles)
    }

    private fun escolher(lista: List<Lembrete>, chave: List<Palavra>, conversa: Int, ingles: Boolean): RespostaLocal {
        val frase = chave.joinToString(" ") { if (it.n == "das") "às" else it.original }
        val l = QuandoFalado.ler(frase, agora(), Modo.RESPOSTA)
        val termos = palavras(l.resto).map { it.n }.filter { it !in VAZIAS }
        val h = l.hora
        var achados = lista
        if (h != null) achados = achados.filter { it.quando.hour % 12 == h % 12 && it.quando.minute == l.minuto }
        if (termos.isNotEmpty()) {
            achados = achados.filter { item -> palavras(item.texto).map { it.n }.let { texto -> termos.all { it in texto } } }
        }
        if (achados.size == 1) return remover(achados.map { it.id }, ingles)
        if (achados.isEmpty()) {
            return RespostaLocal(if (ingles) "I didn't find that one. Nothing was deleted." else "Não achei esse. Não apaguei nada.")
        }
        val itens = achados.take(5).joinToString("; ") { dizer(it, ingles) }
        return perguntar(
            if (ingles) "Which one? $itens." else "Qual deles? $itens.",
            esperar(Falta.QUAL, conversa).copy(ids = achados.map { it.id }),
        )
    }

    private fun remover(ids: List<Int>, ingles: Boolean): RespostaLocal {
        var n = 0
        for (id in ids) {
            agenda.cancelar(id)
            if (guarda.apagar(id)) n++
        }
        return RespostaLocal(
            when {
                n < ids.size -> if (ingles) "I couldn't delete everything. Check the list in Settings."
                else "Não consegui apagar tudo. Confira a lista nos Ajustes."
                n == 1 -> if (ingles) "Deleted." else "Apaguei."
                else -> if (ingles) "Deleted all $n." else "Apaguei os $n."
            },
        )
    }

    // -- respostas às perguntas ------------------------------------------------

    private fun responder(e: Espera, p: List<Palavra>, ingles: Boolean): RespostaLocal? {
        val frase = p.joinToString(" ") { it.original }
        if (desistiu(p, ingles)) return RespostaLocal(if (ingles) "Okay, never mind." else "Tudo bem, não mexi em nada.")
        return when (e.falta) {
            Falta.CONFIRMA -> if (confirmou(p)) remover(e.ids, ingles) else null
            Falta.QUAL -> {
                val lista = ordenados().filter { it.id in e.ids }
                val ordem = listOf("primeiro", "segundo", "terceiro", "quarto", "quinto")
                // Só a ordem: em "o do quarto do bebê", quarto não é o número 4.
                val posicao = p.filter { it.n !in VAZIAS && it.n !in APAGAR }.singleOrNull()?.let { w -> ordem.indexOf(w.n).takeIf { it >= 0 } }
                when {
                    p.any { it.n in setOf("todos", "ambos", "all", "both") } -> remover(lista.map { it.id }, ingles)
                    posicao != null && posicao < lista.size -> remover(listOf(lista[posicao].id), ingles)
                    else -> escolher(lista, p, e.conversa, ingles)
                }
            }
            Falta.O_QUE -> {
                val l = QuandoFalado.ler(frase, agora())
                val texto = limpar(l.resto)
                if (texto.isEmpty()) return null
                val trecho = "${e.trecho} ${l.trecho}".trim()
                completar(e.copy(texto = texto, trecho = trecho), QuandoFalado.ler(trecho, agora(), acordar = e.tipo == TipoAviso.ALARME), ingles)
            }
            Falta.QUANDO -> {
                val l = QuandoFalado.ler("${e.trecho} $frase".trim(), agora(), Modo.RESPOSTA, e.tipo == TipoAviso.ALARME)
                when {
                    l.semSuporte -> semRepeticao(ingles)
                    l.quando != null -> completar(e, l, ingles)
                    l.trecho.length > e.trecho.length -> completar(e.copy(trecho = l.trecho), l, ingles)
                    else -> repetir(e, p, if (ingles) "I didn't get the time. Say, for example, at 6 or in 10 minutes."
                    else "Não entendi o horário. Diga, por exemplo, às 6 ou daqui a 10 minutos.")
                }
            }
            Falta.DURACAO -> {
                val l = QuandoFalado.ler(frase, agora(), Modo.TIMER)
                val d = l.duracao
                if (d != null && l.quando != null) {
                    agendar(Lembrete(0, "Timer", l.quando, tipo = TipoAviso.TEMPORIZADOR, relativo = true), d, ingles)
                } else {
                    repetir(e, p, if (ingles) "Say, for example, 5 minutes." else "Diga, por exemplo, 5 minutos.")
                }
            }
        }
    }

    /** Pergunta de novo uma vez só; fala comprida é outro assunto. */
    private fun repetir(e: Espera, p: List<Palavra>, fala: String): RespostaLocal? =
        if (e.tentativas > 0 || p.size > 4) null
        else perguntar(fala, e.copy(tentativas = 1, expira = agora().plusMinutes(2)))
}
