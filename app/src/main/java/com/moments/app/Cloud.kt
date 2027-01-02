package com.moments.app

import androidx.compose.runtime.mutableStateListOf
import android.content.Context
import android.graphics.Bitmap
import android.webkit.WebStorage
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class CloudError(message: String, val status: Int = 0) : Exception(message)

/**
 * The online side: accounts, posts, moments, chat and finding people, through the Moments server.
 * People from the server have ids that start with "c_"; ids of phones met over Nearby never do.
 */
object Cloud {
    private const val BASE = "https://moments-api.maraiah-studio.workers.dev/"
    private const val EXTRA = "https://moments-extra.maraiah-studio.workers.dev/"
    private lateinit var app: Context
    private lateinit var store: Store
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val syncing = Mutex()
    private val flushing = Mutex()
    private val prefs by lazy { app.getSharedPreferences("cloud", Context.MODE_PRIVATE) }

    var on by mutableStateOf(false); private set
    /** The last thing that went wrong, shown on the feed. */
    var problem by mutableStateOf("")
    private var token = ""
    private var me = 0L

    fun attach(ctx: Context, s: Store) {
        app = ctx; store = s
        // Sessions from builds without chat keys sign in once again, so that old blank settings are never sent up.
        if (prefs.getInt("v", 0) < 2) {
            if (prefs.contains("token")) { prefs.edit().remove("token").apply(); s.logout() }
            prefs.edit().putInt("v", 2).apply()
        }
        token = prefs.getString("token", "")!!
        me = prefs.getLong("me", 0)
        on = token.isNotEmpty()
    }

    fun isCloud(id: String) = id.startsWith("c_")
    private fun num(id: String) = id.removePrefix("c_").toLongOrNull() ?: 0L

    private fun http(path: String, body: ByteArray?, type: String, base: String = BASE): ByteArray {
        val c = URL(base + path).openConnection() as HttpURLConnection
            c.connectTimeout = 12_000; c.readTimeout = 20_000
            if (token.isNotEmpty()) c.setRequestProperty("authorization", "Bearer $token")
            if (body != null) {
                c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("content-type", type)
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            if (code !in 200..299) {
                val text = c.errorStream?.use { it.readBytes().decodeToString() }.orEmpty()
                throw CloudError(runCatching { JSONObject(text).getString("error") }.getOrDefault("Server error $code"), code)
            }
            return c.inputStream.use { it.readBytes() }

    }

    private suspend fun call(path: String, body: JSONObject = JSONObject()): JSONObject = withContext(Dispatchers.IO) {
        try { JSONObject(http(path, body.toString().toByteArray(), "application/json").decodeToString()).also { poke(path, body) } }
        catch (e: java.io.IOException) { throw CloudError("No internet connection") }
    }

    /** Wakes the other person's phone after something that concerns them. */
    private fun poke(path: String, body: JSONObject) {
        val to = when (path) {
            "ask", "answer", "friend" -> body.optLong("to")
            "comment" -> body.optLong("owner")
            "follow" -> if (body.optBoolean("on")) body.optLong("to") else 0L
            "like" -> if (body.optBoolean("on")) body.optLong("owner") else 0L
            else -> 0L
        }
        if (to == 0L || to == me) return
        val kind = if (path == "like" || path == "comment" || path == "follow") "feed" else "sync"
        scope.launch { runCatching { ext("poke", JSONObject().put("to", to).put("kind", kind).put("what", path)) } }
    }

    suspend fun pushToken(token: String) {
        if (!on) return
        val muted = org.json.JSONArray(store.silenced.filter { isCloud(it) }.map { num(it) })
        ext("token", JSONObject().put("token", token).put("muted", muted))
        registered = "$me:$token:${store.silenced.size}"
    }

    /** Told to the server again each time the app starts, in case it lost or moved this phone's address. */
    private var registered = ""
    fun savePush(token: String) { if (on && registered != "$me:$token:${store.silenced.size}") go { pushToken(token) } }

    /** Sends a real notification to my own account: says how many phones are registered and what Firebase answered. */
    suspend fun testPush(token: String): Pair<Int, Int> {
        pushToken(token)
        val r = ext("pushtest")
        return r.optInt("phones") to r.optInt("status")
    }

    private suspend fun ext(path: String, body: JSONObject = JSONObject()): JSONObject = withContext(Dispatchers.IO) {
        try { JSONObject(http(path, body.toString().toByteArray(), "application/json", EXTRA).decodeToString()) }
        catch (e: java.io.IOException) { throw CloudError("No internet connection") }
    }

    /** Runs something in the background and remembers why it failed. */
    private fun go(block: suspend () -> Unit) {
        if (!on) return
        scope.launch {
            try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.message ?: "Something went wrong" }
        }
    }

    // ---------- account ----------

