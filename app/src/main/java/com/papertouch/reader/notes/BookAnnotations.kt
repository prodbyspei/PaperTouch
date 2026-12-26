package com.papertouch.reader.notes

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class HighlightColor(val label: String, val argb: Long) {
    NONE("Yok", 0x00000000L),
    YELLOW("Sarı", 0x66E8C547L),
    SAGE("Adaçayı", 0x667FB08CL),
    ROSE("Gül", 0x66DF8E9DL),
    SKY("Gökyüzü", 0x667EB2DDL);

    companion object {
        fun fromName(name: String): HighlightColor =
            entries.firstOrNull { it.name == name } ?: NONE
    }
}

data class BookAnnotation(
    val id: String,
    val bookTitle: String,
    val pageIndex: Int,
    val paragraphIndex: Int,
    val startChar: Int = 0,
    val endChar: Int = -1,
    val quoteText: String,
    val highlightColor: HighlightColor = HighlightColor.NONE,
    val note: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

object AnnotationStore {
    private const val PREFS_NAME = "papertouch_annotations_v2"
    private const val KEY_ITEMS = "items_json"

    fun loadAll(context: Context): List<BookAnnotation> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ITEMS, "[]") ?: "[]"
        val list = mutableListOf<BookAnnotation>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    BookAnnotation(
                        id = o.optString("id"),
                        bookTitle = o.optString("bookTitle"),
                        pageIndex = o.optInt("pageIndex"),
                        paragraphIndex = o.optInt("paragraphIndex"),
                        startChar = o.optInt("startChar", 0),
                        endChar = o.optInt("endChar", -1),
                        quoteText = o.optString("quoteText"),
                        highlightColor = HighlightColor.fromName(o.optString("color")),
                        note = o.optString("note"),
                        timestamp = o.optLong("timestamp")
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun loadForBook(context: Context, bookTitle: String): List<BookAnnotation> =
        loadAll(context).filter { it.bookTitle == bookTitle }

    fun upsert(context: Context, item: BookAnnotation) {
        val all = loadAll(context).toMutableList()
        all.removeAll { it.id == item.id }
        if (item.highlightColor != HighlightColor.NONE || item.note.isNotBlank()) {
            all.add(item)
        }
        persist(context, all)
    }

    private fun persist(context: Context, items: List<BookAnnotation>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("bookTitle", item.bookTitle)
                    put("pageIndex", item.pageIndex)
                    put("paragraphIndex", item.paragraphIndex)
                    put("startChar", item.startChar)
                    put("endChar", item.endChar)
                    put("quoteText", item.quoteText)
                    put("color", item.highlightColor.name)
                    put("note", item.note)
                    put("timestamp", item.timestamp)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, arr.toString())
            .apply()
    }
}
