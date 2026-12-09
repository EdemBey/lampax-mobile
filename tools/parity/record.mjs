// Records the real input data of the parity test (see SCHEMA.md) into fixtures/<slug>.json.
//   node tools/parity/record.mjs [slug...]      (no slug: all)
// Needs network, and for Alloha/Turbo LampaX Mobile's helper server on 127.0.0.1:18790
// (adb -s emulator-5558 forward tcp:18790 tcp:46045). Turbo's playlist also needs the helper's human check
// approved (/turbo/status); without it the balancer is skipped. Keys are read at run time, never written.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const root = path.join(here, '..', '..');
const PLUGIN = path.join(root, 'lampa-torbox', 'plugin', 'online_mod.js');
const HELPER = process.env.HELPER || 'http://127.0.0.1:18790';

const TITLES = {
  'one-piece': 37854, 'mushoku-tensei': 94664, 'attack-on-titan': 1429, 'black-clover': 73223,
  'frieren': 209867, 'naruto-shippuden': 31910, 'breaking-bad': 1396
};

const get = async (url, headers) => {
  for (let i = 0; i < 3; i++) {
    try {
      const r = await fetch(url, { headers, signal: AbortSignal.timeout(60000) });
      const t = await r.text();
      try { return JSON.parse(t); } catch { return null; }
    } catch { /* retry */ }
  }
  return null;
};

// ---- the plugin's own code ------------------------------------------------------------------------------------
const pluginSrc = fs.readFileSync(PLUGIN, 'utf8');
const slice = (src, name) => {
  const a = src.search(new RegExp('^[ \\t]*// @module ' + name + '[ \\t]*$', 'm'));
  const b = src.search(new RegExp('^[ \\t]*// @end ' + name + '[ \\t]*$', 'm'));
  if (a < 0 || b < a) throw new Error('module ' + name);
  return src.slice(a, b);
};

// Kodik token: online_mod.js's decodeSecret, run on the ints next to "kodik-api.com" (PluginKeys.kodikToken)
const TOKEN = (() => {
  const a = pluginSrc.indexOf('function salt(input)');
  const b = pluginSrc.indexOf('function checkDebug()');
  const m = /var token = Utils\.decodeSecret\((\[[^\]]*\]), atob\('([^']+)'\)\);\s*var embed = 'https:\/\/kodik-api\.com/.exec(pluginSrc);
  return new Function(pluginSrc.slice(a, b) + `return decodeSecret(${m[1]}, atob('${m[2]}'));`)();
})();

