package ai.bruninha.app.ia

import ai.bruninha.app.base.AcessoIa
import ai.bruninha.app.base.Fala
import ai.bruninha.app.base.FalhaIa
import ai.bruninha.app.base.Inteligencia
import ai.bruninha.app.rede.Endereco
import ai.bruninha.app.rede.Enderecos
import ai.bruninha.app.rede.Rede
import ai.bruninha.app.rede.aguardar
import ai.bruninha.app.rede.textoLimitado
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException

/** OpenAI-compatível ou Anthropic. Nenhum erro leva corpo de resposta nem chave. */
class ClienteIa : Inteligencia {
    /** Modelos que recusaram responder sem raciocinar. */
    private val soRaciocinam: MutableSet<String> = ConcurrentHashMap.newKeySet()

    override suspend fun modelos(acesso: AcessoIa): List<String> = withContext(Dispatchers.IO) {
        val caminho = if (anthropic(acesso)) "models?limit=100" else "models"
        val dados = pedir(montar(acesso, caminho).build(), 6_000_000)?.optJSONArray("data") ?: throw FalhaIa(INVALIDA)
        objetos(dados)
            .mapNotNull { (it.opt("id") as? String)?.removePrefix("models/") }
            .filter { id -> id.length in 1..200 && id.none { it.isISOControl() || it.category == CharCategory.FORMAT } }
            .filterNot { NAO_CONVERSA.containsMatchIn(it) }
            .distinct()
            .sorted()
            .take(500)
    }

    override suspend fun conversar(acesso: AcessoIa, instrucoes: String, conversa: List<Fala>): String =
        withContext(Dispatchers.IO) {
            if (acesso.modelo.isBlank()) throw FalhaIa("Escolha um modelo nos ajustes, em Conversa.")
            val mensagens = alternar(conversa)
            if (mensagens.length() == 0) throw FalhaIa("Não há nada para enviar.")
            val anthropic = anthropic(acesso)
            val openRouter = acesso.provedor == "openrouter"
            val corpo = JSONObject().put("model", acesso.modelo)
            if (anthropic) {
                corpo.put("max_tokens", 1024).put("messages", mensagens)
                if (instrucoes.isNotBlank()) corpo.put("system", instrucoes)
            } else {
                // Sem temperature nem max_tokens: os modelos novos da OpenAI recusam esses campos.
                val todas = JSONArray()
                if (instrucoes.isNotBlank()) todas.put(mensagem("system", instrucoes))
                objetos(mensagens).forEach { todas.put(it) }
                corpo.put("messages", todas).put("stream", false)
            }
            // Raciocinar antes de "bom dia" leva uns 15 segundos nos modelos gratuitos; sem isso, menos de 1.
            if (openRouter && acesso.modelo !in soRaciocinam) corpo.put("reasoning", JSONObject().put("enabled", false))
            suspend fun mandar(aoRecusar: ((Int) -> Unit)?) = pedir(
                montar(acesso, if (anthropic) "messages" else "chat/completions").post(corpo.toString().toRequestBody(JSON)).build(),
                2_000_000, aoRecusar,
            )
            var codigo = 0
            val resposta = (if (openRouter) mandar { codigo = it } else mandar(null)) ?: run {
                // Há modelos que só respondem raciocinando. As outras recusas são quedas de um instante.
                if (codigo == 400 && corpo.remove("reasoning") != null) soRaciocinam += acesso.modelo
                mandar(null)
            } ?: throw FalhaIa(INVALIDA)
            val texto = if (anthropic) textoAnthropic(resposta) else textoOpenAi(resposta)
            limparResposta(texto).ifEmpty { throw FalhaIa(VAZIA) }
        }

    private fun anthropic(acesso: AcessoIa) = Provedores.de(acesso.provedor)?.anthropic == true

    private fun montar(acesso: AcessoIa, caminho: String): Request.Builder {
        // Conferida antes: o erro do OkHttp para cabeçalho inválido repetiria a chave.
        if (acesso.chave.any { it !in '!'..'~' }) {
            throw FalhaIa("A chave tem espaço, quebra de linha ou caractere inválido. Cole de novo nos ajustes.")
        }
        val base = when (val e = Enderecos.conferir(acesso.endereco)) {
            is Endereco.Valido -> e.url
            is Endereco.Invalido -> throw FalhaIa(e.motivo)
        }
        val url = "$base/$caminho".toHttpUrlOrNull() ?: throw FalhaIa("Esse endereço não é válido.")
        val pedido = Request.Builder().url(url)
        if (anthropic(acesso)) {
            pedido.header("anthropic-version", "2023-06-01")
            if (acesso.chave.isNotEmpty()) pedido.header("x-api-key", acesso.chave)
        } else if (acesso.chave.isNotEmpty()) {
            pedido.header("Authorization", "Bearer ${acesso.chave}")
        }
        return pedido
    }

