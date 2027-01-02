// Second Worker over the same D1: message keys, encrypted chat, in-app call signalling and the demo accounts.
function main() {
const json = (o, status = 200) => new Response(JSON.stringify(o), { status, headers: { "content-type": "application/json" } });
const str = (v, max) => typeof v === "string" ? v.slice(0, max) : "";
const hex = b => [...new Uint8Array(b)].map(x => x.toString(16).padStart(2, "0")).join("");
const sha = async s => hex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s)));
const q = (env, sql, ...a) => env.DB.prepare(sql).bind(...a);
const friends = async (env, a, b) => !!await q(env, "SELECT 1 x FROM links WHERE a=min(?1,?2) AND b=max(?1,?2) AND state=1", a, b).first();

// Wakes the other phone through Firebase. Only the kind is sent; the phone then fetches and decrypts by itself.
let pass = { token: "", until: 0 };
const b64 = d => btoa(typeof d === "string" ? d : String.fromCharCode(...new Uint8Array(d))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const note = (env, n) => q(env, "INSERT OR REPLACE INTO rates(k,n,at) VALUES('fcm',?,?)", n, Date.now()).run();
async function access(env, key) {
  const now = Math.floor(Date.now() / 1000);
  if (pass.token && now < pass.until) return pass.token;
  const head = b64(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claim = b64(JSON.stringify({ iss: key.client_email, scope: "https://www.googleapis.com/auth/firebase.messaging", aud: "https://oauth2.googleapis.com/token", iat: now, exp: now + 3600 }));
  const der = Uint8Array.from(atob(key.private_key.replace(/-----[^-]+-----/g, "").replace(/\s+/g, "")), c => c.charCodeAt(0));
  const sign = await crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", sign, new TextEncoder().encode(head + "." + claim));
  const r = await fetch("https://oauth2.googleapis.com/token", { method: "POST", headers: { "content-type": "application/x-www-form-urlencoded" },
    body: "grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer&assertion=" + head + "." + claim + "." + b64(sig) });
  const j = await r.json();
  if (!j.access_token) throw new Error("no access");
  pass = { token: j.access_token, until: now + 3000 };
  return pass.token;
}
// [show] is drawn by the phone itself, even when Moments is closed. It never carries the words of a message.
async function push(env, to, kind, show) {
  if (!env.FCM_KEY) return;
  try {
    const rows = (await q(env, "SELECT token FROM pushes WHERE uid=? LIMIT 3", to).all()).results;
    if (!rows.length) return;
    const key = JSON.parse(env.FCM_KEY), auth = "Bearer " + await access(env, key);
    for (const row of rows) {
      const send = message => fetch("https://fcm.googleapis.com/v1/projects/" + key.project_id + "/messages:send", { method: "POST",
        headers: { authorization: auth, "content-type": "application/json" }, body: JSON.stringify({ message: { token: row.token, ...message } }) });
      const ttl = kind === "call" ? "30s" : "86400s";
      let r;
      if (show) r = await send({ notification: { title: show.title, body: show.body }, data: { t: kind, go: show.go },
        android: { priority: "HIGH", ttl, notification: { channel_id: show.channel, tag: show.tag, icon: "ic_note", color: "#FF6F91" } } });
      // A second, silent one wakes the app, if the phone allows it, to fetch the real content.
      const quiet = await send({ data: { t: kind }, android: { priority: "HIGH", ttl } });
      r = r || quiet;
      if (r.status === 404) await q(env, "DELETE FROM pushes WHERE token=?", row.token).run();
      await note(env, r.status);
    }
  } catch (e) { await note(env, 0); }
}

// Phones are woken after the answer has gone back, so that sending stays quick.
const later = (ctx, work) => ctx ? ctx.waitUntil(work) : work;

const nameOf = async (env, id) => (await q(env, "SELECT name FROM users WHERE id=?", id).first())?.name || "Someone";

// What to show for something another person did, only if it really happened.
async function told(env, me, to, what) {
  const sql = { like: "SELECT 1 x FROM likes WHERE owner=?2 AND uid=?1", comment: "SELECT 1 x FROM comments WHERE owner=?2 AND uid=?1",
    follow: "SELECT 1 x FROM follows WHERE uid=?1 AND other=?2", ask: "SELECT 1 x FROM links WHERE a=min(?1,?2) AND b=max(?1,?2) AND state=0",
    friend: "SELECT 1 x FROM links WHERE a=min(?1,?2) AND b=max(?1,?2) AND state=1" }[what];
  if (!sql || !await q(env, sql, me, to).first()) return null;
  const name = await nameOf(env, me);
  if (what === "ask" || what === "friend") {
    if (await q(env, "SELECT 1 x FROM mutes WHERE uid=? AND other=?", to, me).first()) return null;
    const body = name + (what === "ask" ? " wants to chat with you" : " sent a friend request");
    return { title: "✈ Moments", body, tag: what === "ask" ? body : "chat:c_" + me, channel: "orbit", go: what === "ask" ? "nearby" : "chat:c_" + me };
  }
  const body = name + { like: " liked your post", comment: " commented on your post", follow: " started following you" }[what];
  return { title: "✦ Moments", body, tag: what === "comment" ? "comment:" + name : body, channel: "social", go: "activity" };
}

const locked = async (env, me, other) => !!await q(env, "SELECT 1 x FROM privates p WHERE p.uid=?2 AND NOT EXISTS(SELECT 1 FROM links k WHERE k.a=min(?1,?2) AND k.b=max(?1,?2) AND k.state=1)", me, other).first();
// A rejected selfie is kept for a month, so the team can answer "why", then erased.
const forget = env => q(env, "UPDATE reviews SET photo='' WHERE state=3 AND photo!='' AND at<?", Date.now() - 30 * 86400000).run();

const log = (env, uid, what) => q(env, "INSERT INTO history(uid,field,old,new,at) VALUES(?,'status','',?,?)", uid, what, Date.now()).run();

// The team's word on an account. A rejected one may try again as often as it likes.
async function judge(env, me, uid, ok, reason) {
  if (!await q(env, "SELECT 1 x FROM users WHERE id=?", uid).first()) return;
  const now = Date.now(), by = await q(env, "SELECT username FROM users WHERE id=?", me).first();
  await env.DB.batch([
    ok ? q(env, "INSERT OR REPLACE INTO reviews(uid,state,photo,at) VALUES(?,1,'',?)", uid, now)
      : q(env, "INSERT INTO reviews(uid,state,photo,at) VALUES(?1,3,'',?2) ON CONFLICT(uid) DO UPDATE SET state=3,at=?2", uid, now),
    ok ? q(env, "INSERT OR REPLACE INTO verified(uid,at) VALUES(?,?)", uid, now) : q(env, "DELETE FROM verified WHERE uid=?", uid),
    ok ? q(env, "DELETE FROM strikes WHERE uid=?", uid) : q(env, "INSERT OR REPLACE INTO strikes(uid,at,reason) VALUES(?,?,?)", uid, now, reason || "")]);
  await q(env, "DELETE FROM flags WHERE uid=?", uid).run();
  await log(env, uid, (ok ? "Approved by @" : "Rejected by @") + (by ? by.username : me) + (!ok && reason ? ": " + reason : ""));
}

const api = {
  async key(env, me, b) {
    const pub = str(b.pub, 200);
    if (/^[A-Za-z0-9+/=]{80,200}$/.test(pub)) await q(env, "INSERT INTO keys(uid,pub) VALUES(?1,?2) ON CONFLICT(uid) DO UPDATE SET pub=?2", me, pub).run();
    const of = Number(b.of) || me;
    const k = await q(env, "SELECT pub FROM keys WHERE uid=?", of).first();
    const u = await q(env, "SELECT visible,full FROM users WHERE id=?", me).first();
    return json({ pub: k ? k.pub : "", visible: !!u.visible, full: !!u.full });
  },
  async message(env, me, b, ctx) {
    const to = Number(b.to) || 0, text = str(b.text, 7000), media = str(b.media, 32);
    if (!await friends(env, me, to)) return json({ error: "They have not accepted your request" }, 403);
    if (!text.startsWith("e1:") || (media && !/^[0-9a-f]{32}$/.test(media))) return json({ error: "Bad message" }, 400);
    const at = Date.now();
    await q(env, "INSERT INTO messages(sender,recipient,text,link,media,at) VALUES(?,?,?,'',?,?)", me, to, text, media, at).run();
    const muted = await q(env, "SELECT 1 x FROM mutes WHERE uid=? AND other=?", to, me).first();
    await later(ctx, push(env, to, "sync", muted ? null : { title: "💬 " + await nameOf(env, me), body: "Sent you a message", tag: "chat:c_" + me, channel: "messages", go: "chat:c_" + me }));
    return json({ at });
  },
  async signal(env, me, b, ctx) {
    const to = Number(b.to) || 0, type = str(b.type, 8), call = str(b.call, 32), data = str(b.data, 30000);
    if (!await friends(env, me, to)) return json({ error: "Calls work after your request is accepted" }, 403);
    if (!["offer", "answer", "end"].includes(type) || !/^[a-z0-9]{8,32}$/.test(call)) return json({ error: "Bad call" }, 400);
    await q(env, "DELETE FROM signals WHERE at<?", Date.now() - 120000).run();
    await q(env, "INSERT INTO signals(sender,recipient,call,type,video,data,at) VALUES(?,?,?,?,?,?,?)", me, to, call, type, b.video ? 1 : 0, data, Date.now()).run();
    // The phone draws the ringing line itself, so it shows even when Moments is closed.
    if (type === "offer") await later(ctx, push(env, to, "call", { title: "📞 " + await nameOf(env, me) + " is calling", body: (b.video ? "Video" : "Voice") + " call • tap to answer", tag: "call", channel: "calls2", go: "chat:c_" + me }));
    // Given up before it was picked up: the ringing line turns into a missed call.
    else if (type === "end" && await q(env, "SELECT 1 x FROM signals o WHERE o.call=? AND o.sender=? AND o.type='offer' AND NOT EXISTS(SELECT 1 FROM signals a WHERE a.call=o.call AND a.type='answer')", call, me).first())
      await later(ctx, push(env, to, "call", { title: "📵 Missed call", body: "From " + await nameOf(env, me), tag: "call", channel: "messages", go: "chat:c_" + me }));
    return json({});
  },
  // A call rings for 45 seconds unless it is ended or answered.
  async ring(env, me) {
    const r = await q(env, `SELECT s.sender,s.call,s.video,u.name FROM signals s JOIN users u ON u.id=s.sender WHERE s.recipient=?1 AND s.type='offer' AND s.at>?2
      AND NOT EXISTS(SELECT 1 FROM signals e WHERE e.call=s.call AND e.type IN ('end','answer')) ORDER BY s.id DESC LIMIT 1`, me, Date.now() - 45000).first();
    return json(r ? { from: r.sender, call: r.call, video: !!r.video, name: r.name } : {});
  },
  async take(env, me, b) {
    const rows = (await q(env, "SELECT type,data FROM signals WHERE recipient=? AND call=? ORDER BY id", me, str(b.call, 32)).all()).results;
    return json({ signals: rows });
  },
  // Keeps someone who chose to be shown on the Near me list while the app is closed.
  async beat(env, me) { await q(env, "UPDATE users SET seen=? WHERE id=? AND visible=1", Date.now(), me).run(); return json({}); },
  async seen(env, me, b) {
    const owner = Number(b.owner) || 0, cid = Number(b.id) || 0, react = str(b.react, 8);
    if (owner !== me && await q(env, "SELECT 1 x FROM stories WHERE uid=? AND cid=?", owner, cid).first())
      await q(env, "INSERT INTO views(owner,cid,uid,react,at) VALUES(?1,?2,?3,?4,?5) ON CONFLICT(owner,cid,uid) DO UPDATE SET react=CASE WHEN ?4='' THEN react ELSE ?4 END", owner, cid, me, react, Date.now()).run();
    return json({});
  },
  // Only the person who posted a moment can ask who saw it.
  async views(env, me, b) {
    const rows = (await q(env, "SELECT u.name,v.react FROM views v JOIN users u ON u.id=v.uid WHERE v.owner=? AND v.cid=? ORDER BY v.at DESC LIMIT 100", me, Number(b.id) || 0).all()).results;
    return json({ views: rows });
  },
  async storyx(env, me, b) {
    const cid = Number(b.id) || 0, gif = str(b.gif, 32), song = str(b.song, 500);
    if ((gif && !/^[0-9a-f]{32}$/.test(gif)) || (song && !song.startsWith("https://"))) return json({ error: "Bad moment" }, 400);
    await q(env, "DELETE FROM storyx WHERE at<?", Date.now() - 86400000).run();
    await q(env, "INSERT OR REPLACE INTO storyx(uid,cid,gif,x,y,song,at) VALUES(?,?,?,?,?,?,?)", me, cid, gif, Number(b.x) || 0, Number(b.y) || 0, song, Date.now()).run();
    return json({});
  },
  async stories(env) {
    return json({ stories: (await q(env, "SELECT uid,cid,gif,x,y,song FROM storyx WHERE at>? ORDER BY at DESC LIMIT 60", Date.now() - 86400000).all()).results });
  },
  // The song on an ID card: set mine, or read someone's.
  async card(env, me, b) {
    if (typeof b.url === "string") {
      const url = str(b.url, 500);
      if (url && !url.startsWith("https://")) return json({ error: "Bad song" }, 400);
      await q(env, "INSERT OR REPLACE INTO songs(uid,url,title) VALUES(?,?,?)", me, url, str(b.title, 100)).run();
    }
    const r = await q(env, "SELECT url,title FROM songs WHERE uid=?", Number(b.of) || me).first();
    return json(r || { url: "", title: "" });
  },
  // The layout of an ID card, so that others see it as its owner made it.
  async design(env, me, b) {
    if (/^[0-9a-f]{32}$/.test(str(b.media, 32))) {
      const old = await q(env, "SELECT media FROM designs WHERE uid=?", me).first();
      await q(env, "INSERT OR REPLACE INTO designs(uid,media) VALUES(?,?)", me, b.media).run();
      if (old && old.media !== b.media) await q(env, "DELETE FROM media WHERE id=? AND uid=?", old.media, me).run();
    }
    const of = Number(b.of) || me;
    if (of !== me && await locked(env, me, of)) return json({ media: "" });
    const r = await q(env, "SELECT media FROM designs WHERE uid=?", of).first();
    return json({ media: r ? r.media : "" });
  },
  // A private account shows posts, moments and card only to people whose chat request is accepted.
  async privacy(env, me, b) {
    if (b.on === true) await q(env, "INSERT OR IGNORE INTO privates(uid) VALUES(?)", me).run();
    if (b.on === false) await q(env, "DELETE FROM privates WHERE uid=?", me).run();
    return json({ on: !!await q(env, "SELECT 1 x FROM privates WHERE uid=?", me).first() });
  },
  async unfriend(env, me, b) {
    await q(env, "DELETE FROM links WHERE a=min(?1,?2) AND b=max(?1,?2)", me, Number(b.to) || 0).run();
    return json({});
  },
  async token(env, me, b) {
    const t = str(b.token, 300);
    if (b.off) await q(env, "DELETE FROM pushes WHERE uid=?", me).run();
    else if (t) await q(env, "INSERT OR REPLACE INTO pushes(token,uid) VALUES(?,?)", t, me).run();
    if (Array.isArray(b.muted)) await env.DB.batch([q(env, "DELETE FROM mutes WHERE uid=?", me),
      ...b.muted.slice(0, 200).map(Number).filter(n => n > 0).map(n => q(env, "INSERT OR IGNORE INTO mutes(uid,other) VALUES(?,?)", me, n))]);
    return json({});
  },
  // For requests, likes and comments, which are saved by the other Worker.
  // How far the other person has received and read my messages. Only times are kept, never words.
  async receipt(env, me, b, ctx) {
    const from = Number(b.from) || 0, now = Date.now();
    const seen = Math.min(Math.max(Number(b.seen) || 0, 0), now);
    const got = Math.max(Math.min(Math.max(Number(b.delivered) || 0, 0), now), seen);
    if (!got || !await friends(env, me, from)) return json({});
    const old = await q(env, "SELECT delivered,seen FROM receipts WHERE sender=? AND recipient=?", from, me).first();
    if (old && old.delivered >= got && old.seen >= seen) return json({});
    await q(env, "INSERT INTO receipts(sender,recipient,delivered,seen) VALUES(?1,?2,?3,?4) ON CONFLICT(sender,recipient) DO UPDATE SET delivered=max(delivered,?3), seen=max(seen,?4)", from, me, got, seen).run();
    await later(ctx, push(env, from, "seen"));
    return json({});
  },

  // A woken phone says at once that what is waiting for it has arrived, before opening anything.
  async got(env, me, b, ctx) {
    const rows = (await q(env, `SELECT m.sender, max(m.at) at FROM messages m LEFT JOIN receipts r ON r.sender=m.sender AND r.recipient=m.recipient
      WHERE m.recipient=?1 AND NOT EXISTS(SELECT 1 FROM blocks x WHERE (x.uid=?1 AND x.other=m.sender) OR (x.uid=m.sender AND x.other=?1))
      GROUP BY m.sender HAVING max(m.at)>COALESCE(max(r.delivered),0) LIMIT 10`, me).all()).results;
    for (const row of rows) {
      await q(env, "INSERT INTO receipts(sender,recipient,delivered,seen) VALUES(?1,?2,?3,0) ON CONFLICT(sender,recipient) DO UPDATE SET delivered=max(delivered,?3)", row.sender, me, row.at).run();
      await later(ctx, push(env, row.sender, "seen"));
    }
    return json({});
  },

  async receipts(env, me) {
    const r = await q(env, "SELECT recipient id, delivered, seen FROM receipts WHERE sender=?", me).all();
    return json({ receipts: r.results });
  },

  // Who liked my posts and who follows me.
  async activity(env, me) {
    const clear = "NOT EXISTS(SELECT 1 FROM blocks b WHERE (b.uid=?1 AND b.other=u.id) OR (b.uid=u.id AND b.other=?1))";
    const likes = await q(env, "SELECT l.cid, u.id uid, u.name FROM likes l JOIN users u ON u.id=l.uid WHERE l.owner=?1 AND l.uid<>?1 AND " + clear + " LIMIT 300", me).all();
    const follows = await q(env, "SELECT u.id uid, u.name FROM follows f JOIN users u ON u.id=f.uid WHERE f.other=?1 AND " + clear + " LIMIT 300", me).all();
    return json({ likes: likes.results, follows: follows.results });
  },

  async pushtest(env, me) {
    const phones = (await q(env, "SELECT count(*) n FROM pushes WHERE uid=?", me).first()).n;
    await q(env, "DELETE FROM rates WHERE k='fcm'").run();
    const body = "Notifications are working on this phone";
    await push(env, me, "test", { title: "✦ Moments", body, tag: body, channel: "social", go: "activity" });
    const last = await q(env, "SELECT n FROM rates WHERE k='fcm'").first();
    return json({ phones, status: last ? last.n : -1 });
  },

  async poke(env, me, b) {
    const to = Number(b.to) || 0;
    const blocked = await q(env, "SELECT 1 x FROM blocks WHERE (uid=?1 AND other=?2) OR (uid=?2 AND other=?1)", me, to).first();
    if (to && to !== me && !blocked) await push(env, to, b.kind === "feed" ? "feed" : "sync", await told(env, me, to, b.what));
    return json({});
  },
  // A live check on the phone, then one selfie for the team to look at.
  async verified(env, me, b) {
    // Cheating at the check shows as "Not verified" until a real one passes.
    if (b.fail === true) {
      await q(env, "INSERT INTO reviews(uid,state,photo,at) VALUES(?1,3,'',?2) ON CONFLICT(uid) DO UPDATE SET state=3,at=?2 WHERE state NOT IN (1,2)", me, Date.now()).run();
      await log(env, me, "Live check failed (looked fake)");
    }
    // Every badge is given by a person: each selfie waits for the team, whoever sends it.
    const selfie = str(b.selfie, 38000);
    if (b.pass === true && /^[A-Za-z0-9+/=]{1000,}$/.test(selfie)) {
      await q(env, "INSERT INTO reviews(uid,state,photo,at) VALUES(?1,2,?2,?3) ON CONFLICT(uid) DO UPDATE SET state=2,photo=?2,at=?3 WHERE state!=1", me, selfie, Date.now()).run();
      const body = await nameOf(env, me) + " is waiting for approval";
      for (const t of (await q(env, "SELECT uid FROM admins LIMIT 10").all()).results)
        await push(env, t.uid, "sync", { title: "New selfie to check", body, tag: "review:" + me, channel: "social", go: "review" });
    }
    const ok = !!await q(env, "SELECT 1 x FROM verified WHERE uid=?", me).first();
    const r = await q(env, "SELECT state FROM reviews WHERE uid=?", me).first();
    const admin = !!await q(env, "SELECT 1 x FROM admins WHERE uid=?", me).first();
    const why = r && r.state === 3 ? await q(env, "SELECT reason FROM strikes WHERE uid=?", me).first() : null;
    return json({ ok, woman: true, state: r ? r.state : 0, admin, reason: why ? why.reason : "" });
  },
  // A new @username. The password is tied to the name, so it is sealed again.
  async rename(env, me, b) {
    const no = (error, s = 400) => json({ error }, s);
    const sha = async s => Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s))), x => x.toString(16).padStart(2, "0")).join("");
    if (!await tries(env, "rename:" + me, 8, 3600000)) return no("Too many tries. Please wait and try again.");
    const username = str(b.username, 20).trim().toLowerCase(), pass = str(b.pass, 64), next = str(b.next, 64);
    if (!/^[a-z0-9_.]{3,20}$/.test(username)) return no("ID: 3-20 letters, numbers, _ or .");
    const u = await q(env, "SELECT salt,pass FROM users WHERE id=?", me).first();
    if (!u || !/^[0-9a-f]{64}$/.test(next) || await sha(u.salt + pass) !== u.pass) return no("Wrong password");
    if (await q(env, "SELECT 1 x FROM users WHERE username=? AND id!=?", username, me).first()) return no("That ID is taken", 409);
    await q(env, "UPDATE users SET username=?, pass=? WHERE id=?", username, await sha(u.salt + next), me).run();
    return json({ username });
  },
  // Badge and username: 1 verified, 2 waiting for review, 3 failed, 0 not checked.
  async badges(env, me, b) {
    const out = {};
    for (const id of (Array.isArray(b.ids) ? b.ids : []).slice(0, 10).map(Number)) {
      const u = await q(env, "SELECT u.username, u.gender, v.uid v, r.state FROM users u LEFT JOIN verified v ON v.uid=u.id LEFT JOIN reviews r ON r.uid=u.id WHERE u.id=?", id || 0).first();
      if (!u) continue;
      const woman = u.gender === "Woman";
      out[id] = { username: u.username, woman, state: u.state || (u.v ? 1 : 0), locked: id !== me && await locked(env, me, id) };
    }
    return json(out);
  },
  async queue(env, me, b) {
    if (!await q(env, "SELECT 1 x FROM admins WHERE uid=?", me).first()) return json({ error: "Not allowed" }, 403);
    // The team app asks only how many are waiting.
    if (b.count === true) return json(await q(env, "SELECT count(*) n, coalesce(max(at),0) at FROM (SELECT at FROM reviews WHERE state=2 AND photo!='' UNION ALL SELECT at FROM flags)").first());
    const rows = (await q(env, "SELECT r.uid, u.name, u.username, u.gender, r.at, r.photo, m.email FROM reviews r JOIN users u ON u.id=r.uid LEFT JOIN mails m ON m.uid=u.id WHERE r.state=2 AND r.photo!='' ORDER BY r.at LIMIT 10").all()).results;
    // Verified accounts that changed their name or picture since. Nothing happens to them unless the team says so.
    const flags = (await q(env, "SELECT f.uid, f.was, f.at, u.name, u.username, u.gender, u.photo, m.email FROM flags f JOIN users u ON u.id=f.uid LEFT JOIN mails m ON m.uid=u.id ORDER BY f.at LIMIT 10").all()).results;
    for (const f of flags) {
      const m = f.photo ? await q(env, "SELECT data FROM media WHERE id=?", f.photo).first() : null;
      const bytes = m ? new Uint8Array(m.data) : [];
      let s = "";
      for (let i = 0; i < bytes.length; i += 8192) s += String.fromCharCode(...bytes.subarray(i, i + 8192));
      f.photo = btoa(s);
    }
    return json({ list: rows, flags });
  },
  // The picture is erased the moment a decision is made.
  async decide(env, me, b) {
    if (!await q(env, "SELECT 1 x FROM admins WHERE uid=?", me).first()) return json({ error: "Not allowed" }, 403);
    const uid = Number(b.uid) || 0;
    if (await q(env, "SELECT 1 x FROM reviews WHERE uid=? AND state=2", uid).first()) await judge(env, me, uid, b.ok === true, str(b.reason, 200));
    return json({});
  },
  // Email check by a 6 digit code. Stays off until the mail script's address and password are set.
  async mail(env, me, b) {
    const on = !!(env.OTP_URL && env.OTP_SECRET), now = Date.now(), no = error => json({ error }, 400);
    const hash = async c => Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(me + ":" + c))), x => x.toString(16).padStart(2, "0")).join("");
    const row = await q(env, "SELECT * FROM mails WHERE uid=?", me).first();
    if (row && row.ok) return json({ on, ok: true });
    if (!on) return json({ on, ok: false });
    const email = str(b.email, 120).trim().toLowerCase(), code = str(b.code, 6);
    const taken = async e => !!await q(env, "SELECT 1 x FROM mails WHERE email=? AND ok=1 AND uid!=?", e, me).first();
    if (email) {
      if (!/^[^\s@]+@[^\s@]+\.[a-z]{2,}$/.test(email)) return no("Enter a real email address");
      if (await taken(email)) return no("That email already has an account");
      if (row && now - row.at < 60000) return no("Wait a minute before asking again");
      const today = row && now - row.day < 86400000;
      if (today && row.n >= 5) return no("Too many codes today. Try tomorrow.");
      const fresh = String(100000 + crypto.getRandomValues(new Uint32Array(1))[0] % 900000);
      let why = "";
      const url = env.OTP_URL.trim();
      if (!/^https:\/\/script\.google\.com\/macros\/s\/[\w-]+\/exec$/.test(url)) why = "OTP_URL is not the /exec web app link";
      else try {
        const r = await fetch(url, { method: "POST", body: JSON.stringify({ secret: env.OTP_SECRET.trim(), to: email, code: fresh }) }), t = await r.text();
        if (!t.includes('"ok":true')) why = t.includes('"ok":false') ? "OTP_SECRET does not match SECRET in the script" : "the script answered " + r.status + " (access must be Anyone, and allowed)";
      } catch (e) { why = "the script could not be reached"; }
      if (why) return no("Could not send the mail: " + why);
      await q(env, "INSERT OR REPLACE INTO mails(uid,email,ok,code,exp,tries,at,day,n) VALUES(?,?,0,?,?,0,?,?,?)", me, email, await hash(fresh), now + 600000, now, today ? row.day : now, today ? row.n + 1 : 1).run();
      return json({ on, ok: false, sent: true });
    }
    if (!code) return json({ on, ok: false });
    if (!row || now > row.exp || row.tries >= 5) return no("That code has expired. Ask for a new one.");
    if (await hash(code) !== row.code) {
      await q(env, "UPDATE mails SET tries=tries+1 WHERE uid=?", me).run();
      return no("Wrong code");
    }
    if (await taken(row.email)) return no("That email already has an account");
    await q(env, "UPDATE mails SET ok=1, code='' WHERE uid=?", me).run();
    return json({ on, ok: true });
  },
  // Someone is around: wakes a few shown people close by, so their phones can look. No place is ever sent.
  async near(env, me) {
    const m = await q(env, "SELECT lat,lon,visible FROM users WHERE id=?", me).first(), now = Date.now();
    if (!m || !m.visible || m.lat === null) return json({});
    const last = await q(env, "SELECT at FROM rates WHERE k=?", "near:" + me).first();
    if (last && now - last.at < 1800000) return json({});
    await q(env, "INSERT OR REPLACE INTO rates(k,n,at) VALUES(?,1,?)", "near:" + me, now).run();
    const d = 11.5 / 111, w = d / Math.max(0.1, Math.cos(m.lat * Math.PI / 180));
    const rows = (await q(env, `SELECT DISTINCT u.id FROM users u JOIN pushes p ON p.uid=u.id WHERE u.id!=?1 AND u.visible=1 AND u.seen>?2 AND u.lat BETWEEN ?3 AND ?4 AND u.lon BETWEEN ?5 AND ?6
      AND NOT EXISTS(SELECT 1 FROM blocks k WHERE (k.uid=?1 AND k.other=u.id) OR (k.uid=u.id AND k.other=?1)) ORDER BY u.seen DESC LIMIT 8`,
      me, now - 86400000, m.lat - d, m.lat + d, m.lon - w, m.lon + w).all()).results;
    const body = await nameOf(env, me) + " is near you";
    for (const r of rows) await push(env, r.id, "near", { title: "✈ Moments", body, tag: body, channel: "orbit", go: "nearby" });
    return json({});
  },
  // The admin dashboard: numbers, selfies waiting, reports and people.
  async admin(env, me, b) {
    const no = () => json({ error: "Not allowed" }, 403);
    if (!await q(env, "SELECT 1 x FROM admins WHERE uid=?", me).first()) return no();
    const uid = Number(b.uid) || 0, cid = Number(b.cid) || 0, all = async (sql, ...a) => (await q(env, sql, ...a).all()).results;
    if (b.act === "selfie") {
      const p = await q(env, "SELECT photo FROM reviews WHERE uid=? AND state IN (2,3)", uid).first();
      return json({ photo: p ? p.photo : "" });
    }
    if (b.act === "photo") {
      const p = await q(env, "SELECT media FROM posts WHERE uid=? AND cid=?", uid, cid).first();
      const m = p && await q(env, "SELECT data FROM media WHERE id=?", p.media.split(",")[0]).first();
      if (!m) return json({ photo: "" });
      const bytes = new Uint8Array(m.data);
      let s = "";
      for (let i = 0; i < bytes.length; i += 8192) s += String.fromCharCode(...bytes.subarray(i, i + 8192));
      return json({ photo: btoa(s) });
    }
    await forget(env);
    const owner = (await q(env, "SELECT username FROM users WHERE id=?", me).first())?.username === "moments";
    if (b.act === "fine") {
      await q(env, "DELETE FROM flags WHERE uid=?", uid).run();
    } else if (b.act === "verify" || b.act === "unverify") {
      await judge(env, me, uid, b.act === "verify", str(b.reason, 200));
    } else if (b.act === "team") {
      // Only the official account chooses who else may open the dashboard.
      if (!owner || uid === me) return no();
      if (b.on === true) await q(env, "INSERT OR IGNORE INTO admins(uid) SELECT id FROM users WHERE id=?", uid).run();
      else await env.DB.batch([q(env, "DELETE FROM admins WHERE uid=?", uid), q(env, "DELETE FROM sessions WHERE uid=?", uid)]);
    } else if (b.act === "dismiss") {
      await q(env, "DELETE FROM reports WHERE other=? AND cid=?", uid, cid).run();
    } else if (b.act === "unpost") {
      const p = await q(env, "SELECT media FROM posts WHERE uid=? AND cid=?", uid, cid).first();
      if (p) for (const m of p.media.split(",")) await q(env, "DELETE FROM media WHERE id=? AND uid=?", m, uid).run();
      await env.DB.batch(["DELETE FROM posts WHERE uid=?1 AND cid=?2", "DELETE FROM likes WHERE owner=?1 AND cid=?2", "DELETE FROM comments WHERE owner=?1 AND cid=?2",
        "DELETE FROM reports WHERE other=?1 AND cid=?2"].map(s => q(env, s, uid, cid)));
    } else if (b.act === "delete") {
      if (await q(env, "SELECT 1 x FROM admins WHERE uid=?", uid).first()) return no();
      await env.DB.batch(["DELETE FROM users WHERE id=?1", "DELETE FROM sessions WHERE uid=?1", "DELETE FROM media WHERE uid=?1", "DELETE FROM posts WHERE uid=?1",
        "DELETE FROM likes WHERE uid=?1 OR owner=?1", "DELETE FROM comments WHERE uid=?1 OR owner=?1", "DELETE FROM stories WHERE uid=?1",
        "DELETE FROM follows WHERE uid=?1 OR other=?1", "DELETE FROM links WHERE a=?1 OR b=?1", "DELETE FROM messages WHERE sender=?1 OR recipient=?1",
        "DELETE FROM groups WHERE uid=?1", "DELETE FROM blocks WHERE uid=?1 OR other=?1", "DELETE FROM reports WHERE uid=?1 OR other=?1"].map(s => q(env, s, uid)));
    }
    const word = str(b.q, 30).toLowerCase().replace(/[%_\\]/g, ""), day = Date.now() - 86400000, filter = str(b.filter, 10);
    const status = "CASE WHEN r.state=3 THEN 'rejected' WHEN r.state=1 OR (r.state IS NULL AND v.uid IS NOT NULL) THEN 'verified' ELSE 'pending' END";
    const changed = "EXISTS(SELECT 1 FROM history h WHERE h.uid=u.id AND h.field!='status')";
    const from = "FROM users u LEFT JOIN reviews r ON r.uid=u.id LEFT JOIN verified v ON v.uid=u.id";
    const counts = await q(env, "SELECT (SELECT count(*) FROM users) users, (SELECT count(*) FROM users WHERE seen>?1) today, (SELECT count(*) FROM posts) posts, "
      + "(SELECT count(*) FROM reports) reports, (SELECT count(*) FROM reviews WHERE state=2 AND photo!='') waiting", day).first();
    for (const row of await all("SELECT " + status + " s, count(*) n " + from + " GROUP BY s")) counts[row.s] = row.n;
    const reports = await all("SELECT r.other uid, r.cid, count(*) n, max(r.reason) reason, u.username, p.text, p.media FROM reports r JOIN users u ON u.id=r.other "
      + "LEFT JOIN posts p ON p.uid=r.other AND p.cid=r.cid GROUP BY r.other, r.cid ORDER BY max(r.at) DESC LIMIT 30");
    const only = filter === "changed" ? changed : ["verified", "pending", "rejected"].includes(filter) ? status + "='" + filter + "'" : "1";
    const users = await all("SELECT u.id, u.username, u.name, m.email, m.ok mailok, " + status + " status, " + changed + " changed, a.uid admin, "
      + "(r.state IN (2,3) AND r.photo!='') selfie, u.gender, u.seen, (SELECT count(*) FROM posts p WHERE p.uid=u.id) posts, "
      + "(SELECT count(*) FROM reports x WHERE x.other=u.id) reports, EXISTS(SELECT 1 FROM privates pv WHERE pv.uid=u.id) private, EXISTS(SELECT 1 FROM pushes ph WHERE ph.uid=u.id) phone " + from + " LEFT JOIN mails m ON m.uid=u.id LEFT JOIN admins a ON a.uid=u.id "
      + "WHERE (u.username LIKE ?1 OR lower(u.name) LIKE ?1 OR lower(m.email) LIKE ?1 OR u.id=?2) AND " + only + " ORDER BY u.id DESC LIMIT 100", "%" + word + "%", Number(word) || 0);
    const history = users.length ? await all("SELECT uid, field, old, new, at FROM history WHERE uid IN (" + users.map(u => Number(u.id)).join(",") + ") ORDER BY id DESC LIMIT 600") : [];
    return json({ counts, reports, users, history, owner, me });
  },
  async ice(env) {
    const plain = [{ urls: ["stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302"] }];
    if (!env.TURN_ID) return json({ iceServers: plain });
    const r = await fetch(`https://rtc.live.cloudflare.com/v1/turn/keys/${env.TURN_ID}/credentials/generate-ice-servers`,
      { method: "POST", headers: { authorization: "Bearer " + env.TURN_SECRET, "content-type": "application/json" }, body: JSON.stringify({ ttl: 7200 }) });
    return json(r.ok ? await r.json() : { iceServers: plain });
  },
};

