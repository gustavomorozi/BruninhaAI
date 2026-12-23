package ai.bruninha.app

import ai.bruninha.app.casa.ClienteHomeAssistant
import ai.bruninha.app.dados.CofreAndroid
import ai.bruninha.app.dados.GuardaAjustesAndroid
import ai.bruninha.app.ia.ClienteIa
import ai.bruninha.app.nucleo.Assistente
import ai.bruninha.app.rede.Rede
import ai.bruninha.app.seguranca.FiltroTrancas
import ai.bruninha.app.voz.OuvidoAndroid
import ai.bruninha.app.voz.OuvidoCasa
import ai.bruninha.app.voz.OuvidoEscolhido
import ai.bruninha.app.voz.VozAndroid
import ai.bruninha.app.voz.VozCasa
import ai.bruninha.app.voz.VozEscolhida
import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities.TRANSPORT_ETHERNET
import android.net.NetworkCapabilities.TRANSPORT_VPN
import android.net.NetworkCapabilities.TRANSPORT_WIFI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Junta as peças. Uma instância de cada para o app inteiro. */
class AppBruninha : Application() {
    override fun onCreate() {
        super.onCreate()
        Rede.naRedeLocal = {
            val redes = getSystemService(ConnectivityManager::class.java)
            val r = redes.getNetworkCapabilities(redes.activeNetwork)
            r != null && listOf(TRANSPORT_WIFI, TRANSPORT_ETHERNET, TRANSPORT_VPN).any(r::hasTransport)
        }
    }

    val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val guarda by lazy { GuardaAjustesAndroid(this) }
    val cofre by lazy { CofreAndroid(this) }
    private val filtro = FiltroTrancas()
    val casa by lazy { ClienteHomeAssistant(filtro) }
    val ia by lazy { ClienteIa() }
    private val ouvido by lazy {
        OuvidoEscolhido(guarda, OuvidoAndroid(this), OuvidoCasa(casa, { assistente.acessoCasa() }, escopo, this))
    }
    val voz by lazy {
        val android = VozAndroid(this)
        VozEscolhida(guarda, android, VozCasa(casa, { assistente.acessoCasa() }, this, android))
    }
    val assistente: Assistente by lazy { Assistente(escopo, guarda, cofre, filtro, casa, ia, ouvido, voz) }
}
