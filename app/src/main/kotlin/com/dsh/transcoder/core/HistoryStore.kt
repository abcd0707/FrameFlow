package com.dsh.transcoder.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 一次成功输出的记录。 */
data class OutputRecord(
    val id: String,
    val name: String,
    val locationLabel: String,
    val uri: String? = null,
    val mime: String? = null,
    val sizeBytes: Long = 0L,
    val timestampMs: Long = System.currentTimeMillis(),
    /** TRANSCODE / REMUX / HLS_EXPORT */
    val kind: String = "TRANSCODE",
    val summary: String = "",
)

/** 输出历史只存在本机 SharedPreferences，最多保留最近 60 条。 */
object HistoryStore {
    private const val PREFS = "transcoder_history"
    private const val KEY_RECORDS = "records"
    private const val MAX_RECORDS = 60

    fun load(context: Context): List<OutputRecord> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_RECORDS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    add(
                        OutputRecord(
                            id = obj.optString("id", "$i"),
                            name = obj.optString("name", "未命名输出"),
                            locationLabel = obj.optString("locationLabel", ""),
                            uri = obj.optString("uri").takeIf { it.isNotBlank() },
                            mime = obj.optString("mime").takeIf { it.isNotBlank() },
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            timestampMs = obj.optLong("timestampMs", 0L),
                            kind = obj.optString("kind", "TRANSCODE"),
                            summary = obj.optString("summary", ""),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun add(context: Context, record: OutputRecord) {
        synchronized(this) {
            val records = (listOf(record) + load(context).filterNot { it.id == record.id })
                .take(MAX_RECORDS)
            save(context, records)
        }
    }

    fun clear(context: Context) {
        synchronized(this) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_RECORDS)
                .apply()
        }
    }

    private fun save(context: Context, records: List<OutputRecord>) {
        val array = JSONArray()
        records.forEach { record ->
            array.put(
                JSONObject().apply {
                    put("id", record.id)
                    put("name", record.name)
                    put("locationLabel", record.locationLabel)
                    put("uri", record.uri ?: "")
                    put("mime", record.mime ?: "")
                    put("sizeBytes", record.sizeBytes)
                    put("timestampMs", record.timestampMs)
                    put("kind", record.kind)
                    put("summary", record.summary)
                },
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECORDS, array.toString())
            .apply()
    }
}
