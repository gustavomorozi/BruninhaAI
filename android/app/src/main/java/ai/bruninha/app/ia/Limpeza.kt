package ai.bruninha.app.ia

// Regex escritas para o Android (ICU) e para os testes (JVM): sem (?u) e com chaves literais escapadas.
// Nas de [limparResposta] as classes excluem o próprio delimitador, para texto hostil não travar.

private const val OCULTO = "[segredo oculto]"

private fun re(padrao: String) = Regex(padrao, RegexOption.IGNORE_CASE)

private val CHAVES = Regex(
    """-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?(?:-----END [A-Z ]*PRIVATE KEY-----|\z)""" +
        """|\b(?:sk|rk|pk)[-_][A-Za-z0-9_-]{16,}""" +
        """|\b(?:nvapi|rm|xai|gsk|hf|glpat|npm|pplx|csk|tgp|r8|dapi|ya29|GOCSPX)[-_.][A-Za-z0-9_-]{16,}""" +
        """|\bdapi[0-9a-f]{32}\b""" +
        """|\b(?:ghp|gho|ghu|ghs|ghr|github_pat)_[A-Za-z0-9_]{20,}""" +
        """|\b(?:AKIA|ASIA)[0-9A-Z]{16}\b|\bAIza[0-9A-Za-z_-]{30,}""" +
        """|\bxox[a-z]-[A-Za-z0-9-]{10,}|\b\d{8,10}:AA[A-Za-z0-9_-]{30,}""" +
        """|\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}(?:\.[A-Za-z0-9_-]*)?""",
)
private val PORTADOR = re("""\b(bearer|basic)\s+[A-Za-z0-9_\-.+/=]{16,}""")
private val USUARIO_NA_URL = re("""(\b[a-z][a-z0-9+.-]*://)[^\s/@:]*:[^\s/@]+@""")
private val PARAMETRO_NA_URL =
    re("""([?&](?:key|api_?key|token|access_token|auth|secret|senha|password|sig|signature)=)[^&\s"']+""")
private val QR_WIFI = re("""\bWIFI:[^\n]*?;;""")

// "senha do wi-fi: casa azul 22": a frase inteira depois do rótulo, pois a senha pode ter espaços.
private val WIFI = re(
    """\b((?:senha|password|passphrase|chave|key)\s+(?:d[aeo]\s+|of\s+|for\s+)?(?:the\s+|minha\s+|nossa\s+)?""" +
        """(?:rede\s+)?(?:wi-?fi|wireless|wlan|rede|roteador|router)(?:\s+[\w-]{1,32}){0,3}?\s*(?:é|eh|is|:|=)\s*)""" +
        """([^\n;]{1,63}?)(?=\s*(?:[.;\n](?:\s|$)|$))""" +
        """|\b((?:wi-?fi|wireless|wlan)\s+(?:password|passphrase|key|senha)\s*(?:é|is|:|=)\s*)([^\n;]{1,63}?)""" +
        """(?=\s*(?:[.;\n](?:\s|$)|$))""",
)

// Transcrição de voz costuma perder o acento: "a senha e 1234".
private val SEM_ACENTO = re(
    """\b((?:(?:senhas?|password|pin)(?:\s+d[aeo]\s+[\w-]+){0,2}|c[oó]digo(?:\s+de\s+\w+)?)\s+e\s+)""" +
        """(?!(?:o|a|os|as|um|uma|de|do|da|que|depois|muito|para|pra|""" +
        """n[aã]o|se|como|quando|meu|minha|seu|sua|eu|ele|ela|usu[aá]rio|login|e-?mail|nome|senha|c[oó]digo|chave)\b)""" +
        """(?![\[<])([^\s,;]+)""",
)
private val ROTULO = re(
    """(\b["']?(?:\w+[_-])?(?:senhas?|password|passcode|passwd|pwd|passphrase|psk|pin|cvv|cvc|secret|""" +
        """api[ _-]?key|chave (?:de |da )?api|private[ _-]?key|(?:access|auth|refresh|bot)[ _-]?token|token)["']?""" +
        """(?:\s+(?:d[aeo]|of|for)\s+[\w-]{1,24}){0,2}\s*(?:(?<![\p{L}])é(?![\p{L}])|\beh\b|\bis\b|:|=)\s*)""" +
        """("[^"\n]+"|'[^'\n]+'|[^\s,;]+)""",
)
private val CODIGO = re(
    """\b((?:otp|c[oó]digo|code)(?:\s+(?:d[aeo]|of)\s+[\p{L}-]{1,24}){0,2}""" +
        """(?: (?:verification|security|login))?(?:\s*(?:é|eh|is|:|=)\s*))(\d{4,8})\b""",
)
private val CARTAO = Regex("""(?<![\d.])(?:\d[ .-]?){12,18}\d(?!\d)""")
private val CPF = Regex("""(?<![\d.-])\d{3}[ .]?\d{3}[ .]?\d{3}[ .-]?\d{2}(?![\d-])""")
private val EMAIL = re("""(?<![\w.+-])[a-z0-9][\w.+-]*@[a-z0-9-]+(?:\.[a-z0-9-]+)+""")

