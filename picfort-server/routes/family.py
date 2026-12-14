"""Family profiles and Immich person link Blueprint."""

import os

from flask import Blueprint, g, jsonify, request, send_file

from family import FamilyStore

from .helpers import PHOTO_MIME_TYPES, _send_private_photo, error, json_body


def family_blueprint(family: FamilyStore) -> Blueprint:
    bp = Blueprint("family", __name__)

    @bp.route("/family", methods=["GET"])
    def get_family():
        return jsonify(profiles=family.profiles())

    @bp.route("/family/people", methods=["GET"])
    def get_my_family_people():
        return jsonify(people=family.my_people(g.user.id))

    @bp.route("/family/<user_id>/person", methods=["PUT"])
    def link_family_person(user_id):
        return jsonify(family.link_person(user_id, g.user.id, json_body()))

    @bp.route("/family/<user_id>/person", methods=["DELETE"])
    def unlink_family_person(user_id):
        family.unlink_person(user_id, g.user.id)
        return "", 204

    @bp.route("/family/members", methods=["POST"])
    def add_family_member():
        return jsonify(family.add_member(g.user.id, json_body())), 201

    @bp.route("/family/<user_id>", methods=["DELETE"])
    def delete_family_member(user_id):
        family.delete_member(user_id)
        return "", 204

    @bp.route("/family/<user_id>", methods=["PATCH"])
    def update_family_member(user_id):
        return jsonify(family.update(user_id, g.user.id, json_body()))

    @bp.route("/family/<user_id>/photo", methods=["PUT"])
    def put_family_photo(user_id):
        upload = request.files.get("photo")
        data = upload.read() if upload and upload.filename else b""
        return jsonify(family.set_photo(user_id, g.user.id, data))

    @bp.route("/family/<user_id>/photo", methods=["DELETE"])
    def delete_family_photo(user_id):
        family.delete_photo(user_id, g.user.id)
        return "", 204

    @bp.route("/family/photo/<filename>")
    def family_photo(filename):
        path = family.photo_path(filename)
        if path is None:
            return error("Photo not found", 404)
        mimetype = PHOTO_MIME_TYPES[filename.rsplit(".", 1)[1]]
        resp = send_file(os.path.abspath(path), mimetype=mimetype, max_age=365 * 24 * 3600)
        resp.cache_control.private = True
        resp.cache_control.public = False
        return resp

    return bp
