package ai.bruninha.app

import ai.bruninha.app.sistema.Sistema
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AssistenteCompletoTest {
    private val aparelho = InstrumentationRegistry.getInstrumentation()

    private fun shell(comando: String) =
        ParcelFileDescriptor.AutoCloseInputStream(aparelho.uiAutomation.executeShellCommand(comando)).use {
            it.readBytes().decodeToString().trim()
        }

    /** Escolhida como assistente, o Android a mantém de pé, sem mexer no reconhecedor que os outros aplicativos usam. */
    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun viraAssistenteCompletoSemTrocarOReconhecedor() {
        val c = aparelho.targetContext
        val antes = shell("settings get secure voice_recognition_service")
        shell("cmd role add-role-holder android.app.role.ASSISTANT ${c.packageName}")
        val prazo = SystemClock.elapsedRealtime() + 15_000
        while (!Sistema.assistenteCompleto(c) && SystemClock.elapsedRealtime() < prazo) Thread.sleep(200)
        assertTrue("o Android não aceitou o serviço", Sistema.assistenteCompleto(c))
        assertEquals(antes, shell("settings get secure voice_recognition_service"))
    }
}
