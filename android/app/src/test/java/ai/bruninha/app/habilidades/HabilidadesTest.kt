package ai.bruninha.app.habilidades

import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import ai.bruninha.app.seguranca.FiltroTrancas
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

private class CelularFalso : Celular {
    var instalados = listOf("YouTube", "YouTube Music", "WhatsApp", "Câmera", "Portão Fácil", "Smart Lock").map {
        AppInstalado(it, "com.example.${it.filter(Char::isLetterOrDigit).lowercase()}")
    }
    val feito = mutableListOf<String>()
    var deixa = true
    var nivel = 5
    var toca = true

    override fun apps() = instalados
    override fun abrirApp(pacote: String) = deixa.also { feito += pacote }
    override fun abrirSite(url: String) = deixa.also { feito += url }
    override fun abrirAjustes(tela: TelaSistema) = deixa.also { feito += tela.name }
    override fun volume() = Volume(nivel, 10)
    override fun porVolume(passo: Int): Volume {
        if (deixa) nivel = passo
        return volume()
    }
    override fun tocando() = toca
    override suspend fun midia(comando: Midia): Boolean? {
        feito += comando.name
        return if (comando == Midia.PROXIMA) null else deixa
    }
    override suspend fun lanterna(ligar: Boolean) = deixa.also { feito += "lanterna $ligar" }
    override fun bateria() = Bateria(80, true)
}

private class TempoFalso : FonteTempo {
    var pedida = ""
    var erro = false

    override suspend fun prever(cidade: String): Previsao? {
        if (erro) throw IOException()
        pedida = cidade
        // 2027-01-07 é uma quinta-feira.
        val dias = (0L..8L).map { DiaTempo(LocalDate.of(2027, 1, 7).plusDays(it), 2, 30.4, 21.6, if (it == 1L) 80 else 10) }
        return Previsao("Cidade Exemplo", dias, 25.2)
    }
}

class HabilidadesTest {
    private val celular = CelularFalso()
    private val fonteTempo = TempoFalso()
    private var cidade = "Cidade Exemplo"
    private var permitido = true
    private var noticias = listOf(Manchete("Título de exemplo?", "Jornal Exemplo"))

    private val acoes = AcoesCelular(celular) { LocalDateTime.of(2027, 1, 7, 9, 5) }
    private val tempo = Tempo(fonteTempo) { cidade }
    private val jornal = Noticias(object : FonteNoticias {
        override suspend fun manchetes(assunto: String) = noticias
    })
    private val agenda = Agenda(
        object : Calendario {
            override fun permitido() = permitido
            override suspend fun eventos(dia: LocalDate) =
                if (dia.dayOfMonth == 7) listOf(Evento("Dentista", LocalTime.of(14, 30))) else emptyList()
        },
        tempo, { cidade }, { listOf("regar as plantas") }, { LocalDate.of(2027, 1, 7) },
    )

    private val todas = listOf("agenda" to agenda, "noticias" to jornal, "tempo" to tempo, "celular" to acoes)

    private fun pedido(texto: String, conversa: Int = 0) = PedidoLocal(texto, "Bruninha", "pt-BR", true, conversa)

    private fun pedir(texto: String, continua: Boolean = false, conversa: Int = 0): RespostaLocal? = runBlocking {
        todas.firstNotNullOfOrNull { it.second.tentar(pedido(texto, conversa), continua) }
    }

    private fun fala(texto: String, continua: Boolean = false) = pedir(texto, continua)?.fala

    @Test fun casosComuns() {
        val arquivo = generateSequence(File(System.getProperty("user.dir")!!)) { it.parentFile }
            .map { File(it, "src/test/resources/casos/habilidades_casos.json") }.first { it.isFile }
        val casos = JSONObject(arquivo.readText()).getJSONArray("casos")
        for (i in 0 until casos.length()) {
            val frase = casos.getJSONArray(i).getString(0)
            val esperado = casos.getJSONArray(i).let { if (it.isNull(1)) null else it.getString(1) }
            val quem = runBlocking { todas.firstOrNull { it.second.tentar(pedido(frase), false) != null }?.first }
            assertEquals(frase, esperado, quem)
        }
    }

    @Test fun horaDataEBateria() {
        assertEquals("São 9 e 5.", fala("que horas são"))
        assertEquals("Hoje é quinta-feira, 7 de janeiro de 2027.", fala("que dia é hoje"))
        assertEquals("A bateria está em 80%, carregando.", fala("bateria"))
    }

