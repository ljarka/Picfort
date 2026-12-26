// Puts the test server into a known state for the Events flows (T-054, T-055) and Search (T-057).
// Runs on the computer, so it talks to the test server on localhost, never the family's server.
// Inputs (runScript env): BIRTH_DATE for Ola ("YYYY-MM-DD"); EVENTS=1 to ensure the filter events;
// EVENTS_CLEAN=<title>|<title>… to delete the events with exactly these titles, left by earlier runs (T-161);
// SCHOOL=1 to remove everyone from School (test server only); SCHOOL=2 then adds family members Ola
// and Kuba with known timetables (Ola: Maths Mon, Art Tue; Kuba: Chess club Mon); SCHOOL_ADD=<title>
// adds a Monday lesson to Ola, as another phone would;
// PEOPLE=1 to ensure 14 Immich people "Osoba 01".."Osoba 14" on the test account (faces tagged by
// hand on its photos: 01 on two photos, 02 on the first of them, the others on one photo each);
// ALBUM=<name> to create an Immich album <name> with the newest photo on the test account (T-070);
// ALBUM_GONE=<name> to check no album <name> is left while that photo still is.
// WALL_CLEAN=<text>|<text>… to delete the test account's Wall posts with exactly these texts, left
// by earlier runs (T-084).
// ALBUM_EMPTY=<name> (with PHOTO) to check album <name> is empty, the photo is in Immich and not
// trashed, then delete the album (album photo removal).
// ALBUM_CLEAN=<name> (with PHOTO) to check the photo is in Immich and not trashed, then delete
// album <name> (viewer trash + restore test, T-118).
// REMINDER=<title> to put event <title> today, REMINDER_IN minutes from now (default 3, local time; T-039).
// FAMILY_CLEAN=<name>|<name>… to delete the members added by hand with exactly these names, left by earlier runs (T-166).
// SHOPPING_CLEAN=<title> to delete the lists with exactly this title, archived ones too (T-163).
// SHOPPING=<title> to put a fresh list <title> with "Mleko", "Chleb", "Jajka" (T-040); sets
// output.reminderHour12 / reminderAmPm / reminderMinute (the time picker's 12-hour dial) and reminderLabel
// ("Today, 09:45"): the next 5-minute mark at least 2 minutes ahead, local time.
// BEST=1 to tag 3 photos of one month on the test account with ai/best/frame-worthy, as the Picfort
// server's photo AI would (T-094, T-097, T-101); output.bestMonth is that month ("July, 2025").
// INVITE=1 to create a family invite (T-148) on the test server with the fake school-server
// (10.0.2.2:5101, key test-key); output.inviteLink is the picfort://join link the QR code holds.
// INVITE_SERVER is the server's address in it when the emulator's doesn't fit (iPhone, T-170).
// LOCATION=clear to delete the test account's position (T-151); LOCATION=<lat>,<lon> to wait until the
// server has that position; LOCATION=gone to wait until it has none. output.myName is the account's name
// in the app (T-152).
// WALL_PLACE=<text>|<lat>|<lon> to check the newest Wall post with this text has exactly that place, or none
// with WALL_PLACE=<text> (T-154).
// PHOTO_PLACES=1 (after BEST=1 and PEOPLE=1) to put the test account's three best photos on the map (T-153):
// two at one place, the third ~1 km away, and to link Kuba to "Osoba 01" and unlink Ola. output.kubaPhotos is
// how many best photos "Osoba 01" is in. PHOTO_PLACES=clear unlinks Kuba; the places stay.
// Credentials come from MAESTRO_* (scripts/maestro-smoke.sh); nothing is logged.

function check(res, what) {
  if (!res.ok) throw new Error(what + " failed: HTTP " + res.status)
  return res.body ? json(res.body) : {}
}

