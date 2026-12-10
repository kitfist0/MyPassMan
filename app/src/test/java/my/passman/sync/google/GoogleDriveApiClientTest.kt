package my.passman.sync.google

import com.google.api.client.json.gson.GsonFactory
import com.google.api.client.testing.http.MockHttpTransport
import com.google.api.client.testing.http.MockLowLevelHttpResponse
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class GoogleDriveApiClientTest {
    @Test
    fun getAccountEmail_returnsDriveUserEmail() =
        runTest {
            val client = clientReturning("""{"user":{"emailAddress":"user@example.com"}}""")

            assertEquals("user@example.com", client.getAccountEmail("token"))
        }

    @Test
    fun getAccountEmail_missingEmail_returnsNull() =
        runTest {
            val client = clientReturning("""{"user":{}}""")

            assertNull(client.getAccountEmail("token"))
        }

    @Test
    fun getAccountEmail_blankEmail_returnsNull() =
        runTest {
            val client = clientReturning("""{"user":{"emailAddress":" "}}""")

            assertNull(client.getAccountEmail("token"))
        }

    @Test
    fun findBackupFile_withDuplicates_picksNewestContent() =
        runTest {
            val files =
                """{"files":[
                    {"id":"old","appProperties":{"contentTimestamp":"100"}},
                    {"id":"new","appProperties":{"contentTimestamp":"300"}},
                    {"id":"unstamped"}
                ]}"""

            assertEquals(RemoteBackupFile("new", 300L), clientReturning(files).findBackupFile("token"))
            assertEquals(3, clientReturning(files).findBackupFiles("token").size)
        }

    @Test
    fun findBackupFile_none_returnsNull() =
        runTest {
            assertNull(clientReturning("""{"files":[]}""").findBackupFile("token"))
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
