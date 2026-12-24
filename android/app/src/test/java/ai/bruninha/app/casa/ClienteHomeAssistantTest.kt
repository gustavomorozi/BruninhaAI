package ai.bruninha.app.casa

import ai.bruninha.app.base.Acesso
import ai.bruninha.app.base.Agente
import ai.bruninha.app.base.FalhaCasa
import ai.bruninha.app.base.Genero
import ai.bruninha.app.base.RespostaCasa
import ai.bruninha.app.base.TesteCasa
import ai.bruninha.app.base.VozDisponivel
import ai.bruninha.app.casa.CasaFalsa.Companion.CHAVE
import ai.bruninha.app.casa.CasaFalsa.Companion.aparelho
import ai.bruninha.app.casa.CasaFalsa.Companion.codigo
import ai.bruninha.app.casa.CasaFalsa.Companion.evento
import ai.bruninha.app.casa.CasaFalsa.Companion.fala
import ai.bruninha.app.casa.CasaFalsa.Companion.naoEntendi
import ai.bruninha.app.casa.CasaFalsa.Companion.responde
import ai.bruninha.app.seguranca.FiltroTrancas
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.time.Instant
import java.util.concurrent.TimeUnit

class ClienteHomeAssistantTest {
    private val casa = CasaFalsa()
    private val filtro = FiltroTrancas()
    private val curtos = Prazos(leitura = 3_000, frase = 3_000, demorado = 3_000, escuta = 3_000, voz = 3_000, aviso = 300, conferir = 10)
    private val cliente = ClienteHomeAssistant(filtro, curtos)

    @After fun fecha() = casa.close()

    private fun pedir(texto: String, agente: String = "", acesso: Acesso = casa.acesso, com: ClienteHomeAssistant = cliente) =
        runBlocking { com.pedir(acesso, texto, "pt-BR", agente) }

    private fun respondeu(fala: String, confirmado: Boolean) = RespostaCasa.Respondeu(fala, confirmado)

    // -- pedidos --------------------------------------------------------------

    @Test fun frasePronta() {
        casa.conversa(local = { fala("Luz ligada") }) { codigo(500) }
        assertEquals(respondeu("Luz ligada", true), pedir("por favor liga a luz"))
        val c = casa.conversas().single()
        assertEquals("liga a luz", c.getString("text"))
        assertEquals("pt-BR", c.getString("language"))
        assertEquals("Bearer $CHAVE", casa.pedidos.single().headers["Authorization"])
    }

    @Test fun agenteQueMenteNaoEConfirmado() {
        casa.conversa { fala("Pronto, liguei a luz da sala.") }
        val antes = Instant.now().minusSeconds(60)
        casa.estados = { JSONArray().put(aparelho("light.sala", "Luz da sala", antes)).put(aparelho("lock.sala", "Sala", Instant.now().plusSeconds(5))) }
        assertEquals(respondeu("Pronto, liguei a luz da sala.", false), pedir("liga a luz da sala"))
    }

    @Test fun mudancaNaCasaConfirma() {
        casa.conversa { fala("Pronto, liguei a luz da sala.") }
        casa.estados = { JSONArray().put(aparelho("light.sala", "Luz da sala", Instant.now().plusSeconds(2))) }
        assertEquals(respondeu("Pronto, liguei a luz da sala.", true), pedir("liga a luz da sala"))
    }

    @Test fun listaDeFeitosConfirma() {
        casa.conversa { fala("Pronto", dados = JSONObject().put("success", JSONArray().put(JSONObject().put("name", "Luz")))) }
        assertEquals(respondeu("Pronto", true), pedir("liga a luz"))
    }

    @Test fun semHoraDaCasaNaoHaProva() {
        val semData = { r: MockResponse -> r.newBuilder().removeHeader("Date").build() }
        casa.conversa(local = { semData(naoEntendi()) }) { semData(fala("Liguei a luz")) }
        casa.rotas["/api/states"] = {
            semData(responde(JSONArray().put(aparelho("light.a", "Luz", Instant.now().plusSeconds(9))).toString()))
        }
        assertEquals(respondeu("Liguei a luz", false), pedir("liga a luz"))
    }

