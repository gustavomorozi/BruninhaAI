# Exceções da auditoria de dependências

`advisory-exceptions.json` veio do OpenUltron e é lido por
`scripts/security/audit_dependencies.py`, que consulta o OSV para cada pacote do
`uv.lock`. Cada exceção tem pacote, versão, aviso, motivo e data de validade; vencida,
ela volta a acusar. O CI deste repositório ainda não roda essa auditoria.
