package ai.bruninha.app.ui

import ai.bruninha.app.base.Ajustes
import ai.bruninha.app.nucleo.EstadoTela
import ai.bruninha.app.nucleo.Fase
import ai.bruninha.app.nucleo.Mensagem
import ai.bruninha.app.nucleo.Origem
import ai.bruninha.app.sistema.EscutaService
import ai.bruninha.app.sistema.EstadoEscuta
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun TelaPrincipal(estado: EstadoTela, a: Ajustes, aoPaineis: () -> Unit, aoAjustes: () -> Unit) {
    TelaAcesa(estado.fase)
    val assistente = app().assistente
    val p = LocalPaleta.current
    val mic = microfone { assistente.tocarMicrofone() }
    val deitado = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val enviar: (String) -> Unit = { assistente.enviar(it) }

    BoxWithConstraints(
        Modifier.fillMaxSize().fundo(p).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        // Com o teclado aberto sobra pouca altura: a orbe e o microfone grande dão lugar à conversa.
        val altura = maxHeight
        val largura = maxWidth
        if (deitado) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(0.8f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Topo(a, aoPaineis, aoAjustes, estreito = true)
                    if (altura > 220.dp) {
                        Orbe(estado.fase, estado.nivel, if (estado.falhou) p.erro else p.cor, Modifier.weight(1f).fillMaxWidth().tocavel(a.nome, estado.fase, mic.pedir).anelDoPrazo(estado).padding(6.dp))
                    }
                    TextoEstado(estado.fase, resta = estado.resta)
                }
                Column(Modifier.weight(1.2f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Aviso(estado.aviso, assistente::fecharAviso)
                    Transcricao(estado.mensagens, estado.parcial, estado.fase == Fase.PENSANDO, a, enviar, aoAjustes, assistente::limpar, Modifier.weight(1f))
                    if (altura > 260.dp || estado.fase != Fase.ESPERA) Controles(estado.fase, mic.pedir, assistente::parar) { MaosLivres(a.porNome, aoAjustes) }
                    Digitar(enviar, estado.fase, mic.pedir)
                }
            }
        } else {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Topo(a, aoPaineis, aoAjustes)
                if (altura > 480.dp) {
                    // Sem conversa ainda, a orbe ocupa o palco.
                    val vazia = estado.mensagens.isEmpty() && estado.parcial.isEmpty()
                    val parte = (if (vazia) 0.46f else 0.38f) - if (altura < 680.dp) 0.12f else 0f
                    Orbe(estado.fase, estado.nivel, if (estado.falhou) p.erro else p.cor, Modifier.size(minOf(altura * parte, largura, 420.dp)).tocavel(a.nome, estado.fase, mic.pedir).anelDoPrazo(estado).padding(8.dp))
                }
                TextoEstado(estado.fase, resta = estado.resta)
                Aviso(estado.aviso, assistente::fecharAviso)
                if (altura > 400.dp || estado.fase != Fase.ESPERA) Controles(estado.fase, mic.pedir, assistente::parar) { MaosLivres(a.porNome, aoAjustes) }
                Transcricao(estado.mensagens, estado.parcial, estado.fase == Fase.PENSANDO, a, enviar, aoAjustes, assistente::limpar, Modifier.weight(1f))
                Digitar(enviar, estado.fase, mic.pedir)
            }
        }
    }
}

/** Tocar no orbe fala, para ou interrompe, como no PC. */
@Composable
private fun Modifier.tocavel(nome: String, fase: Fase, aoTocar: () -> Unit) = clip(CircleShape).semantics { contentDescription = "Falar com $nome" }.clickable(
    remember { MutableInteractionSource() }, indication = null, onClickLabel = acaoDoMicrofone(fase), role = Role.Button, onClick = aoTocar,
)

private fun acaoDoMicrofone(fase: Fase) = when (fase) {
    Fase.ESPERA -> "Começar a ouvir"
    Fase.OUVINDO -> "Terminar de falar"
    else -> "Interromper e falar"
}

@Composable
private fun Topo(a: Ajustes, aoPaineis: () -> Unit, aoAjustes: () -> Unit, estreito: Boolean = false) {
    val nome = a.nome
    val contexto = LocalContext.current
    val p = LocalPaleta.current
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                nome, Modifier.semantics { heading() },
                style = Letra.titulo.copy(
                    letterSpacing = if (estreito) 0.em else if (nome.length <= 12) 0.42.em else 0.1.em,
                    shadow = Shadow(p.acento.copy(alpha = 0.6f), blurRadius = with(LocalDensity.current) { 14.dp.toPx() }),
                ),
                color = p.acento, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            // Com os quatro botões ao lado, o rótulo quebraria letra por letra.
            if (!estreito) Text("INTERFACE NEURAL", color = p.fraco, style = Letra.rotulo.copy(letterSpacing = 0.05.em), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (a.haEndereco.isNotEmpty()) BotaoIcone(Icones.Casa, "Abrir a tela da casa", { abrirCasa(contexto, a.haEndereco) })
        if (a.visao) {
            val app = app()
            BotaoIcone(Icones.Camera, "Modo Visão", { app.modoVisao.ligado.value = true })
        }
        BotaoIcone(Icones.Paineis, "Painéis", aoPaineis)
        BotaoIcone(Icones.Ajustes, "Ajustes", aoAjustes)
    }
}

