"""Nome parcial que cairia em "Abrir portão": página e janela simuladas, nada é clicado."""

from __future__ import annotations

import contextlib
import sys
import types

import pytest

from ultron.server import browser_control, desktop_control


class Elemento:
    def __init__(self, nome, cliques):
        self.nome, self.cliques = nome, cliques

    def element_handle(self, **k):
        return self

    def evaluate(self, js):
        return self.nome

    def click(self, **k):
        self.cliques.append(self.nome)


class Pagina:
    def __init__(self, *nomes):
        self.cliques = []
        self.itens = [Elemento(n, self.cliques) for n in nomes]

    def _achar(self, pat):
        achados = [e for e in self.itens if pat.search(e.nome)]
        return types.SimpleNamespace(count=lambda: len(achados), first=achados[0] if achados else None)

    def get_by_role(self, papel, name):
        return self._achar(name)

    def get_by_text(self, pat):
        return self._achar(pat)

    def wait_for_load_state(self, *a, **k):
        pass

    def title(self):
        return "Casa"


def abrir(monkeypatch, pagina):
    w = types.SimpleNamespace(_page=lambda: pagina)
    monkeypatch.setattr(browser_control, "_w", lambda: types.SimpleNamespace(call=lambda fn, **k: fn(w)))


@pytest.mark.parametrize("dito", ["abrir", "Abr", "rir"])
def test_navegador_recusa_o_portao_por_nome_parcial(monkeypatch, dito):
    pagina = Pagina("Abrir portão")
    abrir(monkeypatch, pagina)
    for saida in (
        browser_control.run("browser_click", {"text": dito}, dito),
        browser_control.execute("browser_click", {"text": dito}),
    ):
        assert "não opero" in str(saida) and pagina.cliques == []


def test_navegador_clica_no_que_e_inofensivo(monkeypatch):
    pagina = Pagina("Abrir ajuda")
    abrir(monkeypatch, pagina)
    browser_control.execute("browser_click", {"text": "abrir"})
    assert pagina.cliques == ["Abrir ajuda"]


@pytest.fixture
def janela(monkeypatch):
    """Janela do Windows de mentira com um único item, o do portão."""
    item = desktop_control._El("Abrir portão", "Button", 10, 10, False)
    cliques, digitado = [], []
    auto = types.ModuleType("uiautomation")
    auto.UIAutomationInitializerInThread = contextlib.nullcontext
    auto.GetFocusedControl = lambda: None
    monkeypatch.setitem(sys.modules, "uiautomation", auto)
    win = types.SimpleNamespace(Name="Casa", NativeWindowHandle=1)
    falsos = {
        "_window": lambda app: win, "_find": lambda w, n: item, "aim": lambda c: None,
        "focus": lambda h: True, "click_at": lambda *a, **k: cliques.append(a),
        "type_text": lambda t, **k: digitado.append(t), "_snapshot": lambda *a, **k: [],
        "_dialogs": lambda w: set(), "_enter_sends": lambda w: "",
    }
    for nome, falso in falsos.items():
        monkeypatch.setattr(desktop_control, nome, falso)
    monkeypatch.setattr(desktop_control.time, "sleep", lambda s: None)
    return types.SimpleNamespace(cliques=cliques, digitado=digitado)


def test_janela_recusa_clique_por_nome_parcial(janela):
    saida = desktop_control.run("desktop_click", {"name": "abrir"}, "abrir")
    assert "não opero" in str(saida) and janela.cliques == []


def test_janela_recusa_digitar_em_campo_que_e_o_portao(janela):
    """desktop_type com `field` clica no item achado: também não pode cair no portão."""
    saida = desktop_control.run("desktop_type", {"field": "abrir", "text": "x"}, "")
    assert janela.cliques == [] and janela.digitado == [], saida
