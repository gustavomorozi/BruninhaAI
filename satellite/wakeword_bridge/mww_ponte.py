"""Ponte microWakeWord -> GLaSSIST (DESLIGADA por padrao; so roda quando alguem a inicia).
Ouve o microfone padrao com o modelo 'alexa'. Quando dispara, manda
{"type":"activate_voice_command"} ao servidor local do GLaSSIST (ws://localhost:8765), que comeca a escutar o comando.
O GLaSSIST ignora o aviso se nao estiver parado ('hidden'), entao nao atrapalha uma conversa em andamento.
MWW_CONFERE=off|log|bloqueia liga a segunda conferencia pelo STT do Home Assistant (confere_palavra.py).
Uso: mww_ponte.py [modelo=alexa] [minutos=0 (0 = sem fim)]. Log: ponte.log.
MWW_DIR: pasta de dados (padrao: wakeword_bridge na pasta de dados do assistente). MWW_WS: endereco do satelite.
MWW_CLIPES=1 grava em ponte_det um WAV de 4 s a cada disparo (padrao: nao grava).
O "stop" por voz precisa de stop\\stop.json em MWW_DIR; sem ele, a ponte so chama."""
import sys, time, wave, ctypes, collections, datetime, os, json, asyncio, threading
import numpy as np
import sounddevice as sd
import websockets
from pymicro_wakeword import MicroWakeWord, MicroWakeWordFeatures, Model

D = os.environ.get('MWW_DIR') or os.path.join(
    os.environ.get('OPENJARVIS_HOME') or os.path.join(os.path.expanduser('~'), '.openjarvis'), 'wakeword_bridge')
CLIPES = os.environ.get('MWW_CLIPES', '0').strip() == '1'
NOME = (sys.argv[1] if len(sys.argv) > 1 else 'alexa').upper()
MIN = float(sys.argv[2]) if len(sys.argv) > 2 else 0
CUT = float(sys.argv[3]) if len(sys.argv) > 3 else 0.8   # limite (o do modelo e 0.9; mais baixo pega mais chamadas e mais falsos)
WS = os.environ.get('MWW_WS') or 'ws://localhost:8765'
try:
    ctypes.windll.kernel32.SetPriorityClass(ctypes.windll.kernel32.GetCurrentProcess(), 0x4000)
except Exception:
    pass
os.makedirs(os.path.join(D, 'ponte_det') if CLIPES else D, exist_ok=True)
log = open(os.path.join(D, 'ponte.log'), 'a', encoding='utf-8', buffering=1)


def L(*a):
    s = datetime.datetime.now().strftime('%Y-%m-%d %H:%M:%S ') + ' '.join(str(x) for x in a)
    print(s, flush=True)
    log.write(s + '\n')


async def avisar():
    async with websockets.connect(WS, open_timeout=2, max_size=None) as w:
        await w.send(json.dumps({'type': 'activate_voice_command'}))
        await asyncio.sleep(0.3)


def disparar(p):
    try:
        asyncio.run(avisar())
        L('DISPARO', NOME, '%.3f' % p, '-> GLaSSIST avisado')
    except Exception as e:
        L('DISPARO', NOME, '%.3f' % p, '-> FALHOU ao avisar:', repr(e)[:120])


conferidor = None   # off: nem importa o modulo
if os.environ.get('MWW_CONFERE', 'off').strip().lower() != 'off':
    try:
        import confere_palavra
        conferidor = confere_palavra.cria(NOME, disparar, L)
    except Exception as e:
        L('confere desligado, falhou ao iniciar:', type(e).__name__)


mw = MicroWakeWord.from_builtin(getattr(Model, NOME))
mw.probability_cutoff = CUT
feat = MicroWakeWordFeatures()
STOP_JSON = os.path.join(D, 'stop', 'stop.json')
stop_mw = MicroWakeWord.from_config(STOP_JSON) if os.path.exists(STOP_JSON) else None   # modelo 'stop' pronto (Kevin Ahrendt, o mesmo do Voice PE)
estado = {'v': 'hidden'}      # estado do GLaSSIST, vindo do websocket (state_change)
stopq = collections.deque()   # pedidos de parar a resposta


def ws_thread():
    async def run():
        while True:
            try:
                async with websockets.connect(WS, max_size=None, ping_interval=None) as w:
                    async def leitor():
                        async for m in w:
                            d = json.loads(m)
                            if d.get('type') == 'state_change':
                                estado['v'] = d.get('state')
                    rd = asyncio.create_task(leitor())
                    while not rd.done():
                        if stopq:
                            stopq.popleft()
                            await w.send(json.dumps({'type': 'stop_response'}))
                        await asyncio.sleep(0.05)
            except Exception:
                estado['v'] = 'hidden'
                await asyncio.sleep(2)
    asyncio.run(run())


threading.Thread(target=ws_thread, daemon=True).start()
ultimo_stop = 0.0
STOP_CUT = float(os.environ.get('MWW_STOP_CUT', '0.35'))   # padrao do modelo e 0.5; mais baixo pega o stop mesmo com a voz dela tocando
L('ponte ligada', NOME, mw.probability_cutoff, mw.sliding_window_size, 'minutos', MIN or 'sem fim')
SR = 16000
ring = collections.deque(maxlen=SR * 4)
ultimo = 0.0
n = 0
t_fim = time.time() + MIN * 60 if MIN else None
q = collections.deque()


def cb(indata, frames, t, status):
    q.append(bytes(indata))


with sd.RawInputStream(samplerate=SR, channels=1, dtype='int16', blocksize=160, callback=cb):
    while t_fim is None or time.time() < t_fim:
        if not q:
            time.sleep(0.005)
            continue
        b = q.popleft()
        ring.extend(np.frombuffer(b, np.int16))
        for f in feat.process_streaming(b):
            ps = stop_mw.process_streaming_prob(f) if stop_mw else None
            if ps is not None and ps >= 0.15 and time.time() - ultimo_stop > 3:
                if ps > STOP_CUT and estado['v'] != 'hidden':
                    ultimo_stop = time.time()
                    stopq.append(1)
                    L('STOP', '%.3f' % ps, 'estado', estado['v'], '-> tudo interrompido ate a proxima chamada')
                elif ps > STOP_CUT:
                    ultimo_stop = time.time()
                    L('stop ignorado (nada em andamento)', '%.3f' % ps)
                else:
                    ultimo_stop = time.time() - 2
                    L('quase stop', '%.3f' % ps, 'estado', estado['v'])
            p = mw.process_streaming_prob(f)
            if p is None or p <= mw.probability_cutoff:
                continue
            agora = time.time()
            if agora - ultimo < 6:
                continue
            ultimo = agora
            n += 1
            arq = os.path.join(D, 'ponte_det', f'{datetime.datetime.now():%Y%m%d_%H%M%S}_{NOME.lower()}_{int(p * 100):03d}.wav')
            if CLIPES:
                w = wave.open(arq, 'wb'); w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
                w.writeframes(np.array(ring, np.int16).tobytes()); w.close()
            if conferidor is None or conferidor.disparo(np.array(ring, np.int16)[-int(SR * 2.5):].tobytes(), p):
                disparar(p)
L('fim', n, 'disparos')
