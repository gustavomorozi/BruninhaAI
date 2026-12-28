"""Um servidor de modelo que aceita a conexão e nunca responde não segura a abertura do programa."""

import socket
import time

import pytest

pytest.importorskip("httpx")

from ultron.engine.ollama import OllamaEngine  # noqa: E402
from ultron.engine.openai_compat_engines import LlamaCppEngine  # noqa: E402


@pytest.mark.parametrize("motor", [OllamaEngine, LlamaCppEngine])
def test_lista_de_modelos_nao_espera_para_sempre(motor):
    with socket.create_server(("127.0.0.1", 0)) as mudo:
        inicio = time.monotonic()
        assert motor(host=f"http://127.0.0.1:{mudo.getsockname()[1]}").list_models() == []
        assert time.monotonic() - inicio < 15
