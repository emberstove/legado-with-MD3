package io.legado.app.utils.compress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.app.Application
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ZipUtilsGuardTest {

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            entries.forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                if (!name.endsWith("/")) zos.write(content.toByteArray())
                zos.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    @Test
    fun normalZipWithRootDotEntryExtracts() {
        val root = Files.createTempDirectory("zipguard").toFile()
        val dir = File(root, "out")
        val bytes = zipOf("./" to "", "a/b.txt" to "hello", "c.txt" to "world")
        val files = ZipUtils.unZipToPath(ByteArrayInputStream(bytes), dir)
        assertEquals(2, files.size)
        assertEquals("hello", File(dir, "a/b.txt").readText())
        assertEquals("world", File(dir, "c.txt").readText())
        root.deleteRecursively()
    }

    @Test(expected = SecurityException::class)
    fun traversalEntryIsRejected() {
        val root = Files.createTempDirectory("zipguard").toFile()
        val dir = File(root, "out")
        val bytes = zipOf("../evil.txt" to "bad")
        try {
            ZipUtils.unZipToPath(ByteArrayInputStream(bytes), dir)
        } finally {
            assertFalse(File(root, "evil.txt").exists())
            root.deleteRecursively()
        }
    }

    @Test(expected = SecurityException::class)
    fun siblingPrefixEntryIsRejected() {
        val root = Files.createTempDirectory("zipguard").toFile()
        val dir = File(root, "dir")
        val sibling = File(root, "dir2")
        val bytes = zipOf("../dir2/evil.txt" to "bad")
        try {
            ZipUtils.unZipToPath(ByteArrayInputStream(bytes), dir)
        } finally {
            assertFalse(File(sibling, "evil.txt").exists())
            root.deleteRecursively()
        }
    }
}
