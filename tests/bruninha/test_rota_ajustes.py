"""A central de configuracoes tem de estar ligada ao servidor de verdade, nao so ao modulo."""

import inspect

from ultron.server import app, pilot_mode, ultron_brain


def test_rota_registrada_no_servidor():
    assert "include_router(ajustes_router)" in inspect.getsource(app)


def test_piloto_recusado_nao_diz_ligado(monkeypatch):
    monkeypatch.setattr(ultron_brain, "desktop_control_enabled", lambda: True)
    monkeypatch.setattr(pilot_mode, "allowed", lambda: False)
    assert "está desligado" in ultron_brain._pilot(True)
    assert pilot_mode.STATE["on"] is False


def test_pasta_dentro_do_projeto_avisa_sem_entrar_em_ciclo(monkeypatch):
    import pytest

    from ultron.core import paths
    from ultron.server import brand

    raiz = paths._find_source_root()
    assert raiz is not None
    monkeypatch.setenv("OPENJARVIS_HOME", str(raiz / ".pasta-proibida"))
    monkeypatch.delenv("ASSISTANT_PRODUCT_NAME", raising=False)
    with pytest.raises(paths.ConfigurationError, match="inside the source tree"):
        paths.get_config_dir()
    assert brand.product_name() == brand.DEFAULT_PRODUCT
