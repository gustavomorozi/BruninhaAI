package ai.bruninha.app.casa

import ai.bruninha.app.base.Acesso
import ai.bruninha.app.base.FalhaCasa
import ai.bruninha.app.rede.Enderecos
import ai.bruninha.app.rede.textoLimitado
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.security.SecureRandom

/**
 * Entrar com usuário e senha na página do próprio Home Assistant, sem copiar chave. A senha fica só na página: aqui
 * chega um código de uso único, trocado por uma chave de longa duração igual à que a pessoa criaria à mão.
 */
class EntradaCasa(private val endereco: String) {
    private val estado = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

    /** A página de entrada da casa. */
    val pagina: String = Acesso(endereco, "").url("auth/authorize").newBuilder()
        .addQueryParameter("response_type", "code")
        .addQueryParameter("client_id", CLIENTE)
        .addQueryParameter("redirect_uri", VOLTA)
        .addQueryParameter("state", estado)
        .build().toString()

    sealed interface Passo {
        /** Página da casa: pode abrir. */
        data object Segue : Passo
        /** Outro lugar: não abre. */
        data object Barra : Passo
        data class Chegou(val codigo: String) : Passo
        data object Recusou : Passo
    }

    /** O que fazer com cada endereço que a página tenta abrir. */
    fun conferir(destino: String): Passo {
        val url = destino.toHttpUrlOrNull() ?: return Passo.Barra
        if (url.host == HOST) {
            val codigo = url.queryParameter("code").orEmpty()
            return if (url.queryParameter("state") == estado && codigo.isNotEmpty()) Passo.Chegou(codigo) else Passo.Recusou
        }
        return if (mesmaCasa(url)) Passo.Segue else Passo.Barra
    }

    private fun mesmaCasa(url: HttpUrl) = Enderecos.destinoDe("${url.scheme}://${url.host.let { if (':' in it) "[$it]" else it }}:${url.port}") == Enderecos.destinoDe(endereco)

    /** Troca o código pela chave de longa duração, com o [nome] que aparece no perfil do Home Assistant. @throws FalhaCasa */
    suspend fun chave(codigo: String, nome: String): String = withContext(Dispatchers.IO) {
        try {
            withTimeoutOrNull(PRAZO) {
                val sessao = formulario("auth/token", "grant_type" to "authorization_code", "code" to codigo, "client_id" to CLIENTE)
                val passe = sessao?.texto("access_token").orEmpty()
                if (passe.isEmpty()) throw FalhaCasa(FALHOU)
                try {
                    Canal.usar(Acesso(endereco, passe)) {
                        resultado("auth/long_lived_access_token", JSONObject().put("client_name", nome).put("lifespan", DIAS)) as? String
                    }?.takeIf { it.isNotEmpty() } ?: throw FalhaCasa(FALHOU)
                } finally {
                    // A sessão do navegador não serve mais: só a chave fica.
                    withContext(NonCancellable) {
                        runCatching { withTimeoutOrNull(3_000) { formulario("auth/revoke", "token" to sessao!!.texto("refresh_token")) } }
                    }
                }
            } ?: throw FalhaCasa(ErroCasa.Tipo.DEMOROU.mensagem)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ErroCasa) {
            throw FalhaCasa(if (e.tipo == ErroCasa.Tipo.CHAVE) FALHOU else e.message.orEmpty())
        } catch (e: IOException) {
            throw FalhaCasa(motivo(e).message.orEmpty())
        }
    }

    private suspend fun formulario(caminho: String, vararg campos: Pair<String, String>): JSONObject? {
        val corpo = FormBody.Builder().apply { campos.forEach { (n, v) -> add(n, v) } }.build()
        val pedido = Request.Builder().url(Acesso(endereco, "").url(caminho)).post(corpo).build()
        return pedido.executar { r -> if (r.isSuccessful) json(r.textoLimitado(100_000)) else null }
    }

    private companion object {
        /** Endereço que não existe: a volta nunca sai do aplicativo, que a intercepta. */
        const val HOST = "bruninha.invalid"
        const val CLIENTE = "https://$HOST/"
        const val VOLTA = "https://$HOST/entrou"
        const val DIAS = 3650
        const val PRAZO = 30_000L
        const val FALHOU = "O Home Assistant não liberou a entrada. Tente de novo ou cole uma chave."
    }
}
