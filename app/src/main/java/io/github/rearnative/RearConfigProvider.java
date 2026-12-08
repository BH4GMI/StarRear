package io.github.rearnative;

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
import java.util.Arrays;

/**
 * Exposes configuration to com.xiaomi.subscreencenter and accepts status / character / bake reports
 * strictly from the host UID.
 */
public final class RearConfigProvider extends ContentProvider {
    public static final String HOST = "com.xiaomi.subscreencenter";
    public static final String AUTHORITY = "io.github.rearnative.config";
    public static final String ACTION_CONFIG_CHANGED = "io.github.rearnative.CONFIG_CHANGED";
    public static final String ACTION_BAKE_COMMAND = "io.github.rearnative.BAKE_COMMAND";
    public static final String ACTION_PREVIEW_SURFACE = "io.github.rearnative.PREVIEW_SURFACE";
    public static final String ACTION_PREVIEW_TOUCH = "io.github.rearnative.PREVIEW_TOUCH";
    public static final String ACTION_MUSIC_STATE = "io.github.rearnative.MUSIC_STATE";
    public static final Uri URI = Uri.parse("content://" + AUTHORITY);
    public static final Uri BG_IMAGE_URI = Uri.parse("content://" + AUTHORITY + "/bg/image");
    public static final Uri BG_VIDEO_URI = Uri.parse("content://" + AUTHORITY + "/bg/video");
    public static final Uri MUSIC_COVER_URI = Uri.parse("content://" + AUTHORITY + "/bg/music_cover");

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
    public static final String METHOD_REPORT_BAKE_STATE = "reportBakeState";

    static final String PREF_CHARACTERS_JSON = "reportedCharacters";
    static final String PREF_STATUS = "reportedStatus";
    static final String PREF_STATUS_TIME = "reportedStatusTime";
    static final String PREF_BAKE_STATE_JSON = "reportedBakeState";

    public static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("rear_native_config", Context.MODE_PRIVATE);
    }

    @Override
    public boolean onCreate() {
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
                || METHOD_REPORT_BAKE_STATE.equals(method)) {
            if (!callerAllowed) {
                throw new SecurityException("Host or self UID required");
            }
            if (METHOD_REPORT_CHARACTERS.equals(method)) {
                String json = arg == null ? "[]" : arg;
                prefs.edit().putString(PREF_CHARACTERS_JSON, json).apply();
            } else if (METHOD_REPORT_BAKE_STATE.equals(method)) {
                String json = arg == null ? "{}" : arg;
                prefs.edit().putString(PREF_BAKE_STATE_JSON, json).apply();
            } else {
                String val = arg == null ? "" : arg.substring(0, Math.min(400, arg.length()));
                prefs.edit()
                        .putString(PREF_STATUS, val)
                        .putLong(PREF_STATUS_TIME, System.currentTimeMillis())
                        .apply();
            }
            return Bundle.EMPTY;
        }

        throw new IllegalArgumentException("Unsupported call: " + method);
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
