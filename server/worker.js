// Moments API: one Worker over one D1 database. Every input comes from strangers, so it is all checked.
function main() {
const DAY = 86400000;
const json = (o, status = 200) => new Response(JSON.stringify(o), { status, headers: { "content-type": "application/json" } });
class Fail extends Error { constructor(status, msg) { super(msg); this.status = status; } }
const fail = (status, msg) => { throw new Fail(status, msg); };
const str = (v, max) => typeof v === "string" ? v.trim().slice(0, max) : "";
const int = v => Number.isSafeInteger(v) && v >= 0 ? v : fail(400, "Bad number");
const hex = b => [...new Uint8Array(b)].map(x => x.toString(16).padStart(2, "0")).join("");
const sha = async s => hex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s)));
const random = n => hex(crypto.getRandomValues(new Uint8Array(n)));
const q = (db, sql, ...a) => db.prepare(sql).bind(...a);
const all = async (db, sql, ...a) => (await q(db, sql, ...a).all()).results;
const one = (db, sql, ...a) => q(db, sql, ...a).first();
const run = (db, sql, ...a) => q(db, sql, ...a).run();
const mediaId = v => typeof v === "string" && /^[0-9a-f]{32}$/.test(v) ? v : "";
// People either side has blocked never appear to each other.
const unblocked = col => `NOT EXISTS(SELECT 1 FROM blocks k WHERE (k.uid=?1 AND k.other=${col}) OR (k.other=?1 AND k.uid=${col}))`;

async function limit(db, key, max, window) {
  const now = Date.now();
  const r = await one(db, `INSERT INTO rates(k,n,at) VALUES(?1,1,?2) ON CONFLICT(k) DO UPDATE SET
    n=CASE WHEN at<?3 THEN 1 ELSE n+1 END, at=CASE WHEN at<?3 THEN ?2 ELSE at END RETURNING n`, key, now, now - window);
  if (r.n > max) fail(429, "Too many tries. Please wait and try again.");
}

const person = u => ({ id: u.id, username: u.username, name: u.name, g: u.gender, tags: u.interests, vibe: u.vibe, c: u.colors, photo: u.photo, full: !!u.full });

async function blockedEither(db, a, b) {
  return !!await one(db, "SELECT 1 x FROM blocks WHERE (uid=?1 AND other=?2) OR (uid=?2 AND other=?1)", a, b);
}
async function target(db, me, id) {
  id = int(id);
  if (id === me.id || !await one(db, "SELECT 1 x FROM users WHERE id=?", id) || await blockedEither(db, me.id, id)) fail(404, "Not available");
  return id;
}
const pair = (a, b) => a < b ? [a, b] : [b, a];
const linkOf = (db, a, b) => one(db, "SELECT * FROM links WHERE a=? AND b=?", ...pair(a, b));
// [col] is a private account that has not accepted the viewer (?1).
const shut = col => "NOT (" + col + "!=?1 AND EXISTS(SELECT 1 FROM privates pv WHERE pv.uid=" + col + ") AND NOT EXISTS(SELECT 1 FROM links k WHERE k.a=min(?1," + col + ") AND k.b=max(?1," + col + ") AND k.state=1))";
async function canSee(db, me, owner, cid) {
  owner = int(owner); cid = int(cid);
  if (await blockedEither(db, me.id, owner) || !await one(db, "SELECT 1 x FROM posts WHERE uid=? AND cid=?", owner, cid)) fail(404, "Post not found");
  if (!await one(db, "SELECT 1 x WHERE " + shut("?2"), me.id, owner)) fail(404, "Post not found");
  return [owner, cid];
}

async function newSession(db, uid) {
  const token = random(32);
  await run(db, "INSERT INTO sessions(token,uid,at) VALUES(?,?,?)", await sha(token), uid, Date.now());
  return token;
}

