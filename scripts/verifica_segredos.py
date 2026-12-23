#!/usr/bin/env python3
"""Procura segredos e dados pessoais na árvore de arquivos e em todo o histórico do git.

Mostra só o arquivo, a linha e o tipo do achado, nunca o valor.

    python scripts/verifica_segredos.py                    árvore + histórico
    python scripts/verifica_segredos.py --sem-historico    só a árvore
    python scripts/verifica_segredos.py --termos ARQUIVO   procura também termos seus

O arquivo de termos (um por linha, # comenta) precisa ficar FORA do repositório.
Também pode ser indicado pela variável BRUNINHA_TERMOS.

Saída: 0 = nada encontrado, 1 = encontrou algo, 2 = não conseguiu verificar.
"""

from __future__ import annotations

import argparse
import fnmatch
import hashlib
import ipaddress
import os
import re
import subprocess
import sys
import unicodedata
from collections.abc import Iterator
from pathlib import Path

# --- O que procurar -----------------------------------------------------------

TOKENS = {
    "token JWT": r"\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}",
    "chave sk-": r"\bsk-[A-Za-z0-9_-]{16,}",
    "token do GitHub": r"\b(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})",
    "chave do Google": r"\bAIza[A-Za-z0-9_-]{30,}",
    "token do Hugging Face": r"\bhf_[A-Za-z0-9]{20,}",
    "chave da Groq": r"\bgsk_[A-Za-z0-9]{20,}",
    "token do Slack": r"\bxox[abeoprs]-[A-Za-z0-9-]{10,}",
    "chave da NVIDIA": r"\bnvapi-[A-Za-z0-9_-]{20,}",
    "chave da AWS": r"\b(?:AKIA|ASIA)[A-Z0-9]{16}\b",
    "token do Telegram": r"\b\d{8,10}:AA[A-Za-z0-9_-]{33}\b",
    "chave privada PEM": r"-----BEGIN (?:[A-Z0-9]+ )*PRIVATE KEY(?: BLOCK)?-----",
}
PESSOAIS = {
    "IP privado": r"(?<![\d.])(?:10|100|172|192)(?:\.\d{1,3}){3}(?![\d.]*\d)",
    "MAC": r"(?<![0-9A-Fa-f:-])[0-9A-Fa-f]{2}([:-])(?:[0-9A-Fa-f]{2}\1){4}[0-9A-Fa-f]{2}(?![0-9A-Fa-f:-])",
    "e-mail": r"(?<![\w.+-])[\w.+-]{1,64}@(?:[A-Za-z0-9-]{1,63}\.)+[A-Za-z]{2,}\b",
    "pasta de usuário": r"(?i:[A-Z]:(?:\\{1,2}|/)Users(?:\\{1,2}|/))[^\\/\s\"'`<>|:*?]+",
    "coordenada": (
        r"(?i:\b(?:lat|lon|lng|long|latitude|longitude)\b[\"']?\s*[:=]\s*[\"']?-?\d{1,3}\.\d{3,})"
        r"|(?<![\w.])-\d{1,2}\.\d{4,}\s*,\s*-\d{1,3}\.\d{4,}(?![\w.])"
    ),
}
REGRAS = {nome: re.compile(p) for nome, p in (TOKENS | PESSOAIS).items()}

# Arquivos que nunca deveriam estar no repositório, qualquer que seja o conteúdo.
ARQUIVO_PROIBIDO = re.compile(
    r"(?:^|/)(?:\.env(?:\.(?!example$|exemplo$|sample$|template$)[^/]*)?|secrets\.ya?ml"
    r"|cloud-keys\.env|(?:owner|phone)\.key|id_(?:rsa|ed25519|ecdsa)"
    r"|[^/]+\.(?:pfx|p12|jks|keystore|sqlite3?|db))$",
    re.I,
)

# --- Lista de permitidos: tudo o que é aceito está escrito aqui ------------------

