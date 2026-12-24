package ai.bruninha.app.ia

import java.net.URLEncoder
import java.util.Base64

/** Para onde a conversa vai: rede própria, serviço pago ou grátis (o grátis pode guardar o que recebe). */
enum class Destino { LOCAL, ASSINATURA, GRATIS }

/** "Dados pessoais em serviços grátis" (CLOUD_FREE_ALLOW_PRIVATE) e a limpeza do que sai, como no model_guard.py do PC. */
object Privacidade {
    const val AVISO =
        "Passa a sair do celular: texto da tela, área de transferência, arquivos, e-mails e agenda, para serviços " +
            "grátis, que podem guardar ou usar esses dados."
    const val RETIDO =
        "[conteúdo privado não enviado a serviço grátis; isso só é liberado em Privacidade, em Dados pessoais em serviços grátis]"

    private val PAGOS = setOf("openai", "claude", "deepseek", "glm")

    /** [enderecoLocal]: o endereço é da rede local. Sem saber o plano, o serviço conta como grátis. */
    fun destino(provedor: String, modelo: String, enderecoLocal: Boolean): Destino {
        val m = modelo.lowercase()
        return when {
            // "modelo:cloud" num servidor da casa sai dele para a nuvem.
            enderecoLocal -> if (m.endsWith(":cloud") || m.endsWith("-cloud")) Destino.GRATIS else Destino.LOCAL
            provedor == "openrouter" ->
                if (m.isNotEmpty() && listOf(":free", "/free", "/auto").none { m.endsWith(it) }) Destino.ASSINATURA else Destino.GRATIS
            provedor in PAGOS -> Destino.ASSINATURA
            else -> Destino.GRATIS
        }
    }

    fun podeEnviarPrivado(destino: Destino, liberado: Boolean) = destino != Destino.GRATIS || liberado

    /** Para tela, arquivos, e-mail e agenda: o conteúdo já sem segredos, ou o aviso de que ficou retido. */
    fun privado(conteudo: String, destino: Destino, liberado: Boolean, meus: List<String> = emptyList()): String = when {
        !podeEnviarPrivado(destino, liberado) -> RETIDO
        destino == Destino.LOCAL -> conteudo
        else -> semSegredos(conteudo, meus)
    }

    // O "netsh wlan show profile" mostra a senha assim; ocultarSegredos não cobre.
    private val CHAVE_DO_PERFIL = Regex("""((?:key content|conte[uú]do da chave)\s*:\s*)([^\n]{1,63})""", RegexOption.IGNORE_CASE)

    /** [meus]: as chaves deste aparelho, que também saem em base64, hexadecimal e como aparecem em endereço. */
    fun semSegredos(texto: String, meus: List<String> = emptyList()): String {
        // Primeiro os invisíveis: um espaço de largura zero no meio esconderia uma chave.
        var t = texto.filter { it == '\n' || it == '\t' || (it.category != CharCategory.FORMAT && it.category != CharCategory.CONTROL) }
        for (v in meus.filter { it.length >= 8 }.flatMap(::formas).sortedByDescending { it.length }) t = t.replace(v, "[segredo oculto]")
        t = CHAVE_DO_PERFIL.replace(t) { it.groupValues[1] + "[segredo oculto]" }
        return ocultarSegredos(t)
    }

    private fun formas(valor: String): List<String> {
        val bytes = valor.encodeToByteArray()
        return listOf(
            valor,
            URLEncoder.encode(valor, "UTF-8"),
            Base64.getEncoder().withoutPadding().encodeToString(bytes),
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes),
            bytes.joinToString("") { "%02x".format(it) },
        ).distinct()
    }
}
