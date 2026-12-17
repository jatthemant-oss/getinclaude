package app.getin

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import org.json.JSONObject

object AppState {
    @Volatile var visible = false
}

// App band karke dobara kholne wala kaam, jo user haath se karta tha
object Restart {
    private const val PREFS = "getin_retry"

    private fun busyElsewhere(except: Job?) =
        Queue.jobs.any { it !== except && (it.state == JobState.RUNNING || it.state == JobState.QUEUED) }

    // YouTube download fail hua: restart ke baad wahi download dobara
    fun retryDownload(app: Context, job: Job): Boolean {
        if (job.autoRetried || !AppState.visible || busyElsewhere(job)) return false
        val v = job.video
        val a = job.aud
        val o = JSONObject()
            .put("kind", "download").put("ts", System.currentTimeMillis())
            .put("url", job.info.webUrl).put("title", job.info.title).put("uploader", job.info.uploader)
            .put("thumb", job.info.thumb ?: "").put("duration", job.info.duration).put("site", job.info.site)
            .put("audio", job.audio)
            .put("selHeight", v?.selHeight ?: 0).put("vLabel", v?.label ?: "").put("vTag", v?.tag ?: "")
            .put("vSize", v?.size ?: 0L).put("vProbe", v?.probeUrl ?: "")
            .put("kbps", a?.kbps ?: 0).put("aLabel", a?.label ?: "").put("aSub", a?.sub ?: "").put("aSize", a?.size ?: 0L)
        return go(app, o)
    }

    // YouTube fetch fail hua: restart ke baad wahi link dobara
    fun retryFetch(app: Context, link: String): Boolean {
        if (!AppState.visible || busyElsewhere(null)) return false
        return go(app, JSONObject().put("kind", "fetch").put("ts", System.currentTimeMillis()).put("link", link))
    }

    private fun go(app: Context, o: JSONObject): Boolean {
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("p", o.toString()).commit()
        val main = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val hop = Intent(app, RestartActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra("next", main)
        app.startActivity(hop)
        Runtime.getRuntime().exit(0)
        return true
    }

    // Naye process me: bacha hua kaam ek hi baar chalao
    fun resume(ctx: Context, vm: MainVM) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = p.getString("p", null) ?: return
        p.edit().remove("p").commit()
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return
        if (System.currentTimeMillis() - o.optLong("ts") > 90_000L) return
        vm.noRestart = true
        if (o.optString("kind") == "fetch") {
            vm.receiveShared(o.optString("link"))
            return
        }
        val audio = o.optBoolean("audio")
        val info = MediaInfo(
            o.getString("url"), o.getString("title"), o.optString("uploader"),
            o.optString("thumb").ifEmpty { null }, o.optInt("duration"), o.optString("site"),
            emptyList(), emptyList()
        )
        val v = if (audio) null else VideoOpt(o.optInt("selHeight"), o.optString("vLabel"), o.optString("vTag"), o.optLong("vSize"), o.optString("vProbe"))
        val a = if (audio) AudioOpt(o.optInt("kbps"), o.optString("aLabel"), o.optString("aSub"), o.optLong("aSize")) else null
        Queue.add(ctx, info, audio, v, a)
        Queue.jobs.firstOrNull()?.autoRetried = true
        vm.viewTab = 1
        vm.savedFilter = 0
    }
}

// Alag process me chalta hai, taaki purana process poori tarah band ho sake
class RestartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        val next = intent.getParcelableExtra<Intent>("next")
        if (next != null) startActivity(next)
        finish()
        overridePendingTransition(0, 0)
        Runtime.getRuntime().exit(0)
    }
}
