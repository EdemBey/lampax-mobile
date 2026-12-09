package local.lampanative;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import local.lampanative.WatchPlace.Alt;
import local.lampanative.WatchPlace.Arm;
import local.lampanative.WatchPlace.Part;
import local.lampanative.WatchPlace.PartRow;
import local.lampanative.WatchPlace.PartSeason;
import local.lampanative.WatchPlaceRow.Elt;
import local.lampanative.WatchPlaceStore.TmdbSeason;
import local.lampanative.WatchPlaceStore.WatchCard;
import org.json.JSONArray;
import org.json.JSONObject;

/** Native side of the parity run: each fixture through WatchPlaceRow.hashOf. Usage: NativeParity fixture.json... -> JSON on stdout. */
public final class NativeParity {
    public static void main(String[] args) throws Exception {
        JSONArray out = new JSONArray(), out2 = new JSONArray();
        for (String file : args) {
            JSONObject fx = new JSONObject(Files.readString(Path.of(file)));
            JSONObject c = fx.getJSONObject("card");
            List<TmdbSeason> seasons = new ArrayList<>();
            JSONArray ss = c.optJSONArray("seasons");
            for (int i = 0; ss != null && i < ss.length(); i++) seasons.add(new TmdbSeason(ss.getJSONObject(i).getInt("season_number"), ss.getJSONObject(i).getInt("episode_count")));
            Map<Integer, Integer> splits = null;
            if (!fx.isNull("splits")) {
                splits = new LinkedHashMap<>();
                JSONObject sp = fx.getJSONObject("splits");
                for (String k : sp.keySet()) splits.put(Integer.parseInt(k), sp.getInt(k));
            }
            boolean series = c.has("original_name") || c.optInt("number_of_seasons") > 0 || !seasons.isEmpty();
            WatchCard card = new WatchCard(WatchCard.idOf(c.optString("source"), c.getInt("id")), c.getInt("id"), c.optString("original_title"),
                series, c.optInt("number_of_seasons"), seasons, splits);
            boolean anime = fx.optBoolean("anime");
            Alt alt = null;
            JSONObject a = fx.isNull("alt") ? null : fx.getJSONObject("alt");
            if (a != null) {
                alt = new Alt();
                if (a.optJSONArray("y") != null) alt.y = ints(a.getJSONArray("y"));
                if (a.optJSONArray("ys") != null) {
                    List<String> ys = new ArrayList<>();
                    for (int i = 0; i < a.getJSONArray("ys").length(); i++) ys.add(a.getJSONArray("ys").get(i).toString());
                    alt.ys = ys;
                }
                if (a.optJSONArray("g") != null) alt.g = ints(a.getJSONArray("g"));
                if (a.optJSONArray("a") != null) {
                    JSONArray ra = a.getJSONArray("a");
                    alt.a = new int[ra.length()][];
                    for (int i = 0; i < ra.length(); i++) alt.a[i] = ints(ra.getJSONArray(i));
                }
                alt.aKnown = a.has("a"); // altOf's 'a' in have: a stored 0 is an answer
            }
            JSONObject arms = fx.optJSONObject("arms");
            Function<String, Arm> armOf = mal -> {
                JSONObject m = arms == null ? null : arms.optJSONObject(mal);
                return m == null ? null : new Arm(System.currentTimeMillis(), m.optInt("d"), m.optInt("s"), m.optBoolean("e"), m.optBoolean("u"));
            };
            for (Object bo : fx.getJSONArray("balancers")) {
                JSONObject b = (JSONObject) bo;
                // Kodik's merged seasons: ids are the fixture's strings, the native numbers them by position
                List<String> ids = new ArrayList<>();
                List<PartSeason> pseasons = new ArrayList<>();
                List<PartRow> rows = new ArrayList<>();
                JSONObject k = b.optJSONObject("kodik");
                if (k != null) {
                    JSONArray ks = k.getJSONArray("seasons");
                    for (int i = 0; i < ks.length(); i++) {
                        JSONObject s = ks.getJSONObject(i);
                        ids.add(s.get("id").toString());
                        pseasons.add(new PartSeason(i + 1, s.optBoolean("single"), s.isNull("kodik_key") || !s.has("kodik_key") ? null : s.get("kodik_key").toString()));
                    }
                    for (Object io : k.getJSONArray("items")) {
                        JSONObject it = (JSONObject) io;
                        Map<Integer, Set<String>> eps = new LinkedHashMap<>();
                        JSONObject is = it.optJSONObject("seasons");
                        for (int i = 0; is != null && i < ids.size(); i++) {
                            JSONObject s = is.optJSONObject(ids.get(i));
                            if (s == null) continue;
                            eps.put(i + 1, s.optJSONObject("episodes") == null ? new LinkedHashSet<>() : new LinkedHashSet<>(s.getJSONObject("episodes").keySet()));
                        }
                        rows.add(new PartRow(it.isNull("shikimori_id") ? "" : it.get("shikimori_id").toString(), eps));
                    }
                }
                Map<Integer, List<Elt>> bySeason = new LinkedHashMap<>();
                JSONArray lists = b.getJSONArray("lists");
                for (int li = 0; li < lists.length(); li++) {
                    JSONObject l = lists.getJSONObject(li);
                    String ls = l.get("season").toString();
                    // a merged Kodik season id ("s1") numbers the list's elements by its digits
                    int season = Integer.parseInt(ls.replaceAll("\\D", ""));
                    Supplier<Part> part = null;
                    if (l.optBoolean("part")) {
                        int pid = ids.indexOf(ls) + 1;
                        List<String> tv = alt == null ? null : alt.ys;
                        part = () -> WatchPlace.kodikPart(pseasons, rows, tv, pid);
                    }
                    int[][] span = null;
                    if (l.optJSONArray("span") != null) {
                        JSONArray sa = l.getJSONArray("span");
                        span = new int[sa.length()][];
                        for (int i = 0; i < span.length; i++) span[i] = ints(sa.getJSONArray(i));
                    }
                    List<Elt> items = new ArrayList<>();
                    for (Object eo : l.getJSONArray("episodes")) {
                        Elt el = new Elt(season, ((Number) eo).intValue());
                        el.src = l.optString("src");
                        el.part = part;
                        if (span != null) { int[][] sp = span; el.span = () -> sp; }
                        items.add(el);
                    }
                    bySeason.put(season, items);
                    for (Elt el : items) {
                        WatchPlaceRow.hashOf(card, b.getString("name"), el, items, b.getInt("seasons"), null, alt, anime, armOf);
                        JSONObject r = new JSONObject();
                        r.put("title", fx.getString("title")).put("balancer", b.getString("name")).put("list", l.get("season")).put("episode", el.episode);
                        r.put("place", el.place == null ? JSONObject.NULL : new JSONObject().put("season", el.place.season()).put("episode", el.place.episode()));
                        r.put("pending", el.pending);
                        out.put(r);
                    }
                }
                // level 2: which source episode every TMDB episode opens
                List<int[]> pins = new ArrayList<>();
                if (splits != null && card.countSeasons() == 1) {
                    for (Map.Entry<Integer, Integer> e : splits.entrySet()) for (int n = 1; n <= e.getValue(); n++) pins.add(new int[] {e.getKey(), n});
                } else {
                    for (TmdbSeason s : seasons) if (s.number() > 0) for (int n = 1; n <= s.episodes(); n++) pins.add(new int[] {s.number(), n});
                }
                for (int[] p : pins) {
                    int[] src = WatchPlaceRow.sourceOf(card, b.getString("name"), bySeason, new WatchPlace.Place(p[0], p[1]), alt, anime);
                    JSONObject r = new JSONObject();
                    r.put("title", fx.getString("title")).put("balancer", b.getString("name")).put("pin", new JSONArray(new int[] {p[0], p[1]}));
                    r.put("source", src == null ? JSONObject.NULL : new JSONArray(src));
                    out2.put(r);
                }
            }
        }
        System.out.println(new JSONObject().put("l1", out).put("l2", out2));
    }

    private static int[] ints(JSONArray a) {
        int[] o = new int[a.length()];
        for (int i = 0; i < o.length; i++) o[i] = a.getInt(i);
        return o;
    }
}