    @Test fun preferidoLocalNaoPerguntaDeNovo() {
        casa.pipeline.put("conversation_engine", "homeassistant")
        casa.conversa { fala("oi") }
        assertEquals(RespostaCasa.NaoEntendeu, pedir("conta uma história"))
        assertEquals(1, casa.conversas().size)
    }

    @Test fun recusaDoAgenteENaoEntendeu() {
        casa.conversa { fala("Desculpe, não reconheço esse comando.") }
        assertEquals(RespostaCasa.NaoEntendeu, pedir("faz algo", "conversation.ia"))
    }

    @Test fun portaoVaiUmaVezESoAoLocal() {
        casa.conversa(local = { naoEntendi() }) { fala("Abri o portão.") }
        val com = comReserva()
        assertEquals(RespostaCasa.NaoEntendeu, runBlocking { com.portao(casa.acesso, "abrir o portão esquerdo abacaxi", "pt-BR") })
        val c = casa.conversas().single()
        assertEquals("conversation.home_assistant", c.getString("agent_id"))
        assertFalse(c.has("conversation_id"))
        for (f in listOf("abre o portão esquerdo", "abre o cadeado esquerdo abacaxi")) {
            assertEquals(RespostaCasa.Bloqueado, runBlocking { com.portao(casa.acesso, f, "pt-BR") })
        }
        assertEquals(RespostaCasa.Bloqueado, pedir("abrir o portão esquerdo abacaxi", com = com))
        assertEquals(1, casa.conversas().size)
    }

    private fun comReserva() = ClienteHomeAssistant(filtro, curtos, reservas = { "conversation.b" })

    @Test fun reservaTentaQuandoOPrincipalNaoEntende() {
        casa.conversa { if (it.getString("agent_id") == "conversation.b") fala("São três horas.") else fala("Desculpe, não reconheço esse comando.") }
        pedir("faz algo", "conversation.a", com = comReserva())
        assertEquals(listOf("conversation.home_assistant", "conversation.a", "conversation.b"), casa.conversas().map { it.getString("agent_id") })
    }

    /** Reclamou de uma parte, mas mexeu em outra: o reserva repetiria a ação. */
    @Test fun recusaQueMexeuEmAlgoNaoVaiAoReserva() {
        casa.conversa {
            fala("Desculpe, não reconheço esse comando.", dados = JSONObject().put("success", JSONArray().put(JSONObject().put("name", "Luz"))))
        }
        assertEquals(respondeu("Desculpe, não reconheço esse comando.", true), pedir("faz algo", "conversation.a", com = comReserva()))
        assertEquals("conversation.a", casa.conversas().last().getString("agent_id"))
    }

    @Test fun erroDoProvedorNuncaViraFala() {
        casa.conversa { fala("Sorry, I had a problem talking to the provider: Error code: 429") }
        assertEquals(RespostaCasa.SemConfirmacao, pedir("liga a luz", "conversation.ia"))
    }

    @Test fun conversaContinuaSoComOMesmoAgente() {
        casa.conversa { fala("Qual luz?", conversa = "c-${it.getString("agent_id")}") }
        pedir("liga a luz", "conversation.ia")
        pedir("a de cima", "conversation.ia")
        pedir("a de cima", "conversation.outra")
        cliente.esquecerConversa()
        pedir("a de cima", "conversation.outra")
        val doAgente = casa.conversas().filter { it.getString("agent_id") != "conversation.home_assistant" }
        assertEquals(listOf("", "c-conversation.ia", "", ""), doAgente.map { it.optString("conversation_id") })
    }

    @Test fun conversaVelhaNaoContinua() {
        var t = 0L
        val c = ClienteHomeAssistant(filtro, curtos, { t })
        casa.conversa { fala("Qual luz?") }
        pedir("liga a luz", "conversation.ia", com = c)
        t = 300_000
        pedir("a de cima", "conversation.ia", com = c)
        assertFalse(casa.conversas().last().has("conversation_id"))
    }

