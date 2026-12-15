package io.github.starrear;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Listens to active music sessions and status-bar lyrics (NetEase Cloud Music, QQ Music,
 * Kugou, Kuwo, Soda Music, Apple Music, Spotify, Xiaomi Music, Salt Player, etc.),
 * and automatically fetches synced LRC lyrics by track title + artist so lyrics work out of the box.
 */
public final class MusicMonitorService extends NotificationListenerService {
    private static final String TAG = "RearNativeMusic";

    private static final Set<String> MUSIC_PACKAGES = new HashSet<>(Arrays.asList(
            "com.netease.cloudmusic",
            "com.netease.cloudmusic.lite",
            "com.tencent.qqmusic",
            "com.kugou.android",
            "cn.kuwo.player",
            "com.luna.music",
            "com.apple.android.music",
            "com.spotify.music",
            "com.miui.player",
            "com.salt.music",
            "com.hiby.music",
            "com.maxmpz.audioplayer",
            "com.google.android.apps.youtube.music",
            "com.amazon.mp3"
    ));

    private static final Set<String> BLOCKED_PACKAGES = new HashSet<>(Arrays.asList(
            "tv.danmaku.bili",
            "com.bilibili.app.in",
            "com.ss.android.ugc.aweme",
            "com.smile.gifmaker",
            "com.tencent.mm",
            "com.tencent.mobileqq",
            "com.google.android.youtube"
    ));

    private static final Pattern LRC_LINE_PAT = Pattern.compile("\\[(\\d+):(\\d+(?:\\.\\d+)?)\\](.*)");

    private static final class LrcLine {
        String translation = "";
        final long timeMs;
        final String text;
        LrcLine(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }

    private static final long LYRIC_POLL_INTERVAL_MS = 80L;
    private static final long IDLE_SESSION_POLL_MS = 3000L;
    private static final long LYRIC_LOOKAHEAD_MS = 200L;

    private final ExecutorService netExec = Executors.newFixedThreadPool(2);
    private final ExecutorService coverExec = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private MediaController lyricController;
    private PlaybackState lyricPlaybackState;
    private final android.util.LruCache<String, List<LrcLine>> lrcCache = new android.util.LruCache<>(24);
    private final Runnable idleSessionPoll = new Runnable() {
        @Override
        public void run() {
            refreshFromSessions();
            mainHandler.postDelayed(this, IDLE_SESSION_POLL_MS);
        }
    };
    private final Runnable lyricTick = new Runnable() {
        @Override
        public void run() {
            if (!lastPlaying) return;
            updateSyncedLyricTick();
            if (lyricController != null && !mainHandler.hasCallbacks(this)) {
                mainHandler.postDelayed(this, LYRIC_POLL_INTERVAL_MS);
            }
        }
    };
    private List<LrcLine> syncedLrc = Collections.emptyList();
    private volatile long trackRevision;
    private Future<?> lyricLookup;
    private float trackBpm = 120f;
    private String tickerLyric1 = "";
    private String tickerLyric2 = "";
    private boolean tickerLowerActive;
    private long tickerLyricMs = 0L;

    private MediaSession.Token trackSession;
    private String lastMediaId = "";
    private String lastTitle = "";
    private String lastArtist = "";
    private long coverVersion;
    private boolean coverSaving;
    private boolean lastPlaying = false;
    private Boolean lastSentPlaying;
    private String lastSentL1 = "";
    private String lastSentL2 = "";
    private String lastSentPrevious = "";
    private String lastSentNext = "";
    private String lastSentTranslation = "";
    private boolean lastSentHasLyric = false;
    private boolean lastSentLowerActive;
    private long lastSentCoverVersion;

    private static volatile boolean connected = false;
    private static long lastRebindAttemptMs = 0L;

