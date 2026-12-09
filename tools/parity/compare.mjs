// Compares the plugin's and the native's output per element (level 1) and per pinned TMDB episode (level 2).
// Usage: node compare.mjs plugin.json native.json
import { readFileSync } from 'node:fs';
const [p, n] = process.argv.slice(2).map((f) => JSON.parse(readFileSync(f, 'utf8')));
const titles = new Set(p.l1.map((r) => r.title));
let bad = 0;
const show1 = (r) => r ? JSON.stringify(r.place) + (r.pending ? ' pending' : '') : 'missing';
for (let i = 0; i < Math.max(p.l1.length, n.l1.length); i++) {
  const a = p.l1[i], b = n.l1[i], r = a || b;
  if (a && b && a.title === b.title && a.balancer === b.balancer && a.list === b.list && a.episode === b.episode && show1(a) === show1(b)) continue;
  bad++;
  console.log(`DIFF L1 ${r.title} | ${r.balancer} | list ${r.list} | episode ${r.episode} | plugin ${show1(a)} | native ${show1(b)}`);
}
console.log(`level 1: ${p.l1.length - bad} elements agree in ${titles.size} titles` + (bad ? `, ${bad} differ` : ''));
// native's sourceOf passes no arm answers: "arms-only" marks a difference that goes when the plugin is placed without them too
const show2 = (r) => r ? JSON.stringify(r.source) : 'missing';
let bad2 = 0, armsOnly = 0;
for (let i = 0; i < Math.max(p.l2.length, n.l2.length); i++) {
  const a = p.l2[i], b = n.l2[i], na = p.l2na[i], r = a || b;
  if (a && b && a.title === b.title && a.balancer === b.balancer && String(a.pin) === String(b.pin) && show2(a) === show2(b)) continue;
  bad2++;
  const only = na && b && show2(na) === show2(b);
  if (only) armsOnly++;
  console.log(`DIFF L2 ${r.title} | ${r.balancer} | pin ${r.pin} | plugin ${show2(a)} | plugin without arms ${show2(na)} | native ${show2(b)}${only ? ' | arms only' : ''}`);
}
console.log(`level 2: ${p.l2.length - bad2} pins agree` + (bad2 ? `, ${bad2} differ (${armsOnly} only by arms)` : ''));
const raw = p.l2raw.filter((r, i) => show2(r) !== show2(n.l2[i])).length;
console.log(`(plugin's pinRow on the unconverted pin: ${raw} differ)`);
process.exit(bad || bad2 ? 1 : 0);
