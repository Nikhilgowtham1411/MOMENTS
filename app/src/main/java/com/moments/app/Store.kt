package com.moments.app

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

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

data class Post(val id: Long, val author: String, val text: String, val photo: String = "", val likes: Int = 0, val liked: Boolean = false, val mine: Boolean = false, val authorId: String = "", val link: String = "")
data class Msg(val mine: Boolean, val text: String, val at: Long = System.currentTimeMillis(), val id: Long = at, val react: String = "", val photo: String = "", val link: String = "")
data class Story(val id: Long, val authorId: String, val author: String, val photo: String, val song: String = "", val mine: Boolean = false, val filter: Int = 0, val gif: String = "", val gx: Float = 0.5f, val gy: Float = 0.5f)
data class Comment(val name: String, val text: String)
/** A group. Online ones are calls whose [where] is a link the app makes itself; offline ones keep a place there. */
data class Event(val id: String, val title: String, val online: Boolean, val where: String, val host: String, val mine: Boolean = false, val video: Boolean = false, val open: Boolean = true) {
    val kind get() = if (!online) "Meet up" else if (video) "Video call" else "Voice call"
    val icon get() = if (!online) "📍" else if (video) "🎥" else "🎙"
}
/** A show someone is open for. [who]: 0 anyone, 1 women, 2 men may invite. */
data class Plan(val movie: String, val theatre: String, val time: String, val who: Int)
/** A real person met over Nearby. [openCard] is false for people who only accept stranger messages. */
data class Person(val id: String, val name: String, val gender: String, val interests: List<String>, val card: CardStyle, val openCard: Boolean = true, val plan: Plan? = null)

val allInterests = listOf("Movies", "Music", "Travel", "Food", "Sci-Fi", "Action", "Comedy", "Drama", "Books", "Gaming", "Cricket", "Tech")

class Store(private val ctx: Context) {
    private val p = ctx.getSharedPreferences("moments", Context.MODE_PRIVATE)

    init {
        // One clean start for the online version: everything from the test builds goes.
        if (!p.getBoolean("fresh", false)) {
            p.edit().clear().putBoolean("fresh", true).putBoolean("samples", false).putBoolean("v2", true).commit()
            ctx.filesDir.listFiles()?.forEach { if (it.isFile) it.delete() }
            runCatching { android.webkit.WebStorage.getInstance().deleteAllData() }
        }
        dropSamples()
    }

    /** Random id that other phones use to recognise this one. */
    val uid: String = p.getString("uid", null) ?: List(8) { "abcdefghijklmnopqrstuvwxyz0123456789".random() }.joinToString("")
        .also { p.edit().putString("uid", it).apply() }
    val peers = mutableStateMapOf<String, Person>()
    val stories = mutableStateListOf<Story>()
    val saved = mutableStateListOf<String>()
    val comments = mutableStateMapOf<String, List<Comment>>()
    val events = mutableStateListOf<Event>()
    val interestsExtra = mutableStateListOf<String>()
    /** People whose chat request was accepted, by either side. */
    val accepted = mutableStateListOf<String>()
    var plan by mutableStateOf<Plan?>(null)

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
    var fullCard by mutableStateOf(p.getBoolean("fullCard", true)); private set
    var ttl by mutableStateOf(p.getInt("ttl", 120)); private set
    val interests = mutableStateListOf<String>()
    val friends = mutableStateListOf<String>()
    /** My own timer for one stranger's chat, in minutes; 0 keeps it for ever. Others follow [ttl]. */
    val keep = mutableStateMapOf<String, Int>()
    fun keepFor(id: String) = keep[id] ?: ttl
    fun setKeep(id: String, minutes: Int) {
        keep[id] = minutes
        p.edit().putString("keep", JSONObject(keep.toMap()).toString()).apply()
        purge()
    }
    /** People whose requests and messages make no notification. */
    val silenced = mutableStateListOf<String>()
    fun silence(id: String, yes: Boolean) {
        if (yes) { if (id !in silenced) silenced.add(id) } else silenced.remove(id)
        p.edit().putStringSet("silenced", silenced.toSet()).apply()
    }

