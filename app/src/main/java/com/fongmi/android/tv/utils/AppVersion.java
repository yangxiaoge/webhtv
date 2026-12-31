package com.fongmi.android.tv.utils;

import com.fongmi.android.tv.BuildConfig;

public final class AppVersion {

    private AppVersion() {
    }

    public static String fullName() {
        String tag = BuildConfig.BUILD_TAG == null ? "" : BuildConfig.BUILD_TAG.trim();
        if (tag.isEmpty()) tag = BuildConfig.VERSION_NAME + "-" + BuildConfig.BUILD_TIME;
        return stripPrefix(tag);
    }

    public static boolean isCurrent(String name) {
        return stripPrefix(name).equals(stripPrefix(fullName()));
    }

    /**
     * 同 versionCode 下按末尾 12 位构建时间戳判断远端是否更新
     */
    public static boolean isNewer(String remoteName) {
        String remote = extractBuildTime(remoteName);
        String local = extractBuildTime(fullName());
        if (!remote.isEmpty() && !local.isEmpty()) return remote.compareTo(local) > 0;
        return !isCurrent(remoteName);
    }

    private static String extractBuildTime(String value) {
        String text = stripPrefix(value);
        int idx = text.lastIndexOf('-');
        if (idx < 0 || idx >= text.length() - 1) return "";
        String suffix = text.substring(idx + 1);
        return suffix.matches("\\d{12}") ? suffix : "";
    }

    public static String stripPrefix(String value) {
        if (value == null) return "";
        value = value.trim();
        return value.startsWith("v") && value.length() > 1 && Character.isDigit(value.charAt(1)) ? value.substring(1) : value;
    }
}
