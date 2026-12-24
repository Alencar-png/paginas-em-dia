package br.com.paginasemdia;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Capas do acervo: baixa em segundo plano, guarda em disco e na memória. */
final class Covers {
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> MEMORY = new LruCache<>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private Covers() {}

    static void load(ImageView view, String url, int maxSide, File cacheDir) {
        view.setTag(url);
        if (url.isEmpty() || !Net.allowed(url)) return;
        Bitmap cached = MEMORY.get(url);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        POOL.execute(() -> {
            Bitmap bitmap = null;
            try {
                File file = cached(url, cacheDir);
                bitmap = decode(file, maxSide);
            } catch (IOException | RuntimeException e) {
                android.util.Log.d("PaginasEmDia", "Capa indisponível", e);
            }
            Bitmap result = bitmap;
            if (result != null) MEMORY.put(url, result);
            MAIN.post(() -> {
                if (result != null && url.equals(view.getTag())) {
                    view.setAlpha(0f);
                    view.setImageBitmap(result);
                    view.animate().alpha(1f).setDuration(180).start();
                }
            });
        });
    }

    private static File cached(String url, File cacheDir) throws IOException {
        File folder = new File(cacheDir, "covers");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Sem espaço para capas.");
        File file = new File(folder, hash(url) + ".img");
        if (file.isFile() && file.length() > 0) return file;
        File temp = File.createTempFile("cover-", ".tmp", folder);
        try (InputStream input = Net.open(url, 4L * 1024 * 1024)) {
            Files.copy(input, temp.toPath(), StandardCopyOption.REPLACE_EXISTING);
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            temp.delete();
        }
        return file;
    }

    private static Bitmap decode(File file, int maxSide) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / (options.inSampleSize * 2) >= maxSide) {
            options.inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    }

    private static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < 16; i++) out.append(String.format(Locale.ROOT, "%02x", digest[i] & 255));
            return out.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
