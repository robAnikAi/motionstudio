package com.motionstudio.app

import android.content.Context
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFmpegSession
import com.arthenica.ffmpegkit.ReturnCode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * FFmpeg video renderer.
 *
 * The page computes every frame at its exact timestamp (no playback, no screen
 * recording) and streams JPEG frames straight into a FIFO that FFmpeg reads as an
 * `image2pipe` input. FFmpeg decodes them, encodes H.264/H.265/VP9 and muxes AAC
 * audio. Frames are never stored: the queue holds at most [QUEUE_DEPTH] frames, so
 * memory use is flat regardless of clip length, and a full queue blocks the page
 * (back-pressure) instead of buffering the whole movie.
 */
class FfmpegVideoRenderer(private val context: Context) {

    private companion object {
        const val QUEUE_DEPTH = 3

        @Volatile
        var cachedEncoders: Set<String>? = null

        /** Why the FFmpeg library/encoders could not be read, if that happened. */
        @Volatile
        var cachedLoadError: String? = null

        @Volatile
        var cachedProbeHead: String = ""

        /** Encoder -> "wrote a real mp4" result, probed once per process. */
        val encoderHealth = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

        /** FFmpeg output of the last failed encoder probe. */
        @Volatile
        var lastProbeNote: String = ""

        @Volatile
        var lastProbeOutput: String = ""

        /** A probe that never returns must not freeze the export screen. */
        const val PROBE_ENCODE_TIMEOUT_MS = 8_000L
        const val PROBE_DECODE_TIMEOUT_MS = 8_000L
    }

    private val queue = ArrayBlockingQueue<ByteArray>(QUEUE_DEPTH)
    private val finished = CountDownLatch(1)
    private val framesWritten = AtomicInteger(0)
    private val cancelled = AtomicBoolean(false)

    private var session: FFmpegSession? = null
    private var writer: Thread? = null
    private var pipePath: String? = null
    private var outputFile: File? = null
    private var audioFile: File? = null
    private var audioClips: List<AudioClip> = emptyList()
    private var encoderName = ""
    private var container = "mp4"
    private var width = 1920
    private var height = 1080
    private var fps = 30
    private var expectedFrames = 0
    private var startedAt = 0L
    private var returnCode = -1
    private var succeeded = false
    private var fileName = "motionstudio.mp4"
    private val logTail = ArrayDeque<String>()
    @Volatile private var writerError: String? = null

    /** One sound to mix into the video: a file, a window inside it and a delay. */
    private class AudioClip(
        val path: String,
        val delayMs: Int,
        val sourceMs: Int,
        val durationMs: Int,
        val volume: Float,
        val fadeIn: Float,
        val fadeOut: Float,
    )

    /* ------------------------------- capabilities --------------------------- */

    /** Encoders reported by this FFmpeg build (cached for the process). */
    private fun encoders(): Set<String> {
        cachedEncoders?.let { return it }
        val found = LinkedHashSet<String>()
        try {
            val probe = FFmpegKit.execute("-hide_banner -encoders")
            val text = probe.output ?: ""
            cachedProbeHead = text.take(600)
            val marker = text.indexOf("------")
            val body = if (marker >= 0) text.substring(marker) else text
            for (line in body.lines()) {
                val trimmed = line.trim()
                if (trimmed.length < 8) continue
                val parts = trimmed.split(Regex("\\s+"), limit = 3)
                if (parts.size < 3) continue
                // Encoder lines look like: "V....D libx264   H.264 / AVC ...".
                // The media type is the FIRST flag character; header rows such as
                // "V..... = Video" carry "=" where the name belongs.
                val flags = parts[0]
                if (flags.length != 6) continue
                if (flags[0] != 'V' && flags[0] != 'A') continue
                val name = parts[1]
                if (name == "=" || name.startsWith("=")) continue
                found.add(name)
            }
            if (found.isEmpty()) {
                cachedLoadError = "FFmpeg ran but reported no encoders"
            }
        } catch (t: Throwable) {
            // UnsatisfiedLinkError (native library missing/incompatible) is an
            // Error, not an Exception, so it has to be caught explicitly.
            cachedLoadError = "${t.javaClass.simpleName}: ${t.message ?: "FFmpeg library failed to load"}"
        }
        cachedEncoders = found
        return found
    }

