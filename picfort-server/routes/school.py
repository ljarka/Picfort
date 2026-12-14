"""School timetables Blueprint."""

import os

from flask import Blueprint, g, jsonify, request, send_file

from school import SchoolStore

from .helpers import PHOTO_MIME_TYPES, _send_private_photo, error, json_body


def school_blueprint(school: SchoolStore) -> Blueprint:
    bp = Blueprint("school", __name__)

    @bp.route("/school", methods=["GET"])
    def get_school():
        return jsonify(children=school.children(g.user.id))

    @bp.route("/school/children", methods=["POST"])
    def create_child():
        return jsonify(school.create_child(g.user.id, json_body())), 201

    @bp.route("/school/children/<int:child_id>", methods=["PATCH"])
    def update_child(child_id):
        return jsonify(school.update_child(child_id, g.user.id, json_body()))

    @bp.route("/school/children/<int:child_id>", methods=["DELETE"])
    def delete_child(child_id):
        school.delete_child(child_id)
        return "", 204

    @bp.route("/school/children/<int:child_id>/photo", methods=["PUT"])
    def put_child_photo(child_id):
        upload = request.files.get("photo")
        data = upload.read() if upload and upload.filename else b""
        return jsonify(school.set_photo(child_id, g.user.id, data))

    @bp.route("/school/children/<int:child_id>/photo", methods=["DELETE"])
    def delete_child_photo(child_id):
        school.delete_photo(child_id)
        return "", 204

    @bp.route("/school/children/photo/<filename>")
    def child_photo(filename):
        path = school.photo_path(filename)
        if path is None:
            return error("Photo not found", 404)
        mimetype = PHOTO_MIME_TYPES[filename.rsplit(".", 1)[1]]
        resp = send_file(os.path.abspath(path), mimetype=mimetype, max_age=365 * 24 * 3600)
        resp.cache_control.private = True
        resp.cache_control.public = False
        return resp

    @bp.route("/school/children/<int:child_id>/person", methods=["PUT"])
    def link_child_person(child_id):
        return jsonify(school.link_person(child_id, g.user.id, json_body()))

    @bp.route("/school/children/<int:child_id>/person", methods=["DELETE"])
    def unlink_child_person(child_id):
        school.unlink_person(child_id, g.user.id)
        return "", 204

    @bp.route("/school/children/<int:child_id>/periods", methods=["PUT"])
    def put_periods(child_id):
        return jsonify(school.set_periods(child_id, g.user.id, request.get_json(silent=True)))

    @bp.route("/school/children/<int:child_id>/copy-periods", methods=["POST"])
    def copy_periods(child_id):
        return jsonify(school.copy_periods(child_id, g.user.id, json_body()))

    @bp.route("/school/children/<int:child_id>/entries", methods=["POST"])
    def create_entry(child_id):
        return jsonify(school.create_entry(child_id, g.user.id, json_body())), 201

    @bp.route("/school/children/<int:child_id>/entries/<int:entry_id>", methods=["PATCH"])
    def update_entry(child_id, entry_id):
        return jsonify(school.update_entry(child_id, entry_id, g.user.id, json_body()))

    @bp.route("/school/children/<int:child_id>/entries/<int:entry_id>", methods=["DELETE"])
    def delete_entry(child_id, entry_id):
        school.delete_entry(child_id, entry_id)
        return "", 204

    @bp.route("/school/children/<int:child_id>/copy-day", methods=["POST"])
    def copy_day(child_id):
        return jsonify(school.copy_day(child_id, g.user.id, json_body()))

    return bp