const login = check(http.post(MAESTRO_IMMICH_URL + "/api/auth/login", {
  headers: { "Content-Type": "application/json" },
  body: JSON.stringify({ email: MAESTRO_IMMICH_EMAIL, password: MAESTRO_IMMICH_PASSWORD }),
}), "Immich login")
const server = MAESTRO_PICFORT_SERVER_HOST
const headers = { "Authorization": "Bearer " + login.accessToken, "Content-Type": "application/json" }

const immich = MAESTRO_IMMICH_URL
let profiles = null
function memberId(name) {
  if (!profiles) profiles = check(http.get(server + "/family", { headers: headers }), "GET /family").profiles
  const p = profiles.find(function (p) { return p.display_name === name })
  if (!p) throw new Error("Test member " + name + " is missing on the test server")
  return p.user_id
}
if (typeof FAMILY_CLEAN !== "undefined" && FAMILY_CLEAN) {
  const names = FAMILY_CLEAN.split("|")
  const school = check(http.get(server + "/school", { headers: headers }), "GET /school").children
  check(http.get(server + "/family", { headers: headers }), "GET /family").profiles
    .filter(function (p) { return p.manual && names.indexOf(p.display_name) >= 0 }).forEach(function (p) {
      school.filter(function (c) { return c.immich_user_id === p.user_id }).forEach(function (c) {
        check(http.request(server + "/school/children/" + c.id, { method: "DELETE", headers: headers }), "DELETE child")
      })
      check(http.request(server + "/family/" + p.user_id, { method: "DELETE", headers: headers }), "DELETE " + p.display_name)
    })
}
if (typeof BIRTH_DATE !== "undefined" && BIRTH_DATE) {
  const ola = memberId("Ola")
  check(http.request(server + "/family/" + ola, {
    method: "PATCH", headers: headers, body: JSON.stringify({ birth_date: BIRTH_DATE }),
  }), "PATCH Ola's birth date")
}

if (typeof EVENTS !== "undefined" && EVENTS === "1") {
  const ola = memberId("Ola")
  const kuba = memberId("Kuba")
  const today = new Date()
  const inDays = function (n) {
    const d = new Date(today.getTime() + n * 86400000)
    return d.toISOString().substring(0, 10)
  }
  const upcoming = check(http.get(server + "/events?after=" + inDays(0), { headers: headers }), "GET /events")
  // Copies left from earlier runs that are now in the past would fill "Past" (T-054 expects it
  // empty for Kuba): delete them.
  const past = check(http.get(server + "/events?before=" + inDays(0) + "&limit=100", { headers: headers }), "GET past events")
  past.filter(function (e) { return e.title === "Basen T054" || e.title === "Wspolne T054" }).forEach(function (e) {
    check(http.request(server + "/events/" + e.id, { method: "DELETE", headers: headers }), "DELETE old " + e.title)
  })
  function ensure(title, members) {
    const found = upcoming.find(function (e) { return e.title === title })
    const body = { title: title, start_date: inDays(5), members: members }
    if (found) {
      check(http.request(server + "/events/" + found.id, { method: "PATCH", headers: headers, body: JSON.stringify(body) }), "PATCH " + title)
    } else {
      check(http.post(server + "/events", { headers: headers, body: JSON.stringify(body) }), "POST " + title)
    }
  }
  ensure("Basen T054", [ola, kuba])
  ensure("Wspolne T054", [])
}

if (typeof EVENTS_CLEAN !== "undefined" && EVENTS_CLEAN) {
  const titles = EVENTS_CLEAN.split("|")
  const day = new Date().toISOString().substring(0, 10)
  check(http.get(server + "/events?after=" + day, { headers: headers }), "GET /events")
    .filter(function (e) { return titles.indexOf(e.title) >= 0 }).forEach(function (e) {
      check(http.request(server + "/events/" + e.id, { method: "DELETE", headers: headers }), "DELETE old " + e.title)
    })
}

