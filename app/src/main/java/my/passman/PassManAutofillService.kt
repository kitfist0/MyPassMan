package my.passman

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.content.Intent
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.util.Log
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import my.passman.util.AutofillUtils
import androidx.annotation.RequiresApi
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import my.passman.data.RecordRepository
import my.passman.ui.autofill.AutofillAuthActivity
import javax.inject.Inject

@RequiresApi(Build.VERSION_CODES.O)
@AndroidEntryPoint
class PassManAutofillService : AutofillService() {

    @Inject
    lateinit var recordRepository: RecordRepository

    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback
    ) {
        val structure: AssistStructure = request.fillContexts.last().structure
        val parsed = AutofillUtils.parseStructure(structure)

        if (parsed.usernameId == null && parsed.passwordId == null) {
            callback.onSuccess(null)
            return
        }

        val query = parsed.webDomain ?: parsed.packageName ?: ""
        if (query.isEmpty()) {
            callback.onSuccess(null)
            return
        }

        scope.launch {
            runCatching {
                val recordsResult = recordRepository.getRecordsList()

                // If DB is locked (returns failure, most likely due to SQLCipher closed state)
                // we return an authentication intent so the user can unlock the vault.
                if (recordsResult.isFailure) {
                    val authIntent = Intent(this@PassManAutofillService, AutofillAuthActivity::class.java).apply {
                        putExtra(AutofillManager.EXTRA_ASSIST_STRUCTURE, structure)
                    }
                    
                    val presentation = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
                        setTextViewText(android.R.id.text1, getString(R.string.unlock_vault))
                    }
                    
                    val pendingIntent = PendingIntent.getActivity(
                        this@PassManAutofillService,
                        1001,
                        authIntent,
                        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    
                    val responseBuilder = FillResponse.Builder()
                        .setAuthentication(arrayOf(parsed.usernameId ?: parsed.passwordId!!), pendingIntent.intentSender, presentation)
                        .build()
                        
                    callback.onSuccess(responseBuilder)
                    return@runCatching
                }
                
                // Collect records that match domain or package name
                val records = recordsResult.getOrThrow().filter {
                    it.name.contains(query, ignoreCase = true) ||
                    it.login.contains(query, ignoreCase = true) ||
                    it.comment.contains(query, ignoreCase = true)
                }

                val autofillIds = listOfNotNull(parsed.usernameId, parsed.passwordId).toTypedArray()

                if (records.isEmpty()) {
                    val emptyResponseBuilder = FillResponse.Builder()
                    if (autofillIds.isNotEmpty()) {
                        val saveInfo = android.service.autofill.SaveInfo.Builder(
                            android.service.autofill.SaveInfo.SAVE_DATA_TYPE_PASSWORD or android.service.autofill.SaveInfo.SAVE_DATA_TYPE_USERNAME,
                            autofillIds
                        ).build()
                        emptyResponseBuilder.setSaveInfo(saveInfo)
                    }
                    callback.onSuccess(emptyResponseBuilder.build())
                    return@runCatching
                }

                val responseBuilder = FillResponse.Builder()
                if (autofillIds.isNotEmpty()) {
                    val saveInfo = android.service.autofill.SaveInfo.Builder(
                        android.service.autofill.SaveInfo.SAVE_DATA_TYPE_PASSWORD or android.service.autofill.SaveInfo.SAVE_DATA_TYPE_USERNAME,
                        autofillIds
                    ).build()
                    responseBuilder.setSaveInfo(saveInfo)
                }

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

                callback.onSuccess(responseBuilder.build())
            }.onFailure { e ->
                Log.e("AutofillService", "Error building fill response", e)
                callback.onFailure(e.message)
            }
        }
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val structure = request.fillContexts.last().structure
        val parsed = AutofillUtils.parseStructure(structure)
        AutofillUtils.parseStructureValues(structure, parsed)
        
        val username = parsed.usernameValue ?: ""
        val password = parsed.passwordValue ?: ""
        val name = parsed.webDomain ?: parsed.packageName ?: "Autofill"

        if (password.isNotEmpty()) {
            scope.launch {
                val record = my.passman.data.Record(
                    uuid = my.passman.data.Record.newUuid(),
                    created = System.currentTimeMillis(),
                    modified = System.currentTimeMillis(),
                    name = name,
                    login = username,
                    secret = password,
                    comment = "Saved via autofill",
                    tagUuid = null
                )
                runCatching { recordRepository.saveRecord(record) }
            }
        }
        callback.onSuccess()
    }

    override fun onDestroy() {
        super.onDestroy()
        job.cancel()
    }

    companion object {
        private const val MAX_AUTOFILL_SUGGESTIONS = 5
    }
}
