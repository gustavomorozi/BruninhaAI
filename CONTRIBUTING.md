# Como contribuir

Abra uma issue com o que aconteceu, a versão do Windows e o navegador. Tire tokens, endereços
da sua casa, nomes de aparelhos e gravações antes de colar registros.

Antes de um pull request:

```powershell
uv run python tests\teste_pt.py
uv run pytest tests\bruninha
cd frontend; npx tsc --noEmit
```

Nunca teste com portões, portas ou cadeados reais: os testes usam funções simuladas.
