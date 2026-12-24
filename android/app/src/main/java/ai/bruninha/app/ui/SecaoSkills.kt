package ai.bruninha.app.ui

import ai.bruninha.app.habilidades.RegrasSkills
import ai.bruninha.app.habilidades.Skill
import ai.bruninha.app.habilidades.SkillsDaPessoa
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

/** [fonte]: endereço da pasta (content://) ou link; [ligadas]: nomes das que podem ser consultadas. */
@Composable
fun SecaoSkills(
    fonte: String,
    ligadas: Set<String>,
    aoMudarFonte: (String) -> Unit,
    aoMudarLigadas: (Set<String>) -> Unit,
    skills: SkillsDaPessoa,
) {
    val contexto = LocalContext.current
    var lista by remember { mutableStateOf<List<Skill>?>(null) }
    var lendo by remember { mutableStateOf(false) }
    var recado by remember { mutableStateOf("") }
    var link by remember(fonte) { mutableStateOf(if (fonte.startsWith("content://")) "" else fonte) }

    fun trocar(nova: String) {
        // Fonte nova: nada continua ligado sem a pessoa escolher.
        aoMudarLigadas(emptySet())
        aoMudarFonte(nova)
    }

    val pasta = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val deu = runCatching { contexto.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            if (deu.isSuccess) trocar(uri.toString()) else recado = "Não consegui guardar o acesso a essa pasta."
        }
    }

    LaunchedEffect(fonte) {
        lendo = fonte.isNotEmpty()
        lista = if (fonte.isEmpty()) emptyList() else skills.todas(reler = true)
        recado = when {
            lista == null -> "Não consegui ler. Confira a pasta ou o link."
            fonte.isNotEmpty() && lista.orEmpty().isEmpty() -> "Não achei nenhum SKILL.md aí."
            else -> ""
        }
        lendo = false
    }

    Painel("Skills que ela consulta") {
        Nota(
            "Notas suas, em arquivos SKILL.md. Os trechos ligados ao pedido vão junto na conversa para a IA configurada; " +
                "se ela é um serviço na internet, eles saem do celular. Skills de senha ou portão não podem ser ligadas.",
        )
        Botao("Escolher uma pasta", {
            try {
                pasta.launch(null)
            } catch (_: ActivityNotFoundException) {
                recado = "Este celular não tem seletor de pastas."
            }
        }, Modifier.fillMaxWidth())
        Campo(link, { link = it }, "Ou um link", dica = "https://github.com/dono/repositorio", tipo = Texto.ENDERECO)
        Nota("Só link público: do GitHub ou de um arquivo de texto.")
        Botao("Usar o link", {
            if (RegrasSkills.cru(link) == null) recado = "Use um link https." else trocar(link.trim())
        }, Modifier.fillMaxWidth(), habilitado = link.isNotBlank())
        if (fonte.isNotEmpty()) Botao("Tirar as skills", { trocar("") }, Modifier.fillMaxWidth())
        if (lendo) Nota("Lendo...")
        lista.orEmpty().forEach { s ->
            Interruptor(
                s.nome,
                s.nome in ligadas && !s.trancada,
                { sim -> aoMudarLigadas(if (sim) ligadas + s.nome else ligadas - s.nome) },
                if (s.trancada) "Fala de senha ou de portão, então não é lida." else s.sobre,
                habilitado = !s.trancada,
            )
        }
        Recado(recado)
    }
}
