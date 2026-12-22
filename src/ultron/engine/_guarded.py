"""Decorador dos motores: toda chamada a provedor de terceiros passa por model_guard."""

from __future__ import annotations

import functools
import inspect
from typing import Any

from ultron.server import model_guard


def _call(engine: Any, messages: Any, model: str) -> model_guard.Call:
    return model_guard.Call(engine._guard_provider(model), messages, model)


def guarded(fn: Any) -> Any:
    """Para generate, stream e stream_full: manda as mensagens redigidas, conta o orçamento e
    alimenta o disjuntor. O motor diz quem responde em ``_guard_provider(model)``."""
    if inspect.isasyncgenfunction(fn):

        @functools.wraps(fn)
        async def stream(self: Any, messages: Any, *, model: str, **kwargs: Any) -> Any:
            with _call(self, messages, model) as guard:
                async for item in fn(self, guard.messages, model=model, **kwargs):
                    guard.count(item if isinstance(item, str) else getattr(item, "content", None))
                    yield item

        return stream

    @functools.wraps(fn)
    def generate(self: Any, messages: Any, *, model: str, **kwargs: Any) -> Any:
        with _call(self, messages, model) as guard:
            result = fn(self, guard.messages, model=model, **kwargs)
            guard.count(result.get("content") if isinstance(result, dict) else None)
            return result

    return generate


__all__ = ["guarded"]