// Things done before logging in: a forgotten password, and the admin dashboard's own login.
const rand = n => hex(crypto.getRandomValues(new Uint8Array(n)));
async function tries(env, key, max, window) {
  const now = Date.now();
  const r = await q(env, `INSERT INTO rates(k,n,at) VALUES(?1,1,?2) ON CONFLICT(k) DO UPDATE SET
    n=CASE WHEN at<?3 THEN 1 ELSE n+1 END, at=CASE WHEN at<?3 THEN ?2 ELSE at END RETURNING n`, key, now, now - window).first();
  return r.n <= max;
}
const open = {
  // Called by the build after a release: tells every phone once, even with Moments closed. The number is read from GitHub, not from the caller.
  async released(env) {
    const r = await fetch("https://github.com/Nikhilgowtham1411/MOMENTS/releases/latest", { redirect: "manual" });
    const code = Number(((r.headers.get("location") || "").split("/tag/v0.1.")[1] || "")) || 0;
    const row = await q(env, "SELECT n FROM rates WHERE k='released'").first();
    if (!code || (row && row.n >= code)) return json({ sent: 0 });
    await q(env, "INSERT OR REPLACE INTO rates(k,n,at) VALUES('released',?,?)", code, Date.now()).run();
    const who = (await q(env, "SELECT DISTINCT uid FROM pushes LIMIT 20").all()).results;
    for (const w of who) await push(env, w.uid, "update", { title: "✦ New update available", body: "Update when you like. Tap to see.", tag: "update", channel: "social", go: "activity" });
    return json({ sent: who.length });
  },
  async forgot(env, b, ip) {
    const no = error => json({ error }, 400), name = str(b.username, 20).toLowerCase(), code = str(b.code, 6), pass = str(b.pass, 64);
    if (!env.OTP_URL || !env.OTP_SECRET) return no("Password reset is not available yet");
    if (!await tries(env, "forgot:" + ip, 20, 3600000)) return no("Too many tries. Please wait and try again.");
    const u = await q(env, "SELECT u.id, m.email, m.code, m.exp, m.tries, m.at, m.day, m.n FROM users u JOIN mails m ON m.uid=u.id AND m.ok=1 WHERE u.username=?", name).first();
    const code6 = async c => sha(u.id + ":reset:" + c), now = Date.now();
    if (!code) {
      // The same answer whether or not the account exists.
      const today = u && now - u.day < 86400000;
      if (u && now - u.at >= 60000 && !(today && u.n >= 5) && !u.email.endsWith(".invalid")) {
        const fresh = String(100000 + crypto.getRandomValues(new Uint32Array(1))[0] % 900000);
        await q(env, "UPDATE mails SET code=?, exp=?, tries=0, at=?, day=?, n=? WHERE uid=?", await code6(fresh), now + 600000, now, today ? u.day : now, today ? u.n + 1 : 1, u.id).run();
        try { await fetch(env.OTP_URL, { method: "POST", body: JSON.stringify({ secret: env.OTP_SECRET, to: u.email, code: fresh }) }); } catch (e) {}
      }
      return json({ sent: true });
    }
    if (!/^[0-9a-f]{64}$/.test(pass)) return no("Missing details");
    if (!u || !u.code || now > u.exp || u.tries >= 5) return no("That code has expired. Ask for a new one.");
    if (await code6(code) !== u.code) {
      await q(env, "UPDATE mails SET tries=tries+1 WHERE uid=?", u.id).run();
      return no("Wrong code");
    }
    const salt = rand(16);
    await env.DB.batch([q(env, "UPDATE users SET salt=?, pass=? WHERE id=?", salt, await sha(salt + pass), u.id), q(env, "UPDATE mails SET code='' WHERE uid=?", u.id),
      q(env, "DELETE FROM sessions WHERE uid=?", u.id), q(env, "DELETE FROM pushes WHERE uid=?", u.id)]);
    return json({ ok: true });
  },
  async enter(env, b, ip) {
    const name = str(b.username, 20).toLowerCase(), pass = str(b.pass, 64);
    if (!await tries(env, "enter:" + ip, 8, 900000)) return json({ error: "Too many tries. Please wait and try again." }, 429);
    const u = await q(env, "SELECT u.id, u.salt, u.pass FROM users u JOIN admins a ON a.uid=u.id WHERE u.username=?", name).first();
    if (!u || await sha(u.salt + pass) !== u.pass) return json({ error: "Wrong username or password, or not an admin" }, 401);
    const token = rand(32);
    await q(env, "INSERT INTO sessions(token,uid,at) VALUES(?,?,?)", await sha(token), u.id, Date.now()).run();
    return json({ token });
  },
};
// The dashboard page itself is kept in the public repository; it holds no secrets.
async function page() {
  const r = await fetch("https://raw.githubusercontent.com/Nikhilgowtham1411/moments/main/server/admin.html", { cf: { cacheTtl: 60 } });
  return new Response(r.ok ? await r.text() : "Dashboard is not available right now", { status: r.ok ? 200 : 503, headers: { "content-type": "text/html; charset=utf-8",
    "content-security-policy": "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'" } });
}

