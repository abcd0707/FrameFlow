package com.dsh.transcoder.core

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.IOException
import java.util.ArrayDeque

/** 通过 SAF 文件夹树读取本地 m3u8，并把选中的视频分片拼成可交给 FFmpeg 的本地文件。 */
object HlsFolder {
    data class Result(
        val cacheDir: File,
        val build: M3u8Parser.BuildResult,
        val folderName: String,
        val displayName: String,
        val fileCount: Int,
    )

    private data class Doc(
        val path: String,
        val uri: Uri,
        val size: Long,
    )

    fun buildLocalInput(
        context: Context,
        treeUri: Uri,
        cacheDir: File,
    ): Result {
        val resolver = context.contentResolver
        val rootDocId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (t: Throwable) {
            throw IOException("这不是一个可读取的文件夹")
        }
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        val files = LinkedHashMap<String, Doc>()
        val directories = ArrayDeque<Pair<String, String>>()
        directories.add("" to rootDocId)
        var fileCount = 0
        var directoryCount = 0
        while (directories.isNotEmpty()) {
            val (parentPath, parentId) = directories.removeFirst()
            val childrenUri =
                DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            val cursor = try {
                resolver.query(childrenUri, projection, null, null, null)
            } catch (t: Throwable) {
                throw IOException("无法读取文件夹内容：${t.message ?: t.javaClass.simpleName}")
            } ?: throw IOException("无法读取文件夹内容")
            cursor.use { c ->
                val idIndex = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIndex = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIndex = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIndex = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                if (idIndex < 0 || nameIndex < 0 || mimeIndex < 0) {
                    throw IOException("文件夹内容格式异常")
                }
                while (c.moveToNext()) {
                    val id = c.getString(idIndex) ?: continue
                    val name = c.getString(nameIndex)?.takeIf { it.isNotBlank() } ?: continue
                    val mime = c.getString(mimeIndex) ?: ""
                    val path = if (parentPath.isEmpty()) name else "$parentPath/$name"
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        directoryCount++
                        if (directoryCount > 2_000) {
                            throw IOException("文件夹层数太多，无法扫描")
                        }
                        directories.add(path to id)
                    } else {
                        fileCount++
                        if (fileCount > 50_000) {
                            throw IOException("文件夹里的文件太多（超过 50000 个）")
                        }
                        val documentUri =
                            DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                        val size = if (sizeIndex >= 0 && !c.isNull(sizeIndex)) {
                            c.getLong(sizeIndex)
                        } else {
                            0L
                        }
                        files[path] = Doc(path = path, uri = documentUri, size = size)
                    }
                }
            }
        }

        val folderName = runCatching {
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            resolver.query(
                rootUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull().orEmpty().ifBlank { "m3u8" }

        val source = M3u8Parser.Source(
            files = files.values.map { M3u8Parser.Entry(it.path, it.size) },
            readText = { path ->
                val doc = files[path] ?: throw IOException("找不到文件：$path")
                val stream = resolver.openInputStream(doc.uri)
                    ?: throw IOException("无法读取文件：$path")
                stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            },
            readBytes = { path ->
                val doc = files[path] ?: throw IOException("找不到文件：$path")
                val stream = resolver.openInputStream(doc.uri)
                    ?: throw IOException("无法读取文件：$path")
                stream.use { it.readBytes() }
            },
        )
        val build = M3u8Parser.build(source, cacheDir)
        return Result(
            cacheDir = cacheDir,
            build = build,
            folderName = folderName,
            displayName = M3u8Parser.displayName(folderName, build.topPlaylistName),
            fileCount = fileCount,
        )
    }
}