    @Test fun trancaNuncaGeraRequisicao() {
        for (t in listOf("abre o portão", "destranca a casa", "abre a p.o.r.t.a", "tranca a fechadura")) {
            assertEquals(RespostaCasa.Bloqueado, pedir(t, "conversation.ia"))
            assertEquals(RespostaCasa.Bloqueado, runBlocking { cliente.fraseFixa(casa.acesso, t, "pt-BR") })
        }
        assertEquals(0, casa.servidor.requestCount)
    }

    @Test fun falaDaCasaSobreTrancaEsqueceAConversa() {
        casa.conversa { fala("A porta está aberta. Quer algo mais?") }
        assertFalse(filtro.recusa("sim", "Bruninha", ""))
        pedir("como está a casa", "conversation.ia")
        assertTrue(filtro.recusa("sim", "Bruninha", ""))
        pedir("como está o tempo", "conversation.ia")
        assertFalse(casa.conversas().last().has("conversation_id"))
    }

    // -- falhas ---------------------------------------------------------------

    @Test fun codigosDeErroNaoSeRepetem() {
        for ((codigo, esperado) in listOf(
            401 to RespostaCasa.ChaveRecusada, 403 to RespostaCasa.ChaveRecusada, 404 to RespostaCasa.NaoConectou,
            500 to RespostaCasa.SemConfirmacao, 502 to RespostaCasa.SemConfirmacao,
        )) {
            val antes = casa.servidor.requestCount
            casa.conversa(local = { codigo(codigo) }) { fala("oi") }
            assertEquals(esperado, pedir("liga a luz", "conversation.ia"))
            assertEquals(1, casa.servidor.requestCount - antes)
        }
    }

    @Test fun ocupadoComRetryAfterNaoRepete() {
        casa.conversa(local = { codigo(503).newBuilder().setHeader("Retry-After", "0").build() }) { fala("oi") }
        assertEquals(RespostaCasa.SemConfirmacao, pedir("liga a luz", "conversation.ia"))
        assertEquals(1, casa.servidor.requestCount)
    }

    @Test fun respostaQueNaoEDaCasa() {
        casa.conversa(local = { responde("<html>entre na rede</html>") }) { fala("oi") }
        assertEquals(RespostaCasa.SemConfirmacao, pedir("liga a luz"))
    }

    @Test fun demoraDepoisDeEnviadoENaoSeiENaoTentaOutro() {
        casa.conversa(local = { fala("Luz ligada").newBuilder().headersDelay(700, TimeUnit.MILLISECONDS).build() }) { fala("oi") }
        val c = ClienteHomeAssistant(filtro, curtos.copy(frase = 200))
        assertEquals(RespostaCasa.SemConfirmacao, pedir("liga a luz", "conversation.ia", com = c))
        assertEquals(1, casa.servidor.requestCount)
    }

    @Test fun naoConectou() {
        val porta = ServerSocket(0).use { it.localPort }
        assertEquals(RespostaCasa.NaoConectou, pedir("liga a luz", acesso = Acesso("http://127.0.0.1:$porta", CHAVE)))
        assertEquals(RespostaCasa.NaoConectou, pedir("liga a luz", acesso = Acesso("http://example.com", CHAVE)))
    }

    @Test fun redirecionamentoNaoESeguidoENaoVazaAChave() {
        CasaFalsa().use { outra ->
            val desvio = { _: Any -> codigo(307).newBuilder().setHeader("Location", outra.acesso.endereco + "/api/config").build() }
            casa.rotas["/api/conversation/process"] = desvio
            casa.rotas["/api/config"] = desvio
            assertEquals(RespostaCasa.NaoConectou, pedir("liga a luz"))
            assertEquals(TesteCasa.Falhou(ErroCasa.Tipo.REDIRECIONA.mensagem), runBlocking { cliente.testar(casa.acesso) })
            assertEquals(0, outra.servidor.requestCount)
        }
    }

    // -- teste ----------------------------------------------------------------

