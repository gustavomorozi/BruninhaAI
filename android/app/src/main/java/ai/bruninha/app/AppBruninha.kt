package ai.bruninha.app

import ai.bruninha.app.base.FalhaIa
import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.RespostaCasa
import ai.bruninha.app.base.Voz
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.casa.ClienteHomeAssistant
import ai.bruninha.app.casa.EnviarScript
import ai.bruninha.app.casa.EnviarScriptPorVoz
import ai.bruninha.app.dados.CofreAndroid
import ai.bruninha.app.dados.GuardaAjustesAndroid
import ai.bruninha.app.dados.GuardaConversa
import ai.bruninha.app.dados.GuardaScripts
import ai.bruninha.app.habilidades.AcoesCelular
import ai.bruninha.app.habilidades.Agenda
import ai.bruninha.app.habilidades.Lembretes
import ai.bruninha.app.habilidades.Memoria
import ai.bruninha.app.habilidades.ModoVisao
import ai.bruninha.app.habilidades.Noticias
import ai.bruninha.app.habilidades.Scripts
import ai.bruninha.app.habilidades.Tempo
import ai.bruninha.app.habilidades.Visao
import ai.bruninha.app.ia.ClienteIa
import ai.bruninha.app.habilidades.AcoesDaTela
import ai.bruninha.app.habilidades.Arquivos
import ai.bruninha.app.habilidades.Busca
import ai.bruninha.app.habilidades.Correio
import ai.bruninha.app.habilidades.Eventos
import ai.bruninha.app.habilidades.Resumo
import ai.bruninha.app.habilidades.SENHA_CORREIO
import ai.bruninha.app.habilidades.SkillsDaPessoa
import ai.bruninha.app.habilidades.UsoDeApps
import ai.bruninha.app.ia.ConfigLimites
import ai.bruninha.app.ia.Contador
import ai.bruninha.app.ia.GuardaUsoAndroid
import ai.bruninha.app.ia.IaComLimites
import ai.bruninha.app.ia.Olhos
import ai.bruninha.app.rede.ClienteBusca
import ai.bruninha.app.rede.ClienteCorreio
import ai.bruninha.app.rede.Enderecos
import ai.bruninha.app.sistema.ArquivosAndroid
import ai.bruninha.app.sistema.GuardaCorreioAndroid
import ai.bruninha.app.sistema.TransferenciaAndroid
import ai.bruninha.app.sistema.UsoAndroid
import ai.bruninha.app.sistema.VisorAndroid
import ai.bruninha.app.nucleo.Assistente
import ai.bruninha.app.nucleo.Caminho
import ai.bruninha.app.nucleo.Conversa
import ai.bruninha.app.nucleo.Fase
import ai.bruninha.app.rede.ClienteNoticias
import ai.bruninha.app.rede.ClienteTempo
import ai.bruninha.app.rede.Rede
import ai.bruninha.app.seguranca.FiltroTrancas
import ai.bruninha.app.sistema.AgendaAndroid
import ai.bruninha.app.sistema.AssistenteActivity
import ai.bruninha.app.sistema.CalendarioAndroid
import ai.bruninha.app.sistema.CelularAndroid
import ai.bruninha.app.sistema.MemoriaAndroid
import ai.bruninha.app.sistema.RedeFlutuante
import ai.bruninha.app.voz.OuvidoAndroid
import ai.bruninha.app.voz.OuvidoCasa
import ai.bruninha.app.voz.OuvidoEscolhido
import ai.bruninha.app.voz.VozAndroid
import ai.bruninha.app.voz.VozCasa
import ai.bruninha.app.voz.VozComPronuncia
import ai.bruninha.app.voz.VozEscolhida
import android.app.Activity
import android.content.Intent
import android.content.Context
import ai.bruninha.app.sistema.EscutaService
import ai.bruninha.app.sistema.PontoEscuta
import ai.bruninha.app.sistema.SomDoNome
import android.app.Application
import android.app.KeyguardManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities.TRANSPORT_ETHERNET
import android.net.NetworkCapabilities.TRANSPORT_VPN
import android.net.NetworkCapabilities.TRANSPORT_WIFI
import android.os.PowerManager
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.LocalDate