    public static boolean isNotificationAccessGranted(Context context) {
        if (context == null) return false;
        try {
            String flat = Settings.Secure.getString(context.getContentResolver(), "enabled_notification_listeners");
            if (flat == null || flat.isEmpty()) return false;
            ComponentName cn = new ComponentName(context.getPackageName(), MusicMonitorService.class.getName());
            return flat.contains(cn.flattenToString()) || flat.contains(cn.flattenToShortString());
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void ensureBound(Context context) {
        if (context == null || connected || !isNotificationAccessGranted(context)) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastRebindAttemptMs < 5000L) return;
        lastRebindAttemptMs = now;
        try {
            Context app = context.getApplicationContext();
            ComponentName cn = new ComponentName(app, MusicMonitorService.class);
            android.content.pm.PackageManager pm = app.getPackageManager();
            pm.setComponentEnabledSetting(cn,
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP);
            pm.setComponentEnabledSetting(cn,
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP);
            NotificationListenerService.requestRebind(cn);
            Log.i(TAG, "Triggered NotificationListenerService rebind");
        } catch (Throwable t) {
            Log.w(TAG, "ensureBound failed: " + t.getMessage());
        }
    }

    private final java.util.Map<android.media.session.MediaSession.Token, MediaController> trackedControllers =
            new java.util.HashMap<>();
    private final MediaController.Callback controllerCallback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            refreshFromSessions();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            refreshFromSessions();
        }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(List<MediaController> controllers) {
                    refreshFromSessions();
                }
            };

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        connected = true;
        Log.i(TAG, "MusicMonitorService connected");
        try {
            MediaSessionManager msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm != null) {
                msm.addOnActiveSessionsChangedListener(
                        sessionsListener, new ComponentName(this, MusicMonitorService.class), mainHandler);
            }
        } catch (Throwable ignored) {}
        refreshFromSessions();
        mainHandler.removeCallbacks(idleSessionPoll);
        mainHandler.postDelayed(idleSessionPoll, IDLE_SESSION_POLL_MS);
    }

    @Override
    public void onListenerDisconnected() {
        connected = false;
        mainHandler.removeCallbacks(idleSessionPoll);
        stopMusicState();
        detachAllTrackedControllers();
        super.onListenerDisconnected();
    }

    @Override
    public void onDestroy() {
        connected = false;
        mainHandler.removeCallbacks(idleSessionPoll);
        stopMusicState();
        detachAllTrackedControllers();
        try {
            MediaSessionManager msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm != null) msm.removeOnActiveSessionsChangedListener(sessionsListener);
        } catch (Throwable ignored) {}
        netExec.shutdownNow();
        coverExec.shutdownNow();
        super.onDestroy();
    }

    private void syncTrackedControllers(List<MediaController> activeList) {
        java.util.Set<android.media.session.MediaSession.Token> currentTokens = new java.util.HashSet<>();
        if (activeList != null) {
            for (MediaController mc : activeList) {
                String pkg = mc.getPackageName();
                if (pkg == null || BLOCKED_PACKAGES.contains(pkg)) continue;
                if (MUSIC_PACKAGES.contains(pkg)) {
                    android.media.session.MediaSession.Token tok = mc.getSessionToken();
                    currentTokens.add(tok);
                    if (!trackedControllers.containsKey(tok)) {
                        try {
                            mc.registerCallback(controllerCallback, mainHandler);
                            trackedControllers.put(tok, mc);
                        } catch (Throwable ignored) {}
                    }
                }
            }
        }
        java.util.Iterator<java.util.Map.Entry<android.media.session.MediaSession.Token, MediaController>> it =
                trackedControllers.entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<android.media.session.MediaSession.Token, MediaController> e = it.next();
            if (!currentTokens.contains(e.getKey())) {
                try { e.getValue().unregisterCallback(controllerCallback); } catch (Throwable ignored) {}
                it.remove();
            }
        }
    }

    private void detachAllTrackedControllers() {
        lyricController = null;
        lyricPlaybackState = null;
        trackSession = null;
        trackRevision++;
        cancelLyricLookup();
        for (MediaController mc : trackedControllers.values()) {
            try { mc.unregisterCallback(controllerCallback); } catch (Throwable ignored) {}
        }
        trackedControllers.clear();
    }

    @Override
    public void onNotificationPosted(final StatusBarNotification sbn) {
        if (sbn == null) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                handleNotificationPostedOnMain(sbn);
            }
        });
    }

    private void handleNotificationPostedOnMain(StatusBarNotification sbn) {
        String pkg = sbn.getPackageName();
        if (pkg == null || BLOCKED_PACKAGES.contains(pkg)) return;

        Notification n = sbn.getNotification();
        if (n == null) return;

        boolean isMusicPkg = MUSIC_PACKAGES.contains(pkg);
        CharSequence ticker = n.tickerText;
        String lyric = ticker != null ? ticker.toString().trim() : "";

        // Ignore generic player status banners like "网易云音乐正在播放"
        boolean looksLikeLyric = !lyric.isEmpty()
                && lyric.length() >= 2
                && lyric.length() <= 120
                && !lyric.contains("正在播放")
                && !lyric.contains("正在下载")
                && !lyric.contains("缓存")
                && (isMusicPkg || (n.flags & 0x01000000) != 0);

        if (looksLikeLyric) {
            String current = tickerLowerActive ? tickerLyric2 : tickerLyric1;
            if (!lyric.equals(current) || System.currentTimeMillis() - tickerLyricMs >= 25_000L) {
                if (tickerLyric1.isEmpty() || tickerLowerActive
                        || System.currentTimeMillis() - tickerLyricMs >= 25_000L) {
                    tickerLyric1 = lyric;
                    tickerLyric2 = "";
                    tickerLowerActive = false;
                } else {
                    tickerLyric2 = lyric;
                    tickerLowerActive = true;
                }
                tickerLyricMs = System.currentTimeMillis();
            } else {
                tickerLyricMs = System.currentTimeMillis();
            }
            refreshFromSessions();
        } else if (isMusicPkg) {
            refreshFromSessions();
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn == null) return;
        if (MUSIC_PACKAGES.contains(sbn.getPackageName())) {
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    refreshFromSessions();
                }
            });
        }
    }

    private MediaController findActiveMusicController() {
        try {
            MediaSessionManager msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return null;
            ComponentName cn = new ComponentName(this, MusicMonitorService.class);
            List<MediaController> list = msm.getActiveSessions(cn);
            syncTrackedControllers(list);
            for (MediaController mc : list) {
                String pkg = mc.getPackageName();
                if (pkg == null || BLOCKED_PACKAGES.contains(pkg)) continue;
                PlaybackState ps = mc.getPlaybackState();
                if (isPlaying(ps)) {
                    if (MUSIC_PACKAGES.contains(pkg) || (System.currentTimeMillis() - tickerLyricMs) < 15_000L) {
                        return mc;
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "findActiveMusicController failed: " + t.getMessage());
        }
        return null;
    }

    private static boolean isPlaying(PlaybackState state) {
        if (state == null) return false;
        int value = state.getState();
        return value == PlaybackState.STATE_PLAYING || value == PlaybackState.STATE_BUFFERING;
    }

    private void stopMusicState() {
        lyricController = null;
        lyricPlaybackState = null;
        mainHandler.removeCallbacks(lyricTick);
        if (lastPlaying) {
            lastPlaying = false;
            tickerLyric1 = "";
            tickerLyric2 = "";
            tickerLowerActive = false;
            tickerLyricMs = 0L;
        }
        if (!Boolean.FALSE.equals(lastSentPlaying)) {
            broadcastMusicState(false, false, "", "", "", "", "", false, "", "", coverVersion);
        }
    }

    private void refreshFromSessions() {
        if (!connected) return;
        MediaController mc = findActiveMusicController();
        PlaybackState state = mc != null ? mc.getPlaybackState() : null;
        if (!isPlaying(state)) {
            stopMusicState();
            return;
        }

        MediaMetadata meta = mc.getMetadata();
        lyricController = mc;
        lyricPlaybackState = state;
        lastPlaying = true;
        MediaSession.Token session = mc.getSessionToken();
        String title = meta != null ? safeStr(meta.getString(MediaMetadata.METADATA_KEY_TITLE)) : "";
        String artist = meta != null ? safeStr(meta.getString(MediaMetadata.METADATA_KEY_ARTIST)) : "";
        String mediaId = meta != null ? safeStr(meta.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)) : "";
        boolean changedSession = !session.equals(trackSession);
        boolean changedMediaId = !mediaId.isEmpty() && !lastMediaId.isEmpty() && !mediaId.equals(lastMediaId);
        if (changedSession || changedMediaId || !title.equals(lastTitle) || !artist.equals(lastArtist)) {
            beginTrack(session, mediaId, title, artist);
        } else if (!mediaId.isEmpty()) {
            lastMediaId = mediaId;
        }
        if (coverVersion == 0L && !coverSaving && meta != null) {
            Bitmap art = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (art == null) art = meta.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (art != null) prepareCover(art, trackRevision);
        }
        if (!mainHandler.hasCallbacks(lyricTick)) mainHandler.post(lyricTick);
    }

    private void beginTrack(MediaSession.Token session, String mediaId, String title, String artist) {
        long revision = ++trackRevision;
        cancelLyricLookup();
        trackSession = session;
        lastMediaId = mediaId;
        lastTitle = title;
        lastArtist = artist;
        coverVersion = 0L;
        coverSaving = false;
        if (!title.isEmpty() || !mediaId.isEmpty()) {
            tickerLyric1 = "";
            tickerLyric2 = "";
            tickerLowerActive = false;
            tickerLyricMs = 0L;
        }
        syncedLrc = Collections.emptyList();
        trackBpm = 120f;
        publishLyricFrame(title, artist, "", "", "", false, 1f);
        Log.i(TAG, "Published new track metadata");

        if (title.isEmpty()) return;
        String key = title + "|" + artist;
        List<LrcLine> cached = lrcCache.get(key);
        if (cached == null) {
            fetchLrcAsync(revision, key, title, artist);
        } else {
            syncedLrc = cached;
            trackBpm = estimateBpmFromLrc(cached);
        }
    }

    private void updateSyncedLyricTick() {
        MediaController mc = lyricController;
        if (!lastPlaying || mc == null) return;
        if (!MUSIC_PACKAGES.contains(mc.getPackageName())) {
            // Notification-only players do not register playback callbacks.
            lyricPlaybackState = mc.getPlaybackState();
            if (!isPlaying(lyricPlaybackState)) {
                refreshFromSessions();
                return;
            }
        }
        String l1 = "";
        String l2 = "";
        String previous = "";
        String next = "";
        String translation = "";
        boolean lowerActive = false;
        float phraseEnergy = 1.0f;
        List<LrcLine> lrc = syncedLrc;
        if (!lrc.isEmpty()) {
            long posMs = estimatePositionMs(lyricPlaybackState) + LYRIC_LOOKAHEAD_MS;
            int start = 0;
            int end = lrc.size();
            while (start < end) {
                int mid = start + (end - start) / 2;
                if (lrc.get(mid).timeMs <= posMs) start = mid + 1;
                else end = mid;
            }
            int idx = start - 1;
            if (idx >= 0) {
                int first = idx - idx % 2;
                l1 = lrc.get(first).text;
                if (first + 1 < lrc.size()) l2 = lrc.get(first + 1).text;
                translation = lrc.get(idx).translation;
                lowerActive = idx != first;
                if (idx + 1 < lrc.size()) {
                    long gap = lrc.get(idx + 1).timeMs - lrc.get(idx).timeMs;
                    if (gap > 6000L) {
                        phraseEnergy = 0.82f;
                    } else if (gap <= 2500L) {
                        phraseEnergy = 1.18f;
                    } else {
                        float t = (gap - 2500f) / 3500f;
                        phraseEnergy = 1.08f - t * 0.20f;
                    }
                } else {
                    phraseEnergy = 0.86f;
                }
                trackBpm = estimateLocalBpmFromLrc(lrc, idx, trackBpm);
            } else {
                // Intro before first lyric timestamp: gentle listening energy
                l1 = lrc.get(0).text;
                if (lrc.size() > 1) l2 = lrc.get(1).text;
                lowerActive = false;
                phraseEnergy = 0.85f;
            }
        } else if (!tickerLyric1.isEmpty() && (System.currentTimeMillis() - tickerLyricMs) < 25_000L) {
            l1 = tickerLyric1;
            l2 = tickerLyric2;
            lowerActive = tickerLowerActive;
        } else if (!lastTitle.isEmpty()) {
            // Fallback to track title/artist for whitelisted music apps when LRC is unavailable
            l1 = lastTitle;
            l2 = lastArtist;
            lowerActive = false;
        }

        boolean hasLyric = !l1.isEmpty();
        if (!Boolean.TRUE.equals(lastSentPlaying) || hasLyric != lastSentHasLyric || !l1.equals(lastSentL1) || !l2.equals(lastSentL2)
                || !previous.equals(lastSentPrevious) || !next.equals(lastSentNext)
                || !translation.equals(lastSentTranslation)
                || lowerActive != lastSentLowerActive || coverVersion != lastSentCoverVersion) {
            publishLyricFrame(l1, l2, previous, next, translation, lowerActive, phraseEnergy);
        }
    }

    private void publishLyricFrame(String l1, String l2, String previous, String next,
                                   String translation, boolean lowerActive, float phraseEnergy) {
        lastSentHasLyric = !l1.isEmpty();
        lastSentL1 = l1;
        lastSentL2 = l2;
        lastSentPrevious = previous;
        lastSentNext = next;
        lastSentTranslation = translation;
        lastSentLowerActive = lowerActive;
        lastSentCoverVersion = coverVersion;
        broadcastMusicState(true, lastSentHasLyric, l1, l2, previous, next, translation,
                lowerActive, lastTitle, lastArtist, coverVersion, phraseEnergy);
    }

    private static long estimatePositionMs(PlaybackState ps) {
        if (ps == null) return 0L;
        long pos = ps.getPosition();
        if (ps.getState() == PlaybackState.STATE_PLAYING && ps.getLastPositionUpdateTime() > 0L) {
            long delta = SystemClock.elapsedRealtime() - ps.getLastPositionUpdateTime();
            if (delta > 0L && delta < 300_000L) {
                pos += Math.round(delta * ps.getPlaybackSpeed());
            }
        }
        return Math.max(0L, pos);
    }

    private void cancelLyricLookup() {
        if (lyricLookup == null) return;
        lyricLookup.cancel(true);
        lyricLookup = null;
    }

    private void fetchLrcAsync(long revision, String trackKey, String title, String artist) {
        Log.i(TAG, "Fetching LRC for: " + title + " - " + artist);
        lyricLookup = netExec.submit(() -> {
            if (revision != trackRevision) return;
            String cleanTitle = title.replaceAll("\\s*[\\(（].*?[\\)）]\\s*", " ").trim();
            if (cleanTitle.isEmpty()) cleanTitle = title;

            List<LrcLine> parsed = fetchFromLrclib(cleanTitle, artist);
            if (parsed.isEmpty() && revision == trackRevision && !Thread.currentThread().isInterrupted()) {
                parsed = fetchFromNetease(cleanTitle, artist);
            }
            if (parsed.isEmpty() || revision != trackRevision || Thread.currentThread().isInterrupted()) return;
            List<LrcLine> result = parsed;
            mainHandler.post(() -> {
                if (!connected || revision != trackRevision) return;
                lrcCache.put(trackKey, result);
                syncedLrc = result;
                trackBpm = estimateBpmFromLrc(result);
                Log.i(TAG, "Fetched synced LRC (" + result.size() + " lines, estBPM=" + Math.round(trackBpm) + ") for " + title);
                updateSyncedLyricTick();
            });
        });
    }

    private static List<LrcLine> fetchFromLrclib(String title, String artist) {
        try {
            String url = "https://lrclib.net/api/search?q="
                    + URLEncoder.encode((title + " " + artist).trim(), "UTF-8");
            String resp = httpGet(url);
            if (resp == null || resp.isEmpty()) return Collections.emptyList();
            JSONArray arr = new JSONArray(resp);
            for (int i = 0; i < Math.min(3, arr.length()); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;
                String synced = item.optString("syncedLyrics", "");
                List<LrcLine> parsed = parseLrc(synced);
                if (!parsed.isEmpty()) return parsed;
            }
        } catch (Throwable t) {
            Log.w(TAG, "lrclib failed: " + t.getMessage());
        }
        return Collections.emptyList();
    }

    private static List<LrcLine> fetchFromNetease(String title, String artist) {
        try {
            String query = (title + " " + artist).trim();
            String searchUrl = "https://music.163.com/api/search/get?type=1&limit=1&s="
                    + URLEncoder.encode(query, "UTF-8");
            String searchResp = httpGet(searchUrl);
            if (searchResp == null) return Collections.emptyList();
            JSONObject sObj = new JSONObject(searchResp);
            JSONObject res = sObj.optJSONObject("result");
            JSONArray songs = res != null ? res.optJSONArray("songs") : null;
            if (songs == null || songs.length() == 0) return Collections.emptyList();
            long songId = songs.getJSONObject(0).optLong("id", 0L);
            if (songId <= 0L) return Collections.emptyList();

            String lrcUrl = "https://music.163.com/api/song/lyric?lv=1&tv=1&id=" + songId;
            String lrcResp = httpGet(lrcUrl);
            if (lrcResp == null) return Collections.emptyList();
            JSONObject lObj = new JSONObject(lrcResp);
            JSONObject lrcNode = lObj.optJSONObject("lrc");
            String rawLrc = lrcNode != null ? lrcNode.optString("lyric", "") : "";
            List<LrcLine> lines = parseLrc(rawLrc);
            JSONObject translated = lObj.optJSONObject("tlyric");
            if (translated != null) {
                List<LrcLine> translations = parseLrc(translated.optString("lyric", ""));
                int i = 0;
                for (LrcLine line : lines) {
                    while (i < translations.size() && translations.get(i).timeMs < line.timeMs - 180L) i++;
                    if (i < translations.size() && Math.abs(translations.get(i).timeMs - line.timeMs) <= 180L) {
                        String match = translations.get(i++).text;
                        if (!line.text.equals(match)) line.translation = match;
                    }
                }
            }
            return lines;
        } catch (Throwable t) {
            Log.w(TAG, "netease lrc failed: " + t.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Sliding-window local BPM around current lyric line so mid-song tempo changes are tracked smoothly.
     */
    private static float estimateLocalBpmFromLrc(List<LrcLine> lrc, int centerIdx, float fallbackBpm) {
        if (lrc == null || lrc.size() < 4) return fallbackBpm;
        int from = Math.max(1, centerIdx - 3);
        int to = Math.min(lrc.size() - 1, centerIdx + 3);
        List<Long> gaps = new ArrayList<>();
        for (int i = from; i <= to; i++) {
            long d = lrc.get(i).timeMs - lrc.get(i - 1).timeMs;
            if (d >= 700L && d <= 8500L) {
                gaps.add(d);
            }
        }
        if (gaps.size() < 2) return fallbackBpm;
        Collections.sort(gaps);
        long medianMs = gaps.get(gaps.size() / 2);
        float localEst = Math.max(70f, Math.min(200f,
                460_000.0f / Math.max(1600.0f, Math.min(6200.0f, medianMs))));
        float diffRatio = Math.abs(localEst - fallbackBpm) / Math.max(60f, fallbackBpm);
        float blend = diffRatio > 0.18f ? 0.55f : 0.30f;
        return fallbackBpm + (localEst - fallbackBpm) * blend;
    }

    /**
     * Estimates track tempo (BPM) from median lyric-line cadence intervals when audio FFT is unavailable.
     */
    private static float estimateBpmFromLrc(List<LrcLine> lrc) {
        if (lrc == null || lrc.size() < 4) return 135f;
        List<Long> gaps = new ArrayList<>();
        for (int i = 1; i < lrc.size(); i++) {
            long d = lrc.get(i).timeMs - lrc.get(i - 1).timeMs;
            if (d >= 700L && d <= 8500L) {
                gaps.add(d);
            }
        }
        if (gaps.isEmpty()) return 135f;
        Collections.sort(gaps);
        long medianMs = gaps.get(gaps.size() / 2);
        // Calibrated for pop/anime-rock phrasing (~140-185 BPM)
        float est = 460_000.0f / Math.max(1600.0f, Math.min(5200.0f, medianMs));
        return Math.max(85f, Math.min(200f, est));
    }

    private static List<LrcLine> parseLrc(String raw) {
        List<LrcLine> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        String[] lines = raw.split("\\r?\\n");
        for (String line : lines) {
            Matcher m = LRC_LINE_PAT.matcher(line.trim());
            if (m.find()) {
                try {
                    long min = Long.parseLong(m.group(1));
                    double sec = Double.parseDouble(m.group(2));
                    String text = m.group(3).trim();
                    if (!text.isEmpty() && !text.startsWith("作词") && !text.startsWith("作曲") && !text.startsWith("编曲")) {
                        out.add(new LrcLine(min * 60_000L + Math.round(sec * 1000.0), text));
                    }
                } catch (Throwable ignored) {}
            }
        }
        Collections.sort(out, new Comparator<LrcLine>() {
            @Override
            public int compare(LrcLine a, LrcLine b) {
                return Long.compare(a.timeMs, b.timeMs);
            }
        });
        return out;
    }

    private static String httpGet(String urlStr) {
        if (Thread.currentThread().isInterrupted()) return null;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            conn.setRequestProperty("Referer", "https://music.163.com/");
            if (conn.getResponseCode() != 200) return null;
            try (InputStream is = conn.getInputStream();
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int n;
                while (!Thread.currentThread().isInterrupted() && (n = is.read(buf)) >= 0) bos.write(buf, 0, n);
                if (Thread.currentThread().isInterrupted()) return null;
                return new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void prepareCover(Bitmap art, long revision) {
        coverSaving = true;
        coverExec.execute(() -> {
            if (revision != trackRevision) return;
            File destination = RearConfigProvider.getMusicCoverFile(this);
            File staged = stageCover(art, destination.getParentFile());
            if (!mainHandler.post(() -> publishCover(revision, staged, destination)) && staged != null) {
                staged.delete();
            }
        });
    }

    private void publishCover(long revision, File staged, File destination) {
        try {
            if (revision != trackRevision) return;
            coverSaving = false;
            if (!connected || staged == null) return;
            Files.move(staged.toPath(), destination.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            coverVersion = SystemClock.elapsedRealtimeNanos();
            updateSyncedLyricTick();
        } catch (java.io.IOException e) {
            Log.w(TAG, "Could not publish music cover", e);
        } finally {
            if (staged != null) staged.delete();
        }
    }

    private File stageCover(Bitmap src, File directory) {
        File staged = null;
        Bitmap scaled = src;
        boolean complete = false;
        try {
            if (src.isRecycled()) return null;
            int maxDim = 256;
            int w = src.getWidth();
            int h = src.getHeight();
            if (w > maxDim || h > maxDim) {
                float ratio = Math.min((float) maxDim / w, (float) maxDim / h);
                scaled = Bitmap.createScaledBitmap(src,
                        Math.max(1, Math.round(w * ratio)),
                        Math.max(1, Math.round(h * ratio)), true);
            }
            staged = File.createTempFile("music-cover-", ".jpg", directory);
            boolean encoded;
            try (FileOutputStream fos = new FileOutputStream(staged)) {
                encoded = scaled.compress(Bitmap.CompressFormat.JPEG, 88, fos);
            }
            complete = encoded;
            return complete ? staged : null;
        } catch (Throwable t) {
            Log.w(TAG, "saveCoverBitmap failed: " + t.getMessage());
            return null;
        } finally {
            if (scaled != src) scaled.recycle();
            if (!complete && staged != null) staged.delete();
        }
    }

    private void broadcastMusicState(
            boolean playing, boolean hasLyric,
            String line1, String line2, String previous, String next, String translation, boolean lowerActive,
            String title, String artist, long coverVer) {
        broadcastMusicState(playing, hasLyric, line1, line2, previous, next, translation, lowerActive,
                title, artist, coverVer, 1.0f);
    }

    private void broadcastMusicState(
            boolean playing, boolean hasLyric,
            String line1, String line2, String previous, String next, String translation, boolean lowerActive,
            String title, String artist, long coverVer, float phraseEnergy) {
        try {
            Intent i = new Intent(RearConfigProvider.ACTION_MUSIC_STATE);
            i.setPackage(RearConfigProvider.HOST);
            i.putExtra("playing", playing);
            i.putExtra("hasLyric", hasLyric);
            i.putExtra("line1", line1);
            i.putExtra("line2", line2);
            i.putExtra("previousLine", previous);
            i.putExtra("nextLine", next);
            i.putExtra("translation", translation);
            i.putExtra("lowerActive", lowerActive);
            i.putExtra("title", title);
            i.putExtra("artist", artist);
            i.putExtra("coverVersion", coverVer);
            i.putExtra("bpm", trackBpm);
            i.putExtra("phraseEnergy", phraseEnergy);
            long posMs = playing ? estimatePositionMs(lyricPlaybackState) : 0L;
            i.putExtra("posMs", posMs);
            long posRealtimeMs = SystemClock.elapsedRealtime();
            i.putExtra("posRealtimeMs", posRealtimeMs);
            DisplayStateHub.updateMusicState(playing, hasLyric, line1, line2, previous, next, translation, lowerActive,
                    coverVer, trackBpm, posMs, posRealtimeMs, phraseEnergy);
            sendBroadcast(i);
            if (!Boolean.valueOf(playing).equals(lastSentPlaying)) {
                lastSentPlaying = playing;
                Log.i(TAG, "Published music playback " + (playing ? "active" : "inactive"));
            }
        } catch (Throwable ignored) {}
    }

    private static String safeStr(String s) {
        return TextUtils.isEmpty(s) ? "" : s.trim();
    }
}