/**
 * A tela da casa abre fora daqui: no aplicativo oficial do Home Assistant ou, sem ele, no navegador. Dentro do app
 * ela daria acesso a portões e trancas, que aqui ficam bloqueados.
 */
private fun abrirCasa(c: Context, endereco: String) {
    val oficial = listOf("io.homeassistant.companion.android", "io.homeassistant.companion.android.minimal")
        .firstNotNullOfOrNull { c.packageManager.getLaunchIntentForPackage(it) }
    c.abrir(oficial ?: Intent(Intent.ACTION_VIEW, Uri.parse(endereco)))
}

fun textoDaFase(fase: Fase) = when (fase) {
    Fase.ESPERA -> "Em espera"
    Fase.OUVINDO -> "Ouvindo"
    Fase.PENSANDO -> "Processando"
    Fase.FALANDO -> "Falando"
}

/** Vai e volta entre aceso e quase apagado, em [ms]. */
@Composable
private fun piscando(ms: Int) = rememberInfiniteTransition(label = "estado").animateFloat(
    1f, 0.35f, infiniteRepeatable(tween(ms / 2), RepeatMode.Reverse), label = "pisca",
)

/** Os pontinhos de quando a resposta ainda não veio. */
@Composable
fun Pontinhos(nome: String) {
    val pisca = piscando(1000)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Rotulo(nome)
        Text("···", Modifier.graphicsLayer { alpha = pisca.value }.clearAndSetSemantics { }, color = LocalPaleta.current.acento)
    }
}

@Composable
fun TextoEstado(fase: Fase, modifier: Modifier = Modifier, resta: Int = 0) {
    val p = LocalPaleta.current
    val escuta by EscutaService.estado.collectAsStateWithLifecycle()
    val texto = when {
        fase == Fase.OUVINDO && resta > 0 -> "Ouvindo · continuação ${resta}s"
        fase != Fase.ESPERA -> textoDaFase(fase)
        escuta == EstadoEscuta.OUVINDO || escuta == EstadoEscuta.OCUPADA -> "Aguardando “${ajustes().nome}”"
        escuta == EstadoEscuta.ABRINDO -> "Ligando o microfone…"
        else -> textoDaFase(fase)
    }
    Row(
        // "Ouvindo" dito em voz alta entraria no microfone.
        modifier.semantics(mergeDescendants = true) { if (fase == Fase.PENSANDO) liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val pisca = if (fase == Fase.OUVINDO || fase == Fase.FALANDO) piscando(1200) else null
        Box(
            Modifier.size(8.dp).graphicsLayer { alpha = pisca?.value ?: 1f }
                .brilho(p.acento, 4.dp, 10.dp).clip(CircleShape).background(p.acento),
        )
        Rotulo(texto)
    }
}

@Composable
fun Aviso(texto: String?, aoFechar: () -> Unit) {
    if (texto == null) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Recado(texto) }
        BotaoIcone(Icones.Fechar, "Dispensar o aviso", aoFechar)
    }
}

@Composable
private fun Transcricao(
    mensagens: List<Mensagem>,
    parcial: String,
    pensando: Boolean,
    a: Ajustes,
    aoEnviar: (String) -> Unit,
    aoAjustes: () -> Unit,
    aoLimpar: () -> Unit,
    modifier: Modifier,
) {
    var confirmar by remember { mutableStateOf(false) }
    if (mensagens.isEmpty() && parcial.isEmpty()) return Vazia(a, aoEnviar, aoAjustes, modifier)
    val lista = rememberLazyListState()
    val total = mensagens.size + if (parcial.isEmpty() && !pensando) 0 else 1
    LaunchedEffect(mensagens.lastOrNull()?.id, parcial.isEmpty(), pensando) {
        if (total > 0) lista.animateScrollToItem(total - 1)
    }
    Column(modifier.fillMaxWidth().moldura(LocalPaleta.current).padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Rotulo("Transcrição", Modifier.weight(1f).semantics { heading() })
            Text(
                "Limpar",
                Modifier.clickable(role = Role.Button, onClickLabel = "Limpar a conversa") { confirmar = true }.padding(horizontal = 6.dp, vertical = 14.dp),
                color = LocalPaleta.current.fraco, style = Letra.pequena,
            )
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f, fill = false).testTag("transcricao"),
            state = lista, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(mensagens, key = { it.id }) { m -> Balao(m, a.nome, !a.falarRespostas && m.id == mensagens.last().id) }
            if (parcial.isNotEmpty()) item(key = "parcial") { Parcial(parcial) }
            else if (pensando) item(key = "pensando") { Pontinhos(a.nome) }
        }
    }
    if (confirmar) {
        Confirmar("Limpar a conversa?", "As mensagens somem da tela e eu esqueço o assunto.", "Limpar", { confirmar = false }, aoLimpar)
    }
}

