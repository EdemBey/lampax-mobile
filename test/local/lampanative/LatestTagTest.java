package local.lampanative;

class LatestTagTest {
    void testTag() {
        assert LatestTag.page("me/app").equals("https://github.com/me/app/releases/latest");
        assert LatestTag.of("https://github.com/me/app/releases/tag/v1.2.0").equals("v1.2.0");
        assert LatestTag.of("https://github.com/me/app/releases").isEmpty() && LatestTag.of(null).isEmpty();
    }
}
