"""Nome usado e nunca definido so quebra quando a linha roda: aqui quebra antes."""

import builtins
import dis
import types
from pathlib import Path

import pytest

SRC = Path(__file__).resolve().parents[2] / "src" / "ultron"
EXTRAS = {"__file__", "__path__", "__annotations__", "__builtins__", "__conditional_annotations__"} | set(dir(builtins))


def _codigos(code: types.CodeType):
    yield code
    for c in code.co_consts:
        if isinstance(c, types.CodeType):
            yield from _codigos(c)


def nomes_soltos(fonte: str, arquivo: str) -> set[str]:
    modulo = compile(fonte, arquivo, "exec")
    todos = list(_codigos(modulo))
    definidos = {
        i.argval for c in todos for i in dis.get_instructions(c)
        if i.opname == "STORE_GLOBAL" or (c is modulo and i.opname == "STORE_NAME")
    }  # fmt: skip
    if any(i.opname in ("IMPORT_STAR", "CALL_INTRINSIC_1") and "STAR" in str(i.argrepr or i.opname)
           for i in dis.get_instructions(modulo)):  # fmt: skip
        return set()
    usados = {i.argval for c in todos if c is not modulo for i in dis.get_instructions(c) if i.opname == "LOAD_GLOBAL"}
    return usados - definidos - EXTRAS


def test_acha_o_nome_que_falta():
    assert nomes_soltos("def f():\n    return phone_link.x\n", "x.py") == {"phone_link"}


@pytest.mark.parametrize("pasta", sorted(p.name for p in SRC.iterdir() if p.is_dir() and p.name != "__pycache__") + ["."])
def test_nenhum_nome_solto(pasta):
    arquivos = SRC.glob("*.py") if pasta == "." else (SRC / pasta).rglob("*.py")
    soltos = {str(a.relative_to(SRC)): n for a in arquivos if (n := nomes_soltos(a.read_text(encoding="utf-8-sig"), str(a)))}
    assert soltos == {}
