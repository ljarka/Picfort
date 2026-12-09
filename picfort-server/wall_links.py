"""Link previews for Family Wall posts (T-147).

The first http(s) URL in a post's text is fetched once, when the post is created: title, site
name and image from OpenGraph (else `<title>`). The image is downloaded, shrunk and stored next to
the wall's photos, so the card never loads from a third-party CDN.

SSRF: every URL, redirect hop and image goes through `wishlist_preview.validate_public_url`
(public addresses only, at most 3 redirects; T-108). Same remaining risk as there: a host could
answer DNS differently between the check and the fetch.

Reels: Instagram, TikTok and YouTube links get `kind = "video"`. Instagram usually answers with a
login wall, so a failed or empty preview still gives "Instagram" and the author's handle when the
URL carries one. Never raises: a post is saved with or without its preview.
"""

import logging
import re
import urllib.error
import urllib.parse
import urllib.request
from io import BytesIO

from PIL import Image, ImageOps

from store import StoreError
from wishlist_preview import (
    MAX_PREVIEW_BYTES,
    MOBILE_USER_AGENT,
    _SafeRedirectHandler,
    parse_link_preview,
    validate_public_url,
)

log = logging.getLogger(__name__)

URL_RE = re.compile(r"https?://[^\s<>\"']+", re.IGNORECASE)
TRAILING_PUNCTUATION = ".,!?;:)]}…»”"
TIMEOUT_SECONDS = 4
MAX_IMAGE_BYTES = 5 * 1024 * 1024
IMAGE_MAX_SIDE = 1200
IMAGE_JPEG_QUALITY = 85
# Meta (Instagram, Facebook) and TikTok serve OpenGraph tags to their own link-preview crawler.
CRAWLER_USER_AGENT = "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"
CRAWLER_HOSTS = ("instagram.com", "facebook.com", "fb.watch", "tiktok.com")

_VIDEO_PATTERNS = (
    re.compile(r"(^|\.)instagram\.com$", re.I),
    re.compile(r"(^|\.)tiktok\.com$", re.I),
    re.compile(r"(^|\.)youtube\.com$", re.I),
    re.compile(r"^youtu\.be$", re.I),
)
_INSTAGRAM_POST = re.compile(r"^/(?:([A-Za-z0-9._]+)/)?(reel|reels|p|tv)/[^/]+", re.I)
_RESERVED_INSTAGRAM = {"reel", "reels", "p", "tv", "stories", "explore"}


def first_url(text) -> str | None:
    """The first http(s) URL in [text], without punctuation that ends the sentence."""
    if not isinstance(text, str):
        return None
    match = URL_RE.search(text)
    if not match:
        return None
    url = match.group(0).rstrip(TRAILING_PUNCTUATION)
    return url if urllib.parse.urlparse(url).hostname else None


def _host(url: str) -> str:
    return (urllib.parse.urlparse(url).hostname or "").lower().removeprefix("www.").removeprefix("m.")


def link_kind(url: str) -> str:
    """`video` for reels, TikToks and YouTube; `page` for everything else."""
    host = _host(url)
    path = urllib.parse.urlparse(url).path
    if re.search(r"(^|\.)instagram\.com$", host):
        return "video" if _INSTAGRAM_POST.match(path) else "page"
    if host == "youtube.com":
        return "video" if path.startswith(("/watch", "/shorts", "/live")) else "page"
    return "video" if any(p.search(host) for p in _VIDEO_PATTERNS) else "page"


def _fallback(url: str) -> dict:
    """What the card shows when the site gives nothing: Instagram by name, else just the domain."""
    host = _host(url)
    if re.search(r"(^|\.)instagram\.com$", host):
        match = _INSTAGRAM_POST.match(urllib.parse.urlparse(url).path)
        handle = match.group(1) if match and match.group(1) else None
        if handle and handle.lower() in _RESERVED_INSTAGRAM:
            handle = None
        what = "Reel on Instagram" if match and match.group(2).lower().startswith("reel") else "Post on Instagram"
        return {"title": f"{what} by @{handle}" if handle else what, "site": "Instagram"}
    return {"title": None, "site": host or None}


