package ai.bruninha.app.casa

import ai.bruninha.app.base.Genero
import ai.bruninha.app.base.VOZ_DA_CASA
import ai.bruninha.app.base.VozDisponivel
import ai.bruninha.app.voz.generoDaCasa
import ai.bruninha.app.voz.nomeDaCasa
import ai.bruninha.app.voz.origemDaCasa
import ai.bruninha.app.base.Acesso
import ai.bruninha.app.base.Agente
import ai.bruninha.app.base.Casa
import ai.bruninha.app.base.FalhaCasa
import ai.bruninha.app.base.RespostaCasa
import ai.bruninha.app.base.TesteCasa
import ai.bruninha.app.ia.limparResposta
import ai.bruninha.app.rede.textoLimitado
import ai.bruninha.app.seguranca.FiltroTrancas
import ai.bruninha.app.seguranca.PassePortao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Em milissegundos. */
data class Prazos(
    val leitura: Long = 10_000,
    val frase: Long = 12_000,
    /** Vários pedidos numa frase, ou um agente de IA. */
    val demorado: Long = 60_000,
    val escuta: Long = 30_000,
    val voz: Long = 30_000,
    val aviso: Long = 3_000,
    /** Entre as duas conferências do que mudou: o aparelho pode levar um instante. */
    val conferir: Long = 1_500,
)

/**
 * Fala com o Home Assistant pelas APIs oficiais dele. Um pedido nunca é repetido, nada sobre
 * portões e fechaduras sai daqui (a não ser a frase com a palavra-chave, por [portao]), e o "pronto" de um agente de IA só vale com prova.
 */
