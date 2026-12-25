package com.dsh.transcoder.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.roundToLong

/**
 * 纯 Kotlin 的本地 m3u8 解析与分片拼接。
 *
 * 不直接依赖 Android API，便于在开发机上测试。输入文件夹由调用方提供为相对路径和读取回调；
 * 输出一个连续的 TS 或 fMP4 文件，后续交给 FFmpeg 软核转码。
 */
object M3u8Parser {
    data class Entry(val path: String, val size: Long = 0L)

    class Source(
        val files: List<Entry>,
        val readText: (String) -> String,
        val readBytes: (String) -> ByteArray,
    ) {
        private val exact: Map<String, Entry> = files.associateBy { it.path }
        private val lower: Map<String, Entry> = files.associateBy { it.path.lowercase() }

        val playlistFiles: List<Entry>
            get() = files.filter {
                val name = it.path.substringAfterLast('/')
                name.endsWith(".m3u8", ignoreCase = true) && !name.startsWith(".")
            }

        fun find(path: String): Entry? = exact[path] ?: lower[path.lowercase()]
    }

    data class KeySpec(val keyPath: String, val ivHex: String?)

    data class Segment(
        val path: String,
        val durationUs: Long,
        val mapPath: String?,
        val key: KeySpec?,
        val sequence: Long,
    )

    data class MediaPlaylist(
        val sourcePath: String,
        val segments: List<Segment>,
        val durationUs: Long,
        val encrypted: Boolean,
        val usesFmp4: Boolean,
    )

    data class Resolved(val topPath: String, val media: MediaPlaylist)

    data class BuildResult(
        val file: File,
        val topPlaylistName: String,
        val mediaPlaylistName: String,
        val segmentCount: Int,
        val durationUs: Long,
        val encrypted: Boolean,
        val usedFmp4: Boolean,
        val totalBytes: Long,
    )

    private data class Variant(val uri: String, val bandwidth: Long)

    private val genericPlaylistNames = setOf(
        "index", "master", "playlist", "main", "video", "stream", "output",
    )

    private fun dirName(path: String): String = path.substringBeforeLast('/', "")

    private fun fileName(path: String): String = path.substringAfterLast('/')

