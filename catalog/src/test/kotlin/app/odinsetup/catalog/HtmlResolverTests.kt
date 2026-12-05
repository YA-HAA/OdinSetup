package app.odinsetup.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

class HtmlResolverTests {
    private val arm = listOf("arm64-v8a", "armeabi-v7a")

    @Test fun ppssppPicksLatestAndroidApkDespiteWindowsArm64Zip() {
        val page = """
            <a href="https://www.ppsspp.org/files/1_20_4/PPSSPPWindowsARM64.zip">Windows ARM64</a>
            <a href="https://www.ppsspp.org/files/1_20_4/ppsspp.apk">APK for Android</a>
            <a href="https://www.ppsspp.org/files/1_20_4/ppsspp_vr.apk">VR</a>
            <a href="https://www.ppsspp.org/files/1_19_3/ppsspp.apk">APK</a>
            <a href="https://www.ppsspp.org/files/1_9_0/ppsspp.apk">APK</a>
        """
        val s = SourceSettings(
            customLinkFilterRegex = """\/[0-9]+(?:_[0-9]+){1,2}\/ppsspp\.apk$""",
            versionExtractionRegEx = """\/(?:(?:([0-9]+)_([0-9]+)\/ppsspp\.)|(?:([0-9]+)_([0-9]+)_([0-9]+)\/ppsspp(\.)))apk$""",
            matchGroupToUse = "\$1\$3.\$2\$4\$6\$5",
        )
        val l = HtmlResolver.chooseApk(Links.extract(page, "https://www.ppsspp.org/download/"), s, arm)
        assertEquals("https://www.ppsspp.org/files/1_20_4/ppsspp.apk", l?.url)
        assertEquals("1.20.4", Versions.extract(l!!.url, s))
    }

    @Test fun edenPicksAndroidApkFromJson() {
        val json = """{"tag_name":"v0.0.4","assets":[
            {"browser_download_url":"https://git.eden-emu.dev/x/Eden-Windows-v0.0.4-arm64.zip"},
            {"browser_download_url":"https://git.eden-emu.dev/x/Eden-Linux-v0.0.4-aarch64.AppImage"},
            {"browser_download_url":"https://git.eden-emu.dev/x/Eden-Android-v0.0.4-standard.apk"},
            {"browser_download_url":"https://git.eden-emu.dev/x/Eden-Android-v0.0.4-optimized.apk"}]}"""
        val s = SourceSettings(customLinkFilterRegex = """Eden-Android-.*-standard\.apk$""")
        val l = HtmlResolver.chooseApk(Links.extract(json, "https://stable.eden-emu.dev/latest/release.json"), s, arm)
        assertEquals("https://git.eden-emu.dev/x/Eden-Android-v0.0.4-standard.apk", l?.url)
    }
}
