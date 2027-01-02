package local.lampanative;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.util.Base64;
import android.util.Log;
import android.view.KeyEvent;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * LampaX Mobile: Lampa in a WebView, so its DOM and JavaScript plugins work as in a browser, and the native app's
 * PlayProxy on 127.0.0.1 as the plugin's "own server" (server/ of lampa-torbox) for Alloha and Turbo. The page gets the
 * Lampa app's AndroidJS (lampa-app/LAMPA, AndroidJS.kt), so Lampa runs as on Android: videos and torrents open in an
 * external player (DDD, with the plugin's X-DDD-* headers), and plugins' native requests go without CORS.
 */
public class Mobile extends Activity {
    private static final String LAMPA = "http://lampa.mx"; // the site has no https
    // The owner's plugins in one file (lampa-torbox README, "Всё сразу"), installed on the first start only.
    private static final String PLUGINS = "https://edembey.github.io/lampa-torbox/ultra.js";
    private static final int PLAYER = 1;
    private WebView web;
    private String last; // the page to open again after Android ended the process
    private String ua;
    private boolean updateAsked; // once an opening of the app
    // The hand-over DDD plays (runPlayer's state): its items' timeline hashes, for the answer.
    private List<AndroidJsRows.Item> playing = List.of();
    private boolean dddPlays;

    @SuppressLint("SetJavaScriptEnabled") // Lampa is a JavaScript app
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LegacyTls.install(); // Android 6 to 7.0: Let's Encrypt's root for the app's own requests (as Main does on the TV)
        // DEBUGGABLE=1 builds: the page in chrome://inspect (Lampa's "Script error." hides a plugin's real message)
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true); // Lampa.Storage is localStorage
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW); // a plugin loaded over https asks http://127.0.0.1
        ua = s.getUserAgentString();
        s.setUserAgentString(AndroidJsRows.userAgent(ua));
        web.addJavascriptInterface(new Js(), "AndroidJS");
        web.setWebViewClient(new WebViewClient() {
            // Android 6 to 7.0: the WebView knows no Let's Encrypt root, and edembey.github.io (the plugins) and many of
            // the plugins' hosts are signed by it. Proceed only when LegacyTls (the system's roots plus ISRG X1) passes
            // for this certificate and host, as TurboCheck does; anything else is refused as before.
            @Override
            @SuppressLint("WebViewClientOnReceivedSslError") // proceeds only after LegacyTls.webTrusts
            public void onReceivedSslError(WebView v, android.webkit.SslErrorHandler handler, android.net.http.SslError error) {
                byte[] der = android.net.http.SslCertificate.saveState(error.getCertificate()).getByteArray("x509-certificate");
                java.security.cert.X509Certificate site = null;
                try {
                    if (der != null) site = (java.security.cert.X509Certificate) java.security.cert.CertificateFactory.getInstance("X.509")
                        .generateCertificate(new java.io.ByteArrayInputStream(der));
                } catch (java.security.cert.CertificateException e) {
                    // refused below
                }
                if (LegacyTls.webTrusts(site, Uri.parse(error.getUrl()).getHost())) handler.proceed();
                else handler.cancel();
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                withLang(() -> { });
                if (!updateAsked) checkUpdate(false); // Lampa's language is in localStorage by now
                updateAsked = true;
            }

            // Lampa's own reload («Очистить всё», «Сбросить настройки») clears them: set again before it starts
            @Override
            public void onPageStarted(WebView v, String url, Bitmap icon) {
                v.evaluateJavascript(defaults(), null);
            }
        });
        setContentView(web);
        last = saved == null ? null : saved.getString("url");
        new Thread(() -> { // the helper first: its port goes into Lampa's settings as the page starts
            Alloha.install(this);
            Turbo.install(this);
            // The plugin's /turbo/verify: obrut's human check on the app's own screen.
            Turbo.checker = check -> runOnUiThread(() -> TurboCheck.open(this, check, null));
            PlayProxy.start(this);
            runOnUiThread(() -> {
                if (!isDestroyed()) seed(last != null && last.startsWith(LAMPA + "/") ? last : LAMPA);
            });
        }, "mobile-start").start();
    }

    // Lampa reads its settings as its first script runs, so at a start they are written by a page of ours on its own origin,
    // which then opens it. From onPageStarted alone an old WebView (Android 6 and 7) refused them: it runs that in the page
    // before (SecurityError), and a new install there had no plugins and no helper.
    private void seed(String url) {
        web.loadDataWithBaseURL(LAMPA + "/", "<script>" + defaults() + "location.replace(" + JSONObject.quote(url) + ");</script>",
            "text/html", "utf-8", null);
    }

    private String defaults() {
        String helper = PlayProxy.address();
        return "(function(){try{"
            + (helper == null ? "" : "localStorage.setItem('online_mod_alloha_server'," + JSONObject.quote(helper) + ");")
            // that old WebView: Lampa has written an empty list since the first start, with no plugin ever installed
            + "var p=localStorage.getItem('plugins');"
            + "if(!p||p==='[]'&&" + AndroidJsRows.oldWebView(ua) + "&&!localStorage.getItem('lampax_seeded'))localStorage.setItem('plugins',JSON.stringify([{url:"
            + JSONObject.quote(PLUGINS) + ",status:1}]));"
            + "localStorage.setItem('lampax_seeded','1');"
            // Lampa's default hands HLS to the WebView's own player, which fails on the helper's playlists
            // (PIPELINE_ERROR_EXTERNAL_RENDERER_FAILED, emulator, Android 14); hls.js plays them. Only until
            // the user picks one in Lampa's player settings.
            + "if(!localStorage.getItem('player_hls_method'))localStorage.setItem('player_hls_method','hlsjs');"
            // The external player (DDD) by default, as the owner asked: Lampa's own setting changes it.
            + "if(!localStorage.getItem('player'))localStorage.setItem('player','android');"
            // Lampa's «Навигация: сенсор» by default (its own setting, the user can change it): without it a phone turned
            // sideways is wider than 1280 px and Lampa takes it for a TV, dropping the phone layout and its bottom bar
            + "if(!localStorage.getItem('navigation_type')){localStorage.setItem('navigation_type','touch');localStorage.setItem('is_true_mobile','true');}"
            + "}catch(e){}})();";
    }

    // Auto-update from the build's UPDATE_REPO releases (none: a build made by hand, nothing asked): at every start, and
    // by hand from Settings → LampaX Mobile («Проверить обновление»), which also says when there is none
    private void checkUpdate(boolean byHand) {
        String repo = Main.meta(this, "update_repo");
        if (repo.isEmpty()) {
            if (byHand) say("Эта сборка сделана вручную и не обновляется отсюда", "This build was made by hand and isn't updated from here",
                "Цю збірку зроблено вручну, вона не оновлюється звідси", "Гэтая зборка зроблена ўручную і не абнаўляецца адсюль");
            return;
        }
        HTTP.execute(() -> {
            try {
                Updater.Own own = Updater.own(this);
                Update.Release r = null;
                if (Update.newerOrUnknown(latestTag(repo), own.version())) { // the API, 60 requests an hour per address, only then
                    Net.Answer a = Net.send(Net.open(Update.api(repo), 15000), null, null);
                    if (a.code() != 200) throw new java.io.IOException("HTTP " + a.code());
                    r = Update.parse(a.body(), Build.VERSION.SDK_INT);
                }
                Update.Release found = r;
                if (found != null && Update.newerOrUnknown(found.tag(), own.version())) runOnUiThread(() -> offer(found, own));
                else if (byHand) say("Обновлений нет: у вас " + own.version(), "No update: this is " + own.version(),
                    "Оновлень немає: у вас " + own.version(), "Абнаўленняў няма: у вас " + own.version());
            } catch (java.io.IOException | RuntimeException e) {
                Log.w(Main.TAG, "update check: " + e.getMessage());
                if (byHand) say("Не удалось проверить обновление", "Couldn't check for an update",
                    "Не вдалося перевірити оновлення", "Не ўдалося праверыць абнаўленне");
            }
        });
    }

    private static String latestTag(String repo) throws java.io.IOException {
        java.net.HttpURLConnection c = Net.open(LatestTag.page(repo), 15000);
        try {
            c.setRequestMethod("HEAD");
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            int code = c.getResponseCode();
            if (code < 300 || code >= 400) throw new java.io.IOException("HTTP " + code);
            return LatestTag.of(c.getHeaderField("Location"));
        } finally {
            c.disconnect();
        }
    }

    // Lampa's interface language, as the shared code's Lang keeps it (its own texts are in the four of them)
    private void withLang(Runnable then) {
        runOnUiThread(() -> web.evaluateJavascript("localStorage.getItem('language')", l -> {
            Lang.code = AndroidJsRows.lang(l);
            // the native pages (Turbo's check, the installer's answer, the list) start with it
            getSharedPreferences("settings", MODE_PRIVATE).edit().putString("language", Lang.code).apply();
            then.run();
        }));
    }

    private static String text(String ru, String en, String uk, String be) {
        return switch (Lang.code) {
            case "ru" -> ru;
            case "uk" -> uk;
            case "be" -> be;
            default -> en;
        };
    }

    // A Toast in Lampa's language
    private void say(String ru, String en, String uk, String be) {
        withLang(() -> Toast.makeText(this, text(ru, en, uk, be), Toast.LENGTH_LONG).show());
    }

    private void offer(Update.Release r, Updater.Own own) {
        withLang(() -> {
            if (isFinishing() || isDestroyed()) return;
            new AlertDialog.Builder(this)
                .setTitle(text("Доступно обновление " + r.tag(), "Update " + r.tag() + " is available",
                    "Доступне оновлення " + r.tag(), "Даступна абнаўленне " + r.tag()))
                .setPositiveButton(text("Обновить", "Update", "Оновити", "Абнавіць"), (d, w) -> install(r, own))
                .setNegativeButton(text("Позже", "Later", "Пізніше", "Пазней"), null).show();
        });
    }

    private void install(Update.Release r, Updater.Own own) {
        if (!Updater.canInstall(this)) {
            Updater.allow(this); // Android's switch; asked again at the next start
            return;
        }
        Toast.makeText(this, Lang.t("Downloading…"), Toast.LENGTH_SHORT).show();
        HTTP.execute(() -> {
            String why;
            try {
                why = Updater.fetch(this, r, own, this::isDestroyed);
            } catch (RuntimeException e) {
                Log.w(Main.TAG, "update: " + e.getMessage());
                why = Lang.t("Couldn't install the update. Try again later.");
            }
            String say = why;
            if (say != null) runOnUiThread(() -> Toast.makeText(this, say, Toast.LENGTH_LONG).show());
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        String url = web.getUrl();
        out.putString("url", url != null && url.startsWith(LAMPA + "/?") ? url : last); // not our own page's, before Lampa opens
    }

    // Back is Lampa's own back: it listens for Escape (keyCode 27).
    @Override
    public void onBackPressed() {
        web.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE));
        web.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE));
    }

    // MainActivity.handleDddPlayerResult → resultPlayer: the position DDD stopped at, as Lampa.Timeline.update.
    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PLAYER) return;
        PlayService.stop(this);
        if (result != RESULT_OK || data == null) return;
        String url = data.getData() == null ? "" : data.getData().toString();
        List<AndroidJsRows.Item> list = playing;
        if (list.isEmpty()) return;
        String hash = list.get(AndroidJsRows.current(list, url)).hash();
        // No position from DDD means "played to the end"; from another player (VLC has its own extras), nothing at all
        long none = dddPlays ? 0L : -1L;
        String t = AndroidJsRows.timeline(hash, data.getLongExtra("position", none), data.getLongExtra("duration", none));
        if (t != null) web.evaluateJavascript("Lampa.Timeline.update(" + t + ")", null);
    }

    // configureDddPlayerIntent(): the link, its title, headers and start, the playlist with titles, files, stills and
    // each item's subtitles. Another player gets the same intent.
    private void play(JSONObject data) {
        List<AndroidJsRows.Item> list = AndroidJsRows.playlist(data);
        String url = data.optString("url");
        int at = AndroidJsRows.current(list, url);
        AndroidJsRows.Item item = list.get(at);
        String poster = AndroidJsRows.poster(data);
        String title = AndroidJsRows.title(data);
        Uri uri = Uri.parse(url);
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/*");
        i.putExtra("title", title.isEmpty() ? data.optString("title", "LAMPA video") : title);
        i.putExtra("return_result", true);
        i.putExtra("headers", AndroidJsRows.headers(data, ua));
        if (item.timeMs() > 0) i.putExtra("position", (int) item.timeMs());
        if (list.size() > 1) {
            List<Uri> urls = new ArrayList<>();
            ArrayList<String> titles = new ArrayList<>(), files = new ArrayList<>(), stills = new ArrayList<>();
            ArrayList<Bundle> subs = new ArrayList<>();
            for (AndroidJsRows.Item x : list) {
                Uri u = Uri.parse(x.url());
                urls.add(u);
                titles.add(x.title());
                files.add(u.getLastPathSegment() == null ? "" : u.getLastPathSegment());
                stills.add(x.thumbnail().isEmpty() ? poster : x.thumbnail());
                Bundle b = new Bundle();
                if (!x.subUrls().isEmpty()) {
                    b.putParcelableArray("uris", x.subUrls().stream().map(Uri::parse).toArray(Uri[]::new));
                    b.putStringArray("names", x.subNames().toArray(new String[0]));
                }
                subs.add(b);
            }
            i.putExtra("video_list", urls.toArray(new Parcelable[0]));
            i.putStringArrayListExtra("video_list.name", titles);
            i.putStringArrayListExtra("video_list.filename", files);
            i.putStringArrayListExtra("video_list.thumbnail", stills);
            i.putParcelableArrayListExtra("video_list.subtitles", subs);
        } else {
            i.putExtra("filename", uri.getLastPathSegment());
            i.putExtra("thumbnail", item.thumbnail().isEmpty() ? poster : item.thumbnail());
            if (!item.subUrls().isEmpty()) {
                i.putExtra("subs", item.subUrls().stream().map(Uri::parse).toArray(Uri[]::new));
                i.putExtra("subs.name", item.subNames().toArray(new String[0]));
            }
        }
        List<String> found = new ArrayList<>();
        for (ResolveInfo r : getPackageManager().queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY)) found.add(r.activityInfo.packageName);
        List<String> players = DddExtras.players(found);
        // The same key as the TV app's "Set as default" (Playback.startPlayer): the native torrent list here plays with it too
        String chosen = getSharedPreferences("settings", MODE_PRIVATE).getString("player", "");
        if (players.contains(chosen)) launch(i, list, url, chosen);
        // No DDD: offer DDD Player Plus from its releases (the TV app's "Install DDD Player Plus"), or the other player
        else if (players.isEmpty() || !DddExtras.ddd(players.get(0))) askDdd(i, list, url, players);
        else if (players.size() == 1) launch(i, list, url, players.get(0));
        else choose(i, list, url, players);
    }

    // The player picked plays from now on without asking, until Lampa's «Сбросить плеер по умолчанию» (clearDefaultPlayer).
    private void choose(Intent i, List<AndroidJsRows.Item> list, String url, List<String> players) {
        withLang(() -> {
            if (isFinishing() || isDestroyed()) return;
            CharSequence[] names = new CharSequence[players.size()];
            for (int n = 0; n < names.length; n++) names[n] = Playback.label(getPackageManager(), players.get(n));
            new AlertDialog.Builder(this)
                .setTitle(text("Выбор плеера", "Player selection", "Вибір плеєра", "Выбар плэера"))
                .setItems(names, (d, n) -> {
                    getSharedPreferences("settings", MODE_PRIVATE).edit().putString("player", players.get(n)).apply();
                    launch(i, list, url, players.get(n));
                })
                .show();
        });
    }

    private void launch(Intent i, List<AndroidJsRows.Item> list, String url, String player) {
        playing = list;
        dddPlays = DddExtras.ddd(player);
        // Playback.startPlayer: while the player reads through PlayProxy (Alloha, Turbo) this app is in the background,
        // and Android's cached-app freezer would stop the proxy mid-film; started now, while on screen, stopped on return.
        if (PlayProxy.owns(url)) PlayService.start(this);
        try {
            startActivityForResult(i.setPackage(player), PLAYER);
        } catch (ActivityNotFoundException | SecurityException e) { // removed while the list was open, or closed to other apps
            PlayService.on = false; // it stops itself once started: stopService before its startForeground crashes the app
            getSharedPreferences("settings", MODE_PRIVATE).edit().remove("player").apply(); // asks again next time
            say("Не удалось открыть плеер", "Couldn't open the player", "Не вдалося відкрити плеєр", "Не ўдалося адкрыць плэер");
        }
    }

    private void askDdd(Intent i, List<AndroidJsRows.Item> list, String url, List<String> others) {
        withLang(() -> {
            if (isFinishing() || isDestroyed()) return;
            AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(text("DDD Player Plus не установлен", "DDD Player Plus isn't installed",
                    "DDD Player Plus не встановлено", "DDD Player Plus не ўсталяваны"))
                .setMessage(text("В нём качество, серии подряд и запоминание места просмотра. Другой плеер просто покажет видео.",
                    "It has quality switching, the episodes in a row and the place you stopped at. Another player only shows the video.",
                    "У ньому якість, серії поспіль і запам'ятовування місця перегляду. Інший плеєр просто покаже відео.",
                    "У ім якасць, серыі запар і запамінанне месца прагляду. Іншы плэер проста пакажа відэа."))
                .setPositiveButton(text("Установить", "Install", "Встановити", "Усталяваць"), (d, w) -> installDdd())
                .setNeutralButton(text("Отмена", "Cancel", "Скасувати", "Скасаваць"), null);
            if (!others.isEmpty()) b.setNegativeButton(text("Другим плеером", "Another player", "Іншим плеєром", "Іншым плэерам"), (d, w) -> choose(i, list, url, others));
            b.show();
        });
    }

    // Updater.installPlayer's way: its latest release from GitHub, downloaded, checked and handed to the installer
    private void installDdd() {
        if (!Updater.canInstall(this)) {
            Updater.allow(this);
            return;
        }
        Toast.makeText(this, text("Скачиваю DDD Player Plus…", "Downloading DDD Player Plus…",
            "Завантажую DDD Player Plus…", "Спампоўваю DDD Player Plus…"), Toast.LENGTH_SHORT).show();
        HTTP.execute(() -> {
            String why;
            try {
                Net.Answer a = Net.send(Net.open(Update.api(Update.PLAYER_REPO), 15000), null, null);
                if (a.code() != 200) throw new java.io.IOException("HTTP " + a.code());
                Update.Release r = Update.player(a.body());
                why = r == null ? text("Нет релиза DDD Player Plus для скачивания", "No DDD Player Plus release to download",
                        "Немає релізу DDD Player Plus для завантаження", "Няма рэлізу DDD Player Plus для спампоўкі")
                    : Updater.fetch(this, r, null, this::isDestroyed);
            } catch (java.io.IOException | RuntimeException e) {
                Log.w(Main.TAG, "ddd: " + e.getMessage());
                why = text("Не удалось скачать DDD Player Plus", "Couldn't download DDD Player Plus",
                    "Не вдалося завантажити DDD Player Plus", "Не ўдалося спампаваць DDD Player Plus");
            }
            String say = why;
            if (say != null) runOnUiThread(() -> Toast.makeText(this, say, Toast.LENGTH_LONG).show());
        });
    }

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            say("Нет приложения для " + i.getData(), "No app for " + i.getData(),
                "Немає застосунку для " + i.getData(), "Няма праграмы для " + i.getData());
        }
    }

    // httpReq(): the request as Lampa describes it (url, type or method, headers, post_data, timeout, returnHeaders,
    // dataType/bodyEncoding base64), sent by the app; Lampa.Android.httpCall(i, 'complite' | 'error') then asks getResp.
    private final Map<String, String> answers = new ConcurrentHashMap<>();
    private static final ExecutorService HTTP = Executors.newCachedThreadPool();

    private void request(String json, int index) {
        String result;
        HttpURLConnection c = null;
        try {
            JSONObject r = new JSONObject(json);
            String url = r.optString("url");
            if (!url.toLowerCase(java.util.Locale.ROOT).startsWith("http")) throw new java.io.IOException("Bad Request");
            Object post = r.opt("post_data");
            String encoding = r.optString("bodyEncoding");
            // Lampa's Reguest.native sends post_data: false for a GET (its own log: params.post_data ? 'POST' : 'GET'); "false" as a
            // body made every such request a POST (CDNVideoHub 404, Filmix 501)
            String body = post == null || post == JSONObject.NULL || Boolean.FALSE.equals(post) || "".equals(post) ? "" : post.toString();
            String method = r.optString("method", r.optString("type")).trim().toUpperCase(java.util.Locale.ROOT);
            if (!List.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS").contains(method)) method = body.isEmpty() ? "GET" : "POST";
            if (method.equals("GET") || method.equals("HEAD")) body = "";
            String host = Uri.parse(url).getHost();
            if (host != null && CHROME.matcher(host).find()) {
                result = chrome(r, url, method, body, encoding, index);
                String done = result;
                runOnUiThread(() -> web.evaluateJavascript("Lampa.Android.httpCall(" + index + ", '" + done + "')", null));
                return;
            }
            c = (HttpURLConnection) new URL(url).openConnection();
            int timeout = Math.max(1000, r.optInt("timeout", 15000));
            c.setConnectTimeout(timeout);
            c.setReadTimeout(timeout);
            c.setRequestMethod(method);
            c.setRequestProperty("User-Agent", AndroidJsRows.userAgent(ua));
            JSONObject h = r.optJSONObject("headers");
            boolean type = false;
            for (java.util.Iterator<String> k = h == null ? null : h.keys(); k != null && k.hasNext(); ) {
                String name = k.next();
                type |= name.equalsIgnoreCase("Content-Type");
                c.setRequestProperty(name, h.optString(name));
            }
            if (!body.isEmpty() || !encoding.isEmpty()) {
                if (!type) c.setRequestProperty("Content-Type", !r.optString("contentType").isEmpty() ? r.optString("contentType")
                    : !encoding.isEmpty() ? "application/octet-stream" : post instanceof JSONObject || body.startsWith("{") ? "application/json"
                    : "application/x-www-form-urlencoded");
                c.setDoOutput(true);
                byte[] bytes = "base64".equalsIgnoreCase(encoding) ? Base64.decode(body, Base64.DEFAULT) : body.getBytes(StandardCharsets.UTF_8);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(bytes);
                }
            }
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) {
                answers.put(String.valueOf(index), new JSONObject().put("status", code)
                    .put("message", "request error: Invalid response from server: " + code).toString());
                result = "error";
            } else {
                byte[] bytes;
                try (InputStream in = c.getInputStream()) {
                    bytes = Body.read(in, c.getContentLength());
                }
                String text = "base64".equalsIgnoreCase(r.optString("dataType")) ? Base64.encodeToString(bytes, Base64.NO_WRAP)
                    : new String(bytes, StandardCharsets.UTF_8);
                if (r.optBoolean("returnHeaders", false)) {
                    JSONObject headers = new JSONObject();
                    for (Map.Entry<String, List<String>> e : c.getHeaderFields().entrySet()) {
                        if (e.getKey() == null) continue;
                        String name = e.getKey().toLowerCase(java.util.Locale.ROOT);
                        if (name.equals("set-cookie")) headers.put(name, new JSONArray(e.getValue()));
                        else headers.put(name, String.join(", ", e.getValue()));
                    }
                    text = new JSONObject().put("headers", headers).put("currentUrl", c.getURL().toString()).put("body", text).toString();
                }
                answers.put(String.valueOf(index), text);
                result = "complite";
            }
        } catch (Exception e) {
            int code = 0;
            try {
                code = c == null ? 400 : c.getResponseCode();
            } catch (Exception ignored) {
                // no answer at all
            }
            try {
                answers.put(String.valueOf(index), new JSONObject().put("status", code).put("message", "request error: " + e.getMessage()).toString());
            } catch (org.json.JSONException ignored) {
                answers.put(String.valueOf(index), "{}");
            }
            result = "error";
        } finally {
            if (c != null) c.disconnect();
        }
        String done = result;
        runOnUiThread(() -> web.evaluateJavascript("Lampa.Android.httpCall(" + index + ", '" + done + "')", null));
    }

    // kinobox and Alloha cut off any handshake but Chromium's ("unexpected end of stream" through HttpURLConnection, emulator
    // API 36, 2026-12-10: Alloha got no token, 503): those go through the native's ChromeNet, as its Alloha.java asks them.
    private static final java.util.regex.Pattern CHROME = java.util.regex.Pattern.compile("(^|\\.)(kinobox\\.tv|alloha\\.tv|apbugall\\.org)$");

    private String chrome(JSONObject r, String url, String method, String body, String encoding, int index) throws Exception {
        Map<String, String> headers = new java.util.LinkedHashMap<>();
        JSONObject h = r.optJSONObject("headers");
        for (java.util.Iterator<String> k = h == null ? null : h.keys(); k != null && k.hasNext(); ) {
            String name = k.next();
            headers.put(name, h.optString(name));
        }
        byte[] bytes = body.isEmpty() && encoding.isEmpty() ? null
            : "base64".equalsIgnoreCase(encoding) ? Base64.decode(body, Base64.DEFAULT) : body.getBytes(StandardCharsets.UTF_8);
        try (Upstream u = ChromeNet.open(method, url, headers, bytes, Math.max(1000, r.optInt("timeout", 15000)))) {
            int code = u.code();
            if (code < 200 || code >= 300) {
                answers.put(String.valueOf(index), new JSONObject().put("status", code)
                    .put("message", "request error: Invalid response from server: " + code).toString());
                return "error";
            }
            byte[] got;
            try (InputStream in = u.body()) {
                got = Body.read(in, -1);
            }
            String text = "base64".equalsIgnoreCase(r.optString("dataType")) ? Base64.encodeToString(got, Base64.NO_WRAP)
                : new String(got, StandardCharsets.UTF_8);
            if (r.optBoolean("returnHeaders", false)) {
                text = new JSONObject().put("headers", new JSONObject(u.headers())).put("currentUrl", url).put("body", text).toString();
            }
            answers.put(String.valueOf(index), text);
            return "complite";
        }
    }

    /** AndroidJS of the Lampa app: what Lampa (Lampa.Android) and the owner's plugins call. */
    private final class Js {
        // BuildConfig.VERSION_NAME + "-" + VERSION_CODE: Lampa's checkVersion reads the number after the last "-".
        @JavascriptInterface
        public String appVersion() {
            try {
                android.content.pm.PackageInfo p = getPackageManager().getPackageInfo(getPackageName(), 0);
                // getLongVersionCode is Android 9's: on 6-8 (the -legacy APK) it threw and Lampa stopped at its splash
                @SuppressWarnings("deprecation") long code = android.os.Build.VERSION.SDK_INT < 28 ? p.versionCode : p.getLongVersionCode();
                return p.versionName + "-" + code;
            } catch (Exception e) {
                return "dev-1000";
            }
        }

        @JavascriptInterface
        public void openPlayer(String link, String json) {
            JSONObject data;
            try {
                data = new JSONObject(json == null || json.isEmpty() ? "{}" : json);
                if (!data.has("url")) data.put("url", link);
            } catch (org.json.JSONException e) {
                data = new JSONObject(Map.of("url", link));
            }
            JSONObject d = data;
            runOnUiThread(() -> play(d));
        }

        @JavascriptInterface
        public boolean openTorrentLink(String url, String json) {
            Intent i = new Intent(Intent.ACTION_VIEW);
            if (url.regionMatches(true, 0, "magnet", 0, 6)) i.setData(Uri.parse(url));
            else i.setDataAndType(Uri.parse(url), "application/x-bittorrent").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.addCategory(Intent.CATEGORY_BROWSABLE);
            try {
                JSONObject d = "\"\"".equals(json) ? new JSONObject() : new JSONObject(json);
                String title = d.optString("title");
                if (!title.isEmpty()) i.putExtra("title", title).putExtra("displayName", title).putExtra("forcename", title);
                String poster = d.optString("poster");
                if (!poster.isEmpty()) i.putExtra("thumbnail", poster).putExtra("poster", poster);
                if (!d.optString("media").isEmpty()) i.putExtra("category", d.optString("media"));
                if (d.optJSONObject("data") != null) i.putExtra("data", d.optJSONObject("data").toString());
            } catch (org.json.JSONException e) {
                Log.w(Main.TAG, "openTorrentLink: " + e.getMessage());
            }
            runOnUiThread(() -> open(i));
            return true;
        }

        // The plugin's Torrents button: the native source list of this episode (the TV's WhereScreen does the same), as a
        // page over Lampa. The card comes as JSON: id, type, name, original, year, imdb, poster, backdrop, season, episode.
        @JavascriptInterface
        public void openSources(String json) {
            Intent i = new Intent(Mobile.this, Main.class).putExtra("sources", json == null ? "" : json);
            // The key entered in the TorBox plugin's settings is the list's key: without it the native list had none
            // (its own Settings → TorBox key is not reachable here) and handed the player magnets.
            runOnUiThread(() -> web.evaluateJavascript("localStorage.getItem('torbox_api_key_b64')", v -> {
                TorBoxDirect.install(FilmixPrefs.of(getSharedPreferences("settings", MODE_PRIVATE))); // Main's own store
                TorBoxDirect.pluginKey(AndroidJsRows.torboxKey(v));
                // the plugin's «Торрент-парсеры» (MaxVol, Jacred) and «Comet» switches ('on'/'off'): the native list has
                // the same two settings, unreachable here, so the plugin's choice is its choice
                web.evaluateJavascript("JSON.stringify([localStorage.getItem('torbox_parsers'),localStorage.getItem('torbox_comet')])", sw -> {
                    try {
                        org.json.JSONArray a = new org.json.JSONArray(new org.json.JSONArray("[" + sw + "]").optString(0, "[]"));
                        // applied only when the plugin's switch CHANGED since the last hand-over: the Sources screen's own
                        // «Open parsers» toggle stands otherwise
                        android.content.SharedPreferences sp = getSharedPreferences("settings", MODE_PRIVATE);
                        android.content.SharedPreferences.Editor e = sp.edit();
                        String parsers = String.valueOf(a.optString(0)), comet = String.valueOf(a.optString(1));
                        if (!parsers.equals(sp.getString("torbox_parsers_plugin_seen", null))) e.putBoolean(TorBoxDirect.PARSERS_KEY, "on".equals(parsers));
                        if (!comet.equals(sp.getString("torbox_comet_plugin_seen", null))) e.putBoolean(TorBoxDirect.COMET_KEY, !"off".equals(comet));
                        e.putString("torbox_parsers_plugin_seen", parsers).putString("torbox_comet_plugin_seen", comet);
                        e.apply();
                    } catch (org.json.JSONException | RuntimeException ignored) {
                        // the native defaults stay
                    }
                });
                // and Lampa's interface language: the list spoke English (the native app's own default)
                withLang(() -> startActivity(i));
            }));
        }

        // Settings → LampaX Mobile (mobile_ui.js): «Проверить обновление» (its version: appVersion above)
        @JavascriptInterface
        public void checkUpdate() {
            Mobile.this.checkUpdate(true);
        }

        @JavascriptInterface
        public void openBrowser(String url) {
            runOnUiThread(() -> open(new Intent(Intent.ACTION_VIEW, Uri.parse(url))));
        }

        @JavascriptInterface
        public void openYoutube(String id) {
            runOnUiThread(() -> open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=" + id))));
        }

        @JavascriptInterface
        public void exit() {
            runOnUiThread(Mobile.this::finish);
        }

        @JavascriptInterface
        public boolean supportsHttpBodyEncoding(String encoding) {
            return "base64".equalsIgnoreCase(encoding);
        }

        @JavascriptInterface
        public void httpReq(String json, int index) {
            HTTP.execute(() -> request(json, index));
        }

        @JavascriptInterface
        public String getResp(String index) {
            String s = answers.remove(index);
            return s == null ? "" : s;
        }

        // Lampa's Settings → Player → «Сбросить плеер по умолчанию»
        @JavascriptInterface
        public void clearDefaultPlayer() {
            getSharedPreferences("settings", MODE_PRIVATE).edit().remove("player").apply();
            say("Выбранный плеер сброшен", "The selected player has been reset",
                "Вибраний плеєр було скинуто", "Абраны плэер скінуты");
        }

        // The Lampa app's own features (Android TV channels, voice input, ad id): none here. Lampa calls
        // them after checkVersion, and a missing method would throw in the page.
        @JavascriptInterface
        public void updateChannel(String where) {
        }

        @JavascriptInterface
        public void voiceStart() {
        }

        @JavascriptInterface
        public String getAdvertisingId() {
            return "";
        }
    }
}
