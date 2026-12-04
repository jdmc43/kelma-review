package tech.kelma.app

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopUpdatesTest {
    private val manifest = parseReleaseManifest(
        """
        {
          "app": "Kelma Review",
          "platforms": {
            "macos": { "version": "1.0.29", "file": "KelmaReview-1.0.29.dmg", "url": "/releases/kelma-review/KelmaReview-1.0.29.dmg", "size": 10, "sha256": "aa", "format": "DMG" },
            "windows": { "version": "1.0.29", "file": "KelmaReview-1.0.29.msi", "url": "/releases/kelma-review/KelmaReview-1.0.29.msi", "size": 10, "sha256": "bb" },
            "linux": { "version": "1.0.28", "file": "kelmareview_1.0.28_amd64.deb", "url": "/releases/kelma-review/kelmareview_1.0.28_amd64.deb" },
            "linux-rpm": { "version": "1.0.29", "file": "kelmareview-1.0.29-1.x86_64.rpm", "url": "https://kelma.tech/releases/kelma-review/kelmareview-1.0.29-1.x86_64.rpm" },
            "ios": { "version": "1.0.29", "url": "/releases/kelma-review/KelmaReview-1.0.29.ipa", "extra": true }
          },
          "future": "ignored"
        }
        """.trimIndent(),
    )

    @Test
    fun versionsCompareNumerically() {
        assertTrue(compareAppVersions("1.0.29", "1.0.28") > 0)
        assertTrue(compareAppVersions("1.0.100", "1.0.99") > 0)
        assertTrue(compareAppVersions("1.1", "1.0.99") > 0)
        assertEquals(0, compareAppVersions("1.0.28", "1.0.28"))
        assertEquals(0, compareAppVersions("1.0", "1.0.0"))
        assertTrue(compareAppVersions("1.0.28", "1.0.29-rc1") < 0)
    }

    @Test
    fun anUpdateIsTheNewerEntryForHowThisCopyWasInstalled() {
        assertEquals("1.0.29", availableDesktopUpdate(manifest, "1.0.28", DesktopInstallKind.WindowsMsi)?.version)
        assertEquals("1.0.29", availableDesktopUpdate(manifest, "1.0.28", DesktopInstallKind.MacDmg)?.version)
        assertEquals("1.0.29", availableDesktopUpdate(manifest, "1.0.28", DesktopInstallKind.LinuxRpm)?.version)
        assertNull(availableDesktopUpdate(manifest, "1.0.28", DesktopInstallKind.LinuxDeb), "the DEB entry is not newer")
        assertNull(availableDesktopUpdate(manifest, "1.0.29", DesktopInstallKind.WindowsMsi), "already current")
        assertNull(availableDesktopUpdate(manifest, "1.0.28", DesktopInstallKind.LinuxPortable), "no entry for this kind")
        assertEquals("https://kelma.tech/releases/kelma-review/KelmaReview-1.0.29.msi", absoluteReleaseUrl(manifest.platforms.getValue("windows").url))
        assertEquals("https://kelma.tech/releases/kelma-review/kelmareview-1.0.29-1.x86_64.rpm", absoluteReleaseUrl(manifest.platforms.getValue("linux-rpm").url))
    }

    @Test
    fun theInstallKindFollowsTheSystemAndWhereTheAppLives() {
        assertEquals(DesktopInstallKind.MacDmg, detectDesktopInstallKind("Mac OS X", "/Applications/KelmaReview.app/Contents/MacOS/KelmaReview", false))
        assertEquals(DesktopInstallKind.WindowsMsi, detectDesktopInstallKind("Windows 11", "C:\\Program Files\\KelmaReview\\KelmaReview.exe", false))
        assertEquals(DesktopInstallKind.LinuxDeb, detectDesktopInstallKind("Linux", "/opt/kelmareview/bin/KelmaReview", true))
        assertEquals(DesktopInstallKind.LinuxRpm, detectDesktopInstallKind("Linux", "/opt/kelmareview/bin/KelmaReview", false))
        assertEquals(DesktopInstallKind.LinuxPortable, detectDesktopInstallKind("Linux", "/home/me/Apps/KelmaReview/bin/KelmaReview", false))
        assertNull(detectDesktopInstallKind("Linux", null, false), "a development run has no launcher path")
        assertNull(detectDesktopInstallKind("FreeBSD", "/usr/local/bin/x", false))
    }

    @Test
    fun aDownloadIsKeptOnlyWhenItsSizeAndChecksumMatch() {
        val folder = Files.createTempDirectory("kelma-update").toFile()
        try {
            val bytes = "new installer".toByteArray()
            val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val release = ReleaseFile(version = "1.0.29", file = "KelmaReview-1.0.29.msi", url = "/x.msi", size = bytes.size.toLong(), sha256 = sha.uppercase())
            val progress = mutableListOf<Float>()
            val saved = saveVerifiedDownload(ByteArrayInputStream(bytes), release, File(folder, release.file)) { progress += it }
            assertEquals("new installer", saved.readText())
            assertEquals(1f, progress.last())
            assertFalse(File(folder, "KelmaReview-1.0.29.msi.part").exists())

            val tampered = File(folder, "tampered.msi")
            assertFailsWith<UpdateVerificationException> { saveVerifiedDownload(ByteArrayInputStream("new installex".toByteArray()), release, tampered) }
            assertFalse(tampered.exists())
            assertFalse(File(folder, "tampered.msi.part").exists())
            assertFailsWith<UpdateVerificationException> { saveVerifiedDownload(ByteArrayInputStream("short".toByteArray()), release, tampered) }
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun eachInstallerOpensTheRightWay() {
        val msi = File("C:/Users/me/Downloads/KelmaReview-1.0.29.msi")
        assertEquals(listOf("msiexec", "/i", msi.absolutePath), installerCommand(DesktopInstallKind.WindowsMsi, msi))
        val dmg = File("/Users/me/Downloads/KelmaReview-1.0.29.dmg")
        assertEquals(listOf("open", dmg.absolutePath), installerCommand(DesktopInstallKind.MacDmg, dmg))
        val portable = File("/home/me/Downloads/KelmaReview-1.0.29-Linux-x64.tar.gz")
        assertEquals(listOf("xdg-open", portable.parentFile.absolutePath), installerCommand(DesktopInstallKind.LinuxPortable, portable))
        assertTrue(installerMessage(DesktopInstallKind.LinuxPortable, portable, "/home/me/Apps/KelmaReview").contains("/home/me/Apps/KelmaReview"))
    }
}
