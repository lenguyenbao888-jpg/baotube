package com.baotube.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Danh sách video đã lưu, chỉ nằm trên máy (SharedPreferences, dạng JSON). Mới nhất ở đầu. */
object SavedStore {

    data class Item(val id: String, val title: String, val channel: String)

    private lateinit var sp: SharedPreferences
    private val lock = Any()

    fun init(ctx: Context) {
        if (!::sp.isInitialized) {
            sp = ctx.applicationContext.getSharedPreferences("baotube_saved", Context.MODE_PRIVATE)
        }
    }

    fun list(): List<Item> = synchronized(lock) { read() }

    fun ids(): List<String> = synchronized(lock) { read().map { it.id } }

    fun isSaved(id: String): Boolean = synchronized(lock) { read().any { it.id == id } }

    fun add(item: Item) = synchronized(lock) {
        val l = read()
        l.removeAll { it.id == item.id }
        l.add(0, item)
        write(l)
    }

    fun remove(id: String) = synchronized(lock) {
        val l = read()
        if (l.removeAll { it.id == id }) write(l)
    }

    /** @return true nếu video giờ đã được lưu, false nếu vừa bị bỏ lưu. */
    fun toggle(item: Item): Boolean = synchronized(lock) {
        val l = read()
        if (l.any { it.id == item.id }) {
            l.removeAll { it.id == item.id }
            write(l)
            false
        } else {
            l.add(0, item)
            write(l)
            true
        }
    }

    private fun read(): MutableList<Item> {
        val out = ArrayList<Item>()
        try {
            val arr = JSONArray(sp.getString("items", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Item(o.getString("id"), o.optString("title"), o.optString("channel")))
            }
        } catch (e: Exception) {
            // dữ liệu hỏng: coi như rỗng
        }
        return out
    }

    private fun write(list: List<Item>) {
        val arr = JSONArray()
        for (it in list) {
            arr.put(JSONObject().put("id", it.id).put("title", it.title).put("channel", it.channel))
        }
        sp.edit().putString("items", arr.toString()).apply()
    }
}
