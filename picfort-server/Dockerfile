# Picfort server. Install with docker/docker-compose.yml, see README.
FROM python:3.13-slim

ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1 \
    PORT=5000 \
    FRAME_STATE_PATH=/data/slideshow.json \
    FRAME_PREVIEW_PATH=/data/last_frame.png \
    WALL_DB_PATH=/data/wall.db \
    WALL_PHOTOS_PATH=/data/wall_photos \
    SHOPPING_DB_PATH=/data/shopping.db \
    RECEIPTS_PATH=/data/receipts \
    WISHLIST_PHOTOS_PATH=/data/wishlist_photos \
    CURRENCY=PLN \
    FAMILY_DB_PATH=/data/family.db \
    PROFILE_PHOTOS_PATH=/data/profile_photos \
    EVENTS_DB_PATH=/data/events.db \
    SCHOOL_DB_PATH=/data/school.db \
    CHILD_PHOTOS_PATH=/data/child_photos \
    LOCATIONS_DB_PATH=/data/locations.db \
    PHOTO_AI_DB_PATH=/data/photo_ai.db \
    VIDEO_AI_DB_PATH=/data/video_ai.db \
    CRASHES_DB_PATH=/data/crashes.db \
    CRASH_MAPPINGS_PATH=/data/crash_mappings

# ffmpeg: audio and keyframes from videos for the optional video AI (ADR 0022, T-122).
RUN apt-get update \
    && apt-get install -y --no-install-recommends ffmpeg \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY requirements.txt requirements-heif.txt ./
# requirements-heif.txt: HEIC originals from iPhones (optional outside Docker).
RUN pip install --no-cache-dir -r requirements.txt -r requirements-heif.txt
COPY *.py frame_page.html dashboard_page.html ./
COPY photo_ai ./photo_ai
COPY routes ./routes
COPY docker-entrypoint.sh /usr/local/bin/
# Shown on /dashboard (T-095); release.yml passes the tag and commit. Late, so pip's layer stays cached.
# Not PICFORT_VERSION: that one in .env picks the image tag, and env_file would override this.
ARG PICFORT_BUILD_VERSION=dev
ARG PICFORT_BUILD_REVISION=
ENV PICFORT_BUILD_VERSION=$PICFORT_BUILD_VERSION \
    PICFORT_BUILD_REVISION=$PICFORT_BUILD_REVISION

# The server runs as this user, not root (docker-entrypoint.sh drops root after fixing /data).
RUN groupadd --system --gid 1000 picfort \
    && useradd --system --uid 1000 --gid picfort --no-create-home --shell /usr/sbin/nologin picfort \
    && mkdir -p /data && chown picfort:picfort /data

VOLUME /data
EXPOSE 5000
HEALTHCHECK --interval=30s --timeout=5s --start-period=10s \
    CMD python -c "import os, urllib.request as u; u.urlopen(u.Request('http://127.0.0.1:%s/status' % os.environ.get('PORT', '5000'), headers={'X-Picfort-Key': os.environ.get('PICFORT_API_KEY', '')}), timeout=4)"
ENTRYPOINT ["docker-entrypoint.sh"]
CMD ["python", "app.py"]
