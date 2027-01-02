"""O programa da bandeja: ouvido, disco, tela, janela e voz do dono. Tudo simulado."""

from __future__ import annotations

import re
import sys
import time
from pathlib import Path
from types import SimpleNamespace as NS

import pytest

np = pytest.importorskip("numpy")

from ultron import ultron_desktop as d  # noqa: E402
from ultron import voice_id  # noqa: E402
from ultron.server import brand  # noqa: E402


@pytest.fixture(autouse=True)
def opcoes(monkeypatch, tmp_path):
    for chave in ("ASSISTANT_COLOR ASSISTANT_ORB ASSISTANT_ORB_POSITION ASSISTANT_SCREEN_WAKE ASSISTANT_SCREEN_OFF_S "
                  "ASSISTANT_ONLY_MY_VOICE ASSISTANT_DEBUG_TRANSCRIPTS ASSISTANT_FOLLOW_UP_S ASSISTANT_WALLPAPER "
                  "ULTRON_STT_LANGUAGE ULTRON_STT_HOTWORDS ULTRON_DESKTOP_STT ULTRON_SCREEN_WAKE_FILE").split():
        monkeypatch.delenv(chave, raising=False)
    monkeypatch.setattr(voice_id, "PRINT", tmp_path / "voz" / "owner.npy")
    monkeypatch.setattr(voice_id, "MODEL", tmp_path / "voz" / "m.onnx")
    monkeypatch.setattr(d, "has_speech", lambda audio: True)
    monkeypatch.setattr(d, "quick", lambda modelo, audio, hint="": modelo.quick(audio, hint))
    monkeypatch.setattr(d, "HOME_DIR", tmp_path)
    monkeypatch.setitem(d.BOOT, "error", "")


# -- ouvido ------------------------------------------------------------------------

SOM = np.full(d.CHUNK, 8000, np.int16)
NADA = np.zeros(d.CHUNK, np.int16)


class Acabou(Exception):
    pass


class Mic:
    def __init__(self, *partes):  # (som?, segundos)
        self.fila = [SOM if som else NADA for som, s in partes for _ in range(round(s / d.FRAME_S))]

    def read(self):
        if not self.fila:
            raise Acabou
        return self.fila.pop(0)

    def clear(self):
        pass


def seg(texto, logprob=-0.3, silencio=0.05):
    return texto, logprob, silencio


class Modelo:
    def __init__(self, *falas, sem_dica="alguma coisa"):
        self.falas, self.pedidos, self.sem_dica = list(falas), [], sem_dica

    def quick(self, _audio, hint=""):
        self.pedidos.append(hint)
        if not hint and self.pedidos[-2:-1] == ["Bruninha"] and self.sem_dica is not None:
            return seg(self.sem_dica)  # a conferência sem a dica
        fala = self.falas.pop(0)
        return seg(fala) if isinstance(fala, str) else (fala or [seg("")])[0]


class Boca:
    speaking, last_spoke = False, 0.0

    def __init__(self):
        self.ditas, self.paradas, self.said = [], 0, []

    def say(self, texto):
        self.ditas.append(texto)

    def stop(self):
        self.paradas += 1

    def echo(self, texto):
        return d.is_echo(texto, [t for _, t in self.said])


class App:
    hud_listening, conversing, orbe, deaf = False, False, True, False

    def __init__(self):
        self.s, self.mouth = dict(d._DEFAULTS), Boca()
        self.pedidos, self.estados, self.avisos = [], [], []
        self.brain = NS(busy=False, ask=self.pedidos.append)

    def set_state(self, estado):
        if self.estados[-1:] != [estado]:
            self.estados.append(estado)

    def notice(self, texto, _s):
        self.avisos.append(texto)

    def orb_on(self):
        return self.orbe


def ouvir(mic, wake, stt, app=None):
    app = app or App()
    ouvido = d.Ears(app)
    ouvido.mic_name = "Microfone de teste"
    with pytest.raises(Acabou):
        ouvido._loop(mic, wake, stt)
    for _ in range(50):
        if not any(t.name.endswith("(ask)") for t in d.threading.enumerate()):
            break
        time.sleep(0.01)
    return app


CURTA = ((False, 0.8), (True, 1.0), (False, 9))
LONGA = ((False, 0.8), (True, 4.0), (False, 9))


@pytest.fixture(autouse=True)
def _sem_tela(request, monkeypatch):
    """O que foi ouvido vai por rede para a tela: aqui não há tela."""
    if "conta_a_tela" not in request.node.name:
        monkeypatch.setattr(d, "show_heard", lambda called=False: None)


def test_chamou_e_pediu():
    stt = Modelo("Bruninha, acende a luz")
    app = ouvir(Mic(*CURTA), Modelo("Bruninha acende a luz"), stt)
    assert app.pedidos == ["acende a luz"] and app.conversing
    assert app.estados[:3] == ["idle", "hearing", "thinking"]
    assert app.mouth.ditas == []


def test_barulho_em_que_o_modelo_pequeno_inventa_o_nome():
    # Caso real: com a dica do nome, um barulho virou "Bruninha"; o texto certo não o tem.
    app = ouvir(Mic(*CURTA), Modelo("Bruninha."), Modelo("Prajeita. Se bem, o facho."))
    assert app.pedidos == app.mouth.ditas == app.avisos == [] and set(app.estados) == {"idle"}


