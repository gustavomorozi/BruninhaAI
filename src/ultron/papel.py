"""Papel de parede do Windows na cor da assistente.

Desligado por padrao: so age com ASSISTANT_WALLPAPER=1 (ambiente ou cloud-keys.env). As
imagens ficam em ASSISTANT_WALLPAPER_DIR ou, sem ela, em <pasta de configuracao>/papel.

    aplicar_papel("#ff5fb0")   # True se o papel foi trocado
    restaurar_papel()          # volta ao que havia antes da primeira troca

As duas nunca levantam excecao. A primeira vez de cada cor leva cerca de um segundo
(gera a imagem): num servidor async, chame com ``asyncio.to_thread``.
"""

from __future__ import annotations

import hashlib
import json
import logging
import os
import re
import shutil
import sys
import threading
from pathlib import Path

from ultron.server import brand

log = logging.getLogger(__name__)

_MAX_CACHE = 16

_DESKTOP = r"Control Panel\Desktop"
_DESTAQUE = r"Software\Microsoft\Windows\CurrentVersion\DesktopSpotlight\Settings"
_trava = threading.Lock()


def ligado() -> bool:
    return brand.setting("ASSISTANT_WALLPAPER").lower() in {"1", "true", "on", "sim"}


def pasta() -> Path:
    from ultron.core.paths import get_config_dir

    escolhida = brand.setting("ASSISTANT_WALLPAPER_DIR")
    if escolhida:
        return Path(os.path.expandvars(escolhida)).expanduser()
    return Path(get_config_dir()) / "papel"


def gerar(cor: str, tamanho: tuple[int, int], destino: Path) -> Path:
    """A imagem na *cor* e no *tamanho* pedidos; reaproveita a que existir.

    O desenho vem de ``reactor.papel(cor, largura, altura)``, o modulo da animacao.
    """
    if not re.fullmatch(r"#[0-9a-fA-F]{6}", cor or ""):
        raise ValueError("a cor precisa ser #rrggbb")
    from ultron import reactor

    cor = cor.lower()
    larg, alt = tamanho
    # Desenho novo, nome novo: uma imagem da arte antiga nunca e reaproveitada.
    arte = hashlib.sha256(Path(reactor.__file__).read_bytes()).hexdigest()[:8]
    arquivo = destino / f"papel-{cor[1:]}-{larg}x{alt}-{arte}.jpg"
    if arquivo.is_file():
        os.utime(arquivo)
        return arquivo
    imagem = reactor.papel(cor, larg, alt).convert("RGB")
    if imagem.size != (larg, alt):
        raise ValueError("a arte veio em outro tamanho")
    destino.mkdir(parents=True, exist_ok=True)
    parcial = arquivo.with_suffix(".tmp")
    imagem.save(parcial, "JPEG", quality=95, subsampling=0)
    parcial.replace(arquivo)
    return arquivo


def aplicar_papel(cor: str) -> bool:
    """Troca o papel para a *cor* ("#rrggbb"). False se desligado ou se falhar."""
    if not ligado():
        return False
    try:
        with _trava:
            if not _tem_tela():
                return False
            onde = pasta()
            arquivo = gerar(cor, _tamanho_da_tela(), onde)
            _guardar_anterior(onde)
            # Os Destaques do Windows trocariam a imagem no dia seguinte.
            if _ler(_DESTAQUE, "EnabledState"):
                _gravar(_DESTAQUE, "EnabledState", 0)
            _gravar(_DESKTOP, "WallpaperStyle", "10")  # Preencher
            _gravar(_DESKTOP, "TileWallpaper", "0")
            ok = _definir(str(arquivo))
            _limpar(onde, arquivo)
            return ok
    except Exception as erro:  # enfeite: nunca derruba quem chamou
        log.warning("papel de parede nao trocado: %s", erro)
        return False


