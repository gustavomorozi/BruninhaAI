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

    /** "palavra certeza", uma por meio segundo. */
    private fun fala(vararg p: String) = p.mapIndexed { i, s ->
        val (texto, certeza) = s.split(' ')
        Palavra(texto, certeza.toFloat(), i / 2f, (i + 1) / 2f)
    }

    private fun pedido(n: NomeOuvido, alvo: List<Palavra>, livre: List<Palavra>) =
        n.chamadoPeloSom(Dito(livre, alvo))?.joinToString(" ") { it.texto }

    /** As saídas do Vosk são reais, com voz sintética. */
    @Test
    fun escutaDedicadaAchaONome() {
        val n = NomeOuvido("Edith")
        assertEquals("", pedido(n, fala("edite 0.99"), fala("de 0.75")))
        assertEquals("", pedido(n, fala("edite 0.44"), emptyList()))
        assertEquals("", pedido(n, fala("ei 0.9", "edite 0.8"), fala("ilha 0.6", "de 0.7")))
        assertEquals("acende a luz", pedido(n, fala("edite 0.46", "assim 1.0", "dia 0.8"), fala("é 0.6", "acende 0.9", "a 1.0", "luz 1.0")))
        assertEquals("que horas são", pedido(n, fala("edite 0.5", "agora 0.5"), fala("é 0.6", "de 0.5", "que 1.0", "horas 0.9", "são 1.0")))
        assertEquals("previsão do tempo", pedido(n, fala("edite 0.98", "tempo 0.9"), fala("de 0.6", "previsão 1.0", "do 1.0", "tempo 1.0")))
        assertEquals("apaga a luz", pedido(n, fala("casa 0.6", "vida 0.5", "nada 0.5", "edite 0.95"), fala("apaga 1.0", "a 1.0", "luz 1.0", "de 0.5")))
    }

    @Test
    fun escutaDedicadaNaoConfundeFraseParecida() {
        val n = NomeOuvido("Edith")
        val frases = listOf(
            fala("edite 0.77", "esse 0.99", "vida 0.92") to fala("é 0.8", "esse 1.0", "vídeo 0.9"),
            fala("edith 0.7", "tarde 1.0") to fala("é 0.7", "de 0.9"),
            fala("edite 0.76", "aqui 0.8", "falar 0.9") to fala("é 0.8", "que 1.0", "eu 1.0", "falo 1.0"),
            fala("existe 1.0", "outra 1.0", "edith 0.59") to fala("existe 1.0", "outra 1.0", "edição 1.0"),
            fala("edite 0.95", "não 0.9") to fala("edite 0.6", "não 0.9", "veio 1.0"),
            fala("edite 0.39") to fala("de 0.5"),
            fala("acredite 1.0") to fala("acredite 1.0"),
        )
        for ((alvo, livre) in frases) assertEquals(alvo.toString(), null, pedido(n, alvo, livre))
        assertEquals(null, pedido(NomeOuvido("Edith", "", 1), fala("edite 0.85"), emptyList()))
    }

    @Test
    fun gramaticaTemONomeENaoTemIscaIgualAEle() {
        val g = NomeOuvido("Edith", "didi, tia edi").gramatica
        for (p in listOf("edith", "edite", "didi", "acredite", "limite", "[unk]")) assertTrue(p, "\"$p\"" in g)
        assertFalse("tia edi" in g)
        assertFalse("\"tarde\"" in NomeOuvido("Tarde").gramatica.replaceFirst("\"tarde\"", ""))
    }
}
