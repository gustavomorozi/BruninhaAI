package ai.bruninha.app.nucleo

import ai.bruninha.app.base.*
import ai.bruninha.app.seguranca.FiltroTrancas
import ai.bruninha.app.seguranca.PassePortao
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val CASA = "http://homeassistant.local:8123"

@OptIn(ExperimentalCoroutinesApi::class)
class AssistenteTest {
    private val pedidosCasa = mutableListOf<String>()
    private val pedidosIa = mutableListOf<List<Fala>>()
    private val instrucoesIa = mutableListOf<String>()
    private val modelosUsados = mutableListOf<String>()
    private val ditas = mutableListOf<String>()
    private var daCasa: RespostaCasa = RespostaCasa.Respondeu("Luz ligada.", true)
    private var daPortao: RespostaCasa = RespostaCasa.Respondeu("Abrindo o portão esquerdo.", true)
    private val pedidosPortao = mutableListOf<String>()
    private var daFixa: RespostaCasa = RespostaCasa.NaoEntendeu
    private var esperaIa: CompletableDeferred<String>? = null
    private lateinit var escuta: (Escuta) -> Unit

    private val guarda = object : GuardaAjustes {
        override val ajustes = MutableStateFlow(Ajustes(haEndereco = CASA, provedor = "openai", modelo = "m"))
        override fun mudar(como: (Ajustes) -> Ajustes) = ajustes.update(como)
    }
    private val cofre = object : Cofre {
        val dados = mutableMapOf(
            (Segredos.CASA to "http://homeassistant.local:8123") to "chave-falsa",
            (Segredos.ia("openai") to "https://api.openai.com:443") to "chave-falsa",
        )
        override fun guardar(nome: String, destino: String, valor: String) { dados[nome to destino] = valor }
        override fun ler(nome: String, destino: String) = dados[nome to destino]
        override fun apagar(nome: String) { dados.keys.removeAll { it.first == nome } }
        override fun apagarTudo() = dados.clear()
    }
    private val casa = object : Casa {
        override suspend fun testar(acesso: Acesso) = TesteCasa.Falhou("")
        override suspend fun fraseFixa(acesso: Acesso, texto: String, idioma: String) = daFixa.also { pedidosCasa += "fixa:$texto" }
        override suspend fun pedir(acesso: Acesso, texto: String, idioma: String, agente: String) = daCasa.also { pedidosCasa += texto }
        override suspend fun portao(acesso: Acesso, frase: String, idioma: String) = daPortao.also { pedidosPortao += frase }
        override fun esquecerConversa() = Unit
        override suspend fun transcrever(acesso: Acesso, idioma: String, audio: Flow<ByteArray>) = ""
        override suspend fun vozes(acesso: Acesso, idioma: String) = emptyList<VozDisponivel>()
        override suspend fun sintetizar(acesso: Acesso, texto: String, idioma: String, voz: String) = ByteArray(0)
        override suspend fun avisarEscuta(acesso: Acesso, ouvindo: Boolean, letras: Int) = Unit
    }
    private val ia = object : Inteligencia {
        override suspend fun modelos(acesso: AcessoIa) = emptyList<String>()
        override suspend fun conversar(acesso: AcessoIa, instrucoes: String, conversa: List<Fala>): String {
            pedidosIa += conversa
            instrucoesIa += instrucoes
            modelosUsados += acesso.modelo
            if (acesso.modelo in falham) throw FalhaIa("Sem resposta.")
            return esperaIa?.await() ?: "Oi, tudo bem."
        }
    }
    private val ouvido = object : Ouvido {
        override fun disponivel() = true
        override fun ouvir(idioma: String, semInternet: Boolean, ao: (Escuta) -> Unit) { escuta = ao }
        override fun terminar() = Unit
        override fun cancelar() = Unit
    }
    private val vozes = mutableListOf<String>()
    private val voz = object : Voz {
        override suspend fun vozes(idioma: String) = emptyList<VozDisponivel>()
        override suspend fun falar(texto: String, idioma: String, voz: String, velocidade: Float) = true.also { ditas += texto; vozes += voz }
        override fun calar() = Unit
        override fun fechar() = Unit
    }