@pytest.mark.parametrize(
    "trecho",
    [[], [seg("Bruninha, o facho.", logprob=-1.4)], [seg("Se bem, o facho", logprob=-1.1)], [seg("Bruninha", logprob=-0.9, silencio=0.9)],
     [seg("Bruna, liga a luz")], [seg("Bruno")], [seg("Legendas pela comunidade Amara.org")]],
)
def test_barulho_ou_outro_nome_fica_em_silencio(trecho):
    app = ouvir(Mic(*CURTA), Modelo("Bruninha."), Modelo(trecho))
    assert app.pedidos == app.mouth.ditas == app.avisos == [] and set(app.estados) == {"idle"}
    assert app.mouth.paradas == 0


def test_nome_repetido_sem_parar_e_barulho(monkeypatch):
    # Caso real: com a dica, até silêncio puro vira "Bruninha Bruninha Bruninha" com nota alta.
    monkeypatch.setenv("ULTRON_STT_HOTWORDS", "Bruninha")
    eco = [seg("Bruninha Bruninha Bruninha Brun", logprob=-0.07)]
    app = ouvir(Mic(*CURTA), Modelo("Bruninha"), Modelo(eco, "O que é isso?"))
    assert app.pedidos == app.mouth.ditas == [] and set(app.estados) == {"idle"}
    # quem falou mesmo o nome continua atendido: ele aparece também sem a dica
    app = ouvir(Mic(*CURTA), Modelo("Bruninha"), Modelo(eco, "Bruninha, modo azul"))
    assert app.pedidos == ["modo azul"]


def test_barulho_constante_vira_o_novo_silencio():
    alto, baixo = np.full(1280, 4000, np.int16), np.full(1280, 50, np.int16)
    assert d.room_noise([alto] * 130, 300.0) == pytest.approx(4000, rel=0.01)
    assert d.room_noise([alto, alto, baixo] * 40, 300.0) == 300.0  # fala tem pausas
    assert d.room_noise([alto] * 10, 300.0) == 300.0  # curto demais para saber


def test_nao_repete_nao_entendi_sem_parar():
    app = App()
    ouvido = d.Ears(app)
    for _ in range(3):
        ouvido._say_again()
    assert len(app.mouth.ditas) == 1 and not app.conversing


def test_barulho_longo_tambem_precisa_do_nome_confirmado():
    app = ouvir(Mic(*LONGA), Modelo("Bruninha", "Bruninha."), Modelo("Se bem, o facho", "Prajeita, o facho."))
    assert app.pedidos == app.mouth.ditas == [] and set(app.estados) == {"idle"}


def test_nome_no_fim_da_frase():
    app = ouvir(Mic(*LONGA), Modelo("que horas são agora", "que horas são agora bruninha"),
                Modelo("Que horas são agora, Bruninha?"))
    assert app.pedidos == ["Que horas são agora?"]
    assert "hearing" in app.estados


def test_falar_dela_nao_e_falar_com_ela():
    app = ouvir(Mic(*CURTA), Modelo("a Bruninha é legal"), Modelo("A Bruninha é legal."))
    assert app.pedidos == app.mouth.ditas == [] and set(app.estados) == {"idle"}


def test_pedido_mudou_de_sentido_quando_inteiro():
    app = ouvir(Mic(*LONGA), Modelo("Bruninha"), Modelo("Bruninha", "Bruninha ligou pra mim ontem"))
    assert app.pedidos == app.mouth.ditas == []


def test_so_o_nome_espera_a_frase():
    mic = Mic((False, 0.8), (True, 0.6), (False, 2.5), (True, 1.5), (False, 9))
    app = ouvir(mic, Modelo("Bruninha"), Modelo("Bruninha.", "Acende a luz da sala."))
    assert app.pedidos == ["Acende a luz da sala."] and app.mouth.ditas == []


def test_so_o_nome_e_mais_nada_ela_fica_quieta():
    app = ouvir(Mic((False, 0.8), (True, 0.6), (False, 12)), Modelo("Bruninha"), Modelo("Bruninha."))
    assert app.pedidos == app.mouth.ditas == [] and app.estados[-1] == "idle"


def test_so_o_nome_sem_orbe_ela_responde():
    app = App()
    app.orbe = False
    ouvir(Mic((False, 0.8), (True, 0.6), (False, 4)), Modelo("Bruninha"), Modelo("Bruninha."), app)
    assert app.mouth.ditas == ["Sim?"]


def test_chamou_mas_nao_deu_para_entender():
    app = ouvir(Mic(*LONGA), Modelo("Bruninha"), Modelo("Bruninha", [seg("Bruninha, o facho", logprob=-1.5)]))
    assert app.pedidos == [] and len(app.mouth.ditas) == 1 and "senhor" not in app.mouth.ditas[0]


def test_continuacao_sem_o_nome_e_depois_quieta():
    app = App()
    app.conversing, app.mouth.last_spoke = True, time.time() - 1
    assert ouvir(Mic(*CURTA), Modelo(), Modelo("e a do quarto"), app).pedidos == ["e a do quarto"]
    app = App()
    app.conversing, app.mouth.last_spoke = True, time.time() - 30
    assert ouvir(Mic(*CURTA), Modelo("e a do quarto"), Modelo(), app).pedidos == []


