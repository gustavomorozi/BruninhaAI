package ai.bruninha.app.ui

import java.util.Locale
import java.util.Date
import java.text.SimpleDateFormat
import ai.bruninha.app.rede.Rede
import ai.bruninha.app.casa.EntradaCasa
import ai.bruninha.app.base.Acesso
import ai.bruninha.app.base.AcessoIa
import ai.bruninha.app.base.FalhaCasa
import ai.bruninha.app.base.FalhaIa
import ai.bruninha.app.base.Segredos
import ai.bruninha.app.base.TesteCasa
import ai.bruninha.app.base.Genero
import ai.bruninha.app.base.VOZ_DA_CASA
import ai.bruninha.app.base.Pronuncia
import ai.bruninha.app.base.VozDisponivel
import ai.bruninha.app.voz.MAXIMO_PRONUNCIAS
import ai.bruninha.app.voz.MAXIMO_TERMO
import ai.bruninha.app.voz.chave
import ai.bruninha.app.voz.com
import ai.bruninha.app.dados.EVENTO
import ai.bruninha.app.ia.Provedores
import ai.bruninha.app.rede.Endereco
import ai.bruninha.app.rede.Enderecos
import ai.bruninha.app.sistema.Sistema
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** O que foi digitado e ainda não foi salvo; o primeiro uso grava antes de avançar. */
class Pendencia {
    /** null = nada a gravar. Devolve false se não deu, e a seção mostra o motivo. */
    var gravar: (suspend () -> Boolean)? = null
}

@Composable
private fun Registrar(pendencia: Pendencia?, ha: Boolean, gravar: suspend () -> Boolean) {
    if (pendencia == null) return
    SideEffect { pendencia.gravar = if (ha) gravar else null }
    DisposableEffect(pendencia) { onDispose { pendencia.gravar = null } }
}

private data class Resultado(val texto: String, val bom: Boolean = false)

@Composable
private fun Mostrar(r: Resultado?) {
    if (r != null) Recado(r.texto, if (r.bom) LocalPaleta.current.acento else LocalPaleta.current.erro)
}

// -- aparência -------------------------------------------------------------------

/** O nome pronto para salvar, ou null se não vale. */
fun nomeValido(texto: String): String? =
    texto.trim().replace(Regex(" +"), " ").takeIf { n -> n.length in 2..24 && n.all { it.isLetterOrDigit() || it == ' ' } }

/** Salva ao confirmar, ao sair do campo ou da tela; nome que não vale não é salvo. */
@Composable
fun CampoNome(pendencia: Pendencia? = null, aoDigitar: (String) -> Unit = {}) {
    val guarda = app().guarda
    val a = ajustes()
    var nome by rememberSaveable { mutableStateOf(a.nome) }
    fun falaDe(escrita: String) = guarda.ajustes.value.pronuncias.firstOrNull { it.ativa && chave(it.escrita) == chave(escrita) }?.fala.orEmpty()
    var falado by rememberSaveable { mutableStateOf(falaDe(a.nome)) }
    var mexeuNaFala by rememberSaveable { mutableStateOf(false) }
    val salvar = remember(guarda) {
        {
            val novo = nomeValido(nome)
            if (novo != null) {
                guarda.mudar { if (it.nome == novo) it else it.copy(nome = novo) }
                if (mexeuNaFala) guarda.mudar { it.copy(pronuncias = it.pronuncias.com(novo, falado)) }
                mexeuNaFala = false
            }
            novo != null
        }
    }
    var tinhaFoco by remember { mutableStateOf(false) }
    DisposableEffect(salvar) { onDispose { salvar() } }
    Registrar(pendencia, true) { salvar() }
    Campo(
        nome,
        {
            val mudou = chave(nome) != chave(it.take(24))
            nome = it.take(24)
            if (mudou) {
                falado = falaDe(nome)
                mexeuNaFala = false
            }
            aoDigitar(nome)
        },
        "Nome da assistente",
        Modifier.testTag("nome").onFocusChanged {
            if (tinhaFoco && !it.isFocused) salvar()
            tinhaFoco = it.isFocused
        },
        aoConcluir = { salvar() }, estilo = Letra.titulo,
    )
    if (nomeValido(nome) == null) {
        Recado("Use de 2 a 24 letras, números ou espaços.", LocalPaleta.current.erro)
    }
    var falaTinhaFoco by remember { mutableStateOf(false) }
    Campo(
        falado,
        {
            falado = it.take(MAXIMO_TERMO)
            mexeuNaFala = true
        },
        "Como se fala (se a voz errar o nome)",
        Modifier.testTag("nome-falado").onFocusChanged {
            if (falaTinhaFoco && !it.isFocused) salvar()
            falaTinhaFoco = it.isFocused
        },
        dica = "Igual ao que se escreve", aoConcluir = { salvar() },
    )
}

@Composable
fun SeletorCor() {
    val guarda = app().guarda
    val atual = ajustes().cor.lowercase()
    val p = LocalPaleta.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CORES.chunked(3).forEach { linha ->
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                linha.forEach { (nome, hex) ->
                    val escolhida = hex == atual
                    Column(
                        Modifier.weight(1f).clip(Canto).background(if (escolhida) p.realce else Color.Transparent)
                            .border(1.dp, if (escolhida) p.acento else p.linha, Canto)
                            .selectable(selected = escolhida, role = Role.RadioButton) { guarda.mudar { it.copy(cor = hex) } }
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val cor = Color(corDoHex(hex))
                        Box(Modifier.size(28.dp).clip(CircleShape).background(cor), contentAlignment = Alignment.Center) {
                            if (escolhida) Icon(Icones.Certo, null, Modifier.size(18.dp), tint = Color(sobre(cor.toArgb())))
                        }
                        Text(nome, style = Letra.pequena)
                    }
                }
            }
        }
    }
    var graus by remember(atual) { mutableFloatStateOf(matiz(corDoHex(atual))) }
    Column {
        Nota("Ou qualquer outra cor")
        Box(
            Modifier.fillMaxWidth().padding(top = 8.dp).height(10.dp).clip(CircleShape)
                .background(remember { Brush.horizontalGradient((0..12).map { corDoMatiz(it * 30f) }) }),
        )
        Regua("Matiz da cor", graus, 0f..359f, "${graus.roundToInt()} graus", { graus = it }) {
            val hex = hexDaCor(corDoMatiz(graus).toArgb())
            guarda.mudar { it.copy(cor = hex) }
        }
    }
}

