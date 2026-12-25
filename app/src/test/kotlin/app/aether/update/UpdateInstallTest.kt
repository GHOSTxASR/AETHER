package app.aether.update

import android.content.Intent
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test

/** An update handed to Android's installer: with what to compile, and never failing for it. */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateInstallTest {
    private val answer = """{"tag_name":"v9.0.0","html_url":"https://github.com/GHOSTxASR/AETHER/releases/tag/v9.0.0","body":"","draft":false,"prerelease":false,
        "assets":[{"name":"AETHER.v9.apk","browser_download_url":"https://github.com/GHOSTxASR/AETHER/releases/download/v9.0.0/AETHER.v9.apk","size":3}]}"""
    private val folder = kotlin.io.path.createTempDirectory("aether-updates").toFile()

    @After fun tidy() { folder.deleteRecursively() }

    private inner class Net : UpdateNet {
        override suspend fun text(url: String) = answer
        override suspend fun download(url: String, to: File, onProgress: (Long, Long?) -> Unit) = to.writeText("app")
    }

    private class Store : UpdateStore {
        override var automatic = true
        override var ignoredTag: String? = null
        override var remindAfter = 0L
        override var lastAnswer: String? = null
        override var lastCheckedAt = 0L
    }

    private class Installer(var mayInstall: Boolean = true) : UpdateInstaller {
        /** Each time it was asked: whether with the list of what to compile. */
        val asked = mutableListOf<Boolean>()
        override fun allowed() = mayInstall
        override fun permissionPage() = Intent()
        override fun inspect(file: File) = ApkCheck.UPDATE
        override fun install(file: File, compiled: Boolean) { asked += compiled }
    }

    private fun TestScope.updating(installer: Installer): UpdateCenter {
        val updates = UpdateCenter(Net(), Store(), installer, Version.of("3.1.1")!!, folder, this, now = { 0L }, checksByItself = true, canInstallReleases = true)
        updates.checkNow()
        advanceUntilIdle()
        updates.install()
        advanceUntilIdle()
        return updates
    }

    @Test fun `an update goes with what to compile`() = runTest {
        val installer = Installer()
        val updates = updating(installer)
        assertEquals(listOf(true), installer.asked)
        assertIs<UpdateState.Installing>(updates.state.value)
    }

    @Test fun `a phone that won't take the list gets the update without it`() = runTest {
        val installer = Installer()
        val updates = updating(installer)
        updates.installFinished(InstallOutcome.UNFIT, "bad dex metadata")
        advanceUntilIdle()
        assertEquals(listOf(true, false), installer.asked)
        assertIs<UpdateState.Installing>(updates.state.value)
    }

    @Test fun `refused without the list too, it says so`() = runTest {
        val installer = Installer()
        val updates = updating(installer)
        updates.installFinished(InstallOutcome.UNFIT, null)
        advanceUntilIdle()
        updates.installFinished(InstallOutcome.UNFIT, "no")
        advanceUntilIdle()
        assertEquals(listOf(true, false), installer.asked)
        assertEquals(UpdateProblem.INSTALL, assertIs<UpdateState.Failed>(updates.state.value).problem)
    }

    @Test fun `no room for it isn't the list's doing`() = runTest {
        val installer = Installer()
        val updates = updating(installer)
        updates.installFinished(InstallOutcome.FAILED, "no space")
        advanceUntilIdle()
        assertEquals(listOf(true), installer.asked)
        assertIs<UpdateState.Failed>(updates.state.value)
    }

    @Test fun `turned down, it's offered again and not installed again`() = runTest {
        val installer = Installer()
        val updates = updating(installer)
        updates.installFinished(InstallOutcome.CANCELLED, null)
        advanceUntilIdle()
        assertEquals(listOf(true), installer.asked)
        assertIs<UpdateState.Offer>(updates.state.value)
    }

    @Test fun `allowed in Android's settings, it carries on as it was going`() = runTest {
        val installer = Installer(mayInstall = false)
        val updates = updating(installer)
        assertIs<UpdateState.NeedsPermission>(updates.state.value)
        assertEquals(emptyList(), installer.asked)
        installer.mayInstall = true
        updates.resumed()
        advanceUntilIdle()
        assertEquals(listOf(true), installer.asked)
    }

    @Test fun `the list travels alone, under the name Android looks for`() {
        val profile = byteArrayOf(112, 114, 111, 0, 48, 49, 53, 0)
        ZipInputStream(ByteArrayInputStream(InstallProfile.dexMetadata(profile))).use { zip ->
            assertEquals("primary.prof", zip.nextEntry?.name)
            assertContentEquals(profile, zip.readBytes())
            assertNull(zip.nextEntry)
        }
    }
}
