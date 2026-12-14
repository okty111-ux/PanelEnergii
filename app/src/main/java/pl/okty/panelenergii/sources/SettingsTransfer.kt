package pl.okty.panelenergii.sources

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.SocketTimeoutException

/**
 * Przesyłanie ustawień (kluczy, haseł) z telefonu na telewizor w sieci domowej,
 * żeby nie wpisywać ich pilotem. Telewizor nasłuchuje tylko, gdy otwarty jest ekran
 * "Odbierz z telefonu", i przyjmuje dane wyłącznie z poprawnym 6-cyfrowym PIN-em.
 */
object SettingsTransfer {
    const val PORT = 8765

    fun localIp(context: Context): String? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val lp = cm.getLinkProperties(cm.activeNetwork) ?: return null
        return lp.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
    }

    fun newPin(): String = (100000..999999).random().toString()

    /** Telewizor: czeka na jedno poprawne przesłanie ustawień i zwraca JSON. */
    suspend fun receive(pin: String): JSONObject = withContext(Dispatchers.IO) {
        ServerSocket(PORT).use { server ->
            server.soTimeout = 1000
            while (coroutineContext.isActive) {
                val socket = try {
                    server.accept()
                } catch (e: SocketTimeoutException) {
                    continue
                }
                socket.use { s ->
                    s.soTimeout = 5000
                    try {
                        val input = s.getInputStream()
                        // nagłówki czytamy bajt po bajcie do pustej linii, potem dokładnie Content-Length bajtów
                        val head = StringBuilder()
                        while (!head.endsWith("\r\n\r\n") && head.length < 8192) {
                            val b = input.read()
                            if (b < 0) break
                            head.append(b.toChar())
                        }
                        var length = 0
                        var reqPin = ""
                        for (line in head.split("\r\n").drop(1)) {
                            val i = line.indexOf(':')
                            if (i <= 0) continue
                            val name = line.substring(0, i).trim().lowercase()
                            val value = line.substring(i + 1).trim()
                            if (name == "content-length") length = value.toIntOrNull() ?: 0
                            if (name == "x-pin") reqPin = value
                        }
                        val buf = ByteArray(length.coerceIn(0, 64_000))
                        var read = 0
                        while (read < buf.size) {
                            val n = input.read(buf, read, buf.size - read)
                            if (n < 0) break
                            read += n
                        }
                        val out = s.getOutputStream()
                        if (reqPin != pin) {
                            out.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                            return@use
                        }
                        val json = JSONObject(String(buf, 0, read, Charsets.UTF_8))
                        out.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nOK".toByteArray())
                        out.flush()
                        return@withContext json
                    } catch (e: Exception) {
                        // błędne żądanie – czekamy dalej
                    }
                }
            }
            throw IOException("Przerwano")
        }
    }

    /** Telefon: wysyła ustawienia na telewizor. */
    suspend fun send(ip: String, pin: String, settings: JSONObject) = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("http://${ip.trim()}:$PORT/settings")
            .header("X-Pin", pin.trim())
            .post(settings.toString().toRequestBody("application/json".toMediaType()))
            .build()
        Http.client.newCall(req).execute().use { resp ->
            when {
                resp.code == 403 -> throw IOException("Zły PIN")
                !resp.isSuccessful -> throw IOException("Telewizor odpowiedział: HTTP ${resp.code}")
            }
        }
    }
}