private fun corDoMatiz(graus: Float) = Color.hsv(graus.coerceIn(0f, 359.9f), 0.78f, 1f)

@Composable
private fun Regua(
    nome: String,
    valor: Float,
    faixa: ClosedFloatingPointRange<Float>,
    leitura: String,
    aoMudar: (Float) -> Unit,
    aoSoltar: () -> Unit,
) {
    val p = LocalPaleta.current
    Slider(
        value = valor,
        onValueChange = aoMudar,
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = nome
            stateDescription = leitura
        },
        onValueChangeFinished = aoSoltar,
        valueRange = faixa,
        colors = SliderDefaults.colors(thumbColor = p.acento, activeTrackColor = p.acento, inactiveTrackColor = p.linha),
    )
}

// -- voz ---------------------------------------------------------------------------

@Composable
fun SecaoVoz(completo: Boolean) {
    val app = app()
    val a = ajustes()
    val escopo = rememberCoroutineScope()
    val contexto = LocalContext.current
    var vozes by remember(a.idioma) { mutableStateOf<List<VozDisponivel>?>(null) }
    var fala by remember { mutableStateOf<Job?>(null) }
    var erro by remember { mutableStateOf("") }
    var genero by remember { mutableStateOf<Genero?>(null) }
    var velocidade by remember(a.velocidade) { mutableFloatStateOf(a.velocidade) }

    // Ao voltar das configurações do sistema pode haver voz nova.
    var volta by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(contexto) {
        volta++
        onPauseOrDispose { }
    }
    LaunchedEffect(a.idioma, a.haEndereco, volta) {
        if (volta == 0) return@LaunchedEffect
        vozes = try {
            app.voz.vozes(a.idioma)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    Painel("Voz") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Nota("Idioma")
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Ficha("Português", a.idioma == "pt-BR", Modifier.weight(1f)) {
                    app.guarda.mudar { if (it.idioma == "pt-BR") it else it.copy(idioma = "pt-BR", voz = "") }
                }
                Ficha("Inglês", a.idioma == "en-US", Modifier.weight(1f)) {
                    app.guarda.mudar { if (it.idioma == "en-US") it else it.copy(idioma = "en-US", voz = "") }
                }
            }
            if (a.idioma == "en-US") Nota("As mensagens do próprio aplicativo continuam em português.")
        }
        if (completo) {
            Escolha(
                "Idioma das respostas da conversa",
                listOf(Opcao("", "O mesmo da escuta"), Opcao("pt-BR", "Português"), Opcao("en-US", "Inglês")), a.idiomaResposta,
                { v -> app.guarda.mudar { it.copy(idiomaResposta = v) } },
            )
        }
        val lista = vozes
        when {
            lista == null -> Nota("Procurando as vozes do aparelho…")
            lista.isEmpty() -> Recado("Não achei vozes neste idioma. Instale uma em Configurações > Conversão de texto em voz.")
            else -> {
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Ficha("Todas", genero == null, Modifier.weight(1f)) { genero = null }
                    Ficha("Feminina", genero == Genero.FEMININA, Modifier.weight(1f)) { genero = Genero.FEMININA }
                    Ficha("Masculina", genero == Genero.MASCULINA, Modifier.weight(1f)) { genero = Genero.MASCULINA }
                }
                // A escolhida fica na lista mesmo fora do filtro, para o nome dela aparecer.
                val opcoes = listOf(Opcao("", "Automática", "A melhor voz feminina deste celular")) +
                    lista.filter { genero == null || it.genero == genero || it.id == a.voz }.map { Opcao(it.id, it.nome, detalhe(it)) } +
                    (if (a.voz.isEmpty() || lista.any { it.id == a.voz }) emptyList<Opcao>() else listOf(Opcao(a.voz, "Voz indisponível agora", "Sem ela, falo com a voz do celular")))
                Escolha("Voz", opcoes, a.voz, { id -> app.guarda.mudar { it.copy(voz = id) } })
                Nota(opcoes.first { it.id == a.voz }.detalhe)
                if (a.voz.startsWith(VOZ_DA_CASA)) Nota("O texto da resposta vai para a sua casa virar voz. Se ela não responder, falo com a voz do celular.")
                if (a.voz.startsWith(VOZ_DA_CASA)) {
                    Interruptor(
                        "Confirmar com a voz do celular", a.confirmaRapida, { v -> app.guarda.mudar { it.copy(confirmaRapida = v) } },
                        "Só as confirmações curtas, como “Luz ligada”: saem na hora, sem esperar a casa gerar o áudio. O resto continua na voz da casa.",
                    )
                }
                if (a.haEndereco.isEmpty()) Nota("Conecte a sua casa para ver também as vozes dela.")
                else if (lista.none { it.id.startsWith(VOZ_DA_CASA) }) Nota("A casa não mostrou vozes. Confira a conexão em Casa.")
            }
        }
        if (lista != null && lista.none { it.genero == Genero.FEMININA }) {
            if (lista.isNotEmpty()) {
                Recado(
                    "Não reconheci uma voz feminina neste aparelho. Ouça e escolha uma, ou instale outra em " +
                        "Configurações > Conversão de texto em voz.",
                )
            }
            Botao("Abrir as vozes do aparelho", {
                erro = if (contexto.abrir(Intent("com.android.settings.TTS_SETTINGS"))) "" else "Não achei essa tela neste aparelho. Procure por texto em voz nas Configurações."
            }, Modifier.fillMaxWidth())
        }
        Column {
            Nota("Velocidade da fala: ${(velocidade * 100).roundToInt()}%")
            Regua("Velocidade da fala", velocidade, 0.5f..2f, "${(velocidade * 100).roundToInt()} por cento", { velocidade = it }) {
                val nova = velocidade
                app.guarda.mudar { it.copy(velocidade = nova) }
            }
        }
        val falando = fala?.isActive == true
        Botao(if (falando) "Parar a amostra" else "Ouvir uma amostra", {
            if (falando) {
                fala?.cancel()
                fala = null
            } else {
                erro = ""
                app.assistente.parar()
                fala = escopo.launch {
                    try {
                        val texto = if (a.idioma == "en-US") "Hi! I am ${a.nome}. This is how I sound." else "Oi! Eu sou ${a.nome}. É assim que eu falo."
                        if (!app.voz.falar(texto, a.idioma, a.voz, velocidade)) erro = "Não consegui falar com esta voz. Escolha outra."
                        else if (app.voz.usouReserva) erro = "A casa não gerou essa voz agora. Você ouviu a do celular."
                    } finally {
                        fala = null
                    }
                }
            }
        }, Modifier.fillMaxWidth())
        Recado(erro, LocalPaleta.current.erro)
        if (completo) {
            Interruptor("Falar as respostas", a.falarRespostas, { v -> app.guarda.mudar { it.copy(falarRespostas = v) } }, "Desligado, a resposta aparece só escrita.")
            Escolha(
                "Continuar a conversa",
                listOf(0, 5, 8, 15, 30).map { s -> Opcao("$s", if (s == 0) "Não" else "Por $s segundos") },
                "${a.seguirS}",
                { v -> app.guarda.mudar { it.copy(seguirS = v.toInt()) } },
                vazio = "Por ${a.seguirS} segundos",
            )
            Nota("Depois de responder a um pedido falado, ela ouve de novo por esse tempo, sem você tocar em nada.")
            Interruptor(
                "Fechar depois do comando", a.fecharRapido, { v -> app.guarda.mudar { it.copy(fecharRapido = v) } },
                "Pediu “liga a luz” e deu certo: ela confirma, para de ouvir e a tela da chamada some. Perguntas e erros continuam na tela.",
            )
            Escolha(
                "Quando ela pergunta",
                listOf(0, 8, 12, 20, 30).map { s -> Opcao("$s", if (s == 0) "O mesmo tempo de cima" else "Espera $s segundos") },
                "${a.respostaS}",
                { v -> app.guarda.mudar { it.copy(respostaS = v.toInt()) } },
                vazio = "Espera ${a.respostaS} segundos",
            )
            Interruptor(
                "Interromper pela voz", a.interromper, { v -> app.guarda.mudar { it.copy(interromper = v) } },
                "Com “Chamar pelo nome” ligado, diga “${a.nome}, para” enquanto ela fala, ou já faça outro pedido.",
            )
            Interruptor(
                "Som ao entender o nome", a.somNome, { v -> app.guarda.mudar { it.copy(somNome = v) } },
                "Um toque curto quando você diz o nome já com o pedido.",
            )
        }
    }

    if (completo) SecaoPronuncia()

    Painel("Microfone") {
        val mic = microfone { }
        if (mic.permitido) Nota("Microfone liberado.") else {
            Nota("Sem o microfone, você ainda pode digitar.")
            Botao("Liberar o microfone", mic.pedir, Modifier.fillMaxWidth(), Tipo.PRINCIPAL, icone = Icones.Microfone)
        }
        if (completo) {
            Interruptor(
                "Ouvir sem internet", a.ouvirSemInternet, { v -> app.guarda.mudar { it.copy(ouvirSemInternet = v) } },
                "Pede ao Android para entender a fala no próprio aparelho. Pode exigir baixar o idioma.",
                habilitado = !a.ouvirPelaCasa,
            )
        }
    }

    if (completo) {
        val temCasa = a.haEndereco.isNotEmpty()
        Painel("Ouvir pela casa") {
            Nota("O celular vira um satélite do Home Assistant: a casa escreve o que você fala, com o assistente preferido dela. A voz da resposta você escolhe na lista acima.")
            Interruptor("Ouvir pela casa", a.ouvirPelaCasa, { v -> app.guarda.mudar { it.copy(ouvirPelaCasa = v) } }, "O áudio vai para a casa, e não para o serviço de voz do Android.", temCasa)
            if (!temCasa) Nota("Conecte o Home Assistant primeiro, em Casa.")
        }
    }
}

