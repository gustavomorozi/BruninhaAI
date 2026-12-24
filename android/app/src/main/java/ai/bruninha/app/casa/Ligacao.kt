package ai.bruninha.app.casa

import ai.bruninha.app.base.Acesso
import ai.bruninha.app.rede.Endereco
import ai.bruninha.app.rede.Enderecos
import ai.bruninha.app.rede.Rede
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException

/** Por que a casa não atendeu. A mensagem pode ser mostrada: nunca leva chave, endereço nem corpo. */
internal class ErroCasa(val tipo: Tipo, mensagem: String = tipo.mensagem) : Exception(mensagem) {
    enum class Tipo(val mensagem: String) {
        CHAVE("O Home Assistant recusou a chave. Crie outra no seu perfil do Home Assistant e cole aqui."),
        ENDERECO("Esse endereço não é válido."),
        REDIRECIONA("Esse endereço manda para outro lugar. Informe o endereço final do Home Assistant, com http ou https certo."),
        NAO_E_HA("Esse endereço respondeu, mas não parece ser um Home Assistant."),
        NAO_ACHOU("Não encontrei esse endereço. Confira se o celular está na rede da casa e se o endereço está certo."),
        SEGURANCA("Não consegui uma conexão segura: o certificado desse endereço não foi aceito."),
        SEM_CONEXAO("O Home Assistant não respondeu nesse endereço. Confira o endereço, a porta e se ele está ligado."),
        DEMOROU("O Home Assistant demorou demais para responder."),
        COM_PROBLEMA("O Home Assistant está com problema ou ainda iniciando. Tente de novo daqui a pouco."),
    }
}

internal fun motivo(e: IOException): ErroCasa = ErroCasa(
    when (e) {
        is UnknownHostException -> ErroCasa.Tipo.NAO_ACHOU
        is SSLException -> ErroCasa.Tipo.SEGURANCA
        else -> ErroCasa.Tipo.SEM_CONEXAO
    },
)

/** null = o código não é de erro. */
internal fun motivo(codigo: Int): ErroCasa? = when (codigo) {
    in 200..299 -> null
    401, 403 -> ErroCasa(ErroCasa.Tipo.CHAVE)
    in 300..399 -> ErroCasa(ErroCasa.Tipo.REDIRECIONA)
    in 500..599 -> ErroCasa(ErroCasa.Tipo.COM_PROBLEMA)
    else -> ErroCasa(ErroCasa.Tipo.NAO_E_HA)
}

/** O endereço pode ter caminho (proxy): ele é mantido. */
internal fun Acesso.url(caminho: String): HttpUrl {
    val certo = Enderecos.conferir(endereco) as? Endereco.Valido ?: throw ErroCasa(ErroCasa.Tipo.ENDERECO)
    return certo.url.toHttpUrlOrNull()!!.newBuilder().addPathSegments(caminho).build()
}

/** O token vai só aqui e na autenticação do WebSocket, nunca no endereço. */
internal fun Acesso.pedido(caminho: String): Request.Builder {
    if (token.isEmpty() || token.any { it !in '!'..'~' }) throw ErroCasa(ErroCasa.Tipo.CHAVE)
    return Request.Builder().url(url(caminho)).header("Authorization", "Bearer $token")
}

/** Um pedido que sai no máximo uma vez, e que sabe dizer se chegou a sair. */
internal class CorpoUnico(corpo: JSONObject) : RequestBody() {
    private val bytes = corpo.toString().encodeToByteArray()
    private val fase = AtomicInteger(PARADO)

    override fun contentType() = JSON
    override fun contentLength() = bytes.size.toLong()
    override fun isOneShot() = true // o OkHttp não reenvia nem num 503 com Retry-After

    override fun writeTo(sink: BufferedSink) {
        if (!fase.compareAndSet(PARADO, SAIU)) throw IOException("pedido encerrado")
        sink.write(bytes)
    }

