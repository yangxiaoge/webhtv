package com.fongmi.android.tv.download;

import android.text.TextUtils;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.bean.Download;
import com.github.catvod.net.OkHttp;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.util.Map;

import okhttp3.Call;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 直链视频下载器，基于 OkHttp 支持 Range 断点续传、暂停、取消与速度采样
 */
public class DirectDownloader implements VideoDownloader {

    private static final long PROGRESS_INTERVAL_MS = 500;
    private static final int BUFFER_SIZE = 16 * 1024;

    private final Download task;
    private final File target;
    private volatile Call call;
    private volatile boolean paused;
    private volatile boolean canceled;

    public DirectDownloader(Download task, File target) {
        this.task = task;
        this.target = target;
    }

    static void applyHeaders(Request.Builder builder, String headerJson) {
        if (TextUtils.isEmpty(headerJson)) return;
        try {
            Type type = TypeToken.getParameterized(Map.class, String.class, String.class).getType();
            Map<String, String> headers = App.gson().fromJson(headerJson, type);
            if (headers == null) return;
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (!TextUtils.isEmpty(entry.getKey()) && entry.getValue() != null) {
                    builder.header(entry.getKey(), entry.getValue());
                }
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public void start(Callback callback) {
        paused = false;
        canceled = false;
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        new Thread(() -> execute(callback), "direct-dl-" + task.getId().substring(0, Math.min(8, task.getId().length()))).start();
    }

    @Override
    public void pause() {
        paused = true;
        cancelCall();
    }

    @Override
    public void cancel() {
        canceled = true;
        cancelCall();
    }

    private void cancelCall() {
        Call current = call;
        if (current != null) current.cancel();
    }

    private void execute(Callback callback) {
        File partFile = new File(target.getAbsolutePath() + ".part");
        long existing = partFile.isFile() ? partFile.length() : 0;
        try {
            Request.Builder builder = new Request.Builder().url(task.getUrl()).tag(task.getId());
            applyHeaders(builder, task.getHeader());
            if (existing > 0) builder.header("Range", "bytes=" + existing + "-");
            Call current = OkHttp.client().newCall(builder.build());
            call = current;
            if (paused || canceled) {
                current.cancel();
                if (paused) callback.onPaused();
                return;
            }
            try (Response response = current.execute()) {
                if (response.code() == 416 && existing > 0) {
                    if (partFile.renameTo(target)) {
                        callback.onSuccess(target);
                        return;
                    }
                }
                if (!response.isSuccessful()) {
                    throw new IOException("HTTP " + response.code());
                }
                boolean append = existing > 0 && response.code() == 206;
                if (!append) existing = 0;
                ResponseBody body = response.body();
                if (body == null) throw new IOException("Empty response body");
                long contentLen = body.contentLength();
                long total = contentLen > 0 ? contentLen + existing : task.getTotalSize();

                long downloaded = existing;
                long sampleTime = System.currentTimeMillis();
                long sampleBytes = downloaded;
                long lastNotify = 0;
                byte[] buffer = new byte[BUFFER_SIZE];

                try (InputStream in = body.byteStream(); FileOutputStream out = new FileOutputStream(partFile, append)) {
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        if (canceled) return;
                        if (paused) {
                            callback.onPaused();
                            return;
                        }
                        out.write(buffer, 0, read);
                        downloaded += read;
                        long now = System.currentTimeMillis();
                        if (now - lastNotify >= PROGRESS_INTERVAL_MS) {
                            lastNotify = now;
                            long elapsed = Math.max(1, now - sampleTime);
                            long speed = (downloaded - sampleBytes) * 1000L / elapsed;
                            if (elapsed >= 1000) {
                                sampleTime = now;
                                sampleBytes = downloaded;
                            }
                            int progress = total > 0 ? (int) Math.min(99, downloaded * 100L / total) : task.getProgress();
                            callback.onProgress(progress, downloaded, total, Math.max(0, speed));
                        }
                    }
                }
                if (canceled) return;
                if (paused) {
                    callback.onPaused();
                    return;
                }
                if (target.exists()) target.delete();
                if (!partFile.renameTo(target)) {
                    throw new IOException("Rename failed: " + target.getName());
                }
                callback.onProgress(100, downloaded, downloaded, 0);
                callback.onSuccess(target);
            }
        } catch (Exception e) {
            if (canceled) return;
            if (paused) callback.onPaused();
            else callback.onError(TextUtils.isEmpty(e.getMessage()) ? "Download error" : e.getMessage());
        } finally {
            call = null;
        }
    }
}
