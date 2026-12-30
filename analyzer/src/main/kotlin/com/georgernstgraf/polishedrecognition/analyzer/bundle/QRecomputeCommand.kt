package com.georgernstgraf.polishedrecognition.analyzer.bundle

import com.georgernstgraf.polishedrecognition.analyzer.Args
import com.georgernstgraf.polishedrecognition.analyzer.corpus.Corpus
import com.georgernstgraf.polishedrecognition.audio.FragmentPreparer
import com.georgernstgraf.polishedrecognition.audio.PcmConditioner
import com.georgernstgraf.polishedrecognition.audio.SilenceQuality
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * `qrecompute` — bundle-mode Q re-computation at the RECORDED seam
 * boundaries (#129).
 *
 * `scan` only reads the recorded Q values; `replay --ab` measures the TEXT
 * damage; this command re-evaluates the #126 [SilenceQuality] metric on the
 * reconstructed session PCM at the device's cut windows, under the recorded
 * knobs and under the candidate knobs (`axisK = 0.65 / 0.75`,
 * `axisC = 100.0`, `marginKMs = 150`), so the #129 parameter proposal is
 * built from every recorded boundary instead of analyzer-side re-tilings.
 *
 * The device geometry is `window = [sliceEnd − windowBytes, sliceEnd]`,
 * `sliceEnd = start_{i−1} + sliceBytes`, `cut = windowStart + cutOffset`
 * ([FragmentPreparer.encodeAvailableFragments]). Neither `sliceBytes` nor
 * `searchWindowBytes` is recorded in `session.json` — the window anchor
 * searches the #124 geometry (slice ≥ fragment length, search window 10–60 %,
 * bootstrap defaults 21 s / 30 %) for the window that reproduces the
 * recorded quality block (M/min/max/X/Q) and the recorded cut position
 * `startMs_i`.
 *
 * **Anchor rule:** cut position frame-exact, M/min/max/X/Q within a named
 * tolerance, deviation per seam in the report; the tolerance is calibrated/
 * proven on the WAV sessions (there the upload PCM IS the device PCM, exact
 * reproduction possible). WAV sessions must reproduce the block exactly; OGG
 * sessions use the named Opus tolerance below. A seam outside the tolerance
 * is `unanchored` and reported with its recorded Q — never silently guessed.
 *
 * The report computes the approved k-consistent `qualityMin` bracket
 * (Klammerregel): every Q is the k=0.75 value recomputed on the anchored
 * window; unanchored damaged OGG seams enter through the conservative
 * `Q̂(k=0.75) = recorded Q(k=0.65) × r_max`.
 */
object QRecomputeCommand {

    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    private val BYTES_PER_MS = FragmentPreparer.PCM_BYTES_PER_SECOND / 1000L

    /** Recorded metric block of one seam (`FragmentPreparer.logFragment`). */
    data class RecordedQuality(
        val mean: Double,
        val min: Double,
        val max: Double,
        val axis: Double,
        val q: Double,
        val centroidMs: Double?
    )

    /** The recorded knobs of the opo corpus (X = 0.65·M + 100). */
    const val RECORDED_AXIS_K = 0.65
    const val AXIS_C = FragmentPreparer.DEFAULT_AXIS_C
    const val MARGIN_MS = FragmentPreparer.DEFAULT_MARGIN_K_MS

    /**
     * Named anchor tolerance. WAV sessions: exact (the upload PCM is the
     * device PCM — the calibration reference). OGG sessions: sized from the
     * measured Opus coding variance (two independent encodings of the same
     * 938-ms pre-roll: frame-RMS deviation median 4.7 %, p90 26.9 %); the
     * P5 floor `min` is the fragile statistic (observed −17 % to −42 % on an
     * OGG seam while M moved −3…−6 % and max −4…−10 %), hence its wider
     * band.
     */
    data class AnchorTolerance(
        val relativeM: Double,
        val relativeMin: Double,
        val relativeMax: Double,
        val relativeX: Double,
        val relativeQ: Double,
        val absoluteQ: Double
    ) {
        val isExact: Boolean
            get() = relativeM == 0.0 && relativeMin == 0.0 && relativeMax == 0.0 &&
                relativeX == 0.0 && relativeQ == 0.0 && absoluteQ == 0.0
    }