def restaurar_papel() -> bool:
    """Volta ao papel de antes da primeira troca, mesmo com a opcao desligada."""
    try:
        with _trava:
            onde = pasta()
            registro = onde / "anterior.json"
            if not registro.is_file() or not _tem_tela():
                return False
            antes = json.loads(registro.read_text(encoding="utf-8-sig"))
            imagem = antes.get("imagem") or ""
            if imagem and not Path(imagem).is_file():
                imagem = str(onde / "anterior.jpg")
            _gravar(_DESKTOP, "WallpaperStyle", str(antes.get("estilo") or "10"))
            _gravar(_DESKTOP, "TileWallpaper", str(antes.get("lado_a_lado") or "0"))
            if not _definir(imagem):
                return False
            if antes.get("destaque") is not None:
                _gravar(_DESTAQUE, "EnabledState", int(antes["destaque"]))
            # A proxima troca guarda de novo o que estiver la.
            registro.unlink()
            return True
    except Exception as erro:
        log.warning("papel de parede nao restaurado: %s", erro)
        return False


def _guardar_anterior(onde: Path) -> None:
    registro = onde / "anterior.json"
    if registro.exists():
        return
    imagem = str(_ler(_DESKTOP, "WallPaper") or "")
    if imagem and Path(imagem).parent == onde:
        return  # ja e um dos nossos
    # O Windows guarda uma copia do que esta na tela; o original pode sumir.
    temas = Path(os.environ.get("APPDATA", "")) / "Microsoft/Windows/Themes"
    copia = temas / "TranscodedWallpaper"
    origem = Path(imagem) if imagem and Path(imagem).is_file() else copia
    if imagem and origem.is_file():
        shutil.copyfile(origem, onde / "anterior.jpg")
    dados = {
        "imagem": imagem,
        "estilo": _ler(_DESKTOP, "WallpaperStyle"),
        "lado_a_lado": _ler(_DESKTOP, "TileWallpaper"),
        "destaque": _ler(_DESTAQUE, "EnabledState"),
    }
    registro.write_text(
        json.dumps(dados, ensure_ascii=False, indent=1), encoding="utf-8"
    )


def _limpar(onde: Path, atual: Path) -> None:
    """Cor livre gera um arquivo por tom: ficam so os usados por ultimo."""
    feitos = sorted(
        onde.glob("papel-*.jpg"), key=lambda p: p.stat().st_mtime, reverse=True
    )
    for velho in feitos[_MAX_CACHE:]:
        if velho != atual:
            velho.unlink(missing_ok=True)


# --- Windows (o que os testes simulam) ---


def _tem_tela() -> bool:
    """Windows, e numa sessao com area de trabalho (servico roda na sessao 0)."""
    if sys.platform != "win32":
        return False
    import ctypes

    sessao = ctypes.c_ulong()
    ok = ctypes.windll.kernel32.ProcessIdToSessionId(os.getpid(), ctypes.byref(sessao))
    return bool(ok) and sessao.value != 0


def _tamanho_da_tela() -> tuple[int, int]:
    """Pixels reais da tela principal, sem o desconto da escala do Windows."""
    import ctypes

    user, gdi = ctypes.WinDLL("user32"), ctypes.WinDLL("gdi32")
    user.GetDC.restype = ctypes.c_void_p
    user.GetDC.argtypes = [ctypes.c_void_p]
    user.ReleaseDC.argtypes = [ctypes.c_void_p, ctypes.c_void_p]
    gdi.GetDeviceCaps.argtypes = [ctypes.c_void_p, ctypes.c_int]
    dc = user.GetDC(None)  # 118 e 117: DESKTOPHORZRES e DESKTOPVERTRES
    try:
        larg, alt = gdi.GetDeviceCaps(dc, 118), gdi.GetDeviceCaps(dc, 117)
    finally:
        user.ReleaseDC(None, dc)
    if larg <= 0 or alt <= 0:
        raise OSError("tamanho da tela desconhecido")
    return larg, alt


def _definir(imagem: str) -> bool:
    import ctypes

    # SPI_SETDESKWALLPAPER; 3 = grava no perfil e avisa as janelas
    return bool(
        ctypes.windll.user32.SystemParametersInfoW(20, 0, ctypes.c_wchar_p(imagem), 3)
    )


def _ler(chave: str, nome: str):
    import winreg

    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, chave) as k:
            return winreg.QueryValueEx(k, nome)[0]
    except OSError:
        return None


def _gravar(chave: str, nome: str, valor: str | int) -> None:
    import winreg

    tipo = winreg.REG_DWORD if isinstance(valor, int) else winreg.REG_SZ
    with winreg.CreateKey(winreg.HKEY_CURRENT_USER, chave) as k:
        winreg.SetValueEx(k, nome, 0, tipo, valor)