@pytest.mark.parametrize("fala", ["a Bruninha é legal", "obrigado", "Legendas pela comunidade", ""])
def test_continuacao_ignora_conversa_alheia(fala):
    app = App()
    app.conversing, app.mouth.last_spoke = True, time.time() - 1
    ouvir(Mic(*CURTA), Modelo(), Modelo(fala), app)
    assert app.pedidos == app.mouth.ditas == []


def test_a_propria_saudacao_dita_pela_janela_nao_vale_como_chamado():
    app = ouvir(Mic(*CURTA), Modelo("Bruninha online"), Modelo("Bruninha online."))
    assert app.pedidos == app.mouth.ditas == []


def test_janela_de_continuacao_configuravel(monkeypatch):
    assert d.follow_up_seconds(d._DEFAULTS) == 8
    monkeypatch.setenv("ASSISTANT_FOLLOW_UP_S", "0")
    assert d.follow_up_seconds(d._DEFAULTS) == 0


def test_para_e_agradecimento():
    app = ouvir(Mic(*CURTA), Modelo("Bruninha para"), Modelo("Bruninha, para!"))
    assert app.mouth.paradas and app.pedidos == []
    assert ouvir(Mic(*CURTA), Modelo("Bruninha"), Modelo("Obrigada, Bruninha.")).pedidos == ["Obrigada"]


def test_eco_da_propria_voz():
    app = App()
    app.mouth.said, app.mouth.last_spoke = [(time.time(), "Boa noite, Bruninha aqui.")], time.time() + 60
    ouvir(Mic((False, 0.8), (True, 1.0), (False, 3)), Modelo("Bruninha aqui"), Modelo("Boa noite, Bruninha aqui."), app)
    assert app.pedidos == [] and app.mouth.paradas == 0


@pytest.mark.parametrize("ouvido", ["Bruninha.", "Bruninha aqui", "Bruninha, pode falar."])
def test_a_saudacao_nao_chama_a_si_mesma(ouvido):
    app = App()
    app.mouth.said, app.mouth.last_spoke = [(time.time(), "Bruninha aqui, pode falar.")], time.time() + 60
    ouvir(Mic((False, 0.8), (True, 0.6), (False, 3)), Modelo("Bruninha"), Modelo(ouvido), app)
    assert app.pedidos == [] and set(app.estados) == {"idle"} and app.mouth.paradas == 0


def test_a_janela_sabe_quando_ela_fala():
    app = App()
    app.hud_listening, app.mouth.speaking = True, True
    ouvir(Mic((False, 1)), Modelo(), Modelo(), app)
    assert app.estados == ["speaking"]


def test_filtro_frouxo_mas_quem_decide_e_o_modelo_maior():
    # Caso medido: o modelo pequeno, mesmo com a dica, errou o nome de um chamado de verdade.
    app = ouvir(Mic(*CURTA), Modelo("Burrinha, acende a luz"), Modelo("Bruninha, acende a luz"))
    assert app.pedidos == ["acende a luz"]


def test_o_modelo_maior_escreveu_um_nome_que_soa_igual():
    app = ouvir(Mic(*CURTA), Modelo("Bruninha acende"), Modelo("Bruninda, acende a luz"))
    assert app.pedidos == ["acende a luz"]
    # Sem o filtro ter ouvido o nome, a mesma palavra não vale nada.
    app = ouvir(Mic(*CURTA), Modelo("acende a luz"), Modelo("Bruninda, acende a luz"))
    assert app.pedidos == [] and set(app.estados) == {"idle"}


# -- escuta desligada ----------------------------------------------------------------


def app_de_verdade(monkeypatch):
    monkeypatch.setattr(d, "save_settings", lambda _s: None)
    app = d.UltronApp.__new__(d.UltronApp)
    app.s, app.mouth, app.mic_off, app.conversing = dict(d._DEFAULTS), Boca(), d.mic_off(), True
    return app


def test_escuta_desligada_vale_para_a_janela_e_depois_de_reiniciar(monkeypatch):
    app = app_de_verdade(monkeypatch)
    assert not app.deaf
    app._switch_listening()
    assert app.deaf and d.mic_off() and app.mouth.paradas == 1 and not app.conversing
    assert app_de_verdade(monkeypatch).deaf  # reiniciou
    app._switch_listening()
    assert not app.deaf and not app_de_verdade(monkeypatch).deaf


def test_arquivo_da_escuta_estragado_nao_derruba(monkeypatch):
    for texto in ("", "[]", "{", '{"outra": 1}'):
        (d.HOME_DIR / "escuta.json").write_text(texto, encoding="utf-8")
        assert d.mic_off() is False