    @Test fun testarMostraAgentesETrancasSemMexerEmNada() {
        val t = Instant.EPOCH
        casa.estados = {
            JSONArray().put(aparelho("lock.a", "A", t)).put(aparelho("cover.b", "B", t, classe = "garage"))
                .put(aparelho("cover.c", "C", t, classe = "curtain")).put(aparelho("light.d", "D", t))
        }
        assertEquals(
            TesteCasa.Ok("2026.12.1", listOf(Agente("conversation.ia", "IA")), "conversation.ia", 2),
            runBlocking { cliente.testar(casa.acesso) },
        )
        assertTrue(casa.pedidos.all { it.method == "GET" })
        assertTrue(casa.pedidos.none { CHAVE in it.url.toString() })
    }

    @Test fun semListaUsaOsAgentesDosEstados() {
        casa.agentes = JSONArray()
        casa.estados = { JSONArray().put(aparelho("conversation.x", "Xis", Instant.EPOCH)) }
        val r = runBlocking { cliente.testar(casa.acesso) } as TesteCasa.Ok
        assertEquals(listOf(Agente("conversation.x", "Xis")), r.agentes)
    }

    @Test fun testarDizPorQueFalhou() {
        fun motivo(a: Acesso = casa.acesso) = (runBlocking { cliente.testar(a) } as TesteCasa.Falhou).motivo
        casa.aceitaChave = false
        assertEquals(ErroCasa.Tipo.CHAVE.mensagem, motivo())
        for ((codigo, tipo) in listOf(401 to ErroCasa.Tipo.CHAVE, 503 to ErroCasa.Tipo.COM_PROBLEMA, 404 to ErroCasa.Tipo.NAO_E_HA)) {
            casa.rotas["/api/config"] = { codigo(codigo) }
            assertEquals(tipo.mensagem, motivo())
        }
        casa.rotas["/api/config"] = { responde("<html></html>") }
        assertEquals(ErroCasa.Tipo.NAO_E_HA.mensagem, motivo())
        assertEquals(ErroCasa.Tipo.CHAVE.mensagem, motivo(Acesso(casa.acesso.endereco, "chave\nruim")))
        val porta = ServerSocket(0).use { it.localPort }
        assertEquals(ErroCasa.Tipo.SEM_CONEXAO.mensagem, motivo(Acesso("http://127.0.0.1:$porta", CHAVE)))
    }

    @Test fun caminhoDoProxyFica() {
        CasaFalsa("/casa").use { c ->
            c.conversa { fala("Oi, tudo bem.") }
            assertTrue(runBlocking { cliente.testar(c.acesso) } is TesteCasa.Ok)
            assertEquals(respondeu("Oi, tudo bem.", true), pedir("oi", acesso = c.acesso))
            assertTrue(c.pedidos.all { it.url.encodedPath.startsWith("/casa/api/") })
        }
    }

    // -- satélite -------------------------------------------------------------

    private fun ouvir(audio: kotlinx.coroutines.flow.Flow<ByteArray>, c: ClienteHomeAssistant = cliente) =
        runBlocking { c.transcrever(casa.acesso, "pt-BR", audio) }

    private fun falha(fazer: () -> Unit): String = try {
        fazer()
        "não falhou"
    } catch (e: FalhaCasa) {
        e.message.orEmpty()
    }

    private val comeca = JSONObject().put("runner_data", JSONObject().put("stt_binary_handler_id", 7))
    private fun texto(t: String) = JSONObject().put("stt_output", JSONObject().put("text", t))

    @Test fun sateliteCompleto() {
        var pedido = 0
        casa.aoOuvir = { ws, id ->
            pedido = id
            Thread.sleep(50) // o áudio já está chegando
            ws.send(evento(id, "run-start", comeca))
        }
        casa.aoReceberAudio = { ws, b -> if (b.size == 1) ws.send(evento(pedido, "stt-end", texto(" liga a luz "))) }
        val som = ByteArray(8_001) { it.toByte() }
        assertEquals("liga a luz", ouvir(flowOf(som, byteArrayOf(1, 2))))

        assertTrue(casa.audio.all { it[0] == 7.toByte() })
        assertEquals(1, casa.audio.last().size)
        val chegou = Buffer().also { b -> casa.audio.forEach { b.write(it.substring(1)) } }.readByteArray()
        assertArrayEquals(som + byteArrayOf(1, 2), chegou)
        val run = casa.comandos.single()
        assertEquals("stt", run.getString("start_stage"))
        assertEquals("stt", run.getString("end_stage"))
        assertEquals(16_000, run.getJSONObject("input").getInt("sample_rate"))
    }

