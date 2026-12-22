"""The desktop launcher starts OmniRoute only when Ultron is configured to use it."""

from __future__ import annotations

import os
from types import SimpleNamespace

import pytest

ultron_desktop = pytest.importorskip("ultron.ultron_desktop")


@pytest.mark.parametrize(
    ("url", "expected"),
    [
        (None, True),
        ("http://127.0.0.1:20128", True),
        ("http://localhost:20128/", True),
        ("http://127.0.0.1:4000", False),
        ("http://router.example:20128", False),
        ("https://api.example.com/201280", False),
    ],
)
def test_uses_local_omniroute(monkeypatch, url, expected):
    if url is None:
        monkeypatch.delenv("OMNIROUTE_URL", raising=False)
    else:
        monkeypatch.setenv("OMNIROUTE_URL", url)
    assert ultron_desktop._uses_local_omniroute() is expected


@pytest.mark.parametrize(
    ("listeners", "url", "kept"),
    [
        ([("node.exe", r"node C:\npm\node_modules\omniroute\server.js")], None, True),
        ([("node.exe", r"node C:\other\server.js")], None, False),
        ([("omniroute.exe", "omniroute.exe")], None, False),
        ([("node.exe", "node omniroute"), ("evil.exe", "evil")], None, False),
        ([(None, None)], None, False),  # another user's process: access denied
        ([], None, False),
        ([("evil.exe", "evil")], "http://127.0.0.1:20128", True),  # owner vouches
    ],
)
def test_key_is_withheld_from_a_stranger_on_the_port(monkeypatch, listeners, url, kept):
    psutil = pytest.importorskip("psutil")

    class Proc:
        def __init__(self, pid):
            self.exe, self.cmd = listeners[pid - 1]
            if self.exe is None:
                raise psutil.AccessDenied(pid)

        def name(self):
            return self.exe

        def cmdline(self):
            return self.cmd.split()

    conns = [
        SimpleNamespace(status="LISTEN", laddr=SimpleNamespace(port=20128), pid=i + 1)
        for i in range(len(listeners))
    ]
    monkeypatch.setattr(psutil, "net_connections", lambda kind: conns, raising=False)
    monkeypatch.setattr(psutil, "Process", Proc, raising=False)
    monkeypatch.setattr(ultron_desktop, "_port_open", lambda port: True)
    monkeypatch.delenv("ULTRON_PROVIDER", raising=False)
    monkeypatch.delenv("OMNIROUTE_URL", raising=False)
    monkeypatch.setenv("OMNIROUTE_API_KEY", "test-value")
    if url:
        monkeypatch.setenv("OMNIROUTE_URL", url)
    ultron_desktop._guard_omniroute_key()
    assert ("OMNIROUTE_API_KEY" in os.environ) is kept
