package ai.bruninha.app.dados

import ai.bruninha.app.habilidades.GuardaDeScripts
import ai.bruninha.app.habilidades.Script
import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class GuardaScripts(contexto: Context) : GuardaDeScripts {
    private val prefs = contexto.applicationContext.getSharedPreferences("scripts", Context.MODE_PRIVATE)

    override fun ler(): List<Script> = lerScripts(runCatching { prefs.getString(CHAVE, null) }.getOrNull())

    override fun gravar(lista: List<Script>): Boolean = prefs.edit().putString(CHAVE, escreverScripts(lista)).commit()

    private companion object {
        const val CHAVE = "lista"
    }
}

/** Dado estragado não derruba o app: o que não se entende fica de fora. As travas são conferidas ao rodar. */
fun lerScripts(json: String?): List<Script> {
    val lista = try {
        JSONArray(json ?: return emptyList())
    } catch (_: JSONException) {
        return emptyList()
    }
    return (0 until lista.length()).mapNotNull { i ->
        val o = lista.optJSONObject(i) ?: return@mapNotNull null
        val nome = o.opt("nome") as? String ?: return@mapNotNull null
        val passos = o.optJSONArray("passos") ?: return@mapNotNull null
        // Um passo estragado descarta o script: rodar só o resto mudaria o que a pessoa pediu.
        val textos = (0 until passos.length()).map { (passos.opt(it) as? String).orEmpty() }
        if (nome.isBlank() || textos.isEmpty() || textos.any { it.isBlank() }) null else Script(nome, textos)
    }
}

fun escreverScripts(lista: List<Script>): String =
    JSONArray(lista.map { JSONObject().put("nome", it.nome).put("passos", JSONArray(it.passos)) }).toString()
