// Compares the plugin's and the native's output element by element. Usage: node compare.mjs plugin.json native.json
import { readFileSync } from 'node:fs';
const [p, n] = process.argv.slice(2).map((f) => JSON.parse(readFileSync(f, 'utf8')));
const titles = new Set(p.map((r) => r.title));
const show = (r) => r ? JSON.stringify(r.place) + (r.pending ? ' pending' : '') : 'missing';
let bad = 0;
for (let i = 0; i < Math.max(p.length, n.length); i++) {
  const a = p[i], b = n[i], r = a || b;
  if (a && b && a.title === b.title && a.balancer === b.balancer && a.list === b.list && a.episode === b.episode && show(a) === show(b)) continue;
  bad++;
  console.log(`DIFF ${r.title} | ${r.balancer} | list ${r.list} | episode ${r.episode} | plugin ${show(a)} | native ${show(b)}`);
}
if (bad) { console.log(`${bad} of ${p.length} elements differ`); process.exit(1); }
console.log(`${p.length} elements agree in ${titles.size} titles`);