    @Test fun volumeSoConfirmaOQueMudou() {
        assertEquals("Volume do celular em 60%.", fala("aumenta o volume"))
        assertEquals("Volume do celular em 30%.", fala("volume em 30%"))
        assertEquals("Volume do celular em 100%.", fala("volume no máximo"))
        assertEquals("O volume do celular já está em 100%.", fala("aumenta o volume"))
        celular.deixa = false
        assertEquals("Não consegui mudar o volume do celular.", fala("abaixa o volume"))
    }

    @Test fun midiaELanterna() {
        assertEquals("Pedi a próxima música.", fala("próxima música"))
        assertEquals("Lanterna ligada.", fala("liga a lanterna"))
        celular.toca = false
        assertEquals("Não há nada tocando no celular.", fala("pausa a música do celular"))
        assertNull(fala("pausa a música")) // deve ser de uma caixa da casa
        celular.deixa = false
        assertEquals("Não consegui desligar a lanterna.", fala("desliga a lanterna"))
        assertTrue(fala("toca música")!!.startsWith("Não começou a tocar"))
    }

    @Test fun abreAppPeloNomeParecido() {
        assertEquals("Abrindo YouTube.", fala("abre o youtube"))
        assertEquals("Abrindo WhatsApp.", fala("abre o whatsap"))
        assertEquals("Abrindo Câmera.", fala("abre a camera"))
        celular.deixa = false
        assertTrue(fala("abre o youtube")!!.startsWith("O Android não deixou"))
    }

    @Test fun bancoESenhaNuncaAbrem() {
        celular.instalados = listOf(AppInstalado("Nubank", "com.nu.production"), AppInstalado("Conta", "com.itau"), AppInstalado("Contatos", "a.contatos"))
        for (frase in listOf("abre o nubank", "abre a conta", "abre o site nubank.com.br", "abre o site itau.com.br")) {
            assertEquals(frase, Bancos.RECUSA, fala(frase))
        }
        assertEquals(RespostaLocal.DESBLOQUEIE, bloqueado("abre o nubank"))
        assertTrue(celular.feito.isEmpty())
        assertEquals("Abrindo Contatos.", fala("abre os contatos"))
    }

    @Test fun naDuvidaPergunta() {
        celular.instalados = listOf(AppInstalado("Rádio Azul", "a.azul"), AppInstalado("Rádio Verde", "a.verde"))
        val pergunta = pedir("abre o rádio")!!
        assertTrue(pergunta.espera)
        assertEquals("Achei Rádio Azul e Rádio Verde. Qual deles?", pergunta.fala)
        assertEquals("Abrindo Rádio Verde.", fala("o segundo", continua = true))
        pedir("abre o rádio")
        assertEquals("Abrindo Rádio Azul.", fala("azul", continua = true))
        pedir("abre o rádio")
        assertNull(runBlocking { acoes.tentar(pedido("azul", conversa = 1), true) })
    }

    // Só nomes de mentira e o celular falso: nada aqui chega a um acesso de verdade.
    @Test fun nuncaAbreAcesso() {
        for (frase in listOf("abre o portão fácil", "abre o smart lock", "abre a porta", "abre o app da garagem")) {
            assertEquals(frase, FiltroTrancas.RECUSA, runBlocking { acoes.tentar(pedido(frase), false) }?.fala)
        }
        assertNull(fala("abre o fácil"))
        assertTrue(celular.feito.isEmpty())
    }

    @Test fun abreSite() {
        assertEquals("Abrindo o site.", fala("abre o site example ponto com"))
        assertEquals(listOf("https://example.com"), celular.feito)
        assertNull(fala("abre o site homeassistant.local"))
    }

    @Test fun previsao() {
        assertEquals(
            "Em Cidade Exemplo: amanhã deve chover. sol entre nuvens, de 22 a 30 graus, 80% de chance de chuva.",
            fala("vai chover amanhã?"),
        )
        assertTrue(fala("como está o tempo")!!.startsWith("Em Cidade Exemplo: hoje agora 25 graus"))
        val fds = fala("previsão do fim de semana")!!
        assertTrue(fds, "sábado" in fds && "domingo" in fds)
        fonteTempo.erro = true
        assertEquals("Não consegui consultar a previsão do tempo agora.", fala("previsão do tempo"))
    }

