package ai.bruninha.app.rede

import ai.bruninha.app.habilidades.CaixaDeEntrada
import ai.bruninha.app.habilidades.Email
import ai.bruninha.app.habilidades.FalhaCorreio
import ai.bruninha.app.habilidades.NaoLidos
import ai.bruninha.app.habilidades.Servidor
import ai.bruninha.app.habilidades.textoDeFora
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.Charset
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

class Conexao(val entrada: InputStream, val saida: OutputStream, val fechar: () -> Unit)

/** TLS com certificado e nome do servidor conferidos. IMAP não passa pelo OkHttp de [Rede]. */
private fun conectarTls(servidor: Servidor): Conexao {
    val simples = Socket()
    try {
        simples.connect(InetSocketAddress(servidor.host, servidor.porta), 8_000)
        simples.soTimeout = 15_000
        val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(simples, servidor.host, servidor.porta, true) as SSLSocket
        s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
        s.startHandshake()
        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(servidor.host, s.session)) throw IOException("certificado de outro servidor")
        return Conexao(s.inputStream.buffered(), s.outputStream) { s.close() }
    } catch (e: IOException) {
        simples.close()
        throw e
    }
}

/** IMAP mínimo e só de leitura: EXAMINE e BODY.PEEK não marcam nada como lido. */
class ClienteCorreio(private val conectar: (Servidor) -> Conexao = ::conectarTls) : CaixaDeEntrada {
    override suspend fun naoLidos(servidor: Servidor, usuario: String, senha: String, maximo: Int): NaoLidos =
        withContext(Dispatchers.IO) {
            // A senha de app do Google é mostrada em blocos de quatro letras.
            val chave = if (Regex("""(?:[a-z]{4} ){3}[a-z]{4}""").matches(senha.trim())) senha.replace(" ", "") else senha.trim()
            val login = "LOGIN ${entreAspas(usuario)} ${entreAspas(chave)}"
            val conexao = conectar(servidor)
            try {
                Sessao(conexao).ler(login, maximo)
            } finally {
                runCatching { conexao.fechar() }
            }
        }

    /** Recusa quebra de linha: é assim que um texto viraria outro comando. */
    private fun entreAspas(valor: String): String {
        if (valor.length > 256 || valor.any { it !in ' '..'~' }) {
            throw FalhaCorreio("O usuário e a senha só podem ter letras sem acento, números e sinais comuns.")
        }
        return "\"" + valor.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }

    /** Uma linha da resposta e o bloco {n} que veio com ela. */
    private class Linha(val texto: String, val bloco: ByteArray?)

    private class Sessao(private val c: Conexao) {
        private var numero = 0
        private var lidos = 0

        fun ler(login: String, maximo: Int): NaoLidos {
            if (!linha().startsWith("* OK")) throw IOException("saudação inesperada")
            comando(login, "O servidor recusou o usuário ou a senha de app.")
            comando("EXAMINE INBOX", "Não consegui abrir a caixa de entrada.")
            val ids = comando("SEARCH UNSEEN", "O servidor não respondeu à busca.")
                .filter { it.texto.startsWith("* SEARCH") }
                .flatMap { it.texto.removePrefix("* SEARCH").trim().split(' ') }
                .mapNotNull { it.toIntOrNull()?.takeIf { n -> n > 0 } }
            val ultimos = ids.sorted().takeLast(maximo.coerceIn(0, 10))
            var emails = emptyList<Email>()
            if (ultimos.isNotEmpty()) {
                var atual = 0
                val achados = sortedMapOf<Int, Email>()
                for (l in comando("FETCH ${ultimos.joinToString(",")} (BODY.PEEK[HEADER.FIELDS (FROM SUBJECT DATE)])", "Não consegui ler os e-mails.")) {
                    Regex("""^\* (\d{1,9}) FETCH """).find(l.texto)?.let { atual = it.groupValues[1].toInt() }
                    if (l.bloco != null && atual in ultimos) achados[atual] = lerCabecalho(l.bloco)
                }
                emails = achados.values.toList().reversed()
            }
            runCatching { enviar("a${++numero} LOGOUT") }
            return NaoLidos(ids.size, emails)
        }

