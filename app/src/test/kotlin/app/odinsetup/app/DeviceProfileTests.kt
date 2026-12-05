package app.odinsetup.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DeviceProfileTests {
    private val profiles = DeviceProfileDetector.parse(File("src/main/assets/device_profiles.json").readText()).profiles

    @Test fun jsonHasThreeProfiles() = assertEquals(3, profiles.size)

    @Test fun odinPortalByModel() =
        assertEquals("ayn_odin2_portal", DeviceProfileDetector.detect(profiles, DeviceInfo("AYN Odin2 Portal", "AYN", "SM8550"))!!.id)

    @Test fun snapdragonPhoneBySoc() =
        assertEquals("smartphone_snapdragon", DeviceProfileDetector.detect(profiles, DeviceInfo("SM-S918B", "samsung", "SM8550"))!!.id)

    @Test fun unknownPhoneFallsBackToMali() =
        assertEquals("smartphone_mali_exynos", DeviceProfileDetector.detect(profiles, DeviceInfo("Pixel 8", "Google", "Tensor G3"))!!.id)

    @Test fun controlsResolver() {
        val odin = profiles.first { it.id == "ayn_odin2_portal" }
        val phone = profiles.first { it.id == "smartphone_mali_exynos" }
        assertFalse(ControlsResolver.touchOverlays(ControlMode.AUTO, odin, false))
        assertTrue(ControlsResolver.touchOverlays(ControlMode.AUTO, phone, false))
        assertFalse(ControlsResolver.touchOverlays(ControlMode.AUTO, phone, true))
        assertTrue(ControlsResolver.touchOverlays(ControlMode.TOUCH, odin, true))
        assertFalse(ControlsResolver.touchOverlays(ControlMode.GAMEPAD, phone, false))
    }
}
