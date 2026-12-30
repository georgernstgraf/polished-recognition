package com.georgernstgraf.polishedrecognition.analyzer.bundle

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.georgernstgraf.polishedrecognition.audio.SilenceQuality
import com.georgernstgraf.polishedrecognition.audio.WavWriter
import com.georgernstgraf.polishedrecognition.pipeline.SessionBundle
import com.google.common.truth.Truth.assertThat
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * `qrecompute` (#129): the bundle-mode Q re-computation at the recorded
 * seam windows — the WAV exact anchor (the calibration reference), the OGG
 * tolerance path (inside tolerance accepted, outside `unanchored` with the
 * recorded Q kept), the k-consistent `qualityMin` bracket with the Q̂
 * fallback, and the own flag validation.
 */
class QRecomputeCommandTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val ffmpegAvailable: Boolean by lazy {
        try {
            val p = ProcessBuilder("ffmpeg", "-version").start()
            p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Synthetic session PCM: 1-kHz square (passes the 80-Hz high-pass and
     * survives the Opus encode) with a 100-ms zero dip every 1500 ms, so
     * every search window holds a SilenceQuality candidate.
     */
    private fun makePcm(totalMs: Int): ByteArray {
        val pcm = ByteArray(totalMs * 32)
        for (i in 0 until totalMs * 32 step 2) {
            val ms = i / 32
            val silent = ms % 1500 in 400..499
            val sample = if (silent) 0 else if (((i / 2) / 8) % 2 == 0) 3000 else -3000
            pcm[i] = (sample and 0xFF).toByte()
            pcm[i + 1] = ((sample shr 8) and 0xFF).toByte()
        }
        return pcm
    }

    /** One simulated device seam: boundary + the recorded quality block. */
    private class SimBoundary(
        val endMs: Long,
        val quality: MutableMap<String, Any?>,
        val forced: Boolean
    )

    /**
     * Simulates the device's #124 cut loop over [pcm] with the bootstrap
     * geometry (21 s slice, 30 % search window, axis k=0.65): each cut is
     * exactly what `FragmentPreparer.encodeAvailableFragments` produces, so
     * the fragments and their recorded quality blocks form a realistic bundle.
     */
    private fun simulate(pcm: ByteArray, fragCount: Int, qScaleBySeam: List<Double>): Pair<List<Long>, List<SimBoundary>> {
        val totalMs = pcm.size / 32L
        val bounds = mutableListOf(0L)
        val boundaries = mutableListOf<SimBoundary>()
        for (seam in 1 until fragCount) {
            val start = bounds.last()
            val windowEnd = start + 21_000
            val windowStart = windowEnd - 6_300
            require(windowEnd <= totalMs) { "synthetic PCM too short for $fragCount fragments" }
            val window = pcm.copyOfRange((windowStart * 32).toInt(), (windowEnd * 32).toInt())
            val r = SilenceQuality.evaluate(window, 16_000, 0.65, 100.0, 15)!!
            val cutMs = windowStart + r.cutOffset / 32L
            val map = linkedMapOf<String, Any?>(
                "M" to r.meanLevel,
                "min" to r.floorLevel,
                "max" to r.maxLevel,
                "X" to r.axis,
                "Q" to r.quality * qScaleBySeam[seam - 1],
                "centroidMs" to (cutMs - start).toDouble()
            )
            boundaries.add(SimBoundary(cutMs, map, !r.candidateFound))
            bounds.add(cutMs)
        }
        bounds.add(totalMs)
        return bounds to boundaries
    }

    private fun encodeOgg(wavBytes: ByteArray, target: File) {
        val source = File(target.parentFile, target.nameWithoutExtension + "-src.wav")
        source.writeBytes(wavBytes)
        val p = ProcessBuilder(
            "ffmpeg", "-y", "-v", "error", "-nostdin",
            "-i", source.absolutePath, "-c:a", "libopus", "-b:a", "32k", target.absolutePath
        ).start()
        if (!p.waitFor(60, TimeUnit.SECONDS) || p.exitValue() != 0) {
            throw AssertionError("ffmpeg OGG encode failed")
        }
        source.delete()
    }

    /**
     * Writes a bundle under `corpus/bundles/<sessionId>`:
     * WAV: bare `frag_*` uploads; OGG: fragment 0 bare, later fragments
     * composed `upload_*` with a 1000-ms head (recorded preRollMs 980 —
     * the truncated device value, so the head measurement is exercised).
     */
    private fun buildBundle(
        corpus: File,
        sessionId: String,
        pcm: ByteArray,
        frags: Int,
        ogg: Boolean,
        qScaleBySeam: List<Double>,
        mScale: Double = 1.0
    ) {
        val dir = File(corpus, "bundles/$sessionId")
        val uploads = File(dir, "uploads").apply { mkdirs() }
        val (bounds, boundaries) = simulate(pcm, frags, qScaleBySeam)
        if (mScale != 1.0) {
            for (b in boundaries) {
                val m = b.quality["M"] as Double
                val scaledM = m * mScale
                b.quality["M"] = scaledM
                b.quality["X"] = 0.65 * scaledM + 100.0
            }
        }
        val bundle = SessionBundle(sessionId)
        bundle.provider = SessionBundle.ProviderInfo(
            sttBaseUrl = "http://x/v1/", sttModel = "m",
            llmBaseUrl = null, llmModel = null, rawMode = false, compressAudio = ogg
        )
        for (i in 0 until frags) {
            val start = bounds[i]
            val end = bounds[i + 1]
            val f = bundle.fragment(i)
            f.startMs = start
            f.endMs = end
            if (i == 0 || !ogg) {
                val name = "frag_%06d.%s".format(i, if (ogg) "ogg" else "wav")
                val audio = pcm.copyOfRange((start * 32).toInt(), (end * 32).toInt())
                val target = File(uploads, name)
                if (ogg) encodeOgg(WavWriter.write(audio, 16_000), target)
                else target.writeBytes(WavWriter.write(audio, 16_000))
                f.uploadFile = name
            } else {
                val composed = pcm.copyOfRange(((start - 1000) * 32).toInt(), (end * 32).toInt())
                val name = "upload_%06d.ogg".format(i)
                encodeOgg(WavWriter.write(composed, 16_000), File(uploads, name))
                f.uploadFile = name
                f.preRollMs = 980
                f.stitched = true
            }
            if (i >= 1) {
                val b = boundaries[i - 1]
                f.quality = b.quality
                f.seamForced = b.forced
                f.stitched = (b.quality["Q"] as Double) < 10.0
            }
        }
        File(dir, "session.json").writeText(bundle.write())
    }

    private fun newCorpus(name: String = "corpus"): File {
        val corpus = tmp.newFolder(name)
        File(corpus, "bundles").mkdirs()
        return corpus
    }

    // --- the WAV exact anchor (calibration reference) ---------------------

    @Test
    fun `a WAV bundle anchors exactly and recomputes Q under axisK 075`() {
        val corpus = newCorpus()
        val frags = 3
        val pcm = makePcm(65_000)
        buildBundle(corpus, "20261016-0836-wavtest1", pcm, frags, ogg = false, qScaleBySeam = listOf(1.0, 1.0))

        val summary = QRecomputeCommand.execute(corpus, null, File(corpus, "results/test"), null, "test")!!

        assertThat(summary.anchored).isEqualTo(2)
        assertThat(summary.anchoredWavExact).isEqualTo(2)
        assertThat(summary.unanchored).isEqualTo(0)
        for (r in summary.rows) {
            assertThat(r.status).isEqualTo("anchored")
            assertThat(r.ogg).isFalse()
            assertThat(r.deviationM!!).isEqualTo(0.0)
            assertThat(r.deviationMin!!).isEqualTo(0.0)
            assertThat(r.deviationMax!!).isEqualTo(0.0)
            assertThat(r.deviationX!!).isEqualTo(0.0)
            assertThat(r.deviationQ!!).isEqualTo(0.0)
            assertThat(r.cutDeviationMs!!).isEqualTo(0.0)
            assertThat(r.recomputedQk065!!).isEqualTo(r.recordedQ!!)
            assertThat(r.geometrySliceSeconds).isWithin(1e-9).of(21.0)
            assertThat(r.geometryPercent).isWithin(1e-9).of(30.0)
            assertThat(r.recomputedQk075!!).isAtLeast(r.recomputedQk065!!)
            assertThat(r.cutOffsetDeltaMs075).isNotNull()
        }
        assertThat(File(corpus, "results/test/qrecompute.json").isFile).isTrue()
    }

    // --- OGG tolerance path -----------------------------------------------

    @Test
    fun `an OGG seam within the tolerance anchors and reports its deviation`() {
        assumeTrue(ffmpegAvailable)
        val corpus = newCorpus()
        val frags = 3
        val pcm = makePcm(65_000)
        buildBundle(corpus, "20261107-1116-ogg00001", pcm, frags, ogg = true, qScaleBySeam = listOf(1.0, 1.0))

        val summary = QRecomputeCommand.execute(corpus, null, null, null, "test")!!

        assertThat(summary.sessionsReconstructed).isEqualTo(1)
        val oggRows = summary.rows.filter { it.ogg == true }
        assertThat(oggRows).hasSize(2)
        val anchored = oggRows.filter { it.status == "anchored" }
        assertThat(anchored).isNotEmpty()
        for (r in anchored) {
            assertThat(r.deviationQ).isNotNull()
            assertThat(r.deviationM).isNotNull()
            assertThat(r.cutDeviationMs!!).isWithin(1e-9).of(0.0)
        }
        assertThat(summary.anchoredOgg).isEqualTo(anchored.size)
    }

    @Test
    fun `an OGG seam with M between 10 and 15 percent off still anchors (pre-filter not tighter than tolerance)`() {
        assumeTrue(ffmpegAvailable)
        val corpus = newCorpus()
        val frags = 3
        val pcm = makePcm(65_000)
        buildBundle(
            corpus, "20261107-1116-ogg00003", pcm, frags, ogg = true,
            qScaleBySeam = listOf(1.0, 1.0), mScale = 1.12
        )

        val summary = QRecomputeCommand.execute(corpus, null, null, null, "test")!!

        val oggRows = summary.rows.filter { it.ogg == true }
        assertThat(oggRows).hasSize(2)
        assertThat(oggRows.map { it.status }).containsExactly("anchored", "anchored")
        for (r in oggRows) {
            // Between the old 10 % pre-filter slack and the named 15 % tolerance.
            assertThat(r.deviationM!!).isGreaterThan(0.10)
            assertThat(r.deviationM!!).isLessThan(0.15)
        }
    }

    @Test
    fun `an OGG seam outside the tolerance is unanchored and keeps its recorded Q`() {
        assumeTrue(ffmpegAvailable)
        val corpus = newCorpus()
        val frags = 2
        val pcm = makePcm(50_000)
        // Q recorded at 3× the real value: far outside the named OGG tolerance.
        buildBundle(corpus, "20261107-1116-ogg00002", pcm, frags, ogg = true, qScaleBySeam = listOf(3.0))

        val summary = QRecomputeCommand.execute(corpus, null, null, null, "test")!!

        val row = summary.rows.single()
        assertThat(row.status).isEqualTo("unanchored")
        assertThat(row.reason).isNotNull()
        assertThat(row.reason).contains("Q")
        assertThat(row.recordedQ!!).isGreaterThan(0.0)
        assertThat(row.recomputedQk075).isNotNull() // best near-miss kept for the report
        assertThat(summary.unanchored).isEqualTo(1)
    }

    // --- the k-consistent bracket (Klammerregel) --------------------------

    private fun row(
        session: String,
        index: Int,
        status: String = "anchored",
        q065: Double? = null,
        q075: Double? = null,
        forced065: Boolean? = false,
        damaged: Boolean = false,
        recordedQ: Double? = q065,
        ogg: Boolean = true
    ) = QRecomputeCommand.SeamRow(
        session, index, status, recordedQ = recordedQ, ogg = ogg,
        recomputedQk065 = q065, recomputedQk075 = q075,
        recomputedForcedk065 = forced065, recomputedForcedk075 = forced065,
        damaged = damaged
    )

    @Test
    fun `the bracket uses the highest damaged Q and coverage outranks the cost bound`() {
        val rows = listOf(
            row("s", 1, q065 = 6.0, q075 = 12.0, damaged = true),
            row("s", 2, q065 = 8.0, q075 = 15.0, damaged = true),
            row("s", 3, q065 = 4.0, q075 = 7.0) // undamaged, cheaper
        )

        val result = QRecomputeCommand.computeBracket(rows, rows)

        assertThat(result.lowerBound).isWithin(1e-9).of(15.0)
        assertThat(result.costBound).isWithin(1e-9).of(7.0)
        // overlap: coverage wins — the smallest candidate strictly above 15
        assertThat(result.chosen).isWithin(1e-9).of(20.0)
    }

    @Test
    fun `an unanchored damaged seam enters through the band r_max and excludes forced seams`() {
        val anchored = listOf(
            // narrow band [3.03; 12.1] for recQ 6.05 holds only 2 rows -> wide band Q >= 1
            row("a", 1, q065 = 5.0, q075 = 10.0), // ratio 2.0 — sets r_max
            row("b", 2, q065 = 7.0, q075 = 7.0),  // ratio 1.0
            row("c", 3, q065 = 0.0, q075 = 9.0, forced065 = true), // forcedResult: excluded
            row("d", 4, q065 = 50.0, q075 = 100.0) // outside the narrow band
        )
        val damaged = row("x", 1, status = "unanchored", q065 = null, q075 = null, damaged = true, recordedQ = 6.05)
        val all = anchored + damaged

        val band = QRecomputeCommand.bandFor(anchored, 6.05)
        assertThat(band.label).isEqualTo("band Q ≥ 1")
        assertThat(band.rows).hasSize(3) // forced row excluded
        val result = QRecomputeCommand.computeBracket(all, anchored)

        val bracketRow = result.rows.single()
        assertThat(bracketRow.qHat075!!).isWithin(1e-9).of(6.05 * 2.0)
        assertThat(bracketRow.bandMax!!).isWithin(1e-9).of(2.0)
        assertThat(bracketRow.bandMaxSeam).contains("a:1")
        assertThat(bracketRow.bandN).isEqualTo(3)
        assertThat(result.lowerBound!!).isWithin(1e-9).of(12.1)
        assertThat(result.chosen!!).isWithin(1e-9).of(20.0)
    }

    @Test
    fun `the narrow band is used once it holds 20 anchored seams`() {
        val narrow = (1..20).map { i -> row("n", i, q065 = 5.0 + i * 0.1, q075 = (5.0 + i * 0.1) * 1.5) }
        val outlier = row("o", 1, q065 = 50.0, q075 = 500.0) // ratio 10, outside [Q/2; 2Q]
        val anchored = narrow + outlier
        val damaged = row("x", 1, status = "unanchored", q065 = null, q075 = null, damaged = true, recordedQ = 8.0)
        val all = anchored + damaged

        val band = QRecomputeCommand.bandFor(anchored, 8.0)
        assertThat(band.label).isEqualTo("band [Q/2; 2·Q]")
        assertThat(band.rows).hasSize(20)
        val result = QRecomputeCommand.computeBracket(all, anchored)

        val bracketRow = result.rows.single()
        assertThat(bracketRow.bandMax!!).isWithin(1e-9).of(1.5)
        assertThat(bracketRow.qHat075!!).isWithin(1e-9).of(8.0 * 1.5)
    }

    // --- flag validation --------------------------------------------------

    @Test
    fun `unknown flags are rejected by qrecompute itself`() {
        val thrown = runCatching {
            QRecomputeCommand.run(Args(listOf("--corpus", "nope", "--bogus", "1")))
        }.exceptionOrNull()
        assertThat(thrown).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(thrown!!.message).contains("--bogus")
    }
}
