"""O WebSocket local só aceita a janela do satélite e a ponte: python test_animation_origin.py"""
import asyncio
import logging
import os
import sys
import types
import unittest

import websockets

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
# Sem os pacotes de áudio.
sys.modules['utils'] = types.SimpleNamespace(setup_logger=lambda: logging.getLogger('teste'))
sys.modules['i18n'] = types.SimpleNamespace()
sys.modules.setdefault('numpy', types.SimpleNamespace(ndarray=object))
logging.disable(logging.CRITICAL)

import animation_server  # noqa: E402


class TestOrigin(unittest.IsolatedAsyncioTestCase):
    async def test_only_own_window_and_bridge(self):
        s = animation_server.AnimationServer(animation_server._free_port())
        fired = []
        s.voice_command_callback = lambda: fired.append(1)
        await s._start_websocket_server()

        async def activate(origin):
            async with websockets.connect(f'ws://localhost:{s.port}', origin=origin) as w:
                await w.recv()
                await w.send('{"type":"activate_voice_command"}')
                await w.send('{"type":"ping"}')
                await w.recv()

        try:
            await activate(None)  # a ponte
            await activate(f'http://127.0.0.1:{s.window_port}')
            self.assertEqual(len(fired), 2)
            for bad in ('https://example.com', 'null', 'file://', 'http://localhost:5173',
                        f'http://127.0.0.1:{s.window_port}.example.com'):
                with self.assertRaises(websockets.exceptions.InvalidHandshake, msg=bad):
                    await activate(bad)
            self.assertEqual(len(fired), 2)
        finally:
            s.server.close()
            await s.server.wait_closed()


if __name__ == '__main__':
    unittest.main()