def test_desligar_no_meio_da_frase_fecha_o_microfone(monkeypatch):
    app, fechados = App(), []
    app.stt = Modelo()

    class Fluxo:
        start = staticmethod(lambda: None)
        close = staticmethod(lambda: fechados.append(1))

    class Fim(BaseException):
        pass

    sd = NS(InputStream=lambda **_k: Fluxo, query_devices=lambda *_a: {"name": "Teste"})
    monkeypatch.setitem(d.sys.modules, "sounddevice", sd)
    monkeypatch.setattr(d, "pick_mic", lambda _n: 0)
    real, lidos = d.Mic, []

    class Falando(real):
        def __enter__(self):
            return super().__enter__()

        def read(self):
            lidos.append(1)
            if len(lidos) == 15:  # a pessoa ainda está falando
                app.deaf = True
            self._heard((SOM if len(lidos) > 6 else NADA).reshape(-1, 1), 0, None, None)
            return super().read()

    def dormir(_s):
        raise Fim  # só dorme com o microfone já fechado

    monkeypatch.setattr(d, "Mic", Falando)
    monkeypatch.setattr(d.time, "sleep", dormir)
    ouvido = d.Ears(app)
    ouvido._models = lambda: (Modelo(), app.stt)
    with pytest.raises(Fim):
        ouvido.run()
    assert len(lidos) == 15 and fechados and app.pedidos == app.stt.pedidos == []
    assert app.estados[-1] == "paused"


# -- vigia da janela -----------------------------------------------------------------


@pytest.fixture
def vigia(monkeypatch):
    m = NS(aberta=True, ligada=False, servidor=True, parado=999, fechou=0, abriu=0)

    def fechar(*_a):
        m.fechou, m.aberta = m.fechou + 1, False

    def abrir():
        m.abriu, m.aberta = m.abriu + 1, True

    monkeypatch.setattr(d, "_hud_window", lambda: 7 if m.aberta else 0)
    monkeypatch.setattr(d, "_hud_connected", lambda: m.ligada)
    monkeypatch.setattr(d, "_is_hud", lambda _p: m.servidor)
    monkeypatch.setattr(d, "open_hud", abrir)
    monkeypatch.setattr(d.ScreenWake, "_last_input", staticmethod(lambda: 0))
    monkeypatch.setattr(d.ctypes, "windll", NS(
        kernel32=NS(GetTickCount=lambda: m.parado * 1000), user32=NS(PostMessageW=fechar)), raising=False)
    m.w = d.Watch()
    m.passa = lambda *ts: [m.w.check(t) for t in ts]
    return m


def test_janela_sem_conexao_reabre_depois_de_um_minuto(vigia):
    vigia.passa(0, 30, 59)
    assert not vigia.fechou
    vigia.passa(61)
    assert (vigia.fechou, vigia.abriu) == (1, 1)
    vigia.passa(70, 140, 300)  # não fica abrindo e fechando
    assert vigia.abriu == 1
    vigia.passa(400)
    assert vigia.abriu == 2


@pytest.mark.parametrize("muda", [{"ligada": True}, {"servidor": False}, {"aberta": False}, {"parado": 5}])
def test_janela_que_fica_como_esta(vigia, muda):
    vars(vigia).update(muda)
    vigia.passa(0, 30, 61, 200)
    assert vigia.fechou == vigia.abriu == 0


def test_a_dica_nao_transforma_bruna_em_bruninha():
    stt = Modelo("Bruninha, acende a luz", sem_dica="Bruna, acende a luz")
    app = ouvir(Mic(*CURTA), Modelo("Bruninha acende a luz"), stt)
    assert app.pedidos == app.mouth.ditas == [] and set(app.estados) == {"idle"}


def test_a_dica_fez_pular_o_nome():
    # Caso medido: com a dica saiu só "acende a luz"; sem ela, o nome (ou quase) aparece.
    stt = Modelo("acende a luz da sala", "acende a luz da sala", sem_dica="Bruninda, acende a luz da sala")
    assert ouvir(Mic(*CURTA), Modelo("Bruninha acende"), stt).pedidos == ["acende a luz da sala"]


def test_nome_repetido_pela_dica_vale_um():
    app = ouvir(Mic((False, 0.8), (True, 0.6), (False, 12)), Modelo("Bruninha"), Modelo("Bruninha, " * 8, sem_dica="Brominha."))
    assert app.pedidos == app.mouth.ditas == [] and "hearing" in app.estados


def test_dica_do_nome_so_quando_ha_suspeita():
    wake, stt = Modelo("Bruninha acende"), Modelo("Bruninha, acende a luz")
    ouvir(Mic(*CURTA), wake, stt)
    assert wake.pedidos == ["Bruninha"] and stt.pedidos == ["Bruninha", ""]
    app, stt = App(), Modelo("e a do quarto")
    app.conversing, app.mouth.last_spoke = True, time.time() - 1
    ouvir(Mic(*CURTA), Modelo(), stt, app)
    assert stt.pedidos == [""]


def test_log_sem_o_que_foi_ouvido(monkeypatch, caplog):
    caplog.set_level("INFO")
    ouvir(Mic(*CURTA), Modelo("Bruninha abacaxi"), Modelo("Bruninha, compra abacaxi"))
    assert "abacaxi" not in caplog.text and "name: yes" in caplog.text
    monkeypatch.setenv("ASSISTANT_DEBUG_TRANSCRIPTS", "1")
    ouvir(Mic(*CURTA), Modelo("Bruninha abacaxi"), Modelo("Bruninha, compra abacaxi"))
    assert "abacaxi" in caplog.text


@pytest.mark.parametrize("frase, sim", [
    ("para", True), ("Pare, por favor.", True), ("cancela", True), ("Silêncio!", True), ("já chega", True),
    ("stop", True), ("para de tocar música", False), ("para a sala", False), ("espera o filme acabar", False)])