const open = {
  async register(db, b, ip) {
    const username = str(b.username, 20).toLowerCase(), pass = str(b.pass, 64), name = str(b.name, 24);
    if (!/^[a-z0-9_.]{3,20}$/.test(username)) fail(400, "Username: 3-20 letters, numbers, _ or .");
    if (!/^[0-9a-f]{64}$/.test(pass) || !name) fail(400, "Missing details");
    if (b.adult !== true) fail(400, "Moments is only for 18+");
    await limit(db, "reg:" + ip, 15, DAY);
    if (await one(db, "SELECT 1 x FROM users WHERE username=?", username)) fail(409, "That username is taken");
    const salt = random(16);
    const u = await one(db, "INSERT INTO users(username,salt,pass,name,gender,seen) VALUES(?,?,?,?,?,?) RETURNING *",
      username, salt, await sha(salt + pass), name, str(b.gender, 8), Date.now());
    return { token: await newSession(db, u.id), me: person(u) };
  },
  async login(db, b, ip) {
    const username = str(b.username, 20).toLowerCase(), pass = str(b.pass, 64);
    await limit(db, "login:" + ip + ":" + username, 10, 900000);
    const u = await one(db, "SELECT * FROM users WHERE username=?", username);
    if (!u || await sha(u.salt + pass) !== u.pass) fail(401, "Wrong username or password");
    return { token: await newSession(db, u.id), me: person(u) };
  },
};

