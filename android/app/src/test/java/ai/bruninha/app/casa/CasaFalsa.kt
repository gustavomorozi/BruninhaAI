package ai.bruninha.app.casa

import ai.bruninha.app.base.Acesso
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList

/** Um Home Assistant de mentira, só neste computador. */
class CasaFalsa(prefixo: String = "") : AutoCloseable {
    val servidor = MockWebServer()
    val pedidos = CopyOnWriteArrayList<RecordedRequest>()
    val audio = CopyOnWriteArrayList<ByteString>()
    val comandos = CopyOnWriteArrayList<JSONObject>()

    /** Respostas por caminho; o resto é 404. */
    val rotas = HashMap<String, (RecordedRequest) -> MockResponse>()
    var estados: () -> JSONArray = { JSONArray() }
    var pipeline: JSONObject = JSONObject().put("id", "p1").put("conversation_engine", "conversation.ia")
    var agentes: JSONArray = JSONArray().put(JSONObject().put("id", "conversation.ia").put("name", "IA"))
    var motoresDeVoz: JSONArray = JSONArray()
    var vozes: Map<String, JSONArray> = emptyMap()
    var aceitaChave = true
    var chaveCriada: Any = JSONObject.NULL
    val chavesDeEntrada = CopyOnWriteArrayList<String>()

    /** Eventos do assist_pipeline/run, dados o canal e o número do comando. */
    var aoOuvir: (WebSocket, Int) -> Unit = { _, _ -> }
    var aoReceberAudio: (WebSocket, ByteString) -> Unit = { _, _ -> }

    init {
        servidor.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                pedidos += request
                val caminho = request.url.encodedPath.removePrefix(prefixo)
                if (caminho == "/api/websocket") return MockResponse.Builder().webSocketUpgrade(Canal()).build()
                return rotas[caminho]?.invoke(request) ?: when (caminho) {
                    "/api/states" -> responde(estados().toString())
                    "/api/config" -> responde("""{"version":"2026.12.1"}""")
                    else -> codigo(404)
                }
            }
        }
        servidor.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    val acesso = Acesso("http://127.0.0.1:${servidor.port}$prefixo", CHAVE)

    fun conversas() = pedidos.filter { it.url.encodedPath.endsWith("/api/conversation/process") }.map { JSONObject(it.body!!.utf8()) }

    /** [local] responde a frase pronta; [ia], o agente. */
    fun conversa(local: () -> MockResponse = { naoEntendi() }, ia: (JSONObject) -> MockResponse) {
        rotas["/api/conversation/process"] = {
            val corpo = JSONObject(it.body!!.utf8())
            if (corpo.getString("agent_id") == "conversation.home_assistant") local() else ia(corpo)
        }
    }

    override fun close() = servidor.close()

    private inner class Canal : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send("""{"type":"auth_required"}""")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val m = JSONObject(text)
            if (m.getString("type") == "auth") {
                chavesDeEntrada += m.getString("access_token")
                val certa = aceitaChave && m.getString("access_token") in listOf(CHAVE, PASSE)
                webSocket.send(if (certa) """{"type":"auth_ok"}""" else """{"type":"auth_invalid"}""")
                return
            }
            comandos += m
            val id = m.getInt("id")
            fun resultado(r: Any) =
                webSocket.send(JSONObject().put("id", id).put("type", "result").put("success", true).put("result", r).toString())
            when (m.getString("type")) {
                "conversation/agent/list" -> resultado(JSONObject().put("agents", agentes))
                "assist_pipeline/pipeline/list" ->
                    resultado(JSONObject().put("pipelines", JSONArray().put(pipeline)).put("preferred_pipeline", "p1"))
                "tts/engine/list" -> resultado(JSONObject().put("providers", motoresDeVoz))
                "tts/engine/voices" -> resultado(JSONObject().put("voices", vozes[m.getString("engine_id")] ?: JSONObject.NULL))
                "auth/long_lived_access_token" -> resultado(chaveCriada)
                "assist_pipeline/run" -> {
                    resultado(JSONObject())
                    aoOuvir(webSocket, id)
                }
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            audio += bytes
            aoReceberAudio(webSocket, bytes)
        }
    }

    companion object {
        const val CHAVE = "chave-falsa"
        const val PASSE = "passe-falso"
        private val DATA = DateTimeFormatter.RFC_1123_DATE_TIME

        fun responde(corpo: String, codigo: Int = 200): MockResponse = MockResponse.Builder().code(codigo)
            .setHeader("Date", DATA.format(Instant.now().atOffset(ZoneOffset.UTC)))
            .setHeader("Content-Type", "application/json").body(corpo).build()

        fun codigo(codigo: Int) = responde("{}", codigo)

        fun fala(texto: String, tipo: String = "action_done", dados: JSONObject = JSONObject(), conversa: String = "c1") = responde(
            JSONObject().put("conversation_id", conversa).put(
                "response",
                JSONObject().put("response_type", tipo).put("data", dados)
                    .put("speech", JSONObject().put("plain", JSONObject().put("speech", texto))),
            ).toString(),
        )

        fun naoEntendi() = fala("Desculpe, não entendi", "error", JSONObject().put("code", "no_intent_match"))

        fun evento(id: Int, tipo: String, dados: JSONObject = JSONObject()): String = JSONObject().put("id", id).put("type", "event")
            .put("event", JSONObject().put("type", tipo).put("data", dados)).toString()

        fun aparelho(id: String, nome: String, mudou: Instant, dono: String? = "u1", classe: String = ""): JSONObject =
            JSONObject().put("entity_id", id).put("state", "on").put("last_updated", mudou.toString())
                .put("context", JSONObject().put("user_id", dono ?: JSONObject.NULL).put("parent_id", JSONObject.NULL))
                .put("attributes", JSONObject().put("friendly_name", nome).put("device_class", classe))
    }
}
