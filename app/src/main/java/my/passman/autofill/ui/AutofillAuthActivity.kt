package my.passman.autofill.ui

import android.app.assist.AssistStructure
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.autofill.Dataset
import android.service.autofill.FillResponse
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.fragment.app.FragmentActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import my.passman.autofill.AutofillUtils
import my.passman.data.RecordRepository
import my.passman.data.SettingsRepository
import my.passman.ui.screens.pin.PinMode
import my.passman.ui.screens.pin.PinScreen
import my.passman.ui.screens.pin.PinViewModel
import my.passman.ui.theme.MyPassManTheme
import javax.inject.Inject

@RequiresApi(Build.VERSION_CODES.O)
@AndroidEntryPoint
class AutofillAuthActivity : FragmentActivity() {

    @Inject
    lateinit var recordRepository: RecordRepository

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var pinViewModelFactory: PinViewModel.Factory

    private val pinViewModel: PinViewModel by viewModels {
        object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                return pinViewModelFactory.create(PinMode.UNLOCK) as T
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // If no PIN is configured, we shouldn't be here, but just in case:
        val hasPin = runBlocking { settingsRepository.pinHash.first() != null }
        if (!hasPin) {
            cancelAutofill()
            return
        }

        setContent {
            MyPassManTheme {
                PinScreen(
                    viewModel = pinViewModel,
                    onBack = { cancelAutofill() },
                    onSuccess = { onUnlockSuccess() }
                )
            }
        }
    }

    private fun onUnlockSuccess() {
        val structure = intent.getParcelableExtra<AssistStructure>(AutofillManager.EXTRA_ASSIST_STRUCTURE)
        if (structure == null) {
            cancelAutofill()
            return
        }

        val parsed = AutofillUtils.parseStructure(structure)
        val query = parsed.webDomain ?: parsed.packageName ?: ""

        val records = runCatching {
            runBlocking { recordRepository.getRecordsList().getOrThrow() }
        }.getOrNull()?.filter {
            it.name.contains(query, ignoreCase = true) ||
            it.login.contains(query, ignoreCase = true) ||
            it.comment.contains(query, ignoreCase = true)
        } ?: emptyList()

        if (records.isEmpty()) {
            cancelAutofill()
            return
        }

        val responseBuilder = FillResponse.Builder()
        records.take(MAX_AUTOFILL_SUGGESTIONS).forEach { record ->
            val datasetBuilder = Dataset.Builder()

            val remoteViews = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
                setTextViewText(android.R.id.text1, record.name.ifBlank { record.login })
            }

            parsed.usernameId?.let { id ->
                datasetBuilder.setValue(
                    id,
                    AutofillValue.forText(record.login),
                    remoteViews
                )
            }
            parsed.passwordId?.let { id ->
                datasetBuilder.setValue(
                    id,
                    AutofillValue.forText(record.secret),
                    remoteViews
                )
            }
            responseBuilder.addDataset(datasetBuilder.build())
        }

        val fillResponse = responseBuilder.build()
        val replyIntent = Intent().apply {
            putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, fillResponse)
        }

        setResult(RESULT_OK, replyIntent)
        finish()
    }

    private fun cancelAutofill() {
        setResult(RESULT_CANCELED)
        finish()
    }

    companion object {
        private const val MAX_AUTOFILL_SUGGESTIONS = 5
    }
}
