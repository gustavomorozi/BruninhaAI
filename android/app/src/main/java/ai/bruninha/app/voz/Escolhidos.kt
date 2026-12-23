package ai.bruninha.app.voz

import ai.bruninha.app.base.Escuta
import ai.bruninha.app.base.GuardaAjustes
import ai.bruninha.app.base.Ouvido
import ai.bruninha.app.base.Voz
import ai.bruninha.app.base.VozDisponivel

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

/** Fala pela casa ou pelo Android, conforme os ajustes. A lista de vozes é sempre a do Android. */
class VozEscolhida(
    private val guarda: GuardaAjustes,
    private val android: Voz,
    private val casa: Voz,
) : Voz {
    override suspend fun vozes(idioma: String): List<VozDisponivel> = android.vozes(idioma)

    override suspend fun falar(texto: String, idioma: String, voz: String, velocidade: Float): Boolean =
        (if (guarda.ajustes.value.falarPelaCasa) casa else android).falar(texto, idioma, voz, velocidade)

    override fun calar() {
        android.calar()
        casa.calar()
    }

    override fun fechar() {
        casa.fechar()
        android.fechar()
    }
}
