package ai.bruninha.app.voz

import ai.bruninha.app.base.Ajustes
import ai.bruninha.app.base.Escuta
import ai.bruninha.app.base.GuardaAjustes
import ai.bruninha.app.base.Ouvido
import ai.bruninha.app.base.Voz
import ai.bruninha.app.base.VozDisponivel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class EscolhidosTest {
    private class Guarda(a: Ajustes) : GuardaAjustes {
        override val ajustes = MutableStateFlow(a)
        override fun mudar(como: (Ajustes) -> Ajustes) {
            ajustes.value = como(ajustes.value)
        }
    }

    private class OuvidoFalso(var tem: Boolean = true) : Ouvido {
        var ouviu = 0
        var terminou = 0
        var cancelou = 0
        override fun disponivel() = tem
        override fun ouvir(idioma: String, semInternet: Boolean, ao: (Escuta) -> Unit) {
            ouviu++
        }
        override fun terminar() {
            terminou++
        }
        override fun cancelar() {
            cancelou++
        }
    }

    private class VozFalsa : Voz {
        var falou = 0
        var calou = 0
        override suspend fun vozes(idioma: String) = emptyList<VozDisponivel>()
        override suspend fun falar(texto: String, idioma: String, voz: String, velocidade: Float): Boolean {
            falou++
            return true
        }
        override fun calar() {
            calou++
        }
        override fun fechar() = Unit
    }

    @Test
    fun ouveComQuemOsAjustesMandam() {
        val android = OuvidoFalso()
        val casa = OuvidoFalso()
        val guarda = Guarda(Ajustes())
        val o = OuvidoEscolhido(guarda, android, casa)

        o.ouvir("pt-BR", false) {}
        o.terminar()
        assertEquals(1 to 1, android.ouviu to android.terminou)
        assertEquals(0 to 0, casa.ouviu to casa.terminou)

        guarda.mudar { it.copy(ouvirPelaCasa = true) }
        o.ouvir("pt-BR", false) {}
        o.terminar()
        assertEquals(1 to 1, casa.ouviu to casa.terminou)
        assertEquals(1, android.terminou)
    }

    @Test
    fun semCasaNaoTrocaDeServicoCaladoECancelaOsDois() {
        val android = OuvidoFalso()
        val casa = OuvidoFalso(tem = false)
        val o = OuvidoEscolhido(Guarda(Ajustes(ouvirPelaCasa = true)), android, casa)
        o.ouvir("pt-BR", false) {}
        assertEquals(0 to 1, android.ouviu to casa.ouviu)

        val antes = android.cancelou to casa.cancelou
        o.cancelar()
        assertEquals(antes.first + 1 to antes.second + 1, android.cancelou to casa.cancelou)
    }

    @Test
    fun falaComQuemOsAjustesMandam() = runBlocking {
        val android = VozFalsa()
        val casa = VozFalsa()
        val guarda = Guarda(Ajustes())
        val v = VozEscolhida(guarda, android, casa)
        v.falar("oi", "pt-BR", "", 1f)
        guarda.mudar { it.copy(falarPelaCasa = true) }
        v.falar("oi", "pt-BR", "", 1f)
        assertEquals(1 to 1, android.falou to casa.falou)
        v.calar()
        assertEquals(1 to 1, android.calou to casa.calou)
    }
}
