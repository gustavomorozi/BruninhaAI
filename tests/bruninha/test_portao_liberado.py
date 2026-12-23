"""Portoes e fechaduras: bloqueados por padrao e, liberados, sem IA no meio. Tudo aqui e de mentira."""

import httpx
import pytest

from ultron.server import home_assistant_brain as casa
from ultron.server import portao
from ultron.server import ultron_brain as cerebro


@pytest.fixture
def ha(monkeypatch):
    """Home Assistant falso: so conhece uma palavra-chave inventada. Nada sai para a rede."""
    enviados = []

    def post(url, json, headers, timeout):
        enviados.append(json)
        ok = "abacaxi" in json["text"] or portao.modo() == "tudo"
        fala = {"speech": {"plain": {"speech": "Feito de mentira."}}}
        return httpx.Response(
            200, json={"response": {"response_type": "action_done" if ok else "error", **fala}},
            request=httpx.Request("POST", url),
        )

    def proibido(*a, **k):
        raise AssertionError("um modelo foi chamado")

    monkeypatch.setattr(portao.httpx, "post", post)
    monkeypatch.setattr(casa, "_access", lambda: ("http://casa.invalid", "x"))
    monkeypatch.setattr(casa, "ask", proibido)
    monkeypatch.setattr(cerebro, "_model_events", proibido)
    portao._pendente.clear()
    portao._erros.clear()
    yield enviados
    portao._pendente.clear()
    portao._erros.clear()


def fala(texto, local=True):
    return "".join(
        x for x in cerebro.reply_events("t-portao", [{"role": "user", "content": texto}], local=local) if isinstance(x, str)
    )


@pytest.mark.parametrize("valor", ["", "0", "1", "sim", "qualquer"])
def test_bloqueado_por_padrao(ha, monkeypatch, valor):
    monkeypatch.setenv("ASSISTANT_LOCKS", valor)
    for frase in ("abre o portão esquerdo abacaxi", "destranca a fechadura da sala", "abre a garagem"):
        assert fala(frase) == casa.REFUSAL
    assert not ha


def test_tudo_espera_o_sim(ha, monkeypatch):
    monkeypatch.setenv("ASSISTANT_LOCKS", "tudo")
    assert fala("destranca a fechadura da sala").endswith("Confirma?") and not ha
    assert fala("sim") == "Feito de mentira."
    assert [(e["text"], e["agent_id"]) for e in ha] == [("destranca a fechadura da sala", "conversation.home_assistant")]
    fala("abre a garagem")
    assert fala("não, deixa") == portao.DEIXEI and len(ha) == 1


def test_tudo_sim_atrasado_nao_vale(ha, monkeypatch):
    monkeypatch.setenv("ASSISTANT_LOCKS", "tudo")
    fala("abre a garagem")
    texto, quando = portao._pendente["t-portao"]
    portao._pendente["t-portao"] = (texto, quando - 60)
    assert not portao.aguarda("t-portao")
    assert portao.conversa("t-portao", "sim", ("http://casa.invalid", "x")) is None and not ha


@pytest.mark.parametrize("modo", ["frase", "tudo"])
def test_de_outro_aparelho_continua_bloqueado(ha, monkeypatch, modo):
    monkeypatch.setenv("ASSISTANT_LOCKS", modo)
    assert fala("abre o portão esquerdo abacaxi", local=False) == casa.REFUSAL
    assert not ha


def test_frase_em_partes_e_so_com_a_palavra(ha, monkeypatch):
    monkeypatch.setenv("ASSISTANT_LOCKS", "frase")
    assert fala("abre o portão") == portao.QUAL
    assert fala("o esquerdo") == portao.CHAVE and not ha
    assert fala("abacaxi") == "Feito de mentira."
    assert [e["text"] for e in ha] == ["abrir o portão esquerdo abacaxi"]
    assert fala("abre o portão direito banana") == portao.NAO_BATEU


def test_frase_trava_depois_de_cinco_erros(ha, monkeypatch):
    monkeypatch.setenv("ASSISTANT_LOCKS", "frase")
    for _ in range(5):
        assert fala("abre o portão direito banana") == portao.NAO_BATEU
    assert fala("abre o portão direito abacaxi") == portao.ESPERE and len(ha) == 5


def test_palavra_chave_nao_volta_para_o_modelo(monkeypatch):
    monkeypatch.setenv("ASSISTANT_LOCKS", "frase")
    limpo = cerebro._sem_frase_do_portao([
        {"role": "user", "content": "abre o portão esquerdo abacaxi"},
        {"role": "assistant", "content": "Feito."},
        {"role": "user", "content": "que horas são"},
    ])
    assert "abacaxi" not in str(limpo)


def test_os_modelos_continuam_sem_acesso(monkeypatch):
    for modo in ("frase", "tudo"):
        monkeypatch.setenv("ASSISTANT_LOCKS", modo)
        assert casa.blocked("abre o portão esquerdo") == casa.REFUSAL
        assert casa.blocked_screen("abrir portão") == casa.REFUSAL