class ClienteHomeAssistant(
    private val filtro: FiltroTrancas,
    private val prazos: Prazos = Prazos(),
    private val agora: () -> Long = { System.nanoTime() / 1_000_000 },
    /** Agentes que tentam quando o principal não entende; ver [Reservas]. */
    private val reservas: () -> String = { "" },
    /** Nomes dos eventos de começar e de terminar de ouvir. */
    private val eventos: () -> Pair<String, String> = { "assistant_listening" to "assistant_done" },
) : Casa {
    private class Conversa(val id: String, val hora: Long, val agente: String, val endereco: String)
    private class Preferido(val agente: String, val motorVoz: String, val linguaVoz: String, val voz: String)
    private class Guardado(val acesso: Acesso, val hora: Long, val preferido: Preferido)

    private val trinco = Any()
    private var conversa: Conversa? = null
    private var esquecidas = 0 // para uma resposta atrasada não reviver a conversa esquecida
    @Volatile private var guardado: Guardado? = null

    // -- teste ----------------------------------------------------------------

    override suspend fun testar(acesso: Acesso): TesteCasa = withContext(Dispatchers.IO) {
        try {
            val versao = json(ler(acesso, "api/config"))?.texto("version").orEmpty()
            if (versao.isEmpty()) throw ErroCasa(ErroCasa.Tipo.NAO_E_HA)
            val estados = estados(acesso)
            val (lista, preferido) = agentes(acesso)
            val agentes = lista.ifEmpty {
                estados.objetos().filter { it.texto("entity_id").startsWith("conversation.") }.map {
                    val id = it.texto("entity_id")
                    Agente(id, it.optJSONObject("attributes")?.texto("friendly_name").orEmpty().ifEmpty { id })
                }
            }
            TesteCasa.Ok(versao, agentes, preferido, Mudancas.trancas(estados, filtro))
        } catch (e: ErroCasa) {
            TesteCasa.Falhou(e.message.orEmpty())
        }
    }

    /** Sem o canal em tempo real os pedidos ainda funcionam; só a escolha automática do agente não. */
    private suspend fun agentes(acesso: Acesso): Pair<List<Agente>, String> = try {
        noCanal(acesso, prazos.leitura) {
            val lista = perguntar("conversation/agent/list")?.optJSONArray("agents")?.objetos().orEmpty().mapNotNull {
                val id = agenteCerto(it.texto("id"))
                if (id.isEmpty()) null else Agente(id, it.texto("name").ifEmpty { id })
            }
            lista to (lerPreferido(this)?.agente ?: LOCAL)
        } ?: (emptyList<Agente>() to LOCAL)
    } catch (e: ErroCasa) {
        if (e.tipo == ErroCasa.Tipo.CHAVE) throw e
        emptyList<Agente>() to LOCAL
    }

    // -- pedidos --------------------------------------------------------------

    override suspend fun fraseFixa(acesso: Acesso, texto: String, idioma: String): RespostaCasa =
        withContext(Dispatchers.IO) { frase(acesso, texto, idioma, Relogio(agora)) }

    override suspend fun pedir(acesso: Acesso, texto: String, idioma: String, agente: String): RespostaCasa =
        withContext(Dispatchers.IO) {
            val relogio = Relogio(agora)
            val r = frase(acesso, texto, idioma, relogio)
            // Só segue se a casa disse que nada foi feito; na dúvida, outro agente repetiria a ação.
            if (r != RespostaCasa.NaoEntendeu) return@withContext r
            val quem = agenteCerto(agente).ifEmpty {
                try {
                    preferido(acesso)?.agente
                } catch (_: ErroCasa) {
                    null
                } ?: LOCAL
            }
            val fila = Reservas.fila(quem, reservas())
            if (fila.isEmpty()) r else Reservas.tentar(fila) { porAgente(acesso, texto, idioma, it, relogio) }
        }

    override suspend fun portao(acesso: Acesso, frase: String, idioma: String): RespostaCasa = withContext(Dispatchers.IO) {
        if (PassePortao.completa(frase, "") == null) return@withContext RespostaCasa.Bloqueado
        when (val t = conversar(acesso, frase, idioma, LOCAL, "", prazos.demorado, Relogio(agora))) {
            is Troca.Acabou -> t.resposta
            is Troca.Falou -> RespostaCasa.Respondeu(t.fala, t.tipo == "action_done" && !t.algoFalhou)
        }
    }

    override fun esquecerConversa() = synchronized(trinco) {
        conversa = null
        esquecidas++
        Unit
    }

    private suspend fun frase(acesso: Acesso, texto: String, idioma: String, relogio: Relogio): RespostaCasa {
        if (filtro.citaTranca(texto)) return RespostaCasa.Bloqueado
        val prazo = if (Falas.variosPedidos(texto)) prazos.demorado else prazos.frase
        return when (val t = conversar(acesso, Falas.semCortesia(texto), idioma, LOCAL, "", prazo, relogio)) {
            is Troca.Acabou -> t.resposta
            is Troca.Falou -> {
                val certo = t.tipo == "action_done" || t.tipo == "query_answer"
                RespostaCasa.Respondeu(t.fala.ifEmpty { "Feito." }, certo && !t.algoFalhou)
            }
        }
    }

    private suspend fun porAgente(acesso: Acesso, texto: String, idioma: String, agente: String, relogio: Relogio): RespostaCasa {
        val (anterior, vez) = synchronized(trinco) {
            val c = conversa?.takeIf { it.agente == agente && it.endereco == acesso.endereco && agora() - it.hora < CONVERSA }
            c?.id.orEmpty() to esquecidas
        }
        val t = when (val r = conversar(acesso, texto, idioma, agente, anterior, prazos.demorado, relogio)) {
            is Troca.Acabou -> return r.resposta
            is Troca.Falou -> r
        }
        // Recusou em palavras, mas mexeu em algo: outro agente repetiria a ação.
        if (Falas.recusou(t.fala) && !t.algoFeito) return RespostaCasa.NaoEntendeu
        synchronized(trinco) {
            if (vez == esquecidas) conversa = t.conversa.ifEmpty { null }?.let { Conversa(it, agora(), agente, acesso.endereco) }
        }
        // O agente responde "action_done" até quando não fez nada: isso não prova.
        val confirmado = t.algoFeito || (t.fala.isNotEmpty() && Falas.naoAfirmaAcao(texto, t.fala)) || mudou(acesso, texto, t.fala, relogio)
        if (t.fala.isEmpty()) return if (confirmado) RespostaCasa.Respondeu("Feito.", true) else RespostaCasa.SemConfirmacao
        return RespostaCasa.Respondeu(t.fala, confirmado)
    }

    private suspend fun mudou(acesso: Acesso, pedido: String, fala: String, relogio: Relogio): Boolean {
        repeat(2) { vez ->
            if (vez > 0) delay(prazos.conferir)
            val estados = try {
                estados(acesso, relogio)
            } catch (_: ErroCasa) {
                return false
            }
            val desde = relogio.inicioNaCasa() ?: return false
            if (Mudancas.houve(estados, desde, pedido, fala)) return true
        }
        return false
    }

    private sealed interface Troca {
        class Acabou(val resposta: RespostaCasa) : Troca
        class Falou(
            val fala: String,
            val tipo: String,
            val conversa: String,
            val algoFeito: Boolean,
            val algoFalhou: Boolean,
        ) : Troca
    }

    /** Um único POST. Depois que ele sai, qualquer falha é "não sei", nunca "não foi feito". */
    private suspend fun conversar(
        acesso: Acesso, texto: String, idioma: String, agente: String, anterior: String, prazo: Long, relogio: Relogio,
    ): Troca {
        val dados = JSONObject().put("text", texto).put("language", idioma).put("agent_id", agente)
        if (anterior.isNotEmpty()) dados.put("conversation_id", anterior)
        val corpo = CorpoUnico(dados)
        val pedido = try {
            acesso.pedido("api/conversation/process").post(corpo).build()
        } catch (e: ErroCasa) {
            return Troca.Acabou(if (e.tipo == ErroCasa.Tipo.CHAVE) RespostaCasa.ChaveRecusada else RespostaCasa.NaoConectou)
        }
        val enviado = relogio.instante()
        val resposta = try {
            withTimeoutOrNull(prazo) {
                pedido.executar { r ->
                    relogio.amostra(r.hora(), enviado)
                    r.code to if (r.code in 200..299) r.textoLimitado() else ""
                }
            }
        } catch (_: IOException) {
            null
        }
        if (resposta == null) return Troca.Acabou(if (corpo.naoSaiu()) RespostaCasa.NaoConectou else RespostaCasa.SemConfirmacao)
        return entender(resposta.first, resposta.second)
    }

    private fun entender(codigo: Int, corpo: String): Troca {
        val falhou = when (codigo) {
            in 200..299 -> null
            401, 403 -> RespostaCasa.ChaveRecusada
            in 300..399, 404, 405 -> RespostaCasa.NaoConectou // endereço errado
            400 -> RespostaCasa.NaoEntendeu // recusado antes de fazer qualquer coisa
            else -> RespostaCasa.SemConfirmacao
        }
        if (falhou != null) return Troca.Acabou(falhou)
        val dados = json(corpo)
        val r = dados?.optJSONObject("response") ?: return Troca.Acabou(RespostaCasa.SemConfirmacao)
        val tipo = r.texto("response_type")
        val inteira = r.optJSONObject("speech")?.optJSONObject("plain")?.texto("speech").orEmpty().trim()
        val bruta = inteira.take(MAXIMO_FALA)
        val fala = limparResposta(bruta)
        val detalhes = r.optJSONObject("data")
        // Longa demais para conferir inteira: vale como se citasse.
        val cita = inteira.length > MAXIMO_FALA || filtro.falaCitaTranca(bruta)
        if (cita) {
            filtro.casaFalouDeTranca()
            esquecerConversa()
        }
        if (tipo == "error") {
            // Estes dois podem ter parado no meio: a ação foi reconhecida, ou o agente caiu depois de agir.
            val noMeio = detalhes?.texto("code") in setOf("failed_to_handle", "unknown")
            return Troca.Acabou(if (noMeio) RespostaCasa.SemConfirmacao else RespostaCasa.NaoEntendeu)
        }
        if (Falas.erroDeProvedor(bruta)) return Troca.Acabou(RespostaCasa.SemConfirmacao)
        if (fala.isEmpty() && tipo != "action_done") return Troca.Acabou(RespostaCasa.NaoEntendeu)
        return Troca.Falou(
            fala, tipo, if (cita) "" else dados.texto("conversation_id"),
            algoFeito = (detalhes?.optJSONArray("success")?.length() ?: 0) > 0,
            algoFalhou = (detalhes?.optJSONArray("failed")?.length() ?: 0) > 0,
        )
    }

    // -- satélite -------------------------------------------------------------

    override suspend fun transcrever(acesso: Acesso, idioma: String, audio: Flow<ByteArray>): String = ouFalha {
        noCanal(acesso, prazos.escuta) {
            val id = comando(
                "assist_pipeline/run",
                JSONObject().put("start_stage", "stt").put("end_stage", "stt")
                    .put("input", JSONObject().put("sample_rate", 16_000)),
            )
            coroutineScope { ouvirNaCasa(this@noCanal, id, audio) }
        }
    }

    private suspend fun CoroutineScope.ouvirNaCasa(canal: Canal, id: Int, audio: Flow<ByteArray>): String {
        // No máximo 10 s guardados enquanto a casa não começa; cheia, quem grava espera.
        val fila = Channel<ByteArray>(100)
        val captura = launch {
            audio.collect { pcm ->
                for (i in pcm.indices step PEDACO) fila.send(pcm.copyOfRange(i, minOf(i + PEDACO, pcm.size)))
            }
            fila.close()
        }
        var envio: Job? = null
        var destino = -1
        var terminou = false
        try {
            while (true) {
                val m = canal.receber()
                if (m.optInt("id") != id) continue
                if (m.texto("type") == "result" && !m.optBoolean("success")) throw FalhaCasa(SEM_ESCUTA)
                val evento = m.optJSONObject("event") ?: continue
                val dados = evento.optJSONObject("data")
                when (evento.texto("type")) {
                    "run-start" -> if (envio == null) {
                        destino = dados?.optJSONObject("runner_data")?.optInt("stt_binary_handler_id", -1) ?: -1
                        if (destino !in 0..255) throw FalhaCasa(SEM_ESCUTA)
                        envio = launch {
                            for (pcm in fila) canal.audio(destino, pcm)
                            terminou = true
                            canal.audio(destino, ByteArray(0))
                        }
                    }
                    "stt-vad-end" -> {
                        captura.cancel()
                        envio?.cancelAndJoin()
                        if (destino >= 0 && !terminou) canal.audio(destino, ByteArray(0))
                        terminou = true
                    }
                    "stt-end" -> return dados?.optJSONObject("stt_output")?.texto("text").orEmpty().trim()
                    "error" -> return when (dados?.texto("code")) {
                        "stt-no-text-recognized" -> ""
                        "stt-provider-missing", "stt-provider-unsupported-metadata", "pipeline-not-found" -> throw FalhaCasa(SEM_ESCUTA)
                        else -> throw FalhaCasa("A casa não conseguiu entender o áudio. Tente de novo.")
                    }
                    "run-end" -> return ""
                }
            }
        } finally {
            captura.cancel()
            envio?.cancel()
            fila.cancel()
        }
    }

    override suspend fun vozes(acesso: Acesso, idioma: String): List<VozDisponivel> = ouFalha {
        noCanal(acesso, prazos.leitura) {
            val lista = mutableListOf<VozDisponivel>()
            lerPreferido(this)?.motorVoz?.takeIf { it.isNotEmpty() }?.let {
                lista += VozDisponivel(VOZ_DA_CASA, "A do assistente da casa", Genero.DESCONHECIDO, origemDaCasa(it))
            }
            val pergunta = JSONObject().put("language", idioma)
            val motores = perguntar("tts/engine/list", pergunta)?.optJSONArray("providers")?.objetos().orEmpty()
            for (m in motores) {
                val motor = m.texto("engine_id")
                if (motor.isEmpty() || '|' in motor || m.optBoolean("deprecated")) continue
                val linguas = m.optJSONArray("supported_languages")?.let { l -> (0 until l.length()).map(l::optString) }.orEmpty()
                val lingua = linguas.firstOrNull { it.replace('_', '-').equals(idioma, ignoreCase = true) }
                fun incluir(comLingua: String, voz: String, nome: String) {
                    if (lista.size >= MAXIMO_VOZES || '|' in comLingua) return
                    lista += VozDisponivel("$VOZ_DA_CASA$motor|$comLingua|$voz", nome.take(60), generoDaCasa(nome), origemDaCasa(motor))
                }
                val pedido = JSONObject().put("engine_id", motor).put("language", lingua ?: idioma)
                val vozes = perguntar("tts/engine/voices", pedido)?.optJSONArray("voices")?.objetos().orEmpty()
                // Há motor (Edge TTS) que oferece cada voz como se fosse uma língua: "pt-BR-FranciscaNeural".
                val comoLingua = linguas.filter { it.startsWith("$idioma-") }
                when {
                    lingua != null && vozes.isNotEmpty() ->
                        vozes.forEach { v -> v.texto("voice_id").let { if (it.isNotEmpty()) incluir(lingua, it, v.texto("name").ifEmpty { it }) } }
                    comoLingua.isNotEmpty() -> comoLingua.forEach { incluir(it, "", nomeDaCasa(it, idioma)) }
                    lingua != null -> incluir(lingua, "", "Voz padrão")
                }
            }
            lista
        }
    }

    override suspend fun sintetizar(acesso: Acesso, texto: String, idioma: String, voz: String): ByteArray = ouFalha {
        withTimeoutOrNull(prazos.voz) {
            val partes = voz.removePrefix(VOZ_DA_CASA).split('|', limit = 3)
            val p = if (partes.size == 3) Preferido("", partes[0], partes[1], partes[2]) else preferido(acesso)
            if (p == null || p.motorVoz.isEmpty()) {
                throw FalhaCasa("O assistente preferido da casa não tem voz. Escolha uma no Home Assistant ou use a voz do celular.")
            }
            val dados = JSONObject().put("engine_id", p.motorVoz).put("message", texto).put("language", p.linguaVoz.ifEmpty { idioma })
            if (p.voz.isNotEmpty()) dados.put("options", JSONObject().put("voice", p.voz))
            val pedido = acesso.pedido("api/tts_get_url").post(CorpoUnico(dados)).build()
            val caminho = json(chamar(pedido) { it.textoLimitado() })?.texto("path").orEmpty()
            // Só o áudio, e sempre no endereço da casa: a resposta não escolhe para onde vai a chave.
            if (!AUDIO.matches(caminho) || ".." in caminho) throw FalhaCasa(SEM_VOZ)
            val som = chamar(acesso.pedido(caminho.removePrefix("/")).build()) { r ->
                val fonte = r.body.source()
                if (fonte.request(MAXIMO_AUDIO + 1)) throw FalhaCasa(SEM_VOZ)
                fonte.buffer.readByteArray()
            }
            if (som.isEmpty()) throw FalhaCasa(SEM_VOZ)
            som
        } ?: throw ErroCasa(ErroCasa.Tipo.DEMOROU)
    }

    override suspend fun avisarEscuta(acesso: Acesso, ouvindo: Boolean, letras: Int) = withContext(Dispatchers.IO) {
        try {
            val dados = if (ouvindo) JSONObject() else JSONObject().put("letras", maxOf(0, letras))
            val evento = eventos().let { if (ouvindo) it.first else it.second }
            withTimeoutOrNull(prazos.aviso) {
                acesso.pedido("api/events/$evento").post(CorpoUnico(dados)).build().executar { }
            }
        } catch (_: IOException) {
        } catch (_: ErroCasa) {
        }
        Unit // um aviso de luz nunca atrapalha a voz
    }

    // -- comum ----------------------------------------------------------------

    private suspend fun preferido(acesso: Acesso): Preferido? {
        guardado?.takeIf { it.acesso == acesso && agora() - it.hora < CACHE }?.let { return it.preferido }
        return noCanal(acesso, prazos.leitura) { lerPreferido(this) }?.also { guardado = Guardado(acesso, agora(), it) }
    }

    private suspend fun lerPreferido(canal: Canal): Preferido? {
        val r = canal.perguntar("assist_pipeline/pipeline/list") ?: return null
        val p = r.optJSONArray("pipelines")?.objetos()?.find { it.texto("id") == r.texto("preferred_pipeline") } ?: return null
        return Preferido(
            agenteCerto(p.texto("conversation_engine")).ifEmpty { LOCAL },
            p.texto("tts_engine"), p.texto("tts_language"), p.texto("tts_voice"),
        )
    }

    private fun agenteCerto(id: String) = if (id == "homeassistant") LOCAL else id.trim()

    private suspend fun <T : Any> noCanal(acesso: Acesso, prazo: Long, fazer: suspend Canal.() -> T?): T? {
        var acabou = false
        val r = withTimeoutOrNull(prazo) { Canal.usar(acesso, fazer).also { acabou = true } }
        return if (acabou) r else throw ErroCasa(ErroCasa.Tipo.DEMOROU)
    }

    private suspend fun ler(acesso: Acesso, caminho: String, relogio: Relogio? = null): String {
        val pedido = acesso.pedido(caminho).build()
        val enviado = relogio?.instante() ?: 0
        return withTimeoutOrNull(prazos.leitura) {
            chamar(pedido) { r ->
                relogio?.amostra(r.hora(), enviado)
                r.textoLimitado(MAXIMO_ESTADOS)
            }
        } ?: throw ErroCasa(ErroCasa.Tipo.DEMOROU)
    }

    private suspend fun estados(acesso: Acesso, relogio: Relogio? = null): JSONArray {
        val corpo = ler(acesso, "api/states", relogio)
        return runCatching { JSONArray(corpo) }.getOrNull() ?: throw ErroCasa(ErroCasa.Tipo.NAO_E_HA)
    }

    private suspend fun <T> chamar(pedido: Request, ler: (Response) -> T): T = try {
        pedido.executar { r ->
            motivo(r.code)?.let { throw it }
            ler(r)
        }
    } catch (e: IOException) {
        throw motivo(e)
    }

    private fun Response.hora(): Long? = headers.getDate("Date")?.time

    private suspend fun <T : Any> ouFalha(fazer: suspend () -> T?): T = withContext(Dispatchers.IO) {
        try {
            fazer() ?: throw FalhaCasa(ErroCasa.Tipo.DEMOROU.mensagem)
        } catch (e: ErroCasa) {
            throw FalhaCasa(e.message.orEmpty())
        } catch (e: CancellationException) {
            throw e
        } catch (e: FalhaCasa) {
            throw e
        } catch (_: Exception) {
            throw FalhaCasa("Não consegui usar o som pela casa. Tente de novo.")
        }
    }

    private companion object {
        const val LOCAL = "conversation.home_assistant"
        const val CONVERSA = 300_000L
        const val CACHE = 60_000L
        const val PEDACO = 3_200 // 100 ms de áudio
        const val MAXIMO_VOZES = 200
        const val MAXIMO_FALA = 4_000
        const val MAXIMO_AUDIO = 5_000_000L
        const val MAXIMO_ESTADOS = 16_000_000L // uma casa grande passa de 2 MB
        const val SEM_ESCUTA = "O assistente preferido da casa não transcreve voz. Escolha um no Home Assistant ou ouça pelo celular."
        const val SEM_VOZ = "A casa não conseguiu gerar a voz."
        val AUDIO = Regex("""/api/tts_proxy/[A-Za-z0-9._-]+""")
    }
}
