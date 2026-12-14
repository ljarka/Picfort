"""Photo AI and Video AI insights Blueprints."""

import hashlib
import json
import logging
import os

import requests
from flask import Blueprint, current_app, g, jsonify, request

from immich import ImmichClient
from photo_ai import ImmichTagger, PhotoAiStore, PhotoAiWorker
from video_ai import VideoAiStore, VideoAiWorker

from .helpers import DELETE_BATCH_MAX, UUID_RE, _int_arg, error, json_body

log = logging.getLogger("server")

MAX_VIDEO_INSIGHTS_BATCH = 200


def video_insights_blueprint(store: VideoAiStore, worker: VideoAiWorker = None, partner_lookup=None) -> Blueprint:
    bp = Blueprint("video_insights", __name__)

    """Transcripts of videos (ADR 0022, T-122): the caller's own videos and their Immich partners'
    (whose videos are in the caller's timeline). Descriptions live only in Immich (T-124)."""

    def my_owners() -> set[str]:
        owners = {g.user.id}
        if partner_lookup is not None:
            try:
                owners |= set(partner_lookup(request.headers.get("Authorization", "")))
            except Exception as e:
                log.warning("Partner lookup failed: %s", e)
        return owners

    @bp.route("/video-insights/status", methods=["GET"])
    def video_insights_status():
        cfg = worker.config if worker else None
        return jsonify({
            "enabled": bool(worker and worker.enabled),
            "transcription_configured": bool(cfg and cfg.enabled),
            "ollama_configured": bool(cfg and cfg.ollama_configured),
            "problem": worker.problem if worker else None,
            "running": bool(worker and worker.running),
            **store.stats(owner_id=g.user.id),
        })

    @bp.route("/video-insights/batch", methods=["POST"])
    def video_insights_batch():
        ids = json_body().get("asset_ids")
        if not isinstance(ids, list) or not all(isinstance(i, str) for i in ids):
            return error("asset_ids must be a list of asset ids", 400)
        if len(ids) > MAX_VIDEO_INSIGHTS_BATCH:
            return error(f"At most {MAX_VIDEO_INSIGHTS_BATCH} asset_ids per request", 400)
        return jsonify(items=store.batch(list(dict.fromkeys(ids)), my_owners()))

    @bp.route("/video-insights/<asset_id>", methods=["GET"])
    def video_insight(asset_id):
        item = store.get(asset_id, my_owners())
        if item is None:
            return error("Not analyzed yet", 404)
        return jsonify(item)

    @bp.route("/video-insights/<asset_id>/retry", methods=["POST"])
    def video_insight_retry(asset_id):
        """Forgets the caller's own video's result or failures, so the next cycle analyzes it again."""
        if store.owner_of(asset_id) != g.user.id:
            return error("No result or failure for this video of yours", 404)
        store.forget(asset_id)
        return jsonify(status="queued")

    return bp


