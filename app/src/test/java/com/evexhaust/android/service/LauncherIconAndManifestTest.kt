package com.evexhaust.android.service

import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.VectorDrawable
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.evexhaust.android.R
import com.evexhaust.android.bootstrap.EvExhaustApplication
import java.io.File
import javax.imageio.ImageIO
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LauncherIconAndManifestTest {
    private val app: EvExhaustApplication
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun manifestLinksLauncherAndRoundLauncherIconsAndKeepsApplicationId() {
        assertEquals("com.evexhaust.android", app.packageName)
        assertEquals(R.mipmap.ic_launcher, app.applicationInfo.icon)
        assertEquals(R.string.app_name, app.applicationInfo.labelRes)

        val manifestFile = locateRepoFile("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml")
        val doc = parseXml(manifestFile)
        val appElement = doc.getElementsByTagName("application").item(0) as Element

        assertEquals("@mipmap/ic_launcher", appElement.getAttributeNS(ANDROID_NS, "icon"))
        assertEquals("@mipmap/ic_launcher_round", appElement.getAttributeNS(ANDROID_NS, "roundIcon"))
        assertEquals("@string/app_name", appElement.getAttributeNS(ANDROID_NS, "label"))
    }

    @Test
    fun adaptiveIconsInflateWithBackgroundForegroundAndMonochromeLayers() {
        val launcher = ContextCompat.getDrawable(app, R.mipmap.ic_launcher)
        val roundLauncher = ContextCompat.getDrawable(app, R.mipmap.ic_launcher_round)

        assertTrue("Expected ic_launcher to inflate as AdaptiveIconDrawable", launcher is AdaptiveIconDrawable)
        assertTrue("Expected ic_launcher_round to inflate as AdaptiveIconDrawable", roundLauncher is AdaptiveIconDrawable)

        for (icon in listOf(launcher as AdaptiveIconDrawable, roundLauncher as AdaptiveIconDrawable)) {
            assertNotNull("Adaptive icon background must not be null", icon.background)
            assertNotNull("Adaptive icon foreground must not be null", icon.foreground)
            assertNotNull("Adaptive icon monochrome layer must not be null", icon.monochrome)
        }

        val bg = ContextCompat.getDrawable(app, R.drawable.ic_launcher_background)
        val fg = ContextCompat.getDrawable(app, R.drawable.ic_launcher_foreground)
        val mono = ContextCompat.getDrawable(app, R.drawable.ic_launcher_monochrome)

        for (layer in listOf(bg, fg, mono)) {
            assertTrue("Expected vector drawable layer", layer is VectorDrawable)
            assertTrue(layer!!.intrinsicWidth > 0)
            assertEquals(layer.intrinsicWidth, layer.intrinsicHeight)
        }
    }

    @Test
    @Config(sdk = [29])
    fun adaptiveIconsInflateCleanlyOnMinSdk29() {
        assertAdaptiveLayersWithoutMonochromeRequirement()
    }

    @Test
    @Config(sdk = [32])
    fun adaptiveIconsInflateCleanlyOnPreThemedApi32() {
        assertAdaptiveLayersWithoutMonochromeRequirement()
    }

    @Test
    fun adaptiveIconXmlLinksAndDecodedLegacyMipmapsAreValid() {
        val resDir = locateRepoFile("src/main/res", "app/src/main/res")

        for (name in listOf("ic_launcher.xml", "ic_launcher_round.xml")) {
            val xmlFile = File(resDir, "mipmap-anydpi-v26/$name")
            assertTrue("Expected adaptive icon XML at ${xmlFile.path}", xmlFile.isFile)
            val doc = parseXml(xmlFile)
            assertEquals("adaptive-icon", doc.documentElement.tagName)

            val bg = doc.getElementsByTagName("background").item(0) as? Element
            val fg = doc.getElementsByTagName("foreground").item(0) as? Element
            val mono = doc.getElementsByTagName("monochrome").item(0) as? Element

            assertEquals("@drawable/ic_launcher_background", bg?.getAttributeNS(ANDROID_NS, "drawable"))
            assertEquals("@drawable/ic_launcher_foreground", fg?.getAttributeNS(ANDROID_NS, "drawable"))
            assertEquals("@drawable/ic_launcher_monochrome", mono?.getAttributeNS(ANDROID_NS, "drawable"))
        }

        assertFalse(File(resDir, "mipmap-anydpi/ic_launcher.xml").exists())
        assertFalse(File(resDir, "drawable-nodpi/ev_launcher_art.webp").exists())
        assertFalse(File(resDir, "drawable/ev_launcher_mono.xml").exists())

        val expectedSizes = mapOf(
            "mdpi" to 48,
            "hdpi" to 72,
            "xhdpi" to 96,
            "xxhdpi" to 144,
            "xxxhdpi" to 192,
        )
        for ((dpi, expectedPx) in expectedSizes) {
            for (name in listOf("ic_launcher.png", "ic_launcher_round.png")) {
                val pngFile = File(resDir, "mipmap-$dpi/$name")
                assertTrue("Missing fallback ${pngFile.path}", pngFile.isFile && pngFile.length() > 0L)
                val img = ImageIO.read(pngFile)
                assertNotNull("Failed to decode ${pngFile.path}", img)
                assertEquals(expectedPx, img.width)
                assertEquals(expectedPx, img.height)
                assertTrue("Expected alpha channel in ${pngFile.path}", img.colorModel.hasAlpha())

                val cornerAlpha = (img.getRGB(0, 0) ushr 24) and 0xFF
                assertEquals("Expected transparent corner mask in ${pngFile.path}", 0, cornerAlpha)

                val centerArgb = img.getRGB(expectedPx / 2, expectedPx / 2)
                val centerAlpha = (centerArgb ushr 24) and 0xFF
                assertEquals("Expected opaque center in ${pngFile.path}", 255, centerAlpha)

                var hasLimeAccent = false
                for (y in 0 until expectedPx) {
                    for (x in 0 until expectedPx) {
                        val argb = img.getRGB(x, y)
                        val a = (argb ushr 24) and 0xFF
                        val r = (argb ushr 16) and 0xFF
                        val g = (argb ushr 8) and 0xFF
                        val b = argb and 0xFF
                        if (a > 200 && g >= 200 && r >= 120 && b <= 110) {
                            hasLimeAccent = true
                            break
                        }
                    }
                    if (hasLimeAccent) break
                }
                assertTrue("Expected V3 lime palette accent in ${pngFile.path}", hasLimeAccent)
            }
        }
    }

    private fun assertAdaptiveLayersWithoutMonochromeRequirement() {
        val launcher = ContextCompat.getDrawable(app, R.mipmap.ic_launcher)
        val roundLauncher = ContextCompat.getDrawable(app, R.mipmap.ic_launcher_round)
        assertTrue(launcher is AdaptiveIconDrawable)
        assertTrue(roundLauncher is AdaptiveIconDrawable)
        for (icon in listOf(launcher as AdaptiveIconDrawable, roundLauncher as AdaptiveIconDrawable)) {
            assertNotNull(icon.background)
            assertNotNull(icon.foreground)
        }
    }

    private fun locateRepoFile(vararg candidates: String): File =
        candidates.map(::File).firstOrNull { it.exists() }
            ?: error("Could not locate any of ${candidates.toList()} from ${File(".").absolutePath}")

    private fun parseXml(file: File) =
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }.newDocumentBuilder().parse(file)

    companion object {
        private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}