/** Junta as peças. Uma instância de cada para o app inteiro. */
class AppBruninha : Application() {
    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(contaTelas)
        PontoEscuta(this, telas).observar()
        EscutaService.aoChamar = {
            rede
            val a = guarda.ajustes.value
            if (a.acenderTela) acenderTela()
            // Só com o nome, o microfone do Android abre em seguida, com o som dele.
            if (a.somNome && !it.isNullOrBlank() && !Conversa.mandaCalar(it, a.nome)) SomDoNome.tocar()
            val ultima = assistente.estado.value.mensagens.lastOrNull()?.id ?: -1L
            assistente.chamar(it)
            // A rede flutuante não aparece sobre a trava da tela: ali quem mostra é a tela da assistente.
            if (a.acenderTela && a.casaBloqueada && telaBloqueada() && assistente.estado.value.fase != Fase.ESPERA) {
                AssistenteActivity.mostrarChamada(this, ultima)
            }
        }
        Rede.naRedeLocal = {
            val redes = getSystemService(ConnectivityManager::class.java)
            val r = redes.getNetworkCapabilities(redes.activeNetwork)
            r != null && listOf(TRANSPORT_WIFI, TRANSPORT_ETHERNET, TRANSPORT_VPN).any(r::hasTransport)
        }
    }

    /** Só acende: a trava da tela continua. */
    @Suppress("DEPRECATION") // sem tela aberta não há janela onde usar setTurnScreenOn
    private fun acenderTela() {
        val energia = getSystemService(PowerManager::class.java)
        if (energia.isInteractive) return
        runCatching {
            energia.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "$packageName:chamada")
                .acquire(10_000)
        }
    }

    /** Quantas telas do app estão visíveis. */
    private val telas = MutableStateFlow(0)

    /** Começa a observar no primeiro uso: um alarme ou o reinício do celular não precisa montar a assistente. */
    private val rede by lazy { RedeFlutuante(this, telas).also { it.observar() } }

    private val contaTelas = object : ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            telas.value++
            rede
        }
        override fun onActivityStopped(activity: Activity) { telas.value-- }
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
    val casa by lazy { ClienteHomeAssistant(
            filtro, reservas = { guarda.ajustes.value.haReservas },
            eventos = { guarda.ajustes.value.let { it.eventoOuvindo to it.eventoFim } },
        )
    }
    val ia by lazy {
        IaComLimites(
            ClienteIa(), Contador(GuardaUsoAndroid(this)),
            { guarda.ajustes.value.let { ConfigLimites(it.iaPedidosDia, it.iaLetrasDia, it.iaSegundos, it.iaLetrasResposta) } },
            { endereco -> endereco.toHttpUrlOrNull()?.host?.let(Enderecos::hostLocal) == true },
        )
    }
    val envio by lazy { EnviarScript(filtro) }
    val skills by lazy {
        SkillsDaPessoa(
            this, { guarda.ajustes.value.skillsFonte },
            { guarda.ajustes.value.skillsLigadas.split('\n').filter { it.isNotEmpty() }.toSet() },
        )
    }
    private val ouvido by lazy {
        OuvidoEscolhido(guarda, OuvidoAndroid(this), OuvidoCasa(casa, { assistente.acessoCasa() }, escopo, this))
    }
    val voz by lazy { VozComPronuncia(vozCrua) { guarda.ajustes.value.pronuncias } }
    /** Lê exatamente o que recebe: para ouvir uma pronúncia antes de salvar. */
    val vozCrua: Voz by lazy {
        val android = VozAndroid(this)
        VozEscolhida(android, VozCasa(casa, { assistente.acessoCasa() }, this, android))
    }
    val modoVisao = ModoVisao()
    private val visao by lazy {
        Visao(modoVisao, { guarda.ajustes.value.visao }, { telas.value > 0 }, { foto, pergunta ->
            val a = guarda.ajustes.value
            val acesso = withContext(Dispatchers.IO) { Olhos.acesso(a, cofre, a.visaoModelo) }
                ?: throw FalhaIa("Para ver, configure um provedor de IA nos ajustes, em Conversa.")
            Olhos().ver(acesso, foto, pergunta)
        })
    }

    /** Na ordem em que são consultadas. */
    private val habilidades: List<Habilidade> by lazy {
        val tempo = Tempo(ClienteTempo()) { guarda.ajustes.value.cidade }
        val compromissos = Agenda(CalendarioAndroid(this), tempo, { guarda.ajustes.value.cidade }, lembretes = ::lembretesDeHoje)
        val celular = CelularAndroid(this)
        val fora = TransferenciaAndroid(this)
        val jornal = ClienteNoticias()
        val correio = Correio(GuardaCorreioAndroid(this), { cofre.ler(SENHA_CORREIO, it) }, ClienteCorreio(), fora::rascunho)
        val resumo = Resumo(
            tempo = { guarda.ajustes.value.cidade.trim().takeIf { it.isNotEmpty() }?.let { tempo.hoje(it) } },
            agenda = {
                compromissos.tentar(PedidoLocal("o que tenho na agenda hoje", guarda.ajustes.value.nome, "pt-BR", false, 0), false)?.fala
            },
            lembretes = ::lembretesDeHoje,
            naoLidos = correio::paraResumo,
            manchetes = { jornal.manchetes("").take(3).map { it.titulo } },
        )
        val porVoz = EnviarScriptPorVoz(
            { scripts.lista() }, { assistente.acessoCasa() }, { guarda.ajustes.value.haAgente }, envio, filtro,
        )
        listOf(
            porVoz, scripts, visao, lembretes, Eventos(fora::evento), memoria, resumo, compromissos, correio,
            Arquivos(ArquivosAndroid(this), fora::copiado) { i, t -> assistente.pensar(i, t, pessoal = true) },
            Busca(ClienteBusca(), { i, t -> assistente.pensar(i, t) }, celular::abrirSite),
            Noticias(jornal), tempo, UsoDeApps(UsoAndroid(this)), AcoesDaTela(VisorAndroid(this)),
            AcoesCelular(celular), visao.resto,
        )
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

    val caminho = Caminho()

    val assistente: Assistente by lazy {
        Assistente(
            escopo, guarda, cofre, filtro, casa, ia, ouvido, voz, habilidades, ::telaBloqueada,
            { telas.value > 0 || EscutaService.ouvindo }, caminho = caminho, historico = GuardaConversa.de(this),
            notas = { skills.contexto(it) },
        )
    }
}