    init {
        following.addAll(p.getStringSet("following", emptySet())!!)
        friends.addAll(p.getStringSet("friends", emptySet())!!)
        silenced.addAll(p.getStringSet("silenced", emptySet())!!)
        interests.addAll(p.getStringSet("interests", emptySet())!!)
        runCatching { val o = JSONObject(p.getString("keep", "{}")!!); o.keys().forEach { keep[it] = o.getInt(it) } }
        // Older versions also listed the words of chat messages here; that list is cleared once.
        if (!p.getBoolean("notes2", false)) p.edit().remove("notes").remove("unread").putBoolean("notes2", true).apply()
        runCatching { val a = JSONArray(p.getString("notes", "[]")); for (i in 0 until a.length()) notes.add(a.getString(i)) }
        blocked.addAll(p.getStringSet("blocked", emptySet())!!)
        accepted.addAll(p.getStringSet("accepted", emptySet())!!)
        loadPeople()
        runCatching {
            val a = JSONArray(p.getString("posts", "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let {
                posts.add(Post(it.getLong("id"), it.getString("a"), it.getString("t"), it.optString("p"), it.optInt("l"), it.optBoolean("ld"), it.optBoolean("m"), it.optString("u"), it.optString("k")))
            }
        }
        loadExtras()
        removeDemoContent()
        if (p.getBoolean("samples", true)) addSamples()
        purge()
    }

    /** [keep] adds it to the Activity list; chat messages only ring. [quiet] only lists it. */
    fun notify(text: String, route: String = "activity", title: String = "Moments", keep: Boolean = true, quiet: Boolean = false) {
        // Likes and my own actions stay quiet while the app is open; messages, requests and people near me do not.
        if (!quiet && !Link.catchingUp) Notes.show(ctx, text, route, title)
        if (!keep) return
        notes.add(0, text)
        while (notes.size > 50) notes.removeAt(notes.lastIndex)
        if (!quiet) unread++
        p.edit().putString("notes", JSONArray(notes.toList()).toString()).putInt("unread", unread).apply()
    }
    fun readNotes() { unread = 0; p.edit().putInt("unread", 0).apply() }
    fun toggleFollow(name: String) {
        if (name in following) following.remove(name) else { following.add(name); notify("You followed ${nameOf(name)}", quiet = true) }
        if (Cloud.isCloud(name)) Cloud.follow(name, name in following)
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
    /** No longer friends: the chat goes too, and either side may ask again later. */
    fun unfriend(id: String) {
        friends.remove(id); accepted.remove(id); chats.remove(id)
        p.edit().putStringSet("friends", friends.toSet()).putStringSet("accepted", accepted.toSet()).apply()
        saveChats()
    }
    fun addFriend(name: String) {
        if (name in friends) return
        friends.add(name); p.edit().putStringSet("friends", friends.toSet()).apply()
        notify("You and ${nameOf(name)} are now friends")
    }
    /** Stranger messages disappear after the chosen time. Friends' messages stay. */
    fun purge() {
        val now = System.currentTimeMillis()
        var changed = false
        chats.keys.toList().forEach { k ->
            if (k in friends) return@forEach
            val old = chats[k] ?: return@forEach
            val minutes = keepFor(k)
            if (minutes == 0) return@forEach
            val kept = old.filter { it.at >= now - minutes * 60_000L }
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

    fun logout() { p.edit().putBoolean("in", false).apply(); loggedIn = false }
    fun signIn(c: CardStyle, g: String) {
        p.edit().putString("gender", g).putBoolean("in", true).apply()
        gender = g
        saveCard(c)
        loggedIn = true
    }
    fun setInterests(list: List<String>) {
        interests.clear(); interests.addAll(list.distinct().take(30))
        p.edit().putStringSet("interests", interests.toSet()).apply()
    }
    /** Forgets everything that belongs to one account. */
    private fun loadPeople() {
        runCatching {
            val o = JSONObject(p.getString("peers", "{}")!!)
            o.keys().forEach { k -> peers[k] = personFrom(k, o.getJSONObject(k)) }
        }
        runCatching {
            val o = JSONObject(p.getString("chats", "{}")!!)
            o.keys().forEach { k -> val a = o.getJSONArray(k); chats[k] = List(a.length()) { a.getJSONObject(it).let { m -> val at = m.optLong("at", System.currentTimeMillis()); Msg(m.getBoolean("m"), m.getString("t"), at, m.optLong("id", at), m.optString("r"), m.optString("p"), m.optString("k")) } } }
        }
    }

    /** Keeps one account's chats aside while another account uses this phone. */
    fun stash(id: Long, since: Long) {
        p.edit().putString("chats_$id", p.getString("chats", "{}")).putString("peers_$id", p.getString("peers", "{}"))
            .putStringSet("accepted_$id", accepted.toSet()).putStringSet("friends_$id", friends.toSet()).putLong("since_$id", since).apply()
    }

    /** Brings them back, and says up to which message they go. */
    fun restore(id: Long): Long {
        val chat = p.getString("chats_$id", null) ?: return 0
        p.edit().putString("chats", chat).putString("peers", p.getString("peers_$id", "{}"))
            .putStringSet("accepted", p.getStringSet("accepted_$id", emptySet())).putStringSet("friends", p.getStringSet("friends_$id", emptySet())).apply()
        accepted.addAll(p.getStringSet("accepted", emptySet())!!); friends.addAll(p.getStringSet("friends", emptySet())!!)
        loadPeople()
        return p.getLong("since_$id", 0)
    }

    fun clearContent() {
        File(ctx.filesDir, "design.json").delete()
        posts.clear(); chats.clear(); stories.clear(); peers.clear(); comments.clear(); events.clear(); saved.clear()
        following.clear(); friends.clear(); accepted.clear(); blocked.clear(); notes.clear(); silenced.clear(); keep.clear()
        plan = null; unread = 0; showNearby = false; card = CardStyle()
        val e = p.edit().putBoolean("samples", false)
        listOf("posts", "chats", "stories", "peers", "comments", "events", "saved", "following", "friends", "accepted", "blocked", "notes", "silenced", "keep",
            "unread", "card", "showNearby", "met", "metWith", "likers", "hidden", "gone").forEach { e.remove(it) }
        met = 0
        e.apply()
    }
    /** Replaces what the server sent last time; posts made here and not yet sent stay. */
    fun cloudPosts(fresh: List<Post>, unsent: Set<String>) {
        val hidden = p.getStringSet("hidden", emptySet())!!
        val keep = posts.filter { !Cloud.isCloud(it.authorId) && fresh.none { f -> f.mine == it.mine && f.id == it.id && f.authorId == it.authorId } }
        val all = (keep + fresh.filter { "${it.authorId}:${it.id}" !in hidden }).sortedByDescending { it.id }
        if (all != posts.toList()) { posts.clear(); posts.addAll(all); savePosts() }
    }
    fun isGone(id: String) = id in p.getStringSet("gone", emptySet())!!

    fun saveCard(c: CardStyle) { card = c; p.edit().putString("card", c.json().toString()).apply() }
    fun hasMet(name: String) = name in p.getStringSet("metWith", emptySet())!!
    /** Counts each buddy only once. */
    fun addMet(name: String) {
        if (hasMet(name)) return
        met++
        p.edit().putInt("met", met).putStringSet("metWith", p.getStringSet("metWith", emptySet())!! + name).apply()
    }

    fun react(chat: String, msgId: Long, emoji: String) {
        chats[chat] = (chats[chat] ?: return).map { if (it.id == msgId) it.copy(react = emoji) else it }
        saveChats()
    }

    private fun loadExtras() {
        saved.addAll(p.getStringSet("saved", emptySet())!!)
        runCatching {
            val o = JSONObject(p.getString("comments", "{}")!!)
            o.keys().forEach { k -> comments[k] = commentsFrom(o.getJSONArray(k)) }
        }
        interestsExtra.addAll(p.getStringSet("custom", emptySet())!!)
        runCatching {
            val a = JSONArray(p.getString("stories", "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let { stories.add(Story(it.getLong("id"), it.getString("u"), it.getString("a"), it.getString("p"), it.optString("s"), it.optBoolean("m"), it.optInt("f"), it.optString("g"), it.optDouble("gx", 0.5).toFloat(), it.optDouble("gy", 0.5).toFloat())) }
        }
        runCatching {
            val a = JSONArray(p.getString("events", "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let { events.add(Event(it.getString("id"), it.getString("n"), it.optBoolean("o"), it.optString("w"), it.optString("h"), it.optBoolean("m"), it.optBoolean("v"), it.optBoolean("p", true))) }
        }
        // Stories last one day.
        stories.filter { it.authorId != "demo" && !it.authorId.startsWith("sample") && it.id < System.currentTimeMillis() - 86_400_000L }.forEach { removeStory(it) }
    }

    fun key(post: Post) = "${if (post.mine) "me" else post.authorId}:${post.id}"
    fun toggleSaved(post: Post) {
        val k = key(post)
        if (!saved.remove(k)) saved.add(k)
        p.edit().putStringSet("saved", saved.toSet()).apply()
    }
    fun commentsJson(list: List<Comment>) = JSONArray(list.map { JSONObject().put("n", it.name).put("x", it.text) })
    fun commentsFrom(a: JSONArray) = List(minOf(a.length(), 30)) { i -> a.getJSONObject(i).let { Comment(it.optString("n").take(24), it.optString("x").take(200)) } }
    fun setComments(key: String, list: List<Comment>) {
        comments[key] = list.takeLast(30)
        val o = JSONObject()
        comments.forEach { (k, v) -> o.put(k, commentsJson(v)) }
        p.edit().putString("comments", o.toString()).apply()
    }

    fun addStory(s: Story) {
        stories.filter { it.id == s.id && it.authorId == s.authorId }.forEach { stories.remove(it) }
        stories.add(0, s)
        stories.filter { !it.mine && !it.authorId.startsWith("sample") }.drop(20).forEach { removeStory(it) }
        saveStories()
    }
    fun removeStory(s: Story) {
        stories.remove(s)
        listOf(s.photo, s.song, s.gif).filter { it.isNotEmpty() }.forEach { File(it).delete() }
        saveStories()
    }
    private fun saveStories() {
        val a = JSONArray()
        stories.filter { !it.authorId.startsWith("sample") }.forEach { a.put(JSONObject().put("id", it.id).put("u", it.authorId).put("a", it.author).put("p", it.photo).put("s", it.song).put("m", it.mine).put("f", it.filter).put("g", it.gif).put("gx", it.gx.toDouble()).put("gy", it.gy.toDouble())) }
        p.edit().putString("stories", a.toString()).apply()
    }

    fun addEvent(e: Event) {
        if (events.any { it.id == e.id }) return
        events.add(0, e)
        while (events.size > 50) events.removeAt(events.lastIndex)
        saveEvents()
    }
    fun removeEvent(e: Event) {
        events.remove(e); saveEvents()
        p.edit().putStringSet("gone", p.getStringSet("gone", emptySet())!! + e.id).apply()
        if (e.mine) Cloud.ungroup(e.id)
    }
    private fun saveEvents() {
        val a = JSONArray()
        events.forEach { a.put(JSONObject().put("id", it.id).put("n", it.title).put("o", it.online).put("w", it.where).put("h", it.host).put("m", it.mine).put("v", it.video).put("p", it.open)) }
        p.edit().putString("events", a.toString()).apply()
    }

    fun addInterest(name: String) {
        val n = name.trim().replace(",", " ").take(20)
        if (n.isEmpty()) return
        if (n !in allInterests && n !in interestsExtra) { interestsExtra.add(n); p.edit().putStringSet("custom", interestsExtra.toSet()).apply() }
        if (n !in interests) toggleInterest(n)
    }

    private fun fromAssets(name: String): String = runCatching {
        val f = File(ctx.filesDir, "demo_$name")
        ctx.assets.open("demo/$name").use { i -> f.outputStream().use { i.copyTo(it) } }
        f.absolutePath
    }.getOrDefault("")

    /** Remove the old sample post and stories from existing installs. */
    private fun removeDemoContent() {
        posts.filter { it.authorId == "demo" || it.author == "Maya · AI demo" }.forEach { post ->
            posts.remove(post)
            post.photo.split("|").filter { it.isNotEmpty() }.forEach { File(it).delete() }
        }
        stories.filter { it.authorId == "demo" || it.author == "Maya · AI demo" }.forEach { story ->
            stories.remove(story)
            if (story.photo.isNotEmpty()) File(story.photo).delete()
            if (story.song.isNotEmpty()) File(story.song).delete()
        }
        savePosts()
        saveStories()
        p.edit().putBoolean("demo", true).apply()
    }

    /** Labelled examples to show how a filled app looks. Never saved or sent to anyone. */
    private fun addSamples() {
        fun add(id: Long, who: String, text: String, vararg files: String) =
            posts.add(Post(id, who, text, files.joinToString("|") { fromAssets(it) }, authorId = "sample"))
        add(6, "Maya · sample", "Coffee, work and a little peace ☕✨", "story2.jpg", "post.jpg")
        add(5, "Sunsets · sample", "Golden hour from the hill road 🌄", "sunset.jpg")
        add(4, "Cinema night · sample", "Two seats left in our row. Popcorn on me 🍿", "cinema.jpg")
        add(3, "Night train · sample", "Window seat, good songs, long way home 🚆", "train.jpg")
        add(2, "Chai break · sample", "Evening chai, anyone?", "chai.jpg", "sunset.jpg")
        stories.add(Story(8, "sample", "Maya · sample", fromAssets("story2.jpg"), filter = 1))
        stories.add(Story(7, "sample", "Maya · sample", fromAssets("post.jpg"), fromAssets("tune.wav")))
        stories.add(Story(9, "sample2", "Sunsets · sample", fromAssets("sunset.jpg"), filter = 1))
    }

    fun removeSamples() {
        p.edit().putBoolean("samples", false).apply()
        posts.removeAll { it.authorId == "sample" }
        stories.removeAll { it.authorId.startsWith("sample") }
    }

    fun nameOf(id: String) = peers[id]?.name ?: "Someone"

    /** Removes the made-up people and posts that earlier test builds stored. */
    private fun dropSamples() {
        if (p.getBoolean("v2", false)) return
        val mine = JSONArray()
        runCatching {
            val a = JSONArray(p.getString("posts", "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let { if (it.optBoolean("m")) mine.put(it) }
        }
        val e = p.edit().putBoolean("v2", true).putString("posts", mine.toString())
        listOf("chats", "following", "friends", "blocked", "notes", "unread", "met", "metWith").forEach { e.remove(it) }
        e.apply()
    }

    fun personFrom(id: String, o: JSONObject): Person {
        val bg = o.optJSONArray("c")
        val d = CardStyle()
        val colors = if (bg != null && bg.length() == 3) List(3) { bg.optLong(it) or 0xFF000000L } else d.bgColors
        val name = o.optString("name").trim().take(24).ifEmpty { "Someone" }
        val tags = o.optString("tags").take(120)
        val card = CardStyle(name = name, vibe = o.optString("vibe").take(80), tags = tags, bgColors = colors,
            bgCount = o.optInt("n", 3).coerceIn(1, 3), photo = o.optString("photo"), showMusic = false)
        return Person(id, name, o.optString("g").take(8), tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }, card, o.optBoolean("full"))
    }

    fun putPeer(person: Person) {
        peers[person.id] = person
        val o = JSONObject()
        peers.values.forEach {
            o.put(it.id, JSONObject().put("name", it.name).put("g", it.gender).put("tags", it.card.tags).put("vibe", it.card.vibe)
                .put("c", JSONArray(it.card.bgColors)).put("n", it.card.bgCount).put("photo", it.card.photo).put("full", it.openCard))
        }
        p.edit().putString("peers", o.toString()).apply()
    }

    fun accept(id: String) {
        if (id !in accepted) accepted.add(id)
        p.edit().putStringSet("accepted", accepted.toSet()).apply()
        openChat(id)
    }

    private fun hiddenKey(post: Post) = "${post.authorId}:${post.id}"

    fun addRemotePost(post: Post) {
        if (hiddenKey(post) in p.getStringSet("hidden", emptySet())!!) return
        val i = posts.indexOfFirst { it.id == post.id && it.authorId == post.authorId }
        if (i >= 0) posts[i] = post.copy(likes = posts[i].likes, liked = posts[i].liked)
        else {
            val at = posts.indexOfFirst { it.id < post.id }
            posts.add(if (at < 0) posts.size else at, post)
        }
        posts.filter { !it.mine && it.authorId != "sample" }.drop(40).forEach { removePost(it) }
        savePosts()
    }

    fun removePost(post: Post) {
        posts.removeAll { it.id == post.id && it.authorId == post.authorId }
        post.photo.split("|").filter { it.isNotEmpty() }.forEach { File(it).delete() }
        savePosts()
    }

    fun hidePost(post: Post) {
        p.edit().putStringSet("hidden", p.getStringSet("hidden", emptySet())!! + hiddenKey(post)).apply()
        removePost(post)
    }

    /** A like from another phone, counted once per person. */
    fun remoteLike(postId: Long, from: String, on: Boolean) {
        val i = posts.indexOfFirst { it.mine && it.id == postId }
        if (i < 0) return
        val key = "$postId:$from"
        val likers = p.getStringSet("likers", emptySet())!!
        if (on == (key in likers)) return
        p.edit().putStringSet("likers", if (on) likers + key else likers - key).apply()
        posts[i] = posts[i].copy(likes = (posts[i].likes + if (on) 1 else -1).coerceAtLeast(0))
        if (on) notify("${nameOf(from)} liked your post")
        savePosts()
    }

    fun savePosts() {
        val a = JSONArray()
        posts.filter { it.authorId != "sample" }.forEach { a.put(JSONObject().put("id", it.id).put("a", it.author).put("t", it.text).put("p", it.photo).put("l", it.likes).put("ld", it.liked).put("m", it.mine).put("u", it.authorId).put("k", it.link)) }
        p.edit().putString("posts", a.toString()).apply()
    }

    /** My messages that have not reached the server, kept so that a closed app does not hide the failure. */
    var unsent by mutableStateOf(p.getStringSet("unsent_msgs", emptySet())!!.toSet()); private set
    fun markUnsent(id: Long, waiting: Boolean) {
        unsent = if (waiting) unsent + "$id" else unsent - "$id"
        p.edit().putStringSet("unsent_msgs", unsent).apply()
    }

    /** When the server got each of my messages, and how far each person has received and seen them. */
    private val sentAt = mutableStateMapOf<String, Long>().apply {
        runCatching { val o = JSONObject(p.getString("sent_at", "{}")!!); o.keys().forEach { put(it, o.getLong(it)) } }
    }
    private val receipts = mutableStateMapOf<String, Pair<Long, Long>>().apply {
        runCatching { val o = JSONObject(p.getString("receipts", "{}")!!); o.keys().forEach { val a = o.getJSONArray(it); put(it, a.getLong(0) to a.getLong(1)) } }
    }
    fun markSent(id: Long, at: Long) {
        if (at <= 0) return
        sentAt["$id"] = at
        sentAt.keys.sortedBy { it.toLong() }.dropLast(500).forEach { sentAt.remove(it) }
        p.edit().putString("sent_at", JSONObject(sentAt.toMap()).toString()).apply()
    }
    fun receipt(from: String, delivered: Long, seen: Long) {
        val old = receipts[from] ?: (0L to 0L)
        val new = maxOf(old.first, delivered, seen) to maxOf(old.second, seen)
        if (new == old) return
        receipts[from] = new
        val o = JSONObject()
        receipts.forEach { (k, v) -> o.put(k, JSONArray().put(v.first).put(v.second)) }
        p.edit().putString("receipts", o.toString()).apply()
    }
    /** 0 sent from this phone, 1 delivered, 2 seen. */
    fun status(to: String, m: Msg): Int {
        val at = sentAt["${m.id}"] ?: m.at
        val (delivered, seen) = receipts[to] ?: return 0
        return if (at <= seen) 2 else if (at <= delivered) 1 else 0
    }

    fun send(to: String, m: Msg) { chats[to] = (chats[to] ?: emptyList()) + m; saveChats() }
    fun openChat(to: String) { if (to !in chats) { chats[to] = emptyList(); saveChats() } }
    private fun saveChats() {
        val o = JSONObject()
        chats.forEach { (k, v) -> o.put(k, JSONArray(v.map { JSONObject().put("m", it.mine).put("t", it.text).put("at", it.at).put("id", it.id).put("r", it.react).put("p", it.photo).put("k", it.link) })) }
        p.edit().putString("chats", o.toString()).apply()
    }

    fun block(name: String) {
        if (name !in blocked) blocked.add(name)
        chats.remove(name); saveChats()
        accepted.remove(name); p.edit().putStringSet("accepted", accepted.toSet()).apply()
        posts.filter { it.authorId == name }.forEach { removePost(it) }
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
