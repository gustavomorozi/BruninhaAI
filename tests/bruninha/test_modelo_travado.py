"""Um servidor de modelo que aceita a conexão e nunca responde não segura a abertura do programa."""

import pytest

httpx = pytest.importorskip("httpx")

from ultron.engine.ollama import OllamaEngine  # noqa: E402
from ultron.engine.openai_compat_engines import LlamaCppEngine  # noqa: E402


@pytest.mark.parametrize("motor", [OllamaEngine, LlamaCppEngine])
def test_lista_de_modelos_nao_espera_para_sempre(motor):
    prazos = []

    def mudo(pedido):
        prazos.append(pedido.extensions["timeout"]["read"])
        raise httpx.ReadTimeout("sem resposta", request=pedido)

    m = motor(host="http://127.0.0.1:1")
    m._client = httpx.Client(base_url="http://127.0.0.1:1", timeout=1800, transport=httpx.MockTransport(mudo))
    assert m.list_models() == []
    assert prazos and max(prazos) <= 10
