"""Scripts temporários: só com pedido claro, só com o sim da pessoa, e com as travas da voz. Tudo simulado."""

from __future__ import annotations

import json
import threading

import pytest

from ultron.server import home_assistant_brain as cerebro
from ultron.server import modelo_scripts as ms
from ultron.server import scripts_temporarios as st
from ultron.server import skills_da_pessoa as sk

from .conftest import Resposta


@pytest.fixture
def casa(monkeypatch):
    ms._NO_HA.clear()
    sk._GIT.update(em=-1e9, situacao="")
    sk._CACHE.clear()
    sk._CACHE.update(ate=-1e9, skills={})
    st._MODO.clear()
    st._RODANDO.clear()
    st._TELA["vista"] = -1e9
    st._TAREFA.update(entidade="", fora=-1e9)
    st._MAPA.update(itens={}, ate=-1e9)
    st._PROCURA.update(rodando=False, fora=-1e9)
    st._LUGAR.clear()
    st._TENTOU.clear()
    st._ORDEM.clear()
    st._PERGUNTOU.clear()
    st._TELA["modo"] = "criar"
    monkeypatch.setattr(st, "CONFERE", 0.0)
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
    monkeypatch.setattr(st, "mapa", lambda c: {})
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
    for trabalho in threading.enumerate():  # o trabalho de fundo termina antes de o teste soltar as trocas
        if trabalho is not threading.current_thread():
            trabalho.join(2)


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
    assert acoes[-1] == {"set_conversation_response": "tome água."} and len(acoes) == 2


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


@pytest.mark.parametrize("fala, frases", [
    ("é para ativar Isso vai ser por voz eu vou falar cheguei tô muito louco", ["cheguei tô muito louco"]),
    ("quando eu falar cheguei cansado liga a luz", ["cheguei cansado"]),
    ("você falar alguma coisa para mim quando eu chegar em casa eu falar assim cheguei tô muito bêbado ou tô muito louco",
     ["cheguei tô muito bêbado", "tô muito louco"]),
    ("quando eu chegar em casa tipo falar assim tô muito louco mas vai falar tipo alguma coisa", ["tô muito louco"]),
    ("a frase de ativação é hora do filme", ["hora do filme"]),
    ("você vai falar assim descansa um pouco", []), ("ligar a luz do quarto", []), ("o nome da música é Se Beber Não Case", []),
    ("eu quero falar para você ligar a luz", []),
])
def test_acha_a_frase_que_ativa(fala, frases):
    assert st.ativacao(fala)[0] == frases


def test_ativacao_nao_vira_passo_nem_musica_vira_ativacao(casa):
    diz(casa, "criar script temporário", "ligar a luz do quarto", "tocar Se Beber Não Case no YouTube da TV")
    casa.pensar = lambda q: json.dumps({"nome": "Se Beber Não Case", "passos": ["ligar a luz do quarto", "tocar Se Beber Não Case no YouTube da TV"]})
    diz(casa, "alguma coisa aí Se Beber Não Case o nome da música")
    assert st.estado(casa)["rascunho"]["nome"] == ""
    casa.pensar = None
    assert "quando você disser Cheguei tô muito louco" in diz(casa, "é para ativar Isso vai ser por voz eu vou falar cheguei tô muito louco")
    r = st.estado(casa)["rascunho"]
    assert r["nome"] == "Cheguei tô muito louco" and len(r["passos"]) == 2
    assert "Posso guardar?" in diz(casa, "só isso")
    diz(casa, "sim")
    for fala in ("Ana, cheguei tô muito louco", "cheguei estou muito louco", "cheguei tô muito loco"):
        assert diz(casa, fala) == "Cheguei tô muito louco: tudo pronto."
    casa.feitos.clear()
    assert diz(casa, "cheguei") is None and diz(casa, "cheguei não tô muito louco") is None and not casa.feitos


def test_sim_mas_aceita_a_sugestao_e_corrige_a_frase(casa):
    casa.pensar = lambda q: json.dumps({"nome": "", "passos": ["falar: Eita! Toma uma água."]})
    out = diz(casa, "criar script temporário", "você falar alguma coisa para mim quando eu falar assim tô muito louco")
    assert "disser Tô muito louco" in out and "Coloco na lista?" in out and ".." not in out
    assert "disser Cheguei tô muito louco" in diz(casa, "sim mas pode ser cheguei tô muito louco")
    r = st.estado(casa)["rascunho"]
    assert r["nome"] == "Cheguei tô muito louco" and r["passos"] == ["falar: Eita! Toma uma água."]


def test_duas_frases_ativam_o_mesmo_script(casa):
    diz(casa, "criar script temporário", "liga a TV", "eu vou falar cheguei cansado ou tô moído", "só isso", "sim")
    assert diz(casa, "tô moído") == diz(casa, "cheguei cansado") == "Cheguei cansado: tudo pronto."


def test_pergunta_onde_toca(casa):
    assert "Em qual aparelho" in diz(casa, "criar script temporário", "tocar Cinema no YouTube")
    assert "tocar Cinema no YouTube na TV do quarto" in diz(casa, "na TV do quarto")
    assert "Em qual aparelho" not in diz(casa, "liga a luz")


def test_script_ouvido_errado_ainda_abre(casa):
    assert "montar juntos" in diz(casa, "quero criar um clipes temporário")


ITENS = {
    "light.fita": {"nome": "Fita", "area_id": "q", "area": "Quarto"}, "light.luz": {"nome": "Luz", "area_id": "q", "area": "Quarto"},
    "script.stremio": {"nome": "Stremio: procurar", "area_id": "", "area": "", "sobre": "", "campos": {
        "onde": {"obrigatorio": True, "opcoes": ["projetor", "tv"]}, "busca": {"obrigatorio": False, "opcoes": []}}},
}


@pytest.fixture
def com_mapa(casa, monkeypatch):
    casa.acesso = lambda: ("http://ha.test", "t")
    monkeypatch.setattr(st, "mapa", lambda c: ITENS)
    monkeypatch.setattr(st, "_tarefa_ha", lambda *a: "")
    monkeypatch.setattr(st, "_nome_da_casa", lambda *a: False)
    casa.posts = []
    monkeypatch.setattr(st.httpx, "post", lambda url, **k: (casa.posts.append((url, k["json"])), Resposta({"service_response": {}}))[1])
    return casa