def _opener():
    return urllib.request.build_opener(_SafeRedirectHandler())


def _request(url: str, accept: str) -> urllib.request.Request:
    agent = CRAWLER_USER_AGENT if any(_host(url).endswith(h) for h in CRAWLER_HOSTS) else MOBILE_USER_AGENT
    return urllib.request.Request(url, headers={
        "User-Agent": agent,
        "Accept": accept,
        "Accept-Language": "pl-PL,pl;q=0.9,en-US;q=0.8,en;q=0.7",
    })


def fetch_page(url: str) -> dict:
    """{"title", "site", "image_url"} from the page; raises StoreError when it can't be read."""
    validate_public_url(url)
    try:
        with _opener().open(_request(url, "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8"),
                            timeout=TIMEOUT_SECONDS) as resp:
            raw = resp.read(MAX_PREVIEW_BYTES)
            charset = resp.headers.get_content_charset() or "utf-8"
            final_url = resp.geturl() or url
    except StoreError:
        raise
    except (urllib.error.URLError, TimeoutError, ValueError, OSError) as e:
        raise StoreError(f"Could not fetch {url}: {e}", status=502)
    return preview_from_html(raw.decode(charset, errors="replace"), final_url)


def preview_from_html(html_text: str, url: str) -> dict:
    parsed = parse_link_preview(html_text, url)
    return {"title": parsed["title"], "site": parsed["shop_name"], "image_url": parsed["image_url"]}


def _is_login_wall(title: str) -> bool:
    """Instagram's answer to a logged-out visitor: its name or a login prompt, not the post."""
    t = title.strip().lower()
    return t in ("instagram", "instagram.com") or "log in" in t or "login" in t or "zaloguj" in t


def fetch_image(url: str) -> bytes:
    """The image at [url], at most `MAX_IMAGE_BYTES`; raises StoreError otherwise."""
    validate_public_url(url)
    try:
        with _opener().open(_request(url, "image/*"), timeout=TIMEOUT_SECONDS) as resp:
            data = resp.read(MAX_IMAGE_BYTES + 1)
    except StoreError:
        raise
    except (urllib.error.URLError, TimeoutError, ValueError, OSError) as e:
        raise StoreError(f"Could not fetch the image: {e}", status=502)
    if len(data) > MAX_IMAGE_BYTES:
        raise StoreError("The preview image is too large", status=413)
    return data


def thumbnail_jpeg(data: bytes) -> tuple[bytes, int, int]:
    """[data] (any format Pillow reads) as an upright JPEG of at most `IMAGE_MAX_SIDE` px."""
    with Image.open(BytesIO(data)) as img:
        img = ImageOps.exif_transpose(img).convert("RGB")
        img.thumbnail((IMAGE_MAX_SIDE, IMAGE_MAX_SIDE))
        out = BytesIO()
        img.save(out, "JPEG", quality=IMAGE_JPEG_QUALITY)
        return out.getvalue(), img.width, img.height


def unfurl(text, page=fetch_page, image=fetch_image) -> dict | None:
    """The preview of the first URL in [text], or None when it has none. Never raises."""
    url = first_url(text)
    if url is None:
        return None
    preview = {"url": url, "kind": link_kind(url), "image": None, **_fallback(url)}
    try:
        found = page(url)
    except StoreError as e:
        log.info("No link preview for %s: %s", _host(url), e)
        return preview
    except Exception:  # a broken page must never stop the post
        log.warning("Link preview of %s failed", _host(url), exc_info=True)
        return preview
    login_wall = preview["site"] == "Instagram" and _is_login_wall(found.get("title") or "")
    if found.get("title") and not login_wall:
        preview["title"] = found["title"]
    if found.get("site") and preview["site"] != "Instagram":
        preview["site"] = found["site"]
    if found.get("image_url") and not login_wall:
        try:
            preview["image"] = thumbnail_jpeg(image(found["image_url"]))
        except Exception as e:  # unreadable, too large, private address: the card goes without it
            log.info("No preview image for %s: %s", _host(url), e)
    return preview

