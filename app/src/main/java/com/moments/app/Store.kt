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
data class Msg(val mine: Boolean, val text: String, val at: Long = System.currentTimeMillis())
/** [openCard] is false for people who only accept stranger messages. */
data class Person(val name: String, val gender: String, val km: Int, val theatre: String, val card: CardStyle, val openCard: Boolean = true) {
    val interests get() = card.tags.split(",").map { it.trim() }
}

val allInterests = listOf("Movies", "Music", "Travel", "Food", "Sci-Fi", "Action", "Comedy", "Drama", "Books", "Gaming", "Cricket", "Tech")

private fun sample(name: String, vibe: String, tags: String, a: Long, b: Long, c: Long) =
    CardStyle(name, vibe, "", tags, "", listOf(a, b, c), 3, showMusic = false)

val samplePeople = listOf(
    Person("CineMaya", "Woman", 4, "Arcadia Cinemas", sample("CineMaya", "Sci-fi and caramel popcorn", "Sci-Fi, Travel, Food", 0xFF0F2027, 0xFF2C5364, 0xFF6DD5C3)),
    Person("ReelArjun", "Man", 4, "Arcadia Cinemas", sample("ReelArjun", "First day first show fan", "Action, Comedy, Music", 0xFF3A0D0D, 0xFFB23A2B, 0xFFFFA04A)),
    Person("MovieBee", "Woman", 8, "Rivermere Movies", sample("MovieBee", "Quiet films, loud laughs", "Drama, Books, Movies", 0xFF1D1B3A, 0xFF5B4B8A, 0xFFB9A5E2), false),
    Person("PixelRavi", "Man", 8, "Rivermere Movies", sample("PixelRavi", "Late night gamer", "Gaming, Tech, Cricket", 0xFF07131F, 0xFF1D4E89, 0xFF63C7FF)),
    Person("ChaiSita", "Woman", 9, "Arcadia Cinemas", sample("ChaiSita", "Chai, songs, long walks", "Music, Food, Travel", 0xFF2A0E1C, 0xFF9D2F63, 0xFFFFB3C8), false),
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
    var showNearby by mutableStateOf(p.getBoolean("showNearby", false)); private set
    var fullCard by mutableStateOf(p.getBoolean("fullCard", false)); private set
    var ttl by mutableStateOf(p.getInt("ttl", 120)); private set
    val interests = mutableStateListOf<String>()
    val friends = mutableStateListOf<String>()

    init {
        following.addAll(p.getStringSet("following", emptySet())!!)
        friends.addAll(p.getStringSet("friends", emptySet())!!)
        interests.addAll(p.getStringSet("interests", setOf("Movies", "Music"))!!)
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
            o.keys().forEach { k -> val a = o.getJSONArray(k); chats[k] = List(a.length()) { Msg(a.getJSONObject(it).getBoolean("m"), a.getJSONObject(it).getString("t"), a.getJSONObject(it).optLong("at", System.currentTimeMillis())) } }
        }
        purge()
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
    fun setNearby(show: Boolean, full: Boolean, minutes: Int) {
        showNearby = show; fullCard = full; ttl = minutes
        p.edit().putBoolean("showNearby", show).putBoolean("fullCard", full).putInt("ttl", minutes).apply()
        purge()
    }
    fun toggleInterest(i: String) {
        if (!interests.remove(i)) interests.add(i)
        p.edit().putStringSet("interests", interests.toSet()).apply()
    }
    fun addFriend(name: String) {
        if (name in friends) return
        friends.add(name); p.edit().putStringSet("friends", friends.toSet()).apply()
        notify("$name (sample) accepted your friend request")
    }
    /** Stranger messages disappear after the chosen time. Friends' messages stay. */
    fun purge() {
        val limit = System.currentTimeMillis() - ttl * 60_000L
        var changed = false
        chats.keys.toList().forEach { k ->
            if (k in friends) return@forEach
            val old = chats[k] ?: return@forEach
            val kept = old.filter { it.at >= limit }
            if (kept.size != old.size) { chats[k] = kept; changed = true }
        }
        if (changed) saveChats()
    }
    /** Test entry without an account; the screen asks for 18+ first. */
    fun skipLogin() { p.edit().putBoolean("in", true).apply(); loggedIn = true }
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
        chats.forEach { (k, v) -> o.put(k, JSONArray(v.map { JSONObject().put("m", it.mine).put("t", it.text).put("at", it.at) })) }
        p.edit().putString("chats", o.toString()).apply()
    }

    fun block(name: String) {
        if (name !in blocked) blocked.add(name)
        chats.remove(name); saveChats()
        following.remove(name); friends.remove(name)
        p.edit().putStringSet("friends", friends.toSet()).apply()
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
