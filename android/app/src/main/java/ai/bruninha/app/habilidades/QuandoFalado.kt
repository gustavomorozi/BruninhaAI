package ai.bruninha.app.habilidades

import java.text.Normalizer
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

// Lê "quando" de uma frase falada, palavra por palavra (sem expressão regular que possa travar).

enum class Repeticao { NENHUMA, DIARIA, SEMANAL }

/** FRASE: pedido inteiro. RESPOSTA: veio depois de "Para quando?" (vale "6"). TIMER: vale "5 horas" como duração. */
enum class Modo { FRASE, RESPOSTA, TIMER }

/** [n]: sem acento, pontuação nem maiúscula. */
internal class Palavra(val original: String, val n: String)

private val MARCAS = Regex("\\p{Mn}+")
private val SOBRAS = Regex("[^a-z0-9:/]")
private val HIFEN = Regex("-(feira|me|se|te|dia|noite)\\b", RegexOption.IGNORE_CASE)
private val DEZENAS_EN = Regex("\\b(twenty|thirty|forty|fifty)-", RegexOption.IGNORE_CASE)

internal fun simples(texto: String): String =
    Normalizer.normalize(texto.lowercase(), Normalizer.Form.NFD).replace(MARCAS, "")

internal fun palavras(texto: String): List<Palavra> =
    Normalizer.normalize(texto, Normalizer.Form.NFC).replace(HIFEN, " $1").replace(DEZENAS_EN, "$1 ")
        .split(' ', '\n', '\t', ' ')
        .map { Palavra(it, simples(it).replace(SOBRAS, "").trim(':', '/')) }
        .filter { it.n.isNotEmpty() }

/**
 * [quando] null = falta o horário (ou é uma repetição que não sabemos fazer: [semSuporte]).
 * [resto]: a frase sem as palavras de tempo; [trecho]: só elas. [hora]/[minuto]: o que foi dito.
 */
data class Leitura(
    val quando: LocalDateTime?,
    val repete: Repeticao,
    val resto: String,
    val trecho: String,
    val semSuporte: Boolean,
    /** Contado a partir de agora ("daqui a 10 minutos"): não muda com o fuso. */
    val relativo: Boolean,
    val duracao: Duration?,
    val hora: Int?,
    val minuto: Int,
)

object QuandoFalado {
    /** [acordar]: "amanhã às 6" é de manhã; num lembrete comum, de 1 a 6 é à tarde. */
    fun ler(texto: String, agora: LocalDateTime, modo: Modo = Modo.FRASE, acordar: Boolean = false): Leitura =
        Leitor(palavras(texto), agora.truncatedTo(ChronoUnit.SECONDS), modo, acordar).ler()

    fun quando(texto: String, agora: LocalDateTime, modo: Modo = Modo.FRASE): LocalDateTime? = ler(texto, agora, modo).quando
}

private val UNIDADES = mapOf(
    "zero" to 0, "um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "tres" to 3, "quatro" to 4, "cinco" to 5,
    "seis" to 6, "sete" to 7, "oito" to 8, "nove" to 9, "dez" to 10, "onze" to 11, "doze" to 12, "treze" to 13,
    "quatorze" to 14, "catorze" to 14, "quinze" to 15, "dezesseis" to 16, "dezessete" to 17, "dezoito" to 18,
    "dezenove" to 19, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7,
    "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14,
    "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
)
private val DEZENAS = mapOf(
    "vinte" to 20, "trinta" to 30, "quarenta" to 40, "cinquenta" to 50, "sessenta" to 60, "noventa" to 90,
    "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "ninety" to 90,
)

