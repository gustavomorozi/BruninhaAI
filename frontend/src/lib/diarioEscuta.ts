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
