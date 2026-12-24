package ai.bruninha.app.ui

import ai.bruninha.app.sistema.IconeApp
import ai.bruninha.app.sistema.rotuloDoIcone
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

private const val ICONE_CRIADO = "ai.bruninha.app.ICONE_CRIADO"

/** Ícone na tela inicial com o nome e a cor escolhidos. */
@Composable
fun SecaoIcone() {
    val contexto = LocalContext.current.applicationContext
    val a = ajustes()
    var recado by remember { mutableStateOf("") }

    DisposableEffect(contexto) {
        val retorno = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                recado = "Ícone criado na tela inicial."
            }
        }
        ContextCompat.registerReceiver(contexto, retorno, IntentFilter(ICONE_CRIADO), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { contexto.unregisterReceiver(retorno) }
    }
    LaunchedEffect(a.nome, a.cor) {
        recado = ""
        IconeApp.atualizarAtalho(contexto, a.nome, a.cor)
    }

    Painel("Ícone do app") {
        Nota("Na lista de aplicativos o nome continua BruninhaAI, porque o Android não deixa trocar.")
        Botao("Criar ícone com o nome “${rotuloDoIcone(a.nome)}”", {
            val retorno = PendingIntent.getBroadcast(
                contexto, 0, Intent(ICONE_CRIADO).setPackage(contexto.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            recado = when {
                !IconeApp.aceitaAtalho(contexto) -> "A tela inicial deste celular não aceita criar ícones por aqui."
                IconeApp.pedirAtalho(contexto, a.nome, a.cor, retorno.intentSender) ->
                    "Pedido enviado. Se o celular perguntar, confirme."
                else -> "O celular não aceitou o pedido. Tente de novo."
            }
        }, Modifier.fillMaxWidth())
        Recado(recado)
        Nota(
            "O ícone do aplicativo passa para a cor pronta mais parecida quando você sai dele. " +
                "Em alguns celulares ele muda de lugar ou some da tela inicial: coloque de novo pela lista de aplicativos.",
        )
    }
}