private fun luhn(digitos: String): Boolean {
    val soma = digitos.reversed().mapIndexed { i, c ->
        val d = c - '0'
        if (i % 2 == 0) d else (d * 2) / 10 + (d * 2) % 10
    }.sum()
    return soma % 10 == 0 && digitos.toSet().size > 1
}

private fun cpfValido(digitos: String): Boolean {
    if (digitos.length != 11 || digitos.toSet().size == 1) return false
    return listOf(9, 10).all { n ->
        val total = (0 until n).sumOf { (digitos[it] - '0') * (n + 1 - it) }
        digitos[n] - '0' == total * 10 % 11 % 10
    }
}

/** Tira do que a pessoa disse o que não deve sair do aparelho: chaves, senhas, códigos, cartão, CPF e e-mail. */
internal fun ocultarSegredos(texto: String): String {
    var t = CHAVES.replace(texto, OCULTO)
    t = PORTADOR.replace(t) { "${it.groupValues[1]} $OCULTO" }
    t = USUARIO_NA_URL.replace(t) { "${it.groupValues[1]}$OCULTO@" }
    t = PARAMETRO_NA_URL.replace(t) { it.groupValues[1] + OCULTO }
    t = QR_WIFI.replace(t, OCULTO)
    t = WIFI.replace(t) { it.groupValues[1].ifEmpty { it.groupValues[3] } + OCULTO }
    t = SEM_ACENTO.replace(t) { it.groupValues[1] + OCULTO }
    t = ROTULO.replace(t) { if (it.groupValues[2].startsWith("[")) it.value else it.groupValues[1] + OCULTO }
    t = CODIGO.replace(t) { it.groupValues[1] + OCULTO }
    t = CARTAO.replace(t) { m -> if (luhn(m.value.filter(Char::isDigit))) OCULTO else m.value }
    t = CPF.replace(t) { m -> if (cpfValido(m.value.filter(Char::isDigit))) OCULTO else m.value }
    return EMAIL.replace(t, "[e-mail]")
}

// -- o que chega --------------------------------------------------------------

private const val MAXIMO_FALADO = 2000
private const val TAGS = "tool_call|tool_response|tool_calls|function_calls?|invoke|thinking|think|reasoning|system"

private val ANSI = Regex("\u001b\\[[0-?]*[ -/]*[@-~]")
private val BLOCO = re(
    """<\s*(?:$TAGS|function(?:=[\w.-]+)?)\b[^<>]*>[\s\S]*?(?:<\s*/\s*(?:$TAGS|function)\s*>|\z)""",
)
private val FIM_DE_PENSAMENTO = re("""<\s*/\s*(?:thinking|think|reasoning)\s*>""")
private val CHAMADAS_SOLTAS = Regex("""\[TOOL_CALLS][\s\S]*""")
private val MARCAS = re(
    """<\|[^|<>\n]{0,40}\|>|<</?SYS>>|\[/?INST\]|</?s>|<\s*/?\s*(?:$TAGS|function|parameter)\b[^<>\n]*>""",
)
private val CAMPO_DE_CHAMADA = Regex(""""(?:tool_calls|function_call)"\s*:""")
private val CAMPO_NOME = Regex(""""name"\s*:""")
private val CAMPO_ARGUMENTOS = Regex(""""(?:arguments|parameters)"\s*:""")
private val LISTA_VAZIA = Regex("""\[[\s,]*\]""")
private val CERCA = Regex("""(?m)^[ \t]*(?:```|~~~)[\w+-]*[ \t]*$""")
private val LINHA_DE_ENFEITE = Regex("""(?m)^[ \t:|*_-]+$""")
private val LIGACAO = Regex("""!?\[([^\[\]\n]*)\]\([^()\n]*\)""")
private val TITULO = Regex("""(?m)^[ \t]*(?:#{1,6}|>)[ \t]+""")
private val MARCADOR = Regex("""(?m)^[ \t]*[-*+•][ \t]+""")
private val NEGRITO = Regex("""\*\*([^*\n]+)\*\*|__([^_\n]+)__|~~([^~\n]+)~~""")
private val ITALICO = Regex(
    """(?<![\p{L}\p{N}*_])(?:\*(?![\s*])([^*\n]+)(?<!\s)\*|_(?![\s_])([^_\n]+)(?<!\s)_)(?![\p{L}\p{N}*_])""",
)
private val PAPEL =
    re("""(?m)^[ \t>*#_]*(?:system|assistant|user|developer|tool|human)[ \t*_]*:[ \t*_]*""")

