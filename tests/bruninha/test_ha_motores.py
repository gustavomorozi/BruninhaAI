"""Avisos de escuta, fila de agentes, assistente "auto" e transcrição do HA. Tudo simulado."""

from __future__ import annotations

import io
import wave

import httpx
import pytest

from ultron.server import ha_assist
from ultron.server import home_assistant_brain as cerebro

from .conftest import Resposta, fala

LOCAL = cerebro.LOCAL_AGENT
NAO = fala(tipo="error")


def _erro(status=429):
    pedido = httpx.Request("POST", "http://ha.invalid")
    return httpx.HTTPStatusError("x", request=pedido, response=httpx.Response(status, request=pedido))


def _agentes(ha):
    return [k["json"]["agent_id"] for _, k in ha.chamadas]


@pytest.fixture
def fila(ha, monkeypatch):
    ha.configurar("conversation.um")
    monkeypatch.setenv("HOME_ASSISTANT_FALLBACK_AGENTS", "conversation.dois, conversation.tres")
    return ha


def test_avisos_sem_ha_nao_fazem_nada(monkeypatch):
    monkeypatch.setattr(cerebro.httpx, "post", lambda *a, **k: pytest.fail("chamou"))
    cerebro.notify_listening(True)
    cerebro.notify_listening(False, 12)
    assert cerebro._EVENTS.empty()


def test_avisos_em_ordem_com_nomes_configuraveis(ha, monkeypatch):
    ha.configurar()
    cerebro.notify_listening(True)
    monkeypatch.setenv("HOME_ASSISTANT_EVENT_DONE", "evento_fim")
    cerebro.notify_listening(False, 12)
    cerebro._EVENTS.join()
    assert [(u.rsplit("/", 1)[1], k["json"]) for u, k in ha.chamadas] == [
        ("assistant_listening", {}), ("evento_fim", {"letras": 12})]


def test_aviso_que_falha_nao_levanta(ha):
    ha.configurar()
    ha.respostas[:] = [RuntimeError("caiu")]
    cerebro.notify_listening(True)
    cerebro._EVENTS.join()


@pytest.mark.parametrize("falha", [NAO, _erro()])
def test_erro_ou_cota_passa_ao_proximo_e_pausa(fila, falha):
    fila.respostas[:] = [NAO, falha, fala("resposta", "query_answer")]
    assert cerebro.ask("c", "quem descobriu o brasil") == "resposta"
    assert _agentes(fila) == [LOCAL, "conversation.um", "conversation.dois"]
    fila.chamadas.clear()
    fila.respostas[:] = [NAO, fala("outra", "query_answer")]
    assert cerebro.ask("c", "quem descobriu o brasil") == "outra"
    assert _agentes(fila) == [LOCAL, "conversation.dois"]  # o que falhou fica 5 min de fora


def test_tempo_esgotado_nao_repete_em_outro(fila):
    fila.respostas[:] = [NAO, httpx.ReadTimeout("x")]
    assert cerebro.ask("c", "liga a luz da sala") == cerebro.NO_ANSWER
    assert _agentes(fila) == [LOCAL, "conversation.um"]


def test_ia_travada_nao_tira_a_casa_do_ar(fila):
    fila.respostas[:] = [NAO, httpx.ReadTimeout("x")]
    cerebro.ask("c", "quem descobriu o brasil")
    fila.chamadas.clear()
    fila.respostas[:] = [fala("Liguei a luz.")]
    assert cerebro.ask("c", "liga a luz da sala") == "Liguei a luz."
    fila.chamadas.clear()
    fila.respostas[:] = [NAO, fala("resposta", "query_answer")]
    assert cerebro.ask("c", "quem descobriu o brasil") == "resposta"
    assert _agentes(fila) == [LOCAL, "conversation.dois"]  # a que travou descansa um minuto


def test_fila_esgotada_pedido_da_casa_nao_vai_ao_modelo_comum(fila):
    fila.respostas[:] = [NAO] * 4
    assert cerebro.ask("c", "liga a luz da sala").startswith(cerebro.NOT_UNDERSTOOD)
    cerebro._AGENT_DOWN.clear()
    fila.respostas[:] = [NAO] * 4
    assert cerebro.ask("c", "quem descobriu o brasil") is None


def _pipeline(monkeypatch, agente="conversation.escolhido", stt="stt.faster_whisper"):
    atual = {"agente": agente, "stt": stt}

    def ws(url, token, tipos):
        return [{"preferred_pipeline": "p", "pipelines": [
            {"id": "p", "conversation_engine": atual["agente"], "stt_engine": atual["stt"],
             "stt_language": "pt-BR"}]}]

    monkeypatch.setattr(ha_assist, "_ws", ws)
    return atual


