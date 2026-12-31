package com.fongmi.android.tv.bean;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

import com.fongmi.android.tv.db.DownloadDatabase;
import com.fongmi.android.tv.impl.Diffable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Objects;

/**
 * 离线视频下载任务实体，存储于独立的 DownloadDatabase
 */
@Entity
public class Download implements Diffable<Download> {

    public static final int STATE_PENDING = 0;
    public static final int STATE_DOWNLOADING = 1;
    public static final int STATE_PAUSED = 2;
    public static final int STATE_ERROR = 3;
    public static final int STATE_COMPLETED = 4;

    @NonNull
    @PrimaryKey
    private String id;
    private String vodPic;
    private String vodName;
    private String url;
    private String header;
    private String savePath;
    private String fileName;
    private String mimeType;
    private String error;
    private int status;
    private int progress;
    private long totalSize;
    private long downloadedSize;
    private long createTime;

    @Ignore
    private long speed;

    public Download(@NonNull String id, String vodPic, String vodName, String url, String header) {
        this.id = id;
        this.vodPic = vodPic;
        this.vodName = vodName;
        this.url = url;
        this.header = header;
        this.status = STATE_PENDING;
        this.createTime = System.currentTimeMillis();
    }

    public static String createId(String url) {
        String source = TextUtils.isEmpty(url) ? "" : url;
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(source.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception ignored) {
            return Integer.toHexString(source.hashCode());
        }
    }

    public static Download find(String id) {
        if (TextUtils.isEmpty(id)) return null;
        return DownloadDatabase.get().getDownloadDao().find(id);
    }

    public static List<Download> get() {
        return DownloadDatabase.get().getDownloadDao().findAll();
    }

    public static void delete(String id) {
        if (TextUtils.isEmpty(id)) return;
        DownloadDatabase.get().getDownloadDao().delete(id);
    }

    public static void clear() {
        DownloadDatabase.get().getDownloadDao().clear();
    }

    @NonNull
    public String getId() {
        return id;
    }

    public void setId(@NonNull String id) {
        this.id = id;
    }

    public String getVodPic() {
        return vodPic == null ? "" : vodPic;
    }

    public void setVodPic(String vodPic) {
        this.vodPic = vodPic;
    }

    public String getVodName() {
        return vodName == null ? "" : vodName;
    }

    public void setVodName(String vodName) {
        this.vodName = vodName;
    }

