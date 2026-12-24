package ai.bruninha.app.habilidades

import ai.bruninha.app.base.RespostaLocal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class LembretesTest {
    private val json = casos()
    private var agora = LocalDateTime.parse(json.getString("agora"))
    private val agenda = AgendaFalsa()
    private val l = Lembretes(agenda, agenda) { agora }

    @Test
    fun criaOsCasosComuns() {
        val lista = json.getJSONArray("criar")
        for (i in 0 until lista.length()) {
            val c = lista.getJSONObject(i)
            val frase = c.getString("frase")
            agenda.lista.clear()
            l.dizer(frase)
            assertEquals(frase, c.getString("texto"), agenda.lista.single().texto)
            assertEquals(frase, LocalDateTime.parse(c.getString("quando")), agenda.lista.single().quando)
        }
    }

    @Test
    fun naoPegaOQueNaoEDele() {
        val lista = json.getJSONArray("ignorar")
        for (i in 0 until lista.length()) assertNull(lista.getString(i), l.dizer(lista.getString(i)))
        assertTrue(agenda.lista.isEmpty())
    }

    @Test
    fun perguntaOQueFalta() {
        val quando = l.dizer("me lembra de regar as plantas")!!
        assertEquals("Para quando?", quando.fala)
        assertTrue(quando.espera)
        assertTrue(l.dizer("às 6", continua = true)!!.fala.startsWith("Combinado, vou te lembrar de regar as plantas hoje às 18:00"))

        l.dizer("me lembra de ir à feira")
        assertTrue(l.dizer("no sábado às 9", continua = true)!!.fala.startsWith("Combinado"))

        assertEquals("Lembrar do quê?", l.dizer("me lembra amanhã")!!.fala)
        assertEquals("Para quando?", l.dizer("de pagar a conta", continua = true)!!.fala)
        l.dizer("9", continua = true)
        assertEquals(agora.plusDays(1).withHour(9), agenda.lista.last().quando)
    }

    @Test
    fun perguntaValeSoNaMesmaConversaEPorDoisMinutos() {
        l.dizer("me lembra de regar as plantas")
        assertNull(l.dizer("às 6", continua = true, conversa = 2))
        l.dizer("me lembra de regar as plantas")
        agora = agora.plusMinutes(3)
        assertNull(l.dizer("às 6", continua = true))
        assertTrue(agenda.lista.isEmpty())
    }

    @Test
    fun soPrometeDepoisQueAAgendaConfirma() {
        agenda.resposta = Agendado.FALHOU
        assertFalse(l.dizer("me lembra às 6 de ligar")!!.fala.contains("vou te lembrar"))
        assertTrue(agenda.lista.isEmpty())
        agenda.resposta = Agendado.SEM_AVISO
        assertFalse(l.dizer("me lembra às 6 de ligar")!!.fala.contains("vou te lembrar"))
        agenda.resposta = Agendado.PODE_ATRASAR
        assertTrue(l.dizer("me lembra às 6 de ligar")!!.fala.contains("pode atrasar"))
    }

    @Test
    fun listaEApaga() {
        l.dizer("me lembra às 6 de ligar para a mamãe")
        l.dizer("me lembra às 7 de comprar pão")
        assertTrue(l.dizer("quais são meus lembretes")!!.fala.startsWith("Você tem 2"))
        assertEquals("Apaguei.", l.dizer("apaga o lembrete de comprar pão")!!.fala)
        assertEquals("ligar para a mamãe", agenda.lista.single().texto)
        assertTrue(l.dizer("apaga todos os lembretes")!!.espera)
        assertNull(l.dizer("que horas são", continua = true))
        assertEquals(1, agenda.lista.size)
        l.dizer("apaga todos os lembretes")
        l.dizer("sim", continua = true)
        assertTrue(agenda.lista.isEmpty())
    }

    @Test
    fun telaBloqueadaNaoMexeEmNada() {
        l.dizer("me lembra às 6 de ligar")
        val antes = agenda.todos()
        for (frase in listOf("me lembra às 7 de comprar pão", "quais são meus lembretes", "apaga todos os lembretes", "timer de 5 minutos")) {
            assertEquals(frase, RespostaLocal.DESBLOQUEIE, l.dizer(frase, bloqueado = true))
        }
        assertNull(l.dizer("que horas são", bloqueado = true))
        assertNull(l.dizer("desliga o alarme", bloqueado = true))
        assertEquals(antes, agenda.todos())
        l.dizer("me lembra de regar as plantas")
        assertEquals(RespostaLocal.DESBLOQUEIE, l.dizer("às 6", continua = true, bloqueado = true))
        assertEquals(antes, agenda.todos())
        l.dizer("às 6", continua = true)
        assertEquals(2, agenda.lista.size)
    }

    @Test
    fun temporizadorERepeticao() {
        assertEquals("De quanto tempo?", l.dizer("coloca um timer")!!.fala)
        assertEquals("Timer de 5 minutos iniciado.", l.dizer("5 minutos", continua = true)!!.fala)
        l.dizer("me lembra todo dia às 7 de tomar água")
        assertEquals(Repeticao.DIARIA, agenda.lista.last().repete)
        assertEquals(agora.plusDays(1).withHour(7), agenda.lista.last().quando)
        assertEquals(agora.plusDays(2), proximaVez(agora, Repeticao.DIARIA, agora.plusDays(1)))
    }

    @Test
    fun despertadorEDeManha() {
        val quando = LocalDateTime.of(2026, 3, 10, 22, 0)
        fun hora(t: String) = QuandoFalado.ler(t, quando, acordar = true).quando
        assertEquals(LocalDateTime.of(2026, 3, 11, 6, 0), hora("amanhã às 6"))
        assertEquals(LocalDateTime.of(2026, 3, 11, 5, 30), hora("todo dia às 5 e meia"))
        assertEquals(LocalDateTime.of(2026, 3, 11, 18, 0), hora("amanhã às 6 da tarde"))
        val avisos = AgendaFalsa()
        val l = Lembretes(avisos, avisos) { quando }
        assertEquals("Para que horas?", l.dizer("me acorda amanhã")!!.fala)
        l.dizer("às 6", continua = true)
        assertEquals(6, avisos.lista.single().quando.hour)
    }

    @Test
    fun pedidoDaCasaNaoViraAlarmeNemTimer() {
        val avisos = AgendaFalsa()
        val l = Lembretes(avisos, avisos) { LocalDateTime.of(2026, 3, 10, 14, 0) }
        l.dizer("timer de 5 minutos")
        for (t in listOf(
            "liga o alarme", "liga o alarme às 22h", "liga a luz com timer de 10 minutos", "põe o ar no timer de 2 horas",
            "desliga a luz com timer de 10 minutos",
        )) assertNull(t, l.dizer(t))
        assertEquals(1, avisos.lista.size)
        for (t in listOf("cria um timer de 3 minutos", "coloca aí um timer de 4 minutos", "set a 6 minute timer", "quero um timer de 7 minutos")) l.dizer(t)
        assertEquals(5, avisos.lista.size)
    }

    @Test
    fun perguntaAbertaNaoEngoleAOrdemDaCasa() {
        val avisos = AgendaFalsa()
        val l = Lembretes(avisos, avisos) { LocalDateTime.of(2026, 3, 10, 14, 0) }
        for (t in listOf("apaga a luz", "apaga a luz às seis")) {
            assertEquals("Para quando?", l.dizer("me lembra de tomar água")!!.fala)
            assertNull(t, l.dizer(t, continua = true))
        }
        assertTrue(avisos.lista.isEmpty())
        for (h in 5..8) l.dizer("me lembra às $h de tomar água")
        assertTrue(l.dizer("apaga o lembrete da água")!!.espera)
        assertNull(l.dizer("apaga a luz do quarto", continua = true))
        assertEquals(4, avisos.lista.size)
        assertTrue(l.dizer("apaga o lembrete da água")!!.espera)
        l.dizer("o segundo", continua = true)
        assertEquals(listOf(17, 19, 20), avisos.lista.map { it.quando.hour })
    }

    @Test
    fun doisDiasOuDoisHorariosNaoSomemCalados() {
        val quando = LocalDateTime.of(2026, 3, 10, 14, 0)
        for (t in listOf("toda segunda e quarta às 8", "toda segunda, quarta e sexta às 8", "às 8 toda terça e quinta", "todo dia às 8 e às 20")) {
            assertTrue(t, QuandoFalado.ler(t, quando).semSuporte)
        }
        val l = QuandoFalado.ler("às 3 que a reunião é às 4", quando)
        assertEquals(15, l.quando!!.hour)
        assertEquals(8 to 20, QuandoFalado.ler("amanhã às 8 e 20", quando).let { it.hora to it.minuto })
    }
}
