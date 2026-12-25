package my.passman.data.backup

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException

class PickedFilesTest {
    private val uri = mockk<Uri>()
    private val resolver = mockk<ContentResolver>()
    private val files = PickedFiles(mockk<Context> { every { contentResolver } returns resolver })

    @Test
    fun read_returnsTheFilesBytes() =
        runTest {
            every { resolver.openInputStream(uri) } returns ByteArrayInputStream(byteArrayOf(1, 2, 3))

            assertArrayEquals(byteArrayOf(1, 2, 3), files.read(uri))
        }

    @Test
    fun read_fileThatWontOpen_isAnError() =
        runTest {
            every { resolver.openInputStream(uri) } returns null

            assertThrows<FileNotFoundException> { files.read(uri) }
        }

    @Test
    fun write_replacesTheFileWhole() =
        runTest {
            val written = ByteArrayOutputStream()
            every { resolver.openOutputStream(uri, "wt") } returns written

            files.write(uri, byteArrayOf(4, 5, 6))

            assertArrayEquals(byteArrayOf(4, 5, 6), written.toByteArray())
        }

    @Test
    fun write_fileThatWontOpen_isAnError() =
        runTest {
            every { resolver.openOutputStream(uri, "wt") } returns null

            assertThrows<FileNotFoundException> { files.write(uri, byteArrayOf(4, 5, 6)) }
        }
}
