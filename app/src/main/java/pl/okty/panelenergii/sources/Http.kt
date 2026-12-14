package pl.okty.panelenergii.sources

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
}

class HttpStatusException(val code: Int, message: String) : IOException(message)

/** Wykonuje zapytanie (blokująco – wołać z Dispatchers.IO) i zwraca JSON. */
fun OkHttpClient.getJson(request: Request): JSONObject {
    newCall(request).execute().use { resp ->
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
            throw HttpStatusException(resp.code, "HTTP ${resp.code}: ${body.take(200)}")
        }
        return try {
            JSONObject(body)
        } catch (e: Exception) {
            throw IOException("Nieprawidłowa odpowiedź serwera: ${body.take(120)}")
        }
    }
}

/** Prosty słoik na ciasteczka w pamięci (sesja Energi). */
class MemoryCookieJar : CookieJar {
    private val cookies = mutableListOf<Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (c in cookies) {
            this.cookies.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
            this.cookies.add(c)
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt < now }
        return cookies.filter { it.matches(url) }
    }

    @Synchronized
    fun clear() = cookies.clear()
}
