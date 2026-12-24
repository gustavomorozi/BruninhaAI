package ai.bruninha.app.voz

import ai.bruninha.app.base.Escuta
import ai.bruninha.app.base.GuardaAjustes
import ai.bruninha.app.base.Ouvido
import ai.bruninha.app.base.Voz
import ai.bruninha.app.base.VOZ_DA_CASA
import ai.bruninha.app.base.VozDisponivel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Ouve pela casa ou pelo Android, conforme os ajustes. */
class OuvidoEscolhido(
    private val guarda: GuardaAjustes,
    private val android: Ouvido,
    private val casa: Ouvido,
) : Ouvido {
    private var usado: Ouvido? = null

    private fun pelaCasa() = guarda.ajustes.value.ouvirPelaCasa

    /** Escolheu a casa: se ela falhar, dá erro. Trocar calado mandaria a voz a um serviço que a pessoa não quis. */
    private fun escolhido() = if (pelaCasa()) casa else android

    override fun disponivel() = pelaCasa() || android.disponivel()

    override fun ouvir(idioma: String, semInternet: Boolean, ao: (Escuta) -> Unit) {
        cancelar()
        val ouvido = escolhido()
        usado = ouvido
        ouvido.ouvir(idioma, semInternet, ao)
    }

    override fun terminar() {
        usado?.terminar()
    }

    override fun cancelar() {
        android.cancelar()
        casa.cancelar()
        usado = null
    }
}

/** Fala pela casa ou pelo Android, conforme a voz escolhida. */
class VozEscolhida(
    private val android: Voz,
    private val casa: Voz,
) : Voz {
    private var ultima = android
    override val usouReserva get() = ultima.usouReserva
    override val nivel get() = ultima.nivel

    override suspend fun vozes(idioma: String): List<VozDisponivel> = coroutineScope {
        val daCasa = async { casa.vozes(idioma) }
        val daqui = android.vozes(idioma)
        daCasa.await() + daqui
    }

    override suspend fun falar(texto: String, idioma: String, voz: String, velocidade: Float): Boolean {
        ultima = if (voz.startsWith(VOZ_DA_CASA)) casa else android
        return ultima.falar(texto, idioma, voz, velocidade)
    }

    override fun calar() {
        android.calar()
        casa.calar()
    }

    override fun fechar() {
        casa.fechar()
        android.fechar()
    }
}
