"""Uso: python test_shared_config.py"""
import os
import tempfile
import unittest
from unittest import mock

import shared_config as c


class Tests(unittest.TestCase):
    def setUp(self):
        d = tempfile.TemporaryDirectory()
        self.addCleanup(d.cleanup)
        env = {k: v for k, v in os.environ.items()
               if not k.startswith(('HOME_ASSISTANT_', 'ASSISTANT_', 'XDG_'))}
        env['OPENJARVIS_HOME'] = d.name
        p = mock.patch.dict(os.environ, env, clear=True)
        p.start()
        self.addCleanup(p.stop)

    def write(self, text):
        c.keys_file().write_text(text, encoding='utf-8')

    def test_missing_file(self):
        self.assertIsNone(c.fallback('HA_HOST'))
        self.assertTrue(c.uses_tls('casa.example.com'))
        self.assertFalse(c.uses_tls('localhost:8123'))

    def test_values(self):
        self.write('# x\nHOME_ASSISTANT_URL=http://homeassistant.local:8123\n'
                   'HOME_ASSISTANT_TOKEN=abc=\nASSISTANT_NAME=Zé Maria\n')
        self.assertEqual(c.fallback('HA_HOST'), 'homeassistant.local:8123')
        self.assertEqual(c.fallback('HA_TOKEN'), 'abc=')
        self.assertEqual(c.fallback('ASSISTANT_NAME'), 'Zé Maria')
        self.assertIsNone(c.fallback('HA_VAD_MODE'))
        self.assertFalse(c.uses_tls('homeassistant.local:8123'))
        self.assertTrue(c.uses_tls('outro.example.com'))

    def test_https_on_lan(self):
        self.write('HOME_ASSISTANT_URL=https://10.0.0.5:8123\n')  # fixo-ok: teste
        self.assertTrue(c.uses_tls('10.0.0.5:8123'))  # fixo-ok: teste


if __name__ == '__main__':
    unittest.main()
