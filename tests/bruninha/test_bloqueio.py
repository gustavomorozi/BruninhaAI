"""Portões, portas e cadeados: nada sai do PC. Os números são inventados."""

from __future__ import annotations

import pytest

from ultron.server import home_assistant_brain as cerebro
from ultron.server import ultron_brain

BLOQUEAR = [
    "abre o portão", "Bruninha, abre o portao", "fecha os portões", "abre o portãozinho",
    "abre a garagem", "destranca a casa", "abre o cadeado", "tranca a porta", "abre a porta da sala",
    "fechar a porta", "Ultron, abre o da esquerda",
    # continuação só com o lado
    "esquerdo", "o da direita", "o lado esquerdo", "do lado direito, por favor", "Bruninha, o esquerdo",
    # só números
    "7777", "7 7 7 7", "7-7-7-7", "sete sete sete sete", "é quatro dois", "o código é nove nove nove",
]
LIVRES = [
    "liga a luz do quarto", "liga o ar condicionado", "desliga o ar condicionado", "volume 10",
    "coloca o volume em 10", "quanto é 7 vezes 7", "quanto é sete mais dois",
    "coloca o ar condicionado em 22 graus", "que horas o mercado fecha", "abre o youtube",
    "liga a luz do lado esquerdo", "me lembra de ligar amanhã às 10", "que horas são", "sim",
]


@pytest.fixture
def sem_maos(monkeypatch, ha):
    """Ferramentas e modelos explodem se um pedido bloqueado passar."""
    ha.configurar("conversation.inventado")
    chamadas = []
    for nome in ("_run_tool", "_chat", "_chat_stream"):
        monkeypatch.setattr(ultron_brain, nome, lambda *a, _n=nome, **k: chamadas.append(_n) or "")
    ultron_brain._DRAFTS.clear()
    ha.ferramentas = chamadas
    return ha


def responder(texto):
    return list(ultron_brain.reply_events("t", [{"role": "user", "content": texto}]))


@pytest.mark.parametrize("texto", BLOQUEAR)
def test_bloqueado_por_padrao_e_sem_chamada(sem_maos, texto):
    saida = responder(texto)
    assert len(saida) == 1 and "não opero" in saida[0], saida
    assert cerebro.ask("t", texto) is None  # segunda trava
    assert not sem_maos.chamadas and not sem_maos.ferramentas


@pytest.mark.parametrize("texto", LIVRES)
def test_pedido_comum_passa(texto):
    assert cerebro.blocked(texto) is None


@pytest.mark.parametrize("nome", ["Zé Maria", "Jarvis"])
def test_nome_configurado_nao_esconde_continuacao(monkeypatch, nome):
    monkeypatch.setenv("ASSISTANT_NAME", nome)
    for resto in ("o esquerdo", "sete sete"):
        assert cerebro.blocked(f"{nome}, {resto}")
    assert cerebro.blocked(f"{nome}, que horas são") is None


@pytest.mark.parametrize("nome", ["Direita", "Sete"])
def test_nome_igual_a_lado_ou_numero_nao_libera(monkeypatch, nome):
    monkeypatch.setenv("ASSISTANT_NAME", nome)
    assert cerebro.blocked(nome.lower())


@pytest.mark.parametrize("valor", ["true", "TRUE", "1", "yes", "sim", "on", "false", ""])
def test_nenhuma_variavel_desliga_a_trava(monkeypatch, isolado, valor):
    for nome in ("ALLOW_VOICE_LOCKS", "ULTRON_ALLOW_VOICE_LOCKS", "ULTRON_HAIKU"):
        monkeypatch.setenv(nome, valor)
    (isolado / "cloud-keys.env").write_text(f"ALLOW_VOICE_LOCKS={valor}\n", encoding="utf-8")
    assert cerebro.blocked("abre o portão") and cerebro.blocked("sete sete sete")


def test_clique_na_tela_no_portao_e_recusado(sem_maos):
    for nome, args in (("desktop_click", {"name": "Abrir portão"}), ("browser_click", {"text": "Portões"}),
                       ("desktop_type", {"text": "abre o portao"})):
        assert "não opero" in ultron_brain._run_tool_raw("t", nome, args)
