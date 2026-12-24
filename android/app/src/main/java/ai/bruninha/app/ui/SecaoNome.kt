package ai.bruninha.app.ui

import ai.bruninha.app.escuta.FalhaModelo
import ai.bruninha.app.escuta.ModeloVoz
import ai.bruninha.app.escuta.NomeOuvido
import ai.bruninha.app.sistema.EscutaService
import ai.bruninha.app.sistema.EstadoEscuta
import ai.bruninha.app.sistema.Sistema
import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TESTE_MS = 30_000L
private const val MAXIMO_APELIDOS = 200 // o mesmo corte ao salvar

private val SENSIBILIDADES = listOf(
    Opcao("1", "Muito baixa", "Só atende com o nome bem claro."),
    Opcao("2", "Baixa"),
    Opcao("3", "Normal"),
    Opcao("4", "Alta"),
    Opcao("5", "Muito alta", "Atende fácil, mas pode responder sem ser chamada."),
)

/** Chamar pelo nome, sem tocar no celular. */
@Composable
fun SecaoNome() {
    val contexto = LocalContext.current
    val guarda = app().guarda
    val a = ajustes()
    val estado by EscutaService.estado.collectAsStateWithLifecycle()
    val escopo = rememberCoroutineScope()
    var explicar by remember { mutableStateOf(false) }
    var negado by remember { mutableStateOf(false) }
    var esconder by remember { mutableStateOf(false) }
    var recado by remember { mutableStateOf("") }
    var andamento by remember { mutableStateOf<Float?>(null) }
    var baixando by remember { mutableStateOf<Job?>(null) }

    fun ligar() {
        val ligou = EscutaService.ligar(contexto)
        esconder = ligou && !EscutaService.avisoEscondido(contexto)
        recado = if (ligou) "" else "O Android não deixou ligar a escuta agora. Tente de novo com o aplicativo aberto."
    }

    fun preparar() {
        if (ModeloVoz.pronto(contexto)) return ligar()
        andamento = 0f
        baixando = escopo.launch {
            try {
                ModeloVoz.baixar(contexto) { andamento = it }
                ligar()
            } catch (e: FalhaModelo) {
                recado = e.message.orEmpty()
            } finally {
                andamento = null
            }
        }
    }

    // A notificação pode ser negada: a escuta funciona, mas sem o botão "Desligar" à vista.
    val permissoes = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (EscutaService.temMicrofone(contexto)) preparar() else negado = true
    }

    Painel("Chamar pelo nome") {
        Interruptor(
            "Ouvir quando eu chamar", a.porNome,
            { ligado ->
                recado = ""
                if (ligado) explicar = true else EscutaService.desligar(contexto)
            },
            "Diga “${a.nome}” e fale, sem tocar no celular.",
            habilitado = andamento == null,
        )
        andamento?.let {
            Nota("Baixando a voz: ${(it * 100).toInt()}%. Fique nesta tela até terminar.")
            Botao("Cancelar", { baixando?.cancel() }, Modifier.fillMaxWidth())
        }
        Recado(recado)
        if (a.porNome) {
            if (estado == EstadoEscuta.DESLIGADA || estado == EstadoEscuta.FALHOU) {
                Recado(if (estado == EstadoEscuta.FALHOU) "${estado.texto}." else "A escuta está parada.")
                Botao("Voltar a ouvir", { if (EscutaService.temMicrofone(contexto)) preparar() else explicar = true }, Modifier.fillMaxWidth())
            } else {
                Nota("Agora: ${estado.texto.lowercase()}.")
            }
            Escolha("Sensibilidade", SENSIBILIDADES, a.sensibilidade.toString(), { s ->
                guarda.mudar { it.copy(sensibilidade = s.toInt()) }
            })
            CampoApelidos()
            Interruptor(
                "Ponto ao lado da bateria", a.pontoEscuta && Sistema.podeSobrepor(contexto),
                { v ->
                    guarda.mudar { it.copy(pontoEscuta = v) }
                    if (v && !Sistema.podeSobrepor(contexto) && !contexto.abrir(Sistema.intentSobrepor(contexto))) {
                        recado = "Não achei essa tela neste aparelho."
                    }
                },
                if (Build.VERSION.SDK_INT >= 31) {
                    "O verde é do próprio Android, enquanto o microfone está aberto. Este mostra o vermelho quando a escuta para ou faz uma pausa."
                } else {
                    "Verde: esperando o nome. Vermelho: parada ou em pausa. Fica por cima dos outros aplicativos, sem receber toque."
                },
            )
            EsconderAviso()
            Nota(
                if (Sistema.assistenteCompleto(contexto)) {
                    "Depois de reiniciar o celular ou atualizar o aplicativo, a escuta volta sozinha."
                } else {
                    "Para a escuta voltar sozinha depois de reiniciar ou atualizar, escolha a BruninhaAI como assistente do aparelho em No celular."
                },
            )
            Teste(a.nome, estado != EstadoEscuta.DESLIGADA && estado != EstadoEscuta.FALHOU)
            Nota(
                "O microfone fica aberto o tempo todo e o Android mostra o ponto verde. O som é entendido dentro do celular, " +
                    "não é gravado e não sai dele antes do nome. Isso gasta mais bateria, principalmente com televisão ou conversa por perto.",
            )
            Nota(
                "Em ligações e na economia de bateria a escuta faz uma pausa. Se ela parar sozinha, deixe a bateria deste aplicativo " +
                    "sem restrições. Em aparelhos Samsung, tire-o também dos aplicativos em suspensão.",
            )
            Botao("Abrir ajustes de bateria", {
                if (!contexto.abrir(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) contexto.abrir(telaDoApp(contexto))
            }, Modifier.fillMaxWidth())
        }
    }

    if (explicar) {
        val baixar = if (ModeloVoz.pronto(contexto)) "" else
            "\n\nPrimeiro é preciso baixar a voz em português: ${ModeloVoz.TAMANHO_MB} MB, uma vez só, do site do projeto Vosk."
        Confirmar(
            "Deixar o microfone aberto",
            "Para ouvir o nome, o aplicativo usa o microfone o tempo todo, mesmo fora da tela. O som não é gravado e não sai do " +
                "celular antes do nome. O Android põe um aviso fixo, que você pode esconder em seguida.$baixar",
            if (baixar.isEmpty()) "Continuar" else "Baixar e ligar",
            { explicar = false },
            {
                val pedir = mutableListOf(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= 33) pedir += Manifest.permission.POST_NOTIFICATIONS
                permissoes.launch(pedir.toTypedArray())
            },
            Tipo.PRINCIPAL,
        )
    }
    if (esconder) {
        Confirmar(
            "Esconder o aviso fixo?",
            "O Android mostra uma notificação enquanto o microfone fica aberto, e só você pode tirá-la: desligue “Permitir notificações” " +
                "na tela que se abre. A escuta continua, e lembretes, alarmes e o aviso de que ela parou não mudam.",
            "Abrir", { esconder = false }, { contexto.esconderAviso() }, Tipo.PRINCIPAL,
        )
    }
    if (negado) {
        Confirmar(
            "Microfone bloqueado",
            "Para chamar pelo nome, libere o microfone em Permissões, nas configurações do aplicativo.",
            "Abrir configurações", { negado = false }, { contexto.abrir(telaDoApp(contexto)) }, Tipo.PRINCIPAL,
        )
    }
}