/** [anunciar]: o TalkBack lê ao chegar; só quando a resposta não é falada, para não haver duas vozes. */
@Composable
fun Balao(m: Mensagem, nome: String, anunciar: Boolean) {
    val p = LocalPaleta.current
    val pessoa = m.origem == Origem.PESSOA
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { if (anunciar && !pessoa) liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Rotulo(if (pessoa) "Você" else nome, Modifier.weight(1f, fill = false), if (pessoa) p.fraco else p.acento)
            if (!pessoa) Rotulo("· ${m.origem.name}", cor = p.fraco)
        }
        SelectionContainer { Text(m.texto) }
    }
}

@Composable
fun Parcial(texto: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Rotulo("Você", cor = LocalPaleta.current.fraco)
        Text("$texto…", color = LocalPaleta.current.fraco)
    }
}

@Composable
private fun Vazia(a: Ajustes, aoEnviar: (String) -> Unit, aoAjustes: () -> Unit, modifier: Modifier) {
    val l = ligacoes()
    val temCasa = l != null && l.faltaCasa == null
    val exemplos = if (temCasa) {
        listOf("Acende a luz da sala", "Qual a temperatura da sala?", "Me conta uma curiosidade")
    } else {
        listOf("Me conta uma curiosidade", "Me dá uma ideia para o jantar", "Explica o que é um eclipse")
    }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Avisa se nada funciona ainda, ou se algo começou a ser configurado e ficou pela metade.
        val faltam = if (l == null) emptyList() else listOfNotNull(
            l.faltaCasa.takeIf { l.faltaConversa != null || a.haEndereco.isNotEmpty() },
            l.faltaConversa.takeIf { l.faltaCasa != null || a.provedor.isNotEmpty() },
        )
        if (faltam.isNotEmpty()) {
            Recado("Por enquanto, ${faltam.joinToString(" e ")}.")
            Botao("Resolver em Ajustes", aoAjustes, Modifier.fillMaxWidth(), Tipo.PRINCIPAL)
        }
        Nota("Toque no orbe ou no microfone e fale. Ou experimente:")
        exemplos.forEach { e -> Botao(e, { aoEnviar(e) }, Modifier.fillMaxWidth()) }
    }
}

/** As cápsulas embaixo do orbe. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Controles(fase: Fase, aoMicrofone: () -> Unit, aoParar: () -> Unit, mais: @Composable () -> Unit = {}) {
    val ouvindo = fase == Fase.OUVINDO
    FlowRow(
        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Botao(if (ouvindo) "ENVIAR FALA" else "FALAR", aoMicrofone, icone = Icones.Microfone, aceso = ouvindo)
        if (fase != Fase.ESPERA) Botao("PARAR", aoParar, Modifier.testTag("parar"), Tipo.PERIGO, icone = Icones.Parar)
        mais()
    }
}

/** Liga e desliga a chamada pelo nome. Na primeira vez falta baixar a voz e permitir: isso fica nos ajustes. */
@Composable
private fun MaosLivres(ligado: Boolean, aoAjustes: () -> Unit) {
    val contexto = LocalContext.current
    Botao(
        "MÃOS LIVRES",
        { if (ligado) EscutaService.desligar(contexto) else if (!EscutaService.ligar(contexto)) aoAjustes() },
        Modifier.semantics { stateDescription = if (ligado) "Ligado" else "Desligado" },
        icone = Icones.Microfone, aceso = ligado,
    )
}

/** A barra de baixo: microfone, texto e enviar. */
@Composable
fun Digitar(aoEnviar: (String) -> Unit, fase: Fase, aoMicrofone: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPaleta.current
    var texto by rememberSaveable { mutableStateOf("") }
    val enviar: () -> Unit = {
        if (texto.isNotBlank()) {
            aoEnviar(texto)
            texto = ""
        }
    }
    val barra = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(barra).background(p.vidro).border(1.dp, p.linha, barra).padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom,
    ) {
        BotaoIcone(Icones.Microfone, acaoDoMicrofone(fase), aoMicrofone, aceso = fase == Fase.OUVINDO)
        Campo(
            texto, { texto = it.take(1000) }, "Escreva um pedido", modifier.weight(1f).testTag("texto"),
            dica = "Digite um comando…", soDica = true, linhas = 4, acao = ImeAction.Send, aoConcluir = enviar, solto = true,
        )
        BotaoIcone(Icones.Enviar, "Enviar", enviar, habilitado = texto.isNotBlank())
    }
}