    private fun percentDecode(text: String): String {
        if ('%' !in text) return text
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '%') {
                if (i + 2 >= text.length) throw IOException("m3u8 中的文件名编码不完整：$text")
                val value = text.substring(i + 1, i + 3).toIntOrNull(16)
                    ?: throw IOException("m3u8 中的文件名编码无效：$text")
                out.write(value)
                i += 3
            } else {
                out.write(c.toString().toByteArray(Charsets.UTF_8))
                i++
            }
        }
        return out.toString("UTF-8")
    }

    private fun normalizePath(path: String): String {
        val parts = ArrayDeque<String>()
        path.replace('\\', '/').split('/').forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isEmpty()) {
                    throw IOException("m3u8 引用了所选文件夹之外的路径")
                } else {
                    parts.removeLast()
                }
                else -> parts.addLast(part)
            }
        }
        return parts.joinToString("/")
    }

    private fun resolveUri(source: Source, baseDir: String, ref: String): String {
        val raw = ref.trim()
        if (raw.isEmpty()) throw IOException("m3u8 中有空的分片地址")
        if (raw.startsWith("data:", ignoreCase = true) || raw.contains("://")) {
            throw IOException("m3u8 引用了网络或内嵌地址，无法从本地文件夹读取：$raw")
        }
        val clean = raw.substringBefore('?').substringBefore('#')
        val decoded = percentDecode(clean)
        val joined = when {
            decoded.startsWith("/") -> decoded.trimStart('/')
            baseDir.isEmpty() -> decoded
            else -> "$baseDir/$decoded"
        }
        val path = normalizePath(joined)
        if (path.isEmpty()) throw IOException("m3u8 中有无效的分片地址：$raw")
        if (source.find(path) == null) {
            throw IOException("m3u8 引用的文件不在所选文件夹里：$path")
        }
        return path
    }

    private fun parseAttributes(text: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        var i = 0
        while (i < text.length) {
            while (i < text.length && (text[i] == ',' || text[i].isWhitespace())) i++
            if (i >= text.length) break
            val keyStart = i
            while (i < text.length && text[i] != '=' && text[i] != ',') i++
            if (i >= text.length || text[i] != '=') {
                while (i < text.length && text[i] != ',') i++
                continue
            }
            val key = text.substring(keyStart, i).trim().uppercase()
            i++
            val value: String
            if (i < text.length && text[i] == '"') {
                i++
                val valueStart = i
                while (i < text.length && text[i] != '"') i++
                value = text.substring(valueStart, i)
                if (i < text.length && text[i] == '"') i++
            } else {
                val valueStart = i
                while (i < text.length && text[i] != ',') i++
                value = text.substring(valueStart, i).trim()
            }
            if (key.isNotEmpty()) result[key] = value
        }
        return result
    }

    private fun parseMasterVariants(source: Source, text: String, baseDir: String): List<Variant> {
        val variants = mutableListOf<Variant>()
        val lines = text.removePrefix("\uFEFF").split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                val attrs = parseAttributes(line.substringAfter(':'))
                val bandwidth = attrs["BANDWIDTH"]?.toLongOrNull() ?: 0L
                var j = i + 1
                while (j < lines.size) {
                    val next = lines[j].trim()
                    if (next.isEmpty() || next.startsWith("#")) {
                        j++
                        continue
                    }
                    val uri = resolveUri(source, baseDir, next)
                    variants.add(Variant(uri, bandwidth))
                    i = j
                    break
                }
                if (j >= lines.size) break
            }
            i++
        }
        return variants
    }

    private fun parseMediaPlaylist(
        source: Source,
        path: String,
        text: String,
        baseDir: String,
    ): MediaPlaylist {
        var mediaSequence = 0L
        var currentKey: KeySpec? = null
        var currentMap: String? = null
        var pendingDurationUs = 0L
        var durationUsTotal = 0L
        val segments = mutableListOf<Segment>()
        val lines = text.removePrefix("\uFEFF").split('\n')
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                    mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                    val attrs = parseAttributes(line.substringAfter(':'))
                    val method = attrs["METHOD"]?.uppercase() ?: ""
                    when (method) {
                        "NONE" -> currentKey = null
                        "AES-128" -> {
                            val uri = attrs["URI"]
                                ?: throw IOException("AES-128 加密的 m3u8 缺少密钥地址")
                            val keyPath = resolveUri(source, baseDir, uri)
                            currentKey = KeySpec(keyPath, attrs["IV"])
                        }
                        else -> throw IOException("不支持的 m3u8 加密方式：$method")
                    }
                }
                line.startsWith("#EXT-X-MAP:", ignoreCase = true) -> {
                    val attrs = parseAttributes(line.substringAfter(':'))
                    if (!attrs["BYTERANGE"].isNullOrBlank()) {
                        throw IOException("暂不支持按字节范围切分的 m3u8（EXT-X-MAP BYTERANGE）")
                    }
                    val uri = attrs["URI"]
                        ?: throw IOException("EXT-X-MAP 缺少初始化分片地址")
                    currentMap = resolveUri(source, baseDir, uri)
                }
                line.startsWith("#EXT-X-BYTERANGE:", ignoreCase = true) -> {
                    throw IOException("暂不支持按字节范围切分的 m3u8（EXT-X-BYTERANGE）")
                }
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val seconds = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull()
                    pendingDurationUs = if (seconds != null && seconds > 0) {
                        (seconds * 1_000_000.0).roundToLong()
                    } else {
                        0L
                    }
                }
                line.startsWith("#") -> Unit
                else -> {
                    val segmentPath = resolveUri(source, baseDir, line)
                    val sequence = mediaSequence + segments.size
                    val entry = Segment(
                        path = segmentPath,
                        durationUs = pendingDurationUs,
                        mapPath = currentMap,
                        key = currentKey,
                        sequence = sequence,
                    )
                    segments.add(entry)
                    durationUsTotal += pendingDurationUs
                    pendingDurationUs = 0L
                }
            }
        }
        if (segments.isEmpty()) {
            throw IOException("m3u8 里没有可用的视频分片：$path")
        }
        val extensionOf = { p: String ->
            p.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        }
        val hasMissingMap = segments.any { seg ->
            val ext = extensionOf(seg.path)
            seg.mapPath == null && ext in setOf("m4s", "mp4", "m4v", "cmfv", "cmfa")
        }
        if (hasMissingMap) {
            throw IOException("fMP4 分片的 m3u8 缺少 EXT-X-MAP 初始化分段")
        }
        val usesFmp4 = segments.any { seg ->
            seg.mapPath != null || extensionOf(seg.path) in setOf("m4s", "mp4", "m4v", "cmfv", "cmfa")
        }
        return MediaPlaylist(
            sourcePath = path,
            segments = segments,
            durationUs = durationUsTotal,
            encrypted = segments.any { it.key != null },
            usesFmp4 = usesFmp4,
        )
    }

    private fun resolveMedia(
        source: Source,
        path: String,
        depth: Int,
        visited: MutableSet<String>,
    ): MediaPlaylist {
        if (depth > 4) throw IOException("m3u8 嵌套层级过深")
        if (!visited.add(path)) throw IOException("m3u8 存在循环引用：$path")
        val baseDir = dirName(path)
        val text = try {
            source.readText(path)
        } catch (t: Throwable) {
            throw IOException("无法读取 m3u8 文件：$path（${t.message ?: t.javaClass.simpleName}）")
        }
        if (!text.contains("#EXTM3U", ignoreCase = true)) {
            throw IOException("不是有效的 m3u8 播放列表：$path")
        }
        val variants = parseMasterVariants(source, text, baseDir)
        if (variants.isNotEmpty()) {
            var lastError: Throwable? = null
            for (variant in variants.sortedByDescending { it.bandwidth }) {
                try {
                    return resolveMedia(source, variant.uri, depth + 1, visited)
                } catch (t: Throwable) {
                    lastError = t
                }
            }
            throw IOException(
                "m3u8 主播放列表里的清晰度都无法读取：" +
                    (lastError?.message ?: "没有可用变体"),
            )
        }
        return parseMediaPlaylist(source, path, text, baseDir)
    }

    fun displayName(folderName: String?, topPlaylistName: String): String {
        val base = topPlaylistName.substringBeforeLast('.')
        return if (base.lowercase() in genericPlaylistNames && !folderName.isNullOrBlank()) {
            folderName
        } else {
            topPlaylistName
        }
    }

    private fun sequenceIv(sequence: Long): ByteArray {
        val iv = ByteArray(16)
        var value = sequence
        for (i in 15 downTo 0) {
            iv[i] = (value and 0xFF).toByte()
            value = value ushr 8
        }
        return iv
    }

    private fun parseIv(hex: String): ByteArray {
        var clean = hex.trim().removePrefix("0x").removePrefix("0X")
        if (clean.length > 32) throw IOException("AES-128 IV 长度无效")
        if (clean.length % 2 != 0) clean = "0$clean"
        clean = clean.padStart(32, '0')
        val iv = ByteArray(16)
        for (i in 0 until 16) {
            val value = clean.substring(i * 2, i * 2 + 2).toIntOrNull(16)
                ?: throw IOException("AES-128 IV 不是有效的十六进制")
            iv[i] = value.toByte()
        }
        return iv
    }

    private fun decryptAes128(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        if (key.size != 16) throw IOException("AES-128 密钥长度不是 16 字节")
        return try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            cipher.doFinal(data)
        } catch (e: GeneralSecurityException) {
            throw IOException("AES-128 分片解密失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun readResource(
        source: Source,
        path: String,
        key: KeySpec?,
        sequence: Long,
        keyCache: MutableMap<String, ByteArray>,
    ): ByteArray {
        val data = source.readBytes(path)
        if (key == null) return data
        val keyBytes = keyCache.getOrPut(key.keyPath) {
            source.readBytes(key.keyPath).also {
                if (it.size != 16) throw IOException("AES-128 密钥长度不是 16 字节：${key.keyPath}")
            }
        }
        val iv = if (key.ivHex != null) parseIv(key.ivHex) else sequenceIv(sequence)
        return decryptAes128(data, keyBytes, iv)
    }

    private fun readMediaTexts(
        source: Source,
        candidatePath: String,
    ): MediaPlaylist = resolveMedia(source, candidatePath, 0, mutableSetOf())

    private fun chooseBest(source: Source): Resolved {
        val candidates = source.playlistFiles
        if (candidates.isEmpty()) throw IOException("所选文件夹里没有找到 .m3u8 文件")
        var best: Resolved? = null
        var lastError: Throwable? = null
        for (candidate in candidates.take(80)) {
            val media = try {
                readMediaTexts(source, candidate.path)
            } catch (t: Throwable) {
                lastError = t
                continue
            }
            val resolved = Resolved(candidate.path, media)
            best = if (best == null) resolved else better(resolved, best)
        }
        if (best == null) {
            throw IOException(
                "文件夹里的 m3u8 都无法解析：" +
                    (lastError?.message ?: "没有可用的视频分片"),
            )
        }
        return best
    }

    private fun better(a: Resolved, b: Resolved): Resolved {
        if (a.media.durationUs != b.media.durationUs) {
            return if (a.media.durationUs > b.media.durationUs) a else b
        }
        if (a.media.segments.size != b.media.segments.size) {
            return if (a.media.segments.size > b.media.segments.size) a else b
        }
        val aPriority = namePriority(a.topPath)
        val bPriority = namePriority(b.topPath)
        if (aPriority != bPriority) return if (aPriority < bPriority) a else b
        return if (a.topPath.length <= b.topPath.length) a else b
    }

    private fun namePriority(path: String): Int {
        val base = fileName(path).substringBeforeLast('.').lowercase()
        return when (base) {
            "index", "master" -> 0
            "playlist", "main", "video", "stream", "output" -> 1
            else -> 2
        }
    }

    /**
     * 选择最佳 m3u8，拼接分片到 outDir/input.ts 或 outDir/input.mp4。
     * 调用方负责创建 outDir；失败时会删除半成品。
     */
    @Throws(IOException::class)
    fun build(source: Source, outDir: File): BuildResult {
        val resolved = chooseBest(source)
        val media = resolved.media
        val extension = if (media.usesFmp4) "mp4" else "ts"
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw IOException("无法创建 m3u8 缓存目录")
        }
        val outFile = File(outDir, "input.$extension")
        if (outFile.exists()) outFile.delete()
        var totalBytes = 0L
        try {
            outFile.outputStream().buffered(1 shl 20).use { out ->
                val keyCache = HashMap<String, ByteArray>()
                var lastMapPath: String? = null
                for (segment in media.segments) {
                    val mapPath = segment.mapPath
                    if (mapPath != null && mapPath != lastMapPath) {
                        val mapBytes = readResource(
                            source, mapPath, segment.key, segment.sequence, keyCache,
                        )
                        out.write(mapBytes)
                        totalBytes += mapBytes.size.toLong()
                        lastMapPath = mapPath
                    } else if (mapPath == null) {
                        lastMapPath = null
                    }
                    val bytes = readResource(
                        source, segment.path, segment.key, segment.sequence, keyCache,
                    )
                    out.write(bytes)
                    totalBytes += bytes.size.toLong()
                }
                out.flush()
            }
        } catch (t: Throwable) {
            outFile.delete()
            if (t is IOException) throw t
            throw IOException("拼接 m3u8 分片失败：${t.message ?: t.javaClass.simpleName}")
        }
        if (outFile.length() <= 0L) {
            outFile.delete()
            throw IOException("m3u8 分片拼接后为空")
        }
        return BuildResult(
            file = outFile,
            topPlaylistName = fileName(resolved.topPath),
            mediaPlaylistName = fileName(media.sourcePath),
            segmentCount = media.segments.size,
            durationUs = media.durationUs,
            encrypted = media.encrypted,
            usedFmp4 = media.usesFmp4,
            totalBytes = totalBytes,
        )
    }
}