/** Vale só para o que ela diz: a tela e os pedidos continuam com a escrita certa. */
@Composable
private fun SecaoPronuncia() {
    val app = app()
    val a = ajustes()
    val escopo = rememberCoroutineScope()
    /** A linha em edição, pela escrita; "" = uma nova; null = nenhuma. */
    var editando by rememberSaveable { mutableStateOf<String?>(null) }
    var escrita by rememberSaveable { mutableStateOf("") }
    var falada by rememberSaveable { mutableStateOf("") }
    var erro by remember { mutableStateOf("") }
    var fala by remember { mutableStateOf<Job?>(null) }

    fun ouvir(texto: String) {
        fala?.cancel()
        erro = ""
        app.assistente.parar()
        fala = escopo.launch {
            if (!app.vozCrua.falar(texto, a.idioma, a.voz, a.velocidade)) erro = "Não consegui falar com esta voz."
        }
    }
    fun trocar(como: (List<Pronuncia>) -> List<Pronuncia>) = app.guarda.mudar { it.copy(pronuncias = como(it.pronuncias)) }
    fun abrir(qual: String, comEscrita: String, comFala: String) {
        editando = qual
        escrita = comEscrita
        falada = comFala
        erro = ""
    }

    Painel("Pronúncia") {
        Nota("Ensine a voz a falar uma palavra do jeito certo. Na tela, ela continua escrita como sempre." + if (a.idioma == "pt-BR") "" else " Só vale quando falo em português.")
        a.pronuncias.forEach { p ->
            Interruptor(p.escrita, p.ativa, { v -> trocar { l -> l.map { if (it.escrita == p.escrita) it.copy(ativa = v) else it } } }, "Fala: ${p.fala}")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Botao("Ouvir", { ouvir(p.fala) }, Modifier.weight(1f))
                Botao("Editar", { abrir(p.escrita, p.escrita, p.fala) }, Modifier.weight(1f))
                Botao("Apagar", {
                    trocar { l -> l.filter { it.escrita != p.escrita } }
                    if (editando == p.escrita) editando = null
                }, Modifier.weight(1f))
            }
        }
        val qual = editando
        if (qual == null) {
            if (a.pronuncias.size < MAXIMO_PRONUNCIAS) Botao("Adicionar palavra", { abrir("", "", "") }, Modifier.fillMaxWidth().testTag("pronuncia-nova"))
            else Nota("A lista chegou ao limite de $MAXIMO_PRONUNCIAS palavras.")
        } else {
            Campo(escrita, { escrita = it.take(MAXIMO_TERMO) }, "Como se escreve", Modifier.testTag("escrita"), dica = "Edith")
            Campo(falada, { falada = it.take(MAXIMO_TERMO) }, "Como se fala", Modifier.testTag("fala"), dica = "Edíti")
            Nota("Escreva como soa. O acento mostra a sílaba mais forte.")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Botao("Ouvir", { ouvir(falada) }, Modifier.weight(1f), habilitado = falada.isNotBlank())
                Botao("Cancelar", { editando = null }, Modifier.weight(1f))
                Botao("Salvar", {
                    val repetida = a.pronuncias.any { it.escrita != qual && chave(it.escrita) == chave(escrita) }
                    when {
                        chave(escrita).isEmpty() || falada.none { it.isLetterOrDigit() } -> erro = "Preencha os dois campos."
                        repetida -> erro = "Essa palavra já está na lista."
                        else -> {
                            val nova = Pronuncia(escrita, falada)
                            trocar { l -> if (qual.isEmpty()) listOf(nova) + l else l.map { if (it.escrita == qual) nova.copy(ativa = it.ativa) else it } }
                            editando = null
                            erro = ""
                        }
                    }
                }, Modifier.weight(1f), Tipo.PRINCIPAL)
            }
        }
        Recado(erro, LocalPaleta.current.erro)
    }
}

