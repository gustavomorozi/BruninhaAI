package ai.bruninha.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

val Canto = RoundedCornerShape(12.dp)
val Capsula = RoundedCornerShape(24.dp)

/** Atrás da [moldura], que é vidro: segura o que está no aplicativo de baixo, como a pessoa escolheu. */
@Composable
fun Modifier.fundoDoPainel(p: Paleta, raio: Dp = 22.dp): Modifier =
    clip(RoundedCornerShape(raio)).background(p.painel.copy(alpha = 1 - ajustes().transparencia / 100f))

/** Painel do HUD: linha fina em volta e dois cantos acesos. */
fun Modifier.moldura(p: Paleta, raio: Dp = 14.dp, vidro: Color = p.vidro): Modifier {
    val forma = RoundedCornerShape(raio)
    return clip(forma).background(vidro).background(
        Brush.linearGradient(0f to p.acento.copy(alpha = 0.07f), 0.45f to Color.Transparent),
    ).border(1.dp, p.linha, forma).drawWithCache {
        val m = 1.dp.toPx()
        val r = raio.toPx()
        val ponta = r + 8.dp.toPx()
        val canto = Path().apply {
            moveTo(m, ponta)
            lineTo(m, r)
            arcTo(Rect(m, m, 2 * r - m, 2 * r - m), 180f, 90f, false)
            lineTo(ponta, m)
        }
        val traco = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
        onDrawBehind {
            drawPath(canto, p.acento, style = traco)
            rotate(180f) { drawPath(canto, p.acento, style = traco) }
        }
    }
}

@Composable
fun Painel(titulo: String, modifier: Modifier = Modifier, conteudo: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().moldura(LocalPaleta.current).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (titulo.isNotEmpty()) Rotulo(titulo, Modifier.semantics { heading() })
        conteudo()
    }
}

@Composable
fun Rotulo(texto: String, modifier: Modifier = Modifier, cor: Color = LocalPaleta.current.acento) {
    Text(texto.uppercase(), modifier, color = cor, style = Letra.rotulo)
}

@Composable
fun Nota(texto: String, modifier: Modifier = Modifier, cor: Color = LocalPaleta.current.fraco) {
    Text(texto, modifier, color = cor, style = Letra.pequena)
}

/** Resultado ou atenção: o TalkBack lê quando aparece ou muda. */
@Composable
fun Recado(texto: String, cor: Color = LocalPaleta.current.alerta) {
    if (texto.isEmpty()) return
    Text(
        texto,
        Modifier.fillMaxWidth().clip(Canto).background(cor.copy(alpha = 0.10f)).border(1.dp, cor.copy(alpha = 0.45f), Canto)
            .padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        color = cor, style = Letra.pequena,
    )
}

enum class Tipo { COMUM, PRINCIPAL, PERIGO }

