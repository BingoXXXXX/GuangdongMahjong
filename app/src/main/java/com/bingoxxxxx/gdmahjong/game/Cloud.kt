package com.bingoxxxxx.gdmahjong.game
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
object Cloud {
    const val ENDPOINT = "https://gd-mahjong-online-38964.app.workbuddy.host"
    const val KEY = "wbpk_X9swYScEqUsRuaL373jOnI_3guQcNGI6qDQQauZsCJth4vhPZ7rJEW4"
    const val TABLE = "mj_rooms"
    private val pool = Executors.newSingleThreadExecutor()
    fun call(path: String, method: String, body: String?, onDone: (Boolean, String?) -> Unit) {
        pool.execute {
            val res = try {
                val conn = URL("$ENDPOINT$path").openConnection() as HttpURLConnection
                conn.requestMethod = method
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.setRequestProperty("x-wb-webapp-access-key", KEY)
                conn.setRequestProperty("Content-Type", "application/json")
                if (body != null) {
                    conn.doOutput = true
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                val text = (if (code < 400) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }
                (code in 200..299) to text
            } catch (e: Exception) {
                false to null
            }
            onDone(res.first, res.second)
        }
    }
    fun rpc(name: String, args: JSONObject, onDone: (Boolean, Any?) -> Unit) {
        call("/.cloud/database/rest/rpc/$name", "POST", args.toString()) { ok, b ->
            var v: Any? = null
            if (ok && b != null) {
                try {
                    val t = b.trim()
                    if (t == "null") v = null
                    else if (t.startsWith("[")) v = JSONArray(t)
                    else if (t.startsWith("{")) v = JSONObject(t)
                    else v = t
                } catch (e: Exception) { }
            }
            onDone(ok, v)
        }
    }
    fun selectRoom(code: String, cols: String, onDone: (Boolean, JSONObject?) -> Unit) {
        call("/.cloud/database/rest/$TABLE?select=$cols&code=eq.$code", "GET", null) { ok, b ->
            var row: JSONObject? = null
            if (ok && b != null) {
                try {
                    val arr = JSONArray(b)
                    if (arr.length() > 0) row = arr.getJSONObject(0)
                } catch (e: Exception) { }
            }
            onDone(ok, row)
        }
    }
    fun createRoom(code: String, onDone: (Boolean) -> Unit) {
        call("/.cloud/database/rest/$TABLE?select=code", "POST", """{"code":"$code"}""") { ok, _ -> onDone(ok) }
    }
    fun deleteRoom(code: String) {
        call("/.cloud/database/rest/$TABLE?code=eq.$code", "DELETE", null, { _, _ -> })
    }
}