private val SEMANA = mapOf(
    "segunda" to DayOfWeek.MONDAY, "terca" to DayOfWeek.TUESDAY, "quarta" to DayOfWeek.WEDNESDAY,
    "quinta" to DayOfWeek.THURSDAY, "sexta" to DayOfWeek.FRIDAY, "sabado" to DayOfWeek.SATURDAY,
    "domingo" to DayOfWeek.SUNDAY, "monday" to DayOfWeek.MONDAY, "tuesday" to DayOfWeek.TUESDAY,
    "wednesday" to DayOfWeek.WEDNESDAY, "thursday" to DayOfWeek.THURSDAY, "friday" to DayOfWeek.FRIDAY,
    "saturday" to DayOfWeek.SATURDAY, "sunday" to DayOfWeek.SUNDAY,
)
// "segunda via", "quarta dose": estes nomes só valem como dia com algo em volta.
private val SEMANA_AMBIGUA = setOf("segunda", "terca", "quarta", "quinta", "sexta")

private val MESES = listOf(
    "janeiro", "fevereiro", "marco", "abril", "maio", "junho",
    "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
)

private enum class Periodo { MADRUGADA, MANHA, TARDE, NOITE }

private val PERIODOS = listOf(
    "de manha" to Periodo.MANHA, "da manha" to Periodo.MANHA, "pela manha" to Periodo.MANHA,
    "in the morning" to Periodo.MANHA, "am" to Periodo.MANHA,
    "da tarde" to Periodo.TARDE, "de tarde" to Periodo.TARDE, "a tarde" to Periodo.TARDE, "pela tarde" to Periodo.TARDE,
    "in the afternoon" to Periodo.TARDE, "in the evening" to Periodo.TARDE, "pm" to Periodo.TARDE,
    "da noite" to Periodo.NOITE, "de noite" to Periodo.NOITE, "a noite" to Periodo.NOITE, "esta noite" to Periodo.NOITE,
    "at night" to Periodo.NOITE, "tonight" to Periodo.NOITE,
    "da madrugada" to Periodo.MADRUGADA, "de madrugada" to Periodo.MADRUGADA,
).map { it.first.split(' ') to it.second }

private val HORA_ESCRITA = Regex("([0-9]{1,2})(?:[:h]([0-9]{2}))?(am|pm|h|hs|hrs)?")
private val DATA_ESCRITA = Regex("([0-9]{1,2})/([0-9]{1,2})")
// Depois de "as N" sem crase, só estas palavras deixam N ser hora ("regar as 3 plantas" não é).
private val DEPOIS_DA_HORA = setOf(
    "de", "da", "do", "e", "horas", "hora", "h", "am", "pm", "amanha", "hoje", "para", "pra", "que", "to",
)

private class Leitor(val p: List<Palavra>, val agora: LocalDateTime, val modo: Modo, val acordar: Boolean) {
    private val usada = BooleanArray(p.size)
    private var data: LocalDate? = null
    private var semana: DayOfWeek? = null
    private var proxima = false
    private var repete = Repeticao.NENHUMA
    private var hora: Int? = null
    private var minuto = 0
    private var exata = false
    private var periodo: Periodo? = null
    private var duracao: Duration? = null
    private var semSuporte = false

    private fun n(i: Int) = p.getOrNull(i)?.n.orEmpty()

    /** A palavra anterior é "e", e não "é". */
    private fun emenda(i: Int) = n(i - 1) == "and" || n(i - 1) == "e" && p[i - 1].original.lowercase().startsWith("e")

    /** Quantas palavras de [frase] casam a partir de [i]; 0 = não casou. */
    private fun casa(i: Int, frase: String): Int {
        val partes = frase.split(' ')
        return if (partes.indices.all { n(i + it) == partes[it] }) partes.size else 0
    }

    private fun qual(i: Int, vararg frases: String): Int = frases.firstNotNullOfOrNull { casa(i, it).takeIf { q -> q > 0 } } ?: 0

    /** Número em algarismos ou por extenso: valor e posição seguinte. */
    private fun numero(i: Int, maximo: Int = 9999): Pair<Int, Int>? {
        val t = n(i)
        if (t.isNotEmpty() && t.length <= 4 && t.all { it in '0'..'9' }) return t.toInt().takeIf { it <= maximo }?.let { it to i + 1 }
        UNIDADES[t]?.let { return if (it <= maximo) it to i + 1 else null }
        val d = DEZENAS[t] ?: return null
        val j = if (n(i + 1) == "e") i + 2 else i + 1
        val u = UNIDADES[n(j)]
        if (u != null && u in 1..9 && d + u <= maximo) return d + u to j + 1
        return if (d <= maximo) d to i + 1 else null
    }

