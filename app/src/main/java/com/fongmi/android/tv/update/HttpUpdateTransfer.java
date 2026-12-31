package com.fongmi.android.tv.update;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.utils.Task;
import com.github.catvod.utils.Path;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import okhttp3.Call;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * HTTP 更新包下载器：支持 Range 时启用 4 线程并发分片，否则自动回退单线程
 */
public final class HttpUpdateTransfer implements UpdateTransfer {

    private static final int THREAD_COUNT = 4;
    private static final long MIN_PARALLEL_SIZE = 2L * 1024 * 1024;
    private static final int BUFFER_SIZE = 16384;

    private final String url;
    private final File file;
    private final long expectedSize;
    private final List<Call> activeCalls = new CopyOnWriteArrayList<>();
    private volatile boolean canceled;
    private volatile ExecutorService pool;
    private Future<?> future;

    public HttpUpdateTransfer(String url, File file, long expectedSize) {
        this.url = UpdateUrl.requireHttpsUrl(url);
        this.file = file;
        this.expectedSize = Math.max(0, expectedSize);
    }

    @Override
    public void start(Callback callback) {
        canceled = false;
        activeCalls.clear();
        future = Task.submit(() -> download(callback));
    }

    @Override
    public void cancel() {
        canceled = true;
        for (Call active : activeCalls) active.cancel();
        activeCalls.clear();
        ExecutorService current = pool;
        if (current != null) current.shutdownNow();
        if (future != null) future.cancel(true);
        Path.clear(file);
    }

    private void download(Callback callback) {
        try {
            long total = expectedSize;
            boolean rangeSupported = probeRangeSupport();
            if (total <= 0 && rangeSupported) total = probeContentLength();
            if (rangeSupported && total >= MIN_PARALLEL_SIZE) {
                downloadParallel(total, callback);
            } else {
                downloadSingle(callback);
            }
            if (canceled) return;
            if (expectedSize > 0 && file.length() != expectedSize) {
                throw new IOException("Download size mismatch");
            }
            App.post(() -> {
                if (!canceled) callback.success(file);
            });
        } catch (Exception e) {
            Path.clear(file);
            if (canceled || isCanceled(e)) return;
            App.post(() -> callback.error(message(e)));
        } finally {
            activeCalls.clear();
            ExecutorService current = pool;
            if (current != null) current.shutdownNow();
            pool = null;
            future = null;
        }
    }

    private boolean probeRangeSupport() {
        Request request = new Request.Builder()
                .url(url)
                .header("Accept-Encoding", "identity")
                .header("Range", "bytes=0-0")
                .build();
        Call call = UpdateHttp.client().newCall(request);
        activeCalls.add(call);
        try (Response response = call.execute()) {
            return response.code() == 206;
        } catch (Exception ignored) {
            return false;
        } finally {
            activeCalls.remove(call);
        }
    }

    private long probeContentLength() {
        Request request = new Request.Builder()
                .url(url)
                .head()
                .header("Accept-Encoding", "identity")
                .build();
        Call call = UpdateHttp.client().newCall(request);
        activeCalls.add(call);
        try (Response response = call.execute()) {
            if (!response.isSuccessful()) return 0;
            String len = response.header("Content-Length");
            return len == null ? 0 : Long.parseLong(len);
        } catch (Exception ignored) {
            return 0;
        } finally {
            activeCalls.remove(call);
        }
    }

    private void downloadParallel(long total, Callback callback) throws Exception {
        Path.create(file);
        try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
            raf.setLength(total);
        }

