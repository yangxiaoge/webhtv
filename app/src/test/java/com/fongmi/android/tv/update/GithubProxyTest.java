package com.fongmi.android.tv.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class GithubProxyTest {

    private static final String ASSET = "https://github.com/fish2018/webhtv/releases/download/v1/mobile-arm64_v8a.apk";

    @Test
    public void rewritesKnownProxyModes() {
        assertEquals(
                "https://gh.monlor.com/https://github.com/fish2018/webhtv/releases/download/v1/mobile-arm64_v8a.apk",
                GithubProxy.resolve("gh_monlor", "", "").rewrite(ASSET));
        assertEquals(
                "https://gh-proxy.com/https://github.com/fish2018/webhtv/releases/download/v1/mobile-arm64_v8a.apk",
                GithubProxy.resolve("gh_proxy_com", "", "").rewrite(ASSET));
        assertEquals(
                "https://proxy.example/github.com/fish2018/webhtv/releases/download/v1/mobile-arm64_v8a.apk",
                GithubProxy.resolve(GithubProxy.CUSTOM, "https://proxy.example", GithubProxy.MODE_STRIP_SCHEME).rewrite(ASSET));
    }

    @Test
    public void rejectsUnsafeCustomOrigins() {
        assertThrows(IllegalArgumentException.class, () -> GithubProxy.resolve(GithubProxy.CUSTOM, "http://proxy.example", GithubProxy.MODE_FULL_URL));
        assertThrows(IllegalArgumentException.class, () -> GithubProxy.resolve(GithubProxy.CUSTOM, "https://user:pass@proxy.example", GithubProxy.MODE_FULL_URL));
        assertThrows(IllegalArgumentException.class, () -> GithubProxy.resolve(GithubProxy.CUSTOM, "https://proxy.example/path", GithubProxy.MODE_FULL_URL));
    }
}
