"""O quadro Sistema mostra o cerebro principal, o da casa e os modelos de voz."""

import time

from ultron.server import ha_assist, home_assistant_brain, ultron_brain


def _casa(monkeypatch, **valores):
    base = {"at": time.monotonic(), "chosen": "", "names": {}, "stt": "", "busy": False}
    monkeypatch.setattr(ha_assist, "_HOUSE", {**base, **valores})
    monkeypatch.setattr(ha_assist, "access", lambda: ("http://casa.exemplo", "chave"))


def test_mostra_o_escolhido_e_depois_quem_respondeu(monkeypatch):
    _casa(monkeypatch, chosen="conversation.um", names={"conversation.um": "Modelo Um"})
    assert ha_assist.house_brain() == {"agent": "conversation.um", "name": "Modelo Um", "reserve": False}
    assert ha_assist.house_brain("conversation.outro_dois") == {
        "agent": "conversation.outro_dois",
        "name": "Outro dois",
        "reserve": True,
    }


def test_mostra_o_modelo_exato_do_cadastro():
    achado = ha_assist._real_models(
        [{"entity_id": "conversation.um", "device_id": "a"}, {"entity_id": "light.sala", "device_id": "a"}],
        [{"id": "a", "model": "modelo-exato-1"}],
    )
    assert achado == {"conversation.um": "modelo-exato-1"}


def test_nuvem_mostra_o_primeiro_modelo_e_as_reservas(monkeypatch):
    monkeypatch.setitem(ultron_brain._BRAIN, "model", "fila")
    monkeypatch.setitem(ultron_brain._ROUTES, "fila", (time.time(), ["a/um", "b/dois", "c/tres"]))
    assert ultron_brain._main_brain() == {"model": "a/um", "reserves": 2}


def test_sem_home_assistant_nao_mostra_casa(monkeypatch):
    _casa(monkeypatch, chosen="conversation.um", stt="stt.x")
    monkeypatch.setattr(ha_assist, "access", lambda: None)
    assert ha_assist.house_brain() is None
    assert ha_assist.house_stt() == ""


def test_nunca_espera_a_rede(monkeypatch):
    _casa(monkeypatch, at=-1e9)
    monkeypatch.setattr(ha_assist, "_read_house", lambda: time.sleep(2))
    antes = time.monotonic()
    assert ha_assist.house_brain() is None
    assert time.monotonic() - antes < 0.5


def test_falha_ao_ler_nao_derruba_e_tenta_de_novo(monkeypatch):
    _casa(monkeypatch, busy=True)

    def quebra():
        raise OSError("fora")

    monkeypatch.setattr(ha_assist, "agent", quebra)
    ha_assist._read_house()
    assert ha_assist._HOUSE["busy"] is False


def test_painel_separa_os_dois_cerebros(monkeypatch):
    _casa(monkeypatch, chosen="conversation.um", names={"conversation.um": "Modelo Um"})
    monkeypatch.setitem(home_assistant_brain.ANSWERED, "agent", "")
    monkeypatch.setitem(ultron_brain._BRAIN, "model", "principal-x")
    painel = ultron_brain.machine_stats()
    assert painel["model"] == "principal-x"
    assert painel["reserves"] == 0
    assert painel["house"]["name"] == "Modelo Um"
    assert set(painel["voice"]) == {"stt", "wake", "tts", "house_stt"}