    /** Human-readable FFmpeg state, used by the Export screen when something fails. */
    fun diagnostics(): String {
        val available = encoders()
        return JSONObject()
            .put("ok", available.isNotEmpty())
            .put("error", cachedLoadError ?: "")
            .put("encoders", available.size)
            .put("names", available.take(40).joinToString(", "))
            .put("probe", cachedProbeHead)
            .put("probeNote", lastProbeNote)
            .toString()
    }

    fun isSupported(): Boolean = encoders().isNotEmpty()

    fun formats(): String {
        val available = encoders()
        val list = JSONArray()
        fun add(id: String, label: String, container: String, encoder: String, supported: Boolean) {
            if (!supported) return
            list.put(JSONObject().put("id", id).put("label", label).put("container", container).put("encoder", encoder))
        }
        // This list is cheap: it only reports what the library advertises. Every
        // choice is verified (encode + decode) when the render starts, and a broken
        // or hanging encoder is replaced by the next working one there. VP9 is not
        // offered: this FFmpeg build writes WebM streams that no decoder accepts.
        add("h264", "MP4 · H.264 (hardware)", "mp4", "h264_mediacodec", available.contains("h264_mediacodec"))
        add("h264-sw", "MP4 · H.264 (software)", "mp4", "libx264", available.contains("libx264"))
        add("h264-open", "MP4 · H.264 (software)", "mp4", "libopenh264", available.contains("libopenh264"))
        add("h265", "MP4 · H.265 (hardware)", "mp4", "hevc_mediacodec", available.contains("hevc_mediacodec"))
        add("h265-sw", "MP4 · H.265 (software)", "mp4", "libx265", available.contains("libx265"))
        add("mpeg4", "MP4 · MPEG-4 (fallback)", "mp4", "mpeg4", available.contains("mpeg4"))
        return JSONObject()
            .put("ok", true)
            .put("ffmpeg", available.isNotEmpty())
            .put("formats", list)
            .put("encoders", available.size)
            .toString()
    }

    private fun encoderFor(id: String, available: Set<String>): String? = when (id) {
        "h264" -> "h264_mediacodec".takeIf { available.contains(it) }
        "h264-sw" -> "libx264".takeIf { available.contains(it) }
        "h264-open" -> "libopenh264".takeIf { available.contains(it) }
        "h265" -> "hevc_mediacodec".takeIf { available.contains(it) }
        "h265-sw" -> "libx265".takeIf { available.contains(it) }
        "vp9" -> "libvpx-vp9".takeIf { available.contains(it) }
        "mpeg4" -> "mpeg4".takeIf { available.contains(it) }
        else -> null
    }

    /**
     * Encoders in the order they should be tried: the requested one first, then
     * hardware, then software. A build can advertise an encoder that is listed by
     * FFmpeg but still cannot encode on the device (some MediaCodec encoders fail
     * with an empty output), which is what [encoderWorks] filters out.
     */
    private fun candidateEncoders(requested: String): List<String> {
        val available = encoders()
        val order = LinkedHashSet<String>()
        encoderFor(requested, available)?.let { order.add(it) }
        for (id in listOf("h264", "h264-sw", "h264-open", "h265", "h265-sw", "vp9", "mpeg4")) {
            encoderFor(id, available)?.let { order.add(it) }
        }
        return order.toList()
    }