def test_parar(frase, sim):
    assert bool(d._STOP.match(frase)) is sim


def test_leve(monkeypatch):
    assert [d.stt_threads(n) for n in (1, 2, 4, 8, 32)] == [1, 1, 2, 4, 4]
    assert d.stt_model() == "base.en"
    monkeypatch.setenv("ULTRON_STT_LANGUAGE", "pt")
    assert d.stt_model() == "base"
    monkeypatch.setenv("ULTRON_DESKTOP_STT", "small")
    assert d.stt_model() == "small"


def test_fila_do_microfone_descarta_o_velho(monkeypatch):
    fluxo = NS(start=lambda: None, close=lambda: None)
    monkeypatch.setitem(d.sys.modules, "sounddevice", NS(InputStream=lambda **_k: fluxo))
    with d.Mic(None) as mic:
        for i in range(200):
            mic._heard(np.full((d.CHUNK, 1), i, np.int16), 0, None, None)
        assert len(mic.q) == d.Mic.BACKLOG == 50 and mic.read()[0] == 150
        mic.clear()
        assert not mic.q


def test_avisa_a_casa_no_inicio_e_no_fim(monkeypatch):
    from ultron.server import home_assistant_brain

    avisos = []
    monkeypatch.setattr(home_assistant_brain, "notify_listening", lambda ativo, letras=0: avisos.append(ativo))
    monkeypatch.setattr(d, "report_state", lambda estado: None)
    app = d.UltronApp.__new__(d.UltronApp)
    app.state, app.talking, app.icon, app._image = "idle", False, NS(), lambda rgb: rgb
    for estado in "hearing thinking speaking follow hearing thinking idle paused hearing idle".split():
        app.set_state(estado)
    assert avisos == [True, False, True, False]


# -- voz do dono ---------------------------------------------------------------------


def dono(monkeypatch, nota, mic=""):
    voice_id.PRINT.parent.mkdir(exist_ok=True)
    voice_id.MODEL.write_bytes(b"x")
    np.save(voice_id._print_of(mic), np.array([1.0, 0.0]))
    monkeypatch.setattr(voice_id, "embed", lambda _a: np.array([nota, 0.0]))


def test_voz_desconhecida_avisa_uma_vez(monkeypatch):
    dono(monkeypatch, 0.05)
    app = App()
    ouvido = d.Ears(app)
    ouvido.mic_name = "Microfone de teste"
    for _ in range(2):
        with pytest.raises(Acabou):
            ouvido._loop(Mic(*CURTA), Modelo("Bruninha"), Modelo("Bruninha, acende a luz"))
    assert app.pedidos == [] and app.mouth.ditas == ["Não reconheci sua voz."]
    assert len(app.avisos) == 2 and "Grave-a neste microfone" in app.avisos[0]


def test_voz_desconhecida_na_continuacao_so_aparece(monkeypatch):
    dono(monkeypatch, 0.05)
    app = App()
    app.conversing, app.mouth.last_spoke = True, time.time() - 1
    ouvir(Mic(*CURTA), Modelo(), Modelo("e a do quarto"), app)
    assert app.pedidos == app.mouth.ditas == [] and app.avisos and not app.conversing


def test_voz_avaliada_no_pedido_inteiro(monkeypatch):
    dono(monkeypatch, 0.5)
    tamanhos = []
    real = voice_id.is_owner
    monkeypatch.setattr(voice_id, "is_owner", lambda a, m="": tamanhos.append(len(a) / d.SR) or real(a, m))
    app = ouvir(Mic(*LONGA), Modelo("Bruninha acende"), Modelo("Bruninha, acende", "Bruninha, acende a luz da sala"))
    assert app.pedidos == ["acende a luz da sala"] and len(tamanhos) == 1 and tamanhos[0] > 4


@pytest.mark.parametrize("opcao, com_perfil, liga", [("", True, True), ("", False, False), ("0", True, False), ("1", True, True)])
def test_so_a_minha_voz(monkeypatch, opcao, com_perfil, liga):
    if com_perfil:
        dono(monkeypatch, 0.05)
    monkeypatch.setenv("ASSISTANT_ONLY_MY_VOICE", opcao)
    assert voice_id.active() is liga
    assert voice_id.is_owner(np.full(d.SR * 2, 0.3, np.float32)) is not liga


def test_cada_microfone_tem_a_sua_gravacao(monkeypatch):
    dono(monkeypatch, 0.5)
    assert not voice_id.learned_here("Mesa") and voice_id._owner("Mesa") is not None  # não abre a guarda
    voice_id.enroll([np.zeros(10)], "Mesa")
    assert voice_id.learned_here("Mesa") and len(voice_id._prints()) == 2
    assert voice_id.forget() and not voice_id._prints() and voice_id._owner("Mesa") is None


