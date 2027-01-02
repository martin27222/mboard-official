// WHAT: Packt eine Aufnahme (AAC mit ADTS-Köpfen) ohne Neukodierung in eine M4A-Datei.
// WHY: eine M4A-Datei wird erst beim Beenden lesbar; ADTS bleibt auch nach einem Absturz mitten in der Aufnahme brauchbar.  Der Vertrag verlangt M4A.
package io.github.martin27222.mboard.dictation

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer

/** Die Datei ist lesbar, enthält aber keinen Ton.  WHY eigene Art: die Leiste rät dann zum Mikrofon, nicht zu neuer Aufnahme. */
class NoSoundException : IOException("kein Ton")

object VoicePacker {
    /** Größter ADTS-Rahmen: die Länge steht in 13 Bit. */
    private const val MAX_FRAME_BYTES = 1 shl 13

    /** Wirft [NoSoundException] ohne einen einzigen Rahmen, sonst [IOException] bei unlesbarer Quelle. */
    fun toM4a(source: File, target: File) {
        val extractor = MediaExtractor()
        try {
            FileInputStream(source).use { extractor.setDataSource(it.fd) }
            val index: Int = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("keine Tonspur")
            extractor.selectTrack(index)
            write(extractor, extractor.getTrackFormat(index), target)
        } finally {
            extractor.release()
        }
    }

    private fun write(extractor: MediaExtractor, format: MediaFormat, target: File) {
        val muxer = MediaMuxer(target.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val track: Int = muxer.addTrack(format)
            muxer.start()
            if (copyFrames(extractor, muxer, track) == 0) throw NoSoundException()
            muxer.stop()
        } finally {
            muxer.release()
        }
    }

    private fun copyFrames(extractor: MediaExtractor, muxer: MediaMuxer, track: Int): Int {
        val buffer: ByteBuffer = ByteBuffer.allocate(MAX_FRAME_BYTES)
        val info = MediaCodec.BufferInfo()
        var frames = 0
        while (true) {
            val size: Int = extractor.readSampleData(buffer, 0)
            if (size < 0) return frames
            info.set(0, size, extractor.sampleTime, MediaCodec.BUFFER_FLAG_KEY_FRAME)
            muxer.writeSampleData(track, buffer, info)
            frames++
            extractor.advance()
        }
    }
}
