"""A PID file left by a crash or a reboot must not block the next server."""

from __future__ import annotations

import os
import sys
import time
from types import SimpleNamespace

import psutil
import pytest

from ultron.cli import daemon_cmd

SERVER = ["C:/x/python.exe", "-m", "ultron.cli", "serve", "--port", "8000"]
OTHER = ["C:\\x\\ultron\\node\\node.exe", "C:\\x\\ultron\\omniroute.mjs", "serve", "--no-open"]
PLAIN = ["C:/x/notepad.exe"]


@pytest.fixture
def registered(tmp_path, monkeypatch):
    monkeypatch.setattr(daemon_cmd, "_PID_FILE", tmp_path / "server.pid")
    monkeypatch.setattr(daemon_cmd, "_STATE_FILE", tmp_path / "server.json")
    monkeypatch.setattr(daemon_cmd, "_pid_alive", lambda pid: True)
    monkeypatch.setattr(daemon_cmd, "sys", SimpleNamespace(platform="win32"))
    (tmp_path / "server.pid").write_text("4321")

    def program(argv, started_after_s):
        born = os.stat(tmp_path / "server.pid").st_mtime + started_after_s
        fake = SimpleNamespace(create_time=lambda: born, cmdline=lambda: argv)
        monkeypatch.setattr(psutil, "Process", lambda pid: fake)

    return program


@pytest.mark.parametrize("argv", [OTHER, PLAIN])
def test_a_program_that_took_the_number_does_not_block(registered, argv):
    registered(argv, 3600)
    daemon_cmd._write_pid(9876, "127.0.0.1", 8000)
    assert daemon_cmd._read_pid_file() == 9876


@pytest.mark.parametrize("started_after_s", [-5, 3600])
def test_the_real_server_still_blocks_a_second_one(registered, started_after_s):
    registered(SERVER, started_after_s)
    with pytest.raises(RuntimeError, match="already registered"):
        daemon_cmd._write_pid(9876, "127.0.0.1", 8000)


def test_a_program_we_cannot_inspect_counts_as_the_server(registered, monkeypatch):
    def refuse(pid):
        raise psutil.AccessDenied(pid)

    monkeypatch.setattr(psutil, "Process", refuse)
    assert daemon_cmd._registered_pid_alive(4321)


@pytest.mark.skipif(sys.platform == "linux", reason="Linux uses the boot id")
def test_with_a_real_process(tmp_path, monkeypatch):
    pid_file = tmp_path / "server.pid"
    monkeypatch.setattr(daemon_cmd, "_PID_FILE", pid_file)
    pid_file.write_text(str(os.getpid()))
    assert daemon_cmd._registered_pid_alive(os.getpid())
    old = time.time() - 86400 * 30
    os.utime(pid_file, (old, old))
    assert not daemon_cmd._registered_pid_alive(os.getpid())
