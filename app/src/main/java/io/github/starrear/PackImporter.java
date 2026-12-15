package io.github.starrear;

import android.content.Context;
import android.content.res.AssetManager;
import android.net.Uri;
import android.util.AtomicFile;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Smart ZIP importer for character packs and full rear-native asset bundles.
 * Auto-detects zip layout and prevents Zip Slip traversal.
 * Host process reads needed assets on demand via RearConfigProvider (no Root required).
 */
final class PackImporter {
    private static final String TAG = "RearNativeImport";
    private static final int MAX_EXTRACT_FILES = 30000;
    private static final long MAX_EXTRACT_BYTES = 4L * 1024L * 1024L * 1024L;
    interface ProgressListener {
        void onProgress(String stage, int percent, int doneFiles, long doneBytes);
    }

    static final class Result {
        final int extractedFiles;
        final String syncError;
        final String error;

        Result(int extractedFiles, String syncError, String error) {
            this.extractedFiles = extractedFiles;
            this.syncError = syncError;
            this.error = error;
        }
    }

    private PackImporter() {}

    static synchronized void installBundledDefaults(Context context) {
        AssetManager assets = context.getAssets();
        File root = CharacterPack.getRootDir(context);
        String assetRoot = "default-packs";
        try {
            for (String entry : assets.list(assetRoot)) {
                installBundledEntry(assets, assetRoot + "/" + entry, new File(root, entry));
            }
        } catch (IOException e) {
            Log.e(TAG, "Cannot install bundled default packs", e);
        }
    }

    private static void installBundledEntry(AssetManager assets, String source, File target)
            throws IOException {
        String[] children = assets.list(source);
        if (children.length > 0) {
            if (!target.isDirectory() && !target.mkdirs()) {
                throw new IOException("Cannot create " + target);
            }
            for (String child : children) {
                installBundledEntry(assets, source + "/" + child, new File(target, child));
            }
            return;
        }
        if (target.isFile()) return;
        AtomicFile output = new AtomicFile(target);
        try (InputStream input = assets.open(source)) {
            FileOutputStream stream = output.startWrite();
            try {
                input.transferTo(stream);
                output.finishWrite(stream);
            } catch (IOException e) {
                output.failWrite(stream);
                throw e;
            }
        }
    }

    static synchronized Result importZip(Context context, Uri uri) {
        return importZip(context, uri, null);
    }