    fun ler(): Leitura {
        var i = 0
        while (i < p.size) {
            val fim = semSuporte(i) ?: repeticao(i) ?: relativo(i) ?: dia(i) ?: horario(i) ?: periodo(i)
            if (fim == null) {
                i++
            } else {
                for (k in i until fim) usada[k] = true
                i = fim
            }
        }
        val resto = p.indices.filter { !usada[it] }.map { p[it] }.toMutableList()
        while (resto.isNotEmpty() && resto.last().n in setOf("e", "de", "da", "para", "pra", "no", "na", "em", "at", "on", "and")) {
            resto.removeAt(resto.lastIndex)
        }
        val quando = if (semSuporte) null else resolver()
        return Leitura(
            quando, repete,
            resto.joinToString(" ") { it.original }.trim(' ', ',', '.', ';', ':', '!', '?'),
            p.indices.filter { usada[it] }.joinToString(" ") { p[it].original },
            semSuporte, duracao != null, duracao, hora, minuto,
        )
    }

    private fun semSuporte(i: Int): Int? {
        var fim = i + qual(
            i, "a cada", "de segunda a sexta", "todo dia util", "todos os dias uteis", "todo mes", "todos os meses",
            "todo ano", "todos os anos", "every weekday", "every month", "every year", "from monday to friday",
        )
        // "todo dia 5" é por mês
        if (fim == i && qual(i, "todo dia") > 0 && numero(i + 2) != null) fim = i + 3
        // "de 8 em 8 horas", "every 2 hours"
        if (fim == i && n(i) == "de") {
            val a = numero(i + 1)
            if (a != null && n(a.second) == "em") fim = numero(a.second + 1)?.second ?: i
        }
        if (fim == i && n(i) == "every") fim = numero(i + 1)?.second ?: i
        if (fim == i) return null
        semSuporte = true
        return fim
    }

    private fun repeticao(i: Int): Int? {
        val um = qual(i, "diariamente", "daily", "todos os dias", "todas as noites", "todas as manhas")
        if (um > 0) {
            repete = Repeticao.DIARIA
            if (n(i + 2) == "noites") periodo = Periodo.NOITE
            if (n(i + 2) == "manhas") periodo = Periodo.MANHA
            return i + um
        }
        val semanal = qual(i, "toda semana", "todas as semanas", "every week", "weekly", "semanalmente")
        if (semanal > 0) {
            repete = Repeticao.SEMANAL
            return i + semanal
        }
        val t = qual(i, "todo", "toda", "todos os", "todas as", "every")
        if (t == 0) return null
        val j = i + t
        SEMANA[n(j).removeSuffix("s")]?.let {
            if (semana != null) semSuporte = true
            repete = Repeticao.SEMANAL
            semana = it
            return if (n(j + 1).removeSuffix("s") == "feira") j + 2 else j + 1
        }
        when (n(j)) {
            "dia", "day" -> Unit
            "noite", "night" -> periodo = Periodo.NOITE
            "manha", "morning" -> periodo = Periodo.MANHA
            else -> return null
        }
        repete = Repeticao.DIARIA
        return j + 1
    }

    private fun unidade(t: String): Long? = when (t) {
        "s", "seg", "segundo", "segundos", "second", "seconds" -> 1L
        "min", "mins", "minuto", "minutos", "minute", "minutes" -> 60L
        "h", "hora", "horas", "hour", "hours" -> 3600L
        "dia", "dias", "day", "days" -> 86_400L
        "semana", "semanas", "week", "weeks" -> 604_800L
        else -> null
    }

