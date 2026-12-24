package ai.bruninha.app.rede

import ai.bruninha.app.habilidades.FonteBusca
import ai.bruninha.app.habilidades.Resultado
import ai.bruninha.app.habilidades.lerResultados
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.IOException

/** DuckDuckGo na versão HTML: não precisa de chave. */
class ClienteBusca(private val base: String = "https://html.duckduckgo.com") : FonteBusca {
    override suspend fun buscar(consulta: String): List<Resultado> = withContext(Dispatchers.IO) {
        val url = "$base/html/".toHttpUrl().newBuilder()
            .addQueryParameter("q", consulta.take(200)).addQueryParameter("kl", "br-pt").build()
        val pedido = Request.Builder().url(url)
            // Com o nome padrão da biblioteca o buscador recusa.
            .header("User-Agent", "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36")
            .header("Accept-Language", "pt-BR,pt;q=0.9")
            .build()
        Rede.para(url).newCall(pedido).aguardar().use {
            // 202 é a página que pede para provar que não é robô.
            if (it.code != 200) throw IOException("erro ${it.code}")
            lerResultados(it.textoLimitado(1_500_000))
        }
    }
}
