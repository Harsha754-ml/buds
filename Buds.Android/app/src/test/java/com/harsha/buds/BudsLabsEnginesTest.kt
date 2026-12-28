package com.harsha.buds

import com.harsha.buds.labs.core.ExperimentRegistry
import com.harsha.buds.labs.core.LabCategory
import com.harsha.buds.labs.core.LabPreset
import com.harsha.buds.labs.core.PresetEngine
import com.harsha.buds.labs.core.RecordingExportEngine
import com.harsha.buds.labs.engines.AcousticsEngine
import com.harsha.buds.labs.engines.AiEngine
import com.harsha.buds.labs.engines.BiquadType
import com.harsha.buds.labs.engines.DspEngine
import com.harsha.buds.labs.engines.GaussianSplattingEngine
import com.harsha.buds.labs.engines.GridCell
import com.harsha.buds.labs.engines.NoiseAlgorithm
import com.harsha.buds.labs.engines.ProceduralEngine
import com.harsha.buds.labs.engines.SdrModulation
import com.harsha.buds.labs.engines.SensorEngine
import com.harsha.buds.labs.engines.SpatialEngine
import com.harsha.buds.labs.engines.VisionEngine
import com.harsha.buds.labs.engines.VisionFilter
import com.harsha.buds.labs.engines.WaveformType
import com.harsha.buds.labs.engines.WindowFunction
import com.harsha.buds.labs.engines.WirelessEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class BudsLabsEnginesTest {

    @Test
    fun registryHasUniqueIdsAndCoversAllTenLabs() {
        val ids = ExperimentRegistry.ALL.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        LabCategory.entries.forEach { cat ->
            assertTrue("Expected experiments for ${cat.title}", ExperimentRegistry.byCategory(cat).isNotEmpty())
        }
    }

    @Test
    fun dspFftFindsKnownSinePeakAndHandlesSilenceAndNaN() {
        val n = 2048
        val sr = 44100f
        val targetHz = 1000f
        val sig = FloatArray(n) { i -> (0.5 * sin(2.0 * PI * targetHz * i / sr)).toFloat() }
        val win = DspEngine.buildWindow(n, WindowFunction.HANN)
        val spec = DspEngine.magnitudeSpectrumDbfs(sig, n, win)
        val peakHz = DspEngine.peakFrequencyHz(spec, sr, n)
        assertTrue("Expected peak near 1000 Hz, got $peakHz", abs(peakHz - targetHz) < 15f)

        val bad = FloatArray(n) { if (it % 10 == 0) Float.NaN else 0f }
        val cleanSpec = DspEngine.magnitudeSpectrumDbfs(bad, n, win)
        assertTrue(cleanSpec.all { it.isFinite() })
        assertTrue(cleanSpec.all { it <= -100f })
    }

    @Test
    fun dspBiquadFiltersAreStableAndAccurate() {
        BiquadType.entries.forEach { type ->
            val coeffs = DspEngine.designBiquad(type, 1200.0, 48000.0, 1.0, 6.0)
            assertTrue("Filter $type should be stable", coeffs.isStable)
        }
        val peak = DspEngine.designBiquad(BiquadType.PEAKING, 1000.0, 48000.0, 1.2, 6.0)
        val gainAtFc = peak.responseAt(1000.0, 48000.0).first
        assertTrue("Peaking gain at fc should be ~6 dB, got $gainAtFc", abs(gainAtFc - 6.0) < 0.25)
    }

    @Test
    fun dspSignalGeneratorRespectsSafetyCeilingAndWavHeader() {
        WaveformType.entries.forEach { type ->
            val buf = DspEngine.generateSignal(type, 44100, 0.2f, 440f, 2000f, amplitude = 0.99f)
            assertTrue(buf.all { it.isFinite() && abs(it) <= 0.51f })
        }
        val wav = RecordingExportEngine.encodeMonoWav(FloatArray(100) { 0.1f }, 44100)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals(44 + 200, wav.size)
    }

    @Test
    fun dspProcessingLimitsPeaksAndMatchesLocalFingerprint() {
        val loud = FloatArray(1024) { 2.0f * sin(2.0 * PI * 440.0 * it / 22050.0).toFloat() }
        val res = DspEngine.processChain(loud, 22050, thresholdDb = -18f, ratio = 6f)
        assertTrue(res.samples.all { it.isFinite() && abs(it) <= 0.96f })
        assertTrue(res.maxGainReductionDb > 5f)

        val win = DspEngine.buildWindow(512, WindowFunction.HANN)
        val spec = DspEngine.magnitudeSpectrumDbfs(res.samples, 512, win)
        val fp = DspEngine.computeFingerprint("Test", spec)
        val match = DspEngine.matchLocalFingerprint(fp, listOf(fp))
        assertNotNull(match)
        assertEquals(1f, match!!.second, 0.001f)
    }

    @Test
    fun acousticsRt60AndRoomSimProduceValidEstimates() {
        val sr = 8000
        val imp = FloatArray(sr) { i -> kotlin.math.exp(-i / 1200.0).toFloat() }
        val (rt60, edc) = AcousticsEngine.estimateRt60Schroeder(imp, sr)
        assertNotNull(rt60)
        assertTrue(edc.isNotEmpty())
        assertTrue(rt60!! in 0.5f..1.6f)

        val sim = AcousticsEngine.simulateRoom(5f, 4f, 2.8f, 0.25f, 1f, 2f, 4f, 2f)
        assertTrue(sim.paths.size == 5) // direct + 4 walls
        assertTrue(sim.sabineRt60Sec > 0.2f && sim.eyringRt60Sec > 0.1f)
    }

    @Test
    fun proceduralGenerationIsDeterministicAndBounded() {
        NoiseAlgorithm.entries.forEach { algo ->
            val a = ProceduralEngine.generateField(algo, 32, seed = 999, scale = 4f, octaves = 3, erosionDrops = 50)
            val b = ProceduralEngine.generateField(algo, 32, seed = 999, scale = 4f, octaves = 3, erosionDrops = 50)
            assertTrue(a.contentEquals(b))
            assertTrue(a.all { it.isFinite() && it in 0f..1f })
        }
        assertTrue(ProceduralEngine.generateLSystem(2).isNotEmpty())
        val g0 = BooleanArray(16) { it in listOf(5, 6, 7) } // blinker
        val g1 = ProceduralEngine.stepGameOfLife(g0, 4)
        assertTrue(g1[2] && g1[6] && g1[10])
    }

    @Test
    fun wirelessWifiMappingAndVirtualSdrWork() {
        assertEquals(1 to "2.4 GHz", WirelessEngine.wifiFreqToChannel(2412))
        assertEquals(36 to "5 GHz", WirelessEngine.wifiFreqToChannel(5180))
        SdrModulation.entries.forEach { mod ->
            val frame = WirelessEngine.synthesizeSdr(mod, fftSize = 256)
            assertEquals(256, frame.spectrumDbfs.size)
            assertTrue(frame.spectrumDbfs.all { it.isFinite() })
        }
        val rawIq = ByteArray(128) { 128.toByte() }
        val parsed = WirelessEngine.parseU8Iq(rawIq, 64)
        assertEquals(64, parsed.iSamples.size)
    }

    @Test
    fun visionFiltersAndVoTranslationDetectShift() {
        val w = 80; val h = 60
        val img0 = VisionEngine.generateCalibrationTarget(w, h, shiftPx = 0)
        val img1 = VisionEngine.generateCalibrationTarget(w, h, shiftPx = 3)
        val g0 = VisionEngine.toGrayscale(img0)
        val g1 = VisionEngine.toGrayscale(img1)
        val blur = VisionEngine.gaussianBlur3x3(g0, w, h)
        assertTrue(VisionEngine.laplacianVariance(g0, w, h) > VisionEngine.laplacianVariance(blur, w, h))

        VisionFilter.entries.forEach { f ->
            val res = VisionEngine.apply(img0, w, h, f, prevGray = g0)
            assertEquals(w * h, res.processedArgb.size)
        }
        // Create a genuinely shifted copy of the entire scene (+3 px horizontally) to verify VO tracking.
        val shiftedGray = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val sx = (x - 3).coerceIn(0, w - 1)
            g0[y * w + sx]
        }
        val (dx, _) = SpatialEngine.estimateTranslationVo(g0, shiftedGray, w, h)
        assertTrue("Expected positive horizontal shift ~3px, got $dx", dx >= 2f)
    }

    @Test
    fun spatialPathfindingAndLidarWork() {
        val w = 10; val h = 10
        val obs = BooleanArray(w * h)
        for (y in 2..7) obs[y * w + 4] = true
        val aStar = SpatialEngine.findPath(w, h, obs, GridCell(1, 5), GridCell(8, 5), useAStar = true)
        val dijk = SpatialEngine.findPath(w, h, obs, GridCell(1, 5), GridCell(8, 5), useAStar = false)
        assertTrue(aStar.found && dijk.found)
        assertEquals(dijk.cost, aStar.cost, 0.01f)
        assertTrue(aStar.visited.size <= dijk.visited.size)
        assertEquals(36, SpatialEngine.castVirtualLidar(w, h, obs, 1.5f, 5.5f, 0f, 36, 8f).size)
    }

    @Test
    fun gaussianPlyAndSplatParsersValidateProperly() {
        val asciiPly = """
            ply
            format ascii 1.0
            element vertex 2
            property float x
            property float y
            property float z
            property float f_dc_0
            property float f_dc_1
            property float f_dc_2
            property float opacity
            end_header
            0.0 0.5 1.0 0.0 0.0 0.0 2.0
            1.0 0.0 0.0 1.0 -1.0 0.0 0.0
        """.trimIndent().toByteArray(Charsets.US_ASCII)
        val res = GaussianSplattingEngine.parsePly(asciiPly, "test.ply")
        assertTrue(res is com.harsha.buds.labs.engines.SplatParseResult.Success)
        assertEquals(2, (res as com.harsha.buds.labs.engines.SplatParseResult.Success).scene.splats.size)

        val bad = GaussianSplattingEngine.parsePly("garbage".toByteArray(), "bad.ply")
        assertTrue(bad is com.harsha.buds.labs.engines.SplatParseResult.Error)

        // Valid 32-byte .splat record
        val splatBuf = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
        splatBuf.putFloat(1f); splatBuf.putFloat(2f); splatBuf.putFloat(3f)
        splatBuf.putFloat(0.05f); splatBuf.putFloat(0.05f); splatBuf.putFloat(0.05f)
        splatBuf.put(200.toByte()); splatBuf.put(150.toByte()); splatBuf.put(100.toByte()); splatBuf.put(255.toByte())
        val sRes = GaussianSplattingEngine.parseSplatBinary(splatBuf.array(), "one.splat")
        assertTrue(sRes is com.harsha.buds.labs.engines.SplatParseResult.Success)
        assertFalse((sRes as com.harsha.buds.labs.engines.SplatParseResult.Success).scene.isSyntheticDemo)
    }

    @Test
    fun aiVadBenchmarksAndPresetCodecWork() {
        val silence = FloatArray(1024)
        assertFalse(AiEngine.analyzeVadAndEvent(silence).isSpeechLikely)
        val mat = AiEngine.benchmarkMatMul(32)
        val fft = AiEngine.benchmarkFft(10, 256)
        assertTrue(mat.elapsedMs >= 0.0 && fft.elapsedMs >= 0.0)
        assertEquals(64, AiEngine.sha256Bytes("buds".toByteArray()).length)

        val stats = SensorEngine.computeStats(listOf(1f, 2f, 3f, 4f, 5f))
        assertEquals(3f, stats.mean, 0.001f)
        assertEquals(1f, stats.min, 0.001f)
        assertEquals(5f, stats.max, 0.001f)

        val preset = LabPreset("p1", "dsp.filters", "Warm EQ", 1, 123L, mapOf("cutoff" to "800"))
        val decoded = PresetEngine.decodeJson(PresetEngine.encodeJson(listOf(preset)))
        assertEquals(1, decoded.size)
        assertEquals("800", decoded[0].parameters["cutoff"])
    }
}
