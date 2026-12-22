package app.expenser

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat

/** Takes a file that was shared with the app or opened with it, and passes it on to the app's own window. It shows nothing itself. */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // What another app puts in an intent can be anything, and then taking it apart fails.
        val file = runCatching {
            if (intent.action == Intent.ACTION_SEND) IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) else intent.data
        }.getOrNull() ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        val open = Intent(this, MainActivity::class.java)
            .setAction(MainActivity.ACTION_IMPORT)
            .setData(file)
            // Into the window that is open already, without what may be on top of it.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Not every app passes on the right to read what it shares. The app opens then too, and says that the file can't be used.
        runCatching { startActivity(open) }.onFailure { startActivity(open.setFlags(open.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION.inv())) }
        finish()
    }
}
