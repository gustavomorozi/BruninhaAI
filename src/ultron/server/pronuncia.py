"""Pronúncia: como se escreve x como se fala.

Muda só o texto que vai para a voz. A tela, o histórico, o que a pessoa falou e os comandos da
casa ficam com a escrita certa. A mesma regra está em frontend/src/lib/pronuncia.ts; os casos de
tests/bruninha/pronuncia_casos.json valem para as duas.
"""

from __future__ import annotations

import json
import logging
import os
import re
import unicodedata
from pathlib import Path
from typing import Any

logger = logging.getLogger(__name__)

MAX_ITENS = 200
MAX_ESCRITA = 60
MAX_FALA = 120

# Ouvidos na voz padrao: ela ja acerta Wi-Fi, YouTube, LED e Bluetooth; "Mbps" ela le "megabaites".
# "IA" nao entra: sem diferenca de maiuscula, mudaria o "ia" de "eu ia sair".
PADRAO = [
    {"escrita": "Mbps", "fala": "megabits por segundo", "ativa": True},
    {"escrita": "Wi-Fi", "fala": "uai fai", "ativa": False},
]

_cache: dict[str, Any] = {"marca": None, "lista": PADRAO, "regra": None}


def _arquivo() -> Path:
    from ultron.core.paths import get_config_dir

    return Path(get_config_dir()) / "pronuncia.json"


def _dobra(texto: str) -> tuple[str, list[int]]:
    """O texto sem acento e em minúscula, e de onde veio cada letra."""
    letras: list[str] = []
    onde: list[int] = []
    for i, c in enumerate(texto):
        for d in unicodedata.normalize("NFD", c):
            if not unicodedata.category(d).startswith("M"):
                baixa = d.lower()
                letras.append(baixa)
                onde += [i] * len(baixa)
    return "".join(letras), [*onde, len(texto)]


def _limpa(valor: Any) -> str:
    texto = valor if isinstance(valor, str) else ""
    return " ".join("".join(c if c.isprintable() else " " for c in texto).split())


def _item(bruto: Any) -> dict[str, Any]:
    """Uma linha pronta, ou ValueError com o motivo."""
    if not isinstance(bruto, dict):
        raise ValueError("linha inválida.")
    escrita, fala = _limpa(bruto.get("escrita")), _limpa(bruto.get("fala"))
    if not _dobra(escrita)[0]:
        raise ValueError("falta como se escreve.")
    if len(escrita) > MAX_ESCRITA:
        raise ValueError(f"como se escreve passa de {MAX_ESCRITA} letras.")
    if not any(c.isalnum() for c in fala):  # só pontos deixaria a voz muda
        raise ValueError("falta como se fala.")
    if len(fala) > MAX_FALA:
        raise ValueError(f"como se fala passa de {MAX_FALA} letras.")
    return {"escrita": escrita, "fala": fala, "ativa": bruto.get("ativa", True) is not False}


def _regra(lista: list[dict[str, Any]]) -> tuple[re.Pattern[str], dict[str, str]] | None:
    falas = {_dobra(x["escrita"])[0]: x["fala"] for x in lista if x["ativa"]}
    if not falas:
        return None

    def padrao(escrita: str) -> str:
        meio = r"\s+".join(map(re.escape, escrita.split()))
        return (r"(?<!\w)" if re.match(r"\w", escrita) else "") + meio + (r"(?!\w)" if re.search(r"\w$", escrita) else "")

    return re.compile("|".join(padrao(e) for e in sorted(falas, key=len, reverse=True))), falas


def _carrega() -> None:
    """Relê só quando o arquivo muda. Linha estragada fica de fora; arquivo estragado vale o padrão."""
    arquivo = _arquivo()
    try:
        st = arquivo.stat()
        marca: Any = (str(arquivo), st.st_mtime_ns, st.st_size)
    except OSError:
        marca = (str(arquivo),)
    if marca == _cache["marca"]:
        return
    lista = [dict(x) for x in PADRAO]
    if len(marca) > 1:
        try:
            bruto = json.loads(arquivo.read_text(encoding="utf-8"))
            if not isinstance(bruto, list):
                raise ValueError("não é uma lista")
            lista, vistas = [], set()
            for linha in bruto[:MAX_ITENS]:
                try:
                    item = _item(linha)
                except ValueError:
                    continue
                if (chave := _dobra(item["escrita"])[0]) not in vistas:
                    vistas.add(chave)
                    lista.append(item)
        except (OSError, ValueError) as exc:
            logger.warning("Lista de pronúncia ilegível (%s); usando a inicial", type(exc).__name__)
    _cache.update(marca=marca, lista=lista, regra=_regra(lista))


def ler() -> list[dict[str, Any]]:
    _carrega()
    return [dict(x) for x in _cache["lista"]]


def conferir(bruto: Any) -> list[dict[str, Any]]:
    """A lista pronta para gravar, ou ValueError dizendo qual linha está errada."""
    if not isinstance(bruto, list):
        raise ValueError("A lista de pronúncia é inválida.")
    if len(bruto) > MAX_ITENS:
        raise ValueError(f"A lista aceita até {MAX_ITENS} palavras.")
    lista: list[dict[str, Any]] = []
    vistas: set[str] = set()
    for n, linha in enumerate(bruto, 1):
        try:
            item = _item(linha)
        except ValueError as exc:
            raise ValueError(f"Linha {n}: {exc}") from None
        chave = _dobra(item["escrita"])[0]
        if chave in vistas:
            raise ValueError(f"Linha {n}: “{item['escrita']}” já está na lista.")
        vistas.add(chave)
        lista.append(item)
    return lista


def salvar(bruto: Any) -> list[dict[str, Any]]:
    lista = conferir(bruto)
    arquivo = _arquivo()
    arquivo.parent.mkdir(parents=True, exist_ok=True)
    tmp = arquivo.with_suffix(".tmp")
    tmp.write_text(json.dumps(lista, ensure_ascii=False, indent=1), encoding="utf-8")
    os.replace(tmp, arquivo)
    _cache["marca"] = None
    return ler()


def falada(texto: str) -> str:
    """O texto como a voz deve ler. Nunca falha: com qualquer problema, sai o texto original."""
    try:
        _carrega()
        if not _cache["regra"]:
            return texto
        regra, falas = _cache["regra"]
        dobrado, onde = _dobra(texto)
        partes: list[str] = []
        fim = 0
        for m in regra.finditer(dobrado):
            partes += [texto[fim : onde[m.start()]], falas[" ".join(m[0].split())]]
            fim = onde[m.end()]
        return "".join([*partes, texto[fim:]])
    except Exception as exc:  # noqa: BLE001 - a voz não pode ficar muda por causa da lista
        logger.warning("Pronúncia ignorada (%s)", type(exc).__name__)
        return texto
