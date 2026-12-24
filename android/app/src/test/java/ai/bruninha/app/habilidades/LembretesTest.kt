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
}
