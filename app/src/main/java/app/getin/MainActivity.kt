package app.getin

import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {
    private val vm: MainVM by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Queue.load(this)
        if (savedInstanceState == null) {
            handle(intent)
            Restart.resume(this, vm)
        }
        Gate.init(this)
        setContent { if (Gate.blocked) BlockedScreen() else GetInApp(vm) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onStart() {
        super.onStart()
        AppState.visible = true
        Gate.check(this)
    }

    override fun onStop() {
        super.onStop()
        AppState.visible = false
        if (vm.browserLink != null) vm.dismiss()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        try {
            val cm = getSystemService(ClipboardManager::class.java)
            val clip = cm.primaryClip
            if (clip != null && clip.itemCount > 0) {
                val t = clip.getItemAt(0).coerceToText(this)?.toString()
                if (!t.isNullOrBlank()) vm.onClipboard(t)
            }
        } catch (e: Exception) {
        }
    }

    private fun handle(i: Intent?) {
        if (i?.getBooleanExtra("saved", false) == true) {
            vm.viewTab = 1
            vm.savedFilter = 0
        }
        if (i?.action == Intent.ACTION_SEND) {
            val t = i.getStringExtra(Intent.EXTRA_TEXT)
            if (!t.isNullOrBlank()) vm.receiveShared(t)
        }
    }
}