    /**
     * Encodes two black frames through the encoder. MediaCodec encoders report
     * success but write nothing on some devices, so the export would end with an
     * empty file; probing turns that into a silent switch to the next encoder.
     */
    private fun encoderWorks(encoder: String): Boolean {
        encoderHealth[encoder]?.let { return it }
        val probeFile = File(context.cacheDir, "probe-${encoder.replace('-', '_')}.mp4")
        runCatching { probeFile.delete() }
        // Same filter chain, muxer and flags as the real export: some MediaCodec
        // encoders pass a bare encode and then write an empty file for this setup.
        val encoded = runProbe(
            "-y -hide_banner -nostdin -loglevel error -f lavfi -i color=c=black:s=128x136:d=0.4:r=10 " +
                "-vf " + quoted("format=yuv420p,scale=128:136") + " " +
                "-c:v $encoder -b:v 1000k -r 10 -pix_fmt yuv420p -movflags +faststart " +
                quoted(probeFile.absolutePath),
            PROBE_ENCODE_TIMEOUT_MS,
        )
        val bytes = if (probeFile.exists()) probeFile.length() else 0L
        // An encoder can report success and still write an undecodable stream, so the
        // probe file is decoded back before the encoder is trusted.
        val ok = encoded && bytes > 512L && runProbe(
            "-y -hide_banner -nostdin -loglevel error -i " + quoted(probeFile.absolutePath) +
                " -frames:v 4 -f null -",
            PROBE_DECODE_TIMEOUT_MS,
        )
        if (!ok) lastProbeNote = "$encoder: encoded=$encoded, ${bytes}B, " + lastProbeOutput.take(200)
        runCatching { probeFile.delete() }
        encoderHealth[encoder] = ok
        return ok
    }

    /** Runs FFmpeg with a hard time limit; a hang counts as a failure. */
    private fun runProbe(command: String, timeoutMs: Long): Boolean {
        val latch = CountDownLatch(1)
        val output = StringBuilder()
        val session = try {
            FFmpegKit.executeAsync(
                command,
                { latch.countDown() },
                { line ->
                    synchronized(output) {
                        if (output.length < 800) output.append(line.message ?: "").append('\n')
                    }
                },
                null,
            )
        } catch (t: Throwable) {
            lastProbeOutput = "${t.javaClass.simpleName}: ${t.message}"
            return false
        }
        val finished = try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (!finished) {
            runCatching { FFmpegKit.cancel(session.sessionId) }
            lastProbeOutput = "timed out after ${timeoutMs}ms"
            return false
        }
        lastProbeOutput = synchronized(output) { output.toString().trim() }
        return ReturnCode.isSuccess(session.returnCode)
    }

    private fun containerFor(encoder: String): String =
        if (encoder.startsWith("libvpx")) "webm" else "mp4"

    /* --------------------------------- start -------------------------------- */

