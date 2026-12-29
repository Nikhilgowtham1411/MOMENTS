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
async function push(env, to, kind) {
  if (!env.FCM_KEY) return;
  try {
    const rows = (await q(env, "SELECT token FROM pushes WHERE uid=? LIMIT 3", to).all()).results;
    if (!rows.length) return;
    const key = JSON.parse(env.FCM_KEY), auth = "Bearer " + await access(env, key);
    for (const row of rows) {
      const r = await fetch("https://fcm.googleapis.com/v1/projects/" + key.project_id + "/messages:send", { method: "POST",
        headers: { authorization: auth, "content-type": "application/json" },
        body: JSON.stringify({ message: { token: row.token, data: { t: kind }, android: { priority: "HIGH", ttl: kind === "call" ? "30s" : "86400s" } } }) });
      if (r.status === 404) await q(env, "DELETE FROM pushes WHERE token=?", row.token).run();
      await note(env, r.status);
    }
  } catch (e) { await note(env, 0); }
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
  async message(env, me, b) {
    const to = Number(b.to) || 0, text = str(b.text, 7000), media = str(b.media, 32);
    if (!await friends(env, me, to)) return json({ error: "They have not accepted your request" }, 403);
    if (!text.startsWith("e1:") || (media && !/^[0-9a-f]{32}$/.test(media))) return json({ error: "Bad message" }, 400);
    await q(env, "INSERT INTO messages(sender,recipient,text,link,media,at) VALUES(?,?,?,'',?,?)", me, to, text, media, Date.now()).run();
    await push(env, to, "sync");
    return json({});
  },
  async signal(env, me, b) {
    const to = Number(b.to) || 0, type = str(b.type, 8), call = str(b.call, 32), data = str(b.data, 30000);
    if (!await friends(env, me, to)) return json({ error: "Calls work after your request is accepted" }, 403);
    if (!["offer", "answer", "end"].includes(type) || !/^[a-z0-9]{8,32}$/.test(call)) return json({ error: "Bad call" }, 400);
    await q(env, "DELETE FROM signals WHERE at<?", Date.now() - 120000).run();
    await q(env, "INSERT INTO signals(sender,recipient,call,type,video,data,at) VALUES(?,?,?,?,?,?,?)", me, to, call, type, b.video ? 1 : 0, data, Date.now()).run();
    if (type === "offer") await push(env, to, "call");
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
    const r = await q(env, "SELECT media FROM designs WHERE uid=?", Number(b.of) || me).first();
    return json({ media: r ? r.media : "" });
  },
  async unfriend(env, me, b) {
    await q(env, "DELETE FROM links WHERE a=min(?1,?2) AND b=max(?1,?2)", me, Number(b.to) || 0).run();
    return json({});
  },
  async token(env, me, b) {
    const t = str(b.token, 300);
    if (b.off) await q(env, "DELETE FROM pushes WHERE uid=?", me).run();
    else if (t) await q(env, "INSERT OR REPLACE INTO pushes(token,uid) VALUES(?,?)", t, me).run();
    return json({});
  },
  // For requests, likes and comments, which are saved by the other Worker.
  async poke(env, me, b) {
    const to = Number(b.to) || 0;
    const blocked = await q(env, "SELECT 1 x FROM blocks WHERE (uid=?1 AND other=?2) OR (uid=?2 AND other=?1)", me, to).first();
    if (to && to !== me && !blocked) await push(env, to, b.kind === "feed" ? "feed" : "sync");
    return json({});
  },
  // Only the fact that the live face check passed is kept; no picture ever leaves the phone.
  async verified(env, me, b) {
    const woman = ((await q(env, "SELECT gender FROM users WHERE id=?", me).first()) || {}).gender === "Woman";
    if (b.pass === true) {
      const selfie = str(b.selfie, 38000);
      if (!woman) await q(env, "INSERT OR IGNORE INTO verified(uid,at) VALUES(?,?)", me, Date.now()).run();
      else if (/^[A-Za-z0-9+/=]{1000,}$/.test(selfie)) {
        await q(env, "INSERT OR IGNORE INTO verified(uid,at) VALUES(?,?)", me, Date.now()).run();
        await q(env, "INSERT INTO reviews(uid,state,photo,at) VALUES(?1,2,?2,?3) ON CONFLICT(uid) DO UPDATE SET state=2,photo=?2,at=?3 WHERE state!=1", me, selfie, Date.now()).run();
      }
    }
    const ok = !!await q(env, "SELECT 1 x FROM verified WHERE uid=?", me).first();
    const r = await q(env, "SELECT state FROM reviews WHERE uid=?", me).first();
    const admin = !!await q(env, "SELECT 1 x FROM admins WHERE uid=?", me).first();
    return json({ ok, woman, state: r ? r.state : 0, admin });
  },
  // Badge and username: 1 verified, 2 waiting for review, 3 failed, 0 not checked.
  async badges(env, me, b) {
    const out = {};
    for (const id of (Array.isArray(b.ids) ? b.ids : []).slice(0, 10).map(Number)) {
      const u = await q(env, "SELECT u.username, u.gender, v.uid v, r.state FROM users u LEFT JOIN verified v ON v.uid=u.id LEFT JOIN reviews r ON r.uid=u.id WHERE u.id=?", id || 0).first();
      if (!u) continue;
      const woman = u.gender === "Woman";
      out[id] = { username: u.username, woman, state: u.state || (!woman && u.v ? 1 : 0) };
    }
    return json(out);
  },
  async queue(env, me) {
    if (!await q(env, "SELECT 1 x FROM admins WHERE uid=?", me).first()) return json({ error: "Not allowed" }, 403);
    const rows = (await q(env, "SELECT r.uid, u.name, u.username, r.photo FROM reviews r JOIN users u ON u.id=r.uid WHERE r.state=2 ORDER BY r.at LIMIT 5").all()).results;
    return json({ list: rows });
  },
  // The picture is erased the moment a decision is made.
  async decide(env, me, b) {
    if (!await q(env, "SELECT 1 x FROM admins WHERE uid=?", me).first()) return json({ error: "Not allowed" }, 403);
    await q(env, "UPDATE reviews SET state=?, photo='' WHERE uid=? AND state=2", b.ok === true ? 1 : 3, Number(b.uid) || 0).run();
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
      let sent = false;
      try {
        const r = await fetch(env.OTP_URL, { method: "POST", body: JSON.stringify({ secret: env.OTP_SECRET, to: email, code: fresh }) });
        sent = (await r.json()).ok === true;
      } catch (e) {}
      if (!sent) return no("Could not send the mail. Try again later.");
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
  async ice(env) {
    const plain = [{ urls: ["stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302"] }];
    if (!env.TURN_ID) return json({ iceServers: plain });
    const r = await fetch(`https://rtc.live.cloudflare.com/v1/turn/keys/${env.TURN_ID}/credentials/generate-ice-servers`,
      { method: "POST", headers: { authorization: "Bearer " + env.TURN_SECRET, "content-type": "application/json" }, body: JSON.stringify({ ttl: 7200 }) });
    return json(r.ok ? await r.json() : { iceServers: plain });
  },
};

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
  async fetch(req, env) {
    try {
      const path = new URL(req.url).pathname.slice(1);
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
      return Object.hasOwn(api, path) ? await api[path](env, me.uid, body) : json({ error: "Not found" }, 404);
    } catch (e) {
      console.error(e);
      return json({ error: "Server error" }, 500);
    }
  },
};
}
export default main();