@pytest.mark.parametrize("valor", ["", "auto"])
def test_auto_segue_o_pipeline_com_cache(ha, monkeypatch, valor):
    ha.configurar(valor)
    atual = _pipeline(monkeypatch)
    assert ha_assist.agent() == "conversation.escolhido"
    atual["agente"] = "conversation.novo"
    assert ha_assist.agent() == "conversation.escolhido"  # 60 s de cache
    ha_assist._CACHE.clear()
    assert ha_assist.agent() == "conversation.novo"


def test_sem_lista_usa_o_padrao_e_avisa(ha):
    ha.configurar("auto")
    assert ha_assist.agent() == LOCAL
    assert ha_assist.engines()["conversation"]["warning"] == ha_assist.NO_LIST


def test_valor_fixo_continua_valendo(ha, monkeypatch):
    ha.configurar("conversation.fixo")
    _pipeline(monkeypatch)
    assert ha_assist.agent() == "conversation.fixo"


def _wav():
    saida = io.BytesIO()
    with wave.open(saida, "wb") as w:
        w.setframerate(16000)
        w.setnchannels(1)
        w.setsampwidth(2)
        w.writeframes(b"\0\0" * 1600)
    return saida.getvalue()


def test_stt_do_ha_e_reserva(ha, monkeypatch):
    ha.configurar("auto")
    _pipeline(monkeypatch)
    ha.respostas[:] = [Resposta({"result": "success", "text": " oi "})]
    assert ha_assist.transcribe(_wav()) == ("oi", "pt-BR")
    url, pedido = ha.chamadas[0]
    assert url.endswith("/api/stt/stt.faster_whisper") and "language=pt-BR" in pedido["headers"]["X-Speech-Content"]
    for ruim in (Resposta({"result": "error"}), RuntimeError("caiu"), Resposta(status=500)):
        ha.respostas[:] = [ruim]
        assert ha_assist.transcribe(_wav()) is None
    assert "segredo" not in str(ha_assist.engines())
    monkeypatch.setenv("HOME_ASSISTANT_STT", "0")
    assert ha_assist.transcribe(_wav()) is None


def test_aviso_de_conversa_tem_nomes_proprios(ha, monkeypatch):
    ha.configurar()
    cerebro.notify_conversation(True)
    monkeypatch.setenv("HOME_ASSISTANT_EVENT_FREE", "pode_tocar")
    cerebro.notify_conversation(False)
    cerebro._EVENTS.join()
    assert [(u.rsplit("/", 1)[1], k["json"]) for u, k in ha.chamadas] == [
        ("assistant_called", {}), ("pode_tocar", {})]


def test_conversa_avisa_uma_vez_no_comeco_e_uma_no_fim(monkeypatch):
    from ultron.ultron_desktop import Conversation

    avisos = []
    monkeypatch.setattr(cerebro, "notify_conversation", avisos.append)
    c = Conversation()
    c.update(False, 0.0)
    assert avisos == []
    c.update(True, 1.0)
    c.update(True, 1.2)
    assert avisos == [True]
    c.update(False, 1.4)  # o buraco entre ouvir, pensar e falar
    c.update(True, 2.0)
    c.update(False, 3.0)
    assert avisos == [True]
    c.update(False, 4.0)
    c.update(False, 9.0)
    assert avisos == [True, False]


@pytest.mark.parametrize("frase", [
    "pausar música", "Pausa a música.", "para o vídeo", "dar play", "dá play na música", "continuar a música",
    "despausar o filme", "pausar o YouTube por favor"])
def test_midia_sem_lugar_vai_primeiro_para_a_casa(frase):
    assert cerebro.pick(frase, True) == frase


@pytest.mark.parametrize("frase", ["pausar a música no computador", "play the next song", "para", "pausar o timer"])
def test_o_que_nao_e_midia_sem_lugar_segue_como_antes(frase):
    assert cerebro.pick(frase, True) is None


def test_midia_que_a_casa_nao_achou_fica_com_o_pc(fila):
    fila.respostas[:] = [fala("Pausado no quarto.")]
    assert cerebro.ask("c", "pausar música") == "Pausado no quarto."
    for nada in (fala("Não achei nada tocando."), NAO):
        fila.respostas[:] = [nada]
        assert cerebro.ask("c", "pausar música") is None
    assert set(_agentes(fila)) == {LOCAL}  # nunca vai para a IA


def test_midia_sem_resposta_da_casa_nao_mexe_no_pc(fila):
    fila.respostas[:] = [httpx.ReadTimeout("x")]
    assert cerebro.ask("c", "pausar música") == cerebro.NO_ANSWER


def test_espera_a_casa_terminar_antes_de_desistir(fila):
    """Ligar a TV e trocar a entrada leva uns 15 s, e a casa só confirma depois de feito."""
    fila.respostas[:] = [fala("Troquei a TV para a Android TV.")]
    assert cerebro.ask("c", "trocar a entrada da TV para Android TV") == "Troquei a TV para a Android TV."
    assert fila.chamadas[0][1]["timeout"].read >= 20 and fila.chamadas[0][1]["timeout"].connect <= 3
