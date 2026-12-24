package ai.bruninha.app.sistema

import ai.bruninha.app.R
import ai.bruninha.app.TelaInicial
import ai.bruninha.app.ui.CORES
import ai.bruninha.app.ui.FUNDO
import ai.bruninha.app.ui.corDoHex
import ai.bruninha.app.ui.misturar
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.os.PersistableBundle

/**
 * O ícone segue a cor e o nome escolhidos. O Android não deixa trocar o nome do app instalado:
 * a cor troca qual activity-alias aparece, e o nome vai num atalho fixado na tela inicial.
 */
object IconeApp {
    private const val ATALHO = "icone-com-nome"
    private const val COR = "cor"
    private const val LADO = 432 // 108 dp do ícone adaptativo, a 4 px por dp

    /** Chame quando o app sair da frente: alguns launchers fecham o app ou tiram o ícone na troca. */
    fun aplicar(c: Context, nome: String, cor: String) {
        trocarCor(c, corProntaDoIcone(cor))
        atualizarAtalho(c, nome, cor)
    }

    private fun trocarCor(c: Context, nova: String) {
        val pm = c.packageManager
        val padrao = CORES.first().first
        // O azul usa o nome da tela das versões antigas: quem atualiza não perde o ícone já posto.
        fun alias(cor: String) =
            ComponentName(c.packageName, "ai.bruninha.app." + if (cor == padrao) "MainActivity" else "Icone$cor")
        fun ligado(cor: String) = when (pm.getComponentEnabledSetting(alias(cor))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> cor == padrao
            else -> false
        }
        fun mudar(cor: String, estado: Int) = pm.setComponentEnabledSetting(alias(cor), estado, PackageManager.DONT_KILL_APP)
        // Liga o novo antes de desligar os outros: se falhar, o ícone antigo continua lá.
        runCatching {
            if (!ligado(nova)) mudar(nova, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            CORES.map { it.first }.filter { it != nova && ligado(it) }
                .forEach { mudar(it, PackageManager.COMPONENT_ENABLED_STATE_DISABLED) }
        }
    }

    fun aceitaAtalho(c: Context): Boolean =
        runCatching { c.getSystemService(ShortcutManager::class.java)?.isRequestPinShortcutSupported == true }.getOrDefault(false)

    /** false = o pedido nem foi aceito. true não quer dizer criado: isso só [retorno] confirma. */
    fun pedirAtalho(c: Context, nome: String, cor: String, retorno: IntentSender): Boolean = runCatching {
        // Se o atalho já existe, o Android mantém os dados antigos no pedido; por isso atualiza antes.
        atualizarAtalho(c, nome, cor)
        c.getSystemService(ShortcutManager::class.java).requestPinShortcut(atalho(c, nome, cor), retorno)
    }.getOrDefault(false)

    /** Só mexe no atalho que já está fixado e que ficou diferente. */
    fun atualizarAtalho(c: Context, nome: String, cor: String) {
        runCatching {
            val atalhos = c.getSystemService(ShortcutManager::class.java) ?: return
            val atual = atalhos.pinnedShortcuts.firstOrNull { it.id == ATALHO } ?: return
            if (atual.shortLabel.toString() == rotuloDoIcone(nome) && atual.extras?.getString(COR) == cor) return
            atalhos.updateShortcuts(listOf(atalho(c, nome, cor)))
        }
    }

    private fun atalho(c: Context, nome: String, cor: String): ShortcutInfo {
        val rotulo = rotuloDoIcone(nome)
        return ShortcutInfo.Builder(c, ATALHO)
            .setShortLabel(rotulo)
            .setLongLabel(rotulo)
            .setIcon(Icon.createWithAdaptiveBitmap(desenhar(c, corDoHex(cor))))
            .setIntent(Intent(c, TelaInicial::class.java).setAction(Intent.ACTION_MAIN))
            .setExtras(PersistableBundle().apply { putString(COR, cor) })
            .build()
    }

    /** O desenho de res/drawable/icone.xml (android/ci/icone.py), pintado na cor exata, com o centro claro. */
    private fun desenhar(c: Context, cor: Int): Bitmap {
        val imagem = Bitmap.createBitmap(LADO, LADO, Bitmap.Config.ARGB_8888)
        val tela = Canvas(imagem)
        tela.drawColor(FUNDO)
        val meio = LADO / 2f
        fun luz(raio: Float, vararg cores: Int) = tela.drawCircle(meio, meio, raio, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(meio, meio, raio, cores, null, Shader.TileMode.CLAMP)
        })
        val limpa = cor and 0xFFFFFF
        luz(LADO * 38 / 108f, limpa or (0x66 shl 24), limpa or (0x26 shl 24), limpa)
        c.getDrawable(R.drawable.icone)?.mutate()?.apply {
            setTint(misturar(cor, -1, 0.2f))
            setBounds(0, 0, LADO, LADO)
            draw(tela)
        }
        luz(LADO * 13 / 108f, -1, misturar(cor, -1, 0.55f), limpa)
        return imagem
    }
}
