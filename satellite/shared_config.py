"""Configuração compartilhada com o BruninhaAI (cloud-keys.env do usuário).

O .env do satélite, quando existe, sempre vale mais; aqui só se preenche o que falta.
"""
import ipaddress
import os
from pathlib import Path
from urllib.parse import urlsplit

# opção do satélite -> variável do arquivo compartilhado
_ALIASES = {
    'HA_TOKEN': 'HOME_ASSISTANT_TOKEN',
    'DEVICE_NAME': 'ASSISTANT_PRODUCT_NAME',
}
LOCAL_PREFIXES = ('localhost', '127.0.0.1', '192.168.', '10.', '172.')


def keys_file():
    home = os.environ.get('OPENJARVIS_HOME')
    if not home:
        xdg = os.environ.get('XDG_DATA_HOME')
        home = os.path.join(xdg, 'openjarvis') if xdg else Path.home() / '.openjarvis'
    return Path(home) / 'cloud-keys.env'


def read(name):
    """Valor de uma variável do BruninhaAI, ou None."""
    if os.environ.get(name):
        return os.environ[name]
    try:
        lines = keys_file().read_text(encoding='utf-8-sig').splitlines()
    except (OSError, UnicodeError):
        return None
    value = None
    for line in lines:
        key, sep, rest = line.strip().partition('=')
        if sep and key.strip() == name:
            value = rest.strip() or None
    return value


def fallback(key):
    """Valor para uma opção que o .env do satélite não define, ou None."""
    if key == 'HA_HOST':
        return urlsplit(read('HOME_ASSISTANT_URL') or '').netloc or None
    if key in _ALIASES:
        return read(_ALIASES[key])
    return read(key) if key.startswith(('ASSISTANT_', 'SATELLITE_')) else None


def bind_address(value):
    """Endereço em que as portas do satélite escutam; vazio ou inválido: só este PC."""
    try:
        return str(ipaddress.ip_address((value or '').strip()))
    except ValueError:
        return '127.0.0.1'


def uses_tls(host):
    """https/wss para este host? Vale o http:// ou https:// de HOME_ASSISTANT_URL quando o
    host é o mesmo; senão, a regra do GLaSSIST: só rede local fica sem TLS."""
    url = urlsplit(read('HOME_ASSISTANT_URL') or '')
    if url.netloc and url.netloc == host:
        return url.scheme != 'http'
    return not host.startswith(LOCAL_PREFIXES)