@pytest.mark.parametrize("passo, bruto, vale", [
    ("ligar as fitas", {"alvo": ["light.fita", "light.luz"], "servico": "turn_on", "dados": {"color_name": "blue"}}, True),
    ("ligar a luz do quarto", {"alvo": ["light.fita", "light.luz"], "servico": "turn_on"}, False),  # é uma só
    ("ligar a luz", {"alvo": "light.luz", "servico": "turn_off"}, False),  # direção trocada
    ("desligar a luz", {"alvo": "light.luz", "servico": "light.turn_off"}, True),
    ("ligar a luz", {"alvo": "light.inventada", "servico": "turn_on"}, False),
    ("ligar a luz", {"alvo": "light.luz", "servico": "turn_on", "dados": {"entity_id": "all"}}, False),
    ("ligar a luz", {"alvo": "light.luz", "servico": "homeassistant.restart"}, False),
    ("procurar X no Stremio", {"alvo": "script.stremio", "dados": {"onde": "projetor", "busca": "X"}}, True),
    ("procurar X no Stremio", {"alvo": "", "servico": "script.stremio", "dados": {"onde": "tv"}}, True),
    ("procurar X no Stremio", {"alvo": "script.stremio", "dados": {"onde": "garagem", "busca": "X"}}, False),
    ("procurar X no Stremio", {"alvo": "script.stremio", "dados": {"busca": "X"}}, False),  # falta o obrigatório
    ("procurar X no Stremio", {"alvo": "stremio", "dados": {"onde": "tv"}}, True),  # sem o "script."
    ("ligar a luz em 30", {"alvo": "light.luz", "servico": "turn_on"}, False),  # perdeu o número
    ("ligar a luz em 30", {"alvo": "light.luz", "servico": "turn_on", "dados": {"brightness_pct": 30}}, True),
    ("abrir o portão", {"alvo": "light.luz", "servico": "turn_on"}, False), ("ligar a luz", None, False),
])
def test_confere_o_aparelho_escolhido(com_mapa, passo, bruto, vale):
    assert bool(st._lugar_bom(passo, bruto, com_mapa)) is vale


def test_passo_mostra_onde_mora_e_vira_comando_real(com_mapa):
    com_mapa.pensar = lambda q: json.dumps({"passos": [{"n": 1, "alvo": "light.luz", "servico": "turn_on", "dados": {"color_name": "blue"}}, {"n": 2, "alvo": ""}]})
    com_mapa_onde = st._onde_fala(["tocar Y no YouTube"])
    assert com_mapa_onde == ["Diga em qual aparelho"]  # não chuta a TV
    st.localizar(["ligar a luz em azul", "tocar X"], com_mapa)
    assert st._onde_fala(["ligar a luz em azul", "tocar X", "falar: oi, tudo bem"]) == ["Luz · Quarto · light.turn_on", "Sem comando exato na casa: vai como frase", ""]
    seq = st.corpo("N", ["ligar a luz em azul", "tocar X"], com_mapa)["sequence"]
    assert seq[0] == {"alias": "ligar a luz em azul", "action": "light.turn_on", "target": {"entity_id": ["light.luz"]}, "data": {"color_name": "blue"}}
    assert seq[1]["action"] == "conversation.process"
    assert st._comodo({"passos": ["ligar a luz em azul", "tocar X"]}) == ("q", "Quarto")
    assert st._roda({"nome": "N", "passos": ["ligar a luz em azul", "tocar X"]}, com_mapa) == "N: tudo pronto."
    assert com_mapa.posts == [("http://ha.test/api/services/light/turn_on", {"entity_id": ["light.luz"], "color_name": "blue"})]
    assert com_mapa.feitos == ["tocar X"]


def test_ordem_na_hora_pergunta_o_que_falta_e_faz(com_mapa):
    st.estado(com_mapa)  # a aba está aberta
    com_mapa.pensar = lambda q: json.dumps({"passos": [], "pergunta": "Qual filme?"})
    assert diz(com_mapa, "entrar no projetor abrir o Stremio e procurar um filme") == "Qual filme?"
    pedidos = []
    com_mapa.pensar = lambda q: pedidos.append(q) or json.dumps({"passos": [
        {"texto": "procurar Matrix no Stremio do projetor", "alvo": "script.stremio", "dados": {"onde": "projetor", "busca": "Matrix"}}]})
    assert diz(com_mapa, "Matrix").startswith("Pronto: procurei Matrix no Stremio do projetor.")
    assert "procurar um filme. Matrix" in pedidos[0] and "null se os dados" not in pedidos[0]
    assert com_mapa.posts == [("http://ha.test/api/services/script/stremio?return_response", {"onde": "projetor", "busca": "Matrix"})]
    assert not st.guardados() and st.estado(com_mapa)["ordem"]["situacao"].startswith("Pronto")


def test_ordem_com_portao_nao_faz_nada_e_fora_da_aba_segue_normal(com_mapa):
    com_mapa.pensar = lambda q: json.dumps({"passos": [{"texto": "ligar a luz", "alvo": "light.luz", "servico": "turn_on"}, {"texto": "abrir o portão", "alvo": ""}]})
    assert diz(com_mapa, "faz agora liga a luz e abre a TV") is None  # aba fechada
    st.estado(com_mapa)
    assert "não entram" in diz(com_mapa, "faz agora liga a luz e a TV")
    assert "não entram" in diz(com_mapa, "faz agora: abre o portão")
    assert not com_mapa.posts and not com_mapa.feitos


def test_faz_agora_testa_a_lista_sem_guardar(com_mapa):
    diz(com_mapa, "criar script temporário", "liga a luz")
    st.estado(com_mapa)
    st._LUGAR["liga a luz"] = None
    assert diz(com_mapa, "faz agora") == "Pronto: liga a luz." and com_mapa.feitos == ["liga a luz"]
    assert not st.guardados() and st.estado(com_mapa)["rascunho"]["passos"] == ["liga a luz"]


def test_fala_alguma_coisa_pergunta_o_que_dizer(casa):
    casa.pensar = lambda q: json.dumps({"nome": "", "passos": ["falar: Cheguei morto ou tô moído"]})
    out = diz(casa, "criar script temporário", "você fala alguma coisa para mim quando eu falar assim cheguei morto ou tô moído")
    assert "disser Cheguei morto ou Tô moído" in out and "O que você quer que eu fale?" in out
    diz(casa, "fala assim descansa um pouco")
    assert st.estado(casa)["rascunho"]["passos"] == ["falar: Descansa um pouco"]


def test_escolha_recusada_ganha_uma_chance(com_mapa):
    respostas = [{"alvo": "script.stremio", "dados": {"filme": "X"}}, {"alvo": "script.stremio", "dados": {"onde": "tv", "busca": "X"}}]
    pedidos = []
    com_mapa.pensar = lambda q: pedidos.append(q) or json.dumps({"passos": [{"n": 1, **respostas[len(pedidos) - 1]}]})
    st.localizar(["procurar X no Stremio da TV"], com_mapa)
    assert st._LUGAR["procurar X no Stremio da TV"]["dados"] == {"onde": "tv", "busca": "X"}
    assert len(pedidos) == 2 and "recusadas" in pedidos[1]


