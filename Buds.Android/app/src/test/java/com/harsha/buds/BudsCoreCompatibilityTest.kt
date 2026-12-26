package com.harsha.buds

import com.harsha.buds.audio.AudioLabController
import com.harsha.buds.audio.EqPreset
import com.harsha.buds.data.BudsPreferencesRepository
import com.harsha.buds.data.CustomEqPreset
import com.harsha.buds.domain.BatteryComponent
import com.harsha.buds.domain.BatteryFreshness
import com.harsha.buds.domain.BatteryReading
import com.harsha.buds.domain.BatterySource
import com.harsha.buds.domain.CompatibilityRegistry
import com.harsha.buds.protocol.RcspCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BudsCoreCompatibilityTest {
    private fun hex(s: String): ByteArray {
        val clean = s.replace(" ", "")
        return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    @Test
    fun deviceInfoRequestMatchesSharedVector() {
        val expected = hex("FEDCBA C0 02 0005 01FFFFFFFF EF")
        val actual = RcspCodec.encode(RcspCodec.createDeviceInfoRequest(1))
        assertArrayEquals(expected, actual)
    }

    @Test
    fun batteryDecodingDistinguishesZeroFromNull() {
        val zero = RcspCodec.decodeBatteryByte(0)
        assertEquals(0, zero.percent)
        assertFalse(zero.charging)

        val charging = RcspCodec.decodeBatteryByte(178.toByte())
        assertEquals(50, charging.percent)
        assertTrue(charging.charging)

        assertNull(RcspCodec.decodeBatteryByte(101).percent)
        assertNull(RcspCodec.decodeBatteryByte(255.toByte()).percent)
    }

    @Test
    fun garbagePrefixedFrameMatchesSharedVector() {
        val stream = hex("01 02 FE FE DC FEDCBA 00 0E 0002 00 2A EF")
        val (frame, consumed) = RcspCodec.tryRead(stream, stream.size)
        assertNotNull(frame)
        assertEquals(stream.size, consumed)
        assertEquals(0, frame!!.flags)
        assertEquals(14, frame.opcode)
        assertArrayEquals(hex("002A"), frame.body)
    }

    @Test
    fun rcspGatingBlocksGenericSppDevices() {
        val spp = setOf(RcspCodec.UUID_SPP)
        assertFalse(CompatibilityRegistry.canProbeRcsp("Generic Headset", spp))
        assertFalse(CompatibilityRegistry.canProbeRcsp("JBL Tune 770NC", spp))
        assertTrue(CompatibilityRegistry.canProbeRcsp("Redmi Buds 4 Active", spp))
        assertTrue(CompatibilityRegistry.canProbeRcsp("Unknown Model", setOf(RcspCodec.UUID_RCSP)))
        assertTrue(CompatibilityRegistry.canProbeRcsp("Generic Headset", spp, explicitLabOverride = true))
    }

    @Test
    fun batteryFreshnessEvaluatesNullZeroAndStaleProperly() {
        val now = 1_000_000L
        val zeroLive = BatteryReading("a", BatteryComponent.AGGREGATE, 0, false, BatterySource.OS_SYSTEM_API, now, now)
        val missing = BatteryReading("a", BatteryComponent.CASE, null, null, BatterySource.RCSP_PROTOCOL, now, null)

        assertTrue(zeroLive.isAvailable)
        assertEquals("0%", zeroLive.formatPercent())
        assertEquals(BatteryFreshness.LIVE, zeroLive.evaluatedFreshness(now + 10_000L))
        assertEquals(BatteryFreshness.STALE, zeroLive.evaluatedFreshness(now + 900_000L))
        assertFalse(missing.isAvailable)
        assertEquals("—", missing.formatPercent())
        assertEquals(BatteryFreshness.UNAVAILABLE, missing.evaluatedFreshness(now))
    }

    @Test
    fun flatPresetIsNeverMatchedWhenGainsAreNonZero() {
        val custom = listOf(CustomEqPreset("warm", "Warm", listOf(200, 100, 0, -100, -200)))
        assertEquals(EqPreset.FLAT.id, AudioLabController.computePresetMatch(listOf(0, 0, 0, 0, 0), custom))
        assertEquals("warm", AudioLabController.computePresetMatch(listOf(200, 100, 0, -100, -200), custom))
        assertEquals("custom", AudioLabController.computePresetMatch(listOf(300, 0, 0, 0, 0), custom))
    }

    @Test
    fun redactionMasksMacAddressesAndNames() {
        assertEquals("AA:**:**:**:FF", CompatibilityRegistry.redactAddress("AA:BB:CC:DD:EE:FF", redact = true))
        assertEquals("AA:BB:CC:DD:EE:FF", CompatibilityRegistry.redactAddress("AA:BB:CC:DD:EE:FF", redact = false))
        assertTrue(CompatibilityRegistry.redactName("Harsha Buds", redact = true).startsWith("Device-"))
    }

    @Test
    fun sharedFixtureVectorsMatchKotlinCodec() {
        var dir: File? = File(".").absoluteFile
        var fixtureFile: File? = null
        while (dir != null) {
            val candidate = File(dir, "shared/test-fixtures/rcsp-vectors.json")
            if (candidate.exists()) {
                fixtureFile = candidate
                break
            }
            dir = dir.parentFile
        }
        assertNotNull("Expected shared/test-fixtures/rcsp-vectors.json to exist", fixtureFile)

        val root = org.json.JSONObject(fixtureFile!!.readText())
        val reqBytes = RcspCodec.encode(RcspCodec.createDeviceInfoRequest(1))
        assertArrayEquals(hex(root.getString("deviceInfoRequestHex")), reqBytes)

        val batteryVectors = root.getJSONArray("batteryByteVectors")
        for (i in 0 until batteryVectors.length()) {
            val v = batteryVectors.getJSONObject(i)
            val decoded = RcspCodec.decodeBatteryByte(v.getInt("raw").toByte())
            val expectedPct = if (v.isNull("expectedPercent")) null else v.getInt("expectedPercent")
            assertEquals(expectedPct, decoded.percent)
            assertEquals(v.getBoolean("expectedCharging"), decoded.charging)
        }

        val splitFrames = root.getJSONArray("splitBatteryFrames")
        for (i in 0 until splitFrames.length()) {
            val tc = splitFrames.getJSONObject(i)
            val rawFrame = hex(tc.getString("frameHex"))
            val (frame, _) = RcspCodec.tryRead(rawFrame, rawFrame.size)
            assertNotNull(frame)
            val parsed = RcspCodec.parseDeviceInfoBattery(frame!!, tc.getInt("expectedSequence"))
            assertNotNull(parsed)
            val (report, error) = parsed!!
            if (tc.getBoolean("expectedError")) {
                assertNull(report)
                assertNotNull(error)
            } else {
                assertNull(error)
                assertNotNull(report)
                assertEquals(if (tc.isNull("expectedLeft")) null else tc.getInt("expectedLeft"), report!!.left.percent)
                assertEquals(tc.getBoolean("expectedLeftCharging"), report.left.charging)
                assertEquals(if (tc.isNull("expectedRight")) null else tc.getInt("expectedRight"), report.right.percent)
                assertEquals(tc.getBoolean("expectedRightCharging"), report.right.charging)
                assertEquals(if (tc.isNull("expectedCase")) null else tc.getInt("expectedCase"), report.case.percent)
                assertEquals(tc.getBoolean("expectedCaseCharging"), report.case.charging)
            }
        }
    }

    @Test
    fun customPresetJsonRoundTrips() {
        val original = listOf(CustomEqPreset("p1", "Desk", listOf(150, 0, 100, 200, 50)))
        val encoded = BudsPreferencesRepository.encodeCustomPresets(original)
        val decoded = BudsPreferencesRepository.decodeCustomPresets(encoded)
        assertEquals(1, decoded.size)
        assertEquals("Desk", decoded[0].name)
        assertEquals(listOf(150, 0, 100, 200, 50), decoded[0].gainsMb)
    }

    @Test
    fun updaterComparesVersionsAndValidatesReleaseJsonAndHost() {
        assertTrue(com.harsha.buds.update.GitHubUpdater.compareVersions("v1.0.1", "1.0.0") > 0)
        assertTrue(com.harsha.buds.update.GitHubUpdater.compareVersions("v2.0", "1.9.9") > 0)
        assertEquals(0, com.harsha.buds.update.GitHubUpdater.compareVersions("v1.0.0", "1.0.0"))
        assertTrue(com.harsha.buds.update.GitHubUpdater.compareVersions("v0.9.9", "1.0.0") < 0)

        assertTrue(com.harsha.buds.update.GitHubUpdater.isAllowedDownloadUrl("https://github.com/Harsha754-ml/buds/releases/download/v1.0.0/Buds-android-universal.apk"))
        assertTrue(com.harsha.buds.update.GitHubUpdater.isAllowedDownloadUrl("https://objects.githubusercontent.com/some-asset"))
        assertFalse(com.harsha.buds.update.GitHubUpdater.isAllowedDownloadUrl("http://evil.example.com/buds.apk"))
        assertFalse(com.harsha.buds.update.GitHubUpdater.isAllowedDownloadUrl("https://evil.example.com/buds.apk"))

        val sampleJson = """
            {
              "tag_name": "v1.1.0",
              "name": "Buds 1.1.0",
              "body": "Bug fixes",
              "html_url": "https://github.com/Harsha754-ml/buds/releases/tag/v1.1.0",
              "assets": [
                { "name": "Buds-win-x64.zip", "size": 100, "browser_download_url": "https://github.com/Harsha754-ml/buds/releases/download/v1.1.0/Buds-win-x64.zip" },
                { "name": "Buds-android-universal.apk", "size": 1500000, "browser_download_url": "https://github.com/Harsha754-ml/buds/releases/download/v1.1.0/Buds-android-universal.apk" }
              ]
            }
        """.trimIndent()
        val parsed = com.harsha.buds.update.GitHubUpdater.parseReleaseJson(sampleJson)
        assertNotNull(parsed)
        assertEquals("1.1.0", parsed!!.versionName)
        assertEquals("https://github.com/Harsha754-ml/buds/releases/download/v1.1.0/Buds-android-universal.apk", parsed.apkDownloadUrl)
        assertEquals(1500000L, parsed.apkSizeBytes)
    }
}
