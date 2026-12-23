#!/usr/bin/env python3
"""Lets the video AI retry videos that failed only because face embeddings were misread.

Run once, AFTER the server with the fix is deployed. Without --apply it only lists the rows:

    docker exec -i -u picfort picfort_server python - < scripts/retry-video-face-failures.py
    docker exec -i -u picfort picfort_server python - --apply < scripts/retry-video-face-failures.py

Removes rows from `video_failures` only; videos, transcripts and other failures stay.
"""

import argparse
import os
import sqlite3
from contextlib import closing
from pathlib import Path

# Everything the old base64 decoding of Immich's JSON text could raise.
WHERE = """corrupted = 0 AND (last_error = 'Incorrect padding'
    OR last_error LIKE 'Invalid base64-encoded string%'
    OR last_error LIKE 'unpack requires a buffer%')"""


def main():
    parser = argparse.ArgumentParser(description="Retry videos that failed on face embeddings.")
    parser.add_argument("--db", default=os.environ.get("VIDEO_AI_DB_PATH", "/data/video_ai.db"))
    parser.add_argument("--apply", action="store_true", help="delete the listed failure rows")
    args = parser.parse_args()
    # mode=rw: a wrong path is an error, not a new empty database.
    uri = Path(args.db).resolve().as_uri() + "?mode=rw"
    with closing(sqlite3.connect(uri, uri=True, timeout=30)) as conn, conn:
        if args.apply:
            conn.execute("BEGIN IMMEDIATE")
        rows = conn.execute(f"SELECT asset_id, attempts, last_error FROM video_failures WHERE {WHERE}").fetchall()
        for asset_id, attempts, error in rows:
            print(f"{asset_id}  attempts={attempts}  {error}")
        if args.apply:
            deleted = conn.execute(f"DELETE FROM video_failures WHERE {WHERE}").rowcount
            print(f"Removed {deleted} failure(s); the video AI will pick these videos again.")
        else:
            print(f"{len(rows)} failure(s) found. Nothing changed; add --apply to remove them.")


if __name__ == "__main__":
    main()
