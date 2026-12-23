package ai.bruninha.app.sistema

import ai.bruninha.app.AppBruninha
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/** O que depende do sistema: assistente digital do aparelho e botão sobre outros apps. */
object Sistema {
    fun eAssistente(c: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            return c.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)
        }
        val atual = runCatching { Settings.Secure.getString(c.contentResolver, "assistant") }.getOrNull()
        return atual?.let { ComponentName.unflattenFromString(it) }?.packageName == c.packageName
    }

    /** ROLE_ASSISTANT não aceita pedido direto: a pessoa escolhe na tela do sistema. */
    fun intentAssistente(c: Context): Intent =
        listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
            .map { Intent(it) }
            .firstOrNull { it.resolveActivity(c.packageManager) != null }
            ?: Intent(Settings.ACTION_SETTINGS)

    fun podeSobrepor(c: Context): Boolean = Settings.canDrawOverlays(c)

    fun intentSobrepor(c: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}"))

    /** false = sem permissão de sobrepor, ou o Android não deixou iniciar agora. */
    fun ligarBolha(c: Context): Boolean {
        if (!podeSobrepor(c)) return false
        (c.applicationContext as AppBruninha).guarda.mudar { it.copy(bolha = true) }
        return try {
            c.startForegroundService(Intent(c, BolhaService::class.java))
            true
        } catch (_: Exception) {
            false // ForegroundServiceStartNotAllowedException
        }
    }

    /**
     * Só muda a preferência: o serviço a observa e para sozinho. stopService logo depois de ligar,
     * antes do startForeground, derrubaria o app.
     */
    fun desligarBolha(c: Context) {
        (c.applicationContext as AppBruninha).guarda.mudar { it.copy(bolha = false) }
    }
}
