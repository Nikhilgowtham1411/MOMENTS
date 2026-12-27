package com.moments.app

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class CardStyle(
    val name: String = "You",
    val vibe: String = "Here for good moments",
    val quote: String = "creating my own story",
    val tags: String = "Movies, Music, Travel",
    val stickers: String = "🍿 🎧",
    val bgColors: List<Long> = listOf(0xFF2A1B3D, 0xFF8E3B5C, 0xFFE8906A),
    val bgCount: Int = 3,
    val angle: Float = 135f,
    val accent: Long = 0xFFFFD45A,
    val textColor: Long = 0xFFFFFFFF,
    val font: Int = 0,
    val shape: Int = 0,
    val ring: Boolean = true,
    val corner: Float = 28f,
    val glass: Float = 0.14f,
    val showVibe: Boolean = true,
    val showQuote: Boolean = true,
    val showTags: Boolean = true,
    val showMet: Boolean = true,
    val showMusic: Boolean = true,
    val photo: String = "",
    val music: String = "",
    val musicTitle: String = "",
) {
    fun json(): JSONObject = JSONObject().put("name", name).put("vibe", vibe).put("quote", quote).put("tags", tags)
        .put("stickers", stickers).put("bg", JSONArray(bgColors)).put("bgCount", bgCount).put("angle", angle.toDouble())
        .put("accent", accent).put("text", textColor).put("font", font).put("shape", shape).put("ring", ring)
        .put("corner", corner.toDouble()).put("glass", glass.toDouble()).put("sv", showVibe).put("sq", showQuote)
        .put("st", showTags).put("sm", showMet).put("su", showMusic).put("photo", photo).put("music", music).put("mt", musicTitle)

    companion object {
        fun from(o: JSONObject): CardStyle {
            val d = CardStyle()
            val bg = o.optJSONArray("bg")
            return CardStyle(
                o.optString("name", d.name), o.optString("vibe", d.vibe), o.optString("quote", d.quote),
                o.optString("tags", d.tags), o.optString("stickers", d.stickers),
                if (bg != null && bg.length() == 3) List(3) { bg.getLong(it) } else d.bgColors,
                o.optInt("bgCount", 3), o.optDouble("angle", 135.0).toFloat(), o.optLong("accent", d.accent),
                o.optLong("text", d.textColor), o.optInt("font"), o.optInt("shape"), o.optBoolean("ring", true),
                o.optDouble("corner", 28.0).toFloat(), o.optDouble("glass", 0.14).toFloat(),
                o.optBoolean("sv", true), o.optBoolean("sq", true), o.optBoolean("st", true), o.optBoolean("sm", true),
                o.optBoolean("su", true), o.optString("photo"), o.optString("music"), o.optString("mt"),
            )
        }
    }
}

data class Post(val id: Long, val author: String, val text: String, val photo: String = "", val likes: Int = 0, val liked: Boolean = false, val mine: Boolean = false)
data class Msg(val mine: Boolean, val text: String)
data class Person(val name: String, val gender: String, val km: Int, val theatre: String, val card: CardStyle)

val samplePeople = listOf(
    Person("CineMaya", "Woman", 4, "Arcadia Cinemas", CardStyle("CineMaya", "Sci-fi and caramel popcorn", "one more show", "Sci-Fi, Travel, Food", "🚀 🍿", listOf(0xFF0F2027, 0xFF2C5364, 0xFF6DD5C3), 3, accent = 0xFF9FF3E0, showMusic = false)),
    Person("ReelArjun", "Man", 4, "Arcadia Cinemas", CardStyle("ReelArjun", "First day first show fan", "whistles ready", "Action, Comedy, Music", "🔥 🎬", listOf(0xFF3A0D0D, 0xFFB23A2B, 0xFFFFA04A), 3, shape = 1, font = 1, showMusic = false)),
    Person("MovieBee", "Woman", 8, "Rivermere Movies", CardStyle("MovieBee", "Quiet films, loud laughs", "stay for the credits", "Drama, Animation, Books", "🐝 📚", listOf(0xFF1D1B3A, 0xFF5B4B8A, 0xFFB9A5E2), 2, shape = 2, font = 3, showMusic = false)),
)

class Store(private val ctx: Context) {
    private val p = ctx.getSharedPreferences("moments", Context.MODE_PRIVATE)

    var loggedIn by mutableStateOf(p.getBoolean("in", false)); private set
    var gender by mutableStateOf(p.getString("gender", "")!!); private set
    var card by mutableStateOf(p.getString("card", null)?.let { runCatching { CardStyle.from(JSONObject(it)) }.getOrNull() } ?: CardStyle()); private set
    var met by mutableStateOf(p.getInt("met", 0)); private set
    val posts = mutableStateListOf<Post>()
    val chats = mutableStateMapOf<String, List<Msg>>()
    val blocked = mutableStateListOf<String>()
    val following = mutableStateListOf<String>()
    val notes = mutableStateListOf<String>()
    var unread by mutableStateOf(p.getInt("unread", 0)); private set
    /** 0 everyone, 1 women, 2 men, 3 hidden. */
    var visibility by mutableStateOf(p.getInt("vis", 3)); private set