    @Test fun casaPercebeOSilencio() {
        var pedido = 0
        casa.aoOuvir = { ws, id -> pedido = id; ws.send(evento(id, "run-start", comeca)) }
        casa.aoReceberAudio = { ws, b ->
            if (b.size > 1) ws.send(evento(pedido, "stt-vad-end")) else ws.send(evento(pedido, "stt-end", texto("oi")))
        }
        assertEquals("oi", ouvir(flow { emit(ByteArray(10)); awaitCancellation() }))
    }

    @Test fun naoOuviuNadaEErros() {
        fun erro(codigo: String) {
            casa.aoOuvir = { ws, id -> ws.send(evento(id, "error", JSONObject().put("code", codigo))) }
        }
        erro("stt-no-text-recognized")
        assertEquals("", ouvir(flowOf(ByteArray(2))))
        erro("stt-provider-missing")
        assertTrue("não transcreve" in falha { ouvir(flowOf(ByteArray(2))) })
        erro("stt-stream-failed")
        assertTrue("não conseguiu" in falha { ouvir(flowOf(ByteArray(2))) })
        casa.aceitaChave = false
        assertEquals(ErroCasa.Tipo.CHAVE.mensagem, falha { ouvir(flowOf(ByteArray(2))) })
    }

    @Test fun audioNaoCresceSemLimiteETempoAcaba() {
        var lidos = 0
        val sem = flow { while (true) { emit(ByteArray(3_200)); lidos++ } }
        assertEquals(ErroCasa.Tipo.DEMOROU.mensagem, falha { ouvir(sem, ClienteHomeAssistant(filtro, curtos.copy(escuta = 400))) })
        assertTrue("$lidos", lidos <= 102)
    }

    @Test fun cancelarFechaOCanal() = runBlocking {
        var abriu = false
        var parou = false
        val t = launch {
            cliente.transcrever(casa.acesso, "pt-BR", flow { try { abriu = true; awaitCancellation() } finally { parou = true } })
        }
        // Cancelar antes de o microfone abrir não teria o que fechar.
        while (casa.comandos.isEmpty() || !abriu) delay(5)
        t.cancel()
        t.join()
        assertTrue(parou)
    }

    @Test fun vozDaCasa() {
        casa.pipeline.put("tts_engine", "tts.voz").put("tts_language", "pt-BR").put("tts_voice", "ana")
        val som = byteArrayOf(1, 2, 3, -1)
        casa.rotas["/api/tts_get_url"] = {
            responde("""{"url":"http://example.com/api/tts_proxy/x.mp3","path":"/api/tts_proxy/x.mp3"}""")
        }
        casa.rotas["/api/tts_proxy/x.mp3"] = { MockResponse.Builder().body(Buffer().write(som)).build() }
        assertArrayEquals(som, runBlocking { cliente.sintetizar(casa.acesso, "Oi", "pt-BR") })
        val c = JSONObject(casa.pedidos.first { it.method == "POST" }.body!!.utf8())
        assertEquals("tts.voz", c.getString("engine_id"))
        assertEquals("ana", c.getJSONObject("options").getString("voice"))
    }

