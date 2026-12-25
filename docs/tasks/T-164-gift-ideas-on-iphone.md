# T-164 — Gift ideas on an iPhone

**Status:** draft
**Component:** iOS, `:shared:shopping`, `:shared:events`
**Depends on:** T-163
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md)

## Goal

The wishlist above the shopping lists and the gift ideas in an event's detail also show on the iPhone.

## To decide while writing the brief

- `WishlistApi`, `WishlistRepository` and the cards can move as they are (T-162 leaves a slot for them).
- The sheet uses Android's WebView when the server finds no picture: leave it out on the iPhone at first, or use WKWebView.
- `WishlistItem` and `WishlistProvider` move to common code; the event detail has a slot for its section since T-160.