    init {
        following.addAll(p.getStringSet("following", emptySet())!!)
        runCatching { val a = JSONArray(p.getString("notes", "[]")); for (i in 0 until a.length()) notes.add(a.getString(i)) }
        blocked.addAll(p.getStringSet("blocked", emptySet())!!)
        val saved = p.getString("posts", null)
        if (saved != null) runCatching {
            val a = JSONArray(saved)
            for (i in 0 until a.length()) a.getJSONObject(i).let {
                posts.add(Post(it.getLong("id"), it.getString("a"), it.getString("t"), it.optString("p"), it.optInt("l"), it.optBoolean("ld"), it.optBoolean("m")))
            }
        } else posts.addAll(listOf(
            Post(1, "CineMaya", "Interval popcorn with new friends > watching alone 🍿", likes = 12),
            Post(2, "ReelArjun", "FDFS plan ready. Who's in?", likes = 31),
        ))
        runCatching {
            val o = JSONObject(p.getString("chats", "{}")!!)
            o.keys().forEach { k -> val a = o.getJSONArray(k); chats[k] = List(a.length()) { Msg(a.getJSONObject(it).getBoolean("m"), a.getJSONObject(it).getString("t")) } }
        }
    }

    fun notify(text: String) {
        notes.add(0, text)
        while (notes.size > 50) notes.removeAt(notes.lastIndex)
        unread++
        p.edit().putString("notes", JSONArray(notes.toList()).toString()).putInt("unread", unread).apply()
    }
    fun readNotes() { unread = 0; p.edit().putInt("unread", 0).apply() }
    fun toggleFollow(name: String) {
        if (name in following) following.remove(name) else { following.add(name); notify("You followed $name") }
        p.edit().putStringSet("following", following.toSet()).apply()
    }
    fun setSeenBy(v: Int) { visibility = v; p.edit().putInt("vis", v).apply() }
    fun unblock(name: String) { blocked.remove(name); p.edit().putStringSet("blocked", blocked.toSet()).apply() }

    /** Called when the card editor saves, so that lists show the same colours and photo. */
    fun syncCard(colors: List<Long>, photo: ByteArray?) {
        var c = card.copy(bgColors = colors)
        if (photo != null) {
            val f = File(ctx.filesDir, "avatar${photo.contentHashCode()}")
            if (!f.exists()) f.writeBytes(photo)
            c = c.copy(photo = f.absolutePath)
        } else c = c.copy(photo = "")
        saveCard(c)
    }

    private fun hash(s: String, salt: String) = MessageDigest.getInstance("SHA-256").digest((salt + s).toByteArray()).joinToString("") { "%02x".format(it) }

    fun register(id: String, pass: String, name: String, g: String) {
        val salt = System.nanoTime().toString()
        p.edit().putString("id", id.trim().lowercase()).putString("salt", salt).putString("pw", hash(pass, salt))
            .putString("gender", g).putBoolean("in", true).apply()
        gender = g
        saveCard(card.copy(name = name.trim()))
        loggedIn = true
    }

    fun login(id: String, pass: String): Boolean {
        val ok = p.getString("id", null) == id.trim().lowercase() && p.getString("pw", null) == hash(pass, p.getString("salt", "")!!)
        if (ok) { p.edit().putBoolean("in", true).apply(); loggedIn = true }
        return ok
    }

    fun logout() { p.edit().putBoolean("in", false).apply(); loggedIn = false }

    fun saveCard(c: CardStyle) { card = c; p.edit().putString("card", c.json().toString()).apply() }
    fun hasMet(name: String) = name in p.getStringSet("metWith", emptySet())!!
    /** Counts each buddy only once. */
    fun addMet(name: String) {
        if (hasMet(name)) return
        met++
        p.edit().putInt("met", met).putStringSet("metWith", p.getStringSet("metWith", emptySet())!! + name).apply()
    }

    fun savePosts() {
        val a = JSONArray()
        posts.forEach { a.put(JSONObject().put("id", it.id).put("a", it.author).put("t", it.text).put("p", it.photo).put("l", it.likes).put("ld", it.liked).put("m", it.mine)) }
        p.edit().putString("posts", a.toString()).apply()
    }

    fun send(to: String, m: Msg) { chats[to] = (chats[to] ?: emptyList()) + m; saveChats() }
    fun openChat(to: String) { if (to !in chats) { chats[to] = emptyList(); saveChats() } }
    private fun saveChats() {
        val o = JSONObject()
        chats.forEach { (k, v) -> o.put(k, JSONArray(v.map { JSONObject().put("m", it.mine).put("t", it.text) })) }
        p.edit().putString("chats", o.toString()).apply()
    }

    fun block(name: String) {
        if (name !in blocked) blocked.add(name)
        chats.remove(name); saveChats()
        following.remove(name)
        p.edit().putStringSet("following", following.toSet()).apply()
        p.edit().putStringSet("blocked", blocked.toSet()).apply()
    }

    /** Copies a picked file into app storage so that it stays readable after restart. */
    fun keep(uri: Uri, prefix: String): String = runCatching {
        val f = File(ctx.filesDir, "$prefix${System.currentTimeMillis()}")
        ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
        f.absolutePath
    }.getOrDefault("")
}