if (typeof SCHOOL !== "undefined" && SCHOOL === "1") {
  const school = check(http.get(server + "/school", { headers: headers }), "GET /school")
  school.children.forEach(function (c) {
    check(http.request(server + "/school/children/" + c.id, { method: "DELETE", headers: headers }), "DELETE child")
  })
}

function schoolPost(path, body) {
  return check(http.post(server + "/school" + path, { headers: headers, body: JSON.stringify(body) }), "POST " + path)
}

if (typeof SCHOOL !== "undefined" && SCHOOL === "2") {
  const ala = schoolPost("/children", { name: "Ola", color: "pink", immich_user_id: memberId("Ola") })
  check(http.request(server + "/school/children/" + ala.id + "/periods", {
    method: "PUT", headers: headers,
    body: JSON.stringify([{ number: 1, start_time: "08:00", end_time: "08:45" }, { number: 2, start_time: "08:55", end_time: "09:40" }]),
  }), "PUT periods")
  schoolPost("/children/" + ala.id + "/entries", { kind: "lesson", weekday: 1, period: 1, title: "Maths T029" })
  schoolPost("/children/" + ala.id + "/entries", { kind: "lesson", weekday: 2, period: 1, title: "Art T029" })
  const bartek = schoolPost("/children", { name: "Kuba", color: "blue", immich_user_id: memberId("Kuba") })
  schoolPost("/children/" + bartek.id + "/entries", {
    kind: "activity", weekday: 1, title: "Chess club T029", start_time: "15:00", end_time: "16:00",
  })
}

if (typeof SCHOOL_ADD !== "undefined" && SCHOOL_ADD) {
  const ala = check(http.get(server + "/school", { headers: headers }), "GET /school").children
    .find(function (c) { return c.immich_user_id === memberId("Ola") })
  schoolPost("/children/" + ala.id + "/entries", { kind: "lesson", weekday: 1, period: 2, title: SCHOOL_ADD })
}

if (typeof PEOPLE !== "undefined" && PEOPLE === "1") {
  // Immich lists only people with at least one face.
  const people = check(http.get(immich + "/api/people?withHidden=true&size=500", { headers: headers }), "GET people").people
  const photos = check(http.post(immich + "/api/search/metadata", {
    headers: headers, body: JSON.stringify({ type: "IMAGE", size: 20, order: "desc" }),
  }), "search photos").assets.items
  if (photos.length < 14) throw new Error("The test library needs at least 14 photos")
  function face(personId, assetId) {
    check(http.post(immich + "/api/faces", {
      headers: headers,
      body: JSON.stringify({ assetId: assetId, personId: personId, imageWidth: 1000, imageHeight: 1000, x: 100, y: 100, width: 200, height: 200 }),
    }), "tag a face")
  }
  for (let i = 1; i <= 14; i++) {
    const name = "Osoba " + (i < 10 ? "0" : "") + i
    if (people.find(function (p) { return p.name === name })) continue
    const person = check(http.post(immich + "/api/people", { headers: headers, body: JSON.stringify({ name: name }) }), "POST person")
    if (i === 1) { face(person.id, photos[0].id); face(person.id, photos[1].id) }
    else if (i === 2) face(person.id, photos[0].id)
    else face(person.id, photos[i].id)
  }
}

if (typeof ALBUM !== "undefined" && ALBUM) {
  const albums = check(http.get(immich + "/api/albums", { headers: headers }), "GET albums")
  albums.filter(function (a) { return a.albumName === ALBUM }).forEach(function (a) {
    check(http.request(immich + "/api/albums/" + a.id, { method: "DELETE", headers: headers }), "DELETE old album")
  })
  const newest = check(http.post(immich + "/api/search/metadata", {
    headers: headers, body: JSON.stringify({ type: "IMAGE", size: 1, order: "desc" }),
  }), "search photos").assets.items[0]
  check(http.post(immich + "/api/albums", {
    headers: headers, body: JSON.stringify({ albumName: ALBUM, assetIds: [newest.id] }),
  }), "POST album")
  output.albumPhoto = newest.id
}

