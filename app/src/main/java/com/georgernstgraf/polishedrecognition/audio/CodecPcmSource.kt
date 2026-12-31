package com.georgernstgraf.polishedrecognition.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * #370: the platform decoder source — `MediaExtractor` + `MediaCodec` in the
 * plain blocking loop shape of [OpusOggTranscoder] (feed greedily, drain
 * output, no waiting right after feeding). Decodes any audio track the
 * platform codec supports and emits mono 16-bit PCM at the SOURCE sample rate
 * (no resampling): N channels are downmixed by averaging; 16-bit and float
 * PCM output encodings are accepted.
 *
 * Any failure (no track, no decoder, unsupported output encoding, sample-rate
 * change, codec error) is a [FileAudioException] the coordinator turns into
 * one short toast.
 */
internal class CodecPcmSource(
    private val file: File
) : PcmAudioSource {

    private val extractor = MediaExtractor()
    private var codec: MediaCodec? = null
    private var released = false

    override val sampleRate: Int
    override val estimatedDataBytes: Long?

    private var channels: Int = 1
    private var pcmEncoding: PcmEncoding = PcmEncoding.PCM_16BIT

    private var inputDone = false
    private var outputDone = false
    private var endOfAudio = false
    private val bufferInfo = MediaCodec.BufferInfo()

    private var decoded: ByteArray = ByteArray(0)
    private var decodedPos = 0
    private var decodedLen = 0

    init {
        var openedRate = 0
        var openedBytes: Long? = null
        try {
            extractor.setDataSource(file.absolutePath)
            val track = findAudioTrack()
            extractor.selectTrack(track)
            val inputFormat = extractor.getTrackFormat(track)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw FileAudioException("audio track has no MIME type")
            if (!inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                throw FileAudioException("audio track has no sample rate")
            }
            openedRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            if (openedRate <= 0) throw FileAudioException("invalid sample rate $openedRate")
            channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).takeIf { it > 0 } ?: 1
            openedBytes = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                val durationUs = inputFormat.getLong(MediaFormat.KEY_DURATION)
                if (durationUs > 0) durationUs * openedRate * 2 / 1_000_000L else null
            } else {
                null
            }
            val decoderName = MediaCodecList(MediaCodecList.REGULAR_CODECS)
                .findDecoderForFormat(inputFormat)
                ?: throw FileAudioException("no decoder for $mime")
            inputFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            val decoder = MediaCodec.createByCodecName(decoderName)
            codec = decoder
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()
        } catch (e: FileAudioException) {
            release()
            throw e
        } catch (e: Exception) {
            release()
            throw FileAudioException("cannot open the audio decoder: ${e.message ?: e.javaClass.simpleName}")
        }
        sampleRate = openedRate
        estimatedDataBytes = openedBytes
    }

    private fun findAudioTrack(): Int {
        for (index in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(index)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return index
        }
        throw FileAudioException("no audio track in the picked file")
    }

    override fun read(buffer: ByteArray, length: Int): Int {
        val want = length - length % 2
        if (want <= 0) return -1
        while (decodedPos >= decodedLen) {
            if (endOfAudio) return -1
            pump()
        }
        val available = decodedLen - decodedPos
        val take = minOf(want, available).let { it - it % 2 }
        if (take <= 0) return -1
        System.arraycopy(decoded, decodedPos, buffer, 0, take)
        decodedPos += take
        return take
    }

    /** Drives the codec until one output buffer's PCM has been converted or audio ends. */
    private fun pump() {
        val decoder = codec ?: throw FileAudioException("decoder is closed")
        while (decodedPos >= decodedLen && !endOfAudio) {
            var fed = false
            if (!inputDone) {
                val inIndex = decoder.dequeueInputBuffer(0)
                if (inIndex >= 0) {
                    val inBuffer = decoder.getInputBuffer(inIndex)
                        ?: throw FileAudioException("no codec input buffer")
                    inBuffer.clear()
                    val size = extractor.readSampleData(inBuffer, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(
                            inIndex,
                            0,
                            0,
                            0,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM
                        )
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                        fed = true
                    }
                }
            }
            val waitUs = when {
                !inputDone && fed -> 0L
                !inputDone -> 2_000L
                else -> TIMEOUT_US
            }
            val outIndex = decoder.dequeueOutputBuffer(bufferInfo, waitUs)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> onOutputFormatChanged(decoder)
                outIndex >= 0 -> {
                    try {
                        val eos = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        if (bufferInfo.size > 0 &&
                            bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                        ) {
                            val outBuffer = decoder.getOutputBuffer(outIndex)
                                ?: throw FileAudioException("no codec output buffer")
                            outBuffer.order(ByteOrder.LITTLE_ENDIAN)
                            outBuffer.position(bufferInfo.offset)
                            outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            convert(outBuffer)
                        }
                        if (eos) {
                            outputDone = true
                            endOfAudio = true
                        }
                    } finally {
                        decoder.releaseOutputBuffer(outIndex, false)
                    }
                }
            }
            if (outputDone && decodedPos >= decodedLen) endOfAudio = true
        }
    }

    private fun onOutputFormatChanged(decoder: MediaCodec) {
        val format = decoder.outputFormat
        if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            if (rate > 0 && rate != sampleRate) {
                throw FileAudioException("decoder changed the sample rate ($sampleRate -> $rate)")
            }
        }
        if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).takeIf { it > 0 } ?: 1
        }
        if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            pcmEncoding = when (format.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                AudioFormat.ENCODING_PCM_16BIT -> PcmEncoding.PCM_16BIT
                AudioFormat.ENCODING_PCM_FLOAT -> PcmEncoding.PCM_FLOAT
                else -> throw FileAudioException(
                    "unsupported decoder PCM encoding ${format.getInteger(MediaFormat.KEY_PCM_ENCODING)}"
                )
            }
        }
    }

    /** Converts one output buffer (N channels, 16-bit or float) into mono 16-bit PCM. */
    private fun convert(source: ByteBuffer) {
        val channelCount = channels.coerceAtLeast(1)
        val bytesPerSample = if (pcmEncoding == PcmEncoding.PCM_16BIT) 2 else 4
        val frames = source.remaining() / (bytesPerSample * channelCount)
        if (frames <= 0) return
        val needed = frames * 2
        if (decoded.size < needed) decoded = ByteArray(needed)
        decodedPos = 0
        decodedLen = PcmMixdown.downmixToMono16(
            input = source,
            channels = channelCount,
            encoding = pcmEncoding,
            out = decoded
        )
    }

    override fun close() {
        release()
    }

    private fun release() {
        if (released) return
        released = true
        val decoder = codec
        codec = null
        if (decoder != null) {
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
        }
        runCatching { extractor.release() }
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
    }
}
