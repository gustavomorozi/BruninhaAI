package ai.bruninha.app.habilidades

import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaCasa
import ai.bruninha.app.base.RespostaLocal
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptsTest {
    private val casos = JSONObject(
        generateSequence(File(System.getProperty("user.dir")!!).absoluteFile) { it.parentFile }
            .map { File(it, "src/test/resources/casos/scripts_casos.json") }.first { it.isFile }.readText(),
    )

    private fun JSONArray.textos() = List(length()) { getString(it) }

    private class Memoria(var lista: List<Script> = emptyList()) : GuardaDeScripts {
        override fun ler() = lista
        override fun gravar(lista: List<Script>): Boolean {
            this.lista = lista
            return true
        }
    }

    /** Casa simulada: só anota o que chegou. */
    private class CasaDeMentira(var resposta: (String) -> RespostaCasa = { RespostaCasa.Respondeu("Feito.", true) }) {
        val pedidos = mutableListOf<String>()
        val esperas = mutableListOf<Long>()
    }

    private var relogio = 0L
    private val memoria = Memoria()
    private val casa = CasaDeMentira()
    private val scripts = Scripts(
        memoria,
        { casa.pedidos.add(it); casa.resposta(it) },
        { relogio },
        { casa.esperas.add(it) },
    )

    private fun dizer(texto: String, continua: Boolean = true, conversa: Int = 1) =
        runBlocking { scripts.tentar(PedidoLocal(texto, "Bruninha", "pt-BR", true, conversa), continua) }

    @Test
    fun casosComuns() {
        val separar = casos.getJSONArray("separar")
        for (i in 0 until separar.length()) {
            val c = separar.getJSONObject(i)
            val s = RegrasScripts.separar(c.getString("fala"), "Bruninha")
            assertEquals(c.getString("fala"), c.getJSONArray("passos").textos(), s.passos)
        }
        casos.getJSONArray("falas_recusadas").textos().forEach {
            assertNotNull(it, RegrasScripts.separar(it, "Bruninha").recusa)
        }
        casos.getJSONArray("passos_recusados").textos().forEach { assertNotNull(it, RegrasScripts.motivo(it, "Bruninha")) }
        for ((chave, recusa) in listOf("listas_recusadas" to true, "listas_aceitas" to false)) {
            val listas = casos.getJSONArray(chave)
            for (i in 0 until listas.length()) {
                val l = listas.getJSONArray(i).textos()
                assertEquals(l.toString(), recusa, RegrasScripts.motivoDaLista(l, "Bruninha") != null)
            }
        }
        casos.getJSONArray("nomes_bons").textos().forEach {
            assertNull(it, RegrasScripts.motivoDoNome(RegrasScripts.limparNome(it), "Bruninha"))
        }
        casos.getJSONArray("nomes_ruins").textos().forEach {
            assertNotNull(it, RegrasScripts.motivoDoNome(RegrasScripts.limparNome(it), "Bruninha"))
        }
    }

    @Test
    fun montaPorVozConfirmaERoda() {
        assertTrue(dizer("criar script temporário", continua = false)!!.espera)
        dizer("liga a luz")
        dizer("espera 5 segundos")
        dizer("liga a tv")
        dizer("tira o último")
        dizer("apaga a fita")
        dizer("pronto")
        dizer("cinema")
        assertTrue(memoria.lista.isEmpty())
        dizer("sim")
        assertEquals(listOf(Script("Cinema", listOf("liga a luz", "espera 5 segundos", "apaga a fita"))), memoria.lista)
        assertTrue(casa.pedidos.isEmpty())
        dizer("roda o script cinema", continua = false)
        assertEquals(listOf("liga a luz", "apaga a fita"), casa.pedidos)
        assertEquals(listOf(5000L), casa.esperas)
    }

    @Test
    fun paraNoPrimeiroNaoConfirmado() {
        memoria.lista = listOf(Script("Cinema", listOf("liga a luz", "liga a tv", "apaga a fita")))
        casa.resposta = { if (it == "liga a tv") RespostaCasa.SemConfirmacao else RespostaCasa.Respondeu("Feito.", true) }
        val fala = dizer("roda o script cinema", continua = false)!!.fala
        assertEquals(listOf("liga a luz", "liga a tv"), casa.pedidos)
        assertTrue(fala, fala.contains("passo 2") && fala.contains("seguintes não foram feitos"))
    }

    @Test
    fun scriptGuardadoProibidoNemComeca() {
        memoria.lista = listOf(Script("Velho", listOf("liga a luz", "desliga o alarme")))
        dizer("roda o script velho", continua = false)
        assertTrue(casa.pedidos.isEmpty())
    }

    @Test
    fun cancelarInterrompe() {
        memoria.lista = listOf(Script("Cinema", listOf("liga a luz", "liga a tv")))
        casa.resposta = { throw CancellationException() }
        val parou = runCatching { runBlocking { scripts.rodar("cinema", "Bruninha") } }.exceptionOrNull()
        assertTrue(parou is CancellationException)
        assertEquals(1, casa.pedidos.size)
    }

    @Test
    fun apagaSoComSimNaMesmaConversaENoPrazo() {
        memoria.lista = listOf(Script("Cinema", listOf("liga a luz")))
        dizer("apaga o script cinema", continua = false)
        assertNull(dizer("sim", conversa = 2))
        dizer("apaga o script cinema", continua = false)
        relogio += 200_000
        assertNull(dizer("sim"))
        assertEquals(1, memoria.lista.size)
        dizer("apaga o script cinema", continua = false)
        dizer("sim")
        assertTrue(memoria.lista.isEmpty())
    }

    @Test
    fun bloqueadoSoRoda() = runBlocking {
        for (t in listOf("quais são meus scripts", "cria um script temporário", "apaga o script cinema")) {
            val r = scripts.tentar(PedidoLocal(t, "Bruninha", "pt-BR", false, 1, true), false)
            assertEquals(t, RespostaLocal.DESBLOQUEIE, r)
        }
    }

    @Test
    fun limites() {
        assertNotNull(scripts.salvar("cinema", List(11) { "liga a luz" }, "Bruninha"))
        memoria.lista = List(50) { Script("Lista $it", listOf("liga a luz")) }
        assertNotNull(scripts.salvar("cinema", listOf("liga a luz"), "Bruninha"))
        assertNull(scripts.salvar("Lista 1", listOf("apaga a luz"), "Bruninha", antigo = "Lista 1"))
    }
}
