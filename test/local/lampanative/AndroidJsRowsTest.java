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
        assert AndroidJsRows.timeline("h", -1, -1) == null; // another player that reports nothing
    }

    // The poster DDD gets for a torrent from web Lampa: TMDB card poster_path, then the config's poster, then thumbnail.
    void testPoster() throws Exception {
        assert AndroidJsRows.poster(new JSONObject("{\"card\":{\"poster_path\":\"/p.jpg\"},\"poster\":\"https://img/b.jpg\"}"))
            .equals("https://image.tmdb.org/t/p/w300/p.jpg");
        assert AndroidJsRows.poster(new JSONObject("{\"card\":{\"poster_path\":\"https://cdn/p.jpg\"}}"))
            .equals("https://cdn/p.jpg");
        assert AndroidJsRows.poster(new JSONObject("{\"poster\":\"https://img/b.jpg\"}")).equals("https://img/b.jpg");
        assert AndroidJsRows.poster(new JSONObject("{\"card\":{\"poster\":\"https://cdn/c.jpg\"}}"))
            .equals("https://cdn/c.jpg");
        assert AndroidJsRows.poster(new JSONObject("{\"thumbnail\":\"https://img/t.jpg\"}")).equals("https://img/t.jpg");
        assert AndroidJsRows.poster(new JSONObject("{}")).isEmpty();
    }

    // The title DDD shows for a video from web Lampa: card's film name and S/E when the plugin knows them.
    void testTitle() throws Exception {
        assert AndroidJsRows.title(new JSONObject("{\"title\":\"File.mkv\",\"card\":{\"title\":\"Film\"}}")).equals("Film");
        assert AndroidJsRows.title(new JSONObject("{\"title\":\"File.mkv\",\"card\":{\"name\":\"Show\"},\"season\":3,\"episode\":3}"))
            .equals("Show · S3 E3");
        assert AndroidJsRows.title(new JSONObject("{\"title\":\"File.mkv\",\"card\":{\"original_title\":\"Original\"}}"))
            .equals("Original");
        assert AndroidJsRows.title(new JSONObject("{\"title\":\"File.mkv\"}")).equals("File.mkv");
        assert AndroidJsRows.title(new JSONObject("{}")).isEmpty();
    }

    void testTorboxKey() {
        assert AndroidJsRows.torboxKey("\"YWJjLTEyMw==\"").equals("abc-123"); // btoa('abc-123'), as evaluateJavascript quotes it
        assert AndroidJsRows.torboxKey("null").isEmpty(); // the field was never set
        assert AndroidJsRows.torboxKey("\"\"").isEmpty();
        assert AndroidJsRows.torboxKey("\"not base64!\"").isEmpty();
        assert AndroidJsRows.torboxKey(null).isEmpty();
    }

    void testLang() {
        assert AndroidJsRows.lang("\"uk\"").equals("uk") && AndroidJsRows.lang("\"be\"").equals("be");
        assert AndroidJsRows.lang("null").equals("ru") && AndroidJsRows.lang("\"ru\"").equals("ru");
        assert AndroidJsRows.lang("\"en\"").equals("en") && AndroidJsRows.lang("\"pl\"").equals("en");
    }

    void testOldWebView() {
        assert AndroidJsRows.oldWebView("Mozilla/5.0 (Linux; Android 6.0) Chrome/44.0.2403.117 Mobile") && AndroidJsRows.oldWebView("Chrome/69.0");
        assert !AndroidJsRows.oldWebView("Chrome/143.0.0.0") && !AndroidJsRows.oldWebView("") && !AndroidJsRows.oldWebView(null);
    }
}
