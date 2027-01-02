// Gera public/tracos.json: os contornos do conjunto Lucide (ISC) que viram hologramas.
// Rodar de novo só ao atualizar o lucide-react:  node scripts/gera-tracos.mjs
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

const pasta = path.resolve('node_modules/lucide-react/dist/esm/icons');
// setas, alinhamentos e partes de tela não representam assunto nenhum
const FORA = /^(a-arrow|align-|arrow|between-|chevron|chevrons-|circle-(?!gauge|parking|user|help|dollar|percent)|corner-|diamond-|fold-|git-|grid-|grip|indent|layout-|list-(?!music|todo|checks|video)|move|octagon-|panel|ratio|rectangle-|separator|square-(?!parking|user)|text-|unfold|zoom-|a-large|case-|case|decimals|heading|letter-|mouse-pointer|pilcrow|scan$|stretch|table-|ungroup|wrap-|align)/;
const n = (v) => +(+v).toFixed(2);
const forma = {
  path: (a) => a.d,
  line: (a) => `M${a.x1} ${a.y1}L${a.x2} ${a.y2}`,
  polyline: (a) => 'M' + a.points.trim(),
  polygon: (a) => 'M' + a.points.trim() + 'Z',
  circle: (a) => elipse(+a.cx, +a.cy, +a.r, +a.r),
  ellipse: (a) => elipse(+a.cx, +a.cy, +a.rx, +a.ry),
  rect: (a) => {
    const x = +(a.x ?? 0), y = +(a.y ?? 0), w = +a.width, h = +a.height, r = Math.min(+(a.rx ?? a.ry ?? 0), w / 2, h / 2);
    return r ? `M${n(x + r)} ${y}H${n(x + w - r)}A${r} ${r} 0 0 1 ${n(x + w)} ${n(y + r)}V${n(y + h - r)}A${r} ${r} 0 0 1 ${n(x + w - r)} ${n(y + h)}H${n(x + r)}A${r} ${r} 0 0 1 ${x} ${n(y + h - r)}V${n(y + r)}A${r} ${r} 0 0 1 ${n(x + r)} ${y}Z` : `M${x} ${y}H${n(x + w)}V${n(y + h)}H${x}Z`;
  },
};
const elipse = (x, y, a, b) => `M${n(x - a)} ${y}A${a} ${b} 0 1 1 ${n(x + a)} ${y}A${a} ${b} 0 1 1 ${n(x - a)} ${y}Z`;
const sai = {};
for (const f of fs.readdirSync(pasta).filter((f) => f.endsWith('.mjs')).sort()) {
  const { __iconData: d } = await import(pathToFileURL(path.join(pasta, f)));
  if (!d || FORA.test(d.name) || d.name in sai) continue;
  sai[d.name] = d.node.map(([t, a]) => { if (!forma[t]) throw new Error(`${d.name}: ${t}`); return forma[t](a); });
}
fs.writeFileSync('public/tracos.json', JSON.stringify(sai));
console.log(Object.keys(sai).length, 'desenhos', (fs.statSync('public/tracos.json').size / 1024).toFixed(0), 'KB');