def test_cadastro_pelo_microfone_que_escuta(monkeypatch):
    dono(monkeypatch, 0.9, "outro")
    monkeypatch.setattr(voice_id, "ensure_model", lambda: True)
    app = App()
    ouvido = d.Ears(app)
    ouvido.mic_name = "Mesa"
    ouvido._teach(Mic(*[(True, 2), (False, 1.28)] * 3), 300.0)
    assert voice_id.learned_here("Mesa") and app.avisos[-1] == "Pronto, gravei a sua voz."
    assert not any("Bruninha" in a or "Ultron" in a for a in app.avisos)
    ouvido.mic_name = "Porta"
    ouvido._teach(Mic((False, 60)), 300.0)
    assert not voice_id.learned_here("Porta") and "não foi gravada" in app.avisos[-1]


def test_trocar_a_gravacao_exige_o_dono(monkeypatch):
    dono(monkeypatch, 0.05)
    monkeypatch.setattr(voice_id, "is_owner", lambda *_a: True)  # frase curta demais para julgar
    ouvido = d.Ears(App())
    ouvido._deliver("aprende a minha voz", np.full(d.SR * 2, 0.3, np.float32))
    assert not ouvido.teach.is_set()
    dono(monkeypatch, 0.9)
    voice_id._load.cache_clear()
    ouvido._deliver("aprende a minha voz", np.full(d.SR * 2, 0.3, np.float32))
    assert ouvido.teach.is_set()


# -- orbe ----------------------------------------------------------------------------


def test_orbe_so_em_conversa():
    ver = lambda *a: d.orb_view(*a, True, 0.0)  # noqa: E731
    assert ver("idle", "", False) == ver("paused", "", False) == ver("error", "", False) == ("hide", "")
    assert ver("follow", "", False) == ver("hearing", "", False) == ("hearing", "")
    assert ver("paused", "speaking", False) == ("speaking", "")
    assert ver("speaking", "", True) == ("hide", "")  # a janela dela está na frente


def test_orbe_iniciando_e_falha(monkeypatch):
    monkeypatch.setitem(d.BOOT, "step", "ligando o servidor")
    assert d.orb_view("starting", "", False, False, 5) == ("boot", "Iniciando\nligando o servidor")
    assert d.orb_view("starting", "", True, False, 5) == ("hide", "")  # a janela já tem a abertura dela
    assert "demorando" in d.orb_view("starting", "", False, False, 999)[1]
    assert d.orb_view("starting", "", False, False, 5, "Sem microfone.", 3) == ("thinking", "Sem microfone.")
    assert d.orb_view("starting", "", False, False, 5, "Sem microfone.", 99) == ("hide", "")
    monkeypatch.setenv("HOME_ASSISTANT_LANGUAGE", "en")
    assert d.orb_view("starting", "", False, False, 5)[1].startswith("Starting")


def test_lugar_e_tamanho_do_orbe():
    hp, hd = (0, 0, 2736, 1824), (0, 0, 1920, 1080)
    assert d.orb_place(hp, 2, "centro", True) == (760, 988, 432)  # no meio dos aneis do papel
    assert d.orb_place(hd, 1, "centro", False) == (280, 820, 400)
    assert d.orb_place(hd, 1, "papel", False)[1:] == (820, 341)
    assert d.orb_place(hd, 1, "direita", False) == d.orb_place(hd, 1, "canto", False) == (280, 1640, 744)
    assert d.orb_place((-1920, 100, 1920, 1080), 1, "esquerda", False) == (280, -1920, 844)
    assert d.orb_place(hd, 1, "centro", False, 50)[0] == 140 and d.orb_place(hd, 1, "centro", False, 9999)[0] == 840


def test_varios_monitores():
    telas = [((0, 0, 1920, 1080), 1.0), ((1920, 0, 2560, 1440), 1.25)]
    assert d.pick_monitor(telas, "", (3000, 5)) == telas[0]
    assert d.pick_monitor(telas, "mouse", (3000, 5)) == telas[1] == d.pick_monitor(telas, "2", (0, 0))
    assert d.pick_monitor(telas, "7", (0, 0)) == d.pick_monitor(telas, "x", (0, 0)) == telas[0]


def test_processo_do_orbe_recebe_so_o_que_muda(monkeypatch, tmp_path):
    import io
    import json

    abertos = []

    def abrir(cmd, **kw):
        abertos.append(NS(cmd=cmd, kw=kw, stdin=io.BytesIO(), poll=lambda: None))
        return abertos[-1]

    monkeypatch.setattr(d, "HOME_DIR", tmp_path)
    monkeypatch.setattr(d.subprocess, "Popen", abrir)
    orbe = d.Orbe()
    orbe.tell(state="hide")
    assert abertos == []  # nada a mostrar: nem abre
    for _ in range(3):
        orbe.tell(state="hearing", text="", x=1, y=2, size=280, color="#ff0000")
    orbe.tell(state="hide")
    linhas = [json.loads(x) for x in abertos[0].stdin.getvalue().splitlines()]
    assert linhas == [{"state": "hearing", "text": "", "x": 1, "y": 2, "size": 280, "color": "#ff0000"}, {"state": "hide"}]
    assert len(abertos) == 1 and abertos[0].cmd[1:] == ["-m", "ultron.orbe"] and abertos[0].kw["creationflags"] == d.NOWIN


def test_estado_pelo_titulo(monkeypatch):
    monkeypatch.setenv("ASSISTANT_PRODUCT_NAME", "LiaAI")
    assert [d.title_state(f"LiaAI · {e}") for e in ("ouvindo", "pensando", "falando", "x")] == ["hearing", "thinking", "speaking", ""]
    assert d.title_state("LiaAI") == d.title_state("Outro site · falando") == ""
    assert d._is_hud_title("LiaAI · falando") and not d._is_hud_title("LiaAI - Google Chrome")


