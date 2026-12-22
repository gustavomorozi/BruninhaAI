/** Os nomes dos modelos de voz em uso, como aparecem no quadro Sistema. */
export type ModelosDeVoz = { stt: string; wake: string; tts: string; house_stt?: string };

const limpa = (s: string) => s.replace(/^(stt|tts)\./, '').replace(/_/g, ' ').trim();

/** Quem transforma a fala em texto. */
export function nomeStt(ears: string, m?: ModelosDeVoz | null, ua = navigator.userAgent): string {
  if (ears === 'browser') return /Edg\//.test(ua) ? 'Microsoft · não divulgado' : 'Google · não divulgado';
  if (m?.house_stt) return `${limpa(m.house_stt)} · Home Assistant`;
  return m?.stt ? `Whisper ${m.stt} · neste PC` : 'Neste PC';
}

/** O nome real da voz, como a Microsoft a chama. */
export function nomeTts(voz?: string): string {
  return voz ?? '';
}