@pytest.mark.parametrize("passo, vale", [("coloca o ar em 20 graus", False), ("coloca o ar quente em 20 graus", True)])
def test_ar_so_esquenta_se_a_pessoa_pedir(com_mapa, monkeypatch, passo, vale):
    monkeypatch.setitem(ITENS, "script.ar", {"nome": "Ar", "area_id": "", "area": "", "sobre": "", "campos": {
        "modo": {"obrigatorio": True, "opcoes": ["cool", "heat"]}, "temperatura": {"obrigatorio": False, "opcoes": []}}})
    assert bool(st._lugar_bom(passo, {"alvo": "script.ar", "dados": {"modo": "heat", "temperatura": 20}}, com_mapa)) is vale


def test_passo_sem_lugar_e_tentado_de_novo(com_mapa, monkeypatch):
    agora = [1000.0]
    monkeypatch.setattr(st.time, "monotonic", lambda: agora[0])
    respostas = ["", "light.luz"]
    com_mapa.pensar = lambda q: json.dumps({"passos": [{"n": 1, "alvo": respostas.pop(0), "servico": "turn_on"}]})
    st.localizar(["ligar a luz"], com_mapa)
    assert st._LUGAR["ligar a luz"] is None
    st.localizar(["ligar a luz"], com_mapa)  # cedo demais: não gasta outra pergunta
    assert len(respostas) == 1
    agora[0] += 21
    st.localizar(["ligar a luz"], com_mapa)
    assert st._LUGAR["ligar a luz"]["alvo"] == ["light.luz"]


LISTA = ["ligar a luz do quarto", "ligar as fitas de LED", "ligar ar condicionado em 16º", "tocar Velha Infância no YouTube"]


def _lista(casa):
    return st.estado(casa)["rascunho"]["passos"]


@pytest.mark.parametrize("fala, fim", [
    ("eu preciso que toque no Android TV", "na Android TV"), ("eu preciso que eu tocar no YouTube toque no Android TV", "no Android TV"),
    ("na TV do quarto", "na TV do quarto"), ("é pra tocar no projetor", "no projetor"),
])
def test_dizer_onde_toca_muda_o_passo_da_musica(casa, fala, fim):
    diz(casa, "criar script temporário", *LISTA)
    assert "Mudei para: tocar Velha Infância no YouTube" in diz(casa, fala)
    p = _lista(casa)
    assert p[:3] == LISTA[:3] and len(p) == 4 and p[3].startswith(LISTA[3] + " n") and p[3].endswith(fim[3:])
    diz(casa, "toca no projetor")  # mudou de ideia: troca, não soma
    assert _lista(casa)[3] == LISTA[3] + " no projetor" and len(_lista(casa)) == 4


def test_tira_e_muda_pelo_conteudo(casa):
    diz(casa, "criar script temporário", *LISTA)
    assert "Tirei: ligar as fitas" in diz(casa, "tira as fitas de LED")
    casa.pensar = lambda q: json.dumps({"nome": "", "passos": ["ligar a luz do quarto em azul", LISTA[2], LISTA[3]], "tirou": []})
    assert "Mudei para: ligar a luz do quarto em azul." in diz(casa, "muda a luz para azul")
    casa.pensar = lambda q: json.dumps({"nome": "", "passos": ["ligar a luz do quarto em azul", LISTA[2], "tocar Evidências no YouTube"], "tirou": [LISTA[3]]})
    assert "Mudei para: tocar Evidências no YouTube." in diz(casa, "troca a música por Evidências")
    assert _lista(casa) == ["ligar a luz do quarto em azul", LISTA[2], "tocar Evidências no YouTube"]


def test_ia_nao_tira_sem_a_pessoa_pedir_nem_soma_passo_vazio(casa):
    diz(casa, "criar script temporário", *LISTA[:3])
    casa.pensar = lambda q: json.dumps({"nome": "", "passos": [LISTA[0], "tocar no YouTube"], "tirou": [LISTA[1], LISTA[2]]})
    diz(casa, "eu queria uma coisa legal aí")
    assert _lista(casa) == LISTA[:3]
    casa.pensar = lambda q: ""
    assert "Não entendi a mudança" in diz(casa, "muda aquilo ali") and _lista(casa) == LISTA[:3]


def test_edita_na_tela_e_reabre_guardado(casa):
    item = cria(casa, fala="apaga a luz e liga a TV")
    assert item["passos"] == ["apaga a luz", "liga a TV"]
    assert "para mudar" in st.acao({"acao": "editar", "id": "cinema"}, casa)
    assert "Portão" in st.acao({"acao": "editar_passo", "n": 1, "texto": "abrir o portão"}, casa)
    assert "verbo" in st.acao({"acao": "editar_passo", "n": 1, "texto": "banana"}, casa)
    st.acao({"acao": "editar_passo", "n": 1, "texto": "apaga a fita"}, casa)
    st.acao({"acao": "subir", "n": 2}, casa)
    assert _lista(casa) == ["liga a TV", "apaga a fita"] and st.guardados()["cinema"]["passos"] == ["apaga a luz", "liga a TV"]
    diz(casa, "eu vou falar hora do filme")  # por voz, no mesmo rascunho da tela
    st.acao({"acao": "guardar"}, casa)
    assert list(st.guardados()) == ["hora do filme"] and st.guardados()["hora do filme"]["antes"] == ["apaga a luz", "liga a TV"]


def test_mudar_na_hora_de_guardar(casa):
    diz(casa, "criar script temporário", "liga a luz e liga a TV", "eu vou falar cinema bom", "só isso")
    assert "Troquei" in diz(casa, "troca o passo 1 por apaga a fita")
    assert _lista(casa) == ["apaga a fita", "liga a TV"] and not st.guardados()


def test_numero_por_extenso_muda_o_passo(casa):
    diz(casa, "criar script temporário", *LISTA)
    casa.pensar = lambda q: json.dumps({"nome": "", "passos": [*LISTA[:2], "ligar ar condicionado em 20º", LISTA[3]], "tirou": [LISTA[2]]})
    assert "Mudei para: ligar ar condicionado em 20º." in diz(casa, "na verdade coloca o ar em vinte graus")
    assert _lista(casa)[2] == "ligar ar condicionado em 20º"


@pytest.fixture
def skills(tmp_path):
    for nome, corpo in {
        "projetor": "# Projetor\n\nPara ver filme no projetor, use o modo HDMI e espere trinta segundos.\nSenha do projetor: abacaxi\nEndereço 192.0.2.7 fica na sala, chave ABCDEFGHIJKLMNOPQRSTUVWXYZ012345\n",
        "jardim": "# Jardim\n\nA bomba rega as plantas de manhã, sempre por dez minutos seguidos, nada mais.\n",
        "senhas-da-casa": "# Senhas\n\nNada aqui pode sair, nem o projetor nem o filme nem coisa alguma.\n",
    }.items():
        (tmp_path / nome).mkdir()
        (tmp_path / nome / "SKILL.md").write_text(f"---\nname: {nome}\ndescription: Sobre {nome}\n---\n{corpo}", encoding="utf-8")
    return tmp_path


