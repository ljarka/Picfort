"""Shopping lists, receipts, spending, and wishlist Blueprint."""

from flask import Blueprint, current_app, g, jsonify, request

from shopping import ShoppingStore
from store import StoreError

from .helpers import _send_private_photo, error, json_body


def shopping_blueprint(shopping: ShoppingStore) -> Blueprint:
    bp = Blueprint("shopping", __name__)

    @bp.route("/lists", methods=["GET"])
    def get_lists():
        return jsonify(shopping.lists(archived=request.args.get("archived") == "1"))

    @bp.route("/lists", methods=["POST"])
    def create_list():
        body = json_body()
        return jsonify(shopping.create(g.user.id, body.get("title"), body.get("items"))), 201

    @bp.route("/lists/<int:list_id>", methods=["GET"])
    def get_list(list_id):
        lst = shopping.get(list_id)
        etag = f"{lst['id']}-{lst['revision']}"
        if request.if_none_match.contains(etag):
            resp = current_app.response_class(status=304)
        else:
            resp = jsonify(lst)
        resp.set_etag(etag)
        return resp

    @bp.route("/lists/<int:list_id>", methods=["PATCH"])
    def update_list(list_id):
        return jsonify(shopping.update(list_id, json_body()))

    @bp.route("/lists/<int:list_id>", methods=["DELETE"])
    def delete_list(list_id):
        shopping.delete(list_id, g.user.id)
        return "", 204

    @bp.route("/lists/<int:list_id>/uncheck-all", methods=["POST"])
    def uncheck_all(list_id):
        return jsonify(shopping.uncheck_all(list_id))

    @bp.route("/lists/<int:list_id>/delete-checked", methods=["POST"])
    def delete_checked(list_id):
        return jsonify(shopping.delete_checked(list_id))

    @bp.route("/lists/<int:list_id>/items", methods=["POST"])
    def add_item(list_id):
        return jsonify(shopping.add_item(list_id, g.user.id, json_body())), 201

    @bp.route("/lists/<int:list_id>/items/<int:item_id>", methods=["PATCH"])
    def update_item(list_id, item_id):
        return jsonify(shopping.update_item(list_id, item_id, g.user.id, json_body()))

    @bp.route("/lists/<int:list_id>/items/<int:item_id>", methods=["DELETE"])
    def delete_item(list_id, item_id):
        shopping.delete_item(list_id, item_id)
        return "", 204

    # Receipts and spending (T-020)

    @bp.route("/receipts", methods=["GET"])
    def get_receipts():
        month = request.args.get("month")
        raw_list_id = request.args.get("list_id")
        list_id = None
        if raw_list_id is not None:
            try:
                list_id = int(raw_list_id)
            except ValueError:
                raise StoreError("list_id must be an integer")
        return jsonify(shopping.receipts(month=month, list_id=list_id))

    @bp.route("/receipts", methods=["POST"])
    def create_receipt():
        upload = request.files.get("photo")
        photo = upload.read() if upload and upload.filename else None
        raw_list_id = request.form.get("list_id")
        list_id = None
        if raw_list_id is not None and raw_list_id != "":
            try:
                list_id = int(raw_list_id)
            except ValueError:
                raise StoreError("list_id must be an integer")
        payer_id = request.form.get("payer_id")
        if payer_id == "":
            raise StoreError("payer_id must not be empty")
        raw_total = request.form.get("total_minor")
        total_minor = None
        if raw_total is not None and raw_total != "":
            try:
                total_minor = int(raw_total)
            except ValueError:
                raise StoreError("total_minor must be an integer")
        receipt = shopping.create_receipt(
            g.user.id,
            photo,
            request.form.get("date"),
            list_id=list_id,
            payer_id=payer_id,
            shop=request.form.get("shop"),
            total_minor=total_minor,
        )
        return jsonify(receipt), 201

    @bp.route("/receipts/<int:receipt_id>", methods=["GET"])
    def get_receipt(receipt_id):
        return jsonify(shopping.get_receipt(receipt_id))

    @bp.route("/receipts/<int:receipt_id>", methods=["PATCH"])
    def update_receipt(receipt_id):
        return jsonify(shopping.update_receipt(receipt_id, json_body()))

    @bp.route("/receipts/<int:receipt_id>", methods=["DELETE"])
    def delete_receipt(receipt_id):
        shopping.delete_receipt(receipt_id, g.user.id)
        return "", 204

    @bp.route("/receipts/photo/<filename>")
    def receipt_photo(filename):
        return _send_private_photo(shopping.receipt_photo_path(filename), filename)

    @bp.route("/spending", methods=["GET"])
    def get_spending():
        return jsonify(shopping.spending(request.args.get("from"), request.args.get("to")))

    # Wishlist (T-041)

    @bp.route("/wishlist/preview", methods=["POST"])
    def preview_wishlist():
        body = json_body()
        return jsonify(shopping.preview_wishlist_url(body.get("url")))

    @bp.route("/wishlist", methods=["GET"])
    def get_wishlist():
        raw_event_id = request.args.get("event_id")
        event_id = None
        if raw_event_id is not None:
            try:
                event_id = int(raw_event_id)
            except ValueError:
                raise StoreError("event_id must be an integer")
        raw_bought = request.args.get("bought")
        bought = None
        if raw_bought is not None:
            if raw_bought not in ("0", "1"):
                raise StoreError("bought must be 0 or 1")
            bought = raw_bought == "1"
        return jsonify(items=shopping.wishlist(event_id=event_id, bought=bought))

    @bp.route("/wishlist", methods=["POST"])
    def create_wishlist_item():
        return jsonify(shopping.create_wishlist_item(g.user.id, json_body())), 201

    @bp.route("/wishlist/<int:item_id>", methods=["PATCH"])
    def update_wishlist_item(item_id):
        return jsonify(shopping.update_wishlist_item(item_id, json_body()))

    @bp.route("/wishlist/<int:item_id>", methods=["DELETE"])
    def delete_wishlist_item(item_id):
        shopping.delete_wishlist_item(item_id, g.user.id)
        return "", 204

    @bp.route("/wishlist/<int:item_id>/photo", methods=["PUT"])
    def put_wishlist_photo(item_id):
        upload = request.files.get("photo")
        data = upload.read() if upload and upload.filename else b""
        return jsonify(shopping.set_wishlist_photo(item_id, data))

    @bp.route("/wishlist/photo/<filename>")
    def wishlist_photo(filename):
        return _send_private_photo(shopping.wishlist_photo_path(filename), filename)

    return bp
