package ai.bruninha.app.ui

import ai.bruninha.app.base.Ajustes
import ai.bruninha.app.nucleo.EstadoTela
import ai.bruninha.app.nucleo.Fase
import ai.bruninha.app.nucleo.Mensagem
import ai.bruninha.app.nucleo.Origem
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun TelaPrincipal(estado: EstadoTela, a: Ajustes, aoAjustes: () -> Unit) {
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
                    Topo(a.nome, estado.mensagens.isNotEmpty(), assistente::limpar, aoAjustes)
                    if (altura > 220.dp) {
                        Orbe(estado.fase, estado.nivel, p.cor, Modifier.weight(1f).fillMaxWidth().padding(6.dp))
                    }
                    TextoEstado(estado.fase)
                }
                Column(Modifier.weight(1.2f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Aviso(estado.aviso, assistente::fecharAviso)
                    Transcricao(estado.mensagens, estado.parcial, a, enviar, aoAjustes, Modifier.weight(1f))
                    if (altura > 260.dp || estado.fase != Fase.ESPERA) Controles(estado.fase, estado.nivel, mic.pedir, assistente::parar, 64.dp)
                    Digitar(enviar)
                }
            }
        } else {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Topo(a.nome, estado.mensagens.isNotEmpty(), assistente::limpar, aoAjustes)
                if (altura > 480.dp) {
                    // Sem conversa ainda, a orbe ocupa o palco.
                    val vazia = estado.mensagens.isEmpty() && estado.parcial.isEmpty()
                    val parte = (if (vazia) 0.36f else 0.28f) - if (altura < 680.dp) 0.08f else 0f
                    Orbe(estado.fase, estado.nivel, p.cor, Modifier.size(minOf(altura * parte, largura, 380.dp)))
                }
                TextoEstado(estado.fase)
                Aviso(estado.aviso, assistente::fecharAviso)
                Transcricao(estado.mensagens, estado.parcial, a, enviar, aoAjustes, Modifier.weight(1f))
                if (altura > 400.dp || estado.fase != Fase.ESPERA) {
                    Controles(estado.fase, estado.nivel, mic.pedir, assistente::parar, 84.dp)
                }
                Digitar(enviar)
            }
        }
    }
}

@Composable
private fun Topo(nome: String, temConversa: Boolean, aoLimpar: () -> Unit, aoAjustes: () -> Unit) {
    var confirmar by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            nome, Modifier.weight(1f).semantics { heading() }, style = Letra.titulo,
            color = LocalPaleta.current.acento, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (temConversa) BotaoIcone(Icones.Lixeira, "Limpar a conversa", { confirmar = true })
        BotaoIcone(Icones.Ajustes, "Ajustes", aoAjustes)
    }
    if (confirmar) {
        Confirmar("Limpar a conversa?", "As mensagens somem da tela e eu esqueço o assunto.", "Limpar", { confirmar = false }, aoLimpar)
    }
}

fun textoDaFase(fase: Fase) = when (fase) {
    Fase.ESPERA -> "Em espera"
    Fase.OUVINDO -> "Ouvindo…"
    Fase.PENSANDO -> "Pensando…"
    Fase.FALANDO -> "Falando…"
}

@Composable
fun TextoEstado(fase: Fase, modifier: Modifier = Modifier) {
    val p = LocalPaleta.current
    Row(
        modifier.semantics(mergeDescendants = true) { if (fase != Fase.FALANDO) liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (fase == Fase.ESPERA) p.fraco else p.acento))
        Rotulo(textoDaFase(fase))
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
    a: Ajustes,
    aoEnviar: (String) -> Unit,
    aoAjustes: () -> Unit,
    modifier: Modifier,
) {
    if (mensagens.isEmpty() && parcial.isEmpty()) return Vazia(a, aoEnviar, aoAjustes, modifier)
    val lista = rememberLazyListState()
    val total = mensagens.size + if (parcial.isEmpty()) 0 else 1
    LaunchedEffect(mensagens.lastOrNull()?.id, parcial.isEmpty()) {
        if (total > 0) lista.animateScrollToItem(total - 1)
    }
    LazyColumn(
        modifier.fillMaxWidth().moldura(LocalPaleta.current).padding(horizontal = 16.dp, vertical = 12.dp).testTag("transcricao"),
        state = lista,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(mensagens, key = { it.id }) { m -> Balao(m, a.nome, !a.falarRespostas && m.id == mensagens.last().id) }
        if (parcial.isNotEmpty()) item(key = "parcial") { Parcial(parcial) }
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
        Nota("Toque no microfone e fale, ou experimente:")
        exemplos.forEach { e -> Botao(e, { aoEnviar(e) }, Modifier.fillMaxWidth()) }
    }
}

/** O microfone fica sempre no mesmo lugar; PARAR aparece ao lado ou, sem espaço para a letra, em cima. */
@Composable
fun Controles(fase: Fase, nivel: Float, aoMicrofone: () -> Unit, aoParar: () -> Unit, tamanho: Dp) {
    val ativo = fase != Fase.ESPERA
    // Largura folgada da palavra PARAR no tamanho de letra escolhido, com as margens do botão.
    val palavra = 28.dp + 56.dp * LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val lado = (maxWidth - tamanho - 12.dp) / 2
        val cabe = lado >= palavra
        val icone = if (lado >= palavra + 28.dp) Icones.Parar else null
        Column {
            if (ativo && !cabe) Botao("PARAR", aoParar, Modifier.fillMaxWidth().testTag("parar"), Tipo.PERIGO, icone = Icones.Parar)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                BotaoMicrofone(fase, nivel, aoMicrofone, tamanho)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (ativo && cabe) Botao("PARAR", aoParar, Modifier.testTag("parar"), Tipo.PERIGO, icone = icone)
                }
            }
        }
    }
}

@Composable
private fun BotaoMicrofone(fase: Fase, nivel: Float, aoTocar: () -> Unit, tamanho: Dp) {
    val p = LocalPaleta.current
    val ouvindo = fase == Fase.OUVINDO
    Box(
        Modifier.padding(6.dp).size(tamanho)
            .drawBehind {
                if (ouvindo) drawCircle(p.cor, size.minDimension / 2 * (1f + 0.28f * nivel.coerceIn(0f, 1f)), alpha = 0.35f)
            }
            .clip(CircleShape).background(if (ouvindo) p.cor else p.realce).border(2.dp, p.acento, CircleShape)
            .clickable(role = Role.Button, onClick = aoTocar),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icones.Microfone,
            when (fase) {
                Fase.ESPERA -> "Falar"
                Fase.OUVINDO -> "Terminar de falar"
                else -> "Interromper e falar"
            },
            Modifier.size(tamanho * 0.42f), tint = if (ouvindo) p.sobreCor else p.texto,
        )
    }
}

@Composable
fun Digitar(aoEnviar: (String) -> Unit, modifier: Modifier = Modifier) {
    var texto by rememberSaveable { mutableStateOf("") }
    val enviar: () -> Unit = {
        if (texto.isNotBlank()) {
            aoEnviar(texto)
            texto = ""
        }
    }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        Campo(
            texto, { texto = it.take(1000) }, "Escreva um pedido", Modifier.weight(1f).testTag("texto"),
            dica = "Digite um pedido…", soDica = true, linhas = 4, acao = ImeAction.Send, aoConcluir = enviar,
        )
        BotaoIcone(Icones.Enviar, "Enviar", enviar, habilitado = texto.isNotBlank())
    }
}