def test_skills_comecam_desligadas_e_so_sai_o_trecho_limpo(casa, skills):
    assert "Achei 3" in st.acao({"acao": "skills", "fonte": str(skills)}, casa)
    assert sk.consultar("ver filme no projetor") == ("", [])
    assert "não leio" in st.acao({"acao": "skill", "nome": "senhas-da-casa", "ligada": True}, casa)
    st.acao({"acao": "skill", "nome": "projetor", "ligada": True}, casa)
    st.acao({"acao": "skill", "nome": "jardim", "ligada": True}, casa)
    texto, quais = sk.consultar("ver filme no projetor")
    assert quais == ["projetor"] and "trinta segundos" in texto
    assert not any(x in texto for x in ("abacaxi", "192.0.2.7", "ABCDEFGHIJ"))
    lista = {s["nome"]: s for s in st.estado(casa)["skills"]["lista"]}
    assert lista["senhas-da-casa"]["trancada"] and not lista["senhas-da-casa"]["ligada"]
    st.acao({"acao": "skill", "nome": "projetor", "ligada": False}, casa)
    assert "projetor" not in sk.consultar("ver filme no projetor")[1]


@pytest.mark.parametrize("fonte", ["pasta/relativa", "https://exemplo.com/x/y", "https://github.com/a", "--upload-pack=x", "//servidor/pasta", "http://github.com/a/b"])
def test_fonte_de_skills_estranha_e_recusada(casa, monkeypatch, fonte):
    monkeypatch.setattr(sk.subprocess, "run", lambda *a, **k: pytest.fail("rodou git"))
    assert "Não achei essa pasta" in sk.apontar(fonte) and sk.estado()["fonte"] == ""


def test_agente_le_a_skill_e_responde_pergunta(casa, skills):
    sk.apontar(str(skills))
    sk.ligar("projetor", True)
    pedidos = []
    casa.pensar = lambda q: pedidos.append(q) or json.dumps({"nome": "", "passos": [], "tirou": [], "fala": "Dá para usar o modo HDMI."})
    out = diz(casa, "criar script temporário", "como eu vejo um filme no projetor")
    assert out.startswith("Dá para usar o modo HDMI.") and "trinta segundos" in pedidos[-1] and "abacaxi" not in pedidos[-1]
    assert st.estado(casa)["rascunho"]["consultou"] == ["projetor"]


def test_nao_diz_que_montou_sem_montar(casa):
    casa.pensar = lambda q: json.dumps({"nome": "", "passos": ["teletransportar o sofá"], "tirou": [], "fala": "Prontinho, montei!"})
    out = diz(casa, "criar script temporário", "monta algo pra ver futebol")
    assert "montei" not in out and "Não tenho comando certo para: teletransportar o sofá" in out and _lista(casa) == []


def test_nao_inventa_fala_que_ninguem_pediu(casa):
    casa.pensar = lambda q: json.dumps({"nome": "", "passos": ["falar: Que bom que você chegou", "ligar a luz da sala"], "tirou": []})
    diz(casa, "criar script temporário", "quero um clima gostoso na sala")
    r = st.estado(casa)["rascunho"]
    assert not any("Que bom" in x for x in [*r["passos"], *r["sugestao"]])


def test_a_pessoa_escolhe_o_modelo_dos_scripts(casa, monkeypatch):
    monkeypatch.setattr(ms, "_provedor", lambda p: ("https://x.test/v1", "k" if p == "claude" else "", "padrao"))
    opcoes = {o["id"]: o["pronta"] for o in st.estado(casa)["modelo"]["opcoes"]}
    assert opcoes[""] and opcoes["comum"] and opcoes["nuvem:claude"] and not opcoes["nuvem:openai"]
    assert '"k"' not in json.dumps(st.estado(casa)["modelo"])
    assert "Falta a chave" in st.acao({"acao": "modelo", "id": "nuvem:openai"}, casa)
    assert "Não achei" in st.acao({"acao": "modelo", "id": "nuvem:outro"}, casa)
    assert "não é válido" in st.acao({"acao": "modelo", "id": "nuvem:claude", "modelo": "a b\n"}, casa)
    st.acao({"acao": "modelo", "id": "nuvem:claude", "modelo": "claude-x"}, casa)
    casa.pensar = lambda q: "comum"
    monkeypatch.setattr(ms, "pela_nuvem", lambda p, m, q: f"{p} {m}")
    assert st._pensa(casa, "x", 5) == "claude claude-x" and not ms.USADO["reserva"]
    monkeypatch.setattr(ms, "pela_nuvem", lambda *a: 1 / 0)
    assert st._pensa(casa, "x", 5) == "comum" and ms.USADO["reserva"]
    st.acao({"acao": "modelo", "id": "comum"}, casa)
    assert st._pensa(casa, "x", 5) == "comum" and not ms.USADO["reserva"]


def test_escolhe_uma_ia_do_ha(casa, monkeypatch):
    casa.acesso = lambda: ("http://ha.test", "t")
    casa.pensar = lambda q: "comum"
    monkeypatch.setattr(ms.httpx, "get", lambda *a, **k: Resposta([{"entity_id": "ai_task.b", "state": "x"}, {"entity_id": "conversation.a", "state": "x"}]))
    st.acao({"acao": "modelos"}, casa)
    assert "ha:ai_task.b" in [o["id"] for o in ms.opcoes()] and "ha:conversation.a" not in [o["id"] for o in ms.opcoes()]
    st.acao({"acao": "modelo", "id": "ha:ai_task.b"}, casa)
    pedidos = []
    monkeypatch.setattr(st.httpx, "post", lambda url, **k: (pedidos.append(k["json"]), Resposta({"service_response": {"data": "ok"}}))[1])
    assert st._pensa(casa, "x", 5) == "ok" and pedidos[0]["entity_id"] == "ai_task.b"


def test_link_privado_abre_o_login_do_git_e_baixa(casa, monkeypatch):
    link, chamadas = "https://github.com/dono/repo", []

    def roda(cmd, **k):
        chamadas.append((cmd, k["env"]["GCM_INTERACTIVE"]))
        return type("R", (), {"returncode": 0 if k["env"]["GCM_INTERACTIVE"] == "auto" else 1, "stdout": b""})()

    monkeypatch.setattr(sk.subprocess, "run", roda)
    monkeypatch.setattr(sk, "_git_exe", lambda: "")
    assert "Falta o Git" in sk.apontar(link) and not chamadas
    monkeypatch.setattr(sk, "_git_exe", lambda: "git")
    assert "Entre na sua conta" in sk.apontar(link + ".git")
    for t in [t for t in sk.threading.enumerate() if t.name == "skills"]:
        t.join(5)
    assert [j for _, j in chamadas] == ["never", "auto"] and chamadas[1][0][-2] == link
    assert sk.estado()["fonte"] == link and sk.estado()["situacao"] == ""