@pytest.mark.skipif(sys.platform != "win32", reason="a bandeja usa o ctypes.windll")
def test_tela_de_ponta_a_ponta_com_janela_de_mentira(monkeypatch):
    from unittest.mock import MagicMock

    windll = MagicMock()
    windll.user32.GetDpiForSystem.return_value = 96
    windll.user32.GetWindowLongW.return_value = 0
    windll.user32.GetSystemMetrics.return_value = 1920
    monkeypatch.setattr(d.ctypes, "windll", windll)
    monkeypatch.setitem(d.sys.modules, "tkinter", MagicMock())
    monkeypatch.setattr(d, "monitors", lambda: [((0, 0, 1920, 1080), 1.0)])
    monkeypatch.setattr(d, "_hud_window", lambda: 0)
    pedidos = []
    monkeypatch.setattr(d.Orbe, "tell", lambda self, **k: pedidos.append(k))
    app = NS(done=False, ready=False, state="starting", started=time.time(), failed_at=0.0, note=("", 0.0),
             pilot="", pilot_info={}, orb_on=lambda: True, refresh=lambda: None)
    w = d.Widget(app)
    assert pedidos[0]["state"] == "boot" and pedidos[0]["size"] == 280 and pedidos[0]["color"] == "#2f9bff"
    app.ready = True
    for estado, visto in (("idle", "hide"), ("hearing", "hearing"), ("follow", "hearing"), ("idle", "hide")):
        app.state = estado
        w._draw(time.time())
        assert pedidos[-1]["state"] == visto
    app.note = ("Não reconheci sua voz.", time.time() + 5)
    w._draw(time.time())
    assert pedidos[-1]["text"] == "Não reconheci sua voz."
    monkeypatch.setenv("ASSISTANT_COLOR", "#ff0000")
    w._draw(time.time() + 2)
    assert pedidos[-1]["color"] == "#ff0000"
    app.orb_on = lambda: False
    w._draw(time.time())
    assert pedidos[-1] == {"state": "hide"}


def test_orbe_desligado_vira_notificacao(monkeypatch):
    avisos = []
    app = NS(s={}, icon=NS(notify=lambda t, titulo: avisos.append((t, titulo))))
    app.orb_on = lambda: d.UltronApp.orb_on(app)
    d.UltronApp.notice(app, "Oi", 1)
    monkeypatch.setenv("ASSISTANT_ORB", "0")
    d.UltronApp.notice(app, "Oi", 1)
    assert avisos == [("Oi", "BruninhaAI")]


def test_nome_e_cor_mudam_sem_reiniciar(monkeypatch, isolado):
    menus = []
    app = d.UltronApp.__new__(d.UltronApp)
    app.look, app.state, app._image = (), "idle", lambda rgb: rgb
    app.icon = NS(update_menu=lambda: menus.append(1))
    app.refresh()
    assert app.icon.icon == (0x2F, 0x9B, 0xFF) and app.icon.title == 'BruninhaAI: diga "Bruninha"'
    (isolado / "cloud-keys.env").write_text(
        "ASSISTANT_NAME=Lia\nASSISTANT_PRODUCT_NAME=LiaAI\nASSISTANT_COLOR=#ff0000\n", encoding="utf-8")
    app.refresh()
    app.refresh()
    assert app.icon.icon == (255, 0, 0) and app.icon.title == 'LiaAI: diga "Lia"' and len(menus) == 2


def test_nada_visivel_com_o_nome_do_projeto_base():
    codigo = Path(d.__file__).read_text(encoding="utf-8")
    assert not re.findall(r'(?:notice|notify|boot_failed|\.say|Item)\(\s*f?"[^"]*(?:Ultron|senhor)', codigo)
    app = d.UltronApp.__new__(d.UltronApp)
    assert not any("Ultron" in dica for dica in app.TIPS.values())
    assert "Ultron" not in d.Brain.SYSTEM and "sir" not in re.findall(r"\w+", d.Brain.SYSTEM)


# -- início --------------------------------------------------------------------------


def test_saudacao_so_quando_ouve(monkeypatch):
    app = d.UltronApp.__new__(d.UltronApp)
    app.done, app.ready, app.started, app.icon, app.mouth = False, False, time.time(), None, Boca()
    app.state, app.failed_at, app.mic_off, app.s = "", 0.0, False, dict(d._DEFAULTS)
    subiu = iter([False, True])
    monkeypatch.setattr(d, "ensure_services", lambda: next(subiu))
    monkeypatch.setattr(d, "retry_wait", lambda _n: 0)
    app._events = lambda: None

    def ouvido():
        assert app.mouth.ditas == ["Não consegui ligar o servidor. Continuo tentando."]
        app.ready = True

    app.ears = NS(run=ouvido)
    app._boot()
    assert len(app.mouth.ditas) == 2 and "Bruninha" in app.mouth.ditas[1] and d.BOOT["error"] == ""


# -- tela ----------------------------------------------------------------------------