if (typeof ALBUM_GONE !== "undefined" && ALBUM_GONE) {
  const albums = check(http.get(immich + "/api/albums", { headers: headers }), "GET albums")
  if (albums.some(function (a) { return a.albumName === ALBUM_GONE })) throw new Error("Album " + ALBUM_GONE + " is still in Immich")
  if (typeof PHOTO !== "undefined" && PHOTO) {
    check(http.get(immich + "/api/assets/" + PHOTO, { headers: headers }), "the album's photo is still in Immich")
  }
}

if (typeof WALL_CLEAN !== "undefined" && WALL_CLEAN) {
  const texts = WALL_CLEAN.split("|")
  const posts = check(http.get(server + "/wall?limit=100", { headers: headers }), "GET /wall")
  const list = Array.isArray(posts) ? posts : posts.posts
  list.filter(function (p) { return texts.indexOf(p.text) >= 0 }).forEach(function (p) {
    check(http.request(server + "/wall/" + p.id, { method: "DELETE", headers: headers }), "DELETE old post " + p.text)
  })
}

if (typeof WALL_PLACE !== "undefined" && WALL_PLACE) {
  const want = WALL_PLACE.split("|")
  const post = check(http.get(server + "/wall?limit=100", { headers: headers }), "GET /wall")
    .filter(function (p) { return p.text === want[0] }).sort(function (a, b) { return b.id - a.id })[0]
  if (!post) throw new Error("No Wall post " + want[0])
  const at = post.location
  const off = function (a, b) { return Math.abs(a - Number(b)) > 0.0000101 }
  if (want.length === 1 ? !!at : !at || off(at.lat, want[1]) || off(at.lon, want[2])) {
    throw new Error("Wrong place on the Wall post " + want[0])
  }
}

if (typeof ALBUM_EMPTY !== "undefined" && ALBUM_EMPTY) {
  const albums = check(http.get(immich + "/api/albums", { headers: headers }), "GET albums")
  const album = albums.find(function (a) { return a.albumName === ALBUM_EMPTY })
  if (!album) throw new Error("Album " + ALBUM_EMPTY + " is gone, expected it empty")
  if (album.assetCount !== 0) throw new Error("Album " + ALBUM_EMPTY + " still has " + album.assetCount + " photos")
  if (typeof PHOTO !== "undefined" && PHOTO) {
    const asset = check(http.get(immich + "/api/assets/" + PHOTO, { headers: headers }), "the removed photo is still in Immich")
    if (asset.isTrashed) throw new Error("Photo removed from the album went to the trash")
  }
  check(http.request(immich + "/api/albums/" + album.id, { method: "DELETE", headers: headers }), "DELETE test album")
}

if (typeof ALBUM_CLEAN !== "undefined" && ALBUM_CLEAN) {
  if (typeof PHOTO !== "undefined" && PHOTO) {
    const asset = check(http.get(immich + "/api/assets/" + PHOTO, { headers: headers }), "the restored photo is still in Immich")
    if (asset.isTrashed) throw new Error("Restored photo is still in the trash")
  }
  const albums = check(http.get(immich + "/api/albums", { headers: headers }), "GET albums")
  albums.filter(function (a) { return a.albumName === ALBUM_CLEAN }).forEach(function (a) {
    check(http.request(immich + "/api/albums/" + a.id, { method: "DELETE", headers: headers }), "DELETE test album")
  })
}

