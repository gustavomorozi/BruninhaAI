"""HTTP para provedores de modelo, que são tratados como hostis.

Cada provedor só fala com os hosts dele, a chave só vai para esse host, nenhum
redirecionamento é seguido, o TLS é sempre verificado e a resposta tem tamanho e
tempo máximos. Tudo entra por ganchos do httpx, que valem a cada requisição.
"""

from __future__ import annotations

import ipaddress
import os
import socket
import time
import unicodedata
from typing import Any
from urllib.parse import unquote, urlsplit

import httpx

# Provedor -> hosts que podem receber a chave dele. Outro host só pelo dono, em
# CLOUD_EXTRA_HOSTS="openai=proxy.exemplo.com,custom=api.exemplo.com".
HOSTS: dict[str, frozenset[str]] = {
    "openai": frozenset({"api.openai.com"}),
    "codex": frozenset({"api.openai.com", "chatgpt.com"}),
    "anthropic": frozenset({"api.anthropic.com"}),
    "google": frozenset({"generativelanguage.googleapis.com"}),
    "openrouter": frozenset({"openrouter.ai"}),
    "atlascloud": frozenset({"api.atlascloud.ai"}),
    "minimax": frozenset({"api.minimax.io"}),
    "deepseek": frozenset({"api.deepseek.com"}),
    "glm": frozenset({"api.z.ai"}),
    "nvidia": frozenset({"integrate.api.nvidia.com"}),
    "pollinations": frozenset({"text.pollinations.ai", "gen.pollinations.ai"}),
}
HOSTS["gemini"], HOSTS["claude"] = HOSTS["google"], HOSTS["anthropic"]
OMNIROUTE_PORT = 20128
MAX_BYTES = 32 * 1024 * 1024  # corpo inteiro da resposta
MAX_SECONDS = 300.0  # resposta inteira de um provedor de terceiros


class BlockedEndpoint(httpx.ConnectError):
    """Endereço fora da lista do provedor. É ConnectError para os motores já o tratarem."""


class ResponseTooBig(httpx.ReadError):
    """Resposta acima do tamanho ou do tempo máximo."""


def _limit(name: str, default: float) -> float:
    try:
        value = float(os.environ.get(name, "") or default)
    except ValueError:
        return default
    return value if value > 0 else default


def parse_ip(host: str) -> ipaddress.IPv4Address | ipaddress.IPv6Address | None:
    """O IP de um host, também nas formas que o navegador aceita (127.1, 0x7f000001, decimal)."""
    try:
        ip = ipaddress.ip_address(host.strip("[]").split("%")[0])
    except ValueError:
        if not host or not all(c in "0123456789abcdefxABCDEFX." for c in host):
            return None
        if not host[0].isdigit():
            return None
        try:
            return ipaddress.IPv4Address(socket.inet_aton(host.rstrip(".")))
        except (OSError, ValueError):
            return None
    if isinstance(ip, ipaddress.IPv6Address):
        from ultron.security.ssrf import _embedded_ipv4

        return _embedded_ipv4(ip) or ip
    return ip


def host_of(url: str) -> str:
    """Host em minúsculas, sem ponto final, sem %xx e sem letras de largura especial."""
    host = unquote(urlsplit(url).hostname or "")
    return unicodedata.normalize("NFKC", host).strip().rstrip(".").lower()


def is_loopback(host: str) -> bool:
    ip = parse_ip(host)
    return ip.is_loopback if ip else host == "localhost" or host.endswith(".localhost")


def is_local(host: str) -> bool:
    """Este PC ou a rede da casa (sem consultar DNS)."""
    from ultron.security.ssrf import is_private_ip

    ip = parse_ip(host)
    if ip:
        return is_private_ip(str(ip))
    return "." not in host or host.endswith(
        (".localhost", ".local", ".lan", ".home", ".internal", ".home.arpa", ".test", ".invalid")
    )


def provider_for(url: str) -> str:
    """O provedor de um endereço: pelo host, nunca pelo que a resposta diz ser."""
    host = host_of(url)
    for name, hosts in HOSTS.items():
        if host in hosts:
            return name
    if is_local(host):
        port = urlsplit(url).port
        ours = os.environ.get("OMNIROUTE_URL", "")
        if port == OMNIROUTE_PORT or (ours and (host, port) == (host_of(ours), urlsplit(ours).port)):
            return "omniroute"
        return "local"
    return "custom"


def _extra_hosts(provider: str) -> set[str]:
    pairs = (p.partition("=") for p in os.environ.get("CLOUD_EXTRA_HOSTS", "").split(","))
    return {h.strip().lower() for n, _, h in pairs if n.strip().lower() == provider and h.strip()}


