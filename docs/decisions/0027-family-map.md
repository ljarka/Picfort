# ADR 0027 — Family map: last position on our server, map tiles from OpenFreeMap

**Status:** accepted (owner decisions, 2026-12-22)
**Date:** 2026-12-22
**Tasks:** T-150 (server), T-151 (sending), T-152 (map screen), T-153 (Immich photos on the map),
T-154 (a place on a Wall post)

## Context

The family wants to see on a map where everyone is. Phones reach the Picfort server away from home
through the optional tunnel (ADR 0007). There is no push (ADR 0018), and one shared 15-minute
WorkManager job (`NotificationPollWorker`) already runs on every phone. A photo map (T-009) was
closed because of the MapLibre SDK's size and external map tiles.

## Decision

1. **Only the last position, on the Picfort server.** One row per Immich user, overwritten by each
   update; no history. Turning sharing off deletes the row. Rows older than 7 days are deleted.
2. **Sent from the existing 15-minute job**, not a second one and not a foreground service. The
   position goes last and has a time limit, so a slow fix never delays notifications. The job also
   runs when notifications are off but sharing is on.
3. **Sharing is on by default, with a switch in Settings.** Everyone controls their own phone; there
   is no parental lock. Android still asks: nothing is sent before the person grants location access,
   and background sending needs "Allow all the time".
4. **Android's `LocationManager`**, not Play services' fused client: no new Google dependency.
5. **MapLibre with OpenFreeMap vector tiles** (OpenStreetMap data, no key or account), as in the
   owner's Toad app. This is a deliberate exception to "no cloud services" (mission).
   OpenFreeMap sees the phone's IP address and the map area being viewed. It never gets
   positions, names or photos: pins are drawn on the phone.
6. **Photos on the map** are a layer that is off by default, read from Immich
   (`GET /api/map/markers`) with the viewer's own token. Only photos tagged `ai/best/frame-worthy` are
   shown, and only the viewer's own: Immich tags belong to one user, so partners' best photos aren't known
   to the phone (owner decisions, 2026-12-22). Picfort stores no photo coordinates.
7. **Coordinates never go to logs, crash reports or the dashboard.**
8. **A Wall post can carry a place** (T-154). It is added by hand
   to one post, separate from sharing, always where the person is now. Added on the Wall it is rounded to
   about 100 m; added from the map as a note it is exact (owner decision, 2026-12-22). These posts show
   on the Wall and on the map. It lives as long as the post, so it
   is the one place where a position is kept longer than §1 allows.

## Rejected

- **Google Maps:** API key and a Google SDK that sees the map use.
- **Self-hosted tiles (PMTiles):** private, but a large file and an extra setup step for each family.
  Possible later: only the style's tile address would change.
- **Live tracking (every 1–2 min):** permanent notification and battery cost.
- **Position history:** more sensitive data, no need for it today.

## Consequences

- A position is usually up to 15 minutes old, and older when Android delays background work, so the
  map always shows its age.
- Without a tunnel or VPN, phones away from home can't send; the map shows their last position.
- Every signed-in family member sees everyone who shares. Manual members have no phone, so no pin.
- The APK grows by MapLibre's native libraries. The reason T-009 was closed no longer holds: the map
  now has a daily use, and photos reuse it.
- If OpenFreeMap is down, pins still show on an empty background.
