package ai.bruninha.app.rede

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface Endereco {
    /** [url] sem barra no fim. [destino] = esquema://host:porta, usado para prender a chave. */
    data class Valido(val url: String, val destino: String, val semCriptografia: Boolean) : Endereco
    data class Invalido(val motivo: String) : Endereco
}

object Enderecos {
    const val AVISO_HTTP =
        "Este endereço não usa criptografia. Quem estiver na mesma rede pode ler a conversa e a chave. " +
            "Use só no Wi-Fi da sua casa, ou prefira um endereço https."
    private const val FORA =
        "Endereço http só é aceito na rede local. Para acessar de fora, use um endereço https."
    private val SUFIXOS = listOf(".local", ".lan", ".home", ".home.arpa", ".internal", ".localdomain", ".localhost")
    private val NUMERICO = Regex("""[0-9.]+|0x[0-9a-f.x]+""")

    fun conferir(texto: String): Endereco {
        val limpo = texto.trim()
        if (limpo.isEmpty()) return Endereco.Invalido("Informe o endereço.")
        val inteiro = if ("://" in limpo) limpo else (if (pareceLocal(limpo)) "http://" else "https://") + limpo
        val url = inteiro.toHttpUrlOrNull() ?: return Endereco.Invalido("Esse endereço não é válido.")
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null) {
            return Endereco.Invalido("Use só o endereço, sem usuário, senha nem parâmetros.")
        }
        if (!url.isHttps && !hostLocal(url.host)) return Endereco.Invalido(FORA)
        return Endereco.Valido(url.toString().trimEnd('/'), destino(url), !url.isHttps)
    }

    /** O destino de um endereço já válido, ou null. */
    fun destinoDe(endereco: String): String? = (conferir(endereco) as? Endereco.Valido)?.destino

    private fun destino(url: HttpUrl): String {
        val host = if (':' in url.host) "[${url.host}]" else url.host
        return "${url.scheme}://$host:${url.port}"
    }

    private fun pareceLocal(texto: String) =
        "http://$texto".toHttpUrlOrNull()?.let { hostLocal(it.host) } ?: false

    /** Nome ou IP que só pode ser da rede local. O nome ainda é conferido ao resolver ([DnsLocal]). */
    fun hostLocal(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        if (':' in h) return runCatching { ipLocal(InetAddress.getByName(h)) }.getOrDefault(false)
        if (NUMERICO.matches(h)) {
            // Só a forma comum a.b.c.d; as abreviadas ("192.168.1") confundem quem lê.
            val partes = h.split('.').map { it.toIntOrNull() ?: return false }
            if (partes.size != 4 || partes.any { it !in 0..255 }) return false
            return ipLocal(InetAddress.getByAddress(ByteArray(4) { partes[it].toByte() }))
        }
        return '.' !in h || SUFIXOS.any { h.endsWith(it) }
    }

    fun ipLocal(ip: InetAddress): Boolean = when (ip) {
        is Inet4Address -> ip.isLoopbackAddress || ip.isSiteLocalAddress || ip.isLinkLocalAddress
        is Inet6Address -> ip.isLoopbackAddress || ip.isLinkLocalAddress || (ip.address[0].toInt() and 0xfe) == 0xfc
        else -> false
    }
}

/** Para http: só usa os IPs da rede local; se o nome não tiver nenhum, recusa. */
internal class DnsLocal(private val dns: Dns = Dns.SYSTEM) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val ips = dns.lookup(hostname).filter(Enderecos::ipLocal)
        if (ips.isEmpty()) throw UnknownHostException("fora da rede local")
        return ips
    }
}

/** Toda conexão do app sai daqui: sem redirecionamento, sem cache e http só na rede local. */
object Rede {
    /** Dados móveis não são a rede da casa: ali a chave iria sem criptografia a quem usasse o mesmo IP. */
    @Volatile var naRedeLocal: () -> Boolean = { true }

    private val conferencia = Interceptor { cadeia ->
        val url = cadeia.request().url
        if (!url.isHttps && !Enderecos.hostLocal(url.host)) throw IOException("http fora da rede local")
        if (!url.isHttps && !naRedeLocal()) throw UnknownHostException("sem rede local")
        cadeia.proceed(cadeia.request())
    }

    private val https = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        // Um POST que falhou no meio não se repete sozinho: a casa pode já ter agido.
        .retryOnConnectionFailure(false)
        // Por isso mesmo não guarda conexão parada: a que o servidor já fechou derrubaria o pedido seguinte.
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        .addInterceptor(conferencia)
        .build()

    private val httpLocal = https.newBuilder().dns(DnsLocal()).proxy(Proxy.NO_PROXY).build()

    fun para(url: HttpUrl): OkHttpClient = if (url.isHttps) https else httpLocal
}

suspend fun Call.aguardar(): Response = suspendCancellableCoroutine { c ->
    c.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (c.isActive) c.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (c.isActive) c.resume(response) else response.close()
        }
    })
}

/** O corpo até [maximo] bytes; maior que isso é erro. Chamar fora da thread principal. */
fun Response.textoLimitado(maximo: Long = 2_000_000): String {
    val fonte = body.source()
    if (fonte.request(maximo + 1)) throw IOException("resposta grande demais")
    return fonte.buffer.readUtf8()
}