if (typeof REMINDER !== "undefined" && REMINDER) {
  const minutes = typeof REMINDER_IN !== "undefined" && REMINDER_IN ? Number(REMINDER_IN) : 3
  const at = new Date(Date.now() + minutes * 60000)
  const two = function (n) { return (n < 10 ? "0" : "") + n }
  const day = at.getFullYear() + "-" + two(at.getMonth() + 1) + "-" + two(at.getDate())
  const body = { title: REMINDER, start_date: day, start_time: two(at.getHours()) + ":" + two(at.getMinutes()) }
  const upcoming = check(http.get(server + "/events?after=" + day, { headers: headers }), "GET /events")
  const found = upcoming.find(function (e) { return e.title === REMINDER })
  if (found) {
    check(http.request(server + "/events/" + found.id, { method: "PATCH", headers: headers, body: JSON.stringify(body) }), "PATCH " + REMINDER)
  } else {
    check(http.post(server + "/events", { headers: headers, body: JSON.stringify(body) }), "POST " + REMINDER)
  }
}

if (typeof SHOPPING_CLEAN !== "undefined" && SHOPPING_CLEAN) {
  ["/lists", "/lists?archived=1"].forEach(function (path) {
    check(http.get(server + path, { headers: headers }), "GET " + path)
      .filter(function (l) { return l.title === SHOPPING_CLEAN }).forEach(function (l) {
        check(http.request(server + "/lists/" + l.id, { method: "DELETE", headers: headers }), "DELETE " + SHOPPING_CLEAN)
      })
  })
}

if (typeof SHOPPING !== "undefined" && SHOPPING) {
  const lists = check(http.get(server + "/lists", { headers: headers }), "GET /lists")
  lists.filter(function (l) { return l.title === SHOPPING }).forEach(function (l) {
    check(http.request(server + "/lists/" + l.id, { method: "DELETE", headers: headers }), "DELETE " + SHOPPING)
  })
  check(http.post(server + "/lists", {
    headers: headers,
    body: JSON.stringify({ title: SHOPPING, items: ["Mleko", "Chleb", "Jajka"] }),
  }), "POST " + SHOPPING)
  const at = new Date(Date.now() + 2 * 60000)
  at.setMinutes(Math.ceil(at.getMinutes() / 5) * 5, 0, 0)
  const two = function (n) { return (n < 10 ? "0" : "") + n }
  output.reminderHour12 = String(at.getHours() % 12 === 0 ? 12 : at.getHours() % 12)
  output.reminderAmPm = at.getHours() < 12 ? "AM" : "PM"
  output.reminderMinute = String(at.getMinutes())
  output.reminderLabel = (at.getDate() === new Date().getDate() ? "Today" : "Tomorrow") + ", " +
    two(at.getHours()) + ":" + two(at.getMinutes())
}

if (typeof BEST !== "undefined" && BEST === "1") {
  const tags = check(http.request(immich + "/api/tags", {
    method: "PUT", headers: headers, body: JSON.stringify({ tags: ["ai/best/frame-worthy"] }),
  }), "PUT /api/tags")
  const tag = tags.find(function (t) { return t.value === "ai/best/frame-worthy" })
  if (!tag) throw new Error("ai/best/frame-worthy tag missing after upsert")
  const recent = check(http.post(immich + "/api/search/metadata", {
    headers: headers, body: JSON.stringify({ type: "IMAGE", size: 200, order: "desc" }),
  }), "search newest photos").assets.items
  const byMonth = {}
  recent.forEach(function (a) {
    const month = (a.localDateTime || a.fileCreatedAt || "").substring(0, 7)
    if (!month) return
    if (!byMonth[month]) byMonth[month] = []
    byMonth[month].push(a.id)
  })
  // The newest month with at least 3 photos: the strip shows from 3 best photos (BEST_MIN).
  const month = Object.keys(byMonth).sort().reverse().find(function (m) { return byMonth[m].length >= 3 })
  if (!month) throw new Error("No month with 3 photos on the test account")
  check(http.request(immich + "/api/tags/assets", {
    method: "PUT", headers: headers,
    body: JSON.stringify({ tagIds: [tag.id], assetIds: byMonth[month].slice(0, 3) }),
  }), "tag best photos")
  const names = ["January", "February", "March", "April", "May", "June", "July", "August", "September",
    "October", "November", "December"]
  output.bestMonth = names[parseInt(month.substring(5, 7), 10) - 1] + ", " + month.substring(0, 4)
}

