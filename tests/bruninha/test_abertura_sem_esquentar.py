"""Starting the server must not pile up tries: that once kept a small PC hot for hours."""

from __future__ import annotations

from types import SimpleNamespace as NS

import pytest

d = pytest.importorskip("ultron.ultron_desktop")


@pytest.fixture
def abertura(tmp_path, monkeypatch):
    feitos = []

    def abrir(cmd, **_kw):
        feitos.append(cmd)
        return NS(poll=lambda: abrir.codigo, returncode=abrir.codigo)

    abrir.codigo = None
    abrir.feitos = feitos
    monkeypatch.setattr(d, "HOME_DIR", tmp_path)
    monkeypatch.setattr(d, "_CHILDREN", [])
    monkeypatch.setattr(d, "_SERVER", None)
    monkeypatch.setattr(d, "_uses_local_omniroute", lambda: False)
    monkeypatch.setattr(d, "_api_port", lambda: 8123)
    monkeypatch.setattr(d, "_pick_port", lambda *_a: 5273)
    monkeypatch.setattr(d, "_is_hud", lambda _p: True)
    monkeypatch.setattr(d, "_port_open", lambda _p: False)
    monkeypatch.setattr(d.subprocess, "Popen", abrir)
    abrir.sonos = []
    monkeypatch.setattr(d, "time", NS(sleep=abrir.sonos.append, time=lambda: 0.0))
    return abrir


def test_servidor_ainda_carregando_nao_ganha_um_segundo(abertura):
    assert not d.ensure_services()
    assert not d.ensure_services()
    assert len(abertura.feitos) == 1


def test_servidor_que_fechou_e_visto_na_hora_e_aberto_de_novo(abertura):
    abertura.codigo = 1
    assert not d.ensure_services()
    assert abertura.sonos == []
    assert not d.ensure_services()
    assert len(abertura.feitos) == 2


def test_espera_cresce_entre_as_tentativas():
    assert [d.retry_wait(n) for n in (1, 2, 3, 9, 200)] == [15, 30, 60, 300, 300]


def test_log_grande_vira_old(tmp_path, monkeypatch):
    monkeypatch.setattr(d, "HOME_DIR", tmp_path)
    monkeypatch.setattr(d, "SERVICES_LOG_MAX", 10)
    log = tmp_path / "desktop-services.log"
    log.write_bytes(b"x" * 11)
    with d._services_log() as novo:
        novo.write(b"y")
    assert log.read_bytes() == b"y"
    assert (tmp_path / "desktop-services.old.log").stat().st_size == 11
