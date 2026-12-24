package ai.bruninha.app

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.RespostaCasa
import ai.bruninha.app.base.Voz
import ai.bruninha.app.casa.ClienteHomeAssistant
import ai.bruninha.app.dados.CofreAndroid
import ai.bruninha.app.dados.GuardaAjustesAndroid
import ai.bruninha.app.dados.GuardaScripts
import ai.bruninha.app.habilidades.AcoesCelular
import ai.bruninha.app.habilidades.Agenda
import ai.bruninha.app.habilidades.Lembretes
import ai.bruninha.app.habilidades.Memoria
import ai.bruninha.app.habilidades.Noticias
import ai.bruninha.app.habilidades.Scripts
import ai.bruninha.app.habilidades.Tempo
import ai.bruninha.app.ia.ClienteIa
import ai.bruninha.app.nucleo.Assistente
import ai.bruninha.app.rede.ClienteNoticias
import ai.bruninha.app.rede.ClienteTempo
import ai.bruninha.app.rede.Rede
import ai.bruninha.app.seguranca.FiltroTrancas
import ai.bruninha.app.sistema.AgendaAndroid
import ai.bruninha.app.sistema.CalendarioAndroid
import ai.bruninha.app.sistema.CelularAndroid
import ai.bruninha.app.sistema.MemoriaAndroid
import ai.bruninha.app.voz.OuvidoAndroid
import ai.bruninha.app.voz.OuvidoCasa
import ai.bruninha.app.voz.OuvidoEscolhido
import ai.bruninha.app.voz.VozAndroid
import ai.bruninha.app.voz.VozCasa
import ai.bruninha.app.voz.VozComPronuncia
import ai.bruninha.app.voz.VozEscolhida
import android.app.Activity
import androidx.core.content.ContextCompat
import android.content.IntentFilter
import android.content.Intent
import android.content.Context
import android.content.BroadcastReceiver
import ai.bruninha.app.sistema.EscutaService
import android.app.Application
import android.app.KeyguardManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities.TRANSPORT_ETHERNET
import android.net.NetworkCapabilities.TRANSPORT_VPN
import android.net.NetworkCapabilities.TRANSPORT_WIFI
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Junta as peças. Uma instância de cada para o app inteiro. */
class AppBruninha : Application() {
    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(contaTelas)
        EscutaService.aoChamar = { assistente.chamar(it) }
        // Quem pediu pelo nome, sem painel aberto, também só precisa desbloquear o celular.
        val desbloqueio = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { assistente.desbloqueou() }
        }
        ContextCompat.registerReceiver(this, desbloqueio, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED)
        Rede.naRedeLocal = {
            val redes = getSystemService(ConnectivityManager::class.java)
            val r = redes.getNetworkCapabilities(redes.activeNetwork)
            r != null && listOf(TRANSPORT_WIFI, TRANSPORT_ETHERNET, TRANSPORT_VPN).any(r::hasTransport)
        }
    }

    /** Quantas telas do app estão visíveis. */
    private var telas = 0

    private val contaTelas = object : ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) { telas++ }
        override fun onActivityStopped(activity: Activity) { telas-- }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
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
    private val habilidades: List<Habilidade> by lazy {
        val tempo = Tempo(ClienteTempo()) { guarda.ajustes.value.cidade }
        val compromissos = Agenda(CalendarioAndroid(this), tempo, { guarda.ajustes.value.cidade }, lembretes = ::lembretesDeHoje)
        listOf(scripts, lembretes, memoria, compromissos, Noticias(ClienteNoticias()), tempo, AcoesCelular(CelularAndroid(this)))
    }
    val agenda by lazy { AgendaAndroid(this) }
    val lembretes by lazy { Lembretes(agenda, agenda) }
    val memoria by lazy { Memoria(MemoriaAndroid(this)) }

    private suspend fun lembretesDeHoje(): List<String> = withContext(Dispatchers.IO) {
        val hoje = LocalDate.now()
        agenda.todos().filter { it.quando.toLocalDate() == hoje }.sortedBy { it.quando }.map { it.texto }
    }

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

    val assistente: Assistente by lazy { Assistente(escopo, guarda, cofre, filtro, casa, ia, ouvido, voz, habilidades, ::telaBloqueada, { telas > 0 || EscutaService.ouvindo }) }
}