    /** "meia hora", "uma hora e meia", "2 horas e 10 minutos": segundos e posição seguinte. */
    private fun quantidade(i: Int): Pair<Long, Int>? {
        var q = qual(i, "meia hora", "half an hour")
        if (q > 0) return 1800L to i + q
        q = qual(i, "um quarto de hora", "a quarter of an hour")
        if (q > 0) return 900L to i + q
        if (qual(i, "half a minute", "meio minuto") > 0) return 30L to i + qual(i, "half a minute", "meio minuto")
        val num = if (n(i) == "a" || n(i) == "an") 1 to i + 1 else numero(i)
        val (v, j) = num ?: colado(i) ?: return null
        val u = unidade(if (num == null) n(i).dropWhile { it in '0'..'9' } else n(j)) ?: return null
        var total = v * u
        var fim = if (num == null) i + 1 else j + 1
        val meia = qual(fim, "e meia", "e meio", "and a half")
        if (meia > 0) return total + u / 2 to fim + meia
        if (n(fim) == "e" || n(fim) == "and") {
            val mais = numero(fim + 1)
            val um = mais?.let { unidade(n(it.second)) }
            if (mais != null && um != null && um < u) {
                total += mais.first * um
                fim = mais.second + 1
            }
        }
        return total to fim
    }

    /** "5min", "30s". */
    private fun colado(i: Int): Pair<Int, Int>? {
        val t = n(i)
        val d = t.takeWhile { it in '0'..'9' }
        if (d.isEmpty() || d.length > 4 || t.substring(d.length) !in setOf("s", "seg", "min", "mins")) return null
        return d.toInt() to i + 1
    }

    private fun relativo(i: Int): Int? {
        val prefixo = qual(i, "daqui a", "daqui ha", "daqui", "dentro de", "depois de", "em", "in", "apos")
        val (segundos, fim) = quantidade(i + prefixo) ?: return null
        val depois = qual(fim, "from now")
        if (prefixo == 0 && depois == 0) {
            val unidadeDita = n(fim - 1)
            val solta = when (modo) {
                Modo.TIMER -> true
                // sem "daqui a", "6 horas" é horário; "uma hora" e "10 minutos" são duração
                Modo.RESPOSTA -> !unidadeDita.endsWith("horas") && n(i - 1) !in setOf("as", "a", "at", "e")
                Modo.FRASE -> false
            }
            if (!solta) return null
        }
        duracao = (duracao ?: Duration.ZERO).plusSeconds(segundos)
        return fim + depois
    }

    private fun dia(i: Int): Int? {
        val hoje = agora.toLocalDate()
        var q = qual(i, "depois de amanha", "day after tomorrow")
        if (q > 0) {
            data = hoje.plusDays(2)
            return i + q
        }
        if (n(i) == "amanha" || n(i) == "tomorrow") {
            data = hoje.plusDays(1)
            return i + 1
        }
        if (n(i) == "hoje" || n(i) == "today") {
            data = hoje
            return i + 1
        }
        DATA_ESCRITA.matchEntire(n(i))?.let { m ->
            data = proximaData(m.groupValues[1].toInt(), m.groupValues[2].toInt()) ?: return null
            return i + 1
        }
        if (n(i) == "dia") {
            val (d, j) = numero(i + 1, 31) ?: return null
            val mes = if (n(j) == "de") MESES.indexOf(n(j + 1)) + 1 else 0
            data = proximaData(d, mes) ?: return null
            return if (mes > 0) j + 2 else j
        }
        q = qual(i, "na proxima", "no proximo", "proxima", "proximo", "next", "na", "no", "on", "nesta", "neste", "this")
        val nome = n(i + q)
        val d = SEMANA[nome] ?: return null
        var fim = i + q + 1
        val feira = n(fim) == "feira"
        if (feira) fim++
        val vale = nome !in SEMANA_AMBIGUA || q > 0 || feira || modo == Modo.RESPOSTA || n(fim) in setOf("as", "at") ||
            semana != null && emenda(i)
        if (!vale) return null
        if (semana != null && modo != Modo.RESPOSTA) {
            // "toda segunda e quarta" são dois avisos; "na sexta... pro churrasco no domingo" fala de outra coisa.
            if (repete == Repeticao.NENHUMA && !emenda(i)) return null
            semSuporte = true
        }
        semana = d
        proxima = n(i).startsWith("prox") || n(i + 1).startsWith("prox") || n(i) == "next"
        return fim
    }

