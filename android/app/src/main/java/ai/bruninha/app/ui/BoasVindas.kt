package ai.bruninha.app.ui

import ai.bruninha.app.nucleo.Fase
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val PASSOS = listOf("Nome e cor", "Voz", "Casa", "Conversa", "No celular", "Pronto")

/** Primeiro uso. Tudo tem um padrão: quem só tocar em Avançar termina com o app funcionando. */
@Composable
fun BoasVindas(aoTerminar: () -> Unit) {
    val p = LocalPaleta.current
    val escopo = rememberCoroutineScope()
    val pendencia = remember { Pendencia() }
    var passo by rememberSaveable { mutableIntStateOf(0) }
    var ocupado by remember { mutableStateOf(false) }
    val ultimo = passo == PASSOS.lastIndex

    BackHandler(enabled = passo > 0 && !ocupado) { passo-- }

    Box(Modifier.fillMaxSize().fundo(p), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Rotulo("${passo + 1} de ${PASSOS.size} · ${PASSOS[passo]}", Modifier.weight(1f).testTag("passo-$passo"))
                if (!ultimo) {
                    Botao(if (passo == 0) "Pular tudo" else "Pular", { if (passo == 0) aoTerminar() else passo++ }, habilitado = !ocupado)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PASSOS.indices.forEach { i ->
                    Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (i <= passo) p.acento else p.linha))
                }
            }
            key(passo) {
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    when (passo) {
                        0 -> {
                            Orbe(Fase.OUVINDO, 0.25f, p.cor, Modifier.size(170.dp).align(Alignment.CenterHorizontally))
                            Titulo("Como você quer me chamar?", "Este é o único passo necessário. O resto pode ficar para depois.")
                            CampoNome(pendencia)
                            SeletorCor()
                        }
                        1 -> {
                            Titulo("Escolha a minha voz", "E libere o microfone, se quiser falar comigo.")
                            SecaoVoz(completo = false)
                        }
                        2 -> {
                            Titulo("Você usa o Home Assistant?", "Com ele, eu controlo a casa. Se não usa ou não sabe o que é, toque em Pular.")
                            SecaoCasa(completo = false, pendencia = pendencia)
                        }
                        3 -> {
                            Titulo("Quer conversar comigo?", "Escolha quem responde às conversas. Você usa a sua própria chave.")
                            SecaoConversa(pendencia)
                        }
                        4 -> {
                            Titulo("Sempre à mão", "Me chame sem abrir o aplicativo.")
                            SecaoCelular()
                        }
                        else -> {
                            Orbe(Fase.FALANDO, 0f, p.cor, Modifier.size(210.dp).align(Alignment.CenterHorizontally))
                            val l = ligacoes()
                            val falta = l != null && l.faltaCasa != null && l.faltaConversa != null
                            Titulo(
                                if (falta) "Quase lá" else "Tudo pronto",
                                "Toque no microfone e fale. Dá para mudar tudo depois, em Ajustes.",
                            )
                            Text(
                                "“${if (l != null && l.faltaCasa == null) "Acende a luz da sala" else "Me conta uma curiosidade"}”",
                                Modifier.fillMaxWidth().moldura(p).padding(18.dp),
                                textAlign = TextAlign.Center, style = Letra.titulo,
                            )
                            if (l != null) {
                                val faltam = listOfNotNull(l.faltaCasa, l.faltaConversa)
                                if (faltam.isNotEmpty()) Recado("Por enquanto, ${faltam.joinToString(" e ")}. Você pode resolver em Ajustes.")
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (passo > 0) Botao("Voltar", { passo-- }, Modifier.weight(1f), habilitado = !ocupado)
                Botao(
                    if (ocupado) "Aguarde…" else if (ultimo) "Começar" else "Avançar",
                    {
                        escopo.launch {
                            ocupado = true
                            try {
                                if (pendencia.gravar?.invoke() != false) if (ultimo) aoTerminar() else passo++
                            } finally {
                                ocupado = false
                            }
                        }
                    },
                    Modifier.weight(1f).testTag("avancar"), Tipo.PRINCIPAL, habilitado = !ocupado,
                )
            }
        }
    }
}

@Composable
private fun Titulo(texto: String, explicacao: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            texto,
            Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
            style = Letra.titulo, color = LocalPaleta.current.acento,
        )
        Text(explicacao, color = LocalPaleta.current.fraco)
    }
}
