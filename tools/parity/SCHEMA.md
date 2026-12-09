# Parity fixtures

One JSON file per title in `fixtures/<slug>.json`: the real data a series' episodes are placed by, recorded once by
`record.mjs` (no keys or links in it: numbers and ids only). `parity` runs every element of every list through the plugin's
`watch.hashOf` (lampa-torbox/plugin/online_mod.js) and the native's `WatchPlaceRow.hashOf` (lampa-native) and fails on
any difference.

```jsonc
{
  "title": "One Piece",
  "card": {                       // what both sides read of the TMDB card
    "id": 37854, "source": "tmdb", "original_title": "One Piece", "original_name": "ワンピース",
    "number_of_seasons": 23,
    "seasons": [{ "season_number": 1, "episode_count": 61 }]   // season 0 included as TMDB gives it
  },
  "splits": null,                 // Lampa's split of a single TMDB season: {"1": 24, "2": 13} (part -> episodes); null: none
  "anime": true,                  // animeSkip.isAnime(card) as the plugin decides it
  "alt": { "y": [24, 13] , "ys": ["40031", "..."], "g": 0, "a": [[1, 1, 1, 61]] },  // watch.altOf(card) as the plugin builds it; null: none
  "arms": { "40031": { "d": 0, "s": 1, "e": true, "u": false } },                   // arm answers by MAL id, if any were asked
  "balancers": [
    {
      "name": "kodik",            // kodik | alloha | turbo
      "seasons": 3,               // the source's season count (hashOf's `seasons`)
      "kodik": {                  // kodik only, when the franchise is merged (watch_info.part): extract.seasons / extract.items
        "seasons": [{ "id": "s1", "single": false, "kodik_key": "1" }],
        "items": [{ "shikimori_id": "40031", "seasons": { "s1": { "episodes": { "1": 1, "2": 1 } } } }]
      },
      "lists": [                  // one per season the source shows: hashOf's `items`
        { "season": "s1", "episodes": [1, 2, 3], "src": "shiki:40031", "part": true, "span": null }
      ]
    }
  ]
}
```

Per element: `season` = the list's season, `episode` = one of `episodes`, `watch_info` = `{src, part, span}` where `part`
(Kodik merged) is `kodikPart(kodik.seasons, kodik.items, alt.ys, list.season)` on each side, `span` (Turbo) is the
source's `[[min, max], ...]` per season.
