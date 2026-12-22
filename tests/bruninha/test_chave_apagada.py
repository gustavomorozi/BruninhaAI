"""Chave apagada na tela nao volta por uma variavel antiga do Windows."""

from ultron.server import brand


def _arquivo(monkeypatch, tmp_path, texto):
    monkeypatch.setenv("OPENJARVIS_HOME", str(tmp_path))
    (tmp_path / "cloud-keys.env").write_text(texto, encoding="utf-8")


def test_linha_vazia_vale_mais_que_o_ambiente(monkeypatch, tmp_path):
    monkeypatch.setenv("HOME_ASSISTANT_TOKEN", "velha")
    _arquivo(monkeypatch, tmp_path, "HOME_ASSISTANT_TOKEN=\n")
    assert brand.setting("HOME_ASSISTANT_TOKEN") == ""


def test_sem_linha_no_arquivo_o_ambiente_vale(monkeypatch, tmp_path):
    monkeypatch.setenv("HOME_ASSISTANT_TOKEN", "nova")
    _arquivo(monkeypatch, tmp_path, "OUTRA=1\n")
    assert brand.setting("HOME_ASSISTANT_TOKEN") == "nova"