@Composable
fun Botao(
    texto: String,
    aoTocar: () -> Unit,
    modifier: Modifier = Modifier,
    tipo: Tipo = Tipo.COMUM,
    habilitado: Boolean = true,
    icone: ImageVector? = null,
    /** Aceso: preenchido e com brilho, como os modos ligados no PC. */
    aceso: Boolean = false,
) {
    val p = LocalPaleta.current
    val toque = remember { MutableInteractionSource() }
    val apertado by toque.collectIsPressedAsState()
    val cheio = tipo == Tipo.PRINCIPAL || (tipo == Tipo.COMUM && (aceso || apertado))
    val fundo = when {
        cheio -> p.cor
        tipo == Tipo.COMUM -> Color.Black.copy(alpha = 0.45f)
        else -> p.perigo
    }
    val tinta = if (cheio) p.sobreCor else Color.White
    Row(
        modifier.alpha(if (habilitado) 1f else 0.5f).heightIn(min = 48.dp)
            .then(if (habilitado && (cheio || tipo == Tipo.PERIGO)) Modifier.brilho(if (cheio) p.acento.copy(alpha = 0.6f) else fundo.copy(alpha = 0.6f), 24.dp) else Modifier)
            .clip(Capsula).background(fundo)
            .border(1.dp, if (tipo == Tipo.PERIGO) fundo else p.acento, Capsula)
            .clickable(toque, LocalIndication.current, enabled = habilitado, role = Role.Button, onClick = aoTocar)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icone != null) Icon(icone, null, Modifier.size(20.dp), tint = tinta)
        Text(texto, color = tinta, style = Letra.pequena, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
fun BotaoIcone(
    icone: ImageVector,
    descricao: String,
    aoTocar: () -> Unit,
    modifier: Modifier = Modifier,
    habilitado: Boolean = true,
    aceso: Boolean = false,
) {
    val p = LocalPaleta.current
    Box(
        modifier.alpha(if (habilitado) 1f else 0.45f).size(48.dp)
            .then(if (aceso) Modifier.brilho(p.acento.copy(alpha = 0.6f), 12.dp).clip(Canto).background(p.cor) else Modifier.clip(Canto))
            .border(1.dp, if (aceso) p.acento else p.linha, Canto)
            .clickable(enabled = habilitado, role = Role.Button, onClick = aoTocar),
        contentAlignment = Alignment.Center,
    ) { Icon(icone, descricao, Modifier.size(22.dp), tint = if (aceso) p.sobreCor else p.texto) }
}

enum class Texto { COMUM, ENDERECO, SEGREDO }

/** Com [soDica] o rótulo não aparece, mas continua sendo lido pelo TalkBack. */
@Composable
fun Campo(
    valor: String,
    aoMudar: (String) -> Unit,
    rotulo: String,
    modifier: Modifier = Modifier,
    dica: String = "",
    tipo: Texto = Texto.COMUM,
    soDica: Boolean = false,
    linhas: Int = 1,
    acao: ImeAction = ImeAction.Done,
    aoConcluir: (() -> Unit)? = null,
    estilo: TextStyle = Letra.corpo,
    /** Sem moldura, para ficar dentro de uma barra. */
    solto: Boolean = false,
) {
    val p = LocalPaleta.current
    BasicTextField(
        value = valor,
        onValueChange = aoMudar,
        modifier = if (soDica) modifier.semantics { contentDescription = rotulo } else modifier,
        textStyle = estilo.copy(color = p.texto),
        cursorBrush = SolidColor(p.acento),
        singleLine = linhas == 1,
        maxLines = linhas,
        visualTransformation = if (tipo == Texto.SEGREDO) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            capitalization = if (tipo == Texto.COMUM) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
            autoCorrectEnabled = tipo == Texto.COMUM,
            keyboardType = when (tipo) {
                Texto.COMUM -> KeyboardType.Text
                Texto.ENDERECO -> KeyboardType.Uri
                Texto.SEGREDO -> KeyboardType.Password
            },
            imeAction = acao,
        ),
        keyboardActions = if (aoConcluir == null) KeyboardActions.Default else KeyboardActions(onAny = { aoConcluir() }),
        decorationBox = { dentro ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!soDica) Text(rotulo, style = Letra.pequena, color = p.fraco)
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .then(if (solto) Modifier else Modifier.clip(Canto).background(Color.Black.copy(alpha = 0.45f)).border(1.dp, p.linha, Canto))
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (valor.isEmpty() && dica.isNotEmpty()) Text(dica, color = p.fraco, style = estilo)
                    dentro()
                }
            }
        },
    )
}

/** Campo de chave. A já salva nunca aparece: só dá para trocar ou apagar. */
@Composable
fun CampoChave(rotulo: String, valor: String, aoMudar: (String) -> Unit, salva: Boolean, aoApagar: () -> Unit) {
    var trocar by remember(salva) { mutableStateOf(false) }
    var confirmar by remember { mutableStateOf(false) }
    TelaSegura()
    if (salva && !trocar) {
        val p = LocalPaleta.current
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(rotulo, style = Letra.pequena, color = p.fraco)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icones.Certo, null, Modifier.size(20.dp), tint = p.acento)
                Text("Chave salva")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Botao("Trocar", { trocar = true }, Modifier.weight(1f))
                Botao("Apagar", { confirmar = true }, Modifier.weight(1f))
            }
        }
    } else {
        Campo(valor, aoMudar, rotulo, Modifier.testTag("chave"), dica = "Cole aqui", tipo = Texto.SEGREDO)
        if (salva) {
            Botao("Manter a chave salva", {
                aoMudar("")
                trocar = false
            })
        }
    }
    if (confirmar) {
        Confirmar("Apagar a chave?", "Para usar de novo, será preciso colar a chave outra vez.", "Apagar", { confirmar = false }, aoApagar)
    }
}

