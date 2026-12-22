"""Trava de teste: abrir conexão, resolver nome ou iniciar programa falha e fica anotado.

A anotação existe porque o código testado engole exceções: quem confere é o teste.
"""

import os
import socket
import subprocess
import sys
import threading

TENTATIVAS: list[str] = []
_dentro = threading.local()


def _barrar(oque):
    def falso(*args, **kwargs):
        TENTATIVAS.append(f"{oque} {args[1:] if oque == 'connect' else args[:1]}")
        raise AssertionError(f"teste tentou usar {oque}")

    return falso


def instalar(define=setattr):
    """`define` é o monkeypatch.setattr no pytest (desfaz sozinho depois)."""
    conectar, par = socket.socket.connect, socket.socketpair

    def connect(self, *args):
        # o asyncio do Windows abre um par de sockets consigo mesmo: não é rede
        if getattr(_dentro, "par", False):
            return conectar(self, *args)
        return _barrar("connect")(self, *args)

    def socketpair(*args, **kwargs):
        _dentro.par = True
        try:
            return par(*args, **kwargs)
        finally:
            _dentro.par = False

    define(socket.socket, "connect", connect)
    define(socket.socket, "connect_ex", connect)
    define(socket.socket, "sendto", _barrar("sendto"))
    define(socket, "socketpair", socketpair)
    define(socket, "create_connection", _barrar("create_connection"))
    define(socket, "getaddrinfo", _barrar("getaddrinfo"))
    define(subprocess, "Popen", _barrar("Popen"))
    define(os, "system", _barrar("os.system"))
    if sys.platform == "win32":
        define(os, "startfile", _barrar("os.startfile"))