    @Test fun semCidadePergunta() {
        cidade = ""
        val pergunta = pedir("vai chover amanhã")!!
        assertEquals(RespostaLocal("De qual cidade?", espera = true), pergunta)
        assertTrue(fala("em Recife", continua = true)!!.startsWith("Em Cidade Exemplo: amanhã"))
        assertEquals("recife", fonteTempo.pedida)
        pedir("previsão do tempo")
        assertNull(runBlocking { tempo.tentar(pedido("liga a luz da sala"), true) })
    }

    @Test fun manchetes() {
        assertEquals("Manchetes do Google Notícias. Título de exemplo, segundo Jornal Exemplo.", fala("notícias"))
        noticias = emptyList()
        assertEquals("Não achei notícias agora.", fala("notícias"))
    }

    @Test fun agendaEResumo() {
        assertEquals("Hoje você tem: Dentista, às 14 e 30.", fala("o que tenho hoje"))
        assertEquals("Amanhã não há nada na agenda.", fala("o que tenho amanhã"))
        val resumo = fala("bom dia Bruninha, meu resumo")!!
        assertTrue(resumo, "Cidade Exemplo" in resumo && "Dentista" in resumo && "regar as plantas" in resumo)
        permitido = false
        assertTrue("permitir a agenda" in fala("minha agenda")!!)
    }

    private fun bloqueado(texto: String, continua: Boolean = false): RespostaLocal? = runBlocking {
        todas.firstNotNullOfOrNull { it.second.tentar(pedido(texto).copy(bloqueado = true), continua) }
    }

    @Test fun bloqueadoNaoMexeNemMostra() {
        permitido = false
        val presos = listOf(
            "abre o youtube", "abre o app sumido", "abre o site example.com", "aumenta o volume", "volume em 30%",
            "qual o volume", "silencia o celular", "próxima música", "pausa a música", "liga a lanterna",
            "abre as configurações", "o que tenho hoje", "bom dia, meu resumo",
        )
        for (frase in presos) assertEquals(frase, RespostaLocal.DESBLOQUEIE, bloqueado(frase))
        assertTrue(celular.feito.isEmpty())
        assertEquals(5, celular.nivel)
        for (frase in listOf("liga a luz", "abre a cortina", "aumenta o volume da TV")) assertNull(frase, bloqueado(frase))
    }

    @Test fun bloqueadoLiberaHoraBateriaTempoENoticias() {
        for (frase in listOf("que horas são", "que dia é hoje", "bateria", "vai chover amanhã?", "notícias")) {
            val resposta = bloqueado(frase)!!
            assertTrue(frase, !resposta.precisaDesbloquear)
        }
    }

    @Test fun bloqueadoNaoPerdeAPergunta() {
        celular.instalados = listOf(AppInstalado("Rádio Azul", "a.azul"), AppInstalado("Rádio Verde", "a.verde"))
        assertEquals(RespostaLocal.DESBLOQUEIE, bloqueado("abre o rádio"))
        pedir("abre o rádio")
        assertEquals(RespostaLocal.DESBLOQUEIE, bloqueado("o segundo", continua = true))
        assertTrue(celular.feito.isEmpty())
        assertEquals("Abrindo Rádio Verde.", fala("o segundo", continua = true))
    }

    @Test fun previsaoSabeODiaEDeixaOComodoParaACasa() {
        assertTrue(fala("vai chover no domingo")!!.startsWith("Em Cidade Exemplo: domingo não deve chover"))
        assertTrue(fala("previsão do tempo para sábado")!!.contains("sábado"))
        assertTrue(fala("vai chover na sexta-feira em Outra")!!.contains("sexta deve chover"))
        assertEquals("outra", fonteTempo.pedida)
        for (t in listOf("qual a temperatura no terraço", "qual a temperatura na academia", "quantos graus no andar de cima")) assertNull(t, fala(t))
        assertTrue(fala("qual a temperatura no Rio de Janeiro")!!.startsWith("Em "))
        val bloqueado = runBlocking { tempo.tentar(pedido("como está o tempo").copy(bloqueado = true), false) }!!.fala
        assertTrue(bloqueado, bloqueado.startsWith("Hoje ") && "Cidade" !in bloqueado)
    }
}