    @Test fun vozesDaCasaComGeneroEOrigem() = runBlocking {
        casa.pipeline.put("tts_engine", "tts.minha_voz")
        casa.motoresDeVoz = JSONArray(
            """[{"engine_id":"tts.edge_tts","supported_languages":["pt-BR","pt-PT","pt-BR-FranciscaNeural","pt-PT-DuarteNeural"]},
                {"engine_id":"tts.google_ai_tts","supported_languages":["pt-BR"]},
                {"engine_id":"tts.piper","supported_languages":["pt_BR"]},
                {"engine_id":"tts.outra","supported_languages":["en-US"]}]""",
        )
        casa.vozes = mapOf("tts.google_ai_tts" to JSONArray("""[{"voice_id":"puck||a","name":"Puck (Upbeat)"}]"""))
        val v = cliente.vozes(casa.acesso, "pt-BR")
        assertEquals(
            listOf(
                VozDisponivel("casa|", "A do assistente da casa", Genero.DESCONHECIDO, "Minha voz, pela sua casa"),
                VozDisponivel("casa|tts.edge_tts|pt-BR-FranciscaNeural|", "Francisca", Genero.FEMININA, "Microsoft, pela sua casa"),
                VozDisponivel("casa|tts.google_ai_tts|pt-BR|puck||a", "Puck (Upbeat)", Genero.MASCULINA, "Google, pela sua casa"),
                VozDisponivel("casa|tts.piper|pt_BR|", "Voz padrão", Genero.DESCONHECIDO, "Piper, pela sua casa"),
            ),
            v,
        )
        casa.rotas["/api/tts_get_url"] = { responde("""{"path":"/api/tts_proxy/x.mp3"}""") }
        casa.rotas["/api/tts_proxy/x.mp3"] = { MockResponse.Builder().body(Buffer().write(byteArrayOf(1))).build() }
        for (i in 1..2) cliente.sintetizar(casa.acesso, "Oi", "pt-BR", v[i].id)
        val (um, dois) = casa.pedidos.filter { it.method == "POST" }.map { JSONObject(it.body!!.utf8()) }
        assertEquals("tts.edge_tts pt-BR-FranciscaNeural false", "${um["engine_id"]} ${um["language"]} ${um.has("options")}")
        assertEquals("tts.google_ai_tts pt-BR puck||a", "${dois["engine_id"]} ${dois["language"]} ${dois.getJSONObject("options")["voice"]}")
    }

    @Test fun vozComCaminhoEstranhoNaoEBaixada() {
        fun sintetiza() = falha { runBlocking { cliente.sintetizar(casa.acesso, "Oi", "pt-BR") } }
        assertTrue("não tem voz" in sintetiza())
        casa.pipeline.put("tts_engine", "tts.voz")
        val outro = ClienteHomeAssistant(filtro, curtos)
        for (p in listOf("http://example.com/api/tts_proxy/x.mp3", "//example.com/api/tts_proxy/x", "/api/tts_proxy/../states",
            "/api/tts_proxy/..", "/api/tts_proxy/%2e%2e/states", "/api/states", "/api/tts_proxy/x?a=1", "")) {
            casa.rotas["/api/tts_get_url"] = { responde(JSONObject().put("path", p).put("url", p).toString()) }
            assertEquals(p, "A casa não conseguiu gerar a voz.", falha { runBlocking { outro.sintetizar(casa.acesso, "Oi", "pt-BR") } })
        }
        assertTrue(casa.pedidos.none { it.method == "GET" && !it.url.encodedPath.endsWith("/websocket") })
    }

    @Test fun vozGrandeDemais() {
        casa.pipeline.put("tts_engine", "tts.voz")
        casa.rotas["/api/tts_get_url"] = { responde("""{"path":"/api/tts_proxy/x.mp3"}""") }
        casa.rotas["/api/tts_proxy/x.mp3"] = { MockResponse.Builder().body(Buffer().write(ByteArray(5_000_001))).build() }
        assertEquals("A casa não conseguiu gerar a voz.", falha { runBlocking { cliente.sintetizar(casa.acesso, "Oi", "pt-BR") } })
    }

    @Test fun avisoDeEscutaNuncaFalha() = runBlocking {
        casa.rotas["/api/events/assistant_listening"] = { codigo(200) }
        casa.rotas["/api/events/assistant_done"] = { codigo(401) }
        cliente.avisarEscuta(casa.acesso, true, 0)
        cliente.avisarEscuta(casa.acesso, false, 12)
        assertEquals("{}", casa.pedidos[0].body!!.utf8())
        assertEquals(12, JSONObject(casa.pedidos[1].body!!.utf8()).getInt("letras"))
        cliente.avisarEscuta(Acesso("http://example.com", CHAVE), true, 0)
        cliente.avisarEscuta(Acesso("", ""), true, 0)
    }
}
