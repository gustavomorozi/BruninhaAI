package ai.bruninha.app.habilidades

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BancosTest {
    @Test
    fun reconhecePeloNome() {
        listOf(
            "Nubank", "Itaú", "Banco do Brasil", "BB", "Bradesco Cartões", "Santander", "CAIXA Tem", "Inter", "C6 Bank",
            "PicPay", "Mercado Pago", "PagBank", "Google Wallet", "Carteira do Google", "Samsung Pay", "XP Investimentos",
            "Binance", "Wise", "gov.br", "Meu INSS", "Google Authenticator", "Bitwarden", "Senhas",
        ).forEach { assertTrue(it, Bancos.cita(it)) }
    }

    @Test
    fun reconhecePeloPacoteMesmoComNomeEstranho() {
        listOf(
            "com.nu.production", "com.itau", "br.com.bb.android", "br.com.gabba.Caixa", "br.gov.caixa.tem",
            "br.com.intermedium", "com.google.android.apps.walletnfcrel", "com.samsung.android.spay",
            "com.google.android.apps.authenticator2", "com.x8bit.bitwarden", "br.com.uol.ps.myaccount",
        ).forEach { assertTrue(it, Bancos.eh("Aplicativo", it)) }
    }

    @Test
    fun naoConfundeComOResto() {
        mapOf(
            "YouTube" to "com.google.android.youtube", "Spotify" to "com.spotify.music", "WhatsApp" to "com.whatsapp",
            "Câmera" to "com.sec.android.app.camera", "Relógio" to "com.sec.android.app.clockpackage",
            "Google Maps" to "com.google.android.apps.maps", "Netflix" to "com.netflix.mediaclient",
            "Calculadora" to "com.sec.android.app.popupcalculator", "Internet" to "com.sec.android.app.sbrowser",
        ).forEach { (nome, pacote) -> assertFalse(nome, Bancos.eh(nome, pacote)) }
    }
}