    /** The password is stretched on the phone; the server never sees it as typed. */
    private suspend fun stretch(user: String, pass: String) = withContext(Dispatchers.Default) {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pass.toCharArray(), "moments:$user".toByteArray(), 120_000, 256))
            .encoded.joinToString("") { "%02x".format(it) }
    }

    suspend fun register(user: String, pass: String, name: String, gender: String) {
        val u = user.trim().lowercase()
        enter(call("register", JSONObject().put("username", u).put("pass", stretch(u, pass)).put("name", name.trim()).put("gender", gender).put("adult", true)), fresh = true)
    }

    suspend fun login(user: String, pass: String) {
        val u = user.trim().lowercase()
        val body = JSONObject().put("username", u).put("pass", stretch(u, pass))
        var reply = call("login", body)
        // The first visit lets the server finish setting up the test accounts, then the profile is read again.
        if (reply.getJSONObject("me").optString("photo").isEmpty()) {
            token = reply.getString("token")
            runCatching { ext("beat") }
            reply = runCatching { call("login", body) }.getOrDefault(reply)
        }
        enter(reply)
    }

    /** True until a log in or sign up has fully finished, so that the app does not open half way. */
    var entering by mutableStateOf(false); private set

    private suspend fun enter(reply: JSONObject, fresh: Boolean = false) {
        entering = true
        try { finishEntering(reply, fresh) } finally { entering = false }
    }

    private suspend fun finishEntering(reply: JSONObject, fresh: Boolean) {
        val who = reply.getJSONObject("me")
        val id = who.getLong("id")
        // A different account must not see what the last one left on this phone.
        val same = prefs.getLong("last", 0) == id
        val since = if (same) prefs.getLong("since", 0) else 0
        var from = since
        if (!same) {
            val last = prefs.getLong("last", 0)
            if (last != 0L) store.stash(last, prefs.getLong("since", 0))
            store.clearContent(); WebStorage.getInstance().deleteAllData()
            from = store.restore(id)
        }
        token = reply.getString("token"); me = id
        prefs.edit().clear().putString("token", token).putLong("me", id).putLong("last", id).putLong("since", from).putString("user", who.getString("username")).putInt("v", 2).apply()
        var card = CardStyle(name = who.getString("name"))
        val tags = who.optString("tags")
        // A new account starts with none; Random asks for at least one.
        store.setInterests(tags.split(",").map { it.trim() }.filter { it.isNotEmpty() })
        card = card.copy(vibe = who.optString("vibe").ifEmpty { card.vibe })
        val colors = who.optString("c").split(",").mapNotNull { it.toLongOrNull() }
        if (colors.size == 3) card = card.copy(bgColors = colors)
        val photo = who.optString("photo")
        if (photo.isNotEmpty()) card = card.copy(photo = runCatching { media(photo) }.getOrDefault(""))
        store.signIn(card, who.optString("g"))
        // What the server already has counts as sent, so it is not overwritten with blanks.
        keyed = false
        runCatching {
            val k = publishKey()
            if (!fresh) store.setNearby(k.optBoolean("visible"), k.optBoolean("full"), store.ttl)
        }
        // A new account still has to send its choices; an old one must not be overwritten with blanks.
        prefs.edit().putString("sent", if (fresh) "" else signature()).putString("sentPath", store.card.photo).putString("sentPhoto", photo).apply()
        on = true; problem = ""
    }

    private var keyed = false
    private suspend fun publishKey(): JSONObject {
        val reply = ext("key", JSONObject().put("pub", Crypto.publicKey(app, me)))
        keyed = true
        return reply
    }

    private suspend fun peerKey(n: Long, again: Boolean = false): String {
        if (!again) Crypto.peer(app, n).let { if (it.isNotEmpty()) return it }
        val pub = ext("key", JSONObject().put("of", n)).optString("pub")
        if (pub.isNotEmpty()) Crypto.keepPeer(app, n, pub)
        return pub
    }

    fun username() = if (on) prefs.getString("user", "")!! else ""

    fun logout() {
        if (!on) return
        val old = token
        on = false; token = ""
        prefs.edit().remove("token").remove("push").apply()
        scope.launch(Dispatchers.IO) {
            runCatching {
                val c = URL(BASE + "logout").openConnection() as HttpURLConnection
                // Stops wake-ups for this account before the session goes.
                val p = URL(EXTRA + "token").openConnection() as HttpURLConnection
                p.requestMethod = "POST"; p.doOutput = true; p.setRequestProperty("authorization", "Bearer $old")
                p.outputStream.use { it.write("{\"off\":true}".toByteArray()) }; p.responseCode; p.disconnect()
                c.requestMethod = "POST"; c.setRequestProperty("authorization", "Bearer $old"); c.responseCode; c.disconnect()
            }
        }
    }

    suspend fun deleteAccount(pass: String) {
        val u = username()
        call("delete", JSONObject().put("pass", stretch(u, pass)))
        on = false; token = ""
        prefs.edit().clear().putInt("v", 2).apply()
        store.clearContent(); WebStorage.getInstance().deleteAllData()
    }

    // ---------- files ----------

    private suspend fun media(id: String): String = withContext(Dispatchers.IO) {
        if (!id.matches(Regex("[0-9a-f]{32}"))) return@withContext ""
        val f = File(app.filesDir, "c$id")
        if (!f.exists()) {
            val part = File(app.filesDir, "c$id.part")
            part.writeBytes(http("media/$id", null, ""))
            part.renameTo(f)
        }
        f.absolutePath
    }

    private suspend fun upload(data: ByteArray, type: String): String = withContext(Dispatchers.IO) {
        JSONObject(http("media", data, type).decodeToString()).getString("id")
    }

    private fun shrink(path: String, max: Int): ByteArray? {
        val bitmap = loadBitmap(path, max) ?: return null
        var quality = 76
        var out: ByteArray
        do {
            out = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
            quality -= 12
        } while (out.size > 350_000 && quality > 30)
        return out
    }

    private suspend fun photo(path: String, max: Int): String {
        val data = withContext(Dispatchers.IO) { shrink(path, max) } ?: return ""
        return upload(data, "image/jpeg")
    }

    /** Songs up to 1.4 MB travel with a moment. */
    private suspend fun song(path: String): String {
        val f = File(path)
        if (path.isEmpty() || f.length() !in 16..1_400_000L) return ""
        val data = withContext(Dispatchers.IO) { f.readBytes() }
        val head = String(data, 0, 12, Charsets.ISO_8859_1)
        val type = when {
            head.startsWith("RIFF") -> "audio/wav"
            head.startsWith("OggS") -> "audio/ogg"
            head.substring(4, 8) == "ftyp" -> "audio/mp4"
            else -> "audio/mpeg"
        }
        return upload(data, type)
    }

    // ---------- my posts, moments, groups ----------

    private fun waiting() = prefs.getStringSet("unsent", emptySet())!!

    fun push(p: Post) {
        if (!on) return
        prefs.edit().putStringSet("unsent", waiting() + "${p.id}").apply()
        go { flush() }
    }

    /** Sends posts that have not reached the server yet. */
    private suspend fun flush() = flushing.withLock {
        for (key in waiting().toList()) {
            val p = store.posts.firstOrNull { it.mine && "${it.id}" == key }
            if (p != null) {
                try {
                    val files = p.photo.split("|").filter { it.isNotEmpty() }.take(3).map { photo(it, 1080) }.filter { it.isNotEmpty() }
                    call("post", JSONObject().put("id", p.id).put("text", p.text).put("link", p.link).put("media", JSONArray(files)))
                } catch (e: CloudError) {
                    // Refused posts are dropped; anything else is tried again later.
                    if (e.status != 400) throw e
                    problem = e.message.orEmpty()
                }
            }
            prefs.edit().putStringSet("unsent", waiting() - key).apply()
        }
    }

    fun unpost(id: Long) {
        prefs.edit().putStringSet("unsent", if (on) waiting() - "$id" else emptySet()).apply()
        go { call("unpost", JSONObject().put("id", id)) }
    }

    fun story(s: Story) = go {
        val picture = photo(s.photo, 1080)
        val online = s.song.startsWith("https://")
        val sound = if (online) "" else song(s.song)
        var gif = ""
        if (s.gif.isNotEmpty()) {
            val data = withContext(Dispatchers.IO) { File(s.gif).readBytes() }
            if (data.size <= 700_000) gif = blob(data) else problem = "GIF is over 700 KB, so others will not see it."
        }
        // The extras go first so that nobody receives the moment without them.
        if (gif.isNotEmpty() || online) ext("storyx", JSONObject().put("id", s.id).put("gif", gif).put("x", s.gx.toDouble()).put("y", s.gy.toDouble()).put("song", if (online) s.song else ""))
        call("story", JSONObject().put("id", s.id).put("photo", picture).put("song", sound).put("filter", s.filter))
        if (!online && s.song.isNotEmpty() && sound.isEmpty()) problem = "Song is over 1.4 MB, so others will not hear it."
    }

    fun group(e: Event) = go { call("group", JSONObject().put("id", e.id).put("title", e.title).put("online", e.online).put("video", e.video).put("place", e.where)) }
    fun ungroup(id: String) = go { call("ungroup", JSONObject().put("id", id)) }

    fun like(to: String, id: Long, yes: Boolean) = go { call("like", JSONObject().put("owner", num(to)).put("id", id).put("on", yes)) }

    fun comment(p: Post, text: String) = go {
        call("comment", JSONObject().put("owner", if (p.mine) me else num(p.authorId)).put("id", p.id).put("text", text))
    }

    // ---------- people and chat ----------

    fun follow(id: String, yes: Boolean) = go { call("follow", JSONObject().put("to", num(id)).put("on", yes)) }

    fun ask(id: String, kind: String) = go {
        if (id !in Link.asked) Link.asked.add(id)
        Rocket.launches++
        try { call("ask", JSONObject().put("to", num(id)).put("kind", kind)) } catch (e: Exception) { Link.asked.remove(id); throw e }
        sync()
    }

    fun answer(id: String, yes: Boolean) {
        if (!on) return
        // The chat opens at once; the other phone hears about it a moment later.
        if (yes) { store.accept(id); Link.openNow = id }
        go { call("answer", JSONObject().put("to", num(id)).put("ok", yes)) }
    }

    fun friend(id: String) {
        if (!on) return
        val adding = id in Link.friendWaiting
        if (adding) { Link.friendWaiting.remove(id); store.addFriend(id) } else if (id !in Link.friendAsked) Link.friendAsked.add(id)
        go { call("friend", JSONObject().put("to", num(id))); sync() }
    }

    private suspend fun blob(data: ByteArray): String = withContext(Dispatchers.IO) {
        JSONObject(http("blob", data, "application/octet-stream", EXTRA).decodeToString()).getString("id")
    }

    /** Messages are locked on this phone with a key only the two people can work out. */
    /** Messages still on their way. */
    val sending = mutableStateListOf<Long>()
    /** Set by a wake-up, so that receipts are read even when no chat is open. */
    var pushed = false
    private val inOrder = Mutex()
    private val keyAge = HashMap<Long, Long>()

    /** The bubble appears at once; locking and sending happen behind it. [old] is a message being retried. */
    fun message(to: String, text: String, picture: String, link: String, old: Msg? = null) {
        val m = old ?: Msg(true, text, System.currentTimeMillis(), photo = picture, link = link).also { store.send(to, it) }
        if (m.id in sending) return
        sending.add(m.id); store.markUnsent(m.id, true)
        scope.launch {
            try {
                inOrder.withLock {
                    if (!on) throw CloudError("You are offline")
                    val n = num(to)
                    // Their key is asked for again only now and then, so most messages need one trip.
                    val again = System.currentTimeMillis() - (keyAge[n] ?: 0L) > 300_000
                    val key = peerKey(n, again)
                    if (key.isEmpty()) throw CloudError("They need to update Moments and open it once before you can message them.")
                    if (again) keyAge[n] = System.currentTimeMillis()
                    var file = ""
                    if (m.photo.isNotEmpty()) {
                        val small = withContext(Dispatchers.IO) { shrink(m.photo, 900) }
                        if (small != null) file = blob(Crypto.seal(app, me, key, small))
                    }
                    val inside = JSONObject().put("t", m.text).put("l", m.link).toString().toByteArray()
                    val reply = ext("message", JSONObject().put("to", n).put("text", "e1:" + Crypto.text(Crypto.seal(app, me, key, inside))).put("media", file))
                    store.markSent(m.id, reply.optLong("at"))
                }
                store.markUnsent(m.id, false)
                problem = ""
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                problem = e.message ?: "Something went wrong"
            } finally { sending.remove(m.id) }
        }
    }

    /** Opens a locked message; the sender may have a new key since the last one. */
    private suspend fun unlock(n: Long, data: ByteArray): ByteArray? =
        Crypto.open(app, me, peerKey(n), data) ?: Crypto.open(app, me, peerKey(n, again = true), data)

    fun unfriend(id: String) = go {
        ext("unfriend", JSONObject().put("to", num(id)))
        store.unfriend(id)
    }

    /** Sends my card's layout when it has changed. */
    private suspend fun pushDesign() {
        val data = withContext(Dispatchers.IO) { File(app.filesDir, "design.json").takeIf { it.exists() }?.readBytes() } ?: return
        val mark = "$me:${data.contentHashCode()}"
        if (prefs.getString("design", "") == mark) return
        if (data.size > 700_000) { problem = "Your card has very large pictures, so others see the simple version."; return }
        ext("design", JSONObject().put("media", blob(data)))
        prefs.edit().putString("design", mark).apply()
    }

    suspend fun design(who: String): String {
        val id = ext("design", JSONObject().put("of", num(who))).optString("media")
        if (!id.matches(Regex("[0-9a-f]{32}"))) return ""
        return withContext(Dispatchers.IO) { http("media/$id", null, "").decodeToString() }
    }

    // ---------- moments: who saw them, card songs, calls ----------

    fun seen(s: Story, react: String = "") = go { ext("seen", JSONObject().put("owner", num(s.authorId)).put("id", s.id).put("react", react)) }

    suspend fun views(id: Long): List<Pair<String, String>> {
        val a = ext("views", JSONObject().put("id", id)).getJSONArray("views")
        return List(a.length()) { a.getJSONObject(it).let { o -> o.getString("name") to o.getString("react") } }
    }

    /** The song on a card: [who] empty means mine. */
    suspend fun cardSong(who: String = ""): Pair<String, String> {
        val o = ext("card", JSONObject().put("of", if (who.isEmpty()) me else num(who)))
        return o.optString("url") to o.optString("title")
    }

    suspend fun setCardSong(url: String, title: String) { ext("card", JSONObject().put("url", url).put("title", title)) }

    suspend fun signal(to: Long, call: String, type: String, video: Boolean, data: String) {
        ext("signal", JSONObject().put("to", to).put("call", call).put("type", type).put("video", video).put("data", data))
    }
    suspend fun take(call: String) = ext("take", JSONObject().put("call", call)).getJSONArray("signals")
    suspend fun ring() = ext("ring")
    private var relay = ""
    private var relayAt = 0L
    suspend fun ice(): String {
        if (relay.isEmpty() || System.currentTimeMillis() - relayAt > 3_600_000) { relay = freshIce(); relayAt = System.currentTimeMillis() }
        return relay
    }
    private suspend fun freshIce(): String = ext("ice").opt("iceServers")?.let { if (it is JSONObject) "[$it]" else it.toString() } ?: "[]"
    suspend fun beat() { ext("beat") }
    suspend fun near() { ext("near") }

    /** A forgotten password: first call sends a code to the confirmed email, the second sets the new one. */
    suspend fun forgot(user: String, code: String = "", pass: String = "") {
        val u = user.trim().lowercase()
        ext("forgot", JSONObject().put("username", u).put("code", code).put("pass", if (pass.isEmpty()) "" else stretch(u, pass)))
    }

    /** My own check: 1 verified, 2 selfie with the admin, 3 failed, 0 not done. Checking is optional. */
    private var checkFor by mutableStateOf(0L)
    private var checkState by mutableStateOf(0)
    val verifyState get() = if (checkFor == me && me != 0L) checkState else prefs.getInt("vstate_$me", -1)
    var woman by mutableStateOf(false); private set
    var whyRejected by mutableStateOf(""); private set
    /** Only accepted people see my posts, moments and card. Remembered for the nearby links too. */
    var isPrivate by mutableStateOf(false); private set
    suspend fun privacy(on: Boolean? = null) {
        val before = prefs.getBoolean("private", false)
        // The switch moves at once, and moves back if the server could not be told.
        isPrivate = on ?: before
        val now = try { ext("privacy", JSONObject().apply { if (on != null) put("on", on) }).optBoolean("on") }
        catch (e: Exception) { isPrivate = before; throw e }
        isPrivate = now
        prefs.edit().putBoolean("private", now).apply()
    }
    fun locallyPrivate() = on && prefs.getBoolean("private", false)
    var admin by mutableStateOf(false); private set
    var myState by mutableStateOf(0); private set

    private suspend fun saveReal(body: JSONObject) {
        val r = ext("verified", body)
        whyRejected = r.optString("reason")
        woman = r.optBoolean("woman"); admin = r.optBoolean("admin"); myState = r.optInt("state")
        badges.remove(me)
        // The team gives every badge after looking at the selfie.
        checkState = if (myState == 0 && r.optBoolean("ok")) 1 else myState
        checkFor = me
        prefs.edit().putInt("vstate_$me", checkState).apply()
    }

    /** Set when the server can send codes and this account has not confirmed an email yet. */
    private var mailFor by mutableStateOf(0L)
    val mailNeeded get() = mailFor == me && me != 0L
    private var mailSeen by mutableStateOf(0L)
    /** Whether we know yet if this account still has to confirm an email. */
    val mailKnown get() = me != 0L && (mailSeen == me || prefs.getLong("mailok", -1) == me)
    /** Without internet nothing can be asked, so the app opens and asks again next time. */
    fun skipMail() { mailSeen = me }

    suspend fun mail(email: String = "", code: String = ""): JSONObject {
        val r = ext("mail", JSONObject().put("email", email).put("code", code))
        mailFor = if (r.optBoolean("on") && !r.optBoolean("ok")) me else 0L
        if (r.optBoolean("ok")) prefs.edit().putLong("mailok", me).apply()
        mailSeen = me
        return r
    }

    suspend fun checkReal() = saveReal(JSONObject())
    suspend fun markReal(selfie: String) = saveReal(JSONObject().put("pass", true).put("selfie", selfie))
    suspend fun markFail() = saveReal(JSONObject().put("fail", true))

    /** Changes my @username. The password is needed because it is sealed together with the name. */
    suspend fun rename(user: String, pass: String) {
        val u = user.trim().lowercase()
        ext("rename", JSONObject().put("username", u).put("pass", stretch(username(), pass)).put("next", stretch(u, pass)))
        prefs.edit().putString("user", u).apply()
        badges.remove(me)
    }

    data class Mark(val username: String, val woman: Boolean, val state: Int, val locked: Boolean = false)
    val badges = mutableStateMapOf<Long, Mark>()
    private val wanted = HashSet<Long>()

    fun badge(id: String): Mark? = badges[if (id.isEmpty()) me else num(id)]

    private val asked = HashMap<Long, Long>()
    suspend fun loadBadge(id: String, again: Boolean = false) {
        if (!on || id.isNotEmpty() && !isCloud(id)) return
        val n = if (id.isEmpty()) me else num(id)
        // Asked again after a minute, as someone may have turned private or been accepted since.
        if (!again && n in badges && System.currentTimeMillis() - (asked[n] ?: 0L) < 60_000 || !wanted.add(n)) return
        asked[n] = System.currentTimeMillis()
        try {
            val o = ext("badges", JSONObject().put("ids", JSONArray().put(n))).optJSONObject("$n") ?: return
            badges[n] = Mark(o.getString("username"), o.optBoolean("woman"), o.optInt("state"), o.optBoolean("locked"))
        } catch (e: CloudError) { } finally { wanted.remove(n) }
    }

    suspend fun queue() = ext("queue").getJSONArray("list")
    suspend fun decide(uid: Long, yes: Boolean) { ext("decide", JSONObject().put("uid", uid).put("ok", yes)); badges.remove(uid) }

    fun block(id: String) = go {
        call("report", JSONObject().put("to", num(id)).put("reason", "blocked from chat"))
        call("block", JSONObject().put("to", num(id)))
    }

    fun report(p: Post) = go { call("report", JSONObject().put("to", num(p.authorId)).put("id", p.id).put("reason", "post")) }

    private suspend fun person(o: JSONObject): Person {
        val id = "c_${o.getLong("id")}"
        val picture = o.optString("photo")
        val path = if (picture.isEmpty()) "" else runCatching { media(picture) }.getOrDefault("")
        val colors = o.optString("c").split(",").mapNotNull { it.toLongOrNull() }
        val card = JSONObject().put("name", o.optString("name")).put("g", o.optString("g")).put("tags", o.optString("tags"))
            .put("vibe", o.optString("vibe")).put("photo", path).put("full", o.optBoolean("full"))
        if (colors.size == 3) card.put("c", JSONArray(colors))
        return store.personFrom(id, card).also { store.putPeer(it) }
    }

    private suspend fun people(a: JSONArray): List<Person> = List(a.length()) { person(a.getJSONObject(it)) }.filter { it.id !in store.blocked }

    suspend fun search(word: String, tags: List<String> = emptyList()): List<Person> =
        people(call("search", JSONObject().put("q", word).put("tags", JSONArray(tags))).getJSONArray("people"))

    suspend fun nearby(km: Int): List<Person> = people(call("nearby", JSONObject().put("km", km)).getJSONArray("people"))

    /** Makes sure the server knows whether to show me. */
    suspend fun publish() = pushProfile()

    /** Takes me off the lists straight away. */
    fun hide() = go { pushProfile() }

    suspend fun location(lat: Double, lon: Double) {
        pushProfile()
        call("location", JSONObject().put("lat", lat).put("lon", lon))
    }

    // ---------- keeping up to date ----------

    private fun signature() = store.card.let { c ->
        listOf(c.name, store.interests.joinToString(","), c.vibe, c.bgColors.joinToString(","), c.photo, store.fullCard, store.ttl, store.showNearby).joinToString("\u0001")
    }

    private suspend fun pushProfile() {
        val now = signature()
        if (prefs.getString("sent", "") == now) return
        val c = store.card
        var file = prefs.getString("sentPhoto", "")!!
        if (prefs.getString("sentPath", "") != c.photo) file = if (c.photo.isEmpty()) "" else photo(c.photo, 320)
        prefs.edit().putString("sentPhoto", file).putString("sentPath", c.photo).apply()
        call("profile", JSONObject().put("name", c.name).put("tags", store.interests.joinToString(",")).put("vibe", c.vibe)
            .put("c", c.bgColors.joinToString(",")).put("photo", file).put("full", store.fullCard).put("ttl", store.ttl).put("visible", store.showNearby))
        prefs.edit().putString("sent", now).apply()
    }

    private fun once(key: String, text: String, route: String = "activity") {
        val told = prefs.getStringSet("told", emptySet())!!
        if (key in told) return
        prefs.edit().putStringSet("told", told + key).apply()
        store.notify(text, route)
    }

    /** Chat requests and new messages. */
    suspend fun sync() = syncing.withLock {
        if (!on) return@withLock
        var since = prefs.getLong("since", 0)
        val reply = call("sync", JSONObject().put("since", since))
        people(reply.getJSONArray("people"))
        val links = reply.getJSONArray("links")
        for (i in 0 until links.length()) {
            val l = links.getJSONObject(i)
            val id = "c_${l.getLong("with")}"
            if (id in store.blocked) continue
            when (l.getInt("state")) {
                0 -> if (l.getBoolean("mine")) { if (id !in Link.asked) Link.asked.add(id) }
                    else if (Link.incoming.none { it.id == id }) { Link.incoming.add(Ask(id, l.getString("kind"))); if (id !in store.silenced) once("ask$id", "${store.nameOf(id)} wants to chat with you", "nearby") }
                1 -> {
                    Link.incoming.removeAll { it.id == id }
                    if (id !in store.accepted) {
                        store.accept(id)
                        if (Link.asked.remove(id)) Link.openNow = id
                        if (l.getBoolean("mine")) once("ok$id", "${store.nameOf(id)} accepted your request", "chat:$id")
                    }
                    Link.asked.remove(id)
                    val mine = l.getBoolean("friendMe"); val theirs = l.getBoolean("friendThem")
                    if (mine && theirs) { Link.friendAsked.remove(id); Link.friendWaiting.remove(id); store.addFriend(id) }
                    else if (mine) { if (id !in Link.friendAsked) Link.friendAsked.add(id) }
                    else if (theirs && id !in Link.friendWaiting) { Link.friendWaiting.add(id); once("friend$id", "${store.nameOf(id)} sent a friend request", "chat:$id") }
                }
                else -> Link.asked.remove(id)
            }
        }
        // Someone who unfriended me is no longer in the list.
        val known = List(links.length()) { "c_${links.getJSONObject(it).getLong("with")}" }.toSet()
        store.accepted.filter { isCloud(it) && it !in known && it !in store.blocked }.forEach { store.unfriend(it) }
        Link.incoming.removeAll { isCloud(it.id) && it.id !in known }
        val messages = reply.getJSONArray("messages")
        for (i in 0 until messages.length()) {
            val m = messages.getJSONObject(i)
            val sender = m.getLong("sender")
            val id = "c_$sender"
            var text = m.getString("text")
            var link = m.optString("link")
            val file = m.optString("media")
            var picture = ""
            if (text.startsWith("e1:")) {
                val inside = unlock(sender, Crypto.bytes(text.removePrefix("e1:")))
                val o = inside?.let { runCatching { JSONObject(it.decodeToString()) }.getOrNull() }
                text = o?.optString("t") ?: "🔒 This message cannot be opened on this phone."
                link = o?.optString("l").orEmpty()
                if (o != null && file.matches(Regex("[0-9a-f]{32}"))) picture = runCatching {
                    val data = withContext(Dispatchers.IO) { http("media/$file", null, "") }
                    unlock(sender, data)?.let { plain -> File(app.filesDir, "m$file").apply { writeBytes(plain) }.absolutePath }.orEmpty()
                }.getOrDefault("")
            } else if (file.isNotEmpty()) picture = runCatching { media(file) }.getOrDefault("")
            store.send(id, Msg(false, text, m.getLong("at"), photo = picture, link = link))
            if (id !in store.silenced && (Link.reading != id || !Link.inFront)) store.notify(if (text.isNotBlank()) text.take(120) else "Sent you something", "chat:$id", store.nameOf(id), keep = false)
            since = m.getLong("id")
            prefs.edit().putLong("since", since).apply()
        }
        runCatching { receipts((0 until messages.length()).map { messages.getJSONObject(it).getLong("sender") }.toSet()) }
    }

    /** Tells senders their messages arrived or were seen, and learns the same about mine while a chat is open. */
    private suspend fun receipts(arrived: Set<Long>) {
        val open = Link.reading?.takeIf { Link.inFront && isCloud(it) }
        for (n in arrived + listOfNotNull(open?.let { num(it) })) {
            val id = "c_$n"
            val last = store.chats[id]?.filter { !it.mine }?.maxOfOrNull { it.at } ?: continue
            val mark = if (id == open) "seen_$id" else "got_$id"
            if (last <= prefs.getLong(mark, 0L)) continue
            ext("receipt", JSONObject().put("from", n).put("delivered", last).put("seen", if (id == open) last else 0L))
            prefs.edit().putLong(mark, last).apply()
        }
        if (open != null || arrived.isNotEmpty() || pushed) {
            readReceipts()
            pushed = false
        }
    }

    /** Names of people who liked my posts or started following me. */
    private suspend fun activity() {
        val reply = ext("activity")
        val first = !prefs.contains("told")
        val told = prefs.getStringSet("told", emptySet())!!.toSet()
        val now = HashSet<String>()
        val likes = reply.getJSONArray("likes")
        for (i in 0 until likes.length()) likes.getJSONObject(i).let {
            val key = "l:${it.getLong("cid")}:${it.getLong("uid")}"
            now.add(key)
            if (key !in told) store.notify("${it.getString("name")} liked your post", quiet = first)
        }
        val follows = reply.getJSONArray("follows")
        for (i in 0 until follows.length()) follows.getJSONObject(i).let {
            val key = "f:${it.getLong("uid")}"
            now.add(key)
            if (key !in told) store.notify("${it.getString("name")} started following you", quiet = first)
        }
        // Old entries stay, so that liking again does not ring again.
        prefs.edit().putStringSet("told", (told + now).toList().takeLast(2000).toSet()).apply()
    }

    /** Posts, comments, moments and public groups. */
    suspend fun refresh() {
        if (!on) return
        if (!keyed) runCatching { publishKey() }
        Push.register()
        pushProfile()
        runCatching { pushDesign() }
        flush()
        val reply = call("feed")
        val posts = reply.getJSONArray("posts")
        val fresh = ArrayList<Post>()
        for (i in 0 until posts.length()) {
            val o = posts.getJSONObject(i)
            val owner = o.getLong("uid")
            val id = o.getLong("cid")
            val old = if (owner == me) store.posts.firstOrNull { it.mine && it.id == id } else null
            val files = old?.photo ?: o.optString("media").split(",").filter { it.isNotEmpty() }.mapNotNull { runCatching { media(it) }.getOrNull() }.joinToString("|")
            fresh.add(Post(id, o.getString("name"), o.getString("text"), files, o.getInt("likes"), o.getInt("liked") == 1, owner == me,
                if (owner == me) "" else "c_$owner", o.optString("link")))
        }
        runCatching { activity() }
        store.cloudPosts(fresh.filter { it.authorId !in store.blocked }, waiting())
        for (p in fresh.filter { !it.mine && it.authorId !in store.peers }.distinctBy { it.authorId }.take(5)) runCatching { search(p.author) }
        val comments = reply.getJSONArray("comments")
        val lists = HashMap<String, MutableList<Comment>>()
        for (i in 0 until comments.length()) {
            val o = comments.getJSONObject(i)
            val owner = o.getLong("owner")
            val key = "${if (owner == me) "me" else "c_$owner"}:${o.getLong("cid")}"
            lists.getOrPut(key) { mutableListOf() }.add(Comment(o.getString("name"), o.getString("text")))
        }
        lists.forEach { (k, v) ->
            if (store.comments[k] == v.takeLast(30)) return@forEach
            if (k.startsWith("me:") && store.posts.any { it.mine && "me:${it.id}" == k })
                (v - store.comments[k].orEmpty().toSet()).filter { it.name != store.card.name }.takeLast(3).forEach { store.notify("${it.name} commented: ${it.text.take(60)}") }
            store.setComments(k, v)
        }
        val stories = reply.getJSONArray("stories")
        // Moments that are gone, or no longer mine to see, leave this phone too.
        if (stories.length() < 20) {
            val still = List(stories.length()) { stories.getJSONObject(it).let { o -> "c_${o.getLong("uid")}:${o.getLong("cid")}" } }.toSet()
            store.stories.filter { !it.mine && isCloud(it.authorId) && "${it.authorId}:${it.id}" !in still }.forEach { store.removeStory(it) }
        }
        val more = HashMap<String, JSONObject>()
        if (stories.length() > 0) runCatching {
            val x = ext("stories").getJSONArray("stories")
            for (i in 0 until x.length()) x.getJSONObject(i).let { more["${it.getLong("uid")}:${it.getLong("cid")}"] = it }
        }
        for (i in stories.length() - 1 downTo 0) {
            val o = stories.getJSONObject(i)
            val author = "c_${o.getLong("uid")}"
            val id = o.getLong("cid")
            if (author in store.blocked || store.stories.any { it.id == id && it.authorId == author }) continue
            val picture = runCatching { media(o.getString("photo")) }.getOrDefault("")
            var sound = o.optString("song").let { if (it.isEmpty()) "" else runCatching { media(it) }.getOrDefault("") }
            val x = more["${o.getLong("uid")}:$id"]
            if (sound.isEmpty()) sound = x?.optString("song").orEmpty()
            val gif = x?.optString("gif").orEmpty().let { if (it.isEmpty()) "" else runCatching { media(it) }.getOrDefault("") }
            if (picture.isNotEmpty()) store.addStory(Story(id, author, o.getString("name"), picture, sound, filter = o.getInt("filter"),
                gif = gif, gx = x?.optDouble("x", 0.5)?.toFloat() ?: 0.5f, gy = x?.optDouble("y", 0.5)?.toFloat() ?: 0.5f))
        }
        val groups = reply.getJSONArray("groups")
        for (i in groups.length() - 1 downTo 0) {
            val o = groups.getJSONObject(i)
            if ("c_${o.getLong("uid")}" !in store.blocked && !store.isGone(o.getString("id")))
                store.addEvent(Event(o.getString("id"), o.getString("title"), o.getInt("online") == 1, o.getString("place"), o.getString("name"), video = o.getInt("video") == 1))
        }
    }

    suspend fun got() { if (on) ext("got") }

    suspend fun readReceipts() {
        if (!on) return
        val list = ext("receipts").getJSONArray("receipts")
        for (i in 0 until list.length()) list.getJSONObject(i).let { store.receipt("c_${it.getLong("id")}", it.getLong("delivered"), it.getLong("seen")) }
    }

    /** A chat just opened, or something new landed in it: "seen" goes out without waiting for the next round. */
    fun look(id: String) {
        if (!isCloud(id)) return
        go {
            if (Link.reading != id || !Link.inFront) return@go
            val last = store.chats[id]?.filter { !it.mine }?.maxOfOrNull { it.at }
            if (last != null && last > prefs.getLong("seen_$id", 0L)) {
                ext("receipt", JSONObject().put("from", num(id)).put("delivered", last).put("seen", last))
                prefs.edit().putLong("seen_$id", last).apply()
            }
            readReceipts()
        }
    }

    /** Runs while the app is on screen. */
    suspend fun keepUp() {
        var tick = 0
        while (true) {
            if (on && Link.inFront) {
                try {
                    Calls.check()
                    sync()
                    if (tick % 10 == 5) Near.look(app)
                    if (tick % 4 == 0 || Link.reading == null && tick % 3 == 0) refresh()
                } catch (e: CancellationException) { throw e }
                catch (e: CloudError) { if (e.status == 401) { logout(); store.logout() } else problem = e.message.orEmpty() }
                catch (e: Exception) { problem = e.message ?: "Something went wrong" }
                tick++
            }
            // Opening a chat cuts a long wait short.
            var waited = 0
            do { delay(250); waited += 250 } while (waited < if (Link.reading?.let(::isCloud) == true) 1_500 else 5_000)
        }
    }
}
