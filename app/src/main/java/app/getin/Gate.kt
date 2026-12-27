package app.getin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// Developer ka remote switch: ek chhoti JSON file se app band ya chalu
object Gate {
    // Yahan apni file ka raw link daalo, jaise:
    // https://raw.githubusercontent.com/<user>/<repo>/main/getin.json
    // File: {"enabled": true, "blocked": ["A7F3K2"], "message": "This app has been disabled by the developer."}
    const val CONTROL_URL = "https://raw.githubusercontent.com/YOUR_USER/YOUR_REPO/main/getin.json"

    private const val PREFS = "getin_gate"
    private const val DEFAULT_MSG = "This app has been disabled by the developer."

    var blocked by mutableStateOf(false)
    var message by mutableStateOf(DEFAULT_MSG)
    var id = ""
        private set
    private var lastCheck = 0L

    fun init(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var v = p.getString("id", null)
        if (v == null) {
            val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            v = (1..6).map { chars.random() }.joinToString("")
            p.edit().putString("id", v).apply()
        }
        id = v
        // Pichhla pata hua haal: net na ho to wahi rahe
        blocked = p.getBoolean("blocked", false)
        message = p.getString("message", DEFAULT_MSG) ?: DEFAULT_MSG
    }

    // Lamba dabane par ID copy hoti hai, taaki dost tumhe bhej sake
    fun showId(ctx: Context) {
        runCatching {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ID", id))
        }
        Toast.makeText(ctx, "ID $id copied", Toast.LENGTH_SHORT).show()
    }

    fun check(ctx: Context) {
        if (CONTROL_URL.contains("YOUR_USER")) return // link abhi set nahi hua
        val now = System.currentTimeMillis()
        if (now - lastCheck < 20_000L) return
        lastCheck = now
        val app = ctx.applicationContext
        Thread {
            try {
                val c = URL(CONTROL_URL).openConnection() as HttpURLConnection
                c.connectTimeout = 5000
                c.readTimeout = 5000
                c.useCaches = false
                if (c.responseCode != 200) return@Thread
                val o = JSONObject(c.inputStream.bufferedReader().readText())
                val list = o.optJSONArray("blocked")
                val listed = list != null && (0 until list.length()).any { list.optString(it).equals(id, true) }
                val off = !o.optBoolean("enabled", true) || listed
                val msg = o.optString("message").ifBlank { DEFAULT_MSG }
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean("blocked", off).putString("message", msg).apply()
                Handler(Looper.getMainLooper()).post { blocked = off; message = msg }
            } catch (e: Exception) {
                // Net ya file ki dikkat: pichhla haal rehne do, app mat roko
            }
        }.start()
    }
}

@Composable
fun BlockedScreen() {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(Gate.message, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text("ID ${Gate.id}", color = Color(0xFF8A8A93), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
        }
    }
}