    public String getUrl() {
        return url == null ? "" : url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getHeader() {
        return header == null ? "" : header;
    }

    public void setHeader(String header) {
        this.header = header;
    }

    public String getSavePath() {
        return savePath == null ? "" : savePath;
    }

    public void setSavePath(String savePath) {
        this.savePath = savePath;
    }

    public String getFileName() {
        return fileName == null ? "" : fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getMimeType() {
        return mimeType == null ? "" : mimeType;
    }

    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }

    public String getError() {
        return error == null ? "" : error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public int getStatus() {
        return status;
    }

    public void setStatus(int status) {
        this.status = status;
    }

    public int getProgress() {
        return progress;
    }

    public void setProgress(int progress) {
        this.progress = Math.max(0, Math.min(100, progress));
    }

    public long getTotalSize() {
        return totalSize;
    }

    public void setTotalSize(long totalSize) {
        this.totalSize = totalSize;
    }

    public long getDownloadedSize() {
        return downloadedSize;
    }

    public void setDownloadedSize(long downloadedSize) {
        this.downloadedSize = downloadedSize;
    }

    public long getCreateTime() {
        return createTime;
    }

    public void setCreateTime(long createTime) {
        this.createTime = createTime;
    }

    public long getSpeed() {
        return speed;
    }

    public void setSpeed(long speed) {
        this.speed = speed;
    }

    public boolean isCompleted() {
        return status == STATE_COMPLETED;
    }

    public boolean isDownloading() {
        return status == STATE_DOWNLOADING;
    }

    public boolean isM3u8() {
        return "application/x-mpegurl".equalsIgnoreCase(mimeType) || getUrl().toLowerCase().contains(".m3u8");
    }

    /**
     * 智能拆分剧名与集名，兼容中文网盘长文件名与英文带空格剧名
     */
    public String getSeriesName() {
        String name = getVodName().trim();
        int idx = findSplitIndex(name);
        return idx > 0 ? name.substring(0, idx).trim() : name;
    }

    public String getEpisodeLabel() {
        String name = getVodName().trim();
        int idx = findSplitIndex(name);
        return idx > 0 ? name.substring(idx + 1).trim() : name;
    }

    /**
     * 返回适合下载列表展示的简洁集名；长网盘文件名优先提炼集数与清晰度
     */
    public String getDisplayEpisodeLabel() {
        String raw = getEpisodeLabel();
        if (raw.length() <= 20) return raw;
        java.util.regex.Matcher ep = EPISODE_PATTERN.matcher(raw);
        if (!ep.find()) return raw;
        String token = ep.group().toUpperCase(java.util.Locale.ROOT);
        java.util.regex.Matcher res = RESOLUTION_PATTERN.matcher(raw);
        if (res.find()) return token + " · " + res.group();
        return token;
    }

    private static final java.util.regex.Pattern SPLIT_MARKER_PATTERN = java.util.regex.Pattern.compile(
            "\\s+(?=(?:第\\s*\\d+\\s*[集话期]|S\\d+E\\d+|EP?\\d+|\\[|\\d{3,4}[pP]|4[kK]|HD|BD|TC|TS|抢先|国语|粤语|中字))",
            java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern EPISODE_PATTERN = java.util.regex.Pattern.compile(
            "(?:第\\s*\\d+\\s*[集话期]|S\\d+E\\d+|EP\\d+|(?<![A-Za-z0-9])E\\d{1,3}(?![A-Za-z0-9]))",
            java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern RESOLUTION_PATTERN = java.util.regex.Pattern.compile(
            "(?:2160[pP]|1080[pP]|720[pP]|4[kK])",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * 用于二级剧集列表自然排序，确保第2集排在第10集前面
     */
    public static int compareEpisodeNatural(Download a, Download b) {
        String la = a == null ? "" : a.getDisplayEpisodeLabel();
        String lb = b == null ? "" : b.getDisplayEpisodeLabel();
        int na = extractEpisodeNumber(la);
        int nb = extractEpisodeNumber(lb);
        if (na >= 0 && nb >= 0 && na != nb) return Integer.compare(na, nb);
        return la.compareToIgnoreCase(lb);
    }

    private static int extractEpisodeNumber(String label) {
        if (TextUtils.isEmpty(label)) return -1;
        java.util.regex.Matcher sxe = SEASON_EP_NUMBER_PATTERN.matcher(label);
        if (sxe.find()) {
            try {
                return Integer.parseInt(sxe.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        java.util.regex.Matcher num = FIRST_NUMBER_PATTERN.matcher(label);
        if (num.find()) {
            try {
                return Integer.parseInt(num.group());
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    private static final java.util.regex.Pattern SEASON_EP_NUMBER_PATTERN = java.util.regex.Pattern.compile(
            "(?:S\\d+E|EP|第\\s*)(\\d+)",
            java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern FIRST_NUMBER_PATTERN = java.util.regex.Pattern.compile("\\d+");

    private static int findSplitIndex(String name) {
        java.util.regex.Matcher m = SPLIT_MARKER_PATTERN.matcher(name);
        if (m.find() && m.start() > 0) return m.start();
        return name.lastIndexOf(' ');
    }

    public Download save() {
        DownloadDatabase.get().getDownloadDao().insertOrUpdate(this);
        return this;
    }

    public Download delete() {
        DownloadDatabase.get().getDownloadDao().delete(id);
        return this;
    }

    @Override
    public boolean isSameItem(Download other) {
        return other != null && id.equals(other.id);
    }

    @Override
    public boolean isSameContent(Download other) {
        return other != null
                && status == other.status
                && progress == other.progress
                && downloadedSize == other.downloadedSize
                && totalSize == other.totalSize
                && speed == other.speed
                && Objects.equals(getVodName(), other.getVodName())
                && Objects.equals(getError(), other.getError());
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof Download that)) return false;
        return id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
