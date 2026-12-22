"""O nome do programa acompanha o da assistente: Luna -> LunaAI."""

import re
from pathlib import Path

import pytest

from ultron.server import ajustes, brand


@pytest.fixture
def pasta(monkeypatch, tmp_path):
    for chave in ("ASSISTANT_NAME", "ASSISTANT_PRODUCT_NAME"):
        monkeypatch.setenv(chave, "")  # e volta ao que era no fim
    monkeypatch.setenv("OPENJARVIS_HOME", str(tmp_path))
    return tmp_path / "cloud-keys.env"


@pytest.mark.parametrize("guardado,esperado", [
    ("", "BruninhaAI"),
    ("ASSISTANT_NAME=Luna\n", "LunaAI"),
    ("ASSISTANT_NAME=Luna\nASSISTANT_PRODUCT_NAME=BruninhaAI\n", "LunaAI"),
    ("ASSISTANT_NAME=Ana Clara\n", "AnaClaraAI"),
    ("ASSISTANT_NAME=Luna\nASSISTANT_PRODUCT_NAME=Casa Viva\n", "Casa Viva"),
])
def test_nome_do_programa(pasta, guardado, esperado):
    pasta.write_text(guardado, encoding="utf-8")
    assert brand.product_name() == esperado


def test_trocar_o_nome_na_tela_troca_o_do_programa(pasta):
    ajustes.salvar({"ASSISTANT_NAME": "Luna"})
    assert (brand.name(), brand.product_name()) == ("Luna", "LunaAI")
    ajustes.salvar({"ASSISTANT_NAME": "Zoe"})
    assert brand.product_name() == "ZoeAI"


def test_nome_escolhido_pela_pessoa_fica(pasta):
    ajustes.salvar({"ASSISTANT_NAME": "Luna", "ASSISTANT_PRODUCT_NAME": "Casa Viva"})
    ajustes.salvar({"ASSISTANT_NAME": "Zoe"})
    assert brand.product_name() == "Casa Viva"


def test_nenhum_texto_da_tela_tem_o_nome_fixo():
    fonte = Path(__file__).resolve().parents[2] / "frontend" / "src"
    fixos = []
    for arquivo in [*fonte.rglob("*.ts"), *fonte.rglob("*.tsx")]:
        if ".test." in arquivo.name or arquivo.name == "marca.ts":  # marca.ts: o valor de fabrica
            continue
        for n, linha in enumerate(arquivo.read_text(encoding="utf-8").splitlines(), 1):
            sem = re.sub(r"github\.com/\S+|//.*|/?\*.*", "", linha)
            if "Bruninha" in sem:
                fixos.append(f"{arquivo.name}:{n}")
    assert fixos == []
