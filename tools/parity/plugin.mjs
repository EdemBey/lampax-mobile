// Plugin side: each fixture through watch.hashOf of online_mod.js. Usage: node plugin.mjs fixture.json...  -> JSON on stdout.
import { readFileSync } from 'node:fs';
import { read, slice } from '../../lampa-torbox/tools/_slice.mjs';

// PLUGIN_SRC: another copy of online_mod.js (a working copy ahead of the submodule); default the submodule's
const src = process.env.PLUGIN_SRC ? readFileSync(process.env.PLUGIN_SRC, 'utf8') : read('online_mod.js');
const code = slice(src, 'watch');

function load(fx, noArms) {
  const store = {};
  // the plugin keeps these where watch-stores reads them
  const id = (fx.card.source && fx.card.source != 'cub' ? fx.card.source : 'tmdb') + '_' + fx.card.id;
  if (fx.splits) store.online_mod_watch_split = { [id]: fx.splits };
  if (fx.alt) store.online_mod_watch_alt = { [id]: fx.alt };
  store.online_mod_watch_arm = {};
  for (const [mal, a] of Object.entries(noArms ? {} : fx.arms || {})) store.online_mod_watch_arm['m' + mal] = { t: Date.now(), ...a, e: a.e ? 1 : 0, u: a.u ? 1 : 0 };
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

// every TMDB episode as the screens pin it: a split card by Lampa's parts, else the card's seasons
function pins(fx) {
  const n = fx.card.seasons.filter((x) => x.episode_count > 0).length;
  const one = (fx.card.number_of_seasons ? Math.min(n, fx.card.number_of_seasons) : n) === 1; // Lampa.Utils.countSeasons
  const out = [];
  if (fx.splits && one) for (const [s, n] of Object.entries(fx.splits)) for (let e = 1; e <= n; e++) out.push([+s, e]);
  else for (const s of fx.card.seasons) if (s.season_number > 0) for (let e = 1; e <= s.episode_count; e++) out.push([s.season_number, e]);
  return out;
}

// the fixture's lists placed by hashOf, as {season, episode, element} rows in fixture order
function placed(fx, watch, b) {
  const card = { ...fx.card };
  const rows = [];
  const l1 = [];
  b.lists.forEach((list) => {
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
      l1.push({ title: fx.title, balancer: b.name, list: list.season, episode: el.episode, place: el.watch_place || null, pending: !!el.watch_pending });
      rows.push({ item: [el.season, el.episode], element: el });
    }
  });
  return { card, rows, l1 };
}

const out = { l1: [], l2: [], l2na: [], l2raw: [] };
for (const file of process.argv.slice(2)) {
  const fx = JSON.parse(readFileSync(file, 'utf8'));
  for (const noArms of [false, true]) {
    const watch = load(fx, noArms);
    for (const b of fx.balancers) {
      const { card, rows, l1 } = placed(fx, watch, b);
      if (!noArms) out.l1.push(...l1);
      for (const [season, episode] of pins(fx)) {
        // the screens count a run-on season from 1; places are TMDB's numbers (watch.tmdb, as at the plugin's line 1435)
        const t = watch.tmdb(watch.altOf(card), { season, episode }, watch.counts(card));
        const item = watch.pinRow({ season: t.season, episode: t.episode }, rows, card);
        if (!noArms) out.l2raw.push({ title: fx.title, balancer: b.name, pin: [season, episode], source: watch.pinRow({ season, episode }, rows, card) || null });
        (noArms ? out.l2na : out.l2).push({ title: fx.title, balancer: b.name, pin: [season, episode], source: item || null });
      }
    }
  }
}
console.log(JSON.stringify(out));
