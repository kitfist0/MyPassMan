package my.passman.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.widget.Toast

object ClipboardUtils {
    private const val DEFAULT_CLEAR_DELAY_MS = 60_000L

    private val handler = Handler(Looper.getMainLooper())
    private var pendingClearRunnable: Runnable? = null
    private var lastCopiedText: String? = null

    fun copyToClipboard(
        context: Context,
        text: String,
        label: String = "text",
        isSensitive: Boolean = false,
        toastMessage: String? = null,
        autoClearTimeoutMs: Long = DEFAULT_CLEAR_DELAY_MS,
    ) {
        val appContext = context.applicationContext
        val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)

        if (isSensitive) {
            clip.description.extras =
                PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
        }

        clipboard.setPrimaryClip(clip)

        // On Android 13+ (API 33), the system shows its own confirmation UI.
        // We only show a Toast manually on older versions.
        if ((toastMessage != null) && (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2)) {
            Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
        }

        cancelPendingClear()

        if (isSensitive && (autoClearTimeoutMs > 0)) {
            lastCopiedText = text
            val clearRunnable = createClearRunnable(clipboard, text)
            pendingClearRunnable = clearRunnable
            handler.postDelayed(clearRunnable, autoClearTimeoutMs)
        }
    }

    private fun createClearRunnable(
        clipboard: ClipboardManager,
        text: String,
    ): Runnable =
        Runnable {
            runCatching {
                if (clipboard.hasPrimaryClip()) {
                    val currentClip = clipboard.primaryClip
                    if ((currentClip != null) && (currentClip.itemCount > 0)) {
                        val currentText = currentClip.getItemAt(0).text?.toString()
                        if (currentText == text) {
                            clearClipboard(clipboard)
                        }
                    }
                }
            }
            if (lastCopiedText == text) {
                lastCopiedText = null
            }
        }

    fun clearClipboard(clipboardManager: ClipboardManager) {
        cancelPendingClear()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            clipboardManager.clearPrimaryClip()
        } else {
            clipboardManager.setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }

    fun cancelPendingClear() {
        pendingClearRunnable?.let { handler.removeCallbacks(it) }
        pendingClearRunnable = null
        lastCopiedText = null
    }
}