/** "Feminina · Microsoft, pela sua casa": o que é a voz e de onde ela vem. */
private fun detalhe(v: VozDisponivel) =
    listOf(v.genero.nome, v.origem, if (v.precisaInternet) "precisa de internet" else "").filter { it.isNotEmpty() }.joinToString(" · ")

@Composable
private fun Ficha(texto: String, escolhida: Boolean, modifier: Modifier, aoTocar: () -> Unit) {
    val p = LocalPaleta.current
    Box(
        modifier.heightIn(min = 48.dp).clip(Canto).background(if (escolhida) p.realce else Color.Transparent)
            .border(1.dp, if (escolhida) p.acento else p.borda, Canto)
            .selectable(selected = escolhida, role = Role.RadioButton, onClick = aoTocar).padding(10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(texto) }
}

// -- casa --------------------------------------------------------------------------

@Composable
fun SecaoCasa(completo: Boolean, pendencia: Pendencia? = null) {
    val app = app()
    val a = ajustes()
    val escopo = rememberCoroutineScope()
    var endereco by rememberSaveable { mutableStateOf(a.haEndereco) }
    var chave by remember { mutableStateOf("") }
    var temChave by remember { mutableStateOf(false) }
    var lida by remember { mutableStateOf(false) }
    var ocupado by remember { mutableStateOf(false) }
    var resultado by remember { mutableStateOf<Resultado?>(null) }
    var teste by remember { mutableStateOf<TesteCasa.Ok?>(null) }
    var remover by remember { mutableStateOf(false) }
    var entrada by remember { mutableStateOf<EntradaCasa?>(null) }

    val conferido = remember(endereco) { Enderecos.conferir(endereco) }
    val valido = conferido as? Endereco.Valido
    val mudou = a.haEndereco.isNotEmpty() && valido != null && valido.destino != Enderecos.destinoDe(a.haEndereco)

    LaunchedEffect(valido?.destino) {
        temChave = false
        val destino = valido?.destino ?: return@LaunchedEffect
        if (endereco != a.haEndereco) delay(300) // ainda digitando
        temChave = noCofre { app.cofre.tem(Segredos.CASA, destino) } == true
        lida = true
    }

    suspend fun conectar(): Boolean {
        teste = null
        if (valido == null) {
            resultado = Resultado((conferido as Endereco.Invalido).motivo)
            return false
        }
        ocupado = true
        resultado = null
        try {
            if (chave.isNotBlank()) {
                val falha = app.cofre.salvar(Segredos.CASA, valido.destino, chave.filterNot { it.isWhitespace() })
                if (falha != null) {
                    resultado = Resultado(falha)
                    return false
                }
                chave = ""
                temChave = true
            }
            val token = noCofre { app.cofre.ler(Segredos.CASA, valido.destino) }
            if (token == null) {
                resultado = Resultado("Falta a chave deste endereço. Entre no Home Assistant ou cole a chave.")
                return false
            }
            if (valido.url != a.haEndereco) {
                app.guarda.mudar { it.copy(haEndereco = valido.url, haAgente = if (mudou) "" else it.haAgente) }
                app.casa.esquecerConversa()
            }
            endereco = valido.url
            when (val r = app.casa.testar(Acesso(valido.url, token))) {
                is TesteCasa.Ok -> {
                    teste = r
                    resultado = Resultado("Conectado ao Home Assistant ${r.versao}.", true)
                    return true
                }
                is TesteCasa.Falhou -> resultado = Resultado(r.motivo)
            }
        } catch (e: FalhaCasa) {
            resultado = Resultado(e.message.orEmpty())
        } finally {
            ocupado = false
        }
        return false
    }

    entrada?.let { e ->
        PaginaEntrar(e) { codigo, motivo ->
            entrada = null
            if (codigo == null) {
                if (motivo.isNotEmpty()) resultado = Resultado(motivo)
                return@PaginaEntrar
            }
            escopo.launch {
                ocupado = true
                try {
                    // O Home Assistant não aceita duas chaves com o mesmo nome.
                    val quando = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.ROOT).format(Date())
                    chave = e.chave(codigo, "BruninhaAI, ${Build.MODEL}, $quando")
                    conectar()
                } catch (f: FalhaCasa) {
                    resultado = Resultado(f.message.orEmpty())
                } finally {
                    ocupado = false
                }
            }
        }
    }

    val pendente = chave.isNotBlank() || (endereco.isNotBlank() && endereco.trim().trimEnd('/') != a.haEndereco)
    Registrar(pendencia, pendente) { conectar() }

    Painel("Home Assistant") {
        Nota("Endereço da sua casa e uma chave criada nela. Funciona direto deste celular, sem computador no meio.")
        Campo(
            endereco,
            {
                endereco = it
                resultado = null
                teste = null
            },
            "Endereço", Modifier.testTag("endereco"), dica = "homeassistant.local:8123", tipo = Texto.ENDERECO,
        )
        if (endereco.isNotBlank() && conferido is Endereco.Invalido) Recado(conferido.motivo, LocalPaleta.current.erro)
        if (valido?.semCriptografia == true) Recado(Enderecos.AVISO_HTTP)
        if (mudou && !temChave) Recado("O endereço mudou. Por segurança, entre de novo ou cole outra chave.")
        if (lida && !temChave && !mudou && a.haEndereco.isNotEmpty() && valido != null) {
            Recado("A chave desta casa não está mais neste celular. Entre de novo para voltar a funcionar.")
        }
        if (!temChave) {
            Botao(
                if (ocupado) "Entrando…" else "Entrar no Home Assistant",
                {
                    resultado = null
                    when {
                        valido == null -> resultado = Resultado((conferido as Endereco.Invalido).motivo)
                        valido.semCriptografia && !Rede.naRedeLocal() -> resultado = Resultado("Ligue o Wi-Fi da sua casa para entrar por este endereço.")
                        else -> entrada = EntradaCasa(valido.url)
                    }
                },
                Modifier.fillMaxWidth().testTag("entrar"), Tipo.PRINCIPAL, habilitado = !ocupado,
            )
            Nota("Use o usuário e a senha da sua casa. Eu não vejo a senha: recebo só uma chave, que você pode apagar no seu perfil do Home Assistant. Se preferir, cole uma chave abaixo.")
        }
        CampoChave("Chave de acesso", chave, { chave = it }, temChave) {
            escopo.launch {
                if (noCofre { app.cofre.apagar(Segredos.CASA) } != null) temChave = false
                resultado = null
                teste = null
            }
        }
        if (!temChave) Nota("Para criar uma à mão: no Home Assistant, toque no seu nome, abra Segurança e crie um token de acesso de longa duração.")
        Botao(
            if (ocupado) "Testando…" else if (pendente) "Salvar e testar" else "Testar conexão",
            { escopo.launch { conectar() } }, Modifier.fillMaxWidth(), if (temChave || chave.isNotBlank()) Tipo.PRINCIPAL else Tipo.COMUM, habilitado = !ocupado,
        )
        Mostrar(resultado)
        if ((teste?.trancas ?: 0) > 0) {
            Recado(
                "Esta casa tem portões ou fechaduras. Pedidos que citam esses nomes são barrados aqui, mas um script ou " +
                    "apelido pode passar: não exponha nenhum ao Assist, nos assistentes de voz do Home Assistant.",
            )
        }
        if (a.haEndereco.isNotEmpty()) {
            Escolha(
                "Agente que entende os pedidos",
                listOf(Opcao("", "Automático", "O do assistente preferido da casa")) + teste?.agentes.orEmpty().map { Opcao(it.id, it.nome) },
                a.haAgente,
                { id ->
                    app.guarda.mudar { it.copy(haAgente = id) }
                    app.casa.esquecerConversa()
                },
            )
            if (teste == null) Nota("Teste a conexão para ver os agentes da casa.")
        }
        if (completo && a.haEndereco.isNotEmpty()) {
            Interruptor(
                "Avisar a casa ao ouvir", a.avisarCasa, { v -> app.guarda.mudar { it.copy(avisarCasa = v) } },
                "Permite, por exemplo, acender uma luz enquanto você fala. Só funciona com chave de administrador; com uma chave comum, nada acontece.",
            )
            if (a.avisarCasa) {
                var ouvindo by remember { mutableStateOf(a.eventoOuvindo) }
                var fim by remember { mutableStateOf(a.eventoFim) }
                Campo(ouvindo, { v ->
                    ouvindo = v.trim().take(64)
                    if (EVENTO.matches(ouvindo)) app.guarda.mudar { it.copy(eventoOuvindo = ouvindo) }
                }, "Evento ao começar a ouvir")
                Campo(fim, { v ->
                    fim = v.trim().take(64)
                    if (EVENTO.matches(fim)) app.guarda.mudar { it.copy(eventoFim = fim) }
                }, "Evento ao terminar")
                if (!EVENTO.matches(ouvindo) || !EVENTO.matches(fim)) Recado("Use só letras sem acento, números, traço e sublinhado.")
            }
            Botao("Desconectar a casa", { remover = true }, Modifier.fillMaxWidth())
        }
    }
    if (completo && a.haEndereco.isNotEmpty()) {
        SecaoReservas(a.haReservas) { v -> app.guarda.mudar { it.copy(haReservas = v) } }
    }
    if (completo) {
        Painel("Portões e fechaduras") {
            Interruptor(
                "Portão com palavra-chave", a.portaoComSenha, { v -> app.guarda.mudar { it.copy(portaoComSenha = v) } },
                "Só a frase inteira passa: abrir ou fechar o portão, o lado e a palavra-chave. Quem confere a palavra é uma automação " +
                    "sua no Home Assistant; sem ela, nada acontece. Precisa do celular desbloqueado, e a palavra não aparece na conversa.",
            )
            Nota(
                "Todos os outros pedidos que citam portões, portas, garagens e fechaduras são barrados aqui, e a IA nunca mexe neles. Um script ou apelido com " +
                    "outro nome pode passar: não exponha portões ao Assist.",
            )
        }
    }
    if (remover) {
        Confirmar("Desconectar a casa?", "O endereço e a chave serão apagados deste celular.", "Desconectar", { remover = false }, {
            escopo.launch {
                noCofre { app.cofre.apagar(Segredos.CASA) }
                app.guarda.mudar {
                    it.copy(haEndereco = "", haAgente = "", haReservas = "", ouvirPelaCasa = false, avisarCasa = false, voz = it.voz.takeUnless { v -> v.startsWith(VOZ_DA_CASA) }.orEmpty())
                }
                app.casa.esquecerConversa()
                endereco = ""
                chave = ""
                temChave = false
                teste = null
                resultado = null
            }
        })
    }
}

