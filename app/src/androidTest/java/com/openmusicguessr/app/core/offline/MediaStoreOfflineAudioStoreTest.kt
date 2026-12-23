package com.openmusicguessr.app.core.offline

import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Device test for the real MediaStore path: writes into `/Music`, replaces a file at the same
 * canonical name, repairs it by folder/name, and removes it again.
 */
@RunWith(AndroidJUnit4::class)
class MediaStoreOfflineAudioStoreTest {

    private lateinit var context: Context
    private lateinit var store: MediaStoreOfflineAudioStore

    @Before
    fun setUp() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        context = ApplicationProvider.getApplicationContext()
        store = MediaStoreOfflineAudioStore(context, Dispatchers.IO)
    }

    @Test
    fun saveReplaceRepairAndDelete() = runBlocking {
        val title = "Offline Test ${System.currentTimeMillis()}"
        val metadata = OfflineTrackMetadata(
            title = title,
            artist = "Unit Artist",
            album = "Unit Album",
            year = 2020,
        )
        val source = File(context.cacheDir, "offline-test-source.mp3").apply {
            writeBytes("ID3".toByteArray() + ByteArray(256) { it.toByte() })
        }

        val first = store.save(
            sourceFile = source,
            metadata = metadata,
            mimeType = "audio/mpeg",
            fileExtensionHint = "mp3",
        ).getOrThrow()
        assertEquals(OfflineAudioAvailability.PRESENT, store.availability(first.contentUri))
        assertEquals(
            first.contentUri,
            store.findExisting(first.relativePath, first.displayName).getOrThrow(),
        )

        val second = store.save(
            sourceFile = source,
            metadata = metadata,
            mimeType = "audio/mpeg",
            fileExtensionHint = "mp3",
            replaceContentUri = first.contentUri,
            replaceRelativePath = first.relativePath,
            replaceDisplayName = first.displayName,
        ).getOrThrow()
        assertEquals(OfflineAudioAvailability.PRESENT, store.availability(second.contentUri))
        assertEquals(OfflineAudioAvailability.MISSING, store.availability(first.contentUri))
        assertTrue(second.displayName.endsWith(".mp3"))
        assertTrue(!second.displayName.contains(".omg-tmp-"))

        assertTrue(store.delete(second.contentUri))
        assertEquals(OfflineAudioAvailability.MISSING, store.availability(second.contentUri))
        source.delete()
    }
}
