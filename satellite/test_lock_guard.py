"""Trava e portas do satélite, com Home Assistant simulado. Uso: python test_lock_guard.py"""
import ast
import asyncio
import importlib.util
import json
import logging
import os
import re
import sys
import time
import types
import unicodedata
import unittest
import urllib.error
import urllib.request
from pathlib import Path
from unittest import mock

import shared_config

os.environ['OPENJARVIS_HOME'] = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'nao-existe')
for _k in [k for k in os.environ if k.startswith(('ASSISTANT_', 'HOME_ASSISTANT_', 'SATELLITE_', 'HA_'))]:
    del os.environ[_k]
os.environ['HA_TOKEN'] = 'token-de-teste'

# Sem os pacotes de áudio: só o que client.py e prompt_server.py usam de utils e websockets.
def _get_env(key, default=None, as_type=str):
    v = os.environ.get(key) or shared_config.fallback(key)
    return default if v is None else as_type(v)

sys.modules['utils'] = types.SimpleNamespace(
    get_env=_get_env, get_env_bool=lambda k, d=False: d, shared_config=shared_config,
    get_capture_sample_rate=lambda: 16000, setup_logger=lambda: logging.getLogger('teste'))
sys.modules['websockets'] = types.SimpleNamespace(
    exceptions=types.SimpleNamespace(ConnectionClosed=ConnectionError))
logging.disable(logging.CRITICAL)

import client  # noqa: E402
import conversation_manager  # noqa: E402
import lock_guard  # noqa: E402
import prompt_server  # noqa: E402

BLOCK = ('abre o portão', 'Abre o portao da garagem', 'fecha a porta da sala', 'destranca o cadeado',
         'o esquerdo', 'sete sete sete', '1234', 'Bruninha, abre o direito', 'tranca as portas')
FREE = ('liga a luz da sala', 'que horas são', 'liga o ar condicionado em 22 graus', 'abre a cortina', '')


def server_rules():
    """As regras do servidor e o seu blocked(), sem importar o servidor (só brand.py, stdlib)."""
    server = Path(__file__).resolve().parents[1] / 'src/ultron/server'
    spec = importlib.util.spec_from_file_location('brand_do_servidor', server / 'brand.py')
    brand = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(brand)
    src = (server / 'home_assistant_brain.py').read_text(encoding='utf-8')
    block = src[src.index('# -- regras da trava de voz'):src.index('# -- fim das regras --')]
    ns = {'re': re, 'time': time, 'unicodedata': unicodedata, 'brand': brand}
    exec(block, ns)
    ns['_RULES'] = [n for node in ast.parse(block).body
                    for n in ([node.name] if isinstance(node, ast.FunctionDef)
                              else [t.id for t in getattr(node, 'targets', [])])]
    rest = [n for n in ast.parse(src).body
            if (isinstance(n, ast.FunctionDef) and n.name in ('_filler', '_do_portao', 'blocked'))
            or (isinstance(n, ast.Assign) and getattr(n.targets[0], 'id', '') == 'REFUSAL')]
    exec(compile(ast.Module(rest, []), 'servidor', 'exec'), ns)
    return ns


def corpus():
    verbs = ('abre', 'fecha', 'tranca', 'destrava', 'aciona', 'deixa aberto', 'liga', 'apaga', 'open', 'close',
             'solta', 'levanta', 'lock', 'unlock')
    things = ('o portão', 'a porta', 'o por tão', 'a garagem', 'a cancela', 'a fechadura', 'o cadeado',
              'a porteira', 'a luz', 'a cortina', 'the gate', 'the door', 'o da esquerda', 'o segundo',
              'a porta usb', 'a janela', 'o menu da direita', 'o spotify',
              'o portal', 'a trança')
    short = ('sim', 'pode', 'sim, pode mandar', 'isso mesmo', 'abre', 'não', 'cancela', 'cancela o timer',
             'dez', 'sete sete', '1234', 'o esquerdo', 'esquerdo mesmo', 'quero o segundo', 'ambos',
             'o outro', 'Bruninha, o direito', 'broninha, esquerdo', 'bru ninha, esquerdo', 'ultron, sete',
             'a porta está aberta?', 'será que a porta ficou aberta', 'que horas são', 'porta 8000',
             'open the gates', 'unlock', 'me lembra de beber água', 'Bill Gates nasceu quando', '')
    return [f'{v} {t}' for v in verbs for t in things] + list(short) + [f'Bruninha, {t}' for t in short]