@Composable
fun Interruptor(
    titulo: String,
    ligado: Boolean,
    aoMudar: (Boolean) -> Unit,
    descricao: String = "",
    habilitado: Boolean = true,
) {
    val p = LocalPaleta.current
    Row(
        Modifier.fillMaxWidth().alpha(if (habilitado) 1f else 0.55f).heightIn(min = 48.dp).clip(Canto)
            .toggleable(ligado, enabled = habilitado, role = Role.Switch, onValueChange = aoMudar).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(titulo)
            if (descricao.isNotEmpty()) Nota(descricao)
        }
        Canvas(Modifier.size(46.dp, 26.dp).then(if (ligado) Modifier.brilho(p.acento.copy(alpha = 0.5f), 13.dp, 12.dp) else Modifier)) {
            val r = size.height / 2
            val traco = 1.5.dp.toPx()
            val dentro = Offset(traco / 2, traco / 2)
            val area = Size(size.width - traco, size.height - traco)
            if (ligado) drawRoundRect(p.cor, dentro, area, CornerRadius(r))
            drawRoundRect(if (ligado) p.cor else p.borda, dentro, area, CornerRadius(r), style = Stroke(traco))
            drawCircle(if (ligado) p.sobreCor else p.fraco, r * 0.58f, Offset(if (ligado) size.width - r else r, r))
        }
    }
}

data class Opcao(val id: String, val nome: String, val detalhe: String = "")

/** Lista que abre no lugar; com muitos itens ganha um filtro. */
@Composable
fun Escolha(rotulo: String, opcoes: List<Opcao>, atual: String, aoEscolher: (String) -> Unit, vazio: String = "Escolher") {
    val p = LocalPaleta.current
    var aberta by remember { mutableStateOf(false) }
    var filtro by remember { mutableStateOf("") }
    val nome = opcoes.firstOrNull { it.id == atual }?.nome ?: atual.ifEmpty { vazio }
    Column(Modifier.fillMaxWidth().clip(Canto).border(1.dp, p.borda, Canto)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .semantics { stateDescription = if (aberta) "Aberta" else "Fechada" }
                .clickable(role = Role.DropdownList) { aberta = !aberta }
                .padding(horizontal = 14.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(rotulo, style = Letra.pequena, color = p.fraco)
                Text(nome)
            }
            Icon(Icones.Baixo, null, Modifier.size(20.dp), tint = p.acento)
        }
        if (aberta) {
            if (opcoes.size > 12) {
                Campo(
                    filtro, { filtro = it }, "Filtrar a lista", Modifier.padding(horizontal = 10.dp),
                    dica = "Filtrar", tipo = Texto.ENDERECO, soDica = true,
                )
            }
            val lista = opcoes.filter { filtro.isBlank() || it.nome.contains(filtro.trim(), ignoreCase = true) }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                items(lista) { o ->
                    val escolhida = o.id == atual
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .background(if (escolhida) p.realce else Color.Transparent)
                            .selectable(selected = escolhida, role = Role.RadioButton) {
                                aberta = false
                                filtro = ""
                                aoEscolher(o.id)
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(o.nome)
                            if (o.detalhe.isNotEmpty()) Nota(o.detalhe)
                        }
                        if (escolhida) Icon(Icones.Certo, null, Modifier.size(20.dp), tint = p.acento)
                    }
                }
            }
        }
    }
}

@Composable
fun Confirmar(
    titulo: String,
    texto: String,
    acao: String,
    aoFechar: () -> Unit,
    aoConfirmar: () -> Unit,
    tipo: Tipo = Tipo.PERIGO,
) {
    Dialog(onDismissRequest = aoFechar) {
        Column(
            Modifier.fillMaxWidth().moldura(LocalPaleta.current).verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(titulo, Modifier.semantics { heading() }, style = Letra.titulo, color = LocalPaleta.current.acento)
            Text(texto)
            Botao(acao, {
                aoFechar()
                aoConfirmar()
            }, Modifier.fillMaxWidth().testTag("confirmar"), tipo)
            Botao("Cancelar", aoFechar, Modifier.fillMaxWidth())
        }
    }
}