ZOEIRA = "falar: Caramba mano, bebeu de novo! | Olha quem chegou torto! | Bebe água, campeão!"


def test_brincadeira_sorteada_e_contar_no_fim(casa, monkeypatch):
    diz(casa, "criar script temporário", "ligar a luz do quarto")
    casa.pensar = lambda q: json.dumps({"nome": "", "passos": [ZOEIRA, "ligar a luz do quarto", "falar o que eu fiz"], "tirou": []})
    out = diz(casa, "eu queria que você brincasse comigo, qualquer coisa aleatória, e no final você fala o que você fez")
    assert "uma de 3 brincadeiras" in out and "contar no fim" in out and "Olha quem" not in out
    assert _lista(casa) == [ZOEIRA, "ligar a luz do quarto", st.CONTA]
    outra = ZOEIRA.replace("Bebe água, campeão!", "Se prepara pra ressaca!")
    casa.pensar = lambda q: json.dumps({"nome": "", "passos": [outra, "ligar a luz do quarto", st.CONTA], "tirou": []})
    diz(casa, "acho que pode ser alguma coisa tipo assim caramba mano se prepara para a ressaca")
    assert _lista(casa) == [outra, "ligar a luz do quarto", st.CONTA]  # troca as antigas, não soma


def test_responder_a_sugestao_de_fala_com_um_exemplo(casa):
    diz(casa, "criar script temporário", "ligar a luz do quarto")
    casa.pensar = lambda q: json.dumps({"nome": "", "passos": ["falar: Bora pirar!", "ligar a luz do quarto"], "tirou": []})
    diz(casa, "fala uma coisa diferente aí pra mim")
    casa.pensar = lambda q: json.dumps({"nome": "", "passos": [ZOEIRA, "ligar a luz do quarto"], "tirou": []})
    diz(casa, "eu acho que você pode fazer alguma coisa tipo assim Caramba mano você bebeu de novo")
    assert ZOEIRA in _lista(casa)


def test_fala_antes_faz_e_conta_so_o_que_deu_certo(casa, monkeypatch):
    ordem = []
    monkeypatch.setattr(st.random, "choice", lambda x: x[1])
    casa.pedir = lambda p: (ordem.append(p), ("", "TV" not in p))[1]
    item = {"nome": "cheguei tonto", "passos": [ZOEIRA, "ligar a luz", "tocar Evidências no YouTube", "ligar a TV", st.CONTA]}
    with st._TRAVA:
        st._grava({"scripts": {"cheguei tonto": item}, "lixeira": None})
    partes = st.em_partes("c9", "cheguei tonto", casa)
    assert next(partes) == "Olha quem chegou torto! "
    fim = "".join(partes)
    assert fim == "Pronto: liguei a luz e coloquei pra tocar Evidências no YouTube. Só não consegui ligar a TV."
    assert ordem == ["ligar a luz", "tocar Evidências no YouTube", "ligar a TV"]


def test_em_partes_devolve_falso_quando_nao_e_daqui(casa):
    g = st.em_partes("c9", "que horas são", casa)
    with pytest.raises(StopIteration) as fim:
        next(g)
    assert fim.value.value is False


def test_no_ha_a_resposta_sorteia_e_nao_vira_modelo(casa):
    acoes = st.corpo("x", ["falar: Oi {{ states }} | Olá!", "falar: e aí", "ligar a luz", st.CONTA], casa)["sequence"]
    falas = [a["set_conversation_response"] for a in acoes if "set_conversation_response" in a]
    assert falas == ['{{ ["Oi  states", "Olá!"] | random }} e aí. Pronto: liguei a luz.'] and "set_conversation_response" in acoes[-1]


def test_portao_nao_entra_no_meio_da_brincadeira(casa):
    diz(casa, "criar script temporário", "ligar a luz do quarto")
    casa.pensar = lambda q: json.dumps({"nome": "", "passos": ["falar: Oi | abrir o portão", "ligar a luz do quarto"], "tirou": []})
    assert "Portão" in diz(casa, "brinca comigo") and _lista(casa) == ["ligar a luz do quarto"]


def test_frase_comprida_sai_do_sorteio_sem_derrubar_as_outras(casa):
    diz(casa, "criar script temporário", "ligar a luz do quarto")
    casa.pensar = lambda q: json.dumps({"nome": "", "passos": ["falar: " + "bla " * 80 + "| Oi! | Olá!", "ligar a luz do quarto"], "tirou": []})
    diz(casa, "brinca comigo")
    assert _lista(casa)[0] == "falar: Oi! | Olá!"


# -- o agente em etapas -----------------------------------------------------------------------------
from ultron.server import agente_scripts as ag  # noqa: E402


def test_agente_consulta_antes_e_nao_repete():
    respostas = [{"usar": [{"nome": "casa", "busca": "tv"}, {"nome": "inventada", "busca": "x"}]}, {"usar": [{"nome": "casa", "busca": "tv"}]}, {"passos": ["ok"]}]
    vistos, pedidos, feitas = [], [], []
    out = ag.pensar(lambda q, s: pedidos.append(q) or json.dumps(respostas.pop(0)), "P", {"casa": lambda b: feitas.append(b) or "TV da sala"}, lambda n, b: vistos.append((n, b)))
    assert out == {"passos": ["ok"]} and feitas == ["tv"] and vistos == [("casa", "tv")]
    assert "TV da sala" in pedidos[1] and "já foi feita" in pedidos[2]


def test_agente_para_de_consultar_e_aguenta_erro():
    n = []
    sempre = lambda q, s: n.append(q) or json.dumps({"usar": [{"nome": "casa", "busca": str(len(n))}]})  # noqa: E731
    assert ag.pensar(sempre, "P", {"casa": lambda b: 1 / 0}, lambda *a: None) is None
    assert len(n) == ag.MAX_ETAPAS and "não consegui consultar" in n[1] and "resposta final" in n[-1]
    assert ag.pensar(lambda q, s: "sei lá", "P", {}, lambda *a: None) is None


def test_duvida_vira_pergunta_com_botoes(com_mapa):
    diz(com_mapa, "criar script temporário", "liga a luz")
    com_mapa.pensar = lambda q: json.dumps({"nome": "", "passos": ["liga a luz"], "tirou": [], "fala": "Em qual tela?", "opcoes": ["Projetor", "abrir o portão", "Sala"]})
    assert diz(com_mapa, "eu queria ver um filme bem legal hoje de noite aqui") == "Em qual tela?"
    assert st.estado(com_mapa)["rascunho"]["opcoes"] == ["Projetor", "Sala"]


class Casinha:
    """Uma casa de mentira que guarda o estado e conta os comandos."""

    def __init__(self, monkeypatch, liga=True):
        self.luz, self.posts = "off", []
        monkeypatch.setattr(st.httpx, "get", lambda url, **k: Resposta({"state": self.luz, "attributes": {}}))

        def post(url, **k):
            self.posts.append(url.split("/services/")[1])
            if liga or "script" in url:
                self.luz = "on"
            return Resposta({} if "script" in url else [])

        monkeypatch.setattr(st.httpx, "post", post)


