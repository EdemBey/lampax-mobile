package local.lampanative;

import java.util.List;
import org.json.JSONObject;

// What the Lampa app (lampa-app/LAMPA) makes of AndroidJS.openPlayer's JSON and of the player's answer.
class AndroidJsRowsTest {
    void testUserAgentMakesLampaAndroid() {
        assert AndroidJsRows.userAgent("Mozilla/5.0 (Linux)").equals("Mozilla/5.0 (Linux) lampa_client");
    }

    // prepareHeaders(): name, value pairs; Content-Length dropped; the WebView's agent only when none is given.
    void testHeaders() throws Exception {
        String[] h = AndroidJsRows.headers(new JSONObject("{\"headers\":{\"X-DDD-Segments\":\"{}\",\"Content-Length\":\"9\"}}"), "UA");
        assert List.of(h).equals(List.of("X-DDD-Segments", "{}", "User-Agent", "UA"));
        h = AndroidJsRows.headers(new JSONObject("{\"headers\":{\"user-agent\":\"Mine\"}}"), "UA");
        assert List.of(h).equals(List.of("user-agent", "Mine"));
        assert List.of(AndroidJsRows.headers(new JSONObject("{}"), "UA")).equals(List.of("User-Agent", "UA"));
    }

    // convertJsonToPlaylist(): the playlist when there is one, else the item itself; the url always the link played.
    void testPlaylist() throws Exception {
        JSONObject one = new JSONObject("{\"url\":\"http://a/1\",\"title\":\"T\",\"timeline\":{\"hash\":\"h1\",\"time\":61.5,\"duration\":100,\"percent\":61},"
            + "\"subtitles\":[{\"label\":\"\",\"url\":\"http://s\"}]}");
        List<AndroidJsRows.Item> p = AndroidJsRows.playlist(one);
        assert p.size() == 1 && p.get(0).url().equals("http://a/1") && p.get(0).hash().equals("h1") && p.get(0).timeMs() == 61500;
        assert p.get(0).subNames().equals(List.of("Sub")) && p.get(0).subUrls().equals(List.of("http://s"));
        JSONObject list = new JSONObject("{\"url\":\"http://a/2\",\"playlist\":[{\"url\":\"http://a/1\",\"title\":\"1\"},{\"url\":\"http://a/2\",\"title\":\"2\"}]}");
        p = AndroidJsRows.playlist(list);
        assert p.size() == 2 && AndroidJsRows.current(p, "http://a/2") == 1 && AndroidJsRows.current(p, "http://x") == 0;
        assert p.get(0).hash().equals("0") && p.get(0).timeMs() == 0;
    }

    // createUpdatedPlaylistItem(): seconds and a percent; from 96 % on (or nothing reported) the item is watched.
    void testTimeline() {
        assert AndroidJsRows.timeline("h", 30_000, 100_000).equals("{\"hash\":\"h\",\"time\":30,\"duration\":100,\"percent\":30}");
        assert AndroidJsRows.timeline("h", 96_000, 100_000).equals("{\"hash\":\"h\",\"time\":0,\"duration\":0,\"percent\":100}");
        assert AndroidJsRows.timeline("h", 0, 0).equals("{\"hash\":\"h\",\"time\":0,\"duration\":0,\"percent\":100}");
        assert AndroidJsRows.timeline("h", 5_000, 0) == null; // a position without a length tells nothing
    }

    void testTorboxKey() {
        assert AndroidJsRows.torboxKey("\"YWJjLTEyMw==\"").equals("abc-123"); // btoa('abc-123'), as evaluateJavascript quotes it
        assert AndroidJsRows.torboxKey("null").isEmpty(); // the field was never set
        assert AndroidJsRows.torboxKey("\"\"").isEmpty();
        assert AndroidJsRows.torboxKey("\"not base64!\"").isEmpty();
        assert AndroidJsRows.torboxKey(null).isEmpty();
    }
}
