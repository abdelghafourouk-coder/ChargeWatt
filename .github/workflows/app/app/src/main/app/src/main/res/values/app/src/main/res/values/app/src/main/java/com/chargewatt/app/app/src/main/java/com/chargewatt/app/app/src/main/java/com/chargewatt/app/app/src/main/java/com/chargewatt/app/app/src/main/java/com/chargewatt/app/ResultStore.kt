package com.chargewatt.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SavedResult(
    val name: String,
    val peakW: Double,
    val avgW: Double,
    val whenMs: Long,
    val chargerW: Double?
)

/** يحفظ نتائج اختبار كل شاحن/كابل للمقارنة لاحقًا. */
object ResultStore {

    private const val KEY = "results"

    private fun prefs(c: Context) = c.getSharedPreferences("results", Context.MODE_PRIVATE)

    fun load(c: Context): List<SavedResult> {
        val raw = prefs(c).getString(KEY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SavedResult(
                    name = o.getString("name"),
                    peakW = o.getDouble("peak"),
                    avgW = o.getDouble("avg"),
                    whenMs = o.getLong("t"),
                    chargerW = if (o.has("charger")) o.getDouble("charger") else null
                )
            }.sortedByDescending { it.whenMs }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(c: Context, list: List<SavedResult>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(JSONObject().apply {
                put("name", r.name)
                put("peak", r.peakW)
                put("avg", r.avgW)
                put("t", r.whenMs)
                r.chargerW?.let { put("charger", it) }
            })
        }
        prefs(c).edit().putString(KEY, arr.toString()).apply()
    }

    fun add(c: Context, r: SavedResult) = save(c, load(c) + r)

    fun remove(c: Context, whenMs: Long) = save(c, load(c).filter { it.whenMs != whenMs })
}