// -- conversa -----------------------------------------------------------------------

@Composable
fun SecaoConversa(pendencia: Pendencia? = null) {
    val app = app()
    val a = ajustes()
    val contexto = LocalContext.current
    val escopo = rememberCoroutineScope()
    val provedor = remember(a.provedor) { Provedores.de(a.provedor) }
    var endereco by rememberSaveable { mutableStateOf(a.enderecoIa) }
    var chave by remember(a.provedor) { mutableStateOf("") }
    var temChave by remember(a.provedor) { mutableStateOf(false) }
    var modelos by remember(a.provedor) { mutableStateOf<List<String>>(emptyList()) }
    var resultado by remember(a.provedor) { mutableStateOf<Resultado?>(null) }
    var ocupado by remember { mutableStateOf(false) }

    val conferido = remember(provedor, endereco) { Enderecos.conferir(provedor?.endereco(endereco).orEmpty()) }
    val valido = conferido as? Endereco.Valido
    val proprio = provedor != null && provedor.base.isEmpty()

    LaunchedEffect(a.provedor, valido?.destino) {
        temChave = false
        val destino = valido?.destino ?: return@LaunchedEffect
        if (proprio && endereco != a.enderecoIa) delay(300)
        temChave = noCofre { app.cofre.tem(Segredos.ia(a.provedor), destino) } == true
    }

    suspend fun buscar(): Boolean {
        val p = provedor ?: return true
        if (valido == null) {
            resultado = Resultado((conferido as Endereco.Invalido).motivo)
            return false
        }
        ocupado = true
        resultado = null
        try {
            if (chave.isNotBlank()) {
                val falha = app.cofre.salvar(Segredos.ia(p.id), valido.destino, chave.filterNot { it.isWhitespace() })
                if (falha != null) {
                    resultado = Resultado(falha)
                    return false
                }
                chave = ""
                temChave = true
            }
            if (proprio) {
                app.guarda.mudar { it.copy(enderecoIa = valido.url) }
                endereco = valido.url
            }
            val salva = noCofre { app.cofre.ler(Segredos.ia(p.id), valido.destino) }
            if (salva == null && p.exigeChave) {
                resultado = Resultado("Falta a chave.")
                return false
            }
            val lidos = app.ia.modelos(AcessoIa(p.id, valido.url, a.modelo, salva.orEmpty()))
            modelos = lidos
            resultado = when {
                lidos.isEmpty() -> Resultado("Conectou, mas não veio nenhum modelo. Escreva o nome do modelo abaixo.")
                a.modelo.isNotBlank() && a.modelo !in lidos -> Resultado("Conectou, mas ${a.modelo} não está na lista. Escolha outro modelo.")
                else -> Resultado("Conectado. ${lidos.size} modelos encontrados.", true)
            }
            if (a.modelo.isBlank() && lidos.isNotEmpty()) app.guarda.mudar { it.copy(modelo = lidos.first()) }
            return lidos.isNotEmpty()
        } catch (e: FalhaIa) {
            resultado = Resultado(e.message.orEmpty())
            return false
        } finally {
            ocupado = false
        }
    }

    val pendente = provedor != null &&
        (chave.isNotBlank() || (proprio && endereco.isNotBlank() && endereco.trim().trimEnd('/') != a.enderecoIa))
    Registrar(pendencia, pendente) { buscar() }

    Painel("Conversa por IA") {
        if (a.haEndereco.isNotEmpty()) {
            Interruptor(
                "Conversar pela casa", a.conversaPelaCasa, { v -> app.guarda.mudar { it.copy(conversaPelaCasa = v) } },
                "Igual ao programa do PC: quem responde é o assistente da casa, com os modelos e as reservas escolhidos em Casa. " +
                    "O provedor abaixo entra só se ela falhar.",
            )
        }
        Nota("Para conversar sobre qualquer assunto. O provedor daqui nunca aciona nada na casa.")
        Escolha(
            "Provedor",
            listOf(Opcao("", "Nenhum", "Só os pedidos da casa")) + Provedores.lista.map { Opcao(it.id, it.nome) },
            a.provedor,
            { id -> app.guarda.mudar { if (it.provedor == id) it else it.copy(provedor = id, modelo = Provedores.de(id)?.modeloSugerido.orEmpty()) } },
        )
        if (provedor != null) {
            if (provedor.ajuda.isNotEmpty()) Nota(provedor.ajuda)
            if (proprio) {
                Campo(
                    endereco,
                    {
                        endereco = it
                        resultado = null
                    },
                    "Endereço do serviço", dica = "http://192.168.1.100:11434/v1", tipo = Texto.ENDERECO,
                )
                if (endereco.isNotBlank() && conferido is Endereco.Invalido) Recado(conferido.motivo, LocalPaleta.current.erro)
                if (a.enderecoIa.isNotEmpty() && valido != null && valido.destino != Enderecos.destinoDe(a.enderecoIa) && !temChave) {
                    Recado("O endereço mudou. Se o serviço usa chave, ela precisa ser colada de novo.")
                }
            }
            if (valido?.semCriptografia == true) Recado(Enderecos.AVISO_HTTP)
            CampoChave(if (provedor.exigeChave) "Chave" else "Chave (opcional)", chave, { chave = it }, temChave) {
                escopo.launch {
                    if (noCofre { app.cofre.apagar(Segredos.ia(provedor.id)) } != null) temChave = false
                    resultado = null
                }
            }
            if (provedor.siteDaChave.isNotEmpty()) {
                Botao(
                    "Criar uma chave no site", { contexto.abrir(Intent(Intent.ACTION_VIEW, Uri.parse(provedor.siteDaChave))) },
                    Modifier.fillMaxWidth(), icone = Icones.Abrir,
                )
            }
            Botao(
                if (ocupado) "Buscando…" else if (pendente) "Salvar e buscar modelos" else "Buscar modelos",
                { escopo.launch { buscar() } }, Modifier.fillMaxWidth(), Tipo.PRINCIPAL, habilitado = !ocupado,
            )
            Mostrar(resultado)
            if (modelos.isEmpty()) {
                // O texto vive aqui: vindo só dos ajustes, o cursor pularia ao digitar.
                var modelo by remember(a.provedor) { mutableStateOf(a.modelo) }
                Campo(
                    modelo,
                    { m ->
                        modelo = m
                        app.guarda.mudar { it.copy(modelo = m.trim()) }
                    },
                    "Modelo", tipo = Texto.ENDERECO,
                )
            } else {
                Escolha("Modelo", modelos.map { Opcao(it, it) }, a.modelo, { m -> app.guarda.mudar { it.copy(modelo = m) } })
            }
        }
    }
    if (pendencia == null) SecaoReserva()
}

