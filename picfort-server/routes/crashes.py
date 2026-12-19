"""Crash and ANR reports Blueprint."""

from flask import Blueprint, g, jsonify

from crashes import CrashStore

from .helpers import json_body


def crashes_blueprint(crashes: CrashStore, on_new=None) -> Blueprint:
    """`on_new()`: called after reports are stored (wakes the retracer, T-149)."""
    bp = Blueprint("crashes", __name__)

    @bp.route("/crashes", methods=["POST"])
    def post_crashes():
        body = json_body()
        accepted = crashes.add_batch(g.user.id, body.get("reports"))
        if accepted and on_new is not None:
            on_new()
        return jsonify(accepted=accepted), 201

    return bp
