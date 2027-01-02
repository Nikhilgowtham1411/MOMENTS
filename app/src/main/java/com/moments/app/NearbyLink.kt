package com.moments.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.compose.runtime.*
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/** A chat request waiting for an answer. [kind] is "hi" or "movie". */
data class Ask(val id: String, val kind: String)

/**
 * Phone to phone over Google Nearby Connections: no server. Works only while both phones have the app open,
 * are live in Nearby and are within Bluetooth / Wi-Fi range.
 * Everything that arrives comes from a stranger's phone, so it is size limited and checked before use.
 */
object Link {
    private const val SERVICE = "com.moments.app"
    private const val CHUNK = 30_000
    private const val LIMIT = 6_500_000
    private val idShape = Regex("[a-z0-9]{8}")

    private lateinit var app: Context
    private lateinit var store: Store
    private val client by lazy { Nearby.getConnectionsClient(app) }
    private val main = Handler(Looper.getMainLooper())
    private var foreground = false
    private var session = 0

    /** Connected people: their id to the Nearby endpoint. */
    val online = mutableStateMapOf<String, String>()
    val incoming = mutableStateListOf<Ask>()
    val asked = mutableStateListOf<String>()
    val friendAsked = mutableStateListOf<String>()
    val friendWaiting = mutableStateListOf<String>()
    var running by mutableStateOf(false); private set
    var error by mutableStateOf("")
    /** Set when a chat should open straight away. */
    var openNow by mutableStateOf<String?>(null)
    var reading: String? = null

    private val found = HashMap<String, String>()
    private val ends = HashMap<String, String>()
    private val parts = HashMap<String, ByteArrayOutputStream>()
    private val greeted = HashSet<String>()

    fun current() = store
    val inFront get() = foreground
    /** True when a message can reach this person right now. */
    fun reachable(id: String) = id in online || Cloud.on && Cloud.isCloud(id)
    fun attach(ctx: Context, s: Store) { app = ctx; store = s }

