# T-147 — Family Wall: links, memes (GIFs) and reels

**Status:** in-progress (code ready, awaiting commit)  
**Component:** server (`picfort-server/wall.py`) + app (`:feature:wall`)  
**Origin:** The owner wants richer posts than text plus one photo: links, memes, and Instagram
reels (2026-12-09). It builds on the new card from T-146.

## Limits (decided)

- **A reel does not play inside Picfort.** Embedding Instagram or TikTok requires Meta's oEmbed
  API with an app token, and Instagram blocks scraping. A reel is shown as a link card with a
  thumbnail and a ▶ badge. Tapping it opens the Instagram (or TikTok/YouTube) app through
  `ACTION_VIEW`. When Instagram returns no preview (login wall), the card shows its logo,
  "Rolka na Instagramie", and the author's handle taken from the URL.
- A meme is an image or an **animated GIF**. There is no meme generator.

## Design

### Server: link preview (unfurl)

- On `POST /wall`, take the first `http(s)://` URL in the text, fetch its page, and save
  `link_url`, `link_title`, `link_site`, `link_image` (downloaded and stored locally next to
  the photos, so the card does not depend on a third-party CDN), and `link_kind`
  (`video` for instagram.com/reel|p, tiktok.com, youtube.com/youtu.be; `page` otherwise).
  Add them with `ALTER TABLE posts ADD COLUMN …`, the same pattern as `first_reaction_*`.
- Source: `og:title`/`og:image`/`og:site_name`, falling back to `<title>`. Use a user agent
  that Meta and YouTube serve OG tags to; see the test fixtures.
- **SSRF safety (required):** only http/https; resolve the host first and refuse private,
  loopback and link-local IPs, including after redirects (at most 3); 5 s timeout; read at most
  1 MB of HTML and 5 MB for the image.
- The preview runs synchronously within the 5 s limit. If it fails, the post is saved without
  a preview and the card shows a plain link with the domain.
- `GET /wall` returns `link: {url, title, site, image_url, kind}` or `null`.

### Server: GIF

- `_inspect_photo` accepts `image/gif`. The file is stored unchanged, never recompressed, so it
  keeps its animation. The size limit stays `MAX_PHOTO_BYTES`.

### App

- **Link card** inside the post: thumbnail (16:9, or 9:16 for `kind=video`, with ▶), title in
  up to 2 lines, and the domain/site. Tapping it opens `ACTION_VIEW`. On the post's own text,
  `LinkAnnotation` makes the URL clickable.
- **Writing a post:** pasting a URL shows a preview of the card. It is not fetched: the domain
  and a placeholder appear, and the real preview arrives after sending. The link can be
  removed with ✕.
- **GIF:** add `coil-gif` to `libs.versions.toml` (Coil 3.6.3: `AnimatedImageDecoder` on API 28+,
  `GifDecoder` below). The gallery picker accepts GIFs. The text field accepts a GIF or sticker
  from the keyboard (Gboard) through `Modifier.contentReceiver`. That is the main way to post
  a meme.
- Animation runs only while the card is on screen, which comes for free with the LazyColumn.
  When "Remove animations" is on in the system, show the first frame.

## As built (2026-12-09)

- Server: `wall_links.py` reuses the SSRF-safe fetcher of T-041/T-108 (`wishlist_preview`):
  public addresses only, re-checked on every redirect (≤3), 4 s per request, 1 MB HTML, 5 MB image.
  The preview image is re-encoded to a JPEG of ≤1200 px (`link_image`, served by `/wall/photo/`).
  Instagram's login wall ("Instagram", "Log in") is ignored, so the card says "Reel on Instagram
  by @handle". `wall.db` v4 adds the `link_*` columns. Same remaining risk as T-108: DNS could
  answer differently between the check and the fetch.
- Meta/TikTok pages are asked with the `facebookexternalhit` user agent, others with a mobile one.
- App: ✕ on the pending link removes the URL from the text. GIFs are recognised by their header,
  not the MIME type (keyboard content is copied to `cache/wall/` at once, its permission is short).

## Acceptance criteria

- [x] Server: pytest for the unfurl with local HTML fixtures (OG, title only, no preview,
  Instagram login wall), SSRF (127.0.0.1, 10.x, 169.254.x, a redirect to a private IP),
  timeout, and a GIF stored unchanged.
- [x] App: unit test for picking the first URL and for `link_kind` → layout. Paparazzi for the
  link card (page, video, no image), a GIF post, and a dark-mode card.
- [x] Maestro (test server): post with a link → card with the domain visible.
- [x] DoD as in AGENTS.md, including `lintDebug`. `feature/wall/AGENTS.md` and `API.md` updated.
