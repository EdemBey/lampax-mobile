// Plugin side: each fixture through watch.hashOf of online_mod.js. Usage: node plugin.mjs fixture.json...  -> JSON on stdout.
import { readFileSync } from 'node:fs';
import { read, slice } from '../../lampa-torbox/tools/_slice.mjs';

const src = read('online_mod.js');
const code = slice(src, 'watch');

function load(fx) {
  const store = {};
  // the plugin keeps these where watch-stores reads them
  const id = (fx.card.source && fx.card.source != 'cub' ? fx.card.source : 'tmdb') + '_' + fx.card.id;
  if (fx.splits) store.online_mod_watch_split = { [id]: fx.splits };
  if (fx.alt) store.online_mod_watch_alt = { [id]: fx.alt };
  store.online_mod_watch_arm = {};
  for (const [mal, a] of Object.entries(fx.arms || {})) store.online_mod_watch_arm['m' + mal] = { t: Date.now(), ...a, e: a.e ? 1 : 0, u: a.u ? 1 : 0 };
  const Lampa = {
    Utils: {
      hash: (s) => 'h:' + s,
      countSeasons: (c) => {
        const n = (c.seasons || []).filter((s) => s.episode_count > 0).length;
        return c.number_of_seasons ? Math.min(n, c.number_of_seasons) : n;
      }
    },
    Storage: {
      get: (k, d) => (store[k] !== undefined ? store[k] : (d === '{}' ? {} : d)),
      set: (k, v) => { store[k] = v; },
      cache: (k, ttl, def) => (store[k] !== undefined ? store[k] : (def || {}))
    },
    Timeline: { filename: () => 'fv', listener: { follow: () => {} } },
    Listener: { follow: () => {} }
  };
  const animeSkip = { isAnime: () => !!fx.anime, get: () => {} };
  const watch = new Function('Lampa', 'animeSkip', 'skipOf', 'window', code + '\nreturn watch;')(Lampa, animeSkip, () => null, {});
  // hashOf starts fetches for what it cannot prove; the fixture is all the data there is
  watch.alt = () => {};
  watch.arm = () => {};
  return watch;
}

const out = [];
for (const file of process.argv.slice(2)) {
  const fx = JSON.parse(readFileSync(file, 'utf8'));
  const watch = load(fx);
  const card = { ...fx.card };
  for (const b of fx.balancers) {
    b.lists.forEach((list) => {
      // a merged Kodik season id ("s1") numbers the list's elements by its digits
      const season = typeof list.season == 'number' ? list.season : +String(list.season).match(/\d+/)[0];
      const items = list.episodes.map((episode) => ({
        season, episode,
        watch_info: {
          src: list.src,
          part: list.part ? () => watch.kodikPart(b.kodik.seasons, b.kodik.items, (fx.alt && fx.alt.ys) || 0, list.season) : undefined,
          span: list.span
        }
      }));
      for (const el of items) {
        watch.hashOf(card, b.name, el, items, b.seasons);
        out.push({ title: fx.title, balancer: b.name, list: list.season, episode: el.episode, place: el.watch_place || null, pending: !!el.watch_pending });
      }
    });
  }
}
console.log(JSON.stringify(out));
