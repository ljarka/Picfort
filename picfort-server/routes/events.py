"""Family events Blueprint."""

from flask import Blueprint, g, jsonify, request

from events import DEFAULT_LIMIT as EVENTS_DEFAULT_LIMIT, EventStore
from store import StoreError

from .helpers import _int_arg, error, json_body


def events_blueprint(events: EventStore) -> Blueprint:
    bp = Blueprint("events", __name__)

    @bp.route("/events", methods=["GET"])
    def get_events():
        after = request.args.get("after")
        before = request.args.get("before")
        if (after is None) == (before is None):
            raise StoreError("Specify either after or before")
        if after is not None:
            return jsonify(events.upcoming(after))
        limit = _int_arg("limit", EVENTS_DEFAULT_LIMIT)
        offset = _int_arg("offset", 0)
        return jsonify(events.past(before, limit=limit, offset=offset))

    @bp.route("/events", methods=["POST"])
    def create_event():
        body = json_body()
        if "kind" in body or "member_id" in body:
            return error("kind and member_id are managed by the server", 400)
        return jsonify(events.create(g.user.id, body)), 201

    @bp.route("/events/<int:event_id>", methods=["GET"])
    def get_event(event_id):
        return jsonify(events.get(event_id, on=request.args.get("on")))

    @bp.route("/events/<int:event_id>", methods=["PATCH"])
    def update_event(event_id):
        return jsonify(events.update(event_id, json_body()))

    @bp.route("/events/<int:event_id>", methods=["DELETE"])
    def delete_event(event_id):
        events.delete(event_id, g.user.id)
        return "", 204

    return bp
