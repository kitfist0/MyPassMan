package my.passman.ui.autofill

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
import androidx.annotation.RequiresApi
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import my.passman.data.record.login
import my.passman.data.record.secret
import my.passman.util.AutofillUtils
import my.passman.ui.screens.pin.PinMode
import my.passman.ui.screens.pin.PinScreen
import my.passman.ui.screens.pin.PinViewModel
import my.passman.ui.theme.MyPassManTheme

@RequiresApi(Build.VERSION_CODES.O)
@AndroidEntryPoint
class AutofillAuthActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MyPassManTheme {
                val autofillViewModel = hiltViewModel<AutofillAuthViewModel>()
                val hasPin by autofillViewModel.hasPin.collectAsStateWithLifecycle()
                
                if (hasPin == false) {
                    LaunchedEffect(Unit) {
                        cancelAutofill()
                    }
                } else if (hasPin == true) {
                    val pinViewModel = hiltViewModel<PinViewModel, PinViewModel.Factory>(
                        creationCallback = { factory ->
                            factory.create(PinMode.UNLOCK)
                        }
                    )
                    
                    PinScreen(
                        viewModel = pinViewModel,
                        onBack = { cancelAutofill() },
                        onSuccess = { onUnlockSuccess(autofillViewModel) }
                    )
                }
            }
        }
    }

    private fun onUnlockSuccess(viewModel: AutofillAuthViewModel) {
        val structure = intent.getParcelableExtra<AssistStructure>(AutofillManager.EXTRA_ASSIST_STRUCTURE)
        if (structure == null) {
            cancelAutofill()
            return
        }

        val parsed = AutofillUtils.parseStructure(structure)
        val query = parsed.webDomain ?: parsed.packageName ?: ""

        viewModel.getRecordsForAutofill(query) { records ->
            if (records.isEmpty()) {
                cancelAutofill()
                return@getRecordsForAutofill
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
    }

    private fun cancelAutofill() {
        setResult(RESULT_CANCELED)
        finish()
    }

    companion object {
        private const val MAX_AUTOFILL_SUGGESTIONS = 5
    }
}