if (typeof PHOTO_PLACES !== "undefined" && PHOTO_PLACES) {
  function linkPerson(name, personId) {
    check(http.request(server + "/family/" + memberId(name) + "/person", personId
      ? { method: "PUT", headers: headers, body: JSON.stringify({ person_id: personId }) }
      : { method: "DELETE", headers: headers }), "link " + name)
  }
  linkPerson("Kuba", null)
  linkPerson("Ola", null)
  if (PHOTO_PLACES === "1") {
    const tag = check(http.get(immich + "/api/tags", { headers: headers }), "GET tags")
      .find(function (t) { return t.value === "ai/best/frame-worthy" })
    function best(personIds) {
      return check(http.post(immich + "/api/search/metadata", {
        headers: headers,
        body: JSON.stringify({ type: "IMAGE", size: 100, order: "desc", tagIds: [tag.id], personIds: personIds }),
      }), "search best photos").assets.items
    }
    const osoba = check(http.get(immich + "/api/people?withHidden=true&size=500", { headers: headers }), "GET people").people
      .find(function (p) { return p.name === "Osoba 01" })
    const all = best([])
    if (all.length !== 3) throw new Error("Expected 3 best photos, found " + all.length)
    const his = best([osoba.id])
    if (!his.length) throw new Error("Osoba 01 is in none of the best photos")
    output.kubaPhotos = his.length
    // His and another at one place, the last one apart.
    const ordered = [his[0]].concat(all.filter(function (a) { return a.id !== his[0].id }))
    ordered.forEach(function (a, i) {
      check(http.request(immich + "/api/assets/" + a.id, {
        method: "PUT", headers: headers,
        body: JSON.stringify({ latitude: i < 2 ? 52.23 : 52.24, longitude: 21.02 }),
      }), "place a photo")
    })
    linkPerson("Kuba", osoba.id)
  }
}

if (typeof INVITE !== "undefined" && INVITE === "1") {
  const invite = check(http.post(server + "/invites", {
    headers: headers,
    body: JSON.stringify({
      immich_url: MAESTRO_IMMICH_URL,
      servers: { school: { url: "http://10.0.2.2:5101/", key: "test-key" } },
    }),
  }), "POST /invites")
  const shown = typeof INVITE_SERVER !== "undefined" && INVITE_SERVER ? INVITE_SERVER : MAESTRO_PICFORT_SERVER
  output.inviteLink = "picfort://join?server=" + encodeURIComponent(shown) +
    "&code=" + encodeURIComponent(invite.code)
}

if (typeof LOCATION !== "undefined" && LOCATION) {
  const me = check(http.get(server + "/family", { headers: headers }), "GET /family").profiles
    .find(function (p) { return p.user_id === login.userId })
  output.myName = (me && me.display_name) || login.name
  const mine = function () {
    return check(http.get(server + "/locations", { headers: headers }), "GET /locations").locations
      .find(function (l) { return l.user_id === login.userId })
  }
  if (LOCATION === "clear") {
    check(http.request(server + "/locations/me", { method: "DELETE", headers: headers }), "DELETE /locations/me")
  } else {
    const want = LOCATION === "gone" ? null : LOCATION.split(",").map(Number)
    const near = function (l) { return Math.abs(l.lat - want[0]) < 0.01 && Math.abs(l.lon - want[1]) < 0.01 }
    const reached = function () { const l = mine(); return want ? !!l && near(l) : !l }
    const end = Date.now() + 45000
    while (!reached()) {
      if (Date.now() > end) throw new Error("The server's position never became: " + LOCATION)
      const pause = Date.now() + 1000
      while (Date.now() < pause) { /* no sleep in Maestro scripts */ }
    }
  }
}