const api = {
  async logout(db, me) { await run(db, "DELETE FROM sessions WHERE token=?", me.token); return {}; },

  async profile(db, me, b) {
    const colors = str(b.c, 80), photo = mediaId(b.photo);
    await run(db, "UPDATE users SET name=?,interests=?,vibe=?,colors=?,photo=?,full=?,ttl=?,visible=?,seen=? WHERE id=?",
      str(b.name, 24) || me.name, str(b.tags, 640), str(b.vibe, 80), /^[\d,]*$/.test(colors) ? colors : "", photo,
      b.full ? 1 : 0, Math.min(1440, Math.max(30, int(b.ttl ?? 120))), b.visible ? 1 : 0, Date.now(), me.id);
    // The previous profile photo is no longer needed.
    if (me.photo && me.photo !== photo) await run(db, "DELETE FROM media WHERE id=? AND uid=?", me.photo, me.id);
    // Turning visibility off also forgets the place.
    if (!b.visible) await run(db, "UPDATE users SET lat=NULL,lon=NULL WHERE id=?", me.id);
    return {};
  },

  async location(db, me, b) {
    const lat = Number(b.lat), lon = Number(b.lon);
    if (!(Math.abs(lat) <= 90 && Math.abs(lon) <= 180)) fail(400, "Bad location");
    // Only an approximate spot (about 500 m) is kept, and it is never sent to anyone.
    const r = v => Math.round(v * 200) / 200;
    await run(db, "UPDATE users SET lat=?,lon=?,seen=? WHERE id=? AND visible=1", r(lat), r(lon), Date.now(), me.id);
    return {};
  },

  async nearby(db, me, b) {
    const km = [1, 3, 5, 11].includes(b.km) ? b.km : 3;
    const mine = await one(db, "SELECT lat,lon,visible FROM users WHERE id=?", me.id);
    if (!mine.visible) fail(403, "Turn on Show me to see others");
    if (mine.lat === null) fail(400, "Location not available yet");
    const dLat = (km + 1) / 111, dLon = dLat / Math.max(0.1, Math.cos(mine.lat * Math.PI / 180));
    const rows = await all(db, `SELECT * FROM users u WHERE id!=?1 AND visible=1 AND seen>?2 AND lat BETWEEN ?3 AND ?4 AND lon BETWEEN ?5 AND ?6 AND ${unblocked("u.id")} LIMIT 200`,
      me.id, Date.now() - DAY, mine.lat - dLat, mine.lat + dLat, mine.lon - dLon, mine.lon + dLon);
    const far = u => { const x = (u.lon - mine.lon) * Math.cos(mine.lat * Math.PI / 180), y = u.lat - mine.lat; return Math.hypot(x, y) * 111; };
    return { people: rows.filter(u => far(u) <= km + 0.3).slice(0, 40).map(person) };
  },

  async search(db, me, b) {
    const word = str(b.q, 30).toLowerCase().replace(/[%_\\]/g, "");
    const tags = (Array.isArray(b.tags) ? b.tags : []).slice(0, 30).map(t => str(t, 20).toLowerCase().replace(/[%_\\]/g, "")).filter(Boolean);
    if (!word && !tags.length) return { people: [] };
    // Name search finds anyone; interest suggestions only include people who chose to be shown.
    const where = word ? "(username LIKE ?2 OR lower(name) LIKE ?2)" : "visible=1 AND (" + tags.map((_, i) => `lower(interests) LIKE ?${i + 2}`).join(" OR ") + ")";
    const args = word ? ["%" + word + "%"] : tags.map(t => "%" + t + "%");
    return { people: (await all(db, `SELECT * FROM users u WHERE id!=?1 AND ${where} AND ${unblocked("u.id")} ORDER BY seen DESC LIMIT 30`, me.id, ...args)).map(person) };
  },

  async post(db, me, b) {
    const cid = int(b.id), text = str(b.text, 280), link = str(b.link, 300);
    const media = (Array.isArray(b.media) ? b.media : []).map(mediaId).filter(Boolean).slice(0, 3);
    if (!text && !link && !media.length) fail(400, "Empty post");
    if (link && !link.startsWith("https://")) fail(400, "Bad link");
    await limit(db, "post:" + me.id, 40, DAY);
    await run(db, "INSERT OR IGNORE INTO posts(uid,cid,text,link,media,at) VALUES(?,?,?,?,?,?)", me.id, cid, text, link, media.join(","), Date.now());
    return {};
  },
  async unpost(db, me, b) {
    const cid = int(b.id);
    const p = await one(db, "SELECT media FROM posts WHERE uid=? AND cid=?", me.id, cid);
    if (p) for (const m of p.media.split(",")) await run(db, "DELETE FROM media WHERE id=? AND uid=?", m, me.id);
    await db.batch([q(db, "DELETE FROM posts WHERE uid=? AND cid=?", me.id, cid), q(db, "DELETE FROM likes WHERE owner=? AND cid=?", me.id, cid), q(db, "DELETE FROM comments WHERE owner=? AND cid=?", me.id, cid)]);
    return {};
  },

  async feed(db, me) {
    const posts = await all(db, `SELECT p.uid,p.cid,p.text,p.link,p.media,u.name,
        (SELECT COUNT(*) FROM likes l WHERE l.owner=p.uid AND l.cid=p.cid) likes,
        EXISTS(SELECT 1 FROM likes l WHERE l.owner=p.uid AND l.cid=p.cid AND l.uid=?1) liked
      FROM posts p JOIN users u ON u.id=p.uid WHERE ${unblocked("p.uid")} AND ${shut("p.uid")}
        AND NOT EXISTS(SELECT 1 FROM reports r WHERE r.uid=?1 AND r.other=p.uid AND r.cid=p.cid)
        AND (SELECT COUNT(*) FROM reports r WHERE r.other=p.uid AND r.cid=p.cid)<3
      ORDER BY p.at DESC LIMIT 30`, me.id);
    const comments = posts.length ? await all(db, `SELECT c.owner,c.cid,c.text,u.name FROM comments c JOIN users u ON u.id=c.uid
      WHERE c.at>=0 AND (c.owner,c.cid) IN (SELECT uid,cid FROM posts ORDER BY at DESC LIMIT 30) AND ${unblocked("c.uid")} AND ${shut("c.owner")} ORDER BY c.id DESC LIMIT 300`, me.id) : [];
    const stories = await all(db, `SELECT s.uid,s.cid,s.photo,s.song,s.filter,u.name FROM stories s JOIN users u ON u.id=s.uid
      WHERE s.at>?2 AND s.uid!=?1 AND ${unblocked("s.uid")} AND ${shut("s.uid")} ORDER BY s.at DESC LIMIT 20`, me.id, Date.now() - DAY);
    const groups = await all(db, `SELECT g.id,g.uid,g.title,g.online,g.video,g.place,u.name FROM groups g JOIN users u ON u.id=g.uid
      WHERE g.at>?2 AND g.uid!=?1 AND ${unblocked("g.uid")} AND ${shut("g.uid")} ORDER BY g.at DESC LIMIT 20`, me.id, Date.now() - 7 * DAY);
    return { posts, comments: comments.reverse(), stories, groups };
  },

  async like(db, me, b) {
    const [owner, cid] = await canSee(db, me, b.owner, b.id);
    await run(db, b.on ? "INSERT OR IGNORE INTO likes(owner,cid,uid) VALUES(?,?,?)" : "DELETE FROM likes WHERE owner=? AND cid=? AND uid=?", owner, cid, me.id);
    return {};
  },
  async comment(db, me, b) {
    const [owner, cid] = await canSee(db, me, b.owner, b.id), text = str(b.text, 200);
    if (!text) fail(400, "Empty comment");
    await limit(db, "comment:" + me.id, 200, DAY);
    await run(db, "INSERT INTO comments(owner,cid,uid,text,at) VALUES(?,?,?,?,?)", owner, cid, me.id, text, Date.now());
    return {};
  },

  async story(db, me, b) {
    const cid = int(b.id), photo = mediaId(b.photo);
    if (!photo) fail(400, "Missing photo");
    await limit(db, "story:" + me.id, 30, DAY);
    // Stories last a day; old ones are cleared here together with their files.
    const old = await all(db, "SELECT cid,photo,song FROM stories WHERE uid=? AND at<?", me.id, Date.now() - DAY);
    for (const s of old) await db.batch([q(db, "DELETE FROM media WHERE id IN (?,?) AND uid=?", s.photo, s.song, me.id), q(db, "DELETE FROM stories WHERE uid=? AND cid=?", me.id, s.cid)]);
    await run(db, "INSERT OR IGNORE INTO stories(uid,cid,photo,song,filter,at) VALUES(?,?,?,?,?,?)", me.id, cid, photo, mediaId(b.song), int(b.filter ?? 0), Date.now());
    return {};
  },

  async follow(db, me, b) {
    const other = await target(db, me, b.to);
    await run(db, b.on ? "INSERT OR IGNORE INTO follows(uid,other) VALUES(?,?)" : "DELETE FROM follows WHERE uid=? AND other=?", me.id, other);
    return {};
  },

  async ask(db, me, b) {
    const other = await target(db, me, b.to), [x, y] = pair(me.id, other);
    await limit(db, "ask:" + me.id, 40, DAY);
    // A declined request cannot be sent again by the same person.
    await run(db, "INSERT OR IGNORE INTO links(a,b,asker,kind,at) VALUES(?,?,?,?,?)", x, y, me.id, b.kind === "movie" ? "movie" : "hi", Date.now());
    // Asking someone who already asked you accepts it.
    await run(db, "UPDATE links SET state=1 WHERE a=? AND b=? AND asker=? AND state=0", x, y, other);
    return {};
  },
  async answer(db, me, b) {
    const other = await target(db, me, b.to), [x, y] = pair(me.id, other);
    await run(db, "UPDATE links SET state=? WHERE a=? AND b=? AND asker=? AND state=0", b.ok ? 1 : 2, x, y, other);
    return {};
  },
  async friend(db, me, b) {
    const other = await target(db, me, b.to), [x, y] = pair(me.id, other);
    await run(db, `UPDATE links SET ${me.id === x ? "friend_a" : "friend_b"}=1 WHERE a=? AND b=? AND state=1`, x, y);
    return {};
  },

  async message(db, me, b) {
    const other = await target(db, me, b.to), l = await linkOf(db, me.id, other);
    if (!l || l.state !== 1) fail(403, "They have not accepted your request");
    const text = str(b.text, 1000), link = str(b.link, 300), media = mediaId(b.media);
    if (!text && !link && !media) fail(400, "Empty message");
    if (link && !link.startsWith("https://")) fail(400, "Bad link");
    await limit(db, "msg:" + me.id, 1500, DAY);
    await run(db, "INSERT INTO messages(sender,recipient,text,link,media,at) VALUES(?,?,?,?,?,?)", me.id, other, text, link, media, Date.now());
    return {};
  },

  async sync(db, me, b) {
    const since = int(b.since ?? 0);
    // Strangers' messages vanish after the time the receiver chose.
    await run(db, `DELETE FROM messages WHERE recipient=?1 AND at<?2 AND NOT EXISTS(SELECT 1 FROM links l
      WHERE l.a=min(sender,recipient) AND l.b=max(sender,recipient) AND l.friend_a=1 AND l.friend_b=1)`, me.id, Date.now() - me.ttl * 60000);
    const messages = await all(db, `SELECT id,sender,text,link,media,at FROM messages WHERE recipient=?1 AND id>?2 AND ${unblocked("sender")} ORDER BY id LIMIT 100`, me.id, since);
    const links = await all(db, `SELECT * FROM links WHERE (a=?1 OR b=?1) AND ${unblocked("CASE WHEN a=?1 THEN b ELSE a END")} LIMIT 200`, me.id);
    const ids = [...new Set(links.map(l => l.a === me.id ? l.b : l.a))].slice(0, 90);
    const people = ids.length ? (await all(db, `SELECT * FROM users WHERE id IN (${ids.map(() => "?").join(",")})`, ...ids)).map(person) : [];
    return { messages, people, links: links.map(l => ({ with: l.a === me.id ? l.b : l.a, mine: l.asker === me.id, kind: l.kind, state: l.state,
      friendMe: !!(l.a === me.id ? l.friend_a : l.friend_b), friendThem: !!(l.a === me.id ? l.friend_b : l.friend_a) })) };
  },

  async group(db, me, b) {
    const id = str(b.id, 24), title = str(b.title, 60), place = str(b.place, 300);
    if (!/^[a-z0-9]{6,24}$/.test(id) || !title) fail(400, "Missing details");
    if (b.online && !place.startsWith("https://p2p.mirotalk.com/join?")) fail(400, "Bad link");
    await limit(db, "group:" + me.id, 20, DAY);
    await run(db, "INSERT OR IGNORE INTO groups(id,uid,title,online,video,place,at) VALUES(?,?,?,?,?,?,?)", id, me.id, title, b.online ? 1 : 0, b.video ? 1 : 0, place, Date.now());
    return {};
  },
  async ungroup(db, me, b) { await run(db, "DELETE FROM groups WHERE id=? AND uid=?", str(b.id, 24), me.id); return {}; },

  async block(db, me, b) {
    const other = int(b.to), [x, y] = pair(me.id, other);
    if (other === me.id) fail(400, "Bad request");
    await db.batch([q(db, "INSERT OR IGNORE INTO blocks(uid,other) VALUES(?,?)", me.id, other), q(db, "DELETE FROM links WHERE a=? AND b=?", x, y),
      q(db, "DELETE FROM follows WHERE (uid=?1 AND other=?2) OR (uid=?2 AND other=?1)", me.id, other),
      q(db, "DELETE FROM messages WHERE (sender=?1 AND recipient=?2) OR (sender=?2 AND recipient=?1)", me.id, other)]);
    return {};
  },
  async report(db, me, b) {
    const other = int(b.to);
    if (other === me.id) fail(400, "Bad request");
    await limit(db, "report:" + me.id, 30, DAY);
    await run(db, "INSERT OR IGNORE INTO reports(uid,other,cid,reason,at) VALUES(?,?,?,?,?)", me.id, other, int(b.id ?? 0), str(b.reason, 200), Date.now());
    return {};
  },

  async delete(db, me, b) {
    const u = await one(db, "SELECT salt,pass FROM users WHERE id=?", me.id);
    if (await sha(u.salt + str(b.pass, 64)) !== u.pass) fail(401, "Wrong password");
    const gone = (sql) => q(db, sql, me.id);
    await db.batch(["DELETE FROM users WHERE id=?1", "DELETE FROM sessions WHERE uid=?1", "DELETE FROM media WHERE uid=?1", "DELETE FROM posts WHERE uid=?1",
      "DELETE FROM likes WHERE uid=?1 OR owner=?1", "DELETE FROM comments WHERE uid=?1 OR owner=?1", "DELETE FROM stories WHERE uid=?1",
      "DELETE FROM follows WHERE uid=?1 OR other=?1", "DELETE FROM links WHERE a=?1 OR b=?1", "DELETE FROM messages WHERE sender=?1 OR recipient=?1",
      "DELETE FROM groups WHERE uid=?1", "DELETE FROM blocks WHERE uid=?1 OR other=?1"].map(gone));
    return {};
  },
};