/** Só oferece provedor que já funciona: com a chave salva, ou que não pede chave. */
@Composable
private fun SecaoReserva() {
    val app = app()
    val a = ajustes()
    var prontos by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(a.provedor, a.enderecoIa) {
        prontos = noCofre {
            Provedores.lista.filter { p ->
                val destino = Enderecos.destinoDe(p.endereco(a.enderecoIa))
                destino != null && (!p.exigeChave || app.cofre.tem(Segredos.ia(p.id), destino))
            }.map { it.id }
        }.orEmpty()
    }
    Painel("Se o provedor falhar") {
        Nota("Ela tenta mais uma vez com este. A conversa recente também vai para ele. Para aparecer aqui, o provedor precisa ter a chave salva acima.")
        Escolha(
            "Provedor reserva",
            listOf(Opcao("", "Nenhum")) + Provedores.lista.filter { it.id in prontos || it.id == a.reserva }.map { Opcao(it.id, it.nome) },
            a.reserva,
            { id ->
                app.guarda.mudar { if (it.reserva == id) it else it.copy(reserva = id, reservaModelo = Provedores.de(id)?.modeloSugerido.orEmpty()) }
            },
        )
        if (a.reserva.isNotEmpty()) {
            var modelo by remember(a.reserva) { mutableStateOf(a.reservaModelo) }
            Campo(
                modelo,
                { m ->
                    modelo = m
                    app.guarda.mudar { it.copy(reservaModelo = m.trim()) }
                },
                "Modelo reserva", tipo = Texto.ENDERECO,
            )
            if (a.reserva == a.provedor && modelo.trim() == a.modelo) Recado("É o mesmo modelo de cima. Escolha outro para servir de reserva.")
        }
    }
}

