package ai.bruninha.app.casa

import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.casa.CasaFalsa.Companion.codigo
import ai.bruninha.app.casa.CasaFalsa.Companion.responde
import ai.bruninha.app.habilidades.Script
import ai.bruninha.app.seguranca.FiltroTrancas
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnviarScriptTest {
    private val casa = CasaFalsa()
    private val filtro = FiltroTrancas()
    private val cliente = EnviarScript(filtro, prazo = 2_000, espera = 10)
    private val cinema = Script("Cinema", listOf("apagar a luz", "esperar 5 segundos", "ligar a tv"))
    private var gravado: String? = null

    init {
        casa.rotas["/api/config/script/config/celular_cinema"] = {
            when (it.method) {
                "POST" -> {
                    gravado = it.body!!.utf8()
                    responde("""{"result":"ok"}""")
                }
                "DELETE" -> {
                    gravado = null
                    responde("""{"result":"ok"}""")
                }
                else -> gravado?.let { c -> responde(c) } ?: codigo(404)
            }
        }
        casa.rotas["/api/states/script.celular_cinema"] = { if (gravado == null) codigo(404) else responde("{}") }
    }

    @After fun fecha() = casa.close()

    private fun plano(script: Script = cinema, agente: String = "") =
        (ScriptNaCasa.planejar(script, "Bruninha", "pt-BR", agente, filtro) as Planejado.Pronto).plano

    private fun enviar() = runBlocking { cliente.enviar(casa.acesso, plano()) }

    private fun retirar() = runBlocking { cliente.retirar(casa.acesso, "Cinema") }

    private fun metodos() = casa.pedidos.map { it.method }

    @Test fun planoTemEsperaEAssinatura() {
        val p = plano(agente = "conversation.ia")
        val seq = p.corpo.getJSONArray("sequence")
        assertEquals("celular_cinema", p.slug)
        assertEquals(5, seq.length()) // dois passos com reserva, mais a espera
        assertEquals("conversation.home_assistant", seq.getJSONObject(0).getJSONObject("data").getString("agent_id"))
        assertTrue(ScriptNaCasa.nosso(p.corpo))
        assertFalse(ScriptNaCasa.nosso(JSONObject(p.corpo.toString()).put("alias", "Outro")))
    }

    @Test fun trancaNaoViraPlano() {
        listOf(Script("Cinema", listOf("abrir o portão")), Script("Portão", listOf("apagar a luz"))).forEach {
            assertTrue(ScriptNaCasa.planejar(it, "Bruninha", "pt-BR", "", filtro) is Planejado.Recusado)
        }
    }

    @Test fun criaEConfere() {
        val r = enviar()
        assertTrue(r.fala, r.feito)
        assertNotNull(gravado)
        assertEquals(1, metodos().count { it == "POST" })
    }

    @Test fun nuncaSobrescreveOAlheio() {
        gravado = """{"alias":"Cinema","sequence":[]}"""
        val r = enviar()
        assertFalse(r.feito)
        assertEquals(0, metodos().count { it == "POST" })
    }

    @Test fun semAdministrador() {
        casa.rotas["/api/config/script/config/celular_cinema"] = { codigo(401) }
        assertTrue("administrador" in enviar().fala)
    }

    @Test fun naoAfirmaSemConferir() {
        casa.rotas["/api/config/script/config/celular_cinema"] = { if (it.method == "POST") codigo(500) else codigo(404) }
        assertFalse(enviar().feito)
    }

    @Test fun retiraSoOQueContinuaIgual() {
        gravado = plano().corpo.toString()
        assertTrue(retirar().feito)
        assertEquals(1, metodos().count { it == "DELETE" })
    }

    @Test fun mudadoNaCasaFica() {
        gravado = plano().corpo.put("mode", "restart").toString()
        assertFalse(retirar().feito)
        assertEquals(0, metodos().count { it == "DELETE" })
    }

    @Test fun porVozSoDepoisDoSim() = runBlocking {
        val voz = EnviarScriptPorVoz({ listOf(cinema) }, { casa.acesso }, { "" }, cliente, filtro)
        fun pedido(texto: String, bloqueado: Boolean = false) = PedidoLocal(texto, "Bruninha", "pt-BR", true, 1, bloqueado)
        val r = voz.tentar(pedido("envia o script cinema pro Home Assistant"), false)!!
        assertTrue(r.espera && "apagar a luz" in r.fala)
        assertTrue(casa.pedidos.isEmpty())
        assertTrue("agora também" in voz.tentar(pedido("pode"), true)!!.fala)
        assertTrue(voz.tentar(pedido("tira o script cinema do home assistant", bloqueado = true), false)!!.precisaDesbloquear)
        assertEquals(null, voz.tentar(pedido("remove o script cinema"), false))
    }
}
