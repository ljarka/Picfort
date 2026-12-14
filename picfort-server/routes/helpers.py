"""Shared HTTP helpers and constants for Flask feature Blueprints."""

import ipaddress
import os
import re

from flask import jsonify, request, send_file

from store import StoreError

PHOTO_MIME_TYPES = {"jpg": "image/jpeg", "png": "image/png", "heic": "image/heic", "gif": "image/gif"}
UUID_RE = re.compile(r"^[0-9a-fA-F-]{36}$")
# Ids per POST /photo-insights/delete-batch (T-109).
DELETE_BATCH_MAX = 500


def error(message, status, **extra):
    resp = jsonify(status="error", message=message, **extra)
    if "retry_after" in extra:
        resp.headers["Retry-After"] = str(extra["retry_after"])
    return resp, status




def _is_trusted_proxy(addr: str | None) -> bool:
    """Trust CF-Connecting-IP only when the direct peer is loopback, private LAN, or explicitly opted in (T-108)."""
    if not addr:
        return False
    if os.environ.get("PICFORT_TRUST_PROXY", "").strip().lower() in ("1", "true", "yes"):
        return True
    try:
        ip = ipaddress.ip_address(addr.split("%", 1)[0])
    except ValueError:
        return False
    return ip.is_loopback or ip.is_private


def client_address() -> str:
    # Behind the Cloudflare tunnel every request comes from cloudflared; Cloudflare names the caller.
    remote = request.remote_addr or ""
    if _is_trusted_proxy(remote):
        cf_ip = (request.headers.get("CF-Connecting-IP") or "").strip()
        if cf_ip:
            return cf_ip
    return remote or "?"




def json_body() -> dict:
    body = request.get_json(silent=True)
    if not isinstance(body, dict):
        raise StoreError("The body must be a JSON object")
    return body




def _int_arg(name: str, default: int) -> int:
    raw = request.args.get(name)
    if raw is None:
        return default
    try:
        return int(raw)
    except ValueError:
        raise StoreError(f"{name} must be a number")




def _send_private_photo(path, filename: str):
    if path is None:
        return error("Photo not found", 404)
    # Names are random and never reused, so the file can be cached for good (privately: it needs a login).
    mimetype = PHOTO_MIME_TYPES[filename.rsplit(".", 1)[1]]  # Python 3.11 doesn't know .heic
    resp = send_file(os.path.abspath(path), mimetype=mimetype, max_age=365 * 24 * 3600)
    resp.cache_control.private = True
    resp.cache_control.public = False
    return resp


