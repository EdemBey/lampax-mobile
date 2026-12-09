# LampaX Mobile

LampaX for phones: [Lampa](https://lampa.mx) itself in a WebView, so its interface and JavaScript plugins work as in a
browser, with LampaX's own parts for what the plugins can't do alone:

- the helper server of [lampa-torbox](https://github.com/EdemBey/lampa-torbox) (`server/`) on the phone, at
  `127.0.0.1`: Alloha and Turbo (with obrut's human check on the app's own screen);
- Lampa's Android bridge (`AndroidJS`, as in [lampa-app/LAMPA](https://github.com/lampa-app/LAMPA)): videos and
  torrents open in an external player (DDD, with the plugin's qualities, voices, intro and credits) and the
  position comes back to Lampa; plugins' requests go without the browser's CORS.

The shared code is the TV app's, [lampa-native](https://github.com/EdemBey/lampa-native) (branch `lampax`), a
submodule; this repository holds only what is the phone app's own.

```sh
git clone --recurse-submodules https://github.com/EdemBey/lampax-mobile.git
tools/check.sh             # lampa-native's checks, then this app's classes and tests
CRONET=1 ./build.sh        # build/lampax-mobile-cronet.apk, for Android 9-13; without CRONET for 14+
git submodule update --remote lampa-native   # take the TV app's latest shared code
```