    fun start(json: String): String {
        abort()
        return try {
            if (encoders().isEmpty()) {
                return err("FFmpeg is not usable in this build: ${cachedLoadError ?: "no encoders reported"}")
            }
            val opts = JSONObject(json)
            width = even(opts.optInt("width", 1920))
            height = even(opts.optInt("height", 1080))
            fps = opts.optInt("fps", 30).coerceIn(1, 60)
            expectedFrames = opts.optInt("frames", 0)
            val bitrateKbps = opts.optInt("bitrateKbps", 0)
            val requested = opts.optString("codec", "auto")
            val candidates = candidateEncoders(requested)
            if (candidates.isEmpty()) {
                return err("No usable video encoder in FFmpeg: ${encoders().joinToString(", ").take(180)}")
            }
            // Try each candidate until one actually encodes. If none passes the
            // probe, keep the preferred one: the probe is a guard, not a verdict.
            var verified = false
            encoderName = candidates.first()
            for (candidate in candidates) {
                if (encoderWorks(candidate)) {
                    encoderName = candidate
                    verified = true
                    break
                }
            }
            container = containerFor(encoderName)

            val base = opts.optString("fileName", "motionstudio.mp4").substringBeforeLast('.')
            fileName = "$base.${container}"
            outputFile = File(context.cacheDir, "ff-out-${System.currentTimeMillis()}.$container")

            audioClips = parseClips(opts.optJSONArray("audio"))
            val audio = opts.optString("audioWavBase64", "")
            if (audio.isNotEmpty()) {
                val bytes = android.util.Base64.decode(audio, android.util.Base64.DEFAULT)
                if (bytes.size > 44) {
                    audioFile = File(context.cacheDir, "ff-audio-${System.currentTimeMillis()}.wav").apply {
                        FileOutputStream(this).use { it.write(bytes) }
                    }
                }
            }

            pipePath = FFmpegKitConfig.registerNewFFmpegPipe(context)
            val command = buildCommand(
                pipe = pipePath!!,
                output = outputFile!!.absolutePath,
                encoder = encoderName,
                bitrateKbps = bitrateKbps,
                withAudio = audioFile != null,
            )
            logTail.clear()
            returnCode = -1
            succeeded = false
            cancelled.set(false)
            framesWritten.set(0)
            startedAt = System.currentTimeMillis()
            writer = Thread({ writeLoop() }, "motionstudio-frame-writer").apply {
                priority = Thread.NORM_PRIORITY - 1
                start()
            }
            session = FFmpegKit.executeAsync(
                command,
                { done ->
                    returnCode = done.returnCode?.value ?: -1
                    succeeded = ReturnCode.isSuccess(done.returnCode)
                    val errors = done.failStackTrace ?: ""
                    if (errors.isNotBlank()) logTail.addLast(errors.take(400))
                    finished.countDown()
                },
                { log -> rememberLogLine(log.message ?: "") },
                null,
            )
            JSONObject()
                .put("ok", true)
                .put("encoder", encoderName)
                .put("encoderVerified", verified)
                .put("container", container)
                .put("width", width)
                .put("height", height)
                .put("fps", fps)
                .put("audio", audioFile != null || audioClips.isNotEmpty())
                .put("audioClips", audioClips.size)
                .put("command", command.take(400))
                .toString()
        } catch (t: Throwable) {
            abort()
            err("Could not start FFmpeg: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun parseClips(array: JSONArray?): List<AudioClip> {
        if (array == null) return emptyList()
        val clips = mutableListOf<AudioClip>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val path = item.optString("path")
            if (path.isBlank() || !File(path).exists()) continue
            clips.add(
                AudioClip(
                    path = path,
                    delayMs = item.optInt("delayMs", 0).coerceAtLeast(0),
                    sourceMs = item.optInt("sourceMs", 0).coerceAtLeast(0),
                    durationMs = item.optInt("durationMs", 0).coerceAtLeast(60),
                    volume = item.optDouble("volume", 1.0).toFloat().coerceIn(0f, 4f),
                    fadeIn = item.optDouble("fadeIn", 0.0).toFloat().coerceAtLeast(0f),
                    fadeOut = item.optDouble("fadeOut", 0.0).toFloat().coerceAtLeast(0f),
                ),
            )
        }
        return clips
    }

    /** Trim, fade, delay and mix every audio layer into one [aout] track. */
    private fun audioGraph(): String {
        val chains = audioClips.mapIndexed { index, clip ->
            val beginning = clip.sourceMs / 1000.0
            val ending = (clip.sourceMs + clip.durationMs) / 1000.0
            val length = clip.durationMs / 1000.0
            val chain = StringBuilder()
            chain.append("atrim=start=").append(seconds(beginning)).append(":end=").append(seconds(ending))
            chain.append(",asetpts=PTS-STARTPTS")
            if (clip.volume < 0.999f) chain.append(",volume=").append(seconds(clip.volume.toDouble()))
            if (clip.fadeIn > 0.02f) chain.append(",afade=t=in:st=0:d=").append(seconds(minOf(clip.fadeIn.toDouble(), length)))
            val fadeOutStart = length - clip.fadeOut
            if (clip.fadeOut > 0.02f && fadeOutStart > 0.02) {
                chain.append(",afade=t=out:st=").append(seconds(fadeOutStart))
                    .append(":d=").append(seconds(minOf(clip.fadeOut.toDouble(), fadeOutStart)))
            }
            if (clip.delayMs > 5) chain.append(",adelay=").append(clip.delayMs).append("|").append(clip.delayMs)
            chain.append(",aformat=sample_rates=44100:channel_layouts=stereo")
            "[${index + 1}:a]$chain[a$index]"
        }
        val mix = if (audioClips.size == 1) {
            "[a0]anull[aout]"
        } else {
            audioClips.indices.joinToString("") { "[a$it]" } +
                "amix=inputs=${audioClips.size}:normalize=0:dropout_transition=0[aout]"
        }
        return (chains + mix).joinToString(";")
    }

    private fun seconds(value: Double): String = String.format(java.util.Locale.US, "%.3f", value)

    private fun buildCommand(pipe: String, output: String, encoder: String, bitrateKbps: Int, withAudio: Boolean): String {
        val kbps = if (bitrateKbps > 0) bitrateKbps else estimateKbps()
        val hasClips = audioClips.isNotEmpty()
        val args = StringBuilder()
        args.append("-y -hide_banner -nostdin ")
        args.append("-f image2pipe -framerate $fps -c:v mjpeg -i ").append(quoted(pipe)).append(' ')
        if (!hasClips && withAudio) args.append("-i ").append(quoted(audioFile!!.absolutePath)).append(' ')
        if (hasClips) audioClips.forEach { clip -> args.append("-i ").append(quoted(clip.path)).append(' ') }
        args.append("-map 0:v:0 ")
        if (!hasClips && withAudio) args.append("-map 1:a:0 ")
        if (hasClips) {
            args.append("-filter_complex ").append(quoted(audioGraph())).append(' ')
            args.append("-map ").append(quoted("[aout]")).append(' ')
        }
        args.append("-vf ").append(quoted("format=yuv420p,scale=$width:$height")).append(' ')
        when (encoder) {
            "h264_mediacodec", "hevc_mediacodec" ->
                args.append("-c:v $encoder -b:v ${kbps}k -maxrate ${kbps * 3 / 2}k -bufsize ${kbps * 2}k ")
            "libx264" -> args.append("-c:v libx264 -preset veryfast -crf 20 -maxrate ${kbps}k -bufsize ${kbps * 2}k ")
            "libx265" -> args.append("-c:v libx265 -preset fast -crf 23 -tag:v hvc1 ")
            "libopenh264" -> args.append("-c:v libopenh264 -b:v ${kbps}k -maxrate ${kbps * 3 / 2}k ")
            "libvpx-vp9" -> args.append("-c:v libvpx-vp9 -b:v ${kbps}k -deadline good -cpu-used 3 -row-mt 1 ")
            else -> args.append("-c:v mpeg4 -q:v 3 ")
        }
        args.append("-r $fps -pix_fmt yuv420p ")
        if (withAudio || hasClips) args.append("-c:a aac -b:a 192k -ar 44100 -ac 2 -shortest ")
        if (container == "mp4") args.append("-movflags +faststart ")
        args.append(quoted(output))
        return args.toString()
    }

    private fun rememberLogLine(line: String) {
        if (line.isBlank()) return
        synchronized(logTail) {
            logTail.addLast(line.take(300))
            while (logTail.size > 25) logTail.removeFirst()
        }
    }

    /* --------------------------------- frames ------------------------------- */

    private fun writeLoop() {
        val path = pipePath ?: return
        try {
            FileOutputStream(path).use { out ->
                while (true) {
                    val chunk = queue.take()
                    if (chunk.isEmpty()) break
                    out.write(chunk)
                    out.flush()
                    framesWritten.incrementAndGet()
                }
            }
        } catch (t: Throwable) {
            writerError = "${t.javaClass.simpleName}: ${t.message}"
        }
    }

    fun pushFrame(base64Jpeg: String): String {
        if (session == null) return err("No FFmpeg session is running")
        if (cancelled.get()) return err("cancelled")
        writerError?.let { return err("FFmpeg pipe failed: $it") }
        return try {
            val bytes = android.util.Base64.decode(base64Jpeg, android.util.Base64.DEFAULT)
            if (bytes.isEmpty()) return err("Empty frame")
            // Blocks while the queue is full: this is the memory guard.
            queue.put(bytes)
            JSONObject()
                .put("ok", true)
                .put("queued", queue.size)
                .put("written", framesWritten.get())
                .toString()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            err("Render interrupted")
        } catch (t: Throwable) {
            err("Frame rejected: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    fun progress(): String {
        val elapsed = if (startedAt > 0) System.currentTimeMillis() - startedAt else 0L
        return JSONObject()
            .put("written", framesWritten.get())
            .put("expected", expectedFrames)
            .put("queued", queue.size)
            .put("elapsedMs", elapsed)
            .toString()
    }

    /* --------------------------------- finish ------------------------------- */

    fun finish(): String {
        if (session == null) return err("No FFmpeg session is running")
        try {
            queue.put(ByteArray(0))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        writer?.join(15_000)
        val timeout = maxOf(60_000L, (expectedFrames.toLong() * 40))
        finished.await(timeout, TimeUnit.MILLISECONDS)
        val code = returnCode
        val output = outputFile
        val elapsed = if (startedAt > 0) System.currentTimeMillis() - startedAt else 0L
        cleanupPipe()
        session = null
        if (cancelled.get()) {
            output?.delete()
            audioFile?.delete()
            return err("cancelled")
        }
        if (!succeeded) {
            val tail = synchronized(logTail) { logTail.joinToString(" | ") }
            output?.delete()
            audioFile?.delete()
            val detail = tail.ifBlank { "no log output" }
            return err("FFmpeg failed (exit code $code, encoder $encoderName): ${detail.take(700)}")
        }
        // A few seconds of a nearly static scene really is a couple of kilobytes,
        // so only a file that is not a video at all (empty/broken header) is rejected.
        if (output == null || !output.exists() || output.length() < 256L) {
            val size = output?.length() ?: -1L
            val tail = synchronized(logTail) { logTail.joinToString(" | ") }
            output?.delete()
            audioFile?.delete()
            return err(
                "FFmpeg produced no video (exit $code, ${size}B, frames ${framesWritten.get()}): " +
                    tail.ifBlank { "no log output" }.take(700),
            )
        }
        val frames = framesWritten.get()
        val sink = ExportSink(context)
        return try {
            val begun = JSONObject(sink.begin(fileName, if (container == "webm") "video/webm" else "video/mp4"))
            if (!begun.optBoolean("ok", false)) {
                sink.abort()
                val path = output.absolutePath
                return JSONObject()
                    .put("ok", true)
                    .put("path", path)
                    .put("uri", "")
                    .put("bytes", output.length())
                    .put("frames", frames)
                    .put("encoder", encoderName)
                    .put("renderer", "ffmpeg")
                    .put("elapsedMs", elapsed)
                    .put("note", begun.optString("error", ""))
                    .toString()
            }
            output.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    sink.appendBytes(if (read == buffer.size) buffer else buffer.copyOf(read))
                }
            }
            val done = JSONObject(sink.finish())
            val size = output.length()
            output.delete()
            done.put("frames", frames)
                .put("bytes", done.optLong("bytes", size))
                .put("encoder", encoderName)
                .put("renderer", "ffmpeg")
                .put("elapsedMs", elapsed)
                .toString()
        } catch (t: Throwable) {
            output.delete()
            err("The rendered video could not be saved: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            audioFile?.delete()
            audioFile = null
            outputFile = null
        }
    }

    fun cancel() {
        cancelled.set(true)
        session?.let { runCatching { FFmpegKit.cancel(it.sessionId) } }
        runCatching { queue.put(ByteArray(0)) }
        cleanupPipe()
        session = null
        audioFile?.delete()
        audioFile = null
        outputFile?.delete()
        outputFile = null
    }

    fun abort() {
        runCatching { queue.offer(ByteArray(0), 100, TimeUnit.MILLISECONDS) }
        queue.clear()
        session?.let { runCatching { FFmpegKit.cancel(it.sessionId) } }
        session = null
        cleanupPipe()
        audioFile?.delete()
        audioFile = null
        outputFile?.delete()
        outputFile = null
        writer = null
        framesWritten.set(0)
    }

    private fun cleanupPipe() {
        val path = pipePath ?: return
        runCatching { FFmpegKitConfig.closeFFmpegPipe(path) }
        pipePath = null
    }

    private fun estimateKbps(): Int {
        val kbps = (width.toDouble() * height * fps * 0.12 / 1000).toInt()
        return kbps.coerceIn(2500, 40000)
    }

    private fun even(value: Int): Int = maxOf(2, (value / 2) * 2)

    private fun quoted(text: String): String = "\"${text.replace("\"", "\\\"")}\""

    private fun err(message: String): String =
        JSONObject().put("ok", false).put("error", message).toString()
}