class FakeHA:
    """Responde como o websocket do Assist: cada pipeline pedido devolve seus eventos."""

    def __init__(self, text, reply='Feito'):
        self.text, self.reply, self.sent, self.queue = text, reply, [], []

    async def send(self, raw):
        if not isinstance(raw, str):
            return
        m = json.loads(raw)
        self.sent.append(m)
        ev = lambda t, **d: self.queue.append(json.dumps(
            {'id': m['id'], 'type': 'event', 'event': {'type': t, 'data': d}}))
        self.queue.append(json.dumps({'id': m['id'], 'type': 'result', 'success': True}))
        if m.get('start_stage') == 'stt':
            ev('run-start', runner_data={'stt_binary_handler_id': 1})
            ev('stt-end', stt_output={'text': self.text})
            ev('run-end')
        elif m.get('start_stage') == 'intent':
            ev('run-start', tts_output={'url': '/api/tts_proxy/x.mp3'})
            ev('intent-end', intent_output={'conversation_id': 'c1',
                                            'response': {'speech': {'plain': {'speech': self.reply}}}})

    async def recv(self):
        if not self.queue:
            await asyncio.sleep(30)
        return self.queue.pop(0)


def talk(text, context=None, question='', reply='Feito'):
    async def run():
        c = client.HomeAssistantClient()
        c.available_pipelines = []
        c.websocket = FakeHA(text, reply)
        c.audio_url = '/audio-antigo.mp3'
        c._conversation_context, c._original_question = context, question
        assert await c.start_assist_pipeline()
        return c, await c.receive_response(timeout_seconds=5)
    return asyncio.run(run())


