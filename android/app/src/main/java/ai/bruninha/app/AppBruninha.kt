package ai.bruninha.app

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.RespostaCasa
import ai.bruninha.app.base.Voz
import ai.bruninha.app.casa.ClienteHomeAssistant
import ai.bruninha.app.dados.CofreAndroid
import ai.bruninha.app.dados.GuardaAjustesAndroid
import ai.bruninha.app.dados.GuardaScripts
import ai.bruninha.app.habilidades.Scripts
import ai.bruninha.app.ia.ClienteIa
import ai.bruninha.app.nucleo.Assistente
import ai.bruninha.app.rede.Rede
import ai.bruninha.app.seguranca.FiltroTrancas
import ai.bruninha.app.voz.OuvidoAndroid
import ai.bruninha.app.voz.OuvidoCasa
import ai.bruninha.app.voz.OuvidoEscolhido
import ai.bruninha.app.voz.VozAndroid
import ai.bruninha.app.voz.VozCasa
import ai.bruninha.app.voz.VozComPronuncia
import ai.bruninha.app.voz.VozEscolhida
import android.app.Application
import android.app.KeyguardManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities.TRANSPORT_ETHERNET
import android.net.NetworkCapabilities.TRANSPORT_VPN
import android.net.NetworkCapabilities.TRANSPORT_WIFI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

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
    val voz by lazy { VozComPronuncia(vozCrua) { guarda.ajustes.value.pronuncias } }
    /** Lê exatamente o que recebe: para ouvir uma pronúncia antes de salvar. */
    val vozCrua: Voz by lazy {
        val android = VozAndroid(this)
        VozEscolhida(android, VozCasa(casa, { assistente.acessoCasa() }, this, android))
    }
    /** Na ordem em que são consultadas. */
    private val habilidades: List<Habilidade> by lazy { listOf(scripts) }
    val scripts by lazy {
        Scripts(GuardaScripts(this), pedir = { texto ->
            withContext(Dispatchers.IO) {
                val a = guarda.ajustes.value
                val acesso = assistente.acessoCasa()
                if (acesso == null) RespostaCasa.NaoConectou else casa.pedir(acesso, texto, a.idioma, a.haAgente)
            }
        })
    }

    fun telaBloqueada() = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    val assistente: Assistente by lazy { Assistente(escopo, guarda, cofre, filtro, casa, ia, ouvido, voz, habilidades, ::telaBloqueada) }
}
