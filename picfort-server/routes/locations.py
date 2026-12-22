"""Family map Blueprint: each member's last position (T-150, ADR 0027)."""

from flask import Blueprint, g, jsonify

from locations import LocationStore

from .helpers import json_body


def locations_blueprint(locations: LocationStore) -> Blueprint:
    bp = Blueprint("locations", __name__)

    @bp.after_request
    def never_cached(resp):
        resp.headers["Cache-Control"] = "private, no-store"
        return resp

    @bp.route("/locations", methods=["GET"])
    def get_locations():
        return jsonify(locations=locations.all())

    # Always the caller's own position: the user comes from the token, never from the request.
    @bp.route("/locations/me", methods=["PUT"])
    def put_my_location():
        locations.put(g.user.id, json_body())
        return "", 204

    @bp.route("/locations/me", methods=["DELETE"])
    def delete_my_location():
        locations.delete(g.user.id)
        return "", 204

    return bp
