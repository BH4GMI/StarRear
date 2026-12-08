package io.github.rearnative;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Smart ZIP importer for character packs and full rear-native asset bundles.
 * Auto-detects zip layout, prevents Zip Slip traversal, and syncs extracted
 * assets into the MIUI rear-screen host via su.
 */
final class PackImporter {
    static final class Result {
        final int extractedFiles;
        final boolean syncedToHost;
        final String error;

        Result(int extractedFiles, boolean syncedToHost, String error) {
            this.extractedFiles = extractedFiles;
            this.syncedToHost = syncedToHost;
            this.error = error;
        }
    }

    private PackImporter() {}

    static Result importZip(Context context, Uri uri) {
        int extracted = 0;
        boolean syncedToHost = false;
        try {
            File rootDir = CharacterPack.getRootDir(context);
            File charsDir = CharacterPack.getCharactersDir(context);
            if (!charsDir.exists()) charsDir.mkdirs();

            boolean isFullPack = false;
            boolean stripRearNativePrefix = false;
            boolean hasRootManifest = false;
            try (InputStream probeIn = context.getContentResolver().openInputStream(uri);
                 ZipInputStream zprobe = new ZipInputStream(probeIn)) {
                ZipEntry pe;
                while ((pe = zprobe.getNextEntry()) != null) {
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
                    }
                    zprobe.closeEntry();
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

            try (InputStream rawIn = context.getContentResolver().openInputStream(uri);
                 ZipInputStream zin = new ZipInputStream(rawIn)) {
                ZipEntry entry;
                byte[] buf = new byte[16384];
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
                        File parent = outFile.getParentFile();
                        if (parent != null && !parent.exists()) parent.mkdirs();
                        try (FileOutputStream fos = new FileOutputStream(outFile)) {
                            int n;
                            while ((n = zin.read(buf)) > 0) {
                                fos.write(buf, 0, n);
                            }
                        }
                        extracted++;
                    }
                    zin.closeEntry();
                }
            }
            if (extracted > 0) {
                syncedToHost = syncRootToHost(rootDir);
            }
            return new Result(extracted, syncedToHost, null);
        } catch (Throwable t) {
            return new Result(extracted, syncedToHost, t.getMessage());
        }
    }

    private static boolean syncRootToHost(File rootDir) {
        try {
            String srcPath = rootDir.getAbsolutePath();
            String dstPath = "/data/user/0/" + RearConfigProvider.HOST + "/files/rear-native";
            Process p = Runtime.getRuntime().exec(new String[]{
                    "su", "-c",
                    "mkdir -p \"" + dstPath + "\" && cp -rf \"" + srcPath + "/.\" \"" + dstPath + "/\" && chmod -R a+rX \"" + dstPath + "\""
            });
            return p.waitFor() == 0;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