@pytest.fixture
def tela(monkeypatch):
    monkeypatch.setenv("ASSISTANT_SCREEN_WAKE", "1")
    t = d.ScreenWake()
    t.feito, t.toque, t.display = [], 7, NS(on=False)
    t._last_input = lambda: t.toque
    t._keep_on = lambda: None
    t._on = lambda: t.feito.append("acende") or setattr(t.display, "on", True)
    t._off = lambda: t.feito.append("apaga")
    return t


def conversa(t, fim=30, toca=None):
    for i in range(int(fim * 10)):
        agora = i / 10
        if toca == agora:
            t.toque += 1
        t.update(1 <= agora < 5, agora)
    return t.feito


def test_tela_acende_e_apaga(tela):
    assert conversa(tela, 19) == ["acende"]
    tela.feito.clear()


def test_tela_apaga_depois_do_prazo(tela, monkeypatch):
    assert conversa(tela, 21) == ["acende", "apaga"]
    monkeypatch.setenv("ASSISTANT_SCREEN_OFF_S", "60")


def test_tela_tocada_ou_ja_acesa_fica_como_esta(tela):
    assert conversa(tela, toca=8.0) == ["acende"]
    tela.feito.clear()
    tela.display.on = True
    assert conversa(tela) == []


def test_tela_desligada_por_padrao(tela, monkeypatch):
    monkeypatch.delenv("ASSISTANT_SCREEN_WAKE")
    assert conversa(tela) == []


# -- janela --------------------------------------------------------------------------


def test_uma_janela_so_no_navegador_instalado(monkeypatch, tmp_path):
    abertas = []
    for raiz in ("ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA"):
        monkeypatch.setenv(raiz, str(tmp_path / raiz))
    assert d._browser() is None
    edge = tmp_path / "ProgramFiles(x86)/Microsoft/Edge/Application/msedge.exe"
    chrome = tmp_path / "LOCALAPPDATA/Google/Chrome/Application/chrome.exe"
    for exe in (edge, chrome):
        exe.parent.mkdir(parents=True)
        exe.write_bytes(b"")
        assert d._browser() == exe
    monkeypatch.setattr(d, "_is_hud", lambda porta: porta == 5174)
    monkeypatch.setattr(d, "_hud_window", lambda: len(abertas))
    monkeypatch.setattr(d.subprocess, "Popen", lambda cmd, **kw: abertas.append((cmd, kw)))
    maximizadas = []
    monkeypatch.setattr(d, "_maximize", lambda hwnd: maximizadas.append(hwnd) or True)
    d._launch_hud()
    d._launch_hud()
    assert len(abertas) == 1 and maximizadas == [1]
    cmd, kw = abertas[0]
    assert cmd[1] == "--app=http://localhost:5174/ultron?app=1" and kw["creationflags"] == d.NOWIN
    assert f"--user-data-dir={d.HOME_DIR / 'janela'}" in cmd


@pytest.mark.skipif(sys.platform != "win32", reason="a bandeja usa o ctypes.windll")
def test_insiste_ate_a_janela_ficar_maximizada(monkeypatch):
    """O Chrome devolve o tamanho antigo um instante depois de mostrar a janela."""
    from unittest.mock import MagicMock

    user32 = MagicMock()
    user32.IsZoomed.side_effect = [0, 1, 0, 1, 1, 1]
    monkeypatch.setattr(d.ctypes, "windll", NS(user32=user32))
    monkeypatch.setattr(d.time, "sleep", lambda s: None)
    assert d._maximize(7) and user32.ShowWindow.call_count == 2
    user32.IsZoomed.side_effect = None
    user32.IsZoomed.return_value = 0
    assert not d._maximize(7)


@pytest.mark.skipif(sys.platform != "win32", reason="a bandeja usa o ctypes.windll")
@pytest.mark.parametrize("minimizada", [0, 1])
def test_trazer_para_a_frente_nao_encolhe(monkeypatch, minimizada):
    from unittest.mock import MagicMock

    user32 = MagicMock()
    user32.IsIconic.return_value = minimizada
    monkeypatch.setattr(d.ctypes, "windll", NS(user32=user32))
    monkeypatch.setattr(d, "_hud_window", lambda: 7)
    d.open_hud()
    assert user32.ShowWindow.call_count == minimizada and user32.SetForegroundWindow.called
    feitas = []
    monkeypatch.setattr(d, "_maximize", feitas.append)
    d.open_hud(starting=True)
    for t in d.threading.enumerate():
        if t is not d.threading.current_thread() and getattr(t, "_target", None) == feitas.append:
            t.join(2)
    assert feitas == [7]
    monkeypatch.setenv("ASSISTANT_WINDOW_MAX", "0")
    d.open_hud(starting=True)
    assert feitas == [7]


def test_cor_padrao_da_marca():
    assert brand.color() == "#2f9bff"


def test_conta_a_tela_o_que_ouviu_uma_vez_so(monkeypatch):
    idas = []
    monkeypatch.setattr(d.httpx, "post", lambda url, **k: idas.append((url.rsplit("/", 1)[1], k["json"])))
    monkeypatch.setattr(d.threading, "Thread", lambda target, daemon: NS(start=target))
    d.OUVIDO["texto"] = " O que é isso? "
    d.show_heard()
    d.show_heard()
    assert idas == [("ouvido", {"texto": "O que é isso?", "nome": False})]
