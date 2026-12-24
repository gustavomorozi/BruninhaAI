package ai.bruninha.app.ui

import ai.bruninha.app.escuta.CadastroVoz
import ai.bruninha.app.escuta.FalhaModelo
import ai.bruninha.app.escuta.ModeloVozDono
import ai.bruninha.app.escuta.Veredito
import ai.bruninha.app.escuta.VozDono
import ai.bruninha.app.sistema.EscutaService
import ai.bruninha.app.sistema.EstadoEscuta
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val ESPERA_MS = 60_000L

private val RIGORES = listOf(
    Opcao("1", "Muito rígido", "Pode não atender você com barulho ou voz rouca."),
    Opcao("2", "Rígido"),
    Opcao("3", "Normal"),
    Opcao("4", "Tolerante"),
    Opcao("5", "Muito tolerante", "Atende você sempre, mas também vozes parecidas."),
)

private enum class Modo { PARADO, CADASTRO, TESTE }

private fun frases(nome: String) = listOf(
    "$nome, que horas são agora?",
    "$nome, como está o tempo hoje?",
    "Oi, $nome, tenha um bom dia.",
    "$nome, me conte uma curiosidade.",
    "$nome, o que eu tenho para amanhã?",
)

/** "Só a minha voz": cadastro guiado, teste e apagar. */
@Composable
fun SecaoVozDono() {
    val contexto = LocalContext.current
    val guarda = app().guarda
    val a = ajustes()
    val estado by EscutaService.estado.collectAsStateWithLifecycle()
    val ouvindo = a.porNome && estado != EstadoEscuta.DESLIGADA && estado != EstadoEscuta.FALHOU
    val escopo = rememberCoroutineScope()
    var cadastrada by remember { mutableStateOf(CadastroVoz.ler(contexto) != null && ModeloVozDono.pronto(contexto)) }
    var rigor by remember { mutableStateOf(CadastroVoz.rigor(contexto)) }
    var modo by remember { mutableStateOf(Modo.PARADO) }
    // Só na memória: a voz não entra no estado salvo da tela.
    val amostras = remember { mutableStateListOf<FloatArray>() }
    var recado by remember { mutableStateOf("") }
    var andamento by remember { mutableStateOf<Float?>(null) }
    var baixando by remember { mutableStateOf<Job?>(null) }
    var apagar by remember { mutableStateOf(false) }

    fun comecar() {
        recado = ""
        amostras.clear()
        if (ModeloVozDono.pronto(contexto)) {
            modo = Modo.CADASTRO
            return
        }
        andamento = 0f
        baixando = escopo.launch {
            try {
                ModeloVozDono.baixar(contexto) { andamento = it }
                modo = Modo.CADASTRO
            } catch (e: FalhaModelo) {
                recado = e.message.orEmpty()
            } finally {
                andamento = null
            }
        }
    }

    // Ao sair da tela, o nome volta a chamar.
    DisposableEffect(Unit) { onDispose { EscutaService.pararVoz() } }
    LaunchedEffect(modo, ouvindo) {
        if (modo == Modo.PARADO) return@LaunchedEffect
        if (!ouvindo) {
            EscutaService.pararVoz()
            modo = Modo.PARADO
            return@LaunchedEffect
        }
        while (modo != Modo.PARADO) {
            EscutaService.ouvirVoz(ESPERA_MS)
            val fala = withTimeoutOrNull(ESPERA_MS) { EscutaService.vozOuvida.filterNotNull().first() }
            if (fala == null) {
                recado = "Não ouvi nada e parei. Toque para tentar de novo."
                modo = Modo.PARADO
            } else if (modo == Modo.CADASTRO) {
                val x = fala.amostra
                if (x == null || x.quadros < VozDono.MINIMO_CADASTRO) {
                    recado = "Ficou curto ou baixo demais. Repita a frase inteira."
                } else {
                    recado = ""
                    amostras += x.vetor
                    if (amostras.size == VozDono.FRASES) {
                        CadastroVoz.salvar(contexto, VozDono.media(amostras))
                        amostras.clear()
                        cadastrada = true
                        guarda.mudar { it.copy(soDono = true) }
                        recado = "Voz cadastrada. Agora faça um teste."
                        modo = Modo.PARADO
                    }
                }
            } else {
                val cadastro = CadastroVoz.ler(contexto) ?: break
                recado = when (VozDono.julgar(cadastro, fala.amostra, rigor)) {
                    Veredito.DONO -> "É você."
                    Veredito.OUTRO -> "Não reconheci."
                    Veredito.CURTO -> "Curto demais para saber quem é. Fale uma frase maior."
                }
                modo = Modo.PARADO
            }
        }
        EscutaService.pararVoz()
    }

    Painel("Só a minha voz") {
        Nota(
            "O celular aprende a sua voz e ignora o chamado de outras pessoas e da televisão. Guarda só uns números sobre a voz, " +
                "nunca o áudio, e nada sai do aparelho.",
        )
        Nota(
            "Não é uma trava de segurança: uma gravação ou uma voz parecida pode enganar, então não conte com isso para proteger " +
                "trancas. Se você disser só o nome, pode não dar para saber quem é, e aí ela atende. Depois do chamado, a conversa " +
                "não confere a voz.",
        )
        if (!ModeloVozDono.disponivel) {
            Nota("Ainda não está disponível nesta versão do aplicativo.")
            return@Painel
        }
        Recado(recado)
        andamento?.let {
            Nota("Baixando: ${(it * 100).toInt()}%. Fique nesta tela até terminar.")
            Botao("Cancelar", { baixando?.cancel() }, Modifier.fillMaxWidth())
            return@Painel
        }
        if (!ouvindo) Nota("Ligue antes “Chamar pelo nome”: o cadastro usa a mesma escuta.")
        when (modo) {
            Modo.CADASTRO -> {
                Nota("Frase ${amostras.size + 1} de ${VozDono.FRASES}. Diga em voz normal e espere um instante:")
                Recado("“${frases(a.nome)[amostras.size.coerceAtMost(VozDono.FRASES - 1)]}”", LocalPaleta.current.acento)
                Botao("Cancelar", { modo = Modo.PARADO; EscutaService.pararVoz() }, Modifier.fillMaxWidth())
            }
            Modo.TESTE -> {
                Nota("Diga uma frase, por exemplo: “${frases(a.nome)[0]}”")
                Botao("Parar o teste", { modo = Modo.PARADO; EscutaService.pararVoz() }, Modifier.fillMaxWidth())
            }
            Modo.PARADO -> if (cadastrada) {
                Interruptor("Atender só a minha voz", a.soDono, { ligado -> guarda.mudar { it.copy(soDono = ligado) } })
                Escolha("Rigor", RIGORES, rigor.toString(), { r ->
                    rigor = r.toInt()
                    CadastroVoz.mudarRigor(contexto, rigor)
                })
                Botao("Testar", { recado = ""; modo = Modo.TESTE }, Modifier.fillMaxWidth(), habilitado = ouvindo)
                Botao("Refazer o cadastro", ::comecar, Modifier.fillMaxWidth(), habilitado = ouvindo)
                Botao("Apagar minha voz", { apagar = true }, Modifier.fillMaxWidth(), Tipo.PERIGO)
            } else {
                if (!ModeloVozDono.pronto(contexto)) {
                    Nota("Primeiro baixa ${ModeloVozDono.TAMANHO_MB} MB, uma vez só, do site do projeto Vosk.")
                }
                Botao("Cadastrar minha voz", ::comecar, Modifier.fillMaxWidth(), Tipo.PRINCIPAL, habilitado = ouvindo)
            }
        }
    }

    if (apagar) {
        Confirmar(
            "Apagar a sua voz?",
            "A assistente volta a atender qualquer pessoa que disser o nome.",
            "Apagar", { apagar = false },
            {
                CadastroVoz.apagar(contexto)
                ModeloVozDono.apagar(contexto)
                guarda.mudar { it.copy(soDono = false) }
                cadastrada = false
                recado = ""
            },
        )
    }
}