    static synchronized Result importZip(Context context, Uri uri, ProgressListener listener) {
        int extracted = 0;
        try {
            if (listener != null) listener.onProgress("正在准备解压…", -1, 0, 0L);
            File rootDir = CharacterPack.getRootDir(context);
            File charsDir = CharacterPack.getCharactersDir(context);
            if (!charsDir.exists()) charsDir.mkdirs();

            long zipTotalBytes = queryUriSize(context, uri);
            boolean isFullPack = false;
            boolean stripRearNativePrefix = false;
            boolean hasRootManifest = false;
            try (InputStream probeIn = context.getContentResolver().openInputStream(uri)) {
                if (probeIn == null) {
                    return new Result(0, null, "无法打开所选压缩包");
                }
                try (ZipInputStream zprobe = new ZipInputStream(probeIn)) {
                    ZipEntry pe;
                    int probed = 0;
                    while ((pe = zprobe.getNextEntry()) != null && probed < 64) {
                        probed++;
                        String n = pe.getName();
                        if (n == null || n.startsWith("__MACOSX/")) {
                            zprobe.closeEntry();
                            continue;
                        }
                        if (n.startsWith("rear-native/")) {
                            isFullPack = true;
                            stripRearNativePrefix = true;
                            break;
                        }
                        if (n.startsWith("characters/") || n.startsWith("voices/") || n.startsWith("backgrounds/")) {
                            isFullPack = true;
                            break;
                        }
                        if (!n.contains("/") && (n.equals("character.json") || n.endsWith(".model3.json"))) {
                            hasRootManifest = true;
                            break;
                        }
                        zprobe.closeEntry();
                    }
                }
            }

            File targetDir;
            if (isFullPack) {
                targetDir = rootDir;
            } else if (hasRootManifest) {
                String fallbackName = "pack_" + (System.currentTimeMillis() % 100000);
                String lastSeg = uri.getLastPathSegment();
                if (lastSeg != null) {
                    int slash = lastSeg.lastIndexOf('/');
                    if (slash >= 0) lastSeg = lastSeg.substring(slash + 1);
                    if (lastSeg.toLowerCase(Locale.US).endsWith(".zip")) {
                        lastSeg = lastSeg.substring(0, lastSeg.length() - 4);
                    }
                    lastSeg = lastSeg.replaceAll("[^a-zA-Z0-9._-]", "_");
                    if (!lastSeg.isEmpty()) fallbackName = lastSeg;
                }
                targetDir = new File(charsDir, fallbackName);
            } else {
                targetDir = charsDir;
            }
            if (!targetDir.exists()) targetDir.mkdirs();
            String baseCanon = targetDir.getCanonicalPath() + File.separator;

            long totalExtractedBytes = 0L;
            long lastNotifyMs = 0L;
            if (listener != null) listener.onProgress("正在解压资源包", zipTotalBytes > 0 ? 0 : -1, 0, 0L);
            try (InputStream rawIn = context.getContentResolver().openInputStream(uri)) {
                if (rawIn == null) {
                    return new Result(0, null, "无法读取所选压缩包");
                }
                CountingInputStream countingIn = new CountingInputStream(rawIn);
                try (ZipInputStream zin = new ZipInputStream(countingIn)) {
                    ZipEntry entry;
                    byte[] buf = new byte[32768];
                    while ((entry = zin.getNextEntry()) != null) {
                        String name = entry.getName();
                        if (name == null || name.isEmpty() || name.startsWith("__MACOSX/")) {
                            zin.closeEntry();
                            continue;
                        }
                        if (stripRearNativePrefix && name.startsWith("rear-native/")) {
                            name = name.substring("rear-native/".length());
                            if (name.isEmpty()) {
                                zin.closeEntry();
                                continue;
                            }
                        }
                        File outFile = new File(targetDir, name);
                        if (!outFile.getCanonicalPath().startsWith(baseCanon)) {
                            zin.closeEntry();
                            continue;
                        }
                        if (entry.isDirectory()) {
                            outFile.mkdirs();
                        } else {
                            if (extracted >= MAX_EXTRACT_FILES) {
                                return new Result(extracted, null, "压缩包文件数量超出安全上限 (" + MAX_EXTRACT_FILES + ")");
                            }
                            File parent = outFile.getParentFile();
                            if (parent != null && !parent.exists()) parent.mkdirs();
                            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                                int n;
                                while ((n = zin.read(buf)) > 0) {
                                    totalExtractedBytes += n;
                                    if (totalExtractedBytes > MAX_EXTRACT_BYTES) {
                                        return new Result(extracted, null, "压缩包解压体积超出安全上限 (4GB)");
                                    }
                                    fos.write(buf, 0, n);
                                }
                            }
                            extracted++;
                            if (listener != null) {
                                long now = android.os.SystemClock.uptimeMillis();
                                if (now - lastNotifyMs >= 100L) {
                                    lastNotifyMs = now;
                                    int pct = zipTotalBytes > 0
                                            ? (int) Math.min(99L, (countingIn.bytesRead * 100L) / zipTotalBytes)
                                            : -1;
                                    listener.onProgress("正在解压资源包", pct, extracted, totalExtractedBytes);
                                }
                            }
                        }
                        zin.closeEntry();
                    }
                }
            }
            if (listener != null) listener.onProgress("正在完成导入", 100, extracted, totalExtractedBytes);
            return new Result(extracted, null, null);
        } catch (Exception e) {
            Log.e(TAG, "Cannot extract resource pack", e);
            return new Result(extracted, null, e.toString());
        }
    }

    private static long queryUriSize(Context context, Uri uri) {
        try (android.content.res.AssetFileDescriptor afd =
                     context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
            if (afd != null && afd.getLength() > 0L) return afd.getLength();
        } catch (Throwable ignored) {}
        return -1L;
    }

    private static final class CountingInputStream extends java.io.FilterInputStream {
        long bytesRead = 0L;

        CountingInputStream(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws java.io.IOException {
            int b = super.read();
            if (b != -1) bytesRead++;
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws java.io.IOException {
            int n = super.read(b, off, len);
            if (n > 0) bytesRead += n;
            return n;
        }
    }
}