LUZ = {"texto": "ligar a luz", "alvo": "light.luz", "servico": "turn_on", "dados": {}}


def test_fazer_agora_confere_no_aparelho(com_mapa, monkeypatch):
    c = Casinha(monkeypatch)
    st.estado(com_mapa)
    st.acao({"acao": "modo", "modo": "fazer"}, com_mapa)
    com_mapa.pensar = lambda q: json.dumps({"passos": [LUZ]})
    assert diz(com_mapa, "liga a luz") == "Pronto: liguei a luz."
    e = st.estado(com_mapa)
    assert c.posts == ["light/turn_on"] and e["modo"] == "fazer" and "Conferindo se deu certo" in e["ordem"]["etapas"]
    assert not st.guardados() and e["rascunho"] is None
    assert diz(com_mapa, "que horas são") is None  # conversa segue o caminho normal


def test_falhou_no_aparelho_nao_repete_o_mesmo_comando_e_diz_a_verdade(com_mapa, monkeypatch):
    c = Casinha(monkeypatch, liga=False)
    st.estado(com_mapa)
    ms.escolher("comum")
    pedidos = []
    com_mapa.pensar = lambda q: pedidos.append(q) or json.dumps({"passos": [LUZ]})
    assert diz(com_mapa, "faz agora: liga a luz") == "Não consegui ligar a luz."
    assert c.posts == ["light/turn_on"] and "JÁ FOI TENTADO" in pedidos[-1]


def test_outro_caminho_so_depois_de_falhar_e_portao_nunca(com_mapa, monkeypatch):
    c = Casinha(monkeypatch, liga=False)
    st.estado(com_mapa)
    ms.escolher("comum")
    com_mapa.pensar = lambda q: json.dumps({"passos": [{"texto": "abrir o portão", "alvo": "light.luz", "servico": "turn_on"}] if "JÁ FOI TENTADO" in q else [LUZ]})
    assert diz(com_mapa, "faz agora: liga a luz") == "Não consegui ligar a luz." and c.posts == ["light/turn_on"]


def test_rascunho_espera_enquanto_ela_faz(com_mapa, monkeypatch):
    diz(com_mapa, "criar script temporário", "liga a luz")
    Casinha(monkeypatch)
    st.estado(com_mapa)
    st.acao({"acao": "modo", "modo": "fazer"}, com_mapa)
    com_mapa.pensar = lambda q: json.dumps({"passos": [], "pergunta": "Qual luz?", "opcoes": ["Quarto"]})
    assert diz(com_mapa, "liga uma luz") == "Qual luz?" and st.estado(com_mapa)["ordem"]["opcoes"] == ["Quarto"]
    com_mapa.pensar = lambda q: json.dumps({"passos": [LUZ]})
    assert "liguei a luz" in diz(com_mapa, "Quarto")
    st.acao({"acao": "modo", "modo": "criar"}, com_mapa)
    assert st.estado(com_mapa)["rascunho"]["passos"] == ["liga a luz"]


def test_segundo_caminho_nao_mexe_em_outra_coisa_nem_com_a_reserva(com_mapa, monkeypatch):
    c = Casinha(monkeypatch, liga=False)
    st.estado(com_mapa)
    outro = {"texto": "procurar um filme no Stremio", "alvo": "script.stremio", "dados": {"onde": "projetor", "busca": "x"}}
    com_mapa.pensar = lambda q: json.dumps({"passos": [outro] if "JÁ FOI TENTADO" in q else [LUZ]})
    ms.escolher("comum")
    assert diz(com_mapa, "faz agora: liga a luz") == "Não consegui ligar a luz." and c.posts == ["light/turn_on"]
    pedidos = []
    monkeypatch.setattr(ms, "escolhido", lambda: {"id": "", "nome": "Automático", "modelo": ""})
    monkeypatch.setattr(st, "_tarefa_ha", lambda *a: "")
    com_mapa.pensar = lambda q: pedidos.append(q) or json.dumps({"passos": [LUZ]})
    diz(com_mapa, "faz agora: liga a luz")
    assert not any("JÁ FOI TENTADO" in q for q in pedidos)  # com a reserva, nem tenta


def test_conta_todas_as_falhas_mesmo_as_que_ficaram_sem_segundo_caminho(com_mapa, monkeypatch):
    Casinha(monkeypatch, liga=False)
    st.estado(com_mapa)
    ms.escolher("comum")
    azul = {"texto": "ligar a luz em azul", "alvo": "light.luz", "servico": "turn_on", "dados": {"color_name": "blue"}}
    verde = azul | {"dados": {"color_name": "green"}}
    com_mapa.pedir = lambda p: ("", False)
    com_mapa.pensar = lambda q: json.dumps({"passos": [verde] if "JÁ FOI TENTADO" in q else [azul, {"texto": "tocar Evidências na sala", "alvo": ""}]})
    out = diz(com_mapa, "faz agora: luz azul e Evidências na sala")
    assert "ligar a luz em azul" in out and "tocar Evidências na sala" in out and "liguei" not in out


def test_ia_muda_tem_segunda_chance_e_depois_diz_a_verdade(com_mapa):
    diz(com_mapa, "criar script temporário", "liga a luz")
    fala = "eu queria que você brincasse comigo também quando eu falasse essa frase pode ser qualquer coisa aleatória"
    pedidos = []
    com_mapa.pensar = lambda q: pedidos.append(q) or ""
    assert diz(com_mapa, fala) == "A IA não respondeu agora. Pode repetir a frase?" and len(pedidos) >= 2
    respostas = ["", json.dumps({"passos": ["falar: Oi, sumido! | Olha quem chegou!", "liga a luz"]})]
    com_mapa.pensar = lambda q: respostas.pop(0)
    assert "2 brincadeiras" in diz(com_mapa, fala)


@pytest.mark.parametrize("sim", ["pode colocar na lista", "coloca", "sim, coloca as duas aí", "adiciona na lista por favor", "pode pôr", "Bruninha, pode colocar na lista", "sim"])
def test_varios_jeitos_de_aceitar_a_sugestao(com_mapa, sim):
    diz(com_mapa, "criar script temporário", "liga a luz")
    rasc = next(iter(st._MODO.values()))
    rasc["sugestao"] = ["ligar a fita"]
    com_mapa.pensar = lambda q: ""
    assert diz(com_mapa, sim).startswith("Coloquei 1 passo") and rasc["passos"] == ["liga a luz", "ligar a fita"]


def test_colocar_outra_coisa_nao_e_um_sim():
    for t in ("coloca o ar em 20", "pode colocar uma música", "coloca a luz azul", "não coloca"):
        assert not st._COLOCA.match(st._plano(t))


