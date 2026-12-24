package ai.bruninha.app.rede

import ai.bruninha.app.habilidades.DiaTempo
import ai.bruninha.app.habilidades.FonteTempo
import ai.bruninha.app.habilidades.Previsao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Open-Meteo, sem chave. Só o nome da cidade sai do aparelho. */
class ClienteTempo(
    private val busca: String = "https://geocoding-api.open-meteo.com",
    private val previsao: String = "https://api.open-meteo.com",
) : FonteTempo {
    override suspend fun prever(cidade: String): Previsao? = withContext(Dispatchers.IO) {
        try {
            val lugar = pegar(
                "$busca/v1/search".toHttpUrl().newBuilder()
                    .addQueryParameter("name", cidade.substringBefore(',').trim().take(80))
                    .addQueryParameter("count", "1").addQueryParameter("language", "pt").build(),
            ).optJSONArray("results")?.optJSONObject(0) ?: return@withContext null
            val tudo = pegar(
                "$previsao/v1/forecast".toHttpUrl().newBuilder()
                    .addQueryParameter("latitude", lugar.getDouble("latitude").toString())
                    .addQueryParameter("longitude", lugar.getDouble("longitude").toString())
                    .addQueryParameter("current", "temperature_2m")
                    .addQueryParameter("daily", "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max")
                    .addQueryParameter("timezone", "auto").addQueryParameter("forecast_days", "9").build(),
            )
            val d = tudo.getJSONObject("daily")
            val datas = d.getJSONArray("time")
            val dias = (0 until datas.length()).map { i ->
                DiaTempo(
                    LocalDate.parse(datas.getString(i)),
                    d.getJSONArray("weather_code").getInt(i),
                    d.getJSONArray("temperature_2m_max").getDouble(i),
                    d.getJSONArray("temperature_2m_min").getDouble(i),
                    d.optJSONArray("precipitation_probability_max")?.takeUnless { it.isNull(i) }?.getInt(i),
                )
            }
            val agora = tudo.optJSONObject("current")?.optDouble("temperature_2m")?.takeIf { it.isFinite() }
            Previsao(lugar.getString("name").take(60), dias, agora)
        } catch (_: JSONException) {
            throw IOException("resposta inesperada")
        } catch (_: DateTimeParseException) {
            throw IOException("resposta inesperada")
        }
    }

    private suspend fun pegar(url: HttpUrl): JSONObject =
        Rede.para(url).newCall(Request.Builder().url(url).build()).aguardar().use {
            if (!it.isSuccessful) throw IOException("erro ${it.code}")
            JSONObject(it.textoLimitado(200_000))
        }
}