// Fills the four test accounts once: pictures, posts, and accepted requests between all of them.
async function seed(env) {
  const first = await q(env, "INSERT OR IGNORE INTO rates(k,n,at) VALUES('seed',1,?)", Date.now()).run();
  if (!first.meta.changes) return;
  const base = "https://raw.githubusercontent.com/Nikhilgowtham1411/moments/main/app/src/main/assets/demo/";
  const users = (await q(env, "SELECT id,username FROM users WHERE username IN ('maya','nikhil','maraiah','vijay')").all()).results;
  const add = async (uid, file) => {
    const r = await fetch(base + file);
    if (!r.ok) return "";
    const data = await r.arrayBuffer();
    if (data.byteLength > 1500000) return "";
    const id = hex(crypto.getRandomValues(new Uint8Array(16)));
    await q(env, "INSERT INTO media(id,uid,mime,size,data,at) VALUES(?,?,'image/jpeg',?,?,?)", id, uid, data.byteLength, data, Date.now()).run();
    return id;
  };
  const plan = {
    maya: ["story2.jpg", "Coffee, work and a little peace ☕", "post.jpg", "Movies,Music,Travel", "Chasing good evenings"],
    nikhil: ["train.jpg", "Window seat, good songs, long way home 🚆", "train.jpg", "Movies,Tech,Travel", "Building Moments"],
    maraiah: ["chai.jpg", "Evening chai, anyone?", "chai.jpg", "Food,Music,Cricket", "Chai first, plans later"],
    vijay: ["cinema.jpg", "Two seats left in our row 🍿", "cinema.jpg", "Movies,Gaming,Cricket", "First day first show"],
  };
  let n = 0;
  for (const u of users) {
    const [face, text, pic, tags, vibe] = plan[u.username];
    const avatar = await add(u.id, face), photo = await add(u.id, pic);
    await q(env, "UPDATE users SET photo=?,interests=?,vibe=?,full=1,visible=1,seen=? WHERE id=?", avatar, tags, vibe, Date.now(), u.id).run();
    const moment = await add(u.id, pic);
    if (moment) await q(env, "INSERT OR IGNORE INTO stories(uid,cid,photo,song,filter,at) VALUES(?,?,?,'',?,?)", u.id, Date.now() - n, moment, n % 2, Date.now()).run();
    if (photo) await q(env, "INSERT OR IGNORE INTO posts(uid,cid,text,link,media,at) VALUES(?,?,?,'',?,?)", u.id, Date.now() - 60000 * ++n, text, photo, Date.now() - 60000 * n).run();
  }
  for (const a of users) for (const b of users) if (a.id < b.id)
    await q(env, "INSERT INTO links(a,b,asker,kind,state,friend_a,friend_b,at) VALUES(?,?,?,'hi',1,1,1,?) ON CONFLICT(a,b) DO UPDATE SET state=1,friend_a=1,friend_b=1", a.id, b.id, a.id, Date.now()).run();
}

