package ai.bruninha.app.sistema

import ai.bruninha.app.ui.CORES
import org.junit.Assert.assertEquals
import org.junit.Test

class IconeAppTest {
    @Test
    fun cadaCorProntaFicaNelaMesma() {
        CORES.forEach { (nome, hex) -> assertEquals(nome, corProntaDoIcone(hex)) }
    }

    @Test
    fun corPersonalizadaVaiParaOMatizMaisProximo() {
        assertEquals("Azul", corProntaDoIcone("#00d0ff"))
        assertEquals("Verde", corProntaDoIcone("#00ff00"))
        assertEquals("Laranja", corProntaDoIcone("#ffd000"))
        assertEquals("Roxo", corProntaDoIcone("#8000ff"))
        assertEquals("Rosa", corProntaDoIcone("#ff00cc"))
    }

    @Test
    fun oMatizDaAVoltaEm360() {
        // 0 e 10 graus estão mais perto do vermelho (354) que do laranja (29).
        assertEquals("Vermelho", corProntaDoIcone("#ff0000"))
        assertEquals("Vermelho", corProntaDoIcone("#ff2a00"))
    }

    @Test
    fun semMatizFicaNoAzul() {
        listOf("#000000", "#ffffff", "#808080", "#8a8078", "#140000", "nada").forEach {
            assertEquals(it, "Azul", corProntaDoIcone(it))
        }
    }

    @Test
    fun rotuloGanhaAiUmaVezSo() {
        assertEquals("EdithAI", rotuloDoIcone(" Edith "))
        assertEquals("EdithAI", rotuloDoIcone("EdithAI"))
    }
}
