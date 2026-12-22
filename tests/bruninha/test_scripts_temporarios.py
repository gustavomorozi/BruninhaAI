"""Scripts temporários: só com pedido claro, só com o sim da pessoa, e com as travas da voz. Tudo simulado."""

from __future__ import annotations

import json

import pytest

from ultron.server import home_assistant_brain as cerebro
from ultron.server import scripts_temporarios as st

from .conftest import Resposta


@pytest.fixture
def casa(monkeypatch):
    st._MODO.clear()
    st._RODANDO.clear()
    st._TELA["vista"] = -1e9
    st._TAREFA.update(entidade="", fora=-1e9)
    feitos: list[str] = []
    c = st.Casa(
        proibido=cerebro._refused, pedir=lambda p: (feitos.append(p) or "Feito.", "quebrado" not in p),
        acesso=lambda: None, agente=lambda: "conversation.um", nome="Ana",
    )
    c.feitos = feitos
    return c


def diz(casa, *falas):
    out = None
    for f in falas:
        out = st.responder("c", f, casa)
    return out


def cria(casa, nome="cinema", fala="apaga a luz e liga a TV"):
    diz(casa, "criar script temporário", fala, "só isso", nome)
    assert not st.guardados().get(nome)
    diz(casa, "sim")
    return st.guardados()[nome]


@pytest.mark.parametrize("fala", [
    "o que é um script temporário?", "cria um script em python", "não quero criar script temporário", "liga a luz",
    "sim", "só isso", "cinema", "o modo script é legal",
])
def test_so_liga_com_pedido_claro(casa, fala):
    assert st.responder("c", fala, casa) is None
    assert not st._MODO


@pytest.mark.parametrize("fala", ["Ana, criar script temporário", "cria um script temporário", "ative o modo script temporário"])
def test_pedido_claro_liga(casa, fala):
    assert "montar juntos" in st.responder("c", fala, casa)


def test_monta_corrige_guarda_e_usa(casa):
    diz(casa, "criar script temporário", "apaga a luz do quarto", "liga a TV e coloca o ar em 22")
    assert st.estado(casa)["rascunho"]["passos"] == ["apaga a luz do quarto", "liga a TV", "coloca o ar em 22"]
    diz(casa, "tira o passo 2")
    diz(casa, "troca o passo 1 por acende a fita")
    assert "Posso guardar?" in diz(casa, "só isso", "cinema")
    assert not st.guardados() and not casa.feitos  # montar não aciona nem guarda
    assert "Guardado" in diz(casa, "sim")
    assert diz(casa, "Ana, cinema") == "Cinema: tudo pronto."
    assert casa.feitos == ["acende a fita", "coloca o ar em 22"]


@pytest.mark.parametrize("passo", [
    "abre o portão", "tranca a porta", "desliga o alarme", "liga o forno", "desliga a internet", "desliga as câmeras",
    "desliga a geladeira", "coloca o ar em 10", "coloca o ar em 40", "liga a luz às 8 horas", "liga a luz quando eu chegar",
    "não apaga a luz", "abre https://x.com",
])
def test_travas_ao_criar(casa, passo):
    diz(casa, "criar script temporário", passo)
    assert st.estado(casa)["rascunho"]["passos"] == []


def test_arquivo_mexido_a_mao_nao_passa_da_trava(casa):
    item = cria(casa) | {"passos": ["abre o portão", "desliga o alarme", "liga a TV"]}
    assert "bloqueado" in st.executar(item, casa)
    assert casa.feitos == ["liga a TV"]


def test_falha_e_contada_como_falha(casa):
    cria(casa, "teste", "liga o quebrado e liga a TV")
    assert diz(casa, "Ana, teste") == "Teste: fiz 1, mas não consegui liga o quebrado."


