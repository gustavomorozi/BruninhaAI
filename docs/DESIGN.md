# Design e UX do BruninhaAI

Identidade mantida: cores principais, orbe e disposição são as do Ultron. Linhas citadas valem para o estado do
código em que este texto foi escrito (`frontend/src/pages/UltronPage.tsx` abreviado como `UP`).

## Primeiro uso

`frontend/src/components/onboarding/Boasvindas.tsx` — 5 passos (nome, cor, microfone, casa, pronto).

- Props: `product_name`, `name`, `onFinish()`. Função `boasvindasConcluida()` (chave `assistente.boasvindas`).
- É um `<dialog>` modal: foco preso, Esc pula, Espaço/Esc não vazam para os atalhos da tela de voz.
- Onde montar (`UP`):
  - `const [boas, setBoas] = useState(() => !onPhone() && !boasvindasConcluida());`
  - junto do tour (UP:1803), dentro do `div.jv`:
    `{boas && <Boasvindas product_name={PRODUTO} name={NOME} onFinish={() => setBoas(false)} />}` e o tour passa a
    `{!boas && tour !== null && ...}`;
  - nos efeitos do microfone (UP:1272-1320), tratar `boas || tour !== null` como "tour aberto", para o microfone só
    ligar depois.

## Modo leve (`<html data-leve="1">`)

O CSS está no fim de `frontend/src/index.css`. Falta quem ligue o atributo; sugestão em `main.tsx`:

```ts
const salvo = localStorage.getItem('assistente.leve'); // '1' | '0' | null
if (salvo === '1' || (salvo === null && navigator.hardwareConcurrency <= 4)) document.documentElement.dataset.leve = '1';
```

### O que custa caro na tela de voz

| Efeito | Onde | No modo leve |
|---|---|---|
| `drop-shadow` em 5 anéis SVG girando | UP, `.jv-rings` | desligado; só o arco de "pensando" gira |
| `backdrop-filter: blur` em painéis, barra e botões da visão | UP, `.jv-panel`, `.jv-bar`; VisionMode | desligado |
| Canvas do orbe a até 2x DPR, 60 qps | UP, laço "VAD + spectrum" | 36% dos pixels (CSS); os 60 qps continuam (JS) |
| Sombra interna animada em tela cheia | VisionMode, `.jv-vis::after` | borda parada |
| Grade mascarada, `drop-shadow` em medidores, brilhos | UP | desligados |
| Orbe neural WebGL2 (96 mil grãos + 2 desfoques) | `lib/neuralOrb.ts` | **só JS**: forçar `orb: 'classic'` |
| Humanoide em iframe | UP, `.jv-humanoid` | **só JS**: não carregar |
| Rastreio de mãos e objetos a 15 qps | `components/VisionMode.tsx` | **só JS**: começar com gestos desligados |
| Gravador com `ScriptProcessor` na thread principal | UP:1180 | **só JS** |

## As 10 maiores fricções

| # | Onde | Fricção | Proposta |
|---|---|---|---|
| 1 | UP:270-272, UP:1803 | Primeiro uso abre um tour de 6 etapas, com gravação de voz, antes de qualquer conversa. | Mostrar Boasvindas; o tour vira opção em Configurações. |
| 2 | UP:1125, UP:1150 | Fala sem o nome é descartada sem aviso; parece que o microfone não funciona. | Sinal discreto "ouvi, mas não me chamou" (sem guardar nem mostrar a frase). |
| 3 | UP:1461 | O estado de escuta é só um texto pequeno; não há como saber de longe se está ouvindo. | Indicador fixo de microfone ligado e frase de exemplo com `NOME` em espera. |
| 4 | UP:1261-1263 | Esc encerra o microfone e sai da tela de voz sem confirmar. | Esc só fecha painéis ou interrompe a fala; sair pelo botão. |
| 5 | UP:1255 | Espaço em um botão focado não aciona o botão: liga o microfone. | Ignorar o atalho quando o alvo for `button` ou `a`. |
| 6 | UP:2459-2462 | Abaixo de 1024 px o painel da direita (sistema, atividade) e o relógio somem sem alternativa. | Botão que abra o painel como gaveta. |
| 7 | UP:2348, UP:2370 | Textos de 8 e 9 px, ilegíveis em tela de 12 polegadas. | Mínimo de 11 px. |
| 8 | `components/UltronTour.tsx:35-60` | O tour ainda fala "Ultron" e ensina a chamar esse nome. | Usar `NOME` de `lib/marca.ts`. |
| 9 | `lib/marca.ts:2-3`, UP:92 | O nome é fixo no código (o instalador não o muda) e o usuário é tratado por "sir". | Ler o nome da configuração do instalador; padrão de `callMe` vazio. |
| 10 | `components/Layout.tsx:44-55` | "Não foi possível conectar ao backend" só oferece trocar a URL. | Botão "Tentar de novo" e dizer como iniciar o servidor. |

## Acessibilidade

Feito em `index.css`: textos secundários e de estado com contraste AA, foco visível, `prefers-reduced-motion`,
alvos de 44 px em toque, orbe menor em telas baixas.

Pendente, porque mexeria nas cores principais:

- Destaque do tema claro `#0891b2` sobre branco: 3,68:1 (AA pede 4,5:1 em texto pequeno).
- Branco sobre o vermelho das pílulas ativas (UP:2288): 3,75:1. Texto escuro resolveria.
