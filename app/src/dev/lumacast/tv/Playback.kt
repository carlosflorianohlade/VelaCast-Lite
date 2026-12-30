package dev.lumacast.tv

import android.media.*
import android.view.Surface
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.pow

internal fun supports(mime: String, fps: Int): Boolean =
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
        !info.isEncoder && info.supportedTypes.contains(mime) && runCatching {
            info.getCapabilitiesForType(mime).videoCapabilities!!
                .areSizeAndRateSupported(1920, 1080, fps.toDouble())
        }.getOrDefault(false)
    }

private fun nowUs() = System.nanoTime() / 1000

// Each worker owns its codec and drains output even if the sender goes still.
// Native callbacks never wait for the UI, MediaCodec or AudioTrack.
internal class Playback(
    private val surface: Surface,
    private val show: (Size) -> Unit,
    private val error: (Boolean) -> Unit
) {
    private val clock = PresentationClock()
    private val pictures = PictureQueue()
    @Volatile private var status = "waiting"
    @Volatile private var received = 0
    @Volatile private var submitted = 0
    @Volatile private var rendered = 0
    fun stats() = status + " backlogResets=" + pictures.overruns +
        " in=" + received + " fed=" + submitted + " out=" + rendered
    private val sound = ArrayBlockingQueue<Packet>(48)
    @Volatile private var running = true
    @Volatile private var volume = 1f
    @Volatile private var size = Size(1920,1080)
    @Volatile private var hasVideo = false
    private val videoThread = thread(name = "Display") { Worker(true).consume { pictures.poll(it) } }
    private val audioThread = thread(name = "Sound") { Worker(false).consume { sound.poll(it,TimeUnit.MILLISECONDS) } }

    fun accept(kind: Int, arg: Long, data: ByteArray?) {
        if (!running) return
        when (kind) {
            -1 -> size = Size((arg shr 16).toInt(), (arg and 65535).toInt())
            -5 -> volume = if (arg <= -10000) 0f else 10.0.pow(arg / 2000.0).toFloat()
            -7 -> {
                sound.clear()
                sound.offer(Packet(-7, 0, ByteArray(0), size))
            }
            264, 265 -> {
                val packet = Packet(kind,arg,data ?: return,size)
                hasVideo = true
                received++
                pictures.push(packet)
            }
            1, 2, 4, 8 -> if (hasVideo && data != null) {
                val packet = Packet(kind,arg,data,size)
                if (!sound.offer(packet)) {
                    sound.poll()
                    sound.offer(packet)
                }
            }
        }
    }

    fun cancel() {
        running = false
        pictures.clear()
        sound.clear()
        audioThread.interrupt()
        videoThread.interrupt()
    }

    fun awaitVideoRelease(timeoutMs: Long) {
        runCatching { videoThread.join(timeoutMs) }
    }

    fun awaitRelease() {
        videoThread.join()
        audioThread.join()
    }

    private inner class Worker(val video: Boolean) {
        @Volatile private var codec: MediaCodec? = null
        private var track: AudioTrack? = null
        private var type = 0
        @Volatile private var dimensions: Size? = null
        private var config: Headers? = null
        private var first = true
        private val main = android.os.Handler(android.os.Looper.getMainLooper())
        private val info = MediaCodec.BufferInfo()

        fun consume(poll: (Long) -> Packet?) {
            try {
                while (running) {
                    drain()
                    val packet = poll(if (codec == null) 100 else 4) ?: continue
                    if (packet.kind == -7) {
                        release()
                        continue
                    }
                    if (video) {
                        if (!prepareVideo(packet)) continue
                    } else if (type != packet.kind) {
                        release()
                        prepareAudio(packet.kind)
                    }
                    if (type == 1) play(ByteBuffer.wrap(packet.bytes), packet.pts)
                    else feed(packet)
                }
            } catch (e: Exception) {
                if (video) status = "video-failure " + e.javaClass.simpleName + " " + status
                if (running) error(video)
            } finally { release() }
        }

        private fun release() {
            runCatching { track?.pause() }
            runCatching { track?.flush() }
            runCatching { track?.release() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            codec = null
            track = null
            first = true
            type = 0
        }

        private fun start(format: MediaFormat) {
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, if (video) surface else null, null, 0)
            decoder.start()
            if (video) decoder.setVideoScalingMode(MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT)
        }

        private fun prepareVideo(p: Packet): Boolean {
            val next = p.csd
            val same = dimensions == p.size && type == p.kind
            if (same && (next == null || (next.first.contentEquals(config?.first) &&
                    next.second.contentEquals(config?.second)))) return true
            if (next == null) return false
            // Replace the decoder at this access unit. The Surface and audio survive.
            release()
            status = "configure " + p.kind + " " + p.size.w + "x" + p.size.h
            val mime = if (p.kind == 264) "video/avc" else "video/hevc"
            val format = MediaFormat.createVideoFormat(mime,p.size.w,p.size.h)
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,2097152)
            format.setByteBuffer("csd-0",ByteBuffer.wrap(next.first))
            next.second?.let { format.setByteBuffer("csd-1",ByteBuffer.wrap(it)) }
            start(format)
            status = "decoding " + p.kind + " " + p.size.w + "x" + p.size.h
            val frameSize = p.size
            val signaled = java.util.concurrent.atomic.AtomicBoolean()
            val decoder = codec!!
            decoder.setOnFrameRenderedListener({ _,_,_ ->
                if (running && codec === decoder && signaled.compareAndSet(false,true)) show(frameSize)
            },main)
            type = p.kind
            dimensions = p.size
            config = next
            return true
        }

        private fun prepareAudio(kind: Int) {
            type = kind
            if (kind == 1) return
            val mime = if (kind == 2) "audio/alac" else "audio/mp4a-latm"
            val format = MediaFormat.createAudioFormat(mime,44100,2)
            val csd = when (kind) {
                2 -> byteArrayOf(0,0,1,96,0,16,40,10,14,2,0,-1,0,0,0,0,0,0,0,0,0,0,-84,68)
                4 -> byteArrayOf(18,16)
                else -> byteArrayOf(-8,-24,80,0)
            }
            format.setByteBuffer("csd-0",ByteBuffer.wrap(csd))
            start(format)
        }

        private fun feed(p: Packet) {
            val decoder = codec!!
            val deadline = nowUs() + if (video) 1500000L else 500000L
            while (running) {
                val i = decoder.dequeueInputBuffer(2000)
                if (i >= 0) {
                    val input = decoder.getInputBuffer(i)!!
                    input.clear()
                    // Some Android TV hardware decoders need the complete Annex B access unit
                    // at startup. Queue it once, including its in-band parameter sets.
                    require(p.bytes.size in 1..input.remaining())
                    input.put(p.bytes)
                    decoder.queueInputBuffer(i,0,p.bytes.size,p.pts,0)
                    if (video) submitted++
                    drain()
                    return
                }
                drain()
                check(nowUs() < deadline)
            }
        }

        private fun drain() {
            val decoder = codec ?: return
            while (running) {
                val i = decoder.dequeueOutputBuffer(info,0)
                when {
                    i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (video) decoder.setVideoScalingMode(MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT)
                        else {
                            val fmt = decoder.outputFormat
                            check(fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) == 44100)
                            check(fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) == 2)
                        }
                    }
                    i < 0 -> return
                    info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0 -> decoder.releaseOutputBuffer(i,false)
                    video -> {
                        val due = clock.due(info.presentationTimeUs,nowUs())
                        decoder.releaseOutputBuffer(i,due * 1000)
                        rendered++
                        if (first) {
                            first = false
                            // Some TV codecs only report frame callbacks in batches.
                            val captured = dimensions!!
                            main.postDelayed({
                                if (running && codec === decoder && dimensions == captured) show(captured)
                            }, 350)
                        }
                    }
                    else -> {
                        try {
                            if (info.size > 0) play(decoder.getOutputBuffer(i)!!,info.presentationTimeUs)
                        } finally { decoder.releaseOutputBuffer(i,false) }
                    }
                }
            }
        }

        private fun play(buffer: ByteBuffer, pts: Long) {
            val mask = AudioFormat.CHANNEL_OUT_STEREO
            val pcm = AudioFormat.ENCODING_PCM_16BIT
            val output = track ?: AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                .setAudioFormat(AudioFormat.Builder().setChannelMask(mask).setSampleRate(44100)
                    .setEncoding(pcm).build())
                .setBufferSizeInBytes(maxOf(12288,AudioTrack.getMinBufferSize(44100,mask,pcm)))
                .setTransferMode(AudioTrack.MODE_STREAM).build().also { track = it }
            output.setVolume(volume)
            if (first) {
                val wait = clock.due(pts,nowUs()) - nowUs() - 30000
                if (wait > 0) TimeUnit.MICROSECONDS.sleep(wait)
                output.play()
                first = false
            }
            while (running && buffer.hasRemaining()) {
                check(output.write(buffer,buffer.remaining(),AudioTrack.WRITE_BLOCKING) > 0)
            }
        }
    }
}
