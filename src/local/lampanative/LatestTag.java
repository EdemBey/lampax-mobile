package local.lampanative;

/**
 * The latest release's version without GitHub's API, which answers 60 times an hour per address, one that a provider's or
 * a VPN's users share: the page releases/latest leads to .../releases/tag/&lt;tag&gt;.
 * shortcut: a copy of lampa-native's Update.page/tag, goes when the submodule is moved past the source plugins.
 */
final class LatestTag {
    private LatestTag() {}

    static String page(String repo) {
        return "https://github.com/" + repo + "/releases/latest";
    }

    // From that page's Location; "" when there is no release yet.
    static String of(String location) {
        int at = location == null ? -1 : location.indexOf("/releases/tag/");
        return at < 0 ? "" : location.substring(at + "/releases/tag/".length());
    }
}