    private fun caso(corpo: suspend TestScope.(Assistente) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        corpo(Assistente(this, guarda, cofre, FiltroTrancas(), casa, ia, ouvido, voz, fundo = UnconfinedTestDispatcher(testScheduler)))
    }

    private val Assistente.ultima get() = estado.value.mensagens.last()

    private val falham = mutableSetOf<String>()
    private var travado = false
    private var naTela = true
    private var relogio = 0L

    /** Entende só "lembrete" e pergunta quando. */
    private val lembrete = object : Habilidade {
        val vistos = mutableListOf<String>()
        override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
            vistos += pedido.texto
            return when {
                pedido.bloqueado && pedido.texto == "lembrete" -> RespostaLocal.DESBLOQUEIE
                continua && pedido.texto == "às seis" -> RespostaLocal("Combinado, às seis.")
                pedido.texto == "lembrete" -> RespostaLocal("Para quando?", espera = true)
                else -> null
            }
        }
        override fun fatos() = listOf("mora em Recife")
    }

    private fun comHabilidade(corpo: suspend TestScope.(Assistente) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        corpo(
            Assistente(
                this, guarda, cofre, FiltroTrancas(), casa, ia, ouvido, voz, listOf(lembrete), { travado }, { naTela },
                UnconfinedTestDispatcher(testScheduler), { relogio },
            ),
        )
    }

    @Test fun habilidadeRespondeEContinua() = comHabilidade { a ->
        a.enviar("lembrete")
        assertEquals("Para quando?", a.ultima.texto)
        a.enviar("às seis")
        assertEquals("Combinado, às seis.", a.ultima.texto)
        assertTrue(pedidosCasa.isEmpty() && pedidosIa.isEmpty())
        a.enviar("quem descobriu o Brasil?")
        assertEquals(Origem.IA, a.ultima.origem)
        assertTrue("mora em Recife" in instrucoesIa.last())
    }

    @Test fun bloqueadoAtendeACasaMasNaoMexeNoCelular() = comHabilidade { a ->
        a.enviar("quem descobriu o Brasil?")
        travado = true
        a.enviar("liga a luz")
        assertEquals(Origem.CASA, a.ultima.origem)
        a.enviar("lembrete")
        assertEquals(RespostaLocal.DESBLOQUEIE.fala, a.ultima.texto)
        assertEquals("lembrete", a.estado.value.aguardaDesbloqueio)
        a.enviar("abre o portão")
        assertEquals(FiltroTrancas.RECUSA, a.ultima.texto)
        assertEquals(null, a.estado.value.aguardaDesbloqueio)
        a.enviar("o que eu perguntei antes?")
        assertEquals(1, pedidosIa.last().size) // nada da conversa de antes
        assertFalse("mora em Recife" in instrucoesIa.last())
        travado = false
        a.enviar("lembrete")
        assertEquals("Para quando?", a.ultima.texto)
    }

    @Test fun pedidoPresoValeUmaVezEPorPoucoTempo() = comHabilidade { a ->
        travado = true
        a.enviar("lembrete")
        travado = false
        assertTrue(a.desbloqueou())
        assertEquals("Para quando?", a.ultima.texto)
        assertFalse(a.desbloqueou())
        travado = true
        a.enviar("lembrete")
        relogio += 61_000
        assertFalse(a.desbloqueou())
        a.enviar("lembrete")
        a.parar()
        assertFalse(a.desbloqueou())
        a.enviar("lembrete")
        a.enviar("liga a luz") // o novo pedido toma o lugar do antigo
        assertFalse(a.desbloqueou())
    }

    @Test fun respostaDeAntesDoBloqueioNaoApareceNemEFalada() = comHabilidade { a ->
        esperaIa = CompletableDeferred()
        a.enviar("quem descobriu o Brasil?")
        travado = true
        ditas.clear()
        esperaIa!!.complete("Resposta particular.")
        assertEquals("Resposta particular.", a.ultima.texto)
        assertFalse(a.ultima.bloqueada)
        assertTrue(ditas.isEmpty())
        esperaIa = null
        a.enviar("quanto é dois mais dois?")
        assertTrue(a.ultima.bloqueada)
        assertEquals(1, ditas.size)
    }

    @Test fun conversaSeguidaTemFim() = comHabilidade { a ->
        a.tocarMicrofone()
        repeat(6) { escuta(Escuta.Final("quem descobriu o Brasil?")) }
        assertEquals(Fase.ESPERA, a.estado.value.fase)
        naTela = false
        a.chamar("quem descobriu o Brasil?")
        assertEquals(Fase.ESPERA, a.estado.value.fase)
    }

    @Test fun quemComecouAFalarNaoECortado() = comHabilidade { a ->
        a.chamar("quem descobriu o Brasil?")
        escuta(Escuta.Comecou)
        testScheduler.advanceTimeBy(20_000)
        assertEquals(Fase.OUVINDO, a.estado.value.fase)
        a.parar()
    }

    @Test fun trancaPartidaEmDuasFalasNaoSai() = caso { a ->
        daCasa = RespostaCasa.Respondeu("Abrir o quê?", true)
        a.enviar("abre o")
        val antes = pedidosCasa.size
        a.enviar("o da esquerda")
        assertEquals(FiltroTrancas.RECUSA, a.ultima.texto)
        assertEquals(antes, pedidosCasa.size)
    }

    @Test fun perguntaDaCasaSobreLuzContinuaValendo() = caso { a ->
        daCasa = RespostaCasa.Respondeu("Qual luz?", true)
        a.enviar("liga a luz")
        a.enviar("a da direita")
        assertEquals("a da direita", pedidosCasa.last())
    }

    @Test fun bloqueadoComAOpcaoDesligadaNaoAtendeNada() = comHabilidade { a ->
        guarda.mudar { it.copy(casaBloqueada = false) }
        travado = true
        a.enviar("liga a luz")
        a.enviar("quem descobriu o Brasil?")
        assertEquals(RespostaLocal.DESBLOQUEIE.fala, a.ultima.texto)
        assertTrue(pedidosCasa.isEmpty() && pedidosIa.isEmpty())
    }

    @Test fun trancaNuncaChegaAHabilidade() = comHabilidade { a ->
        a.enviar("lembrete")
        a.enviar("abre o portão")
        assertEquals(FiltroTrancas.RECUSA, a.ultima.texto)
        assertEquals(listOf("lembrete"), lembrete.vistos)
    }

    @Test fun provedorReservaSoQuandoOPrincipalFalha() = caso { a ->
        guarda.mudar { it.copy(reserva = "openai", reservaModelo = "outro") }
        a.enviar("quem descobriu o Brasil?")
        falham += "m"
        a.enviar("e quando foi?")
        assertEquals(listOf("m", "m", "outro"), modelosUsados)
        assertEquals(Origem.IA, a.ultima.origem)
        falham += "outro"
        a.enviar("e onde foi?")
        assertEquals(Origem.APP, a.ultima.origem)
    }

    @Test fun depoisDeFalarOuveDeNovoSoSeFoiPorVoz() = caso { a ->
        a.enviar("quem descobriu o Brasil?")
        assertEquals(Fase.ESPERA, a.estado.value.fase)
        a.tocarMicrofone()
        escuta(Escuta.Final("e quando foi?"))
        assertEquals(Fase.OUVINDO, a.estado.value.fase)
        escuta(Escuta.Final("")) // o Android desistiu antes do prazo: abre de novo
        assertEquals(Fase.OUVINDO, a.estado.value.fase)
        testScheduler.advanceTimeBy(13_000)
        assertEquals(Fase.ESPERA, a.estado.value.fase)
        assertEquals(null, a.estado.value.aviso)
    }

    @Test fun silencioDepoisDaRespostaParaDeOuvir() = caso { a ->
        a.chamar("quem descobriu o Brasil?")
        assertEquals(Fase.OUVINDO, a.estado.value.fase)
        testScheduler.advanceTimeBy(9_000)
        assertEquals(Fase.ESPERA, a.estado.value.fase)
    }

    @Test fun chegaCalaSemResponder() = caso { a ->
        a.chamar("quem descobriu o Brasil?")
        val antes = a.estado.value.mensagens.size
        escuta(Escuta.Final("chega"))
        assertEquals(Fase.ESPERA, a.estado.value.fase)
        a.chamar("para")
        assertEquals(antes, a.estado.value.mensagens.size)
    }

    @Test fun ordemPelaMetadeEsperaOResto() = caso { a ->
        a.tocarMicrofone()
        escuta(Escuta.Final("liga a"))
        assertTrue(pedidosCasa.isEmpty())
        assertEquals(Fase.OUVINDO, a.estado.value.fase)
        escuta(Escuta.Final("luz da sala"))
        assertEquals(listOf("liga a luz da sala"), pedidosCasa)
        a.parar()
        a.chamar("liga")
        testScheduler.advanceTimeBy(6_000)
        assertEquals("liga", pedidosCasa.last())
        a.parar()
    }

    @Test fun trancaEmDuasMetadesNaoSai() = caso { a ->
        a.chamar("abre o")
        escuta(Escuta.Final("portão"))
        assertTrue(pedidosCasa.isEmpty() && pedidosIa.isEmpty())
        a.parar()
    }

    @Test fun chamadaSoPeloNomeContaOTempo() = caso { a ->
        a.chamar(null)
        assertEquals(Conversa.CHAMADA_S, a.estado.value.resta)
        assertEquals(Conversa.CHAMADA_S, a.estado.value.prazo)
        testScheduler.advanceTimeBy(3_100)
        assertEquals(Conversa.CHAMADA_S - 3, a.estado.value.resta)
        escuta(Escuta.Final("")) // o Android desistiu antes: abre de novo, sem reiniciar a conta
        assertEquals(Fase.OUVINDO, a.estado.value.fase)
        testScheduler.advanceTimeBy(6_000)
        assertEquals(Fase.ESPERA, a.estado.value.fase)
        assertEquals(0, a.estado.value.resta)
    }

    @Test fun portaoSoComAOpcaoEAFraseInteira() = comHabilidade { a ->
        val frase = "abrir o portão esquerdo abacaxi"
        a.enviar(frase)
        assertEquals(FiltroTrancas.RECUSA, a.ultima.texto)
        guarda.mudar { it.copy(portaoComSenha = true, conversaPelaCasa = true) }
        a.enviar("abre o portão")
        assertEquals(PassePortao.COMO, a.ultima.texto)
        a.enviar("esquerdo abacaxi") // a frase partida não se completa, e a palavra não vai a ninguém
        assertEquals(PassePortao.INTEIRA, a.ultima.texto)
        assertTrue(a.estado.value.mensagens.none { it.texto == "esquerdo abacaxi" })
        assertTrue(pedidosCasa.isEmpty() && pedidosIa.isEmpty())
        a.enviar("destranca o cadeado")
        assertEquals(FiltroTrancas.RECUSA, a.ultima.texto)
        travado = true
        a.enviar(frase)
        assertEquals(PassePortao.DESBLOQUEIE, a.ultima.texto)
        assertTrue(pedidosPortao.isEmpty())
        travado = false
        a.enviar("Bruninha, $frase")
        assertEquals("Abrindo o portão esquerdo.", a.ultima.texto)
        assertEquals(1, pedidosPortao.size)
        assertTrue(pedidosIa.isEmpty() && pedidosCasa.none { "portão" in it })
    }

    @Test fun palavraChaveNaoApareceNemSeRepete() = caso { a ->
        guarda.mudar { it.copy(portaoComSenha = true) }
        val frase = "abrir o portão esquerdo abacaxi"
        a.tocarMicrofone()
        escuta(Escuta.Parcial(frase))
        assertEquals(PassePortao.RESUMO, a.estado.value.parcial)
        daPortao = RespostaCasa.Respondeu("Abacaxi confere.", true)
        escuta(Escuta.Final(frase))
        a.parar()
        assertTrue(a.estado.value.mensagens.none { "abacaxi" in it.texto.lowercase() })
        daPortao = RespostaCasa.SemConfirmacao
        a.enviar(frase)
        assertEquals(PassePortao.SEM_CERTEZA, a.ultima.texto)
        assertEquals(2, pedidosPortao.size) // na dúvida, não manda de novo
        daPortao = RespostaCasa.NaoEntendeu
        repeat(5) { a.enviar(frase) }
        a.enviar(frase)
        assertEquals(PassePortao.PRESO, a.ultima.texto)
        assertEquals(7, pedidosPortao.size)
        assertTrue(pedidosIa.isEmpty())
    }

    @Test fun comandoCumpridoFechaEPerguntaNao() = comHabilidade { a ->
        a.enviar("liga a luz", porVoz = true)
        assertTrue(a.estado.value.cumprido)
        assertEquals(Fase.ESPERA, a.estado.value.fase)
        testScheduler.advanceTimeBy(2 * Conversa.CUMPRIDO_MS + 1)
        assertFalse(a.estado.value.cumprido) // a tela aberta depois não se fecha sozinha
        for (r in listOf(
            RespostaCasa.Respondeu("Qual luz?", true), RespostaCasa.Respondeu("Pronto, liguei.", false),
            RespostaCasa.SemConfirmacao, RespostaCasa.NaoConectou,
        )) {
            daCasa = r
            a.enviar("liga a luz")
            assertFalse("$r", a.estado.value.cumprido)
        }
        a.enviar("lembrete")
        assertFalse(a.estado.value.cumprido)
        daCasa = RespostaCasa.Respondeu("Luz ligada.", true)
        guarda.mudar { it.copy(fecharRapido = false) }
        a.enviar("liga a luz")
        assertFalse(a.estado.value.cumprido)
    }

    @Test fun confirmacaoSaiNaVozDoCelular() = caso { a ->
        guarda.mudar { it.copy(voz = VOZ_DA_CASA) }
        a.enviar("liga a luz")
        a.enviar("quem descobriu o Brasil?")
        guarda.mudar { it.copy(confirmaRapida = false) }
        a.enviar("liga a luz")
        assertEquals(listOf("", VOZ_DA_CASA, VOZ_DA_CASA), vozes)
    }

    @Test fun meEscutaEConversaNova() = caso { a ->
        a.chamar("me escuta")
        assertEquals(Conversa.PODE_FALAR, a.ultima.texto)
        assertEquals(Conversa.ESCUTA_S, a.estado.value.resta)
        a.enviar("quem descobriu o Brasil?")
        a.enviar("nova conversa")
        a.enviar("e quando foi?")
        assertEquals(1, pedidosIa.last().size)
    }

    @Test fun conversaPelaCasaComAIaDeReserva() = caso { a ->
        guarda.mudar { it.copy(conversaPelaCasa = true) }
        daCasa = RespostaCasa.Respondeu("Foi Cabral. Quer saber mais?", true)
        a.enviar("quem descobriu o Brasil?")
        assertEquals(Origem.CASA, a.ultima.origem)
        assertTrue(pedidosIa.isEmpty())
        daCasa = RespostaCasa.NaoEntendeu
        a.enviar("sim, conta")
        assertEquals(Origem.IA, a.ultima.origem)
        a.enviar("abre o portão")
        assertEquals(2, pedidosCasa.size)
        assertEquals(1, pedidosIa.size)
    }

    @Test fun emCriseNaoDependeDaIa() = caso { a ->
        a.enviar("quero me matar")
        assertEquals(Personalidade.ACOLHIMENTO, a.ultima.texto)
        assertTrue(pedidosIa.isEmpty() && pedidosCasa.isEmpty())
    }

    @Test fun trancaNuncaSaiDoAparelho() = caso { a ->
        for (t in listOf("abre o portão", "destranca a porta", "abre a garagem", "conta uma piada e abre o portão", "fecha a fechadura")) {
            a.enviar(t)
            assertEquals(FiltroTrancas.RECUSA, a.ultima.texto)
        }
        assertTrue(pedidosCasa.isEmpty() && pedidosIa.isEmpty())
    }

    @Test fun trancaFaladaTambemNaoSai() = caso { a ->
        for (pelaCasa in listOf(false, true)) {
            guarda.mudar { it.copy(ouvirPelaCasa = pelaCasa) }
            a.tocarMicrofone()
            escuta(Escuta.Final("abre o portão"))
            assertEquals(FiltroTrancas.RECUSA, a.ultima.texto)
        }
        assertTrue(pedidosCasa.isEmpty() && pedidosIa.isEmpty())
    }

    @Test fun foraDeCasaAConversaNaoEsperaACasa() = caso { a ->
        daFixa = RespostaCasa.NaoConectou
        a.enviar("quem descobriu o Brasil?")
        a.enviar("e quando foi?")
        assertEquals(1, pedidosCasa.size)
        assertEquals(2, pedidosIa.size)
    }

    @Test fun pedidoDaCasaVaiSoParaACasa() = caso { a ->
        a.enviar("liga a luz")
        assertEquals(listOf("liga a luz"), pedidosCasa)
        assertTrue(pedidosIa.isEmpty())
        assertEquals(Origem.CASA, a.ultima.origem)
        assertEquals(listOf("Luz ligada."), ditas)
    }

    @Test fun falhaDaCasaEDitaENaoViraConversa() = caso { a ->
        for (r in listOf(RespostaCasa.NaoConectou, RespostaCasa.NaoEntendeu, RespostaCasa.ChaveRecusada)) {
            daCasa = r
            a.enviar("liga a luz")
            assertTrue(a.ultima.texto, "nada foi feito" in a.ultima.texto)
        }
        daCasa = RespostaCasa.SemConfirmacao
        a.enviar("liga a luz")
        assertTrue("não confirmou" in a.ultima.texto)
        daCasa = RespostaCasa.Respondeu("Pronto, liguei.", false)
        a.enviar("liga a luz")
        assertTrue("não confirmou" in a.ultima.texto)
        assertTrue(pedidosIa.isEmpty())
    }

    @Test fun semCasaConfiguradaNaoInventa() = caso { a ->
        guarda.mudar { it.copy(haEndereco = "") }
        a.enviar("liga a luz")
        assertEquals(Assistente.SEM_CASA, a.ultima.texto)
        assertTrue(pedidosIa.isEmpty())
    }

    @Test fun enderecoTrocadoNaoLevaAChave() = caso { a ->
        guarda.mudar { it.copy(haEndereco = "https://outra.example.com") }
        a.enviar("liga a luz")
        assertEquals(Assistente.SEM_CASA, a.ultima.texto)
        assertTrue(pedidosCasa.isEmpty())
    }

    @Test fun conversaVaiParaAIaComMemoria() = caso { a ->
        a.enviar("quem descobriu o Brasil?")
        a.enviar("e quando foi?")
        assertEquals(1, pedidosIa[0].size)
        assertEquals(3, pedidosIa[1].size)
        assertEquals(Origem.IA, a.ultima.origem)
    }

    @Test fun fraseDaPessoaNaCasaVemAntesDaIa() = caso { a ->
        daFixa = RespostaCasa.Respondeu("Bom filme!", true)
        a.enviar("hora do filme")
        assertEquals("Bom filme!", a.ultima.texto)
        assertTrue(pedidosIa.isEmpty())
    }

    @Test fun respostaAPerguntaDaCasaVoltaParaACasa() = caso { a ->
        daCasa = RespostaCasa.Respondeu("Qual luz?", true)
        a.enviar("liga a luz")
        a.enviar("a da sala")
        assertEquals(listOf("liga a luz", "a da sala"), pedidosCasa)
    }

    @Test fun pararDescartaAResposta() = caso { a ->
        esperaIa = CompletableDeferred()
        a.enviar("quem descobriu o Brasil?")
        assertEquals(Fase.PENSANDO, a.estado.value.fase)
        a.parar()
        esperaIa!!.complete("tarde demais")
        assertEquals(Fase.ESPERA, a.estado.value.fase)
        assertEquals(listOf("quem descobriu o Brasil?", Assistente.PAREI), a.estado.value.mensagens.map { it.texto })
        assertTrue(ditas.isEmpty())
    }

    @Test fun vozMostraParcialEEnvia() = caso { a ->
        guarda.mudar { it.copy(seguirS = 0) }
        a.tocarMicrofone()
        escuta(Escuta.Parcial("liga a"))
        assertEquals("liga a", a.estado.value.parcial)
        escuta(Escuta.Final("liga a luz"))
        assertEquals(listOf("liga a luz"), pedidosCasa)
        a.tocarMicrofone()
        escuta(Escuta.Final(""))
        testScheduler.advanceTimeBy(9_000)
        assertFalse(a.estado.value.aviso.isNullOrBlank())
        assertEquals(1, pedidosCasa.size)
    }
}
