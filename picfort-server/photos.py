"""Shared photo validation for Wall posts and Receipts."""

import re
from io import BytesIO

from PIL import Image, UnidentifiedImageError

try:  # Optional: lets Pillow open HEIC/HEIF photos from iPhones.
    from pillow_heif import register_heif_opener

    register_heif_opener()
except ImportError:
    pass

from store import StoreError

MAX_PHOTO_BYTES = 10 * 1024 * 1024
# Pillow format -> file extension. HEIF only opens when pillow-heif is installed.
PHOTO_FORMATS = {"JPEG": "jpg", "PNG": "png", "HEIF": "heic"}
PHOTO_NAME_RE = re.compile(r"^[0-9a-f]{32}\.(jpg|png|heic|gif)$")
# Animated memes on the Family Wall (T-147): stored unchanged so they keep moving.
GIF_FORMATS = {"GIF": "gif"}
# EXIF orientations that rotate by 90°, so width and height swap when shown upright.
ROTATED_ORIENTATIONS = {5, 6, 7, 8}


def inspect_photo(data: bytes, error_cls=StoreError, allow_gif: bool = False):
    """Return (extension, upright width, upright height); raise error_cls for invalid or oversized photos.
    [allow_gif] also accepts GIFs (Family Wall memes, T-147)."""
    formats = {**PHOTO_FORMATS, **GIF_FORMATS} if allow_gif else PHOTO_FORMATS
    accepted = "JPEG, PNG, HEIC or GIF" if allow_gif else "JPEG, PNG or HEIC"
    if len(data) > MAX_PHOTO_BYTES:
        raise error_cls("The photo is larger than 10 MB", 413)
    try:
        with Image.open(BytesIO(data)) as img:
            fmt = img.format
            width, height = img.size
            orientation = img.getexif().get(0x0112)
    except (UnidentifiedImageError, OSError):
        raise error_cls(f"The photo must be {accepted}", 415)
    if fmt not in formats:
        raise error_cls(f"The photo must be {accepted}", 415)
    if orientation in ROTATED_ORIENTATIONS:
        width, height = height, width
    return formats[fmt], width, height