        int threads = THREAD_COUNT;
        long chunkSize = total / threads;
        AtomicLong downloaded = new AtomicLong();
        AtomicLong lastBytes = new AtomicLong();
        AtomicLong lastTime = new AtomicLong(System.currentTimeMillis());
        long startTime = lastTime.get();
        postProgress(callback, 0, 0, total, 0, 0);

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        pool = executor;
        List<Future<?>> futures = new ArrayList<>(threads);
        for (int i = 0; i < threads; i++) {
            final long start = i * chunkSize;
            final long end = (i == threads - 1) ? total - 1 : (start + chunkSize - 1);
            futures.add(executor.submit(() -> {
                downloadChunk(start, end, total, downloaded, lastBytes, lastTime, startTime, callback);
                return null;
            }));
        }
        try {
            for (Future<?> f : futures) {
                if (canceled) throw new IOException("Canceled");
                f.get();
            }
        } finally {
            executor.shutdownNow();
            pool = null;
        }
        long finished = downloaded.get();
        if (finished != total) throw new IOException("Download incomplete");
        postProgress(callback, 100, finished, total, 0, System.currentTimeMillis() - startTime);
    }

    private void downloadChunk(long start, long end, long total, AtomicLong downloaded, AtomicLong lastBytes, AtomicLong lastTime, long startTime, Callback callback) throws IOException {
        Request request = new Request.Builder()
                .url(url)
                .header("Accept-Encoding", "identity")
                .header("Range", "bytes=" + start + "-" + end)
                .build();
        Call call = UpdateHttp.client().newCall(request);
        activeCalls.add(call);
        try (Response response = call.execute()) {
            if (response.code() != 206) throw new IOException("Range not supported: HTTP " + response.code());
            ResponseBody body = response.body();
            if (body == null) throw new IOException("Download failed: empty response");
            long expected = end - start + 1;
            long written = 0;
            byte[] buffer = new byte[BUFFER_SIZE];
            try (InputStream in = body.byteStream(); RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
                raf.seek(start);
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (canceled || Thread.currentThread().isInterrupted()) throw new IOException("Canceled");
                    raf.write(buffer, 0, count);
                    written += count;
                    long totalDone = downloaded.addAndGet(count);
                    long now = System.currentTimeMillis();
                    long prev = lastTime.get();
                    if (now - prev >= 500 && lastTime.compareAndSet(prev, now)) {
                        long prevBytes = lastBytes.getAndSet(totalDone);
                        long speed = (totalDone - prevBytes) * 1000 / Math.max(1, now - prev);
                        int progress = (int) Math.min(99, totalDone * 100 / total);
                        postProgress(callback, progress, totalDone, total, Math.max(0, speed), now - startTime);
                    }
                }
            }
            if (written != expected) throw new IOException("Chunk incomplete");
        } finally {
            activeCalls.remove(call);
        }
    }

    private void downloadSingle(Callback callback) throws IOException {
        Request request = new Request.Builder().url(url).header("Accept-Encoding", "identity").build();
        Call call = UpdateHttp.client().newCall(request);
        activeCalls.add(call);
        try (Response response = call.execute()) {
            if (!response.isSuccessful()) throw new IOException("Download failed: HTTP " + response.code());
            ResponseBody body = response.body();
            if (body == null) throw new IOException("Download failed: empty response");
            if (expectedSize > 0 && body.contentLength() > 0 && body.contentLength() != expectedSize) {
                throw new IOException("Download size mismatch");
            }
            stream(body.byteStream(), body.contentLength(), callback);
        } finally {
            activeCalls.remove(call);
        }
    }

    private void stream(InputStream source, long length, Callback callback) throws IOException {
        try (BufferedInputStream input = new BufferedInputStream(source); FileOutputStream output = new FileOutputStream(Path.create(file))) {
            byte[] buffer = new byte[BUFFER_SIZE];
            long bytes = 0;
            long start = System.currentTimeMillis();
            long lastTime = start;
            long lastBytes = 0;
            int lastProgress = -1;
            postProgress(callback, length > 0 ? 0 : -1, 0, length, 0, 0);
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (canceled || Thread.currentThread().isInterrupted()) throw new IOException("Canceled");
                output.write(buffer, 0, count);
                bytes += count;
                if (expectedSize > 0 && bytes > expectedSize) throw new IOException("Download exceeds expected size");
                long now = System.currentTimeMillis();
                int progress = length > 0 ? (int) (bytes * 100 / length) : -1;
                if (progress == lastProgress && now - lastTime < 1000) continue;
                long speed = (bytes - lastBytes) * 1000 / Math.max(1, now - lastTime);
                postProgress(callback, progress, bytes, length, speed, now - start);
                lastProgress = progress;
                lastTime = now;
                lastBytes = bytes;
            }
            if (length > 0 && bytes != length) throw new IOException("Download incomplete");
            if (expectedSize > 0 && bytes != expectedSize) throw new IOException("Download size mismatch");
        }
    }

    private void postProgress(Callback callback, int progress, long bytes, long total, long speed, long elapsed) {
        App.post(() -> {
            if (!canceled) callback.progress(progress, bytes, total, speed, elapsed);
        });
    }

    private boolean isCanceled(Exception e) {
        String message = e.getMessage();
        return "Canceled".equals(message) || "Socket closed".equals(message);
    }

    private String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
