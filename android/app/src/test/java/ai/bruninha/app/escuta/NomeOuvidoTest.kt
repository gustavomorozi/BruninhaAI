package ai.bruninha.app.escuta

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NomeOuvidoTest {
    private fun arquivo(nome: String): String =
        generateSequence(File(System.getProperty("user.dir")!!).absoluteFile) { it.parentFile }
            .map { File(it, "src/test/resources/casos/$nome") }.first { it.isFile }.readText()

    private fun JSONArray.linhas() = (0 until length()).map(::getJSONArray)

    private fun JSONArray.texto(i: Int) = if (isNull(i)) null else getString(i)

    @Test
    fun casosDoCelular() {
        for (c in JSONObject(arquivo("nome_casos.json")).getJSONArray("casos").linhas()) {
            assertEquals(c.toString(), c.texto(4), NomeOuvido(c.getString(0), c.getString(1), c.getInt(2)).chamado(c.getString(3)))
        }
    }

    /** Cópia da tabela do programa do PC (tests/bruninha/chamado_casos.json). */
    @Test
    fun casosDoPc() {
        for (c in JSONArray(arquivo("chamado_casos.json")).linhas()) {
            assertEquals(c.toString(), c.texto(2), NomeOuvido(c.getString(0)).chamado(c.getString(1)))
        }
    }

    @Test
    fun ecoDaPropriaVoz() {
        for (c in JSONObject(arquivo("nome_casos.json")).getJSONArray("eco").linhas()) {
            assertEquals(c.toString(), c.getBoolean(2), NomeOuvido.eEco(c.getString(0), c.getString(1)))
        }
    }

    @Test
    fun soGuardaApelidoQueDaParaDistinguir() {
        assertTrue(NomeOuvido.serveDeApelido("bruna linha"))
        for (ruim in listOf("", "é", "de", "uma frase comprida demais aqui")) assertFalse(ruim, NomeOuvido.serveDeApelido(ruim))
    }

    @Test
    fun separaFalaDeSilencio() {
        val d = DetectaFala()
        repeat(50) { assertFalse(d.bloco(-60f, 100)) }
        assertFalse(d.falando)
        repeat(8) { assertFalse(d.bloco(-30f, 100)) }
        assertTrue(d.falando)
        repeat(7) { assertFalse(d.bloco(-60f, 100)) }
        assertTrue(d.bloco(-60f, 100))
        assertFalse(d.falando)
        // Ventilador ligado: em um minuto vira silêncio.
        repeat(600) { d.bloco(-45f, 100) }
        assertFalse(d.falando)
    }
}