    val WAV_TOLERANCE = AnchorTolerance(0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
    val OGG_TOLERANCE = AnchorTolerance(0.15, 0.50, 0.15, 0.15, 0.25, 1.0)

    private const val EXACT_EPS = 1e-6

    /**
     * B2: margin on top of the named M tolerance for the anchor's
     * window pre-filter. The pre-filter compares the recorded M against a
     * frame-quantized approximate mean ([SessionLevels.approximateMean]) —
     * a window may start mid-frame and the exact mean drops the trailing
     * partial frame — so the pre-filter must never reject a window the
     * exact check would accept. The effective pre-filter slack for OGG is
     * `relativeM + 0.10 = 25 %` (the named 15 % tolerance plus this
     * one-frame margin); for the exact WAV sessions it stays 10 % as
     * before. The authoritative acceptance remains [mismatch] with the
     * named tolerance.
     */
    private const val PRE_FILTER_FRAME_MARGIN = 0.10

    internal fun toleranceFor(ogg: Boolean): AnchorTolerance =
        if (ogg) OGG_TOLERANCE else WAV_TOLERANCE

    internal val isExactWavTolerance: Boolean get() = WAV_TOLERANCE.isExact

    /** Candidate `qualityMin` grid: {1, 5, 10, 20, 40, 80} then doubling (open). */
    fun candidates(): List<Double> {
        val out = mutableListOf(1.0, 5.0)
        var c = 10.0
        while (c <= 10_240.0) {
            out.add(c)
            c *= 2.0
        }
        return out
    }

    private data class Geometry(val sliceSeconds: Double, val percent: Double)

    private class Deviation(
        val absM: Double, val absMin: Double, val absMax: Double, val absX: Double, val absQ: Double,
        val relM: Double, val relMin: Double, val relMax: Double, val relX: Double, val relQ: Double,
        val absCutMs: Double
    ) {
        fun worstRelative(): Double = maxOf(relM, relMin, relMax, relX, relQ)
    }

    private class Anchor(
        val anchored: Boolean,
        val geometry: Geometry?,
        val result65: SilenceQuality.Result?,
        val result75: SilenceQuality.Result?,
        val windowStartMs: Double?,
        val windowEndMs: Double?,
        val deviation: Deviation?,
        val mismatch: String?
    )

    /** Per-seam result — one row of `qrecompute.json`. */
    class SeamRow(
        val sessionId: String,
        val index: Int,
        val status: String,
        val reason: String? = null,
        val uploadFile: String? = null,
        val ogg: Boolean? = null,
        val recordedQ: Double? = null,
        val recordedM: Double? = null,
        val recordedMin: Double? = null,
        val recordedMax: Double? = null,
        val recordedX: Double? = null,
        val recordedCentroidMs: Double? = null,
        val recordedStitched: Boolean? = null,
        val recordedForced: Boolean? = null,
        val geometrySliceSeconds: Double? = null,
        val geometryPercent: Double? = null,
        val windowStartMs: Double? = null,
        val windowEndMs: Double? = null,
        val recomputedQk065: Double? = null,
        val recomputedQk075: Double? = null,
        val recomputedCutOffsetMs: Double? = null,
        val cutOffsetDeltaMs075: Double? = null,
        val recomputedForcedk065: Boolean? = null,
        val recomputedForcedk075: Boolean? = null,
        val deviationM: Double? = null,
        val deviationMin: Double? = null,
        val deviationMax: Double? = null,
        val deviationX: Double? = null,
        val deviationQ: Double? = null,
        val cutDeviationMs: Double? = null,
        val mismatch: String? = null,
        val damaged: Boolean = false,
        val qHat075: Double? = null,
        val bandNote: String? = null
    )

    class BracketRow(
        val seam: String,
        val recordedQ: Double?,
        val recomputedQk075: Double?,
        val qHat075: Double?,
        val usedQ: Double?,
        val band: String? = null,
        val bandN: Int? = null,
        val bandMedian: Double? = null,
        val bandP99: Double? = null,
        val bandMax: Double? = null,
        val bandMaxSeam: String? = null,
        val note: String? = null
    )

    class Summary(
        val runId: String,
        val bundlesLoaded: Int,
        val sessionsReconstructed: Int,
        val sessionsDiscarded: Int,
        val sessionsSkipped: Int,
        val seamsMeasured: Int,
        val anchored: Int,
        val unanchored: Int,
        val noAudio: Int,
        val anchoredWavExact: Int,
        val anchoredOgg: Int,
        val lowerBound: Double?,
        val costBound: Double?,
        val chosenQualityMin: Double?,
        val bracket: List<BracketRow>,
        val corpusSeams: Int,
        val countsRecordedBelow: Map<String, Int>,
        val stitchShareRecordedBelow: Map<String, Double>,
        val rows: List<SeamRow>
    )

    data class BandRow(
        val sessionId: String,
        val index: Int,
        val q065: Double,
        val q075: Double,
        val ratio: Double
    )

    fun run(args: Args) {
        val allowed = setOf("corpus", "run-id", "session", "out", "damage-from")
        val unknown = args.optionNames() - allowed
        if (unknown.isNotEmpty()) {
            throw IllegalArgumentException(
                "qrecompute: unknown flag(s): ${unknown.sorted().joinToString(", ") { "--$it" }}"
            )
        }
        if (args.positionals.isNotEmpty()) {
            throw IllegalArgumentException("qrecompute: unexpected argument(s): ${args.positionals.joinToString(" ")}")
        }
        val corpus = Corpus.locate(args.requireOne("corpus"))
        val sessionFilter = args.opt("session")
        val runId = args.optOr(
            "run-id",
            "qrecompute-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        )
        val outDir: File = args.opt("out")?.let { File(it) } ?: corpus.resultsDir(runId)
        val damageDir = args.opt("damage-from")?.let { File(it) }
        execute(corpus.dir, sessionFilter, outDir, damageDir, runId)
    }

    /**
     * The testable core: evaluates every measured seam of the corpus and
     * writes `qrecompute.json` into [outDir] (null = write nothing).
     */
    internal fun execute(
        corpusDir: File,
        sessionFilter: String?,
        outDir: File?,
        damageDir: File?,
        runId: String
    ): Summary? {
        val bundles = BundleIo.loadAll(File(corpusDir, "bundles"))
            .filter { (_, b) -> sessionFilter == null || (b.sessionId ?: "").contains(sessionFilter) }
        if (bundles.isEmpty()) {
            println("no session.json under ${File(corpusDir, "bundles").path}")
            return null
        }
        val damaged = loadDamagedSeams(corpusDir, damageDir)

        var reconstructed = 0
        var discarded = 0
        var skipped = 0
        val rows = mutableListOf<SeamRow>()

        for ((file, bundle) in bundles) {
            val sessionId = bundle.sessionId ?: file.parentFile?.name ?: "?"
            val fragments = bundle.fragments.sortedBy { it.index }
            val measured = fragments.filter { it.index >= 1 && qualityOf(it) != null }

            val reconstructedBundle = ReconstructCommand.reconstructBundle(file.parentFile ?: file)
            when (reconstructedBundle.kind) {
                ReconstructCommand.Kind.RECONSTRUCTED -> reconstructed++
                ReconstructCommand.Kind.DISCARDED -> discarded++
                ReconstructCommand.Kind.SKIPPED -> skipped++
            }
            val pcm = reconstructedBundle.pcm
            if (reconstructedBundle.kind != ReconstructCommand.Kind.RECONSTRUCTED || pcm == null) {
                val why = reconstructedBundle.reason ?: reconstructedBundle.kind.name.lowercase()
                for (f in measured) {
                    val q = qualityOf(f)!!
                    rows.add(
                        SeamRow(
                            sessionId, f.index, "no-audio",
                            reason = why,
                            uploadFile = f.uploadFile,
                            ogg = f.uploadFile?.let { isOgg(it) },
                            recordedQ = q.q, recordedM = q.mean, recordedMin = q.min,
                            recordedMax = q.max, recordedX = q.axis,
                            recordedCentroidMs = q.centroidMs,
                            recordedStitched = f.stitched, recordedForced = f.seamForced,
                            damaged = (sessionId to f.index) in damaged
                        )
                    )
                }
                continue
            }

            val levels = SessionLevels(pcm)
            var preferred: Geometry? = null
            for (f in measured) {
                val q = qualityOf(f)!!
                val prev = fragments.firstOrNull { it.index == f.index - 1 }
                val prevStart = prev?.startMs
                val cutStart = f.startMs
                val ogg = f.uploadFile?.let { isOgg(it) } ?: false
                if (prevStart == null || cutStart == null || cutStart <= prevStart) {
                    rows.add(
                        SeamRow(
                            sessionId, f.index, "unanchored",
                            reason = "missing/invalid boundary (startMs)",
                            uploadFile = f.uploadFile, ogg = ogg,
                            recordedQ = q.q, recordedM = q.mean, recordedMin = q.min,
                            recordedMax = q.max, recordedX = q.axis,
                            recordedCentroidMs = q.centroidMs,
                            recordedStitched = f.stitched, recordedForced = f.seamForced,
                            damaged = (sessionId to f.index) in damaged
                        )
                    )
                    continue
                }
                val anchor = findAnchor(
                    pcm, levels, prevStart, cutStart, q, f.seamForced == true, ogg, preferred
                )
                if (anchor.anchored && anchor.geometry != null && preferred == null) {
                    preferred = anchor.geometry
                }
                val r65 = anchor.result65
                val r75 = anchor.result75
                val dev = anchor.deviation
                rows.add(
                    SeamRow(
                        sessionId, f.index,
                        if (anchor.anchored) "anchored" else "unanchored",
                        reason = if (anchor.anchored) null else anchor.mismatch,
                        uploadFile = f.uploadFile, ogg = ogg,
                        recordedQ = q.q, recordedM = q.mean, recordedMin = q.min,
                        recordedMax = q.max, recordedX = q.axis,
                        recordedCentroidMs = q.centroidMs,
                        recordedStitched = f.stitched, recordedForced = f.seamForced,
                        geometrySliceSeconds = anchor.geometry?.sliceSeconds,
                        geometryPercent = anchor.geometry?.percent,
                        windowStartMs = anchor.windowStartMs,
                        windowEndMs = anchor.windowEndMs,
                        recomputedQk065 = r65?.quality,
                        recomputedQk075 = r75?.quality,
                        recomputedCutOffsetMs = r65?.let { it.cutOffset / BYTES_PER_MS.toDouble() },
                        cutOffsetDeltaMs075 = if (r65 != null && r75 != null) {
                            (r75.cutOffset - r65.cutOffset) / BYTES_PER_MS.toDouble()
                        } else null,
                        recomputedForcedk065 = r65?.let { !it.candidateFound },
                        recomputedForcedk075 = r75?.let { !it.candidateFound },
                        deviationM = dev?.relM, deviationMin = dev?.relMin,
                        deviationMax = dev?.relMax, deviationX = dev?.relX,
                        deviationQ = dev?.relQ, cutDeviationMs = dev?.absCutMs,
                        mismatch = if (anchor.anchored) null else anchor.mismatch,
                        damaged = (sessionId to f.index) in damaged
                    )
                )
            }
        }

        val anchoredRows = rows.filter { it.status == "anchored" }
        val tolWavExact = anchoredRows.count { it.ogg == false }
        val tolOgg = anchoredRows.count { it.ogg == true }

        val bracketResult = computeBracket(rows, anchoredRows)
        val candidates = candidates()
        val allRecordedQ = bundles.flatMap { (_, b) ->
            b.fragments.filter { it.index >= 1 }.mapNotNull { qualityOf(it)?.q }
        }
        val countsRecorded = candidates.associate { c -> fmt(c) to allRecordedQ.count { it < c } }
        val stitchShare = candidates.associate { c ->
            val n = countsRecorded[fmt(c)] ?: 0
            fmt(c) to (if (allRecordedQ.isEmpty()) 0.0 else n * 100.0 / allRecordedQ.size)
        }

        val summary = Summary(
            runId = runId,
            bundlesLoaded = bundles.size,
            sessionsReconstructed = reconstructed,
            sessionsDiscarded = discarded,
            sessionsSkipped = skipped,
            seamsMeasured = rows.size,
            anchored = anchoredRows.size,
            unanchored = rows.count { it.status == "unanchored" },
            noAudio = rows.count { it.status == "no-audio" },
            anchoredWavExact = tolWavExact,
            anchoredOgg = tolOgg,
            lowerBound = bracketResult.lowerBound,
            costBound = bracketResult.costBound,
            chosenQualityMin = bracketResult.chosen,
            bracket = bracketResult.rows,
            corpusSeams = allRecordedQ.size,
            countsRecordedBelow = countsRecorded,
            stitchShareRecordedBelow = stitchShare,
            rows = rows
        )
        printReport(summary, candidates)
        if (outDir != null) {
            outDir.mkdirs()
            File(outDir, "qrecompute.json").writeText(gson.toJson(summary))
            println()
            println("written: ${File(outDir, "qrecompute.json").path}")
        }
        return summary
    }

    // --- the bracket (Klammerregel) ---------------------------------------

    internal class BracketResult(
        val lowerBound: Double?,
        val costBound: Double?,
        val chosen: Double?,
        val rows: List<BracketRow>
    )

    /**
     * The approved k-consistent bracket: lower bound = highest Q of every
     * proven-damaged seam at k=0.75 (or its conservative Q̂ for an unanchored
     * seam: recorded Q(k=0.65) × r_max, where r_max comes from anchored,
     * non-forced seams with recomputed Q(k=0.65) in the named band around
     * the seam's recorded Q — `[Q/2; 2·Q]`, and `Q ≥ 1` when that band holds
     * fewer than 20 seams). Chosen = smallest candidate strictly above the
     * lower bound; coverage outranks the cost bound.
     */
    internal fun computeBracket(rows: List<SeamRow>, anchoredRows: List<SeamRow>): BracketResult {
        val damagedRows = rows.filter { it.damaged }
        val bracketRows = mutableListOf<BracketRow>()
        val usedValues = mutableListOf<Double>()
        for (d in damagedRows) {
            val label = "${d.sessionId}:${d.index}"
            if (d.status == "anchored" && d.recomputedQk075 != null) {
                usedValues.add(d.recomputedQk075)
                bracketRows.add(
                    BracketRow(
                        seam = label,
                        recordedQ = d.recordedQ,
                        recomputedQk075 = d.recomputedQk075,
                        qHat075 = null,
                        usedQ = d.recomputedQk075
                    )
                )
            } else if (d.recordedQ != null && d.recordedQ > 0.0) {
                val recQ = d.recordedQ
                val band = bandFor(anchoredRows, recQ)
                if (band.rows.isEmpty()) {
                    bracketRows.add(
                        BracketRow(
                            seam = label, recordedQ = recQ, recomputedQk075 = null,
                            qHat075 = null, usedQ = null, band = band.label, bandN = 0,
                            note = "no anchored non-forced seam in band — pair unverified for this seam"
                        )
                    )
                } else {
                    val maxRow = band.rows.maxByOrNull { it.ratio }!!
                    val qHat = recQ * maxRow.ratio
                    usedValues.add(qHat)
                    bracketRows.add(
                        BracketRow(
                            seam = label, recordedQ = recQ, recomputedQk075 = null,
                            qHat075 = qHat, usedQ = qHat,
                            band = band.label, bandN = band.rows.size,
                            bandMedian = median(band.rows.map { it.ratio }),
                            bandP99 = percentile(band.rows.map { it.ratio }, 99.0),
                            bandMax = maxRow.ratio,
                            bandMaxSeam = "${maxRow.sessionId}:${maxRow.index} " +
                                "(Q ${fmt(maxRow.q065)}→${fmt(maxRow.q075)})"
                        )
                    )
                }
            } else {
                bracketRows.add(
                    BracketRow(
                        seam = label, recordedQ = d.recordedQ, recomputedQk075 = null,
                        qHat075 = null, usedQ = null, note = "no usable Q value"
                    )
                )
            }
        }
        val lowerBound = usedValues.maxOrNull()
        val costBound = anchoredRows
            .filter { !it.damaged && it.recomputedQk075 != null }
            .minOfOrNull { it.recomputedQk075!! }
        val chosen = lowerBound?.let { lb -> candidates().firstOrNull { it > lb + 1e-9 } }
        return BracketResult(lowerBound, costBound, chosen, bracketRows)
    }

    internal class Band(val rows: List<BandRow>, val label: String)

    internal fun bandFor(anchoredRows: List<SeamRow>, recQ: Double): Band {
        val nonForced = anchoredRows.filter {
            it.recomputedForcedk065 == false &&
                it.recomputedQk065 != null && it.recomputedQk075 != null &&
                it.recomputedQk065 > 0.0
        }
        fun rows(predicate: (Double) -> Boolean): List<BandRow> =
            nonForced.filter { predicate(it.recomputedQk065!!) }.map { r ->
                val q65 = r.recomputedQk065!!
                val q75 = r.recomputedQk075!!
                BandRow(r.sessionId, r.index, q65, q75, q75 / q65)
            }
        val narrow = rows { q -> q >= recQ / 2.0 && q <= recQ * 2.0 }
        if (narrow.size >= 20) return Band(narrow, "band [Q/2; 2·Q]")
        return Band(rows { it >= 1.0 }, "band Q ≥ 1")
    }

    // --- anchor search ----------------------------------------------------

    private class SessionLevels(pcm: ByteArray) {
        private val levels: DoubleArray
        private val prefix: DoubleArray

        init {
            val hp = PcmConditioner.highPassOnly(pcm, 16_000)
            val frames = hp.size / SilenceQuality.FRAME_BYTES
            levels = DoubleArray(frames)
            for (frame in 0 until frames) {
                val base = frame * SilenceQuality.FRAME_BYTES
                var sum = 0L
                for (i in 0 until SilenceQuality.FRAME_BYTES step 2) {
                    val sample = ((hp[base + i + 1].toInt() shl 8) or (hp[base + i].toInt() and 0xFF))
                    sum += sample.toLong() * sample
                }
                levels[frame] = sqrt(sum.toDouble() / 160.0)
            }
            prefix = DoubleArray(frames + 1)
            for (i in frames - 1 downTo 0) prefix[i] = prefix[i + 1] + levels[i]
        }

        /** Approximate mean of the window [fromBytes, toBytes) (1-frame granularity). */
        fun approximateMean(fromBytes: Long, toBytes: Long): Double {
            val f0 = (fromBytes / SilenceQuality.FRAME_BYTES).toInt().coerceIn(0, levels.size)
            val f1 = (toBytes / SilenceQuality.FRAME_BYTES).toInt().coerceIn(0, levels.size)
            if (f1 <= f0) return Double.NaN
            return (prefix[f0] - prefix[f1]) / (f1 - f0)
        }
    }

    private fun findAnchor(
        pcm: ByteArray,
        levels: SessionLevels,
        prevStartMs: Long,
        cutStartMs: Long,
        recorded: RecordedQuality,
        recordedForced: Boolean,
        ogg: Boolean,
        preferred: Geometry?
    ): Anchor {
        val tolerance = toleranceFor(ogg)
        val prevBytes = prevStartMs * BYTES_PER_MS
        val cutBytes = cutStartMs * BYTES_PER_MS
        val fragmentMs = cutStartMs - prevStartMs
        if (fragmentMs <= 0) {
            return Anchor(false, null, null, null, null, null, null, "empty fragment")
        }
        val seen = HashSet<Geometry>()
        val geometries = ArrayList<Geometry>()
        fun add(g: Geometry) {
            if (seen.add(g)) geometries.add(g)
        }
        preferred?.let { add(it) }
        add(Geometry(FragmentPreparer.DEFAULT_SLICE_SECONDS, FragmentPreparer.DEFAULT_SEARCH_PERCENT))
        val fragSeconds = fragmentMs / 1000.0
        val sliceLow = max(5.0, ceil(fragSeconds * 2.0) / 2.0)
        val sliceHigh = minOf(180.0, fragSeconds * 2.5 + 0.5)
        var s = sliceLow
        while (s <= sliceHigh + 1e-9) {
            val base = (s * 2.0).toInt() / 2.0
            for (p in 10..60) add(Geometry(base, p.toDouble()))
            s += 0.5
        }

        var best: Anchor? = null
        val frameBytes = SilenceQuality.FRAME_BYTES.toLong()
        for (g in geometries) {
            val sliceBytes = (g.sliceSeconds * FragmentPreparer.PCM_BYTES_PER_SECOND).toLong()
            val windowBytes = (sliceBytes * g.percent / 100.0).toLong()
            if (windowBytes <= 0L || windowBytes > sliceBytes) continue
            val windowStartBytes = prevBytes + sliceBytes - windowBytes
            val windowEndBytes = prevBytes + sliceBytes
            if (windowStartBytes < 0 || windowEndBytes > pcm.size) continue
            val cutOffset = cutBytes - windowStartBytes
            if (cutOffset < 0 || cutOffset > windowBytes) continue
            if ((cutOffset - frameBytes / 2) % frameBytes != 0L) continue
            val approx = levels.approximateMean(windowStartBytes, windowEndBytes)
            val preFilterSlack = tolerance.relativeM + PRE_FILTER_FRAME_MARGIN
            if (!approx.isNaN() && abs(approx - recorded.mean) > preFilterSlack * max(1.0, recorded.mean)) continue

            val window = pcm.copyOfRange(windowStartBytes.toInt(), windowEndBytes.toInt())
            val r65 = SilenceQuality.evaluate(
                window, 16_000, RECORDED_AXIS_K, AXIS_C, MARGIN_MS / 10
            ) ?: continue
            val cutPos = windowStartBytes + r65.cutOffset
            val cutExact = cutPos == cutBytes
            val dev = deviations(recorded, r65, cutBytes, cutPos)
            val mismatch = mismatch(tolerance, recorded, dev, cutExact, recordedForced, r65.candidateFound)
            val r75 = SilenceQuality.evaluate(window, 16_000, 0.75, AXIS_C, MARGIN_MS / 10)
            if (mismatch == null) {
                return Anchor(
                    true, g, r65, r75,
                    windowStartBytes / BYTES_PER_MS.toDouble(),
                    windowEndBytes / BYTES_PER_MS.toDouble(),
                    dev, null
                )
            }
            if (best == null || dev.worstRelative() < best.deviation!!.worstRelative()) {
                best = Anchor(
                    false, g, r65, r75,
                    windowStartBytes / BYTES_PER_MS.toDouble(),
                    windowEndBytes / BYTES_PER_MS.toDouble(),
                    dev, mismatch
                )
            }
        }
        return best ?: Anchor(false, null, null, null, null, null, null, "no window candidate in the #124 geometry")
    }

    private fun deviations(
        rec: RecordedQuality,
        r: SilenceQuality.Result,
        recordedCutBytes: Long,
        cutPosBytes: Long
    ): Deviation {
        val absM = abs(r.meanLevel - rec.mean)
        val absMin = abs(r.floorLevel - rec.min)
        val absMax = abs(r.maxLevel - rec.max)
        val absX = abs(r.axis - rec.axis)
        val absQ = abs(r.quality - rec.q)
        return Deviation(
            absM = absM, absMin = absMin, absMax = absMax, absX = absX, absQ = absQ,
            relM = absM / max(1.0, abs(rec.mean)),
            relMin = absMin / max(1.0, abs(rec.min)),
            relMax = absMax / max(1.0, abs(rec.max)),
            relX = absX / max(1.0, abs(rec.axis)),
            relQ = absQ / max(1.0, abs(rec.q)),
            absCutMs = abs(cutPosBytes - recordedCutBytes) / BYTES_PER_MS.toDouble()
        )
    }

    private fun mismatch(
        t: AnchorTolerance,
        rec: RecordedQuality,
        d: Deviation,
        cutExact: Boolean,
        recordedForced: Boolean,
        candidateFound: Boolean
    ): String? {
        val parts = mutableListOf<String>()
        fun metric(label: String, absDiff: Double, ref: Double, relTol: Double): String? {
            if (t.isExact) {
                return if (absDiff > EXACT_EPS) "$label off by %.6f (exact required)".format(absDiff) else null
            }
            val limit = relTol * max(1.0, abs(ref)) + EXACT_EPS
            return if (absDiff > limit) "$label %.1f%% off".format(absDiff / max(1.0, abs(ref)) * 100) else null
        }
        if (!cutExact) parts.add("cut position %.1f ms off (frame-exact required)".format(d.absCutMs))
        metric("M", d.absM, rec.mean, t.relativeM)?.let { parts.add(it) }
        metric("min", d.absMin, rec.min, t.relativeMin)?.let { parts.add(it) }
        metric("max", d.absMax, rec.max, t.relativeMax)?.let { parts.add(it) }
        metric("X", d.absX, rec.axis, t.relativeX)?.let { parts.add(it) }
        metric("Q", d.absQ, rec.q, t.relativeQ)?.let { parts.add(it) }
        if (recordedForced != !candidateFound) {
            parts.add("forced/candidate mismatch (recorded forced=$recordedForced, recomputed candidateFound=$candidateFound)")
        }
        return if (parts.isEmpty()) null else parts.joinToString("; ")
    }

    // --- damage evidence from replay --ab --------------------------------

    private fun loadDamagedSeams(corpusDir: File, damageDir: File?): Set<Pair<String, Int>> {
        val dirs = mutableListOf<File>()
        if (damageDir != null) {
            dirs.add(damageDir)
        } else {
            File(corpusDir, "results").listFiles()
                ?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { dirs.add(it) }
        }
        val damaged = mutableSetOf<Pair<String, Int>>()
        for (dir in dirs) {
            val f = File(dir, "replay.json")
            if (!f.isFile) continue
            val arr = try {
                gson.fromJson(f.readText(), com.google.gson.JsonArray::class.java)
            } catch (_: Exception) {
                continue
            }
            for (el in arr) {
                val obj = el.asJsonObject
                val sid = obj.get("sessionId")?.asString ?: continue
                val idx = obj.get("index")?.asInt ?: continue
                val attempts = obj.getAsJsonArray("attempts") ?: continue
                var recordedText: String? = null
                var bareText: String? = null
                for (a in attempts) {
                    val ao = a.asJsonObject
                    val arm = ao.get("arm")?.asString ?: continue
                    val text = ao.get("text")?.takeIf { !it.isJsonNull }?.asString
                    if (arm.startsWith("recorded") && recordedText == null) recordedText = text
                    if (arm == "bare" && bareText == null) bareText = text
                }
                if (recordedText != null && bareText != null && recordedText.trim() != bareText.trim()) {
                    damaged.add(sid to idx)
                }
            }
        }
        return damaged
    }

    // --- report -----------------------------------------------------------

    private fun printReport(s: Summary, candidates: List<Double>) {
        println("qrecompute run: ${s.runId}")
        println("sessions: ${s.bundlesLoaded} loaded, ${s.sessionsReconstructed} reconstructed, " +
            "${s.sessionsDiscarded} discarded, ${s.sessionsSkipped} skipped")
        println("seams (quality block): ${s.seamsMeasured} — anchored ${s.anchored} " +
            "(WAV exact ${s.anchoredWavExact}, OGG within tolerance ${s.anchoredOgg}), " +
            "unanchored ${s.unanchored}, no-audio ${s.noAudio}")
        println()
        println("%-28s %4s %-9s %7s %7s %7s %8s %8s %6s %6s".format(
            "session", "seam", "status", "recQ", "Q065", "Q075", "cutOff", "dCut75", "strchd", "forced"))
        for (r in s.rows) {
            val status = if (r.status == "anchored" && r.ogg == true) "anchored*" else r.status
            println("%-28s %4d %-9s %7s %7s %7s %8s %8s %6s %6s".format(
                r.sessionId, r.index, status,
                q(r.recordedQ), q(r.recomputedQk065), q(r.recomputedQk075),
                r.recomputedCutOffsetMs?.let { "%.1f".format(it) } ?: "-",
                r.cutOffsetDeltaMs075?.let { "%.1f".format(it) } ?: "-",
                r.recordedStitched?.toString() ?: "-",
                r.recordedForced?.toString() ?: "-"
            ))
            if (r.status != "anchored") {
                println("      reason: ${r.reason ?: "-"}; recorded Q kept as evidence: ${q(r.recordedQ)}")
            } else {
                println("      window ${r.geometrySliceSeconds?.let { "%.1f".format(it) }} s / " +
                    "${r.geometryPercent?.let { "%.0f".format(it) }}% " +
                    "[${r.windowStartMs?.let { "%.0f".format(it) }}, ${r.windowEndMs?.let { "%.0f".format(it) }}] ms; " +
                    "dev M ${pct(r.deviationM)} min ${pct(r.deviationMin)} max ${pct(r.deviationMax)} " +
                    "X ${pct(r.deviationX)} Q ${pct(r.deviationQ)} cut ${r.cutDeviationMs?.let { "%.1f".format(it) } ?: "0.0"} ms")
                val forcedSwitch = r.recomputedForcedk065 != r.recomputedForcedk075
                if ((r.cutOffsetDeltaMs075 ?: 0.0) != 0.0 || forcedSwitch) {
                    println("      axisK 0.75: cut offset Δ ${r.cutOffsetDeltaMs075?.let { "%.1f".format(it) } ?: "-"} ms, " +
                        "forced ${r.recomputedForcedk065}→${r.recomputedForcedk075}")
                }
            }
        }
        println()
        println("Q distribution (anchored seams):")
        val anchored = s.rows.filter { it.status == "anchored" && it.recomputedQk075 != null }
        for (c in candidates) {
            val below75 = anchored.count { it.recomputedQk075!! < c }
            val below65 = anchored.count { (it.recomputedQk065 ?: Double.MAX_VALUE) < c }
            val pct75 = if (anchored.isEmpty()) 0.0 else below75 * 100.0 / anchored.size
            println(
                ("  qualityMin %-5s: anchored k=0.75 %3d (%5.1f %%), k=0.65 %3d; " +
                    "corpus (${s.corpusSeams} recorded Qs) below: %3d (%5.1f %%)").format(
                    fmt(c), below75, pct75, below65,
                    s.countsRecordedBelow[fmt(c)] ?: 0,
                    s.stitchShareRecordedBelow[fmt(c)] ?: 0.0
                )
            )
        }
        println()
        println("qualityMin bracket (k-consistent, axisK=0.75):")
        for (b in s.bracket) {
            val value = b.recomputedQk075?.let { "recomputedQ(k=0.75) ${fmt(it)}" }
                ?: b.qHat075?.let { "Q̂ ${fmt(it)}" } ?: "no value"
            println("  damaged ${b.seam}: recordedQ ${q(b.recordedQ)} -> $value" +
                (b.band?.let {
                    "; $it n=${b.bandN} median r ${b.bandMedian?.let { "%.2f".format(it) }} " +
                        "p99 ${b.bandP99?.let { "%.2f".format(it) }} max ${b.bandMax?.let { "%.2f".format(it) }} " +
                        "(set by ${b.bandMaxSeam})"
                } ?: "") +
                (b.note?.let { " — $it" } ?: ""))
        }
        println("  lower bound (highest damaged Q under the rule): ${s.lowerBound?.let { fmt(it) } ?: "none"}")
        println("  cost bound (lowest undamaged anchored Q): ${s.costBound?.let { fmt(it) } ?: "none"}")
        println("  coverage outranks the cost bound — chosen qualityMin: " +
            "${s.chosenQualityMin?.let { fmt(it) } ?: "none"}")
        println()
        println("anchor tolerance: WAV exact; OGG M/max/X ≤ 15 %, min ≤ 50 %, Q ≤ 25 % (of max(1,|Q|)) + 1.0 " +
            "— calibrated/proven on the WAV sessions, OGG sized from measured Opus variance")
    }

    private fun q(v: Double?): String = v?.let { "%.2f".format(it) } ?: "-"

    private fun pct(v: Double?): String = v?.let { "%.1f%%".format(it * 100) } ?: "-"

    private fun fmt(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else "%.2f".format(v)

    private fun median(values: List<Double>): Double {
        val s = values.sorted()
        if (s.isEmpty()) return Double.NaN
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }

    private fun percentile(values: List<Double>, p: Double): Double {
        val s = values.sorted()
        if (s.isEmpty()) return Double.NaN
        val idx = ((s.size - 1) * p / 100.0).toInt().coerceIn(0, s.size - 1)
        return s[idx]
    }

    private fun qualityOf(f: FragmentDto): RecordedQuality? {
        val map = f.quality ?: return null
        val mean = map["M"] ?: return null
        val min = map["min"] ?: return null
        val max = map["max"] ?: return null
        val axis = map["X"] ?: return null
        val q = map["Q"] ?: return null
        return RecordedQuality(mean, min, max, axis, q, map["centroidMs"])
    }

    private fun isOgg(name: String): Boolean =
        name.endsWith(".ogg", true) || name.endsWith(".opus", true)
}