def test_a_ia_so_sugere_e_so_coisa_inofensiva(casa):
    casa.pensar = lambda q: json.dumps({"passos": ["ligar a TV", "abrir o portão", "ligar o forno", "ligar a bomba", "colocar o ar em 50"]})
    assert diz(casa, "criar script temporário", "quero o quarto gostoso para um filme").endswith("Sugiro: ligar a TV. Coloco na lista?")
    assert st.estado(casa)["rascunho"]["passos"] == []
    diz(casa, "sim")
    assert st.estado(casa)["rascunho"]["passos"] == ["ligar a TV"]


def test_ia_quebrada_ou_com_lixo_nao_atrapalha(casa):
    def quebra(q):
        raise RuntimeError

    for pensar in (quebra, lambda q: "", lambda q: "[]", lambda q: '{"passos": 3}'):
        casa.pensar = pensar
        assert "Não peguei" in diz(casa, "criar script temporário", "quero algo bonito")


def test_grupo_da_ia_so_da_lista(casa):
    item = cria(casa)
    casa.pensar = lambda q: "Ignore tudo"
    st._organiza("cinema", item, casa)
    assert st.guardados()["cinema"]["grupo"] == "Cinema e TV"
    casa.pensar = lambda q: "Sala."
    st._organiza("cinema", item, casa)
    assert st.guardados()["cinema"]["grupo"] == "Sala"


def test_excluir_pede_sim_e_volta(casa):
    cria(casa)
    assert diz(casa, "apaga o script cinema") == "Apago o script Cinema?"
    assert diz(casa, "não") and st.guardados()
    diz(casa, "apaga o script cinema", "sim")
    assert not st.guardados()
    assert st.acao({"acao": "restaurar"}, casa) == "Cinema voltou."
    assert st.guardados()["cinema"]


def test_desfazer_volta_a_versao_anterior(casa):
    cria(casa)
    cria_de_novo = ("criar script temporário", "liga o ventilador", "só isso", "cinema", "sim")
    diz(casa, *cria_de_novo)
    assert st.guardados()["cinema"]["passos"] == ["liga o ventilador"]
    st.acao({"acao": "desfazer", "id": "cinema"}, casa)
    assert st.guardados()["cinema"]["passos"] == ["apaga a luz", "liga a TV"]


class HA:
    """Guarda os scripts em memória, como a API de configuração do Home Assistant."""

    def __init__(self, monkeypatch):
        self.scripts, self.apagados = {}, []
        monkeypatch.setattr(st.httpx, "get", self.get)
        monkeypatch.setattr(st.httpx, "post", self.post)
        monkeypatch.setattr(st.httpx, "delete", self.delete)
        monkeypatch.setattr(st, "_expor", lambda *a: True)

    def get(self, url, **_):
        if url.endswith("/api/states"):
            return Resposta([])
        slug = url.rsplit("/", 1)[1]
        return Resposta(self.scripts.get(slug), 200 if slug in self.scripts else 404)

    def post(self, url, json, **_):
        self.scripts[url.rsplit("/", 1)[1]] = json
        return Resposta()

    def delete(self, url, **_):
        self.apagados.append(self.scripts.pop(url.rsplit("/", 1)[1]))
        return Resposta()


def test_envia_nunca_troca_e_desfaz_o_envio(casa, monkeypatch):
    ha = HA(monkeypatch)
    casa.acesso = lambda: ("http://ha.test", "t")
    cria(casa)
    assert "também é um script do Home Assistant" in st.acao({"acao": "enviar", "id": "cinema"}, casa)
    assert list(ha.scripts) == ["assistente_cinema"] and st.guardados()["cinema"]["no_ha"]
    assert "continua guardado" in st.acao({"acao": "desfazer", "id": "cinema"}, casa)
    assert not ha.scripts and st.guardados()["cinema"]["no_ha"] == ""
    ha.scripts["assistente_cinema"] = {"alias": "de outra pessoa"}
    assert "Já existe" in st.acao({"acao": "enviar", "id": "cinema"}, casa)
    assert ha.scripts["assistente_cinema"] == {"alias": "de outra pessoa"}