private fun visivel(c: Int): Boolean = c == '\n'.code || c == '\t'.code || !(
    Character.getType(c).toByte().let {
        it == Character.CONTROL || it == Character.FORMAT || it == Character.PRIVATE_USE ||
            it == Character.SURROGATE || it == Character.LINE_SEPARATOR || it == Character.PARAGRAPH_SEPARATOR
    } || c in 0xE0100..0xE01EF || c == 0x115F || c == 0x1160 || c == 0x3164 || c == 0xFFA0
    )

private fun semInvisiveis(texto: String): String {
    val saida = StringBuilder(texto.length)
    var i = 0
    while (i < texto.length) {
        val c = texto.codePointAt(i)
        if (visivel(c)) saida.appendCodePoint(c)
        i += Character.charCount(c)
    }
    return saida.toString()
}

/** Chamada de ferramenta escrita como JSON no meio do texto: o objeto inteiro sai. */
private fun semChamadasEmJson(texto: String): String {
    val saida = StringBuilder(texto.length)
    var nivel = 0
    var inicio = 0
    var copiado = 0
    var entreAspas = false
    var escapado = false
    var tirou = false
    fun conferir(fim: Int) {
        val trecho = texto.substring(inicio, fim)
        val chamada = CAMPO_DE_CHAMADA.containsMatchIn(trecho) ||
            (CAMPO_NOME.containsMatchIn(trecho) && CAMPO_ARGUMENTOS.containsMatchIn(trecho))
        if (chamada) {
            saida.append(texto, copiado, inicio)
            copiado = fim
            tirou = true
        }
    }
    for ((i, c) in texto.withIndex()) {
        when {
            escapado -> escapado = false
            entreAspas -> if (c == '\\') escapado = true else if (c == '"') entreAspas = false
            c == '{' -> if (nivel++ == 0) inicio = i
            nivel > 0 && c == '"' -> entreAspas = true
            nivel > 0 && c == '}' -> if (--nivel == 0) conferir(i + 1)
        }
    }
    if (nivel > 0) conferir(texto.length) // chamada cortada no meio
    if (!tirou) return texto
    saida.append(texto, copiado, texto.length)
    return LISTA_VAZIA.replace(saida.toString(), "")
}

private fun cortar(texto: String): String {
    if (texto.length <= MAXIMO_FALADO) return texto
    var parte = texto.substring(0, MAXIMO_FALADO)
    if (parte.last().isHighSurrogate()) parte = parte.dropLast(1)
    val fim = (parte.length - 1 downTo 200).firstOrNull { parte[it] in ".!?…" && texto[it + 1].isWhitespace() }
    if (fim != null) return parte.substring(0, fim + 1)
    val espaco = parte.lastIndexOf(' ')
    return (if (espaco > 0) parte.substring(0, espaco) else parte.dropLast(3)).trimEnd() + "..."
}

/** A resposta do provedor é entrada hostil: sobra só texto para mostrar e ler em voz alta. */
internal fun limparResposta(texto: String): String {
    var t = semInvisiveis(ANSI.replace(texto.take(60_000).replace("\r\n", "\n"), ""))
    t = BLOCO.replace(t, "")
    // Alguns modelos mandam só o fechamento: tudo antes dele era raciocínio.
    FIM_DE_PENSAMENTO.findAll(t).lastOrNull()?.let { t = t.substring(it.range.last + 1) }
    t = MARCAS.replace(CHAMADAS_SOLTAS.replace(t, ""), "")
    t = semChamadasEmJson(t)
    t = CERCA.replace(t, "")
    t = LINHA_DE_ENFEITE.replace(t, "")
    t = LIGACAO.replace(t) { it.groupValues[1] }
    t = TITULO.replace(t, "")
    t = MARCADOR.replace(t, "")
    t = NEGRITO.replace(t) { m -> m.groupValues.drop(1).first { it.isNotEmpty() } }
    t = ITALICO.replace(t) { m -> m.groupValues.drop(1).first { it.isNotEmpty() } }
    t = t.replace("`", "").replace("**", "").replace('|', ' ')
    do {
        val antes = t
        t = PAPEL.replace(t, "")
    } while (t != antes)
    t = t.replace(Regex("[ \t]+"), " ").replace(Regex(" ?\n ?"), "\n").replace(Regex("\n{3,}"), "\n\n").trim()
    return cortar(t)
}
