"""Testes com o STT simulado. Uso: python teste_confere.py"""
import os, tempfile, threading, time, unittest
import confere_palavra as c

PCM = b'\0\0' * 1600


class Base(unittest.TestCase):
    def monta(self, modo, stt, limite=0.3):
        self.avisos, self.logs = [], []
        return c.Conferidor(modo, stt, c.lista_palavras('ALEXA'), self.avisos.append,
                            lambda *a: self.logs.append(' '.join(map(str, a))), limite)

    def roda(self, modo, stt):
        k = self.monta(modo, stt)
        ja = k.disparo(PCM, 0.9)
        k.fila.join()
        return ja


def erro(wav):
    raise OSError('Bearer segredo')


def lento(wav):
    time.sleep(1)
    return 'nada'


class Testes(Base):
    def test_palavra(self):
        p = c.lista_palavras('ALEXA')
        for t in ('Alexa.', 'ALÉXIA, acende', 'a lexa', 'Alekssa', 'ei Aleixa!'):
            self.assertTrue(c.tem_palavra(t, p), t)
        for t in ('Alex', 'Alexandre chegou', 'Alexandra', 'a lexicologia', ''):
            self.assertFalse(c.tem_palavra(t, p), t)
        self.assertEqual(c.lista_palavras('hey_jarvis'), ['hey jarvis'])
        self.assertEqual(c.lista_palavras('alexa', 'Bruninha, Bru '), ['bruninha', 'bru'])

    def test_bloqueia_achou(self):
        self.assertFalse(self.roda('bloqueia', lambda w: 'Alexa'))
        self.assertEqual(self.avisos, [0.9])

    def test_bloqueia_nao_achou(self):
        self.roda('bloqueia', lambda w: 'boa noite')
        self.assertEqual(self.avisos, [])
        self.assertTrue(any('BLOQUEADO' in x for x in self.logs))

    def test_bloqueia_erro_dispara_sem_vazar(self):
        self.roda('bloqueia', erro)
        self.assertEqual(self.avisos, [0.9])
        self.assertNotIn('segredo', ' '.join(self.logs))

    def test_bloqueia_lento_dispara_no_limite(self):
        k = self.monta('bloqueia', lento)
        t = time.time()
        k.disparo(PCM, 0.9)
        self.assertLess(time.time() - t, 0.1)
        k.fila.join()
        self.assertEqual(self.avisos, [0.9])
        self.assertLess(time.time() - t, 0.8)

    def test_log(self):
        self.assertTrue(self.roda('log', lambda w: 'x' * 100))
        self.assertEqual(self.avisos, [])
        self.assertTrue(self.logs[0].startswith("confere nao '" + 'x' * 60 + "' "))

    def test_fila_cheia_nao_trava(self):
        solta = threading.Event()
        k = self.monta('bloqueia', lambda w: solta.wait(2) and 'Alexa', limite=5)
        k.disparo(PCM, 0.9)
        time.sleep(0.1)
        k.disparo(PCM, 0.9)
        t = time.time()
        self.assertTrue(k.disparo(PCM, 0.9))
        self.assertLess(time.time() - t, 0.1)
        solta.set()
        k.fila.join()

    def test_off_e_token(self):
        self.assertIsNone(c.cria('ALEXA', None, None, env={}))
        with tempfile.TemporaryDirectory() as d:
            f = os.path.join(d, '.env')
            with open(f, 'w') as h:
                h.write('X=1\nHOME_ASSISTANT_TOKEN="abc"\n')
            self.assertEqual(c.le_token(f), 'abc')


if __name__ == '__main__':
    unittest.main()