class Tests(unittest.TestCase):
    def test_phrases(self):
        for t in BLOCK:
            self.assertTrue(lock_guard.blocked(t), t)
        for t in FREE:
            self.assertFalse(lock_guard.blocked(t), t)

    def test_configured_name_does_not_hide_the_side(self):
        with mock.patch.dict(os.environ, {'ASSISTANT_NAME': 'Zé Maria'}):
            self.assertTrue(lock_guard.blocked('Zé Maria, o esquerdo'))
            self.assertFalse(lock_guard.blocked('Zé Maria, que horas são'))

    def test_same_rules_as_the_server(self):
        """Todo o bloco de regras (constantes e funções), não uma lista escolhida."""
        theirs, ours = server_rules(), vars(lock_guard)
        names = [n for n in theirs['_RULES'] if n != '_GATE']
        self.assertTrue({'_PORTAO', '_VOZ', '_CANCELA', '_ORDEM', '_CONFIRMA', '_gate_phrase'} <= set(names))
        for n in names:
            if not isinstance(theirs[n], types.FunctionType):
                self.assertEqual(theirs[n], ours[n], n)
        # as funções, comparadas no fonte (inclui as que o satélite tiver a mais ou a menos)
        mine = Path(lock_guard.__file__).read_text(encoding='utf-8')
        server = Path(__file__).resolve().parents[1] / 'src/ultron/server/home_assistant_brain.py'

        def block(src):
            src = src[src.index('\n# -- regras da trava de voz'):src.index('\n# -- fim das regras --')]
            return ast.dump(ast.parse(src))
        self.assertEqual(block(server.read_text(encoding='utf-8')), block(mine))

    def test_both_locks_answer_alike(self):
        theirs, phrases = server_rules(), corpus()
        self.assertGreaterEqual(len(phrases), 300)
        long_ago, now = -1e9, time.monotonic()
        for name, aliases in (('', ''), ('Zé Maria', ''), ('Jarvis', 'Jair,Járvis')):
            env = {'ASSISTANT_NAME': name, 'ASSISTANT_WAKE_ALIASES': aliases}
            with mock.patch.dict(os.environ, env):
                differ = []
                for asked in ('', 'Em quantos minutos?', 'Qual portão, o esquerdo?'):
                    for gate in ((long_ago, long_ago), (now, long_ago), (now, now)):
                        for t in phrases + ([f'{name}, o esquerdo', f'{name}, sim'] if name else []):
                            answers = []
                            for state, call in ((theirs['_GATE'], lambda: theirs['blocked'](t, asked) is not None),
                                                (lock_guard._GATE, lambda: lock_guard.blocked(t, asked))):
                                state.update(at=gate[0], ha=gate[1])
                                answers.append(call())
                            if answers[0] != answers[1]:
                                differ.append((t, asked, gate != (long_ago, long_ago), answers))
                self.assertEqual(differ[:8], [], f'{env}: {len(differ)} diferenças (servidor, satélite)')
        lock_guard._GATE.update(at=long_ago, ha=long_ago)

    def test_blocked_speech_never_reaches_the_agent(self):
        for t in BLOCK:
            c, results = talk(t)
            self.assertEqual([m['end_stage'] for m in c.websocket.sent], ['stt'], t)
            self.assertEqual(c.extract_assistant_response(results), lock_guard.REFUSAL)
            self.assertIsNone(c.extract_audio_url(results))

    def test_free_speech_runs_intent_and_tts(self):
        c, results = talk('liga a luz da sala')
        self.assertEqual([(m['start_stage'], m['end_stage']) for m in c.websocket.sent],
                         [('stt', 'stt'), ('intent', 'tts')])
        self.assertEqual(c.websocket.sent[1]['input'], {'text': 'liga a luz da sala'})
        self.assertEqual(c.extract_assistant_response(results), 'Feito')
        self.assertEqual(c.extract_audio_url(results), '/api/tts_proxy/x.mp3')
        self.assertEqual(c._last_conversation_id, 'c1')

    def test_reply_about_a_gate_drops_the_conversation(self):
        for r in ('O portão está aberto. Quer que eu feche?', 'Fecho a porta?', 'A fechadura está aberta',
                  'Garagem aberta, fecho?', 'O cadeado abriu', 'Portões abertos', 'Close the garage door?'):
            self.assertIsNone(talk('como está a casa', reply=r)[0]._last_conversation_id, r)
        for r in ('Feito', 'A importância da reportagem', 'Luz acesa'):
            self.assertEqual(talk('como está a casa', reply=r)[0]._last_conversation_id, 'c1', r)

    def test_yes_to_a_gate_prompt_is_refused(self):
        for q, ctx in (('O portão está aberto, fecho?', 'x'), ('Fecho?', 'close the garage door')):
            c, results = talk('sim', ctx, q)
            self.assertEqual(len(c.websocket.sent), 1)
            self.assertEqual(c.extract_assistant_response(results), lock_guard.REFUSAL)

    def test_gate_prompt_is_not_sent_to_the_ai(self):
        m = conversation_manager.ConversationManager(None, None, None)
        fake = mock.Mock()
        self.assertIsNone(asyncio.run(m._generate_ai_message(fake, 'abra o portão')))
        fake.websocket.send.assert_not_called()

    def test_bind_address(self):
        for v in (None, '', 'sim', '*', 'true'):
            self.assertEqual(shared_config.bind_address(v), '127.0.0.1')
        self.assertEqual(shared_config.bind_address('0.0.0.0'), '0.0.0.0')

    def test_prompt_server_is_local_and_refuses_web_pages(self):
        s = prompt_server.PromptServer(None, 0)
        self.assertTrue(s.start())
        self.addCleanup(s.stop)
        host, port = s.server.server_address
        self.assertEqual(host, '127.0.0.1')
        url = f'http://127.0.0.1:{port}/prompt'
        with self.assertRaises(urllib.error.HTTPError) as e:
            urllib.request.urlopen(urllib.request.Request(
                url, b'{"message":"x"}', {'Origin': 'http://example.com'}), timeout=5)
        self.assertEqual(e.exception.code, 403)
        with urllib.request.urlopen(urllib.request.Request(url, b'{"message":"x"}'), timeout=5) as r:
            self.assertEqual(r.status, 200)


if __name__ == '__main__':
    unittest.main()
