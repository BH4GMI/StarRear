package io.github.rearnative;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Smart ZIP importer for character packs and full rear-native asset bundles.
 * Auto-detects zip layout, prevents Zip Slip traversal, and syncs extracted
 * assets into the MIUI rear-screen host via su.
 */
final class PackImporter {
    private static final String TAG = "RearNativeImport";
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

    static synchronized Result importZip(Context context, Uri uri) {
        int extracted = 0;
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
            String syncError = extracted > 0 ? syncToHost(context) : null;
            return new Result(extracted, syncError, null);
        } catch (Exception e) {
            Log.e(TAG, "Cannot extract resource pack", e);
            return new Result(extracted, null, e.toString());
        }
    }

    static synchronized String syncToHost(Context context) {
        String src = CharacterPack.getRootDir(context).getAbsolutePath();
        // Use the host's app UID and SELinux categories, including for newly copied files.
        String command = "set -e\n"
                + "src='" + src.replace("'", "'\\''") + "'\n"
                + "host='/data/user/0/" + RearConfigProvider.HOST + "'\n"
                + "dst=\"$host/files/rear-native\"\n"
                + "owner=$(stat -c %u:%g \"$host\")\n"
                + "context=$(ls -Zd \"$host\")\n"
                + "context=${context%% *}\n"
                + "mkdir -p \"$dst\"\n"
                + "chown \"$owner\" \"$dst\"\n"
                + "chcon \"$context\" \"$dst\"\n"
                + "chmod u+rwx \"$dst\"\n"
                + "for section in characters voices backgrounds; do\n"
                + "    [ -d \"$src/$section\" ] || continue\n"
                + "    mkdir -p \"$dst/$section\"\n"
                + "    cp -rf \"$src/$section/.\" \"$dst/$section/\"\n"
                + "    chown -R \"$owner\" \"$dst/$section\"\n"
                + "    chcon -R \"$context\" \"$dst/$section\"\n"
                + "    chmod -R u+rwX \"$dst/$section\"\n"
                + "done\n"
                + "for manifest in \"$src\"/characters/*/character.json; do\n"
                + "    [ -f \"$manifest\" ] || continue\n"
                + "    relative=${manifest#\"$src\"/}\n"
                + "    if ! cmp -s \"$manifest\" \"$dst/$relative\"; then\n"
                + "        echo \"Manifest verification failed: $relative\" >&2\n"
                + "        exit 1\n"
                + "    fi\n"
                + "done\n";
        try {
            Process process = new ProcessBuilder("su", "-M", "-c", command)
                    .redirectErrorStream(true).start();
            StringBuilder output = new StringBuilder();
            try (InputStreamReader reader = new InputStreamReader(
                    process.getInputStream(), StandardCharsets.UTF_8)) {
                char[] buffer = new char[1024];
                int count;
                while ((count = reader.read(buffer)) != -1) {
                    if (output.length() < 4096) {
                        output.append(buffer, 0, Math.min(count, 4096 - output.length()));
                    }
                }
            }
            int exitCode = process.waitFor();
            if (exitCode == 0) return null;
            Log.e(TAG, "Host asset sync failed (" + exitCode + "): " + output);
            return "同步命令退出码 " + exitCode;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Log.e(TAG, "Host asset sync interrupted", e);
            return "同步已中断";
        } catch (Exception e) {
            Log.e(TAG, "Cannot sync assets to host", e);
            return "无法执行 Root 同步";
        }
    }
}
