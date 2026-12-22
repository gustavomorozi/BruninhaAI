"""Origin guard: a web page the user happens to visit must not drive this server.

CORS only stops a page from *reading* answers. Requests that need no preflight
(form posts, text/plain, uploads, images) still run, and WebSockets ignore CORS
altogether. This guard covers every route and both protocols, on two headers that
browsers always set and pages cannot forge:

- Origin present: it must be a configured UI origin, or this very server.
- Origin absent: refused only if the browser says the request is cross-site.

Programs (tray app, CLI, webhook senders) send neither header and pass; their own
checks (API key, phone key, webhook signature) still apply.
"""

from __future__ import annotations

import re
from collections.abc import Iterable
from urllib.parse import urlsplit

_API = re.compile(r"^/(?:v1|api|webhooks|metrics|health)(?:/|$)")
# The identity provider sends the browser back here, and the UI (another origin in
# the packaged app) opens the first step in a window: real navigations, not requests.
_OAUTH = re.compile(r"^/v1/connectors/[^/]+/oauth/(?:start|callback)$")
_DEFAULT_PORT = {"http": ":80", "https": ":443"}


def _same_server(origin: str, host: str) -> bool:
    """The page came from the address it is calling (the UI this server serves).

    A DNS-rebinding page also matches; phone_link's Host check refuses that one."""
    try:
        parts = urlsplit(origin)
    except ValueError:
        return False
    port = _DEFAULT_PORT.get(parts.scheme)
    if port is None or not parts.netloc or not host:
        return False
    return parts.netloc.lower().removesuffix(port) == host.lower().removesuffix(port)


def allowed(scope, origins: frozenset[str]) -> bool:  # noqa: ANN001
    """May this ASGI http/websocket request go on?"""
    headers: dict[bytes, list[str]] = {}
    for key, value in scope["headers"]:
        headers.setdefault(key.lower(), []).append(value.decode("latin-1").strip())

    if sent := headers.get(b"origin"):
        host = (headers.get(b"host") or [""])[0]
        return all(o in origins or _same_server(o, host) for o in sent)

    if "cross-site" not in headers.get(b"sec-fetch-site", []):
        return True
    # A link to the UI, or an OAuth step: a top-level GET page load, nothing else.
    path = scope.get("path", "")
    return (
        scope["type"] == "http"
        and scope["method"] == "GET"
        and headers.get(b"sec-fetch-mode") == ["navigate"]
        and headers.get(b"sec-fetch-dest") == ["document"]
        and (bool(_OAUTH.match(path)) or not _API.match(path))
    )


class OriginGuard:
    """Pure ASGI middleware, so it also sees WebSocket handshakes."""

    def __init__(self, app, origins: Iterable[str] = ()) -> None:  # noqa: ANN001
        self.app = app
        self.origins = frozenset(o for o in origins if o not in ("*", "null"))

    async def __call__(self, scope, receive, send) -> None:  # noqa: ANN001
        if scope["type"] not in ("http", "websocket") or allowed(scope, self.origins):
            await self.app(scope, receive, send)
            return
        if scope["type"] == "websocket":
            await receive()  # the connect message; closing now rejects the handshake
            await send({"type": "websocket.close", "code": 1008})
            return
        from starlette.responses import JSONResponse

        refusal = JSONResponse({"detail": "Origin not allowed"}, status_code=403)
        await refusal(scope, receive, send)