def test_modo_festa_so_vale_com_efeito_de_verdade(com_mapa, monkeypatch):
    itens = {**ITENS, "light.fita": {**ITENS["light.fita"], "efeitos": ["Pisca 7 cores", "Cor fixa"]}}
    monkeypatch.setattr(st, "mapa", lambda c: itens)
    fita = {"alvo": "light.fita", "servico": "turn_on"}
    assert st._lugar_bom("ligar a fita em modo festa", fita, com_mapa) is None
    assert st._lugar_bom("ligar a fita no efeito Pisca 7 cores", fita | {"dados": {"effect": "Pisca 7 cores"}}, com_mapa)["dados"] == {"effect": "Pisca 7 cores"}
    assert st._lugar_bom("ligar a fita no efeito X", fita | {"dados": {"effect": "Inventado"}}, com_mapa) is None
    assert st._lugar_bom("ligar a luz piscando", {"alvo": "light.luz", "servico": "turn_on", "dados": {"effect": "Pisca 7 cores"}}, com_mapa) is None
    assert "efeitos: Pisca 7 cores|Cor fixa" in st._catalogo(itens) and "sem efeitos" in st._catalogo(itens)
    diz(com_mapa, "criar script temporário", "liga a luz")
    com_mapa.pensar = lambda q: json.dumps({"passos": ["liga a luz", "ligar a fita no efeito Pisca 7 cores"]})
    diz(com_mapa, "eu queria aquelas fitas piscando colorido como se fosse festa")
    assert st.estado(com_mapa)["rascunho"]["passos"] == ["liga a luz", "ligar a fita no efeito Pisca 7 cores"]


def test_coloca_na_lista_sem_sugestao_nao_vira_passo(com_mapa):
    assert "O que eu coloco" in diz(com_mapa, "criar script temporário", "pode colocar na lista")
    assert "Já está" in diz(com_mapa, "liga a luz", "pode colocar na lista")
    assert st.estado(com_mapa)["rascunho"]["passos"] == ["liga a luz"]


# -- "pronto" sem ter feito ---------------------------------------------------------------------------
class Relogio:
    """Os estados da casa, com a hora do último movimento de cada um."""

    def __init__(self, monkeypatch, estados):
        self.estados = estados
        monkeypatch.setattr(st.httpx, "get", lambda url, **k: self if url.endswith("/api/states") else Resposta({"state": "off", "attributes": {}}))
        self.headers = {}

    def raise_for_status(self):
        pass

    def json(self):
        return self.estados


def _ha(segundos):
    from datetime import datetime, timezone

    return datetime.fromtimestamp(st.time.time() + segundos, timezone.utc).isoformat()


def test_pronto_sem_comando_faz_pelo_comando_certo(com_mapa, monkeypatch):
    Relogio(monkeypatch, [{"entity_id": "light.luz", "state": "on", "last_updated": _ha(-90), "attributes": {}}])
    monkeypatch.setattr(st, "_tarefa_ha", lambda *a: json.dumps({"passos": [{"texto": "desligar a luz", "alvo": "light.luz", "servico": "turn_off"}]}))
    assert st.garantir("desliga também a luz", "Pronto, luz desligada.", st.time.time(), com_mapa) == "Pronto: desliguei a luz."
    assert com_mapa.posts == [("http://ha.test/api/services/light/turn_off", {"entity_id": ["light.luz"]})]


@pytest.mark.parametrize("frase, pode", [
    ("coloca a TV nas câmeras", True), ("liga também a TV nas câmeras", True), ("mostra as câmeras de segurança na TV", True),
    ("TV: Entrada Câmeras NVR (HDMI 1) tv cameras", True), ("desliga as câmeras na TV", False), ("desliga a TV das câmeras", False),
    ("liga as câmeras", False), ("coloca a TV nas câmeras e desliga o alarme", False), ("coloca a TV nas câmeras e abre o portão", False),
    ("Câmeras: liberar NVR", False), ("coloca a TV na câmera e apaga a gravação", False),
])
def test_cameras_na_tv_so_troca_a_entrada(com_mapa, frase, pode):
    assert (st.motivo(frase, com_mapa) is None) is pode


def test_troca_de_entrada_nao_vira_falha_por_falta_de_retorno(com_mapa, monkeypatch):
    x = {"alvo": ["script.tv_cameras"], "servico": "script.tv_cameras", "dados": {}, "nome": "TV: Entrada Câmeras NVR (HDMI 1)"}
    monkeypatch.setattr(st, "_aciona_e_ouve", lambda *a: (True, ""))
    monkeypatch.setattr(st, "_lugar_bom", lambda p, x, c: x)
    monkeypatch.setattr(st, "_estados", lambda *a: {"media_player.tv": {"estado": "on"}})
    monkeypatch.setattr(st, "_julga", lambda *a: False)
    out = st._executa_e_confere("coloca a TV nas câmeras", [("mudar a TV para as câmeras", x)], com_mapa, -1.0)
    assert "não consegui confirmar" in out and "Não consegui" not in out
    x["nome"] = "Abrir aplicativo"
    assert "Não consegui" in st._executa_e_confere("abre o app", [("abrir o app", x)], com_mapa, -1.0)


def test_plano_vazio_tenta_mais_uma_vez(com_mapa, monkeypatch):
    Relogio(monkeypatch, [])
    planos = [{}, {"passos": [{"texto": "desligar a luz", "alvo": "light.luz", "servico": "turn_off"}]}]
    monkeypatch.setattr(st, "_planeja", lambda *a, **k: planos.pop(0))
    monkeypatch.setattr(st, "localizar", lambda *a: None)
    assert st.garantir("desliga a luz", "Pronto, luz desligada.", st.time.time(), com_mapa) == "Pronto: desliguei a luz." and len(com_mapa.posts) == 1


def test_aparelho_que_mudou_sozinho_nao_conta_como_feito(com_mapa, monkeypatch):
    Relogio(monkeypatch, [{"entity_id": "light.luz", "last_updated": _ha(3600), "context": {"user_id": None, "parent_id": None}}])
    monkeypatch.setattr(st, "_tarefa_ha", lambda *a: json.dumps({"passos": [{"texto": "desligar a luz", "alvo": "light.luz", "servico": "turn_off"}]}))
    assert st.garantir("desliga a luz", "Pronto, luz desligada.", st.time.time(), com_mapa) == "Pronto: desliguei a luz."


def test_pronto_sem_comando_e_sem_caminho_diz_a_verdade(com_mapa, monkeypatch):
    Relogio(monkeypatch, [{"entity_id": "light.luz", "state": "on", "last_updated": _ha(-90), "attributes": {}}])
    out = st.garantir("desliga a luz", "Pronto, luz desligada.", st.time.time(), com_mapa)
    assert "nenhum comando chegou" in out and not com_mapa.posts


