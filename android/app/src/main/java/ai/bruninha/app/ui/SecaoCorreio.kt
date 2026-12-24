package ai.bruninha.app.ui

import ai.bruninha.app.habilidades.ContaCorreio
import ai.bruninha.app.habilidades.FalhaCorreio
import ai.bruninha.app.habilidades.SENHA_CORREIO
import ai.bruninha.app.habilidades.lerServidor
import ai.bruninha.app.rede.ClienteCorreio
import ai.bruninha.app.sistema.GuardaCorreioAndroid
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun SecaoCorreio() {
    val cofre = app().cofre
    val contexto = LocalContext.current
    val escopo = rememberCoroutineScope()
    val guarda = remember { GuardaCorreioAndroid(contexto) }
    var conta by remember { mutableStateOf(guarda.conta()) }
    var senha by remember { mutableStateOf("") }
    var salva by remember { mutableStateOf(false) }
    var recado by remember { mutableStateOf("") }
    var ocupado by remember { mutableStateOf(false) }
    var versao by remember { mutableIntStateOf(0) }
    val servidor = lerServidor(conta.servidor)
    LaunchedEffect(servidor?.destino, versao) {
        val destino = servidor?.destino
        salva = destino != null && noCofre { cofre.tem(SENHA_CORREIO, destino) } == true
    }
    fun mudar(como: ContaCorreio) {
        conta = como
        guarda.salvar(como)
        recado = ""
    }

    Painel("E-mail") {
        Nota(
            "Leio remetente, assunto e data dos não lidos, sem marcar como lidos. O celular fala direto com o seu " +
                "servidor de e-mail, com criptografia; nada disso vai para a IA. Rascunhos abrem no seu aplicativo " +
                "de e-mail e quem envia é você.",
        )
        Interruptor("Ler e-mails não lidos", conta.ligado, { mudar(conta.copy(ligado = it)) })
        Campo(conta.usuario, { mudar(conta.copy(usuario = it.take(200).trim())) }, "Seu e-mail", tipo = Texto.ENDERECO)
        Campo(
            conta.servidor, { mudar(conta.copy(servidor = it.take(200).trim())) }, "Servidor IMAP",
            dica = "imap.gmail.com", tipo = Texto.ENDERECO,
        )
        if (servidor == null) Recado("Escreva só o nome do servidor, como imap.gmail.com.")
        Nota("Use uma senha de app (no Gmail: conta Google, Segurança, Senhas de app), nunca a senha da conta.")
        CampoChave("Senha de app", senha, { senha = it }, salva) {
            escopo.launch {
                noCofre { cofre.apagar(SENHA_CORREIO) }
                versao++
            }
        }
        Botao("Salvar e testar", {
            val alvo = servidor ?: return@Botao
            ocupado = true
            escopo.launch {
                try {
                    if (senha.isNotBlank()) {
                        val erro = cofre.salvar(SENHA_CORREIO, alvo.destino, senha.trim())
                        if (erro != null) {
                            recado = erro
                            return@launch
                        }
                        senha = ""
                        versao++
                    }
                    val chave = noCofre { cofre.ler(SENHA_CORREIO, alvo.destino) }
                    recado = if (chave == null) {
                        "Cole a senha de app."
                    } else {
                        val n = ClienteCorreio().naoLidos(alvo, conta.usuario, chave, 0).total
                        "Funcionou. Não lidos: $n."
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: FalhaCorreio) {
                    recado = e.message.orEmpty()
                } catch (_: Exception) {
                    recado = "Não consegui falar com o servidor de e-mail."
                } finally {
                    ocupado = false
                }
            }
        }, Modifier.fillMaxWidth(), Tipo.PRINCIPAL, !ocupado && servidor != null && conta.usuario.isNotEmpty())
        Recado(recado)
    }
}
