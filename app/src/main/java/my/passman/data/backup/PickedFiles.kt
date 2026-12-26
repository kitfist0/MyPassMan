package my.passman.data.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads and writes a file the user picked in the system's file picker, off the main thread. A file
 * that can't be opened (gone, or no longer ours to touch) is an error to report, as a failed read is.
 */
@Singleton
class PickedFiles @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val resolver = context.contentResolver

    suspend fun read(uri: Uri): ByteArray =
        withContext(Dispatchers.IO) {
            val input = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
            input.use { it.readBytes() }
        }

    /** Replaces what [uri] holds with [data]: "wt" truncates, where plain "w" may leave an old tail behind. */
    suspend fun write(
        uri: Uri,
        data: ByteArray,
    ) = withContext(Dispatchers.IO) {
        val output = resolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException(uri.toString())
        output.use { it.write(data) }
    }

    /**
     * Deletes the picked file, where the app it came from lets it be deleted (a download, say):
     * false where it does not, or the file is gone.
     */
    suspend fun delete(uri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            try {
                DocumentsContract.deleteDocument(resolver, uri)
            } catch (_: FileNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            } catch (_: UnsupportedOperationException) {
                false
            } catch (_: IllegalArgumentException) {
                false
            }
        }
}