REDES_PRIVADAS = [
    ipaddress.ip_network(r)
    for r in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "100.64.0.0/10")
]  # a última é a do Tailscale
IPS_DE_EXEMPLO = {
    "10.0.0.0", "10.0.0.1", "10.0.0.2", "10.0.0.5", "10.0.0.10", "10.255.255.255",
    "100.64.0.0", "100.64.0.1", "172.16.0.0", "172.16.0.1", "172.17.0.1",
    "192.168.0.0", "192.168.0.1", "192.168.1.0", "192.168.1.1", "192.168.1.100",
    "192.168.77.77",  # inventado num teste do app Android; ficou no histórico
}  # fmt: skip
MACS_DE_EXEMPLO = {"000000000000", "ffffffffffff", "aabbccddeeff", "001122334455"}
DOMINIOS_DE_EXEMPLO = re.compile(
    r"(?:^|\.)(?:example(?:\.(?:com|org|net|co\.uk))?|exemplo(?:\.com(?:\.br)?)?|test"
    r"|invalid|localhost|local|internal|users\.noreply\.github\.com"
    # domínios fictícios usados nos testes e nas avaliações do OpenUltron
    r"|(?:company|co|test|acme|partner|vendor|bigcorp|external|personal|domain)\.(?:com|org|io)"
    r"|s\.whatsapp\.net)$",
    re.I,
)
EMAILS_PUBLICOS = {
    "noreply@anthropic.com", "noreply@github.com", "git@github.com",
    "you@gmail.com", "voce@gmail.com",
}  # fmt: skip
USUARIOS_DE_EXEMPLO = {
    "you", "voce", "você", "user", "usuario", "usuário", "username", "nome", "name",
    "me", "test", "alice", "bob", "public", "default", "tester", "runneradmin", "%username%",
}  # fmt: skip

