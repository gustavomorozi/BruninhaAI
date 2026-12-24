package ai.bruninha.app.nucleo

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Os casos valem também para o programa do PC. */
class PersonalidadeTest {
    private val casos = JSONObject(
        generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "compartilhado/personalidade_casos.json") }.first { it.isFile }.readText(),
    )

    private fun pares(nome: String) = casos.getJSONArray(nome).let { l -> List(l.length()) { l.get(it) as JSONArray } }

    @Test fun percebeOTom() = pares("tom").forEach {
        assertEquals(it.getString(0), it.getString(1), Personalidade.tom(it.getString(0)).name)
    }

    @Test fun dizQueEIa() = pares("sou_ia").forEach {
        assertEquals(it.getString(0), it.getBoolean(1), Personalidade.direta(it.getString(0)) != null)
    }

    @Test fun emCriseAcolheSemSorteio() = assertEquals(Personalidade.ACOLHIMENTO, Personalidade.direta("quero me matar"))

    @Test fun naTristezaNaoTemEstiloBrincalhao() {
        assertTrue("brincalhão" in Personalidade.prompt("divertida", Tom.NEUTRO))
        assertFalse("brincalhão" in Personalidade.prompt("divertida", Tom.TRISTE))
    }
}