return {
  async fetch(req, env, ctx) {
    try {
      const path = new URL(req.url).pathname.slice(1);
      if (req.method === "GET" && path === "admin") return await page();
      if (req.method === "POST" && Object.hasOwn(open, path)) {
        const raw = await req.text();
        let b = {};
        try { b = raw.length < 2000 && JSON.parse(raw) || {}; } catch { return json({ error: "Bad request" }, 400); }
        return await open[path](env, b, req.headers.get("cf-connecting-ip") || "local");
      }
      const token = (req.headers.get("authorization") || "").replace("Bearer ", "");
      const me = token && await q(env, "SELECT uid FROM sessions WHERE token=?", await sha(token)).first();
      if (!me) return json({ error: "Please log in again" }, 401);
      await seed(env);
      if (req.method !== "POST") return json({ error: "Not found" }, 404);
      // Encrypted chat photos: the server only ever holds scrambled bytes.
      if (path === "blob") {
        const data = await req.arrayBuffer();
        if (!data.byteLength || data.byteLength > 700000) return json({ error: "File too large" }, 413);
        const used = await q(env, "SELECT COALESCE(SUM(size),0) total, COALESCE(SUM(CASE WHEN uid=? THEN size END),0) mine FROM media", me.uid).first();
        if (used.mine > 30000000 || used.total > 420000000) return json({ error: "Storage is full" }, 507);
        const id = hex(crypto.getRandomValues(new Uint8Array(16)));
        await q(env, "INSERT INTO media(id,uid,mime,size,data,at) VALUES(?,?,'application/octet-stream',?,?,?)", id, me.uid, data.byteLength, data, Date.now()).run();
        return json({ id });
      }
      const text = await req.text();
      if (text.length > 40000) return json({ error: "Too large" }, 413);
      let body = {};
      try { body = JSON.parse(text || "{}") || {}; } catch { return json({ error: "Bad request" }, 400); }
      return Object.hasOwn(api, path) ? await api[path](env, me.uid, body, ctx) : json({ error: "Not found" }, 404);
    } catch (e) {
      console.error(e);
      return json({ error: "Server error" }, 500);
    }
  },
};
}
export default main();
