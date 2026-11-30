package my.passman.sync.google

import com.google.api.client.json.gson.GsonFactory
import com.google.api.client.testing.http.MockHttpTransport
import com.google.api.client.testing.http.MockLowLevelHttpResponse
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class GoogleDriveApiClientTest {
    @Test
    fun getAccountEmail_returnsDriveUserEmail() =
        runTest {
            val client = clientReturning("""{"user":{"emailAddress":"user@example.com"}}""")

            assertEquals("user@example.com", client.getAccountEmail("token"))
        }

    @Test
    fun getAccountEmail_missingEmail_throws() =
        runTest {
            val client = clientReturning("""{"user":{}}""")

            val error = assertThrows<IllegalStateException> { client.getAccountEmail("token") }

            assertEquals("Google Drive did not return an account email", error.message)
        }

    private fun clientReturning(responseBody: String): GoogleDriveApiClient {
        val response =
            MockLowLevelHttpResponse()
                .setContentType("application/json; charset=UTF-8")
                .setContent(responseBody)
        val transport = MockHttpTransport.Builder().setLowLevelHttpResponse(response).build()
        return GoogleDriveApiClient(transport, GsonFactory.getDefaultInstance())
    }
}