private fun Context.esconderAviso() {
    if (!abrir(EscutaService.telaDoAviso(this))) abrir(telaDoApp(this))
}

/** Some quando o aviso já está escondido. */
@Composable
internal fun EsconderAviso() {
    val contexto = LocalContext.current
    var escondido by remember { mutableStateOf(EscutaService.avisoEscondido(contexto)) }
    LifecycleResumeEffect(Unit) {
        escondido = EscutaService.avisoEscondido(contexto)
        onPauseOrDispose { }
    }
    if (escondido) return
    Botao("Esconder o aviso fixo", { contexto.esconderAviso() }, Modifier.fillMaxWidth())
    Nota("O Android exige esse aviso, e só você pode escondê-lo: desligue a notificação na tela que se abre. Lembretes e alarmes não mudam.")
}

/** Salva ao confirmar e ao sair da tela. */
@Composable
private fun CampoApelidos() {
    val guarda = app().guarda
    val salvo = ajustes().apelidos
    var texto by rememberSaveable(salvo) { mutableStateOf(salvo) }
    val atual by rememberUpdatedState(texto)
    fun salvar() {
        val limpo = atual.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
        guarda.mudar { if (it.apelidos == limpo) it else it.copy(apelidos = limpo) }
    }
    DisposableEffect(Unit) { onDispose { salvar() } }
    Campo(
        texto, { texto = it.take(MAXIMO_APELIDOS) }, "Outros jeitos de chamar",
        dica = "Separe por vírgula", aoConcluir = { salvar() },
    )
}

@Composable
private fun Teste(nome: String, pronto: Boolean) {
    val guarda = app().guarda
    val ouvido by EscutaService.teste.collectAsStateWithLifecycle()
    var testando by remember { mutableStateOf(false) }
    LaunchedEffect(testando) {
        if (!testando) return@LaunchedEffect
        EscutaService.testar(TESTE_MS)
        delay(TESTE_MS)
        testando = false
    }
    // O que foi ouvido some ao sair da tela.
    DisposableEffect(Unit) { onDispose { EscutaService.pararTeste() } }
    Botao(
        if (testando) "Parar o teste" else "Testar",
        {
            if (testando) EscutaService.pararTeste()
            testando = !testando
        },
        Modifier.fillMaxWidth(), habilitado = pronto || testando,
    )
    if (testando) Nota("Diga “$nome” e espere um segundo.")
    val o = ouvido ?: return
    if (o.nome) {
        Recado("Ouvi o nome.", LocalPaleta.current.acento)
        return
    }
    Recado("Ouvi “${o.texto}” e não reconheci o nome.")
    if (NomeOuvido.serveDeApelido(o.texto)) {
        Nota("Se você disse só o nome, foi assim que o celular o entendeu. Guarde esse jeito e teste de novo. Repita se ele mudar.")
        Botao("Guardar como jeito de chamar", {
            guarda.mudar {
                val novo = if (it.apelidos.isBlank()) o.texto else "${it.apelidos}, ${o.texto}"
                if (novo.length > MAXIMO_APELIDOS) it else it.copy(apelidos = novo)
            }
            EscutaService.testar(TESTE_MS)
            testando = true
        }, Modifier.fillMaxWidth())
    }
}
