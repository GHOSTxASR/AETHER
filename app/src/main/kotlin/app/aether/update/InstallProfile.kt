package app.aether.update

import android.annotation.SuppressLint
import android.content.Context
import androidx.profileinstaller.DeviceProfileWriter
import androidx.profileinstaller.ProfileInstaller
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * What Android should compile of AETHER as it installs it. Installed by its APK alone, nothing of an app
 * is: it runs interpreted until the phone next lies idle and charging, which for AETHER was three or four
 * frames late in every folder opened, and a start half as long again (measured on the A059). An app store
 * hands Android the list with the app; an update AETHER fetches itself comes with it too, from the one the
 * build puts inside every APK (`src/main/baseline-prof.txt`), so a release needs nothing more than its APK.
 */
internal object InstallProfile {
    /** The list for [apk], as Android's installer takes it beside one; null when it has none, or this Android can't use it. */
    @SuppressLint("RestrictedApi") // The library's own, which does this for an app already installed; its version is pinned.
    fun of(context: Context, apk: File): ByteArray? {
        val profile = File(context.cacheDir, "install.prof")
        return try {
            profile.delete()
            val pm = context.packageManager
            val app = pm.getPackageArchiveInfo(apk.path, 0)?.applicationInfo ?: return null
            app.sourceDir = apk.path
            app.publicSourceDir = apk.path
            // Written for every Android alike in the APK, and here for this one. No name for the APK: its parts
            // are then named as in the list the build makes to go beside one, and the two come out the same.
            val writer = DeviceProfileWriter(pm.getResourcesForApplication(app).assets, Runnable::run, Quiet, "", "dexopt/baseline.prof", "dexopt/baseline.profm", profile)
            if (writer.deviceAllowsProfileInstallerAotWrites() && writer.read().transcodeIfNeeded().write()) dexMetadata(profile.readBytes()) else null
        } catch (e: Exception) {
            null
        } finally {
            profile.delete()
        }
    }

    /** A profile in the archive Android looks for it in: a dex metadata file, holding it under this name. */
    fun dexMetadata(profile: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("primary.prof"))
            zip.write(profile)
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    private object Quiet : ProfileInstaller.DiagnosticsCallback {
        override fun onDiagnosticReceived(code: Int, data: Any?) = Unit
        override fun onResultReceived(code: Int, data: Any?) = Unit
    }
}
