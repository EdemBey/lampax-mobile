package local.lampanative;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * LampaX Mobile's AndroidJS, the pure part: what the Lampa app (lampa-app/LAMPA, MainActivity.runPlayer and
 * PlayerStateManager) makes of AndroidJS.openPlayer's JSON, and the Timeline it hands back when the player returns.
 */
final class AndroidJsRows {
    private AndroidJsRows() {}

    // MainActivity: Lampa takes the page for its Android app (Platform 'android') by this mark in the agent.
    static String userAgent(String webView) {
        return webView + " lampa_client";
    }

    // The TorBox plugin's key from evaluateJavascript's answer for localStorage 'torbox_api_key_b64' (a JSON string or
    // null; the plugin keeps btoa(key)); "": none or not base64.
    static String torboxKey(String answer) {
        try {
            JSONArray a = new JSONArray("[" + answer + "]");
            // Android's org.json gives "null" for a JSON null (the field never set), which decoded to 3 bytes of junk
            if (a.isNull(0)) return "";
            String key = new String(java.util.Base64.getDecoder().decode(a.optString(0, "")), java.nio.charset.StandardCharsets.ISO_8859_1).trim();
            return key.matches("[A-Za-z0-9._-]+") ? key : ""; // a TorBox key; anything else isn't one
        } catch (org.json.JSONException | IllegalArgumentException e) {
            return "";
        }
    }

    // prepareHeaders(): the item's headers as name, value pairs (DDD's "headers"), Content-Length dropped, the
    // WebView's own agent added when none is given.
    static String[] headers(JSONObject data, String ua) {
        List<String> out = new ArrayList<>();
        JSONObject h = data.optJSONObject("headers");
        boolean agent = false;
        if (h != null) {
            for (java.util.Iterator<String> keys = h.keys(); keys.hasNext(); ) { // Android's JSONObject has no keySet()
                String key = keys.next();
                if (key.equalsIgnoreCase("content-length")) continue;
                if (key.equalsIgnoreCase("user-agent")) agent = true;
                out.add(key);
                out.add(h.optString(key));
            }
        }
        if (!agent && ua != null) {
            out.add("User-Agent");
            out.add(ua);
        }
        return out.toArray(new String[0]);
    }

    /** One video of the hand-over: its link, title, still, timeline hash, start (ms) and subtitles. */
    record Item(String url, String title, String thumbnail, String hash, long timeMs, List<String> subUrls, List<String> subNames) {}

    // The poster DDD keeps for a torrent opened from web Lampa: the plugin's player config has the film card
    // (TMDB poster_path) and poster (cardImgBackgroundBlur); its playlist items carry only title and url. "" none.
    static String poster(JSONObject data) {
        JSONObject card = data.optJSONObject("card");
        String path = card == null ? "" : card.optString("poster_path");
        if (!path.isEmpty()) {
            if (path.startsWith("http://") || path.startsWith("https://")) return path;
            return "https://image.tmdb.org/t/p/w300" + (path.startsWith("/") ? path : "/" + path);
        }
        String poster = data.optString("poster");
        if (!poster.isEmpty()) return poster;
        if (card != null) {
            String p = card.optString("poster");
            if (!p.isEmpty()) return p;
        }
        return data.optString("thumbnail");
    }

    // The title DDD shows for a video opened from web Lampa: the plugin's player config title is the torrent's
    // file name; the clean film/series name is in its card, as the native playlist passes it. "" none.
    static String title(JSONObject data) {
        JSONObject card = data.optJSONObject("card");
        if (card == null) card = data.optJSONObject("movie");
        String name = "";
        if (card != null) {
            name = card.optString("title");
            if (name.isEmpty()) name = card.optString("name");
            if (name.isEmpty()) name = card.optString("original_title");
            if (name.isEmpty()) name = card.optString("original_name");
        }
        if (!name.isEmpty()) {
            int season = data.optInt("season", 0), episode = data.optInt("episode", 0);
            return season > 0 && episode > 0 ? name + " · S" + season + " E" + episode : name;
        }
        return data.optString("title");
    }

    // convertJsonToPlaylist(): the playlist when there is one, else the item itself.
    static List<Item> playlist(JSONObject data) {
        List<Item> out = new ArrayList<>();
        JSONArray list = data.optJSONArray("playlist");
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o != null && !o.optString("url").isEmpty()) out.add(item(o));
        }
        if (out.isEmpty()) out.add(item(data));
        return out;
    }

    private static Item item(JSONObject o) {
        JSONObject t = o.optJSONObject("timeline");
        List<String> urls = new ArrayList<>(), names = new ArrayList<>();
        JSONArray subs = o.optJSONArray("subtitles");
        for (int i = 0; subs != null && i < subs.length(); i++) {
            JSONObject s = subs.optJSONObject(i);
            if (s == null || s.optString("url").isEmpty()) continue;
            urls.add(s.optString("url"));
            names.add(s.optString("label").isEmpty() ? "Sub" : s.optString("label"));
        }
        return new Item(o.optString("url"), o.optString("title"), o.optString("thumbnail"),
            t == null ? "0" : t.optString("hash", "0"), t == null ? 0 : Math.max(0, Math.round(t.optDouble("time", 0) * 1000)),
            urls, names);
    }

    // runPlayer: the start index is the item played, else the first.
    static int current(List<Item> playlist, String url) {
        for (int i = 0; i < playlist.size(); i++) if (playlist.get(i).url().equals(url)) return i;
        return 0;
    }

    // handleDddPlayerResult + createUpdatedPlaylistItem: what Lampa.Timeline.update gets; watched from 96 % on, or
    // when the player reports neither a position nor a length (it played to the end). Null: nothing to say.
    static String timeline(String hash, long posMs, long durMs) {
        boolean ended = posMs == 0 && durMs == 0 || durMs > 0 && posMs >= durMs * 96 / 100;
        if (!ended && (posMs <= 0 || durMs <= 0)) return null;
        return "{\"hash\":" + JSONObject.quote(hash) + ",\"time\":" + num(ended ? 0 : posMs / 1000.0) + ",\"duration\":"
            + num(ended ? 0 : durMs / 1000.0) + ",\"percent\":" + (ended ? 100 : posMs * 100 / durMs) + "}";
    }

    private static String num(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    // Lampa's interface language as evaluateJavascript gives it ("\"uk\"", "null" when never picked: Lampa's own Russian),
    // among those the app has texts in; English for the rest.
    static String lang(String js) {
        return switch (js == null ? "null" : js) {
            case "null", "\"ru\"" -> "ru";
            case "\"uk\"" -> "uk";
            case "\"be\"" -> "be";
            default -> "en";
        };
    }

    // A WebView whose onPageStarted runs in the page before (Chromium until about 74).
    static boolean oldWebView(String ua) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Chrome/(\\d{1,4})").matcher(ua == null ? "" : ua);
        return m.find() && Integer.parseInt(m.group(1)) < 74;
    }
}
