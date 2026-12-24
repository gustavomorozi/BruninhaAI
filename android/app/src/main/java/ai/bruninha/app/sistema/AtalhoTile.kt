package ai.bruninha.app.sistema

import ai.bruninha.app.AppBruninha
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Atalho nas Configurações rápidas para falar com o assistente. */
class AtalhoTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked && !(application as AppBruninha).guarda.ajustes.value.casaBloqueada) unlockAndRun(::abrir) else abrir()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun abrir() {
        Sistema.marcarToque()
        val intent = Intent(this, AssistenteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
