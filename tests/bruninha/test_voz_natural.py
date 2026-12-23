"""A voz sai natural; o efeito de robô só para quem pedir."""

import numpy as np

from ultron import ultron_voice as voz

SOM = np.sin(np.linspace(0, 900, 24000)).astype(np.float32) * 0.4


def test_sem_ajuste_a_voz_nao_e_mexida(monkeypatch):
    monkeypatch.delenv("ULTRON_FX", raising=False)
    assert np.allclose(voz.fx(SOM, 24000), SOM)


def test_o_efeito_continua_disponivel(monkeypatch):
    monkeypatch.setenv("ULTRON_FX", "1")
    assert not np.allclose(voz.fx(SOM, 24000), SOM)
