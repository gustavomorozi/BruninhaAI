"""Segunda conferencia da palavra de ativacao: manda o trecho ao STT do Home Assistant e procura a palavra no texto.
MWW_CONFERE: off (padrao) | log (dispara na hora e so registra) | bloqueia (so dispara se a palavra estiver no texto;
erro ou demora disparam assim mesmo). Atencao: o trecho de audio vai para a nuvem do provedor escolhido."""
import io, json, os, queue, re, threading, time, unicodedata, urllib.request, wave

CHAVES = os.path.join(os.environ.get('OPENJARVIS_HOME') or os.path.join(os.path.expanduser('~'), '.openjarvis'), 'cloud-keys.env')
VARIANTES_ALEXA = ('alexa', 'alexia', 'a lexa', 'alekssa', 'aleixa')


def normaliza(texto):
    t = unicodedata.normalize('NFKD', texto.lower())
    t = ''.join(c for c in t if not unicodedata.combining(c))
    return ' '.join(re.findall(r'[a-z0-9]+', t))


def lista_palavras(nome, env=''):
    """MWW_CONFERE_PALAVRAS (separadas por virgula) ou as variantes do nome do modelo."""
    p = [normaliza(x) for x in env.split(',')]
    p = [x for x in p if x]
    if p:
        return p
    nome = nome.lower()
    return list(VARIANTES_ALEXA) if nome == 'alexa' else [normaliza(nome)]


def tem_palavra(texto, palavras):
    t = ' ' + normaliza(texto) + ' '
    return any(' ' + p + ' ' in t for p in palavras)   # palavra inteira: 'alex' e 'alexandre' nao servem


def le_token(caminho=None, chave='HOME_ASSISTANT_TOKEN'):
    """Le uma chave do arquivo local (ou da variavel de ambiente de mesmo nome)."""
    if caminho is None:
        if os.environ.get(chave):
            return os.environ[chave]
        caminho = CHAVES
    with open(caminho, encoding='utf-8-sig') as f:
        for linha in f:
            k, sep, v = linha.strip().partition('=')
            if sep and k.replace('export ', '').strip() == chave:
                return v.strip().strip('"\'')
    raise KeyError(chave)


def wav_bytes(pcm, sr=16000):
    b = io.BytesIO()
    with wave.open(b, 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(sr)
        w.writeframes(pcm)
    return b.getvalue()


def resumo_erro(e):
    # so o tipo e o codigo HTTP: a mensagem da excecao pode conter o cabecalho com o token
    return type(e).__name__ + (' %s' % e.code if hasattr(e, 'code') else '')


class STT:
    def __init__(self, url, provedor, token_fn=le_token, timeout=6):
        self.url = url.rstrip('/') + '/api/stt/' + provedor
        self.token_fn = token_fn
        self.timeout = timeout
        self._idioma = None
        self.abre = urllib.request.build_opener(urllib.request.ProxyHandler({})).open   # HA e local: sem proxy

    def _pede(self, dados=None, extra=None):
        h = {'Authorization': 'Bearer ' + self.token_fn()}
        h.update(extra or {})
        with self.abre(urllib.request.Request(self.url, data=dados, headers=h), timeout=self.timeout) as r:
            return json.loads(r.read())

    def idioma(self):
        if self._idioma is None:
            aceitos = self._pede().get('languages', [])
            pt = [x for x in aceitos if x.lower().startswith('pt')]
            br = [x for x in pt if x.lower().replace('_', '-') == 'pt-br']
            self._idioma = (br or pt or ['pt-BR'])[0]
        return self._idioma

    def __call__(self, wav):
        cab = ('format=wav; codec=pcm; sample_rate=16000; bit_rate=16; channel=1; language=' + self.idioma())
        r = self._pede(wav, {'X-Speech-Content': cab, 'Content-Type': 'audio/wav'})
        if r.get('result') != 'success':
            raise RuntimeError('stt sem sucesso')
        return r.get('text') or ''


class Conferidor:
    """Worker unico com fila de 1: quem chama disparo() nunca espera a rede."""

    def __init__(self, modo, transcrever, palavras, avisar, log, limite=1.5):
        self.modo, self.transcrever, self.palavras = modo, transcrever, palavras
        self.avisar, self.log, self.limite = avisar, log, limite
        self.fila = queue.Queue(maxsize=1)
        threading.Thread(target=self._worker, daemon=True).start()

    def disparo(self, pcm, p):
        """True: quem chamou deve avisar agora. False: o worker decide (modo bloqueia)."""
        try:
            self.fila.put_nowait((pcm, p))
        except queue.Full:
            self.log('confere ocupado, disparo sem conferencia')
            return True
        return self.modo != 'bloqueia'

    def _confere(self, pcm, res):
        t = time.time()
        try:
            texto = self.transcrever(wav_bytes(pcm))
            res['achou'] = tem_palavra(texto, self.palavras)
            self.log('confere', 'sim' if res['achou'] else 'nao', repr(texto[:60]), '%.2fs' % (time.time() - t))
        except Exception as e:
            self.log('confere erro', resumo_erro(e), '%.2fs' % (time.time() - t))

    def _worker(self):
        while True:
            pcm, p = self.fila.get()
            try:
                res = {}
                th = threading.Thread(target=self._confere, args=(pcm, res), daemon=True)
                th.start()
                if self.modo != 'bloqueia':
                    th.join()
                    continue
                th.join(self.limite)
                if res.get('achou') is False:
                    self.log('BLOQUEADO', '%.3f' % p, '-> STT nao ouviu a palavra')
                    continue
                if 'achou' not in res:
                    self.log('confere sem resposta (erro ou mais de %.1fs), dispara assim mesmo' % self.limite)
                self.avisar(p)
            except Exception as e:
                self.log('confere falhou', resumo_erro(e))
            finally:
                self.fila.task_done()


def cria(nome, avisar, log, env=os.environ):
    """Le as variaveis MWW_CONFERE*. Devolve None no modo off (ou valor desconhecido)."""
    modo = env.get('MWW_CONFERE', 'off').strip().lower()
    if modo not in ('log', 'bloqueia'):
        return None
    provedor = (env.get('MWW_CONFERE_STT') or '').strip()
    if not provedor:
        log('confere desligado: defina MWW_CONFERE_STT (ex.: stt.home_assistant_cloud)')
        return None
    try:
        url = env.get('HOME_ASSISTANT_URL') or le_token(chave='HOME_ASSISTANT_URL')
    except (OSError, KeyError):
        log('confere desligado: HOME_ASSISTANT_URL nao configurado')
        return None
    stt = STT(url, provedor)
    palavras = lista_palavras(nome, env.get('MWW_CONFERE_PALAVRAS', ''))

    def aquece():   # busca o idioma ja na partida, para nao gastar o limite no primeiro disparo
        try:
            stt.idioma()
        except Exception as e:
            log('confere: STT indisponivel na partida', resumo_erro(e))
    threading.Thread(target=aquece, daemon=True).start()
    log('confere', modo, stt.url, 'palavras', palavras)
    return Conferidor(modo, stt, palavras, avisar, log)
