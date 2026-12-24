package ai.bruninha.app.dados

import ai.bruninha.app.base.Ajustes
import ai.bruninha.app.habilidades.Script
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferirTest {
    private val atual = Ajustes(primeiroUsoFeito = true, soDono = true, casaBloqueada = false)
    private val tela = AjustesTela()
    private val cinema = Script("Cinema", listOf("apaga a luz da sala", "liga a televisão"))

    @Test fun vaiEVolta() {
        val outro = Ajustes(nome = "Lia", cor = "#ff5fb0", haEndereco = "http://homeassistant.local:8123")
        val texto = Transferir.exportar(outro, listOf(cinema), tela.copy(dias = 30))
        val p = Transferir.importar(texto, atual, emptyList(), tela)!!
        assertEquals("Lia", p.ajustes.nome)
        assertEquals("#ff5fb0", p.ajustes.cor)
        assertEquals("http://homeassistant.local:8123", p.ajustes.haEndereco)
        assertEquals(30, p.tela.dias)
        assertEquals(listOf(cinema), p.scripts)
        assertTrue(p.mudancas.any { it.startsWith("Nome: ") })
        assertTrue(p.recusados.isEmpty())
    }

    @Test fun naoLevaNemTrazOQueEDesteCelular() {
        val texto = Transferir.exportar(atual, emptyList(), tela)
        assertFalse(JSONObject(texto).optJSONObject("ajustes")!!.has("soDono"))
        val forjado = JSONObject().put("bruninha", 1)
            .put("ajustes", JSONObject().put("soDono", false).put("casaBloqueada", true).put("porNome", true)).toString()
        val p = Transferir.importar(forjado, atual, emptyList(), tela)!!
        assertEquals(atual, p.ajustes)
        assertTrue(p.mudancas.isEmpty())
    }

    @Test fun recusaEnderecoDeForaEScriptProibido() {
        val forjado = JSONObject().put("bruninha", 1)
            .put("ajustes", JSONObject().put("haEndereco", "http://example.com").put("provedor", "desconhecido"))
            .put(
                "scripts",
                JSONArray().put(JSONObject().put("nome", "Chegada").put("passos", JSONArray().put("abre o portão"))),
            ).toString()
        val p = Transferir.importar(forjado, atual, emptyList(), tela)
        assertNotNull(p)
        assertEquals("", p!!.ajustes.haEndereco)
        assertEquals("", p.ajustes.provedor)
        assertTrue(p.scripts.isEmpty())
        assertEquals(3, p.recusados.size)
    }

    @Test fun scriptIgualNaoEMudanca() {
        val texto = Transferir.exportar(atual, listOf(cinema), tela)
        assertTrue(Transferir.importar(texto, atual, listOf(cinema), tela)!!.scripts.isEmpty())
    }

    @Test fun arquivoEstranho() {
        assertNull(Transferir.importar("oi", atual, emptyList(), tela))
        assertNull(Transferir.importar("{\"ajustes\":{}}", atual, emptyList(), tela))
        assertNull(Transferir.importar("x".repeat(Transferir.MAXIMO_BYTES + 1), atual, emptyList(), tela))
    }
}