    /** null = recusado de um jeito que vale tentar de novo, avisado em [aoRecusar]. Conversar não aciona nada, então pode repetir. */
    private suspend fun pedir(pedido: Request, maximo: Long, aoRecusar: ((Int) -> Unit)? = null): JSONObject? {
        val texto = try {
            Rede.para(pedido.url).newCall(pedido).aguardar().use { r ->
                if (aoRecusar != null && r.code in setOf(400, 502, 503)) {
                    aoRecusar(r.code)
                    return null
                }
                if (!r.isSuccessful) throw FalhaIa(motivo(r.code))
                r.textoLimitado(maximo)
            }
        } catch (_: InterruptedIOException) {
            throw FalhaIa("O provedor de IA demorou demais para responder.")
        } catch (_: UnknownHostException) {
            throw FalhaIa(SEM_REDE)
        } catch (_: SocketException) {
            throw FalhaIa(SEM_REDE)
        } catch (_: SSLException) {
            throw FalhaIa("Não consegui abrir uma conexão segura com o provedor de IA.")
        } catch (_: IOException) {
            throw FalhaIa("Não consegui receber a resposta do provedor de IA.")
        }
        // runCatching também segura o estouro de pilha de um JSON aninhado demais.
        return runCatching { JSONObject(texto) }.getOrNull() ?: throw FalhaIa(INVALIDA)
    }

    private fun motivo(codigo: Int) = when (codigo) {
        401, 403 -> "O provedor de IA recusou a chave. Confira nos ajustes, em Conversa."
        402 -> "A conta no provedor de IA está sem crédito."
        404 -> "Não encontrado: o modelo não existe nesse provedor ou o endereço está errado."
        429 -> "Você atingiu o limite de uso do provedor de IA. Espere um pouco."
        in 300..399 -> "O endereço do provedor de IA está errado: ele mandou para outro lugar."
        in 500..599 -> "O provedor de IA está fora do ar no momento."
        else -> "O provedor de IA recusou o pedido (erro $codigo). Confira o modelo e a chave."
    }

    private fun textoOpenAi(resposta: JSONObject): String {
        val escolha = resposta.optJSONArray("choices")?.optJSONObject(0) ?: throw FalhaIa(VAZIA)
        val mensagem = escolha.optJSONObject("message") ?: throw FalhaIa(VAZIA)
        val texto = when (val c = mensagem.opt("content")) {
            is String -> c
            is JSONArray -> blocosDeTexto(c)
            else -> ""
        }
        if (texto.isBlank()) {
            val recusou = !(mensagem.opt("refusal") as? String).isNullOrBlank() ||
                escolha.opt("finish_reason") == "content_filter"
            throw FalhaIa(if (recusou) RECUSA else VAZIA)
        }
        return texto
    }

    private fun textoAnthropic(resposta: JSONObject): String {
        if (resposta.opt("stop_reason") == "refusal") throw FalhaIa(RECUSA)
        val blocos = resposta.optJSONArray("content") ?: throw FalhaIa(VAZIA)
        return blocosDeTexto(blocos).ifBlank { throw FalhaIa(VAZIA) }
    }

    private fun blocosDeTexto(blocos: JSONArray) = objetos(blocos)
        .filter { it.opt("type") == "text" }
        .mapNotNull { it.opt("text") as? String }
        .joinToString("\n")

    /** Começa pela pessoa e alterna os papéis (a Anthropic exige): falas seguidas viram uma. */
    private fun alternar(conversa: List<Fala>): JSONArray {
        val juntas = mutableListOf<Fala>()
        for (f in conversa) {
            val texto = if (f.daPessoa) ocultarSegredos(f.texto) else f.texto
            val ultima = juntas.lastOrNull()
            when {
                texto.isBlank() || (ultima == null && !f.daPessoa) -> Unit
                ultima?.daPessoa == f.daPessoa -> juntas[juntas.lastIndex] = Fala(f.daPessoa, "${ultima.texto}\n$texto")
                else -> juntas += Fala(f.daPessoa, texto)
            }
        }
        return JSONArray().apply { juntas.forEach { put(mensagem(if (it.daPessoa) "user" else "assistant", it.texto)) } }
    }

    private fun mensagem(papel: String, texto: String) = JSONObject().put("role", papel).put("content", texto)

    private fun objetos(lista: JSONArray) = (0 until lista.length()).mapNotNull { lista.optJSONObject(it) }

    private companion object {
        val JSON = "application/json".toMediaType()
        val NAO_CONVERSA =
            Regex("embed|whisper|transcribe|tts|image|dall-?e|moderation|audio|realtime|rerank", RegexOption.IGNORE_CASE)
        const val SEM_REDE = "Não consegui conectar ao provedor de IA. Confira a internet e o endereço."
        const val INVALIDA = "O provedor de IA mandou uma resposta que não consegui entender."
        const val VAZIA = "O provedor de IA respondeu vazio. Tente de novo ou troque de modelo."
        const val RECUSA = "O provedor de IA se recusou a responder a isso."
    }
}
