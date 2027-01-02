"""O holograma de qualquer assunto: o que vai à IA e o que volta dela."""

from __future__ import annotations

import pytest

from ultron.server import desenho, ultron_brain


class _R:
    def __init__(self, texto):
        self.texto, self.text = texto, ""

    def raise_for_status(self):
        return None

    def json(self):
        return {"choices": [{"message": {"content": self.texto}}]}


@pytest.fixture
def ia(monkeypatch):
    idas = []
    desenho._feitos.clear()
    monkeypatch.setattr(ultron_brain, "_endpoint", lambda m: ("http://localhost:20128/v1/chat/completions", {}, m))
    monkeypatch.setattr(ultron_brain, "_skip_dead_omniroute", lambda *a: False)

    def responde(texto):
        def post(url, **k):
            idas.append(k["json"]["messages"][-1]["content"])
            if isinstance(texto, Exception):
                raise texto
            return _R(texto)

        monkeypatch.setattr(desenho.httpx, "post", post)
        return idas

    return responde


def test_devolve_o_objeto_e_pergunta_uma_vez_so(ia):
    idas = ia('Claro: {"nome": "vulcão!", "icones": ["volcano", "Mountain Snow", "flame", "<b>"]}')
    certo = {"nome": "vulcão", "icones": ["mountain-snow", "flame"]}
    assert desenho.representa("como nasce um vulcão?") == certo
    assert desenho.representa("Como nasce  um vulcão?") == certo
    assert len(idas) == 1


@pytest.mark.parametrize("fala", ["abre o portão da frente", "destranca a fechadura", "qual a senha do wi-fi", "a palavra-chave é tal", "oi", "tudo bem com você?", "valeu, obrigado"])
def test_segredo_e_conversa_curta_nao_saem_do_pc(ia, fala):
    idas = ia('{"nome": "x", "icones": ["key"]}')
    assert desenho.representa(fala) == {} and not idas


@pytest.mark.parametrize("ruim", ["", "{}", "não sei", '{"nome": "x"}', '{"icones": "key", "nome": "x"}', '{"icones": [], "nome": "x"}', "{quebrado", OSError("sem rede")])
def test_resposta_ruim_ou_sem_rede_fica_sem_desenho(ia, ruim):
    ia(ruim)
    assert desenho.representa("me fale de vulcões") == {}


def test_sem_nuvem_nao_ocupa_o_modelo_do_pc(ia, monkeypatch):
    idas = ia("{}")
    monkeypatch.setattr(ultron_brain, "_skip_dead_omniroute", lambda *a: True)
    assert desenho.representa("me fale de vulcões") == {} and not idas


def test_a_lista_dada_a_ia_existe_no_conjunto_da_tela():
    import json
    import pathlib

    conjunto = json.loads((pathlib.Path(__file__).parents[2] / "frontend/public/tracos.json").read_text(encoding="utf-8"))
    nomes = desenho.OBJETOS.split()
    assert len(nomes) > 300 and not set(nomes) - set(conjunto)
    assert not set(desenho._PARECIDOS.values()) - set(nomes)


def test_objeto_inventado_e_nome_em_ingles_nao_vao_para_a_tela(ia):
    ia('{"nome": "black", "icones": ["bullet", "wormhole"]}')
    assert desenho.representa("o que é um buraco negro") == {"nome": "buraco", "icones": ["book-open"]}
    ia('{"nome": "Paris", "icones": ["eiffel-tower", "x"]}')
    assert desenho.representa("qual a capital da França") == {"nome": "França", "icones": ["landmark"]}
