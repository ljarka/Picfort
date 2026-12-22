"""Family Wall Blueprint."""

import logging

from flask import Blueprint, g, jsonify, request
from werkzeug.exceptions import RequestEntityTooLarge

import wall_links
from wall import DEFAULT_LIMIT, MAX_LIMIT, MAX_PHOTO_BYTES, WallError, WallStore

from .helpers import _int_arg, _send_private_photo, error, json_body

log = logging.getLogger("server")


def wall_blueprint(wall: WallStore) -> Blueprint:
    bp = Blueprint("wall", __name__)

    @bp.app_errorhandler(RequestEntityTooLarge)
    def too_large(_):
        return error("The photo is larger than 10 MB", 413)

    def own_post(post_id):
        """(post, None) if it exists and belongs to the caller, else (None, error response)."""
        post = wall.get(post_id)
        if post is None:
            return None, error("Post not found", 404)
        if post["author_id"] != g.user.id:
            return None, error("Only the author can change this post", 403)
        return post, None

    @bp.route("/wall", methods=["GET"])
    def list_posts():
        try:
            limit = int(request.args.get("limit", DEFAULT_LIMIT))
        except ValueError:
            return error("limit must be a number", 400)
        if not 1 <= limit <= MAX_LIMIT:
            return error(f"limit must be between 1 and {MAX_LIMIT}", 400)
        return jsonify(wall.list(limit))

    @bp.route("/wall", methods=["POST"])
    def create_post():
        upload = request.files.get("photo")
        photo = upload.read() if upload and upload.filename else None
        try:
            form = request.form
            post = wall.create(
                g.user.id, g.user.name, form.get("text"), photo, form.get("lat"), form.get("lon"), form.get("place")
            )
        except WallError as e:
            return error(str(e), e.status)
        log.info("Wall post %s by %s", post["id"], post["author"])
        return jsonify(post), 201

    @bp.route("/wall/<int:post_id>", methods=["GET"])
    def get_post(post_id):
        post = wall.get(post_id)
        return jsonify(post) if post else error("Post not found", 404)

    @bp.route("/wall/<int:post_id>", methods=["DELETE"])
    def delete_post(post_id):
        _, failure = own_post(post_id)
        if failure:
            return failure
        wall.delete(post_id)
        return "", 204

    @bp.route("/wall/<int:post_id>/pin", methods=["PUT"])
    def pin_post(post_id):
        _, failure = own_post(post_id)
        if failure:
            return failure
        return jsonify(wall.toggle_pin(post_id))

    @bp.route("/wall/places", methods=["GET"])
    def list_places():
        resp = jsonify(items=wall.places())
        resp.headers["Cache-Control"] = "private, no-store"
        return resp

    @bp.route("/wall/<int:post_id>/place", methods=["DELETE"])
    def remove_place(post_id):
        _, failure = own_post(post_id)
        if failure:
            return failure
        return jsonify(wall.remove_place(post_id))

    @bp.route("/wall/<int:post_id>/reactions", methods=["PUT"])
    def add_reaction(post_id):
        post = wall.react(post_id, g.user.id, g.user.name, json_body().get("emoji"))
        return jsonify(post) if post else error("Post not found", 404)

    @bp.route("/wall/<int:post_id>/reactions", methods=["DELETE"])
    def remove_reaction(post_id):
        post = wall.unreact(post_id, g.user.id, request.args.get("emoji"))
        return jsonify(post) if post else error("Post not found", 404)

    @bp.route("/wall/first-reactions", methods=["GET"])
    def first_reactions():
        return jsonify(items=wall.first_reactions(g.user.id, request.args.get("since")))

    @bp.route("/wall/<int:post_id>/comments", methods=["GET"])
    def list_comments(post_id):
        comments = wall.comments(post_id)
        return jsonify(items=comments) if comments is not None else error("Post not found", 404)

    @bp.route("/wall/<int:post_id>/comments", methods=["POST"])
    def add_comment(post_id):
        try:
            comment = wall.add_comment(post_id, g.user.id, g.user.name, json_body().get("text"))
        except WallError as e:
            return error(str(e), e.status)
        return (jsonify(comment), 201) if comment else error("Post not found", 404)

    @bp.route("/wall/<int:post_id>/comments/<int:comment_id>", methods=["DELETE"])
    def delete_comment(post_id, comment_id):
        try:
            wall.delete_comment(post_id, comment_id, g.user.id)
        except WallError as e:
            return error(str(e), e.status)
        return "", 204

    @bp.route("/wall/new-comments", methods=["GET"])
    def new_comments():
        try:
            return jsonify(items=wall.new_comments(g.user.id, request.args.get("since")))
        except WallError as e:
            return error(str(e), e.status)

    @bp.route("/wall/photo/<filename>")
    def wall_photo(filename):
        return _send_private_photo(wall.photo_path(filename), filename)

    return bp
