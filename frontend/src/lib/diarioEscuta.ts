import { authHeaders } from './api';
import { hub } from './phone';

/** Conta ao servidor por que uma fala foi aceita ou ignorada; ele só grava se a opção estiver ligada. */
export function anotaEscuta(dados: Record<string, string | number>): void {
  void fetch(`${hub()}/v1/ultron/diario`, {
    method: 'POST',
    headers: authHeaders({ 'Content-Type': 'application/json' }),
    body: JSON.stringify(dados),
  }).catch(() => undefined);
}

export type Trecho = { pcm: Int16Array<ArrayBuffer>; rate: number };

/** Copia um pedaço do buffer circular do microfone (o começo pode já ter sido sobrescrito). */
export function recorta(ring: { buf: Float32Array; rate: number }, de: number, ate: number): Trecho {
  const inicio = Math.floor(Math.max(de, ate - ring.buf.length, 0));
  const pcm = new Int16Array(Math.max(0, Math.floor(ate) - inicio));
  for (let i = 0; i < pcm.length; i++) pcm[i] = Math.max(-1, Math.min(1, ring.buf[(inicio + i) % ring.buf.length])) * 32767;
  return { pcm, rate: ring.rate };
}

/** Manda a gravação da fala anotada; o servidor só guarda se a opção estiver ligada. */
export function gravaVoz(evento: string, t: Trecho | null): void {
  if (!t?.pcm.length) return;
  void fetch(`${hub()}/v1/ultron/diario/voz?rate=${Math.round(t.rate)}&evento=${evento}`, {
    method: 'POST',
    headers: authHeaders({ 'Content-Type': 'application/octet-stream' }),
    body: t.pcm,
  }).catch(() => undefined);
}
