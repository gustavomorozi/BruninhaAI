package ai.bruninha.app.casa

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.text.Normalizer
import java.time.DateTimeException
import java.time.OffsetDateTime

/** Texto de um campo; "" se faltar ou for null (o org.json do Android devolveria "null"). */
internal fun JSONObject.texto(campo: String): String = if (isNull(campo)) "" else optString(campo)

internal fun JSONArray.objetos(): List<JSONObject> = (0 until length()).mapNotNull(::optJSONObject)

private fun regra(padrao: String) = Regex(padrao, RegexOption.IGNORE_CASE)

private fun liso(texto: String) =
    Normalizer.normalize(texto.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

/** O que a fala diz, para nunca repassar um "pronto, liguei" sem prova. */
internal object Falas {
    /** O Home Assistant às vezes entrega o erro do provedor de IA como se fosse fala. */
    private val ERRO = Regex(
        """^\W*(?:sorry, )?i had a problem|error code:\s*[45]\d\d|['"]?type['"]?:\s*['"]error['"]""" +
            """|rate_?\s?limit(?:_?error|ed)?\b.*(?:exceed|error|try again)""" +
            """|resource_?exhausted|overloaded_?error|insufficient_quota|quota exceeded""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val RECUSA = Regex("""^\W*(?:desculp\w+\W+)?nao reconhe(?:ci|co) (?:esse|este|o) (?:comando|pedido)""")

    private val ORDEM = Regex(
        """\b(?:(?:re|des)?lig(?:a|ar|ue|uem)|acend(?:e|er|a)|apag(?:a|ar|ue)|(?:des)?ativ(?:a|ar|e)|aument(?:a|ar|e)|""" +
            """abaix(?:a|ar|e)|diminu(?:i|ir|a)|sob(?:e|ir)|suba|desc(?:e|er|a)|paus(?:a|ar|e)|par(?:ar|e)|coloc(?:a|ar)|coloque|""" +
            """bot(?:a|ar|e)|poe|mud(?:a|ar|e)|troc(?:a|ar)|troque|deix(?:a|ar|e)|ajust(?:a|ar|e)|abr(?:e|ir|a)|fech(?:a|ar|e)|""" +
            """inici(?:a|ar|e)|toc(?:a|ar)|toque|regul(?:a|ar|e)|execut(?:a|ar|e)|rod(?:a|ar|e)|limp(?:a|ar|e)|aspir(?:a|ar|e)|""" +
            """turn|switch|dim|set|open|close|start|stop|play|pause|run|activate)\b""",
    )
    private val PERGUNTA = Regex("""\?|\b(?:esta|estao|ta|tao|ficou|ficaram|tem|qual|quais|quant\w+|como|onde|quando|sera|is|are|what|which|how)\b""")
    private val NEGADO = Regex("""\b(?:nao|nem|nunca|not|cannot|\w+n't)\b[^,.;!?]*""")
    private val NEGA = Regex(
        """\bnao (?:\w+ )?(?:consegu\w+|consigo|foi|foram|posso|pude|pode|encontr\w+|ach\w+|tenho|sei|reconhec\w+|entend\w+|ha|""" +
            """existe\w*|esta\w*|fiz|deu|liguei|desliguei|vejo|localiz\w+|tem)\b|\binfelizmente\b|""" +
            """\b(?:could|can|did|was|do)(?:n't| not)\b|\bcannot\b|\bunable\b""",
    )
    private val AFIRMA = Regex(
        """\b(?:pronto(?! para)|prontinho|feito|(?:re|des)?lig(?:uei|ando|amos)|apag(?:uei|ando|amos)|acend(?:i|endo|emos)|""" +
            """(?:des)?ativ(?:ei|ando)|coloquei|colocando|ajust(?:ei|ando)|aument(?:ei|ando)|diminui|diminuindo|abaix(?:ei|ando)|""" +
            """inici(?:ei|ando)|paus(?:ei|ando)|toquei|tocando|execut(?:ei|ando)|mud(?:ei|ando)|troquei|deixei|parei|abri|abrindo|""" +
            """fech(?:ei|ando)|regulei|done|i(?:'ve| have)? (?:turned|set|started|stopped|paused|opened|closed))\b""",
    )
    private val RESULTADO = Regex(
        """\b(?:(?:re|des)?ligad|apagad|acendid|acionad|(?:des)?ativad|ajustad|colocad|aumentad|diminuid|executad|iniciad|""" +
            """pausad|fechad|mudad|alterad|definid|configurad)[oa]s?\b|\baces[oa]s?\b|\babert[oa]s?\b|\bturned\b|\bis (?:now )?(?:on|off)\b""",
    )

    fun erroDeProvedor(fala: String) = ERRO.containsMatchIn(fala)
    fun recusou(fala: String) = RECUSA.containsMatchIn(liso(fala))

    /** true = a fala, sozinha, não promete nada que precise de prova. */
    fun naoAfirmaAcao(pedido: String, fala: String): Boolean {
        val f = liso(fala).replace('’', '\'')
        val dito = NEGADO.replace(f, " ")
        if (AFIRMA.containsMatchIn(dito)) return false
        val p = liso(pedido)
        // "boa noite" ... "luzes apagadas": só uma pergunta de estado explica o resultado sem ação.
        if (!ORDEM.containsMatchIn(p)) return PERGUNTA.containsMatchIn(p) || !RESULTADO.containsMatchIn(dito)
        return !RESULTADO.containsMatchIn(dito) && (f.trimEnd().endsWith("?") || NEGA.containsMatchIn(f))
    }

    // Cortesia e ligação nas pontas: "e desliga também o ar por favor" é a frase pronta "desliga o ar".
    private val CORTESIA = regra(
        """^[^\p{L}\p{N}]*(?:por (?:favor|gentileza)[^\p{L}\p{N}]+)+""" +
            """|(?:[^\p{L}\p{N}]+(?:por (?:favor|gentileza)|p(?:a)?ra mim|obrigad[oa]))+[^\p{L}\p{N}]*$""",
    )
    private val LIGACAO = regra(
        """^[^\p{L}\p{N}]*(?:(?:e|a[ií]|depois|agora|ent[aã]o|tamb[eé]m)(?![\p{L}\p{N}])[^\p{L}\p{N}]*)+(?=[\p{L}\p{N}])""" +
            """|[^\p{L}\p{N}]+tamb[eé]m(?![\p{L}\p{N}])""",
    )
    private val VARIOS = regra(""",|(?<![\p{L}\p{N}])(?:e|depois|tamb[eé]m)(?![\p{L}\p{N}])""")

    fun semCortesia(texto: String): String {
        val a = CORTESIA.replace(texto, "").trim().ifEmpty { texto }
        return LIGACAO.replace(a, "").trim().ifEmpty { a }
    }

    /** Vários pedidos numa frase: a casa faz um por vez e só responde no fim. */
    fun variosPedidos(texto: String) = VARIOS.containsMatchIn(texto)

    private val VAZIAS = ("de do da dos das o a os as um uma no na nos nas em ao aos para pra por com sem e ou que se eu voce me " +
        "meu minha ja foi esta estao the of in on off and to is").split(" ").toSet()
    private val NOME = Regex("""[\p{L}\p{N}]{2,}""")

    private fun nomes(texto: String) = NOME.findAll(liso(texto)).map { it.value }.filter { it !in VAZIAS }.toSet()

    fun temNomeEmComum(a: String, b: String): Boolean {
        val doOutro = nomes(b)
        // "lampada" e "lampadas", "luz" e "luzes".
        return nomes(a).any { x -> doOutro.any { y -> x == y || (minOf(x.length, y.length) >= 3 && (x.startsWith(y) || y.startsWith(x))) } }
    }
}

/**
 * A hora de início do pedido no relógio da casa. O cabeçalho Date corta os milésimos, então cada
 * resposta só dá um teto; fica o menor. Assim uma mudança anterior ao pedido nunca vira prova.
 */
internal class Relogio(private val agora: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val inicio = agora()
    private var teto: Long? = null

    fun instante() = agora()

    fun amostra(horaDaCasa: Long?, enviadoEm: Long) {
        horaDaCasa ?: return
        val novo = horaDaCasa + 1_000 - enviadoEm
        teto = minOf(teto ?: novo, novo)
    }

    /** null = a casa não disse a hora: não há como provar. */
    fun inicioNaCasa(): Long? = teto?.plus(inicio)
}

internal object Mudancas {
    /** Nunca lock nem cover. */
    private val CONTROLAVEIS = setOf(
        "light", "switch", "fan", "climate", "media_player", "vacuum", "scene", "script", "input_boolean", "humidifier",
    )

    /** Algum aparelho citado no pedido ou na fala mudou depois de [desde]? */
    fun houve(estados: JSONArray, desde: Long, pedido: String, fala: String): Boolean = estados.objetos().any { e ->
        e.texto("entity_id").substringBefore('.') in CONTROLAVEIS &&
            e.texto("state") !in setOf("unavailable", "unknown") &&
            foiMandado(e.optJSONObject("context")) &&
            (hora(e.texto("last_updated")) ?: Long.MIN_VALUE) >= desde &&
            Falas.temNomeEmComum(e.optJSONObject("attributes")?.texto("friendly_name").orEmpty(), "$pedido $fala")
    }

    /** Aparelho que mudou sozinho na mesma hora não tem dono: não prova nada. */
    private fun foiMandado(c: JSONObject?) = c == null || c.texto("user_id").isNotEmpty() || c.texto("parent_id").isNotEmpty()

    private fun hora(texto: String): Long? = try {
        OffsetDateTime.parse(texto).toInstant().toEpochMilli()
    } catch (_: DateTimeException) {
        null
    }

    fun trancas(estados: JSONArray): Int = estados.objetos().count { e ->
        when (e.texto("entity_id").substringBefore('.')) {
            "lock" -> true
            "cover" -> e.optJSONObject("attributes")?.texto("device_class") in setOf("gate", "garage", "door")
            else -> false
        }
    }
}

internal fun json(texto: String): JSONObject? = try {
    JSONObject(texto)
} catch (_: JSONException) {
    null
}
