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
    _OgParser,
    _SafeRedirectHandler,
    parse_link_preview,
    validate_public_url,
)

log = logging.getLogger(__name__)

URL_RE = re.compile(r"https?://[^\s<>\"']+", re.IGNORECASE)
TRAILING_PUNCTUATION = ".,!?;:)]}…»”"
TIMEOUT_SECONDS = 8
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
_INSTAGRAM_SHARE = re.compile(r"^/share/(?:(reel|reels|p|tv)/)?[^/]+", re.I)
_INSTAGRAM_STORY = re.compile(r"^/stories/([A-Za-z0-9._]+)(?:/[^/]+)?", re.I)
_INSTAGRAM_PROFILE = re.compile(r"^/([A-Za-z0-9._]+)/?$", re.I)
_RESERVED_INSTAGRAM = {
    "reel", "reels", "p", "tv", "stories", "explore", "share", "accounts", "direct", "about", "legal", "developer",
}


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


def _instagram_path(url: str) -> str:
    """Path of an Instagram URL, unwrapping `/accounts/login/?next=...` redirects."""
    parsed = urllib.parse.urlparse(url)
    path = parsed.path
    if path.startswith("/accounts/login"):
        nxt = urllib.parse.parse_qs(parsed.query).get("next", [None])[0]
        if nxt:
            path = urllib.parse.urlparse(urllib.parse.unquote(nxt)).path
    return path


def link_kind(url: str) -> str:
    """`video` for reels, TikToks and YouTube; `page` for everything else."""
    host = _host(url)
    path = _instagram_path(url) if re.search(r"(^|\.)instagram\.com$", host) else urllib.parse.urlparse(url).path
    if re.search(r"(^|\.)instagram\.com$", host):
        return "video" if (_INSTAGRAM_POST.match(path) or _INSTAGRAM_SHARE.match(path)) else "page"
    if host == "youtube.com":
        return "video" if path.startswith(("/watch", "/shorts", "/live")) else "page"
    return "video" if any(p.search(host) for p in _VIDEO_PATTERNS) else "page"


def _fallback(url: str) -> dict:
    """What the card shows when the site gives nothing: Instagram by name, else just the domain."""
    host = _host(url)
    if re.search(r"(^|\.)instagram\.com$", host):
        path = _instagram_path(url)
        match = _INSTAGRAM_POST.match(path)
        if match:
            handle = match.group(1) if match.group(1) else None
            if handle and handle.lower() in _RESERVED_INSTAGRAM:
                handle = None
            what = "Reel on Instagram" if match.group(2).lower().startswith("reel") else "Post on Instagram"
            return {"title": f"{what} by @{handle}" if handle else what, "site": "Instagram"}
        share = _INSTAGRAM_SHARE.match(path)
        if share:
            kind = (share.group(1) or "").lower()
            what = "Reel on Instagram" if kind.startswith("reel") else "Post on Instagram"
            return {"title": what, "site": "Instagram"}
        story = _INSTAGRAM_STORY.match(path)
        if story and story.group(1).lower() not in _RESERVED_INSTAGRAM:
            return {"title": f"Story on Instagram by @{story.group(1)}", "site": "Instagram"}
        profile = _INSTAGRAM_PROFILE.match(path)
        if profile and profile.group(1).lower() not in _RESERVED_INSTAGRAM:
            return {"title": f"@{profile.group(1)} on Instagram", "site": "Instagram"}
        return {"title": "Post on Instagram", "site": "Instagram"}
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
    """{"title", "description", "site", "image_url", "final_url"} from the page; raises StoreError when unreadable."""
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
    result = preview_from_html(raw.decode(charset, errors="replace"), final_url)
    result["final_url"] = final_url
    return result


def preview_from_html(html_text: str, url: str) -> dict:
    parsed = parse_link_preview(html_text, url)
    og = _OgParser()
    og.feed(html_text)
    og.close()
    title = parsed["title"] or og.meta.get("twitter:title")
    description = og.meta.get("og:description") or og.meta.get("twitter:description") or og.meta.get("description")
    if description:
        description = " ".join(description.split())[:200]
    image_url = parsed["image_url"]
    if not image_url:
        raw_img = og.meta.get("twitter:image") or og.meta.get("twitter:image:src")
        if raw_img:
            candidate = urllib.parse.urljoin(url, raw_img)
            p = urllib.parse.urlparse(candidate)
            if p.scheme in ("http", "https") and p.netloc:
                image_url = candidate
    return {"title": title, "description": description, "site": parsed["shop_name"], "image_url": image_url}


def _is_login_wall(text: str) -> bool:
    """Instagram's answer to a logged-out visitor: its name, a login prompt, or generic marketing copy."""
    t = text.strip().lower()
    if not t:
        return True
    return (
        t in ("instagram", "instagram.com")
        or "log in" in t
        or "login" in t
        or "zaloguj" in t
        or "create an account" in t
        or "utwórz konto" in t
    )


def _is_instagram_logo(image_url: str) -> bool:
    host = _host(image_url)
    return "static.cdninstagram.com" in host or "/rsrc.php/" in image_url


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
    final_url = found.get("final_url")
    if final_url and preview["site"] == "Instagram":
        preview["kind"] = link_kind(final_url)
        preview.update(_fallback(final_url))
    is_ig = preview["site"] == "Instagram"
    raw_title = found.get("title") or ""
    raw_desc = found.get("description") or ""
    if raw_title and not (is_ig and _is_login_wall(raw_title)):
        preview["title"] = raw_title
    elif raw_desc and not (is_ig and _is_login_wall(raw_desc)):
        preview["title"] = raw_desc
    if found.get("site") and not is_ig:
        preview["site"] = found["site"]
    image_url = found.get("image_url")
    if image_url and not (is_ig and _is_instagram_logo(image_url)):
        try:
            preview["image"] = thumbnail_jpeg(image(image_url))
        except Exception as e:  # unreadable, too large, private address: the card goes without it
            log.info("No preview image for %s: %s", _host(url), e)
    return preview