    /** [mes] 0 = o próximo mês que tiver esse dia. */
    private fun proximaData(dia: Int, mes: Int): LocalDate? {
        val hoje = agora.toLocalDate()
        for (k in 0L..13L) {
            val m = hoje.withDayOfMonth(1).plusMonths(k)
            if (mes != 0 && m.monthValue != mes) continue
            val d = try {
                m.withDayOfMonth(dia)
            } catch (_: DateTimeException) {
                continue
            }
            if (!d.isBefore(hoje)) return d
        }
        return null
    }

    private fun marcar(h: Int, m: Int, fixa: Boolean) {
        hora = h
        minuto = m
        exata = fixa
    }

    /** Um horário por pedido: "às 8 e às 20" são dois, e "às 3 que a reunião é às 4" fica com o primeiro. */
    private fun horario(i: Int): Int? {
        val antes = hora
        val (minutoAntes, exataAntes, periodoAntes) = Triple(minuto, exata, periodo)
        val fim = lerHorario(i)
        if (antes == null || fim == null || modo == Modo.RESPOSTA) return fim
        if (emenda(i)) semSuporte = true
        hora = antes
        minuto = minutoAntes
        exata = exataAntes
        periodo = periodoAntes
        return if (semSuporte) fim else null
    }

    private fun lerHorario(i: Int): Int? {
        // "quinze para as sete", "quarter to seven", "half past six"
        val antes = if (qual(i, "a quarter", "um quarto") > 0) 15 to i + 2 else if (n(i) == "quarter") 15 to i + 1 else numero(i, 45)
        if (antes != null) {
            val q = qual(antes.second, "para as", "pras", "para a", "to")
            val h = if (q > 0) numero(antes.second + q, 23) else null
            if (h != null && antes.first > 0 && (n(antes.second) != "to" || n(i) == "quarter" || n(i + 1) == "quarter")) {
                marcar((h.first + 23) % 24, 60 - antes.first, false)
                return h.second
            }
        }
        val past = qual(i, "half past", "quarter past", "a quarter past")
        if (past > 0) {
            val h = numero(i + past, 23) ?: return null
            marcar(h.first, if (n(i) == "half") 30 else 15, false)
            return h.second
        }

        var j = i
        if ((n(j) == "para" || n(j) == "pra") && n(j + 1) == "as") j++
        val marca = n(j) in setOf("as", "at", "pelas", "pras")
        val semCrase = n(j) == "as" && !p[j].original.lowercase().startsWith("às")
        if (marca || n(j) == "ao" || n(j) == "a") j++
        val meio = qual(j, "meio dia", "meia noite", "noon", "midnight")
        if (meio > 0) {
            var fim = j + meio
            val meia = qual(fim, "e meia")
            fim += meia
            marcar(if (n(j) == "meio" || n(j) == "noon") 12 else 0, if (meia > 0) 30 else 0, true)
            return fim
        }
        if (!marca) j = i

        var h: Int
        var m = 0
        var k: Int
        var escrita = false
        var sufixo = ""
        val digitos = HORA_ESCRITA.matchEntire(n(j))
        if (digitos != null) {
            val (hh, mm, s) = digitos.destructured
            h = hh.toInt()
            if (mm.isNotEmpty()) m = mm.toInt()
            sufixo = s
            escrita = mm.isNotEmpty() || s.isNotEmpty()
            exata = hh.length == 2 && hh[0] == '0'
            k = j + 1
        } else {
            var num = numero(j, 23)
            // "vinte e cinco" como hora não existe: são 20 e 5 minutos
            if (num == null) num = DEZENAS[n(j)]?.takeIf { it <= 23 }?.let { it to j + 1 }
            h = num?.first ?: return null
            k = num.second
        }
        if (h > 23 || m > 59) return null
        var comHoras = false
        if (n(k) in setOf("horas", "hora", "h", "hrs", "oclock")) {
            comHoras = true
            k++
        }
        var fracao = false
        val meia = qual(k, "e meia")
        val quarto = qual(k, "e quinze", "e um quarto")
        if (meia > 0) {
            m = 30
            k += meia
            fracao = true
        } else if (quarto > 0) {
            m = 15
            k += quarto
            fracao = true
        } else if (n(k) == "e") {
            val min = numero(k + 1, 59)
            if (min != null && unidade(n(min.second)).let { it == null || it == 60L }) {
                m = min.first
                k = min.second
                if (unidade(n(k)) == 60L) k++
            }
        } else if (n(i) == "at") {
            val min = numero(k, 59)
            if (min != null && min.first >= 10) {
                m = min.first
                k = min.second
            }
        }
        val temPeriodo = sufixo == "am" || sufixo == "pm" || PERIODOS.any { (partes, _) -> partes.indices.all { n(k + it) == partes[it] } }
        val valida = when {
            temPeriodo || escrita || modo == Modo.RESPOSTA && (n(k).isEmpty() || comHoras || fracao || marca) -> true
            semCrase -> k >= p.size || n(k) in DEPOIS_DA_HORA || comHoras || fracao
            else -> marca
        }
        if (!valida) return null
        marcar(h, m, exata || h == 0 || h > 12)
        if (sufixo == "am") periodo = Periodo.MANHA
        if (sufixo == "pm") periodo = Periodo.TARDE
        return k
    }