    fun permissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.NEARBY_WIFI_DEVICES)
        Build.VERSION.SDK_INT >= 31 -> arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        Build.VERSION.SDK_INT >= 29 -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        else -> arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    fun allowed(ctx: Context) = permissions().all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private var openedAt = 0L
    /** Just opened: what arrives now happened earlier and must not ring again. */
    val catchingUp get() = foreground && android.os.SystemClock.elapsedRealtime() - openedAt < 12_000

    fun visible(on: Boolean) {
        if (on && !foreground) openedAt = android.os.SystemClock.elapsedRealtime()
        foreground = on; refresh()
    }

    fun restart() { stop(); refresh() }

    /** Starts or stops the radios to match what the user chose. */
    fun refresh() {
        val want = foreground && store.loggedIn && store.showNearby && allowed(app)
        if (want && !running) start() else if (!want && running) stop()
    }

    private fun myName() = "M1|${store.uid}|${store.card.name.replace("|", " ").take(24)}"

    private fun start() {
        running = true; error = ""
        val strategy = Strategy.P2P_CLUSTER
        client.startAdvertising(myName(), SERVICE, lifecycle, AdvertisingOptions.Builder().setStrategy(strategy).build())
            .addOnFailureListener { fail(it) }
        client.startDiscovery(SERVICE, discovery, DiscoveryOptions.Builder().setStrategy(strategy).build())
            .addOnFailureListener { fail(it) }
    }

    private fun fail(e: Exception) {
        error = "Could not start Nearby. Turn on Bluetooth, Wi-Fi and Location. (${e.message})"
    }

    private fun stop() {
        running = false; session++
        client.stopAdvertising(); client.stopDiscovery(); client.stopAllEndpoints()
        online.clear(); found.clear(); ends.clear(); parts.clear()
        incoming.clear(); asked.clear(); friendAsked.clear(); friendWaiting.clear()
    }

    private fun idOf(endpointName: String): String? {
        val p = endpointName.split("|")
        val id = p.getOrNull(1) ?: return null
        return if (p[0] == "M1" && id.matches(idShape) && id != store.uid && id !in store.blocked) id else null
    }

    private fun later(ms: Long, block: () -> Unit) {
        val mine = session
        main.postDelayed({ if (running && mine == session) block() }, ms)
    }

    private fun connect(endpoint: String) {
        val id = found[endpoint] ?: return
        if (id in online) return
        client.requestConnection(myName(), endpoint, lifecycle).addOnFailureListener { later((3000L..7000L).random()) { connect(endpoint) } }
    }

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpoint: String, info: DiscoveredEndpointInfo) {
            val id = idOf(info.endpointName) ?: return
            found[endpoint] = id
            // Both phones discover each other; one asks first so the two requests do not collide.
            later(if (store.uid < id) 0L else 6000L) { connect(endpoint) }
        }
        override fun onEndpointLost(endpoint: String) { found.remove(endpoint) }
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpoint: String, info: ConnectionInfo) {
            val id = idOf(info.endpointName)
            if (id == null) { client.rejectConnection(endpoint); return }
            ends[endpoint] = id
            client.acceptConnection(endpoint, payloads)
        }
        override fun onConnectionResult(endpoint: String, result: ConnectionResolution) {
            val id = ends[endpoint] ?: return
            if (result.status.isSuccess) {
                online[id] = endpoint; error = ""
                send(id, helloMessage())
                if (maySee(id)) {
                    store.posts.filter { it.mine }.take(8).forEach { send(id, postMessage(it)) }
                    store.stories.filter { it.mine }.take(3).forEach { send(id, storyMessage(it)) }
                }
                store.events.filter { it.mine && it.open }.take(10).forEach { send(id, eventMessage(it)) }
            } else { ends.remove(endpoint); later((3000L..7000L).random()) { connect(endpoint) } }
        }
        override fun onDisconnected(endpoint: String) {
            val id = ends.remove(endpoint) ?: return
            parts.remove(endpoint)
            if (online[id] == endpoint) {
                online.remove(id); asked.remove(id); friendAsked.remove(id); friendWaiting.remove(id)
                incoming.removeAll { it.id == id }
            }
            later(4000) { connect(endpoint) }
        }
    }

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(endpoint: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            val id = ends[endpoint] ?: return
            if (bytes.isEmpty()) return
            val buffer = parts.getOrPut(endpoint) { ByteArrayOutputStream() }
            if (buffer.size() + bytes.size > LIMIT) { parts.remove(endpoint); client.disconnectFromEndpoint(endpoint); return }
            buffer.write(bytes, 1, bytes.size - 1)
            if (bytes[0].toInt() == 0) {
                parts.remove(endpoint)
                runCatching { handle(id, JSONObject(buffer.toString("UTF-8"))) }
            }
        }
        override fun onPayloadTransferUpdate(endpoint: String, update: PayloadTransferUpdate) {}
    }

    /** Sends one message, cut into pieces when it is bigger than a single payload. */
    private fun send(id: String, message: JSONObject): Boolean {
        val endpoint = online[id] ?: return false
        val data = message.toString().toByteArray()
        var from = 0
        while (from < data.size) {
            val to = minOf(from + CHUNK, data.size)
            val piece = ByteArray(to - from + 1)
            piece[0] = if (to == data.size) 0 else 1
            data.copyInto(piece, 1, from, to)
            client.sendPayload(endpoint, Payload.fromBytes(piece))
            from = to
        }
        return true
    }

    private fun msg(type: String) = JSONObject().put("t", type)

    private fun picture(path: String, max: Int, quality: Int): String {
        if (path.isEmpty()) return ""
        val bitmap = loadBitmap(path, max) ?: return ""
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun savePicture(data: String, name: String, limit: Int): String {
        if (data.isEmpty() || data.length > limit) return ""
        return runCatching {
            val f = File(app.filesDir, name)
            f.writeBytes(Base64.decode(data, Base64.DEFAULT))
            f.absolutePath
        }.getOrDefault("")
    }

    private fun helloMessage(): JSONObject {
        val c = store.card
        val o = msg("hello").put("name", c.name).put("g", store.gender).put("tags", store.interests.joinToString(","))
            .put("vibe", c.vibe).put("c", JSONArray(c.bgColors)).put("n", c.bgCount).put("full", store.fullCard)
            .put("av", picture(c.photo, 240, 75))
        store.plan?.let { o.put("plan", JSONObject().put("m", it.movie).put("th", it.theatre).put("tm", it.time).put("who", it.who)) }
        return o
    }

    private fun postMessage(p: Post) = msg("post").put("id", p.id).put("x", p.text).put("k", p.link)
        .put("phs", JSONArray(p.photo.split("|").filter { it.isNotEmpty() }.take(3).map { picture(it, 1080, 72) }))
        .put("cm", store.commentsJson(store.comments["me:${p.id}"].orEmpty()))

    /** Tells everyone connected about a change to the profile, settings or show plan. */
    fun hello() {
        if (!running || online.isEmpty()) return
        val m = helloMessage()
        online.keys.toList().forEach { send(it, m) }
    }

    fun share(p: Post) {
        Cloud.push(p)
        if (online.isEmpty()) return
        val m = postMessage(p)
        online.keys.toList().filter(::maySee).forEach { send(it, m) }
    }

    /** A private account hands its posts to accepted people only, nearby as well. */
    private fun maySee(id: String) = !Cloud.locallyPrivate() || id in store.accepted || id in store.friends

    fun unshare(postId: Long) { Cloud.unpost(postId); online.keys.toList().forEach { send(it, msg("unpost").put("id", postId)) } }
    fun like(to: String, postId: Long, on: Boolean) { if (Cloud.isCloud(to)) Cloud.like(to, postId, on) else send(to, msg("like").put("id", postId).put("on", on)) }

    fun ask(id: String, kind: String) {
        if (Cloud.isCloud(id)) { Cloud.ask(id, kind); return }
        if (id in asked) return
        if (send(id, msg("ask").put("kind", kind))) asked.add(id)
    }

    fun answer(id: String, yes: Boolean) {
        incoming.removeAll { it.id == id }
        if (Cloud.isCloud(id)) { Cloud.answer(id, yes); return }
        if (!send(id, msg(if (yes) "ok" else "no"))) return
        if (yes) { store.accept(id); openNow = id }
    }

    fun chat(to: String, text: String, photo: String = "", link: String = "") {
        if (Cloud.isCloud(to)) { Cloud.message(to, text, photo, link); return }
        val at = System.currentTimeMillis()
        if (send(to, msg("msg").put("x", text).put("id", at).put("ph", picture(photo, 900, 70)).put("k", link)))
            store.send(to, Msg(true, text, at, photo = photo, link = link))
    }

    /** Lets a person nearby know that their messages were opened. */
    fun saw(to: String) {
        if (Cloud.isCloud(to)) return
        val last = store.chats[to]?.filter { !it.mine }?.maxOfOrNull { it.id } ?: return
        send(to, msg("rcpt").put("d", last).put("s", last))
    }

    fun react(to: String, msgId: Long, emoji: String) {
        if (Cloud.isCloud(to)) { store.react(to, msgId, emoji); return }
        if (send(to, msg("react").put("id", msgId).put("e", emoji))) store.react(to, msgId, emoji)
    }

    private fun sendComments(postId: Long) {
        val m = msg("comments").put("id", postId).put("cm", store.commentsJson(store.comments["me:$postId"].orEmpty()))
        online.keys.toList().forEach { send(it, m) }
    }

    /** A comment is kept by the post's author, who passes the list on to everyone nearby. */
    fun comment(post: Post, text: String): Boolean {
        val name = store.card.name
        if (Cloud.on && (post.mine || Cloud.isCloud(post.authorId))) {
            Cloud.comment(post, text)
            store.setComments(store.key(post), store.comments[store.key(post)].orEmpty() + Comment(name, text))
            if (post.mine) sendComments(post.id)
            return true
        }
        if (post.mine) { store.setComments("me:${post.id}", store.comments["me:${post.id}"].orEmpty() + Comment(name, text)); sendComments(post.id); return true }
        if (!send(post.authorId, msg("comment").put("id", post.id).put("x", text))) return false
        store.setComments(store.key(post), store.comments[store.key(post)].orEmpty() + Comment(name, text))
        return true
    }

    private fun storyMessage(s: Story): JSONObject {
        val song = File(s.song)
        val data = if (s.song.isNotEmpty() && song.length() in 1..4_000_000L) Base64.encodeToString(song.readBytes(), Base64.NO_WRAP) else ""
        return msg("story").put("id", s.id).put("f", s.filter).put("ph", picture(s.photo, 1080, 75)).put("song", data)
    }

    private fun eventMessage(e: Event) = msg("event").put("id", e.id).put("n", e.title).put("o", e.online).put("w", e.where).put("h", e.host).put("v", e.video)

    fun shareStory(s: Story) { Cloud.story(s); if (online.isNotEmpty()) storyMessage(s).let { m -> online.keys.toList().filter(::maySee).forEach { send(it, m) } } }
    fun shareEvent(e: Event) { if (e.open) Cloud.group(e); if (e.open) online.keys.toList().forEach { send(it, eventMessage(e)) } }

    fun friend(id: String) {
        if (Cloud.isCloud(id)) { Cloud.friend(id); return }
        if (id in friendWaiting) {
            if (send(id, msg("friendOk"))) { friendWaiting.remove(id); store.addFriend(id) }
        } else if (send(id, msg("friend"))) friendAsked.add(id)
    }

    fun unfriend(id: String) {
        if (Cloud.isCloud(id)) Cloud.unfriend(id) else store.unfriend(id)
    }

    fun block(id: String) {
        online[id]?.let { client.disconnectFromEndpoint(it); ends.remove(it) }
        online.remove(id); incoming.removeAll { it.id == id }
        if (Cloud.isCloud(id)) Cloud.block(id)
        store.block(id)
    }

    private fun handle(id: String, o: JSONObject) {
        if (id in store.blocked) return
        val type = o.optString("t")
        if (type == "hello") {
            val avatar = o.optString("av")
            val photo = savePicture(avatar, "peer_${id}_${avatar.hashCode()}", 120_000)
            val old = store.peers[id]?.card?.photo.orEmpty()
            if (old.isNotEmpty() && old != photo) File(old).delete()
            val plan = o.optJSONObject("plan")?.let { Plan(it.optString("m").take(60), it.optString("th").take(60), it.optString("tm").take(30), it.optInt("who")) }
            val person = store.personFrom(id, o.put("photo", photo)).copy(plan = plan)
            store.putPeer(person)
            if (greeted.add(id)) store.notify("${person.name} is nearby", "nearby")
            return
        }
        val person = store.peers[id] ?: return
        val trusted = id in store.accepted || id in store.friends
        when (type) {
            "ask" -> if (trusted) { send(id, msg("ok")); store.accept(id) }
                else if (incoming.none { it.id == id } && incoming.size < 5) {
                    incoming.add(Ask(id, o.optString("kind")))
                    store.notify("${person.name} wants to chat", "nearby")
                }
            "ok" -> if (asked.remove(id)) { store.accept(id); openNow = id; store.notify("${person.name} accepted", "chat:$id") }
            "no" -> if (asked.remove(id)) store.notify("${person.name} declined")
            "msg" -> {
                val text = o.optString("x").take(1000)
                val mid = o.optLong("id")
                val photo = if (trusted) savePicture(o.optString("ph"), "chat_${id}_$mid", 700_000) else ""
                if (trusted && (text.isNotBlank() || photo.isNotEmpty())) {
                    store.send(id, Msg(false, text, id = mid, photo = photo, link = o.optString("k").take(300)))
                    send(id, msg("rcpt").put("d", mid).put("s", if (reading == id && foreground) mid else 0L))
                    if (reading != id) store.notify("New message from ${person.name}", "chat:$id", keep = false)
                }
            }
            "rcpt" -> if (trusted) store.receipt(id, o.optLong("d"), o.optLong("s"))
            "friend" -> if (trusted && id !in store.friends) {
                if (friendAsked.remove(id)) { send(id, msg("friendOk")); store.addFriend(id) }
                else if (id !in friendWaiting) { friendWaiting.add(id); store.notify("${person.name} sent a friend request") }
            }
            "friendOk" -> if (friendAsked.remove(id)) store.addFriend(id)
            "post" -> {
                val postId = o.optLong("id")
                if (postId <= 0) return
                val list = o.optJSONArray("phs") ?: JSONArray()
                val photo = List(minOf(list.length(), 3)) { savePicture(list.optString(it), "rpost_${id}_${postId}_$it", 700_000) }.filter { it.isNotEmpty() }.joinToString("|")
                o.optJSONArray("cm")?.let { store.setComments("$id:$postId", store.commentsFrom(it)) }
                val text = o.optString("x").take(280)
                val link = o.optString("k").take(300)
                if (text.isNotEmpty() || photo.isNotEmpty() || link.isNotEmpty())
                    store.addRemotePost(Post(postId, person.name, text, photo, authorId = id, link = link))
            }
            "react" -> if (trusted) store.react(id, o.optLong("id"), o.optString("e").take(4))
            "story" -> {
                val sid = o.optLong("id")
                if (sid <= 0 || sid < System.currentTimeMillis() - 86_400_000L || store.stories.any { it.id == sid && it.authorId == id }) return
                val photo = savePicture(o.optString("ph"), "story_${id}_$sid", 900_000)
                if (photo.isNotEmpty()) store.addStory(Story(sid, id, person.name, photo, savePicture(o.optString("song"), "song_${id}_$sid", 5_500_000), filter = o.optInt("f")))
            }
            "event" -> {
                val title = o.optString("n").take(60)
                if (title.isNotBlank()) store.addEvent(Event(o.optString("id").take(20), title, o.optBoolean("o"), o.optString("w").take(200), person.name, video = o.optBoolean("v")))
            }
            "comment" -> {
                val postId = o.optLong("id")
                val text = o.optString("x").take(200)
                if (text.isBlank() || store.posts.none { it.mine && it.id == postId }) return
                store.setComments("me:$postId", store.comments["me:$postId"].orEmpty() + Comment(person.name, text))
                store.notify("${person.name} commented on your post")
                sendComments(postId)
            }
            "comments" -> o.optJSONArray("cm")?.let { store.setComments("$id:${o.optLong("id")}", store.commentsFrom(it)) }
            "unpost" -> store.posts.firstOrNull { it.authorId == id && it.id == o.optLong("id") }?.let { store.removePost(it) }
            "like" -> store.remoteLike(o.optLong("id"), id, o.optBoolean("on"))
        }
    }
}
