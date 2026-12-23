package my.passman.util

import android.content.Context
import android.os.Build
import android.view.autofill.AutofillManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Whether this app fills in other apps' forms: the system's choice, made in its own settings. */
class AutofillStatusChecker @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun isEnabled(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val manager = context.getSystemService(AutofillManager::class.java) ?: return false
        return manager.isAutofillSupported && manager.hasEnabledAutofillServices()
    }
}
