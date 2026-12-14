"""Family join invite Blueprint."""

import logging

from flask import Blueprint, g, jsonify, request

from invites import InviteStore, TooManyWrongCodes

from .helpers import client_address, error, json_body

log = logging.getLogger("server")
JOIN_PATH = "/join"


def invites_blueprint(invites: InviteStore, api_key: str) -> Blueprint:
    bp = Blueprint("invites", __name__)

    @bp.route("/invites", methods=["POST"])
    def create_invite():
        return jsonify(invites.create(g.user.id, json_body())), 201

    @bp.route("/invites", methods=["DELETE"])
    def withdraw_invite():
        invites.withdraw(g.user.id)
        return "", 204

    @bp.route(JOIN_PATH, methods=["POST"])
    def join():
        body = request.get_json(silent=True)
        code = body.get("code") if isinstance(body, dict) else None
        try:
            payload = invites.redeem(code, client_address())
        except TooManyWrongCodes as e:
            return error(str(e), 429, retry_after=e.retry_after)
        log.info("Invite redeemed from %s", client_address())
        return jsonify(
            immich_url=payload["immich_url"],
            immich_home_url=payload["immich_home_url"],
            api_key=api_key,
            servers=payload["servers"],
        )

    return bp
