package app.expenser.data

import app.expenser.domain.UpdateInfo
import java.io.File
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield

class UpdaterTest {
    private val content = ByteArray(200_000) { (it * 7).toByte() }
    private val info = UpdateInfo("9.9.9", "", content.size.toLong(), MessageDigest.getInstance("SHA-256").digest(content).toHexString(), "")

    private inner class Fake(override var isUnmetered: Boolean = true) : UpdatePackages {
        var there = false
        var downloads = true
        var result: InstallResult = InstallResult.Cancelled
        var inFront = true
        var installs = 0
        var cleared = 0
        override suspend fun has(info: UpdateInfo) = there
        override suspend fun download(info: UpdateInfo, onProgress: (Int) -> Unit): Boolean { onProgress(50); there = downloads; return there }
        override suspend fun isInFront() = inFront
        override suspend fun install(info: UpdateInfo): InstallResult { installs++; return result }
        override suspend fun clear() { cleared++ }
    }

    @Test fun aNewVersionIsFetchedWhereThatIsFree() = runBlocking {
        val packages = Fake()
        val updater = Updater("1", packages) { UpdateResult.Available(info) }
        updater.check(fetch = true)
        assertEquals(UpdateState.Ready(info), updater.state.value)
        assertEquals(0, packages.installs, "looking never installs")

        val metered = Updater("1", Fake(isUnmetered = false)) { UpdateResult.Available(info) }
        metered.check(fetch = true)
        assertEquals(UpdateState.Available(info), metered.state.value)
    }

    @Test fun aBackupIsNotCutOff() = runBlocking {
        val packages = Fake()
        val updater = Updater("1", packages) { UpdateResult.Available(info) }
        updater.check(fetch = true)
        AutoBackup.running.lock()
        val update = launch { updater.update() }
        yield()
        assertEquals(UpdateState.Installing(info), updater.state.value)
        assertEquals(0, packages.installs)
        AutoBackup.running.unlock()
        update.join()
        assertEquals(1, packages.installs)
    }

    @Test fun updatingDownloadsAndInstalls() = runBlocking {
        val packages = Fake()
        val updater = Updater("1", packages) { UpdateResult.Available(info) }
        updater.update()
        assertEquals(0, packages.installs, "nothing was found yet")
        updater.check(fetch = false)
        updater.update()
        assertEquals(1, packages.installs)
        assertEquals(UpdateState.Ready(info), updater.state.value, "cancelled by the owner: still there")
        packages.result = InstallResult.Failed(InstallProblem.NO_SPACE)
        updater.update()
        assertEquals(2, packages.installs)
        assertEquals(UpdateState.Ready(info, InstallProblem.NO_SPACE), updater.state.value)
    }

    @Test fun nothingIsInstalledOverAnotherApp() = runBlocking {
        val packages = Fake().apply { inFront = false }
        val updater = Updater("1", packages) { UpdateResult.Available(info) }
        updater.check(fetch = false)
        updater.update()
        assertTrue(packages.there, "it was downloaded")
        assertEquals(0, packages.installs)
        assertEquals(UpdateState.Ready(info), updater.state.value, "offered again in the app")
        packages.inFront = true
        updater.update()
        assertEquals(1, packages.installs)
    }

    @Test fun failuresAreShownAndCanBeTriedAgain() = runBlocking {
        val packages = Fake().apply { downloads = false }
        var result: UpdateResult = UpdateResult.Failed
        val updater = Updater("1", packages) { result }
        updater.check(fetch = true)
        assertEquals(UpdateState.CheckFailed, updater.state.value)
        result = UpdateResult.Available(info)
        updater.check(fetch = true)
        assertEquals(UpdateState.Available(info, failed = true), updater.state.value)
        updater.update()
        assertEquals(0, packages.installs, "not downloaded")
        result = UpdateResult.Failed
        updater.check(fetch = true)
        assertEquals(info, (updater.state.value as UpdateState.Found).info, "no connection now: what was found still counts")
        result = UpdateResult.UpToDate
        updater.check(fetch = true)
        assertEquals(UpdateState.UpToDate, updater.state.value)
        assertEquals(1, packages.cleared)
    }

    private val folder = File.createTempFile("update", "").let { it.delete(); it }

    @AfterTest fun clean() { folder.deleteRecursively() }

    @Test fun onlyTheAnnouncedFileIsKept() = runBlocking {
        val files = UpdateFile(folder)
        suspend fun store(bytes: ByteArray) = files.store(info, bytes.inputStream()) {}
        assertFalse(files.has(info))
        assertFalse(store(content.copyOf(content.size - 1)), "too short")
        assertFalse(store(content + 1), "too long")
        assertFalse(store(content.copyOf().also { it[5]++ }), "changed")
        assertEquals(0, folder.listFiles()!!.size, "nothing is left behind")
        val shown = mutableListOf<Int>()
        assertTrue(files.store(info, content.inputStream()) { shown += it })
        assertEquals(100, shown.last())
        assertEquals(shown.distinct().sorted(), shown)
        assertTrue(files.has(info))
        assertContentEquals(content, files.of(info).readBytes())
        val out = java.io.ByteArrayOutputStream()
        assertTrue(files.copy(info, out))
        assertContentEquals(content, out.toByteArray())
        files.of(info).appendBytes(byteArrayOf(1))
        assertFalse(files.has(info), "changed since")
        assertFalse(files.copy(info, java.io.ByteArrayOutputStream()), "what the installer gets is checked too")
    }
}