def photo_insights_blueprint(store: PhotoAiStore, worker: PhotoAiWorker = None,
                             tagger: ImmichTagger = None, partner_lookup=None, on_member_removed=None,
                             key_permissions=(), video_store: VideoAiStore = None) -> Blueprint:
    """`partner_lookup(token)`: ids of users who share their library with the caller (Immich
    partners); None: labels are limited to the caller's own photos (T-104)."""
    bp = Blueprint("photo_insights", __name__)

    def my_owners() -> set[str]:
        owners = {g.user.id}
        if partner_lookup is not None:
            try:
                owners |= set(partner_lookup(request.headers.get("Authorization", "")))
            except Exception as e:
                log.warning("Partner lookup failed: %s", e)
        return owners

    def my_library() -> dict:
        me = g.user.id
        row = next((k for k in store.library_keys() if k["user_id"] == me), None)
        via_server = bool(worker and worker.server_user_id() == me)
        images = None
        try:
            if row and worker and worker.client_factory:
                images = worker.client_factory(row["api_key"]).asset_statistics().get("images")
            elif via_server:
                images = worker.immich.asset_statistics().get("images")
        except Exception:
            images = None
        return {
            "ai_enabled": bool(worker and worker.config.enabled),
            "enabled": row is not None,
            "via_server": via_server,
            "key_id": row["key_id"] if row else "",
            "analyzed": store.owned_counts().get(me, 0),
            "images": images,
            "last_error": (row["last_error"] or None) if row else None,
            # Refused by Immich on this member's own key (T-141): the app offers to renew the key.
            "missing_permissions": sorted({p for perms in key_permissions for p in perms.missing_for(me)})
            if row else [],
        }

    @bp.route("/photo-insights/my-library", methods=["GET"])
    def photo_insights_my_library():
        """Whether the caller's own Immich library is analyzed and tagged (T-104)."""
        return jsonify(my_library())

    @bp.route("/photo-insights/my-library", methods=["PUT"])
    def photo_insights_add_my_library():
        """The caller's own Immich API key, so the worker analyzes and tags their library (T-104).

        Checked against Immich: it must belong to the caller. Stored on the server, never returned.
        """
        if worker is None or worker.client_factory is None:
            return error("Photo AI is not set up on this server", 404)
        body = json_body()
        api_key = str(body.get("api_key") or "").strip()
        key_id = str(body.get("key_id") or "").strip()
        if not api_key:
            return error("api_key is required", 400)
        try:
            owner = worker.client_factory(api_key).me()
        except requests.HTTPError:
            return error("Immich rejected this API key (it needs user.read, asset.read, asset.view and tag.*)", 400)
        except requests.RequestException as e:
            return error(f"Could not reach Immich: {e}", 502)
        if owner.get("id") != g.user.id:
            return error("This API key belongs to another Immich user", 403)
        store.set_library_key(g.user.id, g.user.name, api_key, key_id)
        for perms in key_permissions:
            perms.forget_owner(g.user.id)
        log.info("Photo AI: %s added their library", g.user.name)
        return jsonify(my_library())

    @bp.route("/photo-insights/my-library", methods=["DELETE"])
    def photo_insights_remove_my_library():
        """Forgets the caller's key; answers its Immich key id so the app can delete it there."""
        key_id = store.delete_library_key(g.user.id)
        if key_id is None:
            return error("No key stored for you", 404)
        if worker is not None:
            worker.evict_member(g.user.id)
        for perms in key_permissions:
            perms.forget_owner(g.user.id)
        for cb in (on_member_removed or ()):
            cb(g.user.id)
        log.info("Photo AI: %s removed their library", g.user.name)
        return jsonify(key_id=key_id)

    @bp.route("/photo-insights/status", methods=["GET"])
    def photo_insights_status():
        stats = store.stats(owner_id=g.user.id)
        corrupted = store.corrupted_count(owner_id=g.user.id)
        if video_store is not None:
            corrupted += video_store.corrupted_count(owner_id=g.user.id)
        stats["cleanup_count"] = stats.get("cleanup_count", 0) + corrupted
        return jsonify({
            "enabled": bool(worker and worker.config.enabled),
            "model": worker.config.ollama_model if worker else "",
            "running": bool(worker and worker.running),
            "last_error": worker.last_error if worker else None,
            "corrupted_count": corrupted,
            **stats,
        })

    @bp.route("/photo-insights/labels", methods=["GET"])
    def photo_insights_labels():
        """Analyzed assets the caller can see, as [id, category, sensitive 0/1], compact for the app's
        cache (T-102): their own and their Immich partners' (T-104)."""
        rows = store.labels_for_owners(my_owners())
        items = sorted([asset_id, category, 1 if sensitive else 0] for asset_id, category, sensitive in rows)
        # Content hash (T-109): an unchanged set answers 304, so the app skips the download and
        # its Room rebuild. Per caller, since each sees their own and partners' photos.
        etag = hashlib.sha256(json.dumps(items, separators=(",", ":")).encode()).hexdigest()[:20]
        if request.if_none_match.contains(etag):
            resp = current_app.response_class(status=304)
        else:
            resp = jsonify(items=items, count=len(items))
        resp.set_etag(etag)
        return resp

    @bp.route("/photo-insights/cleanup", methods=["GET"])
    def photo_insights_cleanup():
        kind = request.args.get("filter", "all")
        if kind not in ("all", "low_quality", "documents", "sensitive", "corrupted"):
            return error("filter must be all, low_quality, documents, sensitive or corrupted", 400)
        try:
            limit = int(request.args.get("limit", "100"))
        except ValueError:
            return error("limit must be an integer", 400)
        if kind == "corrupted":
            capped = max(1, min(500, limit))
            items = store.list_corrupted(owner_id=g.user.id, limit=capped)
            if video_store is not None:
                items.extend(video_store.list_corrupted(owner_id=g.user.id, limit=capped))
            items.sort(key=lambda item: item.get("analyzed_at") or "", reverse=True)
            return jsonify(items=items[:capped])
        items = store.list_cleanup(kind=kind, limit=limit, owner_id=g.user.id)
        if kind in ("all", "low_quality"):
            capped = max(1, min(500, limit))
            corrupted = store.list_corrupted(owner_id=g.user.id, limit=capped)
            if video_store is not None:
                corrupted.extend(video_store.list_corrupted(owner_id=g.user.id, limit=capped))
            corrupted.sort(key=lambda item: item.get("analyzed_at") or "", reverse=True)
            seen = {i["asset_id"] for i in corrupted}
            items = [*corrupted, *(i for i in items if i["asset_id"] not in seen)][:capped]
        return jsonify(items=items)

    @bp.route("/photo-insights/<asset_id>/dismiss", methods=["POST"])
    def photo_insights_dismiss(asset_id):
        if not UUID_RE.match(asset_id):
            return error("asset_id must be a UUID", 400)
        owner = store.owner_of(asset_id)
        if owner is not None:
            if owner != g.user.id:
                return error("Only the photo owner can dismiss this item", 403)
            dismissed = store.dismiss(asset_id)
            if not dismissed:
                return error("Photo insight not found", 404)
            # Only the owner's key may untag it in Immich (T-104).
            owner_tagger = worker.tagger_for_asset(asset_id) if worker is not None else tagger
            if owner_tagger is not None:
                owner_tagger.remove_cleanup_tags(asset_id, dismissed.get("tags_applied"))
            return jsonify(status="dismissed", asset_id=asset_id)
        photo_fail_owner = store.failure_owner_of(asset_id)
        if photo_fail_owner is not None:
            if photo_fail_owner != g.user.id:
                return error("Only the photo owner can dismiss this item", 403)
            store.dismiss_failure(asset_id)
            owner_tagger = worker.tagger_for_owner(photo_fail_owner) if worker is not None else tagger
            if owner_tagger is not None:
                owner_tagger.remove_cleanup_tags(asset_id, ["ai/cleanup/low-quality"])
            return jsonify(status="dismissed", asset_id=asset_id)
        video_fail_owner = video_store.failure_owner_of(asset_id) if video_store is not None else None
        if video_fail_owner is not None:
            if video_fail_owner != g.user.id:
                return error("Only the photo owner can dismiss this item", 403)
            video_store.dismiss_failure(asset_id)
            owner_tagger = worker.tagger_for_owner(video_fail_owner) if worker is not None else tagger
            if owner_tagger is not None:
                owner_tagger.remove_cleanup_tags(asset_id, ["ai/cleanup/low-quality"])
            return jsonify(status="dismissed", asset_id=asset_id)
        return error("Photo insight not found", 404)

    @bp.route("/photo-insights/<asset_id>", methods=["DELETE"])
    def photo_insights_delete(asset_id):
        if not UUID_RE.match(asset_id):
            return error("asset_id must be a UUID", 400)
        owner = store.owner_of(asset_id)
        if owner is None:
            owner = store.failure_owner_of(asset_id)
        if owner is None and video_store is not None:
            owner = video_store.failure_owner_of(asset_id)
        if owner is not None and owner != g.user.id:
            return error("Only the photo owner can delete this item", 403)
        store.delete(asset_id)
        store.delete_failure(asset_id)
        store.remove_asset_from_similar_groups(asset_id)
        if video_store is not None:
            video_store.delete_failure(asset_id)
        return "", 204

    @bp.route("/photo-insights/delete-batch", methods=["POST"])
    def photo_insights_delete_batch():
        """Like DELETE /photo-insights/<id> for up to DELETE_BATCH_MAX ids in one call (T-109):
        Clean up trashing many photos at once. Others' photos are skipped and listed, not fatal."""
        ids = json_body().get("asset_ids")
        if not isinstance(ids, list) or not all(isinstance(i, str) and UUID_RE.match(i) for i in ids):
            return error("asset_ids must be a list of UUIDs", 400)
        if len(ids) > DELETE_BATCH_MAX:
            return error(f"at most {DELETE_BATCH_MAX} asset_ids per call", 400)
        ids = list(dict.fromkeys(ids))
        owners = store.owners_of(ids)
        for asset_id, owner in store.failure_owners_of(ids).items():
            owners.setdefault(asset_id, owner)
        if video_store is not None:
            for asset_id, owner in video_store.failure_owners_of(ids).items():
                owners.setdefault(asset_id, owner)
        forbidden = [i for i in ids if i in owners and owners[i] != g.user.id]
        deleted = [i for i in ids if i not in forbidden]
        for asset_id in deleted:
            store.delete(asset_id)
            store.delete_failure(asset_id)
            store.remove_asset_from_similar_groups(asset_id)
            if video_store is not None:
                video_store.delete_failure(asset_id)
        return jsonify(deleted=len(deleted), forbidden=forbidden)

    @bp.route("/photo-insights/similar", methods=["GET"])
    def photo_insights_similar():
        try:
            limit = int(request.args.get("limit", "50"))
        except ValueError:
            return error("limit must be an integer", 400)
        return jsonify(items=store.list_similar_groups(owner_id=g.user.id, limit=limit))

    @bp.route("/photo-insights/similar/<group_key>/dismiss", methods=["POST"])
    def photo_insights_dismiss_similar(group_key):
        owner = store.similar_group_owner(group_key)
        if owner is None:
            return error("Similar group not found", 404)
        if owner != g.user.id:
            return error("Only the owner can dismiss this group", 403)
        store.set_similar_group_status(group_key, "dismissed", owner_id=g.user.id)
        return jsonify(status="dismissed", group_key=group_key)

    @bp.route("/photo-insights/similar/<group_key>/resolve", methods=["POST"])
    def photo_insights_resolve_similar(group_key):
        owner = store.similar_group_owner(group_key)
        if owner is None:
            return error("Similar group not found", 404)
        if owner != g.user.id:
            return error("Only the owner can update this group", 403)
        store.set_similar_group_status(group_key, "resolved", owner_id=g.user.id)
        return jsonify(status="resolved", group_key=group_key)

    @bp.route("/photo-insights/album-suggestions", methods=["GET"])
    def photo_insights_album_suggestions():
        if worker is not None:
            server_uid = worker.server_user_id()
            if server_uid:
                store.claim_unowned_album_suggestions(server_uid)
        return jsonify(items=store.list_album_suggestions(owner_id=g.user.id))

    @bp.route("/photo-insights/album-suggestions/<path:cluster_key>/dismiss", methods=["POST"])
    def photo_insights_dismiss_album(cluster_key):
        owner = store.album_suggestion_owner(cluster_key)
        if owner is None:
            return error("Album suggestion not found", 404)
        if owner != g.user.id:
            return error("Only the owner can dismiss this album suggestion", 403)
        store.set_album_suggestion_status(cluster_key, "dismissed", owner_id=g.user.id)
        return jsonify(status="dismissed", cluster_key=cluster_key)

    @bp.route("/photo-insights/album-suggestions/<path:cluster_key>/created", methods=["POST"])
    def photo_insights_created_album(cluster_key):
        owner = store.album_suggestion_owner(cluster_key)
        if owner is None:
            return error("Album suggestion not found", 404)
        if owner != g.user.id:
            return error("Only the owner can update this album suggestion", 403)
        store.set_album_suggestion_status(cluster_key, "created", owner_id=g.user.id)
        return jsonify(status="created", cluster_key=cluster_key)

    return bp
