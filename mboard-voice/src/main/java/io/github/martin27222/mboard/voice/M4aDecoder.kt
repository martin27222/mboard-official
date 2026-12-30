// WHAT: Entpackt den Ton der Tastatur (M4A mit AAC) zu PCM-Proben als Float, alle Kanäle gemittelt, mit ihrer Abtastrate.
// WHY: in der App: nur Android hat den Decoder (MediaCodec); das lokale Modell braucht rohe Proben, sherpa-onnx rechnet die Rate selbst um.
package io.github.martin27222.mboard.voice

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import io.github.martin27222.mboard.voice.core.Failure
import io.github.martin27222.mboard.voice.core.SpeechException
import io.github.martin27222.mboard.voice.core.mixDown
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Pcm(val samples: FloatArray, val rate: Int)

/** Wirft [Failure.REFUSED], wenn der Ton keine lesbare Tonspur hat (wie ein Anbieter, der das Format ablehnt), bei Abbruch [InterruptedException]. */
fun decodeM4a(audio: ByteArray): Pcm {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(BytesSource(audio))
        val track: Int = (0 until extractor.trackCount).firstOrNull { mimeOf(extractor.getTrackFormat(it)).startsWith("audio/") }
            ?: throw SpeechException(Failure.REFUSED)
        extractor.selectTrack(track)
        val format: MediaFormat = extractor.getTrackFormat(track)
        val codec: MediaCodec = MediaCodec.createDecoderByType(mimeOf(format))
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            return Decoding(extractor, codec, format).run()
        } finally {
            codec.release()
        }
    } catch (_: IOException) {
        throw SpeechException(Failure.REFUSED)
    } catch (_: IllegalStateException) {
        throw SpeechException(Failure.REFUSED) // WHY: so meldet MediaCodec einen kaputten Strom
    } catch (_: IllegalArgumentException) {
        throw SpeechException(Failure.REFUSED)
    } finally {
        extractor.release()
    }
}

private fun mimeOf(format: MediaFormat): String = format.getString(MediaFormat.KEY_MIME).orEmpty()

private class Decoding(private val extractor: MediaExtractor, private val codec: MediaCodec, format: MediaFormat) {
    private var channels: Int = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    private var rate: Int = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    private var isFloat = false
    private var inputDone = false
    private val out = Samples()
    private val info = MediaCodec.BufferInfo()

    fun run(): Pcm {
        while (true) {
            if (Thread.interrupted()) throw InterruptedException()
            if (!inputDone) feed()
            if (drain()) return Pcm(out.toArray(), rate)
        }
    }

    private fun feed() {
        val index: Int = codec.dequeueInputBuffer(WAIT_US)
        if (index < 0) return
        val buffer: ByteBuffer = codec.getInputBuffer(index) ?: error("input buffer")
        val size: Int = extractor.readSampleData(buffer, 0)
        if (size < 0) {
            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            inputDone = true
        } else {
            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
            extractor.advance()
        }
    }

    /** true am Ende des Stroms. */
    private fun drain(): Boolean {
        val index: Int = codec.dequeueOutputBuffer(info, WAIT_US)
        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) formatChanged(codec.outputFormat)
        if (index < 0) return false
        val buffer: ByteBuffer = codec.getOutputBuffer(index) ?: error("output buffer")
        buffer.position(info.offset).limit(info.offset + info.size)
        add(buffer.slice().order(ByteOrder.nativeOrder()))
        codec.releaseOutputBuffer(index, false)
        return info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
    }

    private fun formatChanged(format: MediaFormat) {
        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        isFloat = format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
            format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
    }

    private fun add(bytes: ByteBuffer) {
        val interleaved: FloatArray = if (isFloat) {
            FloatArray(bytes.remaining() / Float.SIZE_BYTES).also { bytes.asFloatBuffer().get(it) }
        } else {
            val shorts = ShortArray(bytes.remaining() / Short.SIZE_BYTES).also { bytes.asShortBuffer().get(it) }
            FloatArray(shorts.size) { shorts[it] / SHORT_SCALE }
        }
        mixDown(interleaved, channels).forEach(out::add)
    }

    private companion object {
        const val WAIT_US = 10_000L
        const val SHORT_SCALE = 32768f
    }
}

/** Wachsende Liste von Proben ohne Boxen.  WHY: 10 Minuten sind 9,6 Millionen Proben. */
private class Samples {
    private var data = FloatArray(1 shl 16)
    private var size = 0

    fun add(value: Float) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = value
    }

    fun toArray(): FloatArray = data.copyOf(size)
}

private class BytesSource(private val bytes: ByteArray) : MediaDataSource() {
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= bytes.size) return -1
        val count: Int = minOf(size.toLong(), bytes.size - position).toInt()
        System.arraycopy(bytes, position.toInt(), buffer, offset, count)
        return count
    }

    override fun getSize(): Long = bytes.size.toLong()

    override fun close() = Unit
}