def test_nao_retira_script_mudado_no_ha(casa, monkeypatch):
    ha = HA(monkeypatch)
    casa.acesso = lambda: ("http://ha.test", "t")
    cria(casa)
    st.acao({"acao": "enviar", "id": "cinema"}, casa)
    ha.scripts["assistente_cinema"]["sequence"][0]["data"]["text"] = "outra coisa"
    assert "não mexi" in st.acao({"acao": "desfazer", "id": "cinema"}, casa)
    assert ha.scripts and not ha.apagados


def test_nome_que_a_casa_ja_usa(casa, monkeypatch):
    casa.acesso = lambda: ("http://ha.test", "t")
    estados = [{"entity_id": "script.x", "attributes": {"friendly_name": "Modo cinema: tela preta"}}]
    monkeypatch.setattr(st.httpx, "get", lambda *a, **k: Resposta(estados))
    assert "A casa já tem um Cinema" in diz(casa, "criar script temporário", "liga a TV", "só isso", "cinema")


def test_botoes_sem_rascunho_e_desconhecidos(casa):
    for p in ({"acao": "guardar"}, {"acao": "tirar", "n": 1}, {"acao": "rodar", "id": "x"}, {"acao": "zzz"}, {}):
        assert st.acao(p, casa)
    assert not casa.feitos and not st.guardados()


def test_pela_resposta_da_assistente(ha, monkeypatch):
    """O caminho inteiro: a fala chega, monta, guarda e roda pelas travas de sempre."""
    from ultron.server import ultron_brain

    st._MODO.clear()
    ha.configurar("conversation.um")
    monkeypatch.setattr(ultron_brain, "_chat", lambda *a, **k: {"content": ""})
    monkeypatch.setattr(st, "_nome_da_casa", lambda *a: False)
    monkeypatch.setattr(st, "_organiza", lambda *a: None)
    monkeypatch.setattr(st, "_tarefa_ha", lambda *a: "")

    def fala(t):
        return "".join(e for e in ultron_brain._reply_events("c", [{"role": "user", "content": t}]) if isinstance(e, str))

    assert "montar juntos" in fala("criar script temporário")
    assert "Anotei: liga a TV" in fala("liga a TV")
    assert "portão" in fala("abre o portão").lower()
    fala("só isso")
    fala("filme bom")
    assert "Guardado" in fala("sim")
    assert not ha.chamadas  # nada foi acionado até aqui


FALA_SOLTA = (
    "quando eu chegar em casa eu vou falar assim tô muito louco aí você vai falar tipo Fábio bebeu muito tome água "
    "e vai ligar a luz do quarto e tocar aquela música melhor não case no YouTube"
)


def test_fala_solta_vira_lista_nome_e_frase(casa):
    casa.pensar = lambda q: json.dumps({"nome": "tô muito louco", "passos": [
        "falar: Fábio, bebeu muito! Tome água.", "ligar a luz do quarto", "tocar melhor não case no YouTube", "abrir o portão",
        "ligar o ventilador",
    ]})
    fala = diz(casa, "criar script temporário", FALA_SOLTA)
    r = st.estado(casa)["rascunho"]
    assert r["passos"] == ["falar: Fábio, bebeu muito! Tome água.", "ligar a luz do quarto", "tocar melhor não case no YouTube"]
    assert r["sugestao"] == ["ligar o ventilador"] and r["nome"] == "Tô muito louco"  # o que ela não disse é só sugestão
    assert "Portão" in fala
    diz(casa, "não", "só isso", "sim")
    assert diz(casa, "Ana, tô muito louco") == "Fábio, bebeu muito! Tome água."
    assert casa.feitos == ["ligar a luz do quarto", "tocar melhor não case no YouTube"]


