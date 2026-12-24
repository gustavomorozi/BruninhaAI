package ai.bruninha.app.habilidades

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import java.io.IOException
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.roundToInt

/** [codigo] é o código de tempo WMO; [chuva] é a chance, de 0 a 100. */
data class DiaTempo(val data: LocalDate, val codigo: Int, val maxima: Double, val minima: Double, val chuva: Int?)

/** [dias] começa em hoje, no fuso da cidade. */
data class Previsao(val cidade: String, val dias: List<DiaTempo>, val agora: Double?)

interface FonteTempo {
    /** null = cidade não encontrada. @throws IOException */
    suspend fun prever(cidade: String): Previsao?
}

/** Previsão do tempo de uma cidade. A localização do aparelho nunca é usada. */
class Tempo(private val fonte: FonteTempo, private val cidadePadrao: () -> String) : Habilidade {
    private enum class Quando { HOJE, AMANHA, DEPOIS, FIM_DE_SEMANA }
    private class Consulta(val quando: Quando, val chuva: Boolean, val cidade: String)

    private var pendente: Consulta? = null
    private var conversa = -1

    override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
        val t = normalizar(pedido.texto, pedido.nome)
        val antes = pendente.takeIf { continua && conversa == pedido.conversa }
        pendente = null
        var consulta = entender(t)
        if (consulta == null && antes != null) {
            if (DESISTE.matches(t)) return RespostaLocal("Tudo bem.")
            val cidade = t.replace(Regex("""^(?:(?:e |eu moro |moro |estou )?(?:em|no|na|para|pra) )"""), "")
            if (cidade.isEmpty() || cidade.split(" ").size > 6 || NAO_CIDADE.containsMatchIn(cidade)) return null
            consulta = Consulta(antes.quando, antes.chuva, cidade)
        }
        consulta ?: return null
        val cidade = consulta.cidade.ifEmpty { cidadePadrao().trim() }
        if (cidade.isEmpty()) {
            pendente = consulta
            conversa = pedido.conversa
            return RespostaLocal("De qual cidade?", espera = true)
        }
        return RespostaLocal(falar(cidade, consulta.quando, consulta.chuva))
    }

    /** Uma frase sobre hoje, para o resumo da manhã. */
    suspend fun hoje(cidade: String): String = falar(cidade, Quando.HOJE, false)

    private fun entender(frase: String): Consulta? {
        var t = frase
        var quando = Quando.HOJE
        for ((regra, qual) in DIAS) {
            if (!regra.containsMatchIn(t)) continue
            quando = qual
            t = regra.replace(t, "").trim()
            break
        }
        var cidade = ""
        var base = BASES.firstOrNull { it.first.matches(t) }
        if (base == null) {
            for ((regra, preposicoes) in BASES) {
                val m = Regex("""(.+?) (?:$preposicoes) (.+)""").findAll(t).firstOrNull() ?: continue
                if (!regra.matches(m.groupValues[1]) || NAO_CIDADE.containsMatchIn(m.groupValues[2])) continue
                base = regra to preposicoes
                cidade = m.groupValues[2]
                break
            }
        }
        val regra = base?.first ?: return null
        // "qual a temperatura?" sozinha é da casa: só é comigo com dia ou cidade.
        if (regra === TEMPERATURA && cidade.isEmpty() && t == frase) return null
        return Consulta(quando, regra === CHUVA, cidade)
    }

    private suspend fun falar(cidade: String, quando: Quando, chuva: Boolean): String {
        val p = try {
            fonte.prever(cidade) ?: return "Não achei essa cidade. Confira o nome."
        } catch (_: IOException) {
            return "Não consegui consultar a previsão do tempo agora."
        }
        val indices = when (quando) {
            Quando.HOJE -> listOf(0)
            Quando.AMANHA -> listOf(1)
            Quando.DEPOIS -> listOf(2)
            Quando.FIM_DE_SEMANA -> fimDeSemana(p.dias)
        }
        val dias = indices.mapNotNull(p.dias::getOrNull)
        if (dias.isEmpty()) return "A previsão desse dia não veio."
        val partes = dias.map { d ->
            val rotulo = when {
                quando == Quando.HOJE -> "hoje"
                quando == Quando.AMANHA -> "amanhã"
                quando == Quando.DEPOIS -> "depois de amanhã"
                d.data.dayOfWeek == DayOfWeek.SATURDAY -> "sábado"
                else -> "domingo"
            }
            val agora = p.agora?.takeIf { quando == Quando.HOJE }?.let { "agora ${it.roundToInt()} graus, " }.orEmpty()
            val resposta = if (!chuva) "" else when {
                (d.chuva ?: if (d.codigo >= 51) 100 else 0) >= 60 -> "deve chover. "
                (d.chuva ?: 0) >= 30 -> "pode chover. "
                else -> "não deve chover. "
            }
            val chance = d.chuva?.let { ", $it% de chance de chuva" }.orEmpty()
            "$rotulo ${resposta}$agora${ceu(d.codigo)}, de ${d.minima.roundToInt()} a ${d.maxima.roundToInt()} graus$chance"
        }
        return "Em ${p.cidade}: ${partes.joinToString("; ")}."
    }

    private fun fimDeSemana(dias: List<DiaTempo>): List<Int> {
        val primeiro = dias.indexOfFirst { it.data.dayOfWeek == DayOfWeek.SATURDAY || it.data.dayOfWeek == DayOfWeek.SUNDAY }
        if (primeiro < 0) return emptyList()
        return if (dias[primeiro].data.dayOfWeek == DayOfWeek.SATURDAY) listOf(primeiro, primeiro + 1) else listOf(primeiro)
    }

    private fun ceu(codigo: Int) = when (codigo) {
        0 -> "céu limpo"
        1, 2 -> "sol entre nuvens"
        3 -> "nublado"
        45, 48 -> "neblina"
        in 51..57 -> "garoa"
        in 61..67 -> "chuva"
        in 71..77, 85, 86 -> "neve"
        in 80..82 -> "pancadas de chuva"
        in 95..99 -> "temporal"
        else -> "tempo instável"
    }

    private companion object {
        val DIAS = listOf(
            Regex("""(?:^| )(?:(?:no|neste|nesse|para o|pra o|pro|o|do) )?(?:fim|final) de semana(?= |$)""") to Quando.FIM_DE_SEMANA,
            Regex("""(?:^| )(?:(?:para|pra|de) )?depois de amanha(?= |$)""") to Quando.DEPOIS,
            Regex("""(?:^| )(?:(?:para|pra|de) )?amanha(?= |$)""") to Quando.AMANHA,
            Regex("""(?:^| )(?:(?:para|pra|de) )?hoje(?= |$)""") to Quando.HOJE,
        )
        val PREVISAO = Regex("""(?:(?:qual(?: e)?|me (?:da|diz|fala)) ?)?(?:a )?previsao(?: do (?:tempo|clima))?""")
        val COMO = Regex(
            """(?:como (?:esta|ta|vai estar|vai ficar|sera|fica|vai ser) (?:o )?(?:tempo|clima)|(?:qual(?: e)? )?(?:o )?clima|""" +
                """(?:qual(?: e)? )?o tempo|como (?:esta|ta) (?:o dia )?la fora)""",
        )
        val CHUVA = Regex(
            """(?:sera que )?(?:vai|pode) (?:chover|fazer (?:frio|calor|sol))|(?:esta|ta) chovendo|""" +
                """(?:preciso|devo) (?:de |levar |pegar )?(?:um |o )?guarda ?chuva""",
        )
        val TEMPERATURA = Regex(
            """(?:(?:qual(?: e)?|qual vai ser) )?(?:a )?temperatura(?: la fora)?|quantos graus(?: (?:esta|ta|vai fazer|faz))?(?: la fora)?""",
        )
        private const val EM = "em|na cidade de|no|na"
        val BASES = listOf(
            PREVISAO to "$EM|para|pra|de",
            COMO to EM,
            CHUVA to "$EM|para|pra",
            TEMPERATURA to EM,
        )

        /** Cômodo, aparelho ou outra ordem: não é nome de cidade. */
        val NAO_CIDADE = Regex(
            """\b(?:sala|quarto|cozinha|banheiro|casa|escritorio|varanda|corredor|quintal|garagem|piscina|jardim|lavanderia|suite|""" +
                """geladeira|freezer|forno|agua|computador|pc|notebook|celular|tv|ar|aquario|lig\w+|deslig\w+|acend\w+|apag\w+|""" +
                """abr\w+|fech\w+|toc\w+|que|qual|como|quanto)\b""",
        )
    }
}
