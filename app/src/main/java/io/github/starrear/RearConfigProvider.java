package io.github.starrear;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * Exposes configuration to com.xiaomi.subscreencenter and accepts status / character reports
 * strictly from the host UID.
 */
public final class RearConfigProvider extends ContentProvider {
    public static final String HOST = "com.xiaomi.subscreencenter";
    public static final String AUTHORITY = "io.github.starrear.config";
    public static final String ACTION_CONFIG_CHANGED = "io.github.starrear.CONFIG_CHANGED";
    public static final String EXTRA_RELOAD_CHARACTER_ASSETS = "reloadCharacterAssets";
    public static final String ACTION_PREVIEW_SURFACE = "io.github.starrear.PREVIEW_SURFACE";
    public static final String ACTION_PREVIEW_TOUCH = "io.github.starrear.PREVIEW_TOUCH";
    public static final String ACTION_PREVIEW_ACTION = "io.github.starrear.PREVIEW_ACTION";
    public static final String EXTRA_PREVIEW_ACTION = "actionName";
    public static final String ACTION_MUSIC_STATE = "io.github.starrear.MUSIC_STATE";
    public static final Uri URI = Uri.parse("content://" + AUTHORITY);
    public static final Uri BG_IMAGE_URI = Uri.parse("content://" + AUTHORITY + "/bg/image");
    public static final Uri BG_VIDEO_URI = Uri.parse("content://" + AUTHORITY + "/bg/video");
    public static final Uri MUSIC_COVER_URI = Uri.parse("content://" + AUTHORITY + "/bg/music_cover");
    public static final String ASSET_PATH_PREFIX = "/asset/";

    public static Uri assetUri(String relativePath) {
        return Uri.parse("content://" + AUTHORITY + ASSET_PATH_PREFIX + Uri.encode(relativePath, "/"));
    }

    public static File getMusicCoverFile(Context context) {
        return new File(getBgDir(context), "music_cover.jpg");
    }

    public static File getBgDir(Context context) {
        File dir = new File(context.getFilesDir(), "rear-native-bg");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    public static File getBgImageFile(Context context) {
        return new File(getBgDir(context), "bg_image.jpg");
    }

    public static File getBgVideoFile(Context context) {
        return new File(getBgDir(context), "bg_video.mp4");
    }

    public static final String METHOD_CONFIG = "config";
    public static final String METHOD_REPORT_CHARACTERS = "reportCharacters";
    public static final String METHOD_REPORT_STATUS = "reportStatus";
    public static final String METHOD_REPORT_DIAG = "reportDiag";
    public static final String METHOD_LIST_CHARACTER_FILES = "listCharacterFiles";
    public static final String EXTRA_FILE_PATHS = "paths";
    public static final String EXTRA_FILE_SIZES = "sizes";

    static final String PREF_CHARACTERS_JSON = "reportedCharacters";
    static final String PREF_STATUS = "reportedStatus";
    static final String PREF_STATUS_TIME = "reportedStatusTime";
    static final String PREF_DIAG = "reportedDiag";
    static final String PREF_DIAG_TIME = "reportedDiagTime";

    public static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("rear_native_config", Context.MODE_PRIVATE);
    }

    @Override
    public boolean onCreate() {
        Context context = getContext();
        if (context != null) PackImporter.installBundledDefaults(context);
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Context context = getContext();
        if (context == null) return Bundle.EMPTY;
        SharedPreferences prefs = prefs(context);

        int callingUid = Binder.getCallingUid();
        boolean callerAllowed = (callingUid == android.os.Process.myUid());
        if (!callerAllowed) {
            String[] packages = context.getPackageManager().getPackagesForUid(callingUid);
            callerAllowed = (packages != null && Arrays.asList(packages).contains(HOST));
        }

        if (METHOD_CONFIG.equals(method)) {
            if (!callerAllowed) {
                throw new SecurityException("Host or self UID required");
            }
            return RearConfig.fromPrefs(prefs).toBundle();
        }

        if (METHOD_REPORT_CHARACTERS.equals(method)
                || METHOD_REPORT_STATUS.equals(method)
                || METHOD_REPORT_DIAG.equals(method)) {
            if (!callerAllowed) {
                throw new SecurityException("Host or self UID required");
            }
            if (METHOD_REPORT_CHARACTERS.equals(method)) {
                String json = arg == null ? "[]" : arg;
                prefs.edit().putString(PREF_CHARACTERS_JSON, json).apply();
            } else if (METHOD_REPORT_STATUS.equals(method)) {
                String val = arg == null ? "" : arg.substring(0, Math.min(400, arg.length()));
                prefs.edit()
                        .putString(PREF_STATUS, val)
                        .putLong(PREF_STATUS_TIME, System.currentTimeMillis())
                        .apply();
            } else {
                String val = arg == null ? "" : arg.substring(0, Math.min(12000, arg.length()));
                prefs.edit()
                        .putString(PREF_DIAG, val)
                        .putLong(PREF_DIAG_TIME, System.currentTimeMillis())
                        .apply();
            }
            return Bundle.EMPTY;
        }

        if (METHOD_LIST_CHARACTER_FILES.equals(method)) {
            if (!callerAllowed) {
                throw new SecurityException("Host or self UID required");
            }
            return listCharacterFiles(context, arg);
        }

        throw new IllegalArgumentException("Unsupported call: " + method);
    }