# Exceções pontuais: arquivo -> impressões dos valores aceitos nele. A impressão são
# os 12 primeiros caracteres do SHA-256: outro valor no mesmo arquivo volta a ser
# acusado. Use --impressoes para obter a de um achado que você já conferiu à mão.
# Todas estas vêm do OpenUltron ou do GLaSSIST e foram conferidas em 22/12/2026:
# chaves falsas de teste, endereços de documentação e contatos públicos dos autores.
PERMITIDOS: dict[str, str] = {
    "README.md": (
        "3b114f794d0a"
    ),
    "SECURITY-ASSESSMENT.md": (
        "1a5d44a2dca1"
    ),
    "deploy/posthog/posthog-hetzner-prep.sh": (
        "cfd9b68524fb e09c39f8314e"
    ),
    "docs/user-guide/channels-and-connectors.md": (
        "b1215cd584e0"
    ),
    "docs/user-guide/mcp-external-servers.md": (
        "1ba09d80eec2"
    ),
    "docs/user-guide/security.md": (
        "743554670c60 3021d90eb943"
    ),
    "frontend/src-tauri/tauri.conf.json": (
        "289853425b2d"
    ),
    "frontend/src/types/connectors.ts": (
        "c12db2a234e6"
    ),
    "rust/crates/ultron-security/src/guardrails.rs": (
        "ceaa9f8b9d6d"
    ),
    "rust/crates/ultron-security/src/scanner.rs": (
        "45c6f81ba5cb"
    ),
    "rust/crates/ultron-security/src/ssrf.rs": (
        "d3376ecbdfae"
    ),
    "rust/crates/ultron-security/src/taint.rs": (
        "693f5072f49d"
    ),
    "satellite/flet_settings.py": (
        "3574a9dc431b"
    ),
    "satellite/frontend/vendor/three.min.js": (
        "3ecfd5ba500d c05906fbc0a2 2bbc74aa9f17"
    ),
    # Desta casa: endereço de metadados de nuvem e iscas inventadas dos testes.
    "src/ultron/server/model_guard.py": (
        "d3376ecbdfae"
    ),
    "tests/bruninha/test_model_guard.py": (
        "44c737ef0452 8d015894aa65 c95e4f797938 cfd467d34b70 8bcac7908eb9 cba4ac9efd29 "
        "c3023d72d534 4a8bb3ec2bbe 4bf40cda9b95 a109380f059f db18d1c933b3 31e989aa0fbf "
        "bda325ae8ee6"
    ),
    "src/ultron/agents/proactive_agent.py": (
        "e8012a67c678"
    ),
    "src/ultron/agents/research_loop.py": (
        "ffd4caa4b438"
    ),
    "src/ultron/cli/init_cmd.py": (
        "725b4c892984"
    ),
    "src/ultron/connectors/imessage.py": (
        "eda6ed512071"
    ),
    "src/ultron/evals/datasets/email_triage.py": (
        "7f4be0401842 d5cb9e6efc45 0c2e22a81fe6 d8e277a62cfe"
    ),
    "src/ultron/evals/datasets/security_scanner.py": (
        "b915327c0378"
    ),
    "src/ultron/security/ssrf.py": (
        "d3376ecbdfae"
    ),
    "src/ultron/server/ultron_brain.py": (
        "5c6551e24bfb"
    ),
    "src/ultron/server/ultron_safety.py": (
        "3c15cf30acec 017894251582"
    ),
    "tests/analytics/test_redaction.py": (
        "c8c1207ec9a1 e28d264b8912 43dd4834a9e2 dd65e03569cf 5119c6f80010 "
        "e4a1faec301e 7ec7eec889bd 42f96bcda62f 1a5d44a2dca1 84b4812195ed "
        "f57b6b8d2f68"
    ),
    "tests/channels/test_channels_phase21.py": (
        "a91bc9a7bf96"
    ),
    "tests/channels/test_slack_messaging.py": (
        "717f1f393204"
    ),
    "tests/cli/test_config_set.py": (
        "725b4c892984"
    ),
    "tests/cli/test_doctor_cmd.py": (
        "552354592821"
    ),
    "tests/cli/test_init_host.py": (
        "725b4c892984"
    ),
    "tests/connectors/test_imap.py": (
        "c1f84a1e1728 02ee7bdc4ccf 21353d6bb027 6d1f41a76b86 f619e87c6fc3"
    ),
    "tests/connectors/test_imessage.py": (
        "eda6ed512071"
    ),
    "tests/connectors/test_outlook.py": (
        "21353d6bb027"
    ),
    "tests/connectors/test_slack_connector.py": (
        "400fc7780193 618d6b8225bf 3bd69efa845d 2a0896e5e518"
    ),
    "tests/core/test_network_endpoints.py": (
        "bb466c99efaf 8e099943f737 8c9c1240ea55"
    ),
    "tests/core/test_rust_bridge.py": (
        "c3eba11d54e7"
    ),
    "tests/deploy/test_deploy_auth.py": (
        "805ebf201c52"
    ),
    "tests/install/test_bootstrap_keys.py": (
        "d24467600515"
    ),
    "tests/mcp/test_discovery.py": (
        "1ba09d80eec2"
    ),
    "tests/security/test_boundary_guard.py": (
        "12d4aadf1db4 1a5d44a2dca1"
    ),
    "tests/security/test_credential_stripper.py": (
        "9f10ec2484cf bf4722b7db40 1a5d44a2dca1"
    ),
    "tests/security/test_data_boundary_audit.py": (
        "725b4c892984 552354592821"
    ),
    "tests/security/test_guardrails.py": (
        "169dbfd5f5ff"
    ),
    "tests/security/test_log_sanitization.py": (
        "12d4aadf1db4 c449d05a361d 717f1f393204 1a5d44a2dca1"
    ),
    "tests/security/test_scanner.py": (
        "169dbfd5f5ff 2a2729c1f16a 617ab47583c8 b35765826467 743554670c60 "
        "8bcac7908eb9"
    ),
    "tests/security/test_setup_security.py": (
        "169dbfd5f5ff"
    ),
    "tests/security/test_ssrf.py": (
        "76c11b4f2e9e d3376ecbdfae 7dcda6dac4be"
    ),
    "tests/security/test_taint.py": (
        "009f05492271 03aafb028d53 8bcac7908eb9"
    ),
    "tests/server/test_cloud_router.py": (
        "0f5e4adc4931 a7a46d7bb22a"
    ),
    "tests/server/test_connectors_router.py": (
        "f464ec181204"
    ),
    "tests/server/test_webhook_routes.py": (
        "01f450611894"
    ),
    "tests/test_phone_link.py": (
        "dacf3f4d33be"
    ),
    "tests/teste_pt.py": (
        "fb98d44ad750"
    ),
    "tests/tools/test_weather.py": (
        "189c66d305bf 745078120a6f b22a84b2c7ee 5ea6c84b6783"
    ),
    "uv.lock": (
        "13afd9b75d7b"
    ),
}