        private fun enviar(linha: String) {
            c.saida.write("$linha\r\n".toByteArray(Charsets.US_ASCII))
            c.saida.flush()
        }

        private fun comando(texto: String, falha: String): List<Linha> {
            val marca = "a${++numero}"
            enviar("$marca $texto")
            val linhas = mutableListOf<Linha>()
            while (linhas.size < 500) {
                val l = linha()
                if (l.startsWith("$marca ")) {
                    if (!l.startsWith("$marca OK")) throw FalhaCorreio(falha)
                    return linhas
                }
                val tamanho = Regex("""\{(\d{1,7})\}$""").find(l)?.groupValues?.get(1)?.toInt()
                linhas += Linha(l, tamanho?.let { bloco(it) })
            }
            throw IOException("resposta grande demais")
        }

        private fun byte(): Int {
            val b = c.entrada.read()
            if (b < 0) throw IOException("conexão encerrada")
            if (++lidos > 2_000_000) throw IOException("resposta grande demais")
            return b
        }

        private fun linha(): String {
            val saida = ByteArrayOutputStream()
            while (true) {
                val b = byte()
                if (b == '\n'.code) break
                saida.write(b)
            }
            return String(saida.toByteArray(), Charsets.ISO_8859_1).trimEnd('\r')
        }

        private fun bloco(tamanho: Int): ByteArray {
            if (tamanho > 65_536) throw IOException("resposta grande demais")
            return ByteArray(tamanho) { byte().toByte() }
        }
    }
}

private val CODIFICADA = Regex("""=\?([^?\s]{1,40})\?([bBqQ])\?([^?]{0,1000})\?=""")

/** "=?utf-8?B?...?=" (RFC 2047); o que não der para decodificar fica como veio. */
internal fun decodificar(valor: String): String =
    CODIFICADA.replace(valor.replace(Regex("""\?=\s+=\?"""), "?==?")) { m ->
        val (conjunto, tipo, dados) = m.destructured
        runCatching {
            val bytes = if (tipo.equals("B", true)) {
                Base64.getMimeDecoder().decode(dados)
            } else {
                val saida = ByteArrayOutputStream()
                var i = 0
                while (i < dados.length) {
                    when (val ch = dados[i]) {
                        '_' -> saida.write(' '.code)
                        '=' -> {
                            saida.write(dados.substring(i + 1, i + 3).toInt(16))
                            i += 2
                        }
                        else -> saida.write(ch.toString().toByteArray(Charsets.UTF_8))
                    }
                    i++
                }
                saida.toByteArray()
            }
            String(bytes, Charset.forName(conjunto.substringBefore('*')))
        }.getOrDefault(m.value)
    }

internal fun lerCabecalho(bytes: ByteArray): Email {
    val campos = mutableMapOf<String, String>()
    String(bytes, Charsets.UTF_8).replace(Regex("""\r?\n[ \t]+"""), " ").lines().forEach {
        val nome = it.substringBefore(':', "").trim().lowercase()
        if (nome.isNotEmpty()) campos.putIfAbsent(nome, it.substringAfter(':').trim())
    }
    val de = decodificar(campos["from"].orEmpty())
    val nome = de.substringBefore('<').trim().trim('"').trim()
    val remetente = nome.ifEmpty { de.substringAfter('<').substringBefore('>') }
    return Email(
        textoDeFora(remetente, 60).ifEmpty { "remetente desconhecido" },
        textoDeFora(decodificar(campos["subject"].orEmpty()), 120).trimEnd('.'),
        lerData(campos["date"].orEmpty()),
    )
}

private fun lerData(texto: String): LocalDate? = runCatching {
    val limpo = texto.substringBefore('(').trim().replace(Regex("""\s+"""), " ").substringAfter(", ")
    ZonedDateTime.parse(limpo, DateTimeFormatter.RFC_1123_DATE_TIME).withZoneSameInstant(ZoneId.systemDefault()).toLocalDate()
}.getOrNull()