const TYPES = ["image/jpeg", "audio/mpeg", "audio/mp4", "audio/wav", "audio/ogg"];
const MAX_FILE = 1500000, MAX_USER = 30000000, MAX_ALL = 420000000;

return {
  async fetch(req, env) {
    try {
      const db = env.DB, path = new URL(req.url).pathname.slice(1), ip = req.headers.get("cf-connecting-ip") || "local";
      if (path === "health") return json({ ok: true });
      if (req.method === "POST" && Object.hasOwn(open, path)) return json(await open[path](db, await body(req), ip));
      const token = (req.headers.get("authorization") || "").replace("Bearer ", "");
      const me = token && await one(db, "SELECT u.id,u.name,u.ttl,u.photo,s.token FROM sessions s JOIN users u ON u.id=s.uid WHERE s.token=?", await sha(token));
      if (!me) fail(401, "Please log in again");
      if (req.method === "POST" && path === "media") {
        const type = req.headers.get("content-type");
        if (!TYPES.includes(type)) fail(415, "Unsupported file");
        if (Number(req.headers.get("content-length") || 0) > MAX_FILE) fail(413, "File too large");
        const data = await req.arrayBuffer();
        if (!data.byteLength || data.byteLength > MAX_FILE) fail(413, "File too large");
        await limit(db, "media:" + me.id, 100, DAY);
        const used = await one(db, "SELECT COALESCE(SUM(size),0) total, COALESCE(SUM(CASE WHEN uid=? THEN size END),0) mine FROM media", me.id);
        if (used.mine + data.byteLength > MAX_USER) fail(507, "Your storage is full. Delete some old posts.");
        if (used.total + data.byteLength > MAX_ALL) fail(507, "Server storage is full");
        const id = random(16);
        await run(db, "INSERT INTO media(id,uid,mime,size,data,at) VALUES(?,?,?,?,?,?)", id, me.id, type, data.byteLength, data, Date.now());
        return json({ id });
      }
      if (req.method === "GET" && path.startsWith("media/")) {
        const m = await one(db, "SELECT mime,data FROM media WHERE id=?", mediaId(path.slice(6)));
        if (!m) fail(404, "Not found");
        return new Response(new Uint8Array(m.data), { headers: { "content-type": m.mime, "x-content-type-options": "nosniff" } });
      }
      if (req.method === "POST" && Object.hasOwn(api, path)) return json(await api[path](db, me, await body(req)));
      fail(404, "Not found");
    } catch (e) {
      if (e instanceof Fail) return json({ error: e.message }, e.status);
      console.error(e);
      return json({ error: "Server error" }, 500);
    }
  },
};

async function body(req) {
  const text = await req.text();
  if (text.length > 8000) fail(413, "Too large");
  try { const o = JSON.parse(text || "{}"); if (o && typeof o === "object") return o; } catch {}
  fail(400, "Bad request");
}
}
export default main();