    private fun periodo(i: Int): Int? {
        // "am"/"pm" soltos só depois de um horário
        val (partes, qualE) = PERIODOS.firstOrNull { (partes, _) -> partes.indices.all { n(i + it) == partes[it] } } ?: return null
        periodo = qualE
        if (n(i) == "tonight" || n(i) == "esta") data = agora.toLocalDate()
        return i + partes.size
    }

    private fun horasPossiveis(h: Int): List<Int> = when (periodo) {
        Periodo.MADRUGADA, Periodo.MANHA -> listOf(if (h == 12) 0 else h)
        Periodo.TARDE -> listOf(if (h < 12) h + 12 else h)
        Periodo.NOITE -> listOf(if (h == 12) 0 else if (h < 12) h + 12 else h)
        null -> if (exata || h == 0 || h >= 12) listOf(h) else listOf(h, h + 12)
    }

    private fun resolver(): LocalDateTime? {
        duracao?.let {
            if (it.isZero || it.toDays() > 3650) return null
            val base = agora.plus(it)
            val h = hora
            return if (h != null && it.toHours() >= 24) base.toLocalDate().atTime(horasPossiveis(h).first(), minuto) else base
        }
        val h = hora ?: return null
        val horas = horasPossiveis(h).map { LocalTime.of(it, minuto) }
        // Sem "manhã/tarde" em outro dia: de 1 a 6 é à tarde, o resto como foi dito.
        val diurna = if (horas.size == 2 && h in 1..6 && !acordar) horas[1] else horas[0]
        fun em(d: LocalDate, fixas: Boolean): LocalDateTime? =
            (if (fixas) listOf(diurna) else horas).map { d.atTime(it) }.firstOrNull { it.isAfter(agora) }

        val hoje = agora.toLocalDate()
        val fixa = repete != Repeticao.NENHUMA
        semana?.let { s ->
            var d = hoje.with(TemporalAdjusters.nextOrSame(s))
            if (proxima && d == hoje) d = d.plusWeeks(1)
            return em(d, fixa || d != hoje) ?: em(d.plusWeeks(1), true)
        }
        val d = data ?: hoje
        return em(d, fixa || d != hoje) ?: em(d.plusDays(1), fixa || data != null) ?: d.plusDays(1).atTime(horas[0])
    }
}
