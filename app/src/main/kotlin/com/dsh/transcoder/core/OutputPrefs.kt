package com.dsh.transcoder.core

import android.content.Context
import android.provider.DocumentsContract

/** 输出目录冲突处理策略。 */
enum class ConflictPolicy(val label: String) {
    RENAME("自动重命名"),
    OVERWRITE("覆盖同名"),
    SKIP("跳过同名"),
}

/** 自定义保存路径与时间戳偏好，保存在本机 SharedPreferences。 */
object OutputPrefs {
    private const val PREFS = "transcoder_output"
    private const val KEY_TREE_URI = "custom_tree_uri"
    private const val KEY_CONFLICT = "conflict_policy"

    fun customTreeUri(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TREE_URI, "") ?: ""

    fun setCustomTreeUri(context: Context, uri: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_TREE_URI, uri).apply()
    }

    fun conflictPolicy(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CONFLICT, ConflictPolicy.RENAME.name) ?: ConflictPolicy.RENAME.name

    fun setConflictPolicy(context: Context, policy: ConflictPolicy) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_CONFLICT, policy.name).apply()
    }

    /** 把文件名拆成主名 + 扩展名，便于加后缀去重。 */
    fun splitName(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
    }

    /** 检查 SAF 目录是否仍然存在且可写。 */
    fun treeAvailable(context: Context, treeUri: String): Boolean {
        if (treeUri.isBlank()) return false
        return runCatching {
            val uri = android.net.Uri.parse(treeUri)
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val child = DocumentsContract.buildDocumentUriUsingTree(uri, docId)
            context.contentResolver.query(
                child,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { it.moveToFirst() } == true
        }.getOrDefault(false)
    }
}
