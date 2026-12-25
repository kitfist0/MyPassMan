package my.passman.sync.yandex

import android.content.Context
import android.content.Intent
import com.yandex.authsdk.YandexAuthLoginOptions
import com.yandex.authsdk.YandexAuthOptions
import com.yandex.authsdk.YandexAuthSdk
import com.yandex.authsdk.YandexAuthSdkContract
import dagger.hilt.android.qualifiers.ApplicationContext
import my.passman.data.settings.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import com.yandex.authsdk.YandexAuthResult as SdkYandexAuthResult

sealed class YandexAuthResult {
    data class Authorized(
        val accessToken: String,
    ) : YandexAuthResult()

    data object LoginRequired : YandexAuthResult()
}

sealed class YandexLoginResult {
    data class Authorized(
        val accessToken: String,
    ) : YandexLoginResult()

    data object Cancelled : YandexLoginResult()

    data object Failed : YandexLoginResult()
}

@Singleton
class YandexAuthManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
) {
    private val authOptions by lazy { YandexAuthOptions(context) }
    private val authSdk by lazy { YandexAuthSdk.Companion.create(authOptions) }

    val loginIntent: Intent
        get() = authSdk.contract.createIntent(context, YandexAuthLoginOptions())

    suspend fun authorize(): YandexAuthResult {
        val token = settingsRepository.getYandexAccessToken()
        return if (token != null) YandexAuthResult.Authorized(token) else YandexAuthResult.LoginRequired
    }

    fun parseLoginResult(data: Intent?): YandexLoginResult {
        val result = YandexAuthSdkContract(authOptions).parseResult(-1, data)
        return when (result) {
            is SdkYandexAuthResult.Failure -> YandexLoginResult.Failed
            SdkYandexAuthResult.Cancelled -> YandexLoginResult.Cancelled
            is SdkYandexAuthResult.Success -> YandexLoginResult.Authorized(result.token.value)
        }
    }

    suspend fun saveToken(accessToken: String) {
        settingsRepository.setYandexAccessToken(accessToken)
    }
}