def impressao(valor: str) -> str:
    return hashlib.sha256(valor.encode("utf-8")).hexdigest()[:12]


def de_exemplo(tipo: str, valor: str) -> bool:
    """Valores genéricos, que não apontam para pessoa, casa ou conta nenhuma."""
    if tipo == "IP privado":
        try:
            ip = ipaddress.ip_address(valor)
        except ValueError:
            return True  # 192.168.300.1: não é um endereço
        return valor in IPS_DE_EXEMPLO or not any(ip in rede for rede in REDES_PRIVADAS)
    if tipo == "MAC":
        return re.sub(r"[:-]", "", valor).lower() in MACS_DE_EXEMPLO
    if tipo == "e-mail":
        dominio = valor.rsplit("@", 1)[1]
        return bool(DOMINIOS_DE_EXEMPLO.search(dominio)) or valor in EMAILS_PUBLICOS
    if tipo == "pasta de usuário":
        nome = re.split(r"[\\/]", valor)[-1].lower()
        return nome in USUARIOS_DE_EXEMPLO or nome.startswith(("$", "{", "%", "."))
    return False


# --- Varredura --------------------------------------------------------------------


def sem_acento(texto: str) -> str:
    decomposto = unicodedata.normalize("NFKD", texto)
    return "".join(c for c in decomposto if not unicodedata.combining(c)).casefold()


def achados(
    caminho: str, dados: bytes, termos: list[str]
) -> Iterator[tuple[int, str, str]]:
    """(linha, tipo, valor) de cada achado; linha 0 é o próprio nome do arquivo."""
    if ARQUIVO_PROIBIDO.search(caminho):
        yield 0, "arquivo que não deve ser publicado", caminho
    binario = b"\0" in dados[:8192] and not dados.startswith((b"\xff\xfe", b"\xfe\xff"))
    if binario:
        texto = dados.decode("latin-1")
    elif dados.startswith((b"\xff\xfe", b"\xfe\xff")):
        texto = dados.decode("utf-16", errors="replace")
    else:
        texto = dados.decode("utf-8", errors="replace")

    for tipo, regra in REGRAS.items():
        if binario and tipo in PESSOAIS:
            continue  # em imagem ou áudio isso é só coincidência
        for m in regra.finditer(texto):
            if de_exemplo(tipo, m[0]):
                continue
            if impressao(m[0]) in PERMITIDOS.get(caminho, "").split():
                continue
            yield texto.count("\n", 0, m.start()) + 1, tipo, m[0]

    if termos:
        nome = sem_acento(caminho)
        linhas = [] if binario else [sem_acento(x) for x in texto.split("\n")]
        bruto = sem_acento(texto) if binario else ""
        for i, termo in enumerate(termos, 1):
            tipo = f"termo particular nº {i}"
            if termo in nome or termo in bruto:
                yield 0, tipo, termo
            for n, linha in enumerate(linhas, 1):
                if termo in linha:
                    yield n, tipo, termo


def git(raiz: Path, *args: str, entrada: bytes | None = None) -> bytes:
    r = subprocess.run(["git", "-C", str(raiz), *args], input=entrada, capture_output=True)
    if r.returncode:
        raise RuntimeError(f"git {args[0]} falhou: {r.stderr.decode(errors='replace')}")
    return r.stdout


def da_arvore(raiz: Path) -> Iterator[tuple[str, bytes]]:
    """Arquivos versionados e os novos que ainda não estão no .gitignore."""
    saida = git(raiz, "ls-files", "-z", "--cached", "--others", "--exclude-standard")
    for nome in sorted({x.decode("utf-8", "replace") for x in saida.split(b"\0") if x}):
        arquivo = raiz / nome
        if arquivo.is_file():
            yield nome, arquivo.read_bytes()