// ---- Lampa's own code (app.min.js) -----------------------------------------------------------------------------
const app = await (await fetch('http://lampa.mx/app.min.js')).text();
const TMDB_KEY = /function key\(\) \{\s*return '([0-9a-f]+)'/.exec(app)[1];
const fn = (name) => {
  const i = app.indexOf('\n  function ' + name + '(');
  return app.slice(i, app.indexOf('\n  }\n', i) + 5);
};
const split = new Function(
  ['ownKeys', '_objectSpread2', '_typeof', '_defineProperty', '_toConsumableArray', '_arrayWithoutHoles', '_iterableToArray',
    '_unsupportedIterableToArray', '_arrayLikeToArray', '_nonIterableSpread', '_createForOfIteratorHelper', 'splitEpisodesIntoSeasons']
    .map(fn).join('') + '\nreturn splitEpisodesIntoSeasons;')();
const countSeasons = (c) => {
  let n = (c.seasons || []).filter((s) => s.episode_count > 0).length;
  if (n > c.number_of_seasons) n = c.number_of_seasons;
  return n;
};

const tmdb = (p, extra = '') => get(`https://api.themoviedb.org/3/${p}${p.includes('?') ? '&' : '?'}api_key=${TMDB_KEY}${extra}`);

// ---- the plugin's `watch` over a Lampa whose network is real ------------------------------------------------------
function Reguest() {
  this.timeout = () => {};
  this.clear = () => {};
  const go = (url, ok, fail, _post, opts) => {
    get(url, opts && opts.headers).then((j) => (j ? ok(j) : fail && fail()));
  };
  this.silent = go;
  this['native'] = go;
}
const store = {};
const Lampa = {
  Reguest,
  TMDB: { api: (p) => 'https://api.themoviedb.org/3/' + p, key: () => TMDB_KEY },
  Utils: { hash: (s) => 'h:' + s, countSeasons, splitEpisodesIntoSeasons: split },
  Storage: { get: (k, d) => (store[k] !== undefined ? store[k] : d === '{}' ? {} : d), set: (k, v) => { store[k] = v; } },
  Api: { seasons: () => {} },
  Lang: { translate: (s) => s },
  Timeline: { filename: () => 'fv', listener: { follow: () => {} }, link: () => ({}), view: () => ({}), update: () => {} },
  Listener: { follow: () => {} }
};
const { animeSkip, skipOf } = new Function('Lampa', slice(pluginSrc, 'skip') + '\nreturn { animeSkip, skipOf };')(Lampa);
const watch = new Function('Lampa', 'animeSkip', 'skipOf', 'window', slice(pluginSrc, 'watch') + '\nreturn watch;')(Lampa, animeSkip, skipOf, {});

// ---- Kodik (online_mod.js kodik(): mergeParts, filtred, kodikPart) -------------------------------------------------
const kodikGet = (q) => get(`https://kodik-api.com/search?token=${TOKEN}&limit=100&${q}`);
const kodikRows = async (shiki) => (await kodikGet(`with_episodes=true&shikimori_id=${shiki}`))?.results || [];

// mergeParts, ~15192: the franchise's parts as one list of seasons
function mergeParts(parts) {
  const items = [];
  let seasons = [];
  const seen = {};
  parts.forEach((part) => {
    const rows = part.results || [];
    if (!rows.length || !part.id || seen[part.id]) return;
    seen[part.id] = true;
    const keys = [];
    rows.forEach((c) => Object.keys(c.seasons || {}).forEach((k) => {
      const s = c.seasons[k];
      if (!keys.includes(k) && s && s.episodes && Object.keys(s.episodes).length) keys.push(k);
    }));
    keys.sort((x, y) => x - y);
    const map = {};
    if (!keys.length) {
      const single = seasons.length + 1;
      seasons.push({ id: single, single: true });
      map.single = single;
    } else {
      keys.forEach((k) => {
        const sid = seasons.length + 1;
        map[k] = sid;
        const merged = { id: sid };
        if (keys.length > 1) merged.kodik_key = k;
        seasons.push(merged);
      });
    }
    rows.forEach((c) => {
      if (!c.link) return;
      const mine = {};
      if (!keys.length) mine[map.single] = { episodes: { 1: c.link } };
      else keys.forEach((k) => {
        const s = c.seasons && c.seasons[k];
        if (s && s.episodes && Object.keys(s.episodes).length) mine[map[k]] = s;
      });
      if (!Object.keys(mine).length) return;
      items.push({ ...c, seasons: mine });
    });
  });
  if (!seasons.length) return null;
  const used = {};
  items.forEach((c) => Object.keys(c.seasons).forEach((k) => { used[k] = true; }));
  seasons = seasons.filter((s) => used[s.id]);
  return seasons.length ? { items, seasons } : null;
}

// filtred(): the first voice's episodes of one season (the one the screen opens on); here the voice that has the most
// episodes in that season, so the list is the fullest one a user can pick
function kodikList(ex, season_id) {
  const by = {};
  const order = [];
  ex.items.forEach((c) => {
    if (!(c.seasons && c.seasons[season_id]) || !c.translation) return;
    const v = by[c.translation.id] || (by[c.translation.id] = { c, eps: {} });
    if (v.c === c) order.push(c.translation.id);
    Object.keys(c.seasons[season_id].episodes || {}).forEach((e) => { v.eps[e] = true; });
  });
  let best = null;
  Object.keys(by).forEach((id) => {
    if (!best || Object.keys(by[id].eps).length > Object.keys(by[best].eps).length) best = id;
  });
  if (!best) return null;
  const eps = Object.keys(by[best].eps).map(Number).filter((n) => n >= 0).sort((a, b) => a - b);
  return { episodes: eps, shiki: by[best].c.shikimori_id || '' };
}

async function recordKodik(card, kp, imdb, order) {
  let ex = null;
  let merged = false;
  if (order.ids) {
    const parts = [];
    for (const id of order.ids) parts.push({ id, results: id ? await kodikRows(id) : [] });
    ex = mergeParts(parts);
    merged = !!ex;
  }
  if (!ex) {
    // kodik_search_usual, simplified: the first title the kp/imdb search names, then its rows (extractData)
    const first = (await kodikGet(`kinopoisk_id=${kp}`))?.results?.[0] || (imdb && (await kodikGet(`imdb_id=${imdb}`))?.results?.[0]);
    if (!first) return null;
    const rows = (await kodikRows(first.shikimori_id)).filter((c) => c.title === first.title);
    const seasons = [];
    rows.forEach((c) => Object.keys(c.seasons || {}).forEach((id) => {
      if (!seasons.some((s) => s.id === id)) seasons.push({ id });
    }));
    seasons.sort((a, b) => a.id - b.id);
    if (!seasons.length) return null;
    ex = { items: rows, seasons };
  }
  const lists = [];
  ex.seasons.forEach((s) => {
    const l = kodikList(ex, s.id);
    if (!l) return;
    lists.push({
      season: '' + s.id, episodes: l.episodes, src: l.shiki ? 'shiki:' + l.shiki : '', part: merged, span: null
    });
  });
  const out = { name: 'kodik', seasons: ex.seasons.length, lists };
  if (merged) {
    out.kodik = {
      seasons: ex.seasons.map((s) => {
        const o = { id: s.id, single: !!s.single };
        if (s.kodik_key !== undefined) o.kodik_key = s.kodik_key;
        return o;
      }),
      // one item per shikimori id with the union of its episodes: kodikPart reads nothing else
      items: Object.values(ex.items.reduce((acc, c) => {
        if (!c.shikimori_id) return acc;
        const it = acc[c.shikimori_id] || (acc[c.shikimori_id] = { shikimori_id: String(c.shikimori_id), seasons: {} });
        Object.keys(c.seasons).forEach((sid) => {
          const e = (it.seasons[sid] || (it.seasons[sid] = { episodes: {} })).episodes;
          Object.keys(c.seasons[sid].episodes || {}).forEach((n) => { e[n] = 1; });
        });
        return acc;
      }, {}))
    };
  }
  return out;
}

// ---- Alloha and Turbo through the helper ---------------------------------------------------------------------------
async function helperSearch(kp, imdb) {
  const data = (await get(`${HELPER}/search?${kp ? 'kinopoisk=' + kp : 'imdb=' + imdb}`))?.data || [];
  return data;
}

async function recordAlloha(data) {
  const iframe = data.find((x) => x.type === 'Alloha')?.iframeUrl;
  if (!iframe) return null;
  const pl = await get(`${HELPER}/tracks?url=${encodeURIComponent(iframe)}`);
  if (!pl || pl.type !== 'serial' || !pl.all) return null;
  const nums = Object.keys(pl.all).sort((a, b) => a - b);
  const lists = [];
  nums.forEach((sn) => {
    const by = {};
    const season = pl.all[sn] || {};
    for (const e in season) { // an array season: the index is the episode
      Object.keys(season[e] || {}).forEach((v) => (by[v] = by[v] || []).push(parseInt(e, 10)));
    }
    const best = Object.keys(by).sort((a, b) => by[b].length - by[a].length)[0];
    if (best) lists.push({ season: sn, episodes: by[best].filter((n) => n >= 0).sort((a, b) => a - b), src: '', part: false, span: null });
  });
  return lists.length ? { name: 'alloha', seasons: nums.length, lists } : null;
}

async function recordTurbo(data) {
  const embed = data.find((x) => x.type === 'Turbo')?.iframeUrl;
  if (!embed) return null;
  const res = await get(`${HELPER}/turbo/playlist?url=${encodeURIComponent(embed)}`);
  if (!res || !res.file || !res.file.length) return { skipped: res && res.verify ? 'turbo needs the helper\'s human check (/turbo/status approved:false)' : 'no playlist' };
  const file = res.file;
  const node = ((file[0] || {}).folder || [])[0] || {};
  if (!node.folder) return { skipped: 'a film, not a series' };
  // turbo(): episodeNum, seasonSpan
  const epNum = (ep, i) => { const m = String(ep.title || '').match(/(\d+)/); return m ? parseInt(m[1], 10) : i + 1; };
  const span = file.map((s) => {
    const n = ((s && s.folder) || []).map(epNum);
    return n.length ? [Math.min(...n), Math.max(...n)] : null;
  });
  const lists = [];
  file.forEach((s, si) => {
    const by = {};
    ((s && s.folder) || []).forEach((ep, i) => (ep.folder || []).forEach((v) => (by[v.title] = by[v.title] || []).push(epNum(ep, i))));
    const best = Object.keys(by).sort((a, b) => by[b].length - by[a].length)[0];
    if (best) lists.push({ season: '' + (si + 1), episodes: by[best], src: '', part: false, span });
  });
  return { name: 'turbo', seasons: file.length, lists };
}

// ---- one title ----------------------------------------------------------------------------------------------------
async function record(slug, id) {
  const miss = [];
  const tv = await tmdb(`tv/${id}`, '&language=ru');
  const ext = await tmdb(`tv/${id}/external_ids`);
  const card = {
    ...tv, source: 'tmdb', original_title: tv.original_name, // Lampa's tv card: original_title = original_name
    imdb_id: ext && ext.imdb_id
  };
  const seasons = (tv.seasons || []).map((s) => ({ season_number: s.season_number, episode_count: s.episode_count }));

  let splits = null;
  if (countSeasons(card) === 1) {
    const s1 = await tmdb(`tv/${id}/season/1`);
    const parts = split(s1 && s1.episodes);
    splits = {};
    Object.keys(parts).forEach((k) => { splits[k] = parts[k].length; });
  }

  const anime = animeSkip.isAnime(card);

  // Kinopoisk id: Kodik (by imdb id), then Alloha's helper search names no id, so Kodik is the source; none for non-anime
  let kp = ((await kodikGet(`imdb_id=${card.imdb_id}`))?.results || []).map((r) => r.kinopoisk_id).find(Boolean) || process.env['KP_' + id] || '';
  if (kp) card.kinopoisk_id = String(kp);
  else miss.push('no kinopoisk id');

  // the YummyAnime viewing order (what yummyani.js puts on the card as yani_order_urls) and the parts' shikimori ids
  const order = { ids: null };
  if (anime && kp) {
    const yani = (p) => get('https://api.yani.tv' + p, { Lang: 'ru' }).then((j) => j && j.response);
    const first = ((await yani(`/anime?limit=1&kp_ids=${kp}`)) || [])[0];
    const full = first && (await yani(`/anime/${first.anime_url}?need_videos=false`));
    if (full && full.viewing_order && full.viewing_order.length > 1) {
      card.yani_order_urls = full.viewing_order.map((v) => v.anime_url);
      order.ids = [];
      for (const u of card.yani_order_urls) {
        const a = await yani(`/anime/${u}?need_videos=false`);
        order.ids.push(a && a.remote_ids && a.remote_ids.shikimori_id || undefined);
      }
    }
  }

  let alt = null;
  if (anime) {
    await new Promise((r) => watch.alt(card, r));
    const a = watch.altOf(card);
    if (a) alt = { y: a.y, ys: a.ys, g: a.g, a: a.a };
    if (!a || !a.y) miss.push('alt.y empty');
  }

  const balancers = [];
  const kodik = anime || kp ? await recordKodik(card, kp, card.imdb_id, order) : null;
  if (kodik) balancers.push(kodik); else miss.push('kodik: nothing');
  const found = (kp || card.imdb_id) ? await helperSearch(kp, card.imdb_id) : [];
  const alloha = await recordAlloha(found);
  if (alloha) balancers.push(alloha); else miss.push('alloha: nothing');
  const turbo = await recordTurbo(found);
  if (turbo && turbo.name) balancers.push(turbo); else miss.push('turbo: ' + (turbo ? turbo.skipped : 'nothing'));

  // arms: what arm() asks for a merged Kodik franchise (MAL id = shikimori id), as {d, s} or the unmapped answer
  const arms = {};
  if (kodik && kodik.kodik) {
    for (const it of kodik.kodik.items) {
      const r = await get(`https://arm.haglund.dev/api/v2/ids?source=myanimelist&id=${it.shikimori_id}`);
      const d = r && +r.themoviedb || 0;
      arms[it.shikimori_id] = d ? { d, s: +r['themoviedb-season'] || 0 } : { d: 0, s: 0, e: true, u: true };
    }
  }

  const fixture = {
    title: tv.name,
    card: {
      id: tv.id, source: 'tmdb', original_title: card.original_title, original_name: tv.original_name,
      number_of_seasons: tv.number_of_seasons, seasons
    },
    splits, anime, alt, arms, balancers
  };
  fs.writeFileSync(path.join(here, 'fixtures', slug + '.json'), JSON.stringify(fixture) + '\n');
  console.log(slug, 'ok:', balancers.map((b) => b.name + '(' + b.seasons + ')').join(' '), '| missing:', miss.join('; ') || '-');
}

fs.mkdirSync(path.join(here, 'fixtures'), { recursive: true });
const want = process.argv.slice(2);
for (const [slug, id] of Object.entries(TITLES)) if (!want.length || want.includes(slug)) await record(slug, id);