    private static Bundle listCharacterFiles(Context context, String characterId) {
        Bundle out = new Bundle();
        ArrayList<String> paths = new ArrayList<>();
        ArrayList<Long> sizeList = new ArrayList<>();
        if (characterId != null && !characterId.isEmpty()
                && !characterId.contains("/") && !characterId.contains("\\") && !characterId.contains("..")) {
            File rootDir = CharacterPack.getRootDir(context);
            File charDir = new File(CharacterPack.getCharactersDir(context), characterId);
            if (charDir.isDirectory()) {
                collectFilesRecursive(rootDir, charDir, paths, sizeList);
            }
        }
        long[] sizes = new long[sizeList.size()];
        for (int i = 0; i < sizes.length; i++) sizes[i] = sizeList.get(i);
        out.putStringArrayList(EXTRA_FILE_PATHS, paths);
        out.putLongArray(EXTRA_FILE_SIZES, sizes);
        return out;
    }

    private static void collectFilesRecursive(File rootDir, File dir, ArrayList<String> paths, ArrayList<Long> sizes) {
        File[] children = dir.listFiles();
        if (children == null) return;
        String rootPrefix = rootDir.getAbsolutePath() + File.separator;
        for (File f : children) {
            if (f.isDirectory()) {
                collectFilesRecursive(rootDir, f, paths, sizes);
            } else if (f.isFile()) {
                String abs = f.getAbsolutePath();
                if (abs.startsWith(rootPrefix)) {
                    String rel = abs.substring(rootPrefix.length()).replace('\\', '/');
                    paths.add(rel);
                    sizes.add(f.length());
                }
            }
        }
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context context = getContext();
        if (context == null) throw new FileNotFoundException("No context");
        if (mode == null || !"r".equals(mode)) {
            throw new SecurityException("Read-only access required");
        }
        int callingUid = Binder.getCallingUid();
        if (callingUid != android.os.Process.myUid()) {
            String[] packages = context.getPackageManager().getPackagesForUid(callingUid);
            if (packages == null || !Arrays.asList(packages).contains(HOST)) {
                throw new SecurityException("Unauthorized caller");
            }
        }
        String path = uri != null ? uri.getPath() : "";
        File target;
        if ("/bg/image".equals(path)) {
            target = getBgImageFile(context);
        } else if ("/bg/video".equals(path)) {
            target = getBgVideoFile(context);
        } else if ("/bg/music_cover".equals(path)) {
            target = getMusicCoverFile(context);
        } else if (path != null && path.startsWith(ASSET_PATH_PREFIX)) {
            String rel = path.substring(ASSET_PATH_PREFIX.length());
            if (rel.isEmpty() || rel.contains("..")) {
                throw new SecurityException("Invalid asset path");
            }
            File rootDir = CharacterPack.getRootDir(context);
            File candidate = new File(rootDir, rel);
            try {
                String rootCanon = rootDir.getCanonicalPath() + File.separator;
                if (!candidate.getCanonicalPath().startsWith(rootCanon)) {
                    throw new SecurityException("Path traversal blocked");
                }
            } catch (SecurityException se) {
                throw se;
            } catch (Throwable t) {
                throw new FileNotFoundException("Cannot resolve asset path: " + rel);
            }
            target = candidate;
        } else {
            throw new FileNotFoundException("Unsupported URI: " + uri);
        }
        if (!target.isFile()) {
            throw new FileNotFoundException("Background file not found: " + target);
        }
        return ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