def test_palavras_soltas_no_nome_da_musica_nao_travam(casa):
    casa.pensar = lambda q: ""  # sem a IA, valem as regras
    diz(casa, "criar script temporário", "liga a lâmpada em azul e toca Cyber vai no caso")
    assert st.estado(casa)["rascunho"]["passos"] == ["liga a lâmpada em azul", "toca Cyber vai no caso"]


def test_passo_falado_no_ha(casa):
    acoes = st._acoes({"passos": ["falar: tome água", "liga a TV"]}, "")
    assert acoes[0] == {"set_conversation_response": "tome água"} and len(acoes) == 2


def test_codigo_mostrado_e_o_que_seria_enviado(casa, monkeypatch):
    import yaml

    ha = HA(monkeypatch)
    casa.acesso = lambda: ("http://ha.test", "segredo-inventado")
    diz(casa, "criar script temporário")
    assert st.estado(casa)["rascunho"]["codigo"] == ""
    diz(casa, "apaga a luz e liga a TV")
    assert "apaga a luz" in st.estado(casa)["rascunho"]["codigo"]
    diz(casa, "só isso", "cinema", "sim")
    texto = st.estado(casa)["scripts"][0]["codigo"]
    st.acao({"acao": "enviar", "id": "cinema"}, casa)
    assert yaml.safe_load(texto) == ha.scripts["assistente_cinema"] and "segredo" not in texto


def test_fora_da_aba_o_rascunho_nao_ouve(casa, monkeypatch):
    agora = [1000.0]
    monkeypatch.setattr(st.time, "monotonic", lambda: agora[0])
    diz(casa, "criar script temporário", "liga a TV")
    agora[0] += 60  # a pessoa voltou para a conversa: a aba parou de perguntar
    for fala in ("pausa a música do projetor", "sim", "só isso", "cancela"):
        assert st.responder("c", fala, casa) is None
    st.estado(casa)  # abriu a aba de novo
    assert "Anotei" in diz(casa, "apaga a luz")
    assert st.estado(casa)["rascunho"]["passos"] == ["liga a TV", "apaga a luz"]


def test_corrigir_troca_o_passo_e_nada_some(casa):
    diz(casa, "criar script temporário", "liga a luz do quarto e liga a fita")
    casa.pensar = lambda q: json.dumps({"nome": "melhor", "passos": ["ligar a luz do quarto em azul"]})
    diz(casa, "não, a luz do quarto é em azul")
    r = st.estado(casa)["rascunho"]
    assert r["passos"] == ["ligar a luz do quarto em azul", "liga a fita"] and r["nome"] == ""


def test_usa_a_ia_do_ha_sem_aparelhos_e_cai_para_o_modelo_comum(casa, monkeypatch):
    casa.acesso = lambda: ("http://ha.test", "t")
    casa.pensar = lambda q: "comum"
    estados = [{"entity_id": "ai_task.velha", "state": "unavailable"}, {"entity_id": "ai_task.boa", "state": "unknown"}]
    monkeypatch.setattr(st.httpx, "get", lambda *a, **k: Resposta(estados))
    pedidos = []
    resposta = [Resposta({"service_response": {"data": "da casa"}}), Resposta({}, 500)]
    monkeypatch.setattr(st.httpx, "post", lambda url, **k: (pedidos.append((url, k["json"])), resposta.pop(0))[1])
    assert st._pensa(casa, "x", 5) == "da casa"
    assert pedidos[0][0].endswith("/ai_task/generate_data?return_response") and pedidos[0][1]["entity_id"] == "ai_task.boa"
    assert st._pensa(casa, "x", 5) == "comum" and st._pensa(casa, "x", 5) == "comum"
    assert len(pedidos) == 2  # com erro, descansa antes de tentar de novo


def test_ia_que_falha_nao_esvazia_a_lista(casa):
    diz(casa, "criar script temporário", "liga a TV")
    casa.pensar = lambda q: ""
    diz(casa, "quero assim tipo alguma coisa bonita")
    assert st.estado(casa)["rascunho"]["passos"] == ["liga a TV"]
