package ai.bruninha.app.sistema

import ai.bruninha.app.AppBruninha
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Religa a bolha depois de reiniciar o aparelho ou atualizar o app. No Android 15+, specialUse
 * pode começar no BOOT_COMPLETED (a proibição vale para microfone, câmera, mídia, dados etc.).
 */
class InicioReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // O assistente completo religa a escuta por conta própria.
        if (!Sistema.assistenteCompleto(context)) EscutaService.lembrar(context)
        val app = context.applicationContext as AppBruninha
        if (app.guarda.ajustes.value.bolha) Sistema.ligarBolha(context)
    }
}