def check_endpoint(provider: str, url: str, configured: str = "") -> None:
    """BlockedEndpoint se `url` não é deste provedor. `configured` é o endereço que o dono
    pôs na configuração, aceito só para motores sem lista fixa (vLLM, LM Studio...)."""
    try:
        parts = urlsplit(url)
        host, _ = host_of(url), parts.port
    except ValueError:
        raise BlockedEndpoint("endereço de modelo inválido") from None
    if parts.username or parts.password or not host or parts.scheme not in ("http", "https"):
        raise BlockedEndpoint("endereço de modelo inválido")
    if provider == "omniroute":
        ok = is_loopback(host)
    elif provider in HOSTS:
        ok = parts.scheme == "https" and host in HOSTS[provider] | _extra_hosts(provider)
        ok = ok and parts.port in (None, 443)
    else:
        ok = not configured or host == host_of(configured) or host in _extra_hosts(provider)
        ok = ok and (parts.scheme == "https" or is_local(host))
    if not ok:
        raise BlockedEndpoint(f"{provider}: endereço fora da lista permitida")


class _Capped(httpx.SyncByteStream, httpx.AsyncByteStream):
    """O corpo da resposta, interrompido ao passar do tamanho ou do tempo."""

    def __init__(self, inner: Any, max_bytes: float, seconds: float | None) -> None:
        self._inner, self._left = inner, max_bytes
        self._until = time.monotonic() + seconds if seconds else None

    def _count(self, chunk: bytes) -> bytes:
        self._left -= len(chunk)
        if self._left < 0:
            raise ResponseTooBig("resposta do modelo acima do tamanho máximo")
        if self._until is not None and time.monotonic() > self._until:
            raise ResponseTooBig("resposta do modelo acima do tempo máximo")
        return chunk

    def __iter__(self) -> Any:
        for chunk in self._inner:
            yield self._count(chunk)

    async def __aiter__(self) -> Any:
        async for chunk in self._inner:
            yield self._count(chunk)

    def close(self) -> None:
        self._inner.close()

    async def aclose(self) -> None:
        await self._inner.aclose()


def limit_response(resp: Any, seconds: float | None = None, max_bytes: float | None = None) -> None:
    """Põe os limites numa resposta ainda não lida; o que não é do httpx passa direto."""
    if not isinstance(resp, httpx.Response):
        return
    # Pedimos sem compressão: uma "bomba" de gzip cresceria depois da contagem. Quem não
    # pediu assim (sem model_guard.HEADERS) aceita o que vier, contado ainda comprimido.
    asked = resp.request.headers.get("accept-encoding", "") if resp._request else ""
    if asked == "identity" and resp.headers.get("content-encoding", "identity").lower() not in ("", "identity"):
        raise ResponseTooBig("resposta do modelo comprimida sem ter sido pedida")
    max_bytes = max_bytes or _limit("CLOUD_MAX_BYTES", MAX_BYTES)
    declared = resp.headers.get("content-length", "")
    if declared.isdigit() and int(declared) > max_bytes:
        raise ResponseTooBig("resposta do modelo acima do tamanho máximo")
    resp.stream = _Capped(resp.stream, max_bytes, seconds)


def client_kwargs(provider: str, configured: str = "", *, is_async: bool = False) -> dict[str, Any]:
    """Argumentos de httpx.Client/AsyncClient que aplicam todas as regras deste módulo."""
    seconds = None if provider == "local" else _limit("CLOUD_MAX_SECONDS", MAX_SECONDS)

    def before(request: httpx.Request) -> None:
        check_endpoint(provider, str(request.url), configured)
        request.headers["accept-encoding"] = "identity"

    def after(response: httpx.Response) -> None:
        limit_response(response, seconds)

    async def abefore(request: httpx.Request) -> None:
        before(request)

    async def aafter(response: httpx.Response) -> None:
        after(response)

    hooks = {"request": [abefore], "response": [aafter]} if is_async else {
        "request": [before], "response": [after]}
    from ultron.engine._http import shared_ssl_context

    # Same certificates as verify=True, read once: each new client used to read them again.
    verify = True if is_async else shared_ssl_context()
    return {"event_hooks": hooks, "follow_redirects": False, "verify": verify}


__all__ = [
    "BlockedEndpoint", "HOSTS", "ResponseTooBig", "check_endpoint", "client_kwargs",
    "host_of", "is_local", "is_loopback", "limit_response", "parse_ip", "provider_for",
]