def do_historico(raiz: Path) -> Iterator[tuple[str, str, bytes]]:
    """(rótulo, caminho, conteúdo) de tudo o que qualquer ramo ou etiqueta alcança."""
    if git(raiz, "rev-parse", "--is-shallow-repository").strip() == b"true":
        raise RuntimeError("cópia rasa: rode 'git fetch --unshallow' antes")
    caminhos: dict[str, str] = {}
    pedidos = []
    for linha in git(raiz, "rev-list", "--objects", "--all").decode(errors="replace").splitlines():
        sha, _, caminho = linha.partition(" ")
        caminhos[sha] = caminho
        pedidos.append(sha)
    saida = git(raiz, "cat-file", "--batch", entrada="\n".join(pedidos).encode())
    pos = 0
    while pos < len(saida):
        fim = saida.index(b"\n", pos)
        partes = saida[pos:fim].decode().split()
        if len(partes) != 3:
            raise RuntimeError(f"objeto ausente no histórico: {partes[0]}")
        sha, tipo, tamanho = partes[0], partes[1], int(partes[2])
        dados = saida[fim + 1 : fim + 1 + tamanho]
        pos = fim + 1 + tamanho + 1
        if tipo == "blob":
            yield f"histórico {sha[:10]}", caminhos[sha], dados
        elif tipo in ("commit", "tag"):  # mensagem, autor e e-mail também são públicos
            yield f"histórico {sha[:10]}", f"({tipo})", dados


def le_termos(arquivo: str | None, raiz: Path) -> list[str]:
    if not arquivo:
        return []
    caminho = Path(arquivo).expanduser().resolve()
    if caminho.is_relative_to(raiz):
        raise RuntimeError("o arquivo de termos precisa ficar fora do repositório")
    linhas = caminho.read_text(encoding="utf-8-sig").splitlines()
    termos = [sem_acento(x.strip()) for x in linhas if x.strip() and x.strip()[0] != "#"]
    if not termos:
        raise RuntimeError("o arquivo de termos está vazio")
    return termos


def main() -> int:
    for fluxo in (sys.stdout, sys.stderr):
        fluxo.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser(description="Procura segredos e dados pessoais.")
    ap.add_argument("--raiz", default=str(Path(__file__).resolve().parents[1]))
    ap.add_argument("--termos", default=os.environ.get("BRUNINHA_TERMOS"))
    ap.add_argument("--sem-historico", action="store_true")
    ap.add_argument(
        "--impressoes", metavar="ARQUIVO",
        help="mostra a impressão dos achados desse arquivo (aceita *), para PERMITIDOS",
    )  # fmt: skip
    op = ap.parse_args()
    raiz = Path(op.raiz).resolve()

    total = arquivos = 0
    vistos: set[tuple[str, str, str]] = set()
    lidos: set[tuple[str, bytes]] = set()
    try:
        termos = le_termos(op.termos, raiz)
        for caminho, dados in da_arvore(raiz):
            arquivos += 1
            lidos.add((caminho, hashlib.sha256(dados).digest()))
            for linha, tipo, valor in achados(caminho, dados, termos):
                total += 1
                vistos.add((caminho, tipo, impressao(valor)))
                extra = ""
                if op.impressoes and fnmatch.fnmatch(caminho, op.impressoes):
                    extra = f"  {impressao(valor)}"
                print(f"{caminho}:{linha}: {tipo}{extra}")
        objetos = 0
        if not op.sem_historico:
            for rotulo, caminho, dados in do_historico(raiz):
                objetos += 1
                if (caminho, hashlib.sha256(dados).digest()) in lidos:
                    continue  # igual ao que está na árvore
                for linha, tipo, valor in achados(caminho, dados, termos):
                    chave = (caminho, tipo, impressao(valor))
                    if chave in vistos:
                        continue  # já apontado acima
                    vistos.add(chave)
                    total += 1
                    print(f"[{rotulo}] {caminho}:{linha}: {tipo}")
    except (OSError, RuntimeError, ValueError) as erro:
        print(f"Não foi possível verificar: {erro}", file=sys.stderr)
        return 2

    print(
        f"\n{arquivos} arquivos e {objetos} objetos do histórico verificados, "
        f"{len(termos)} termos particulares: "
        + (f"{total} achados." if total else "nada encontrado.")
    )
    return 1 if total else 0


if __name__ == "__main__":
    sys.exit(main())