@Composable
fun SecaoPersonalidade() {
    val app = app()
    val a = ajustes()
    Painel("Personalidade") {
        Escolha(
            "Jeito de conversar",
            listOf(
                Opcao("calorosa", "Calorosa", "Conversa com simpatia e respostas curtas"),
                Opcao("direta", "Direta", "Só o necessário"),
                Opcao("divertida", "Divertida", "Mais leve e brincalhona"),
            ),
            a.personalidade,
            { v -> app.guarda.mudar { it.copy(personalidade = v) } },
        )
    }
}

// -- no celular ---------------------------------------------------------------------

private val TRANSPARENCIAS = listOf(
    Opcao("0", "Nenhuma"), Opcao("10", "Pouca"), Opcao("35", "Média"), Opcao("60", "Muita", "O aplicativo de baixo atrapalha a leitura."),
)

@Composable
fun SecaoCelular() {
    val app = app()
    val a = ajustes()
    val contexto = LocalContext.current
    val escopo = rememberCoroutineScope()
    var volta by remember { mutableIntStateOf(0) }
    var querBolha by rememberSaveable { mutableStateOf(false) }
    var erro by remember { mutableStateOf("") }
    val assistente = remember(volta) { Sistema.eAssistente(contexto) }
    val sobrepoe = remember(volta) { Sistema.podeSobrepor(contexto) }
    // A bolha funciona mesmo sem o aviso; ele só serve para desligá-la pela barra de notificações.
    val avisos = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun ligar() {
        querBolha = false
        erro = if (Sistema.ligarBolha(contexto)) "" else "O Android não deixou ligar agora. Tente de novo."
        if (Build.VERSION.SDK_INT >= 33 &&
            contexto.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            avisos.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LifecycleResumeEffect(contexto) {
        volta++
        val conferir = if (!querBolha) null else escopo.launch {
            // O Android 8 demora a contar que a permissão foi dada.
            if (!Sistema.podeSobrepor(contexto)) delay(500)
            volta++
            if (Sistema.podeSobrepor(contexto)) ligar()
        }
        onPauseOrDispose { conferir?.cancel() }
    }

    Painel("Assistente do aparelho") {
        if (assistente) {
            Text("${a.nome} é a assistente deste celular")
            if (!Sistema.assistenteCompleto(contexto)) {
                Nota("Falta um passo para a escuta pelo nome voltar sozinha depois de reiniciar ou atualizar: toque em Trocar, escolha outro assistente e depois a BruninhaAI de novo.")
            }
        } else {
            Nota("Chame ${a.nome} pelo gesto ou botão do assistente, no lugar do assistente atual. Na próxima tela, abra o app de assistente digital e escolha BruninhaAI.")
        }
        Botao(
            if (assistente) "Trocar" else "Escolher como assistente",
            { erro = if (contexto.abrir(Sistema.intentAssistente(contexto))) "" else "Não achei essa tela neste aparelho." },
            Modifier.fillMaxWidth(), if (assistente) Tipo.COMUM else Tipo.PRINCIPAL,
        )
        if (Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
            Nota("No Samsung, para chamar pelo botão lateral: Configurações > Recursos avançados > Botão lateral > Manter pressionado > Assistente digital.")
        }
    }
    Painel("Com a tela bloqueada") {
        Interruptor(
            "Comandar a casa sem desbloquear", a.casaBloqueada,
            { v -> app.guarda.mudar { it.copy(casaBloqueada = v) } },
            "Vale para a casa e a conversa. Quem estiver com o celular na mão também consegue. Mexer no celular sempre pede o desbloqueio.",
        )
    }
    Painel("Ao chamar pelo nome") {
        Interruptor(
            "Aparecer com a tela bloqueada", a.acenderTela, { v -> app.guarda.mudar { it.copy(acenderTela = v) } },
            "A tela acende e a rede aparece quando ela ouve o nome, sem mostrar conversas antigas. A trava continua: as outras opções só surgem depois de desbloquear. Precisa de “Comandar a casa sem desbloquear” e da permissão de aparecer sobre outros aplicativos.",
        )
    }
    Painel("Sobre outros aplicativos") {
        Interruptor(
            "Botão flutuante", a.bolha && sobrepoe,
            { v ->
                if (!v) {
                    querBolha = false
                    Sistema.desligarBolha(contexto)
                } else if (Sistema.podeSobrepor(contexto)) {
                    ligar()
                } else {
                    querBolha = true
                    if (!contexto.abrir(Sistema.intentSobrepor(contexto))) {
                        querBolha = false
                        erro = "Não achei essa tela neste aparelho."
                    }
                }
            },
            "Um botão pequeno por cima dos outros aplicativos. Tocar nele abre a conversa.",
        )
        if (a.bolha && sobrepoe) EsconderAviso()
        Interruptor(
            "Mostrar a rede em outras telas", a.redeFlutuante && sobrepoe,
            { v ->
                app.guarda.mudar { it.copy(redeFlutuante = v) }
                if (v && !Sistema.podeSobrepor(contexto) && !contexto.abrir(Sistema.intentSobrepor(contexto))) {
                    erro = "Não achei essa tela neste aparelho."
                }
            },
            "Ao chamar ${a.nome} pelo nome, a rede aparece por cima do aplicativo aberto enquanto ela ouve e responde.",
        )
        Escolha("Transparência do cartão", TRANSPARENCIAS, a.transparencia.toString(), { v ->
            app.guarda.mudar { it.copy(transparencia = v.toInt()) }
        })
        Escolha(
            "Transparência do fundo", listOf(0, 15, 25, 40, 60).map { Opcao("$it", if (it == 0) "Preto cheio" else "$it%") },
            "${a.fundoChamada}", { v -> app.guarda.mudar { it.copy(fundoChamada = v.toInt()) } }, vazio = "${a.fundoChamada}%",
        )
        Nota("Quando ela aparece, a tela inteira escurece. Vale também para o botão lateral e a tela bloqueada.")
        if (!sobrepoe) {
            Nota(
                "O Android vai pedir para permitir a sobreposição. Se a opção estiver apagada, abra Informações do " +
                    "aplicativo, toque nos três pontos e em Permitir configurações restritas. Isso acontece com aplicativos instalados fora da loja.",
            )
            Botao("Abrir informações do aplicativo", { contexto.abrir(telaDoApp(contexto)) }, Modifier.fillMaxWidth())
        }
    }
    Recado(erro, LocalPaleta.current.erro)
}