@pytest.mark.parametrize("pedido, fala, estados", [
    ("desliga a luz", "Pronto, luz desligada.", [{"entity_id": "light.luz", "last_updated": _ha(3600), "context": {"user_id": "u"}}]),  # rodou
    ("abre o Stremio na TV", "Pronto, abrindo.", [{"entity_id": "script.stremio", "last_updated": _ha(-90), "attributes": {"last_triggered": _ha(3600)}}]),
    ("a luz está ligada?", "Sim, está ligada.", []), ("não desliga a luz", "Certo, não mexi.", []),
    ("desliga a luz", "Qual luz?", []), ("me conta uma piada", "Pronto, lá vai.", []), ("desliga a luz", "Não consegui agora", []),
    ("abre o portão", "Pronto, feito.", []),
])
def test_so_confere_ordem_dada_por_feita(com_mapa, monkeypatch, pedido, fala, estados):
    Relogio(monkeypatch, estados)
    assert st.garantir(pedido, fala, st.time.time(), com_mapa) == fala and not com_mapa.posts


def test_sem_leitura_da_casa_nao_repete_nada(com_mapa, monkeypatch):
    monkeypatch.setattr(st.httpx, "get", lambda *a, **k: 1 / 0)
    assert st.garantir("desliga a luz", "Pronto, luz desligada.", st.time.time(), com_mapa) == "Pronto, luz desligada." and not com_mapa.posts


@pytest.mark.parametrize("fala, vira", [
    ("desliga também o ar condicionado", "desliga o ar condicionado"), ("e desligar o ar condicionado", "desligar o ar condicionado"),
    ("e também desliga o ar por favor", "desliga o ar"), ("eu quero a luz", "eu quero a luz"), ("também", "também"),
])
def test_ligacao_nao_esconde_o_comando_da_casa(fala, vira):
    from ultron.server import home_assistant_brain as hb

    assert hb._sem_cortesia(fala) == vira


# -- a casa respondeu "pronto", mas o aparelho nao mudou ----------------------------------------------
AR = {
    "climate.ar": {"nome": "Ar Condicionado", "area_id": "q", "area": "Quarto"},
    "media_player.projetor": {"nome": "Projetor", "area_id": "q", "area": "Quarto"},
    "script.projetor_desligar": {"nome": "Projetor: desligar", "area_id": "", "area": "", "sobre": "", "campos": {}},
}
MAPA_REAL = st.mapa
OS_DOIS = "ligar ar condicionado e desligar o projetor"


@pytest.fixture
def quarto(com_mapa, monkeypatch):
    estados = {"climate.ar": "off", "media_player.projetor": "playing", "script.projetor_desligar": "off"}
    monkeypatch.setattr(st, "mapa", lambda c: AR)
    monkeypatch.setattr(st, "ESPERA_MUDAR", 0)
    monkeypatch.setattr(st.httpx, "get", lambda url, **k: Resposta({"state": estados[url.rsplit("/", 1)[-1]], "attributes": {}}))
    com_mapa.estados = estados
    return com_mapa


@pytest.mark.parametrize("fala", ["Concluído", "Ligando o ar condicionado e desligando o projetor.", "Ar condicionado em vinte e quatro graus."])
def test_casa_diz_pronto_e_nada_mudou(quarto, fala):
    out = st.conferir(OS_DOIS, fala, quarto)
    assert out == "Mandei o pedido, mas não vi mudar: Ar Condicionado aparece desligado e Projetor aparece ligado." and not quarto.posts


def test_conta_so_o_que_ficou_para_tras_e_cala_quando_mudou(quarto):
    quarto.estados["climate.ar"] = "cool"
    assert st.conferir(OS_DOIS, "Concluído", quarto) == "Mandei o pedido, mas não vi mudar: Projetor aparece ligado."
    quarto.estados["script.projetor_desligar"] = "on"  # a rotina dele ainda está no meio
    assert st.conferir(OS_DOIS, "Concluído", quarto) == "Concluído"
    quarto.estados.update({"script.projetor_desligar": "off", "media_player.projetor": "off"})
    assert st.conferir(OS_DOIS, "Concluído", quarto) == "Concluído"


def test_estado_suposto_nao_desmente(quarto, monkeypatch):
    """Aparelho por infravermelho não conta ao HA se ligou: vale o que a casa disse, e o resto segue conferido."""
    monkeypatch.setattr(st, "mapa", lambda c: {**AR, "climate.ar": {**AR["climate.ar"], "supoe": True}})
    assert st.conferir("liga o ar", "Pronto", quarto) == "Pronto"
    assert st.conferir(OS_DOIS, "Pronto", quarto) == "Mandei o pedido, mas não vi mudar: Projetor aparece ligado."


@pytest.mark.parametrize("atributos, supoe", [({"supported_controller": "Broadlink"}, True), ({"assumed_state": True}, True), ({}, None)])
def test_mapa_marca_estado_suposto(com_mapa, monkeypatch, atributos, supoe):
    monkeypatch.setattr(st, "mapa", MAPA_REAL)
    monkeypatch.setattr(st, "_MAPA", {"itens": {}, "ate": -1e9})
    vivo = [{"entity_id": "climate.ar", "state": "off", "attributes": {"friendly_name": "Ar", **atributos}}]
    monkeypatch.setattr(st, "_pelo_ws", lambda *a, **k: [{"exposed_entities": {"climate.ar": {"conversation": True}}}, [], [], [], vivo, {}])
    assert st.mapa(com_mapa)["climate.ar"].get("supoe") is supoe


@pytest.mark.parametrize("pedido, fala", [
    ("o ar está ligado?", "Não, está desligado."), ("não liga o ar", "Certo."), ("liga o ar às 7 horas", "Agendado."),
    ("liga o ar", "Não consegui ligar o ar."), ("liga o ar", "Em quantos graus?"), ("aumenta o som", "Feito."),
])
def test_nao_desmente_o_que_nao_da_para_provar(quarto, pedido, fala):
    assert st.conferir(pedido, fala, quarto) == fala


def test_sem_ler_o_estado_vale_o_que_a_casa_disse(quarto, monkeypatch):
    monkeypatch.setattr(st.httpx, "get", lambda *a, **k: 1 / 0)
    assert st.conferir("liga o ar", "Feito.", quarto) == "Feito."


def test_frase_direta_da_casa_tambem_e_conferida(quarto, ha, monkeypatch):
    from ultron.server import home_assistant_brain as cerebro

    ha.configurar()
    ha.respostas[:] = [Resposta({"response": {"response_type": "action_done", "speech": {"plain": {"speech": "Concluído"}}}})]
    assert cerebro.ask("c", OS_DOIS).startswith("Mandei o pedido, mas não vi mudar")


def test_ar_vai_mesmo_que_o_estado_ja_mostre(quarto):
    pedidos = []
    quarto.pensar = lambda q: pedidos.append(q) or ""
    st._planeja("liga o ar", quarto, onde={})
    assert "mande o comando mesmo que o estado já mostre isso" in pedidos[0]