    /** true = nada saiu, e daqui em diante não sai mais. */
    fun naoSaiu() = fase.compareAndSet(PARADO, DESISTIU) || fase.get() == DESISTIU

    private companion object {
        const val PARADO = 0
        const val SAIU = 1
        const val DESISTIU = 2
        val JSON = "application/json".toMediaType()
    }
}

/** Faz a chamada e lê a resposta fora da thread principal. Cancelar derruba a conexão, mesmo no meio da leitura. */
internal suspend fun <T> Request.executar(ler: (Response) -> T): T = suspendCancellableCoroutine { c ->
    val chamada = Rede.para(url).newCall(this)
    c.invokeOnCancellation { chamada.cancel() }
    chamada.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = c.resumeWith(Result.failure(e))
        override fun onResponse(call: Call, response: Response) = c.resumeWith(runCatching { response.use(ler) })
    })
}

/** O WebSocket do Home Assistant, já autenticado. */
internal class Canal private constructor(private val chegada: Channel<String>) : WebSocketListener() {
    private lateinit var ws: WebSocket
    private var ultimo = 0

    override fun onMessage(webSocket: WebSocket, text: String) {
        chegada.trySendBlocking(text)
    }

    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
        chegada.close()
    }

    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
        val e = response?.let { motivo(it.code) } ?: motivo(t as? IOException ?: IOException())
        chegada.close(e)
    }

    suspend fun receber(): JSONObject = try {
        json(chegada.receive()) ?: throw ErroCasa(ErroCasa.Tipo.NAO_E_HA)
    } catch (_: ClosedReceiveChannelException) {
        throw ErroCasa(ErroCasa.Tipo.SEM_CONEXAO)
    }

    private fun mandar(m: JSONObject) {
        if (!ws.send(m.toString())) throw ErroCasa(ErroCasa.Tipo.SEM_CONEXAO)
    }

    /** Devolve o número do comando, que as respostas repetem. */
    fun comando(tipo: String, dados: JSONObject = JSONObject()): Int {
        mandar(dados.put("id", ++ultimo).put("type", tipo))
        return ultimo
    }

    fun audio(destino: Int, pcm: ByteArray) {
        if (!ws.send((byteArrayOf(destino.toByte()) + pcm).toByteString())) throw ErroCasa(ErroCasa.Tipo.SEM_CONEXAO)
    }

    suspend fun perguntar(tipo: String, dados: JSONObject = JSONObject()): JSONObject? = resultado(tipo, dados) as? JSONObject

    /** O "result" do comando, ou null se a casa não aceitou. */
    suspend fun resultado(tipo: String, dados: JSONObject): Any? {
        val id = comando(tipo, dados)
        while (true) {
            val m = receber()
            if (m.optInt("id") == id && m.texto("type") == "result") {
                return if (m.optBoolean("success")) m.opt("result") else null
            }
        }
    }

    private suspend fun entrar(token: String) {
        while (true) {
            when (receber().texto("type")) {
                "auth_required" -> mandar(JSONObject().put("type", "auth").put("access_token", token))
                "auth_ok" -> return
                "auth_invalid" -> throw ErroCasa(ErroCasa.Tipo.CHAVE)
                else -> throw ErroCasa(ErroCasa.Tipo.NAO_E_HA)
            }
        }
    }

    companion object {
        /** Fecha o canal ao terminar, falhar ou ser cancelado. */
        suspend fun <T> usar(acesso: Acesso, fazer: suspend Canal.() -> T): T {
            val url = acesso.url("api/websocket")
            val canal = Canal(Channel(64))
            canal.ws = Rede.para(url).newWebSocket(Request.Builder().url(url).build(), canal)
            try {
                canal.entrar(acesso.token)
                return canal.fazer()
            } finally {
                canal.ws.cancel()
                canal.chegada.cancel() // solta a thread de leitura, se estiver esperando vaga
            }
        }
    }
}
