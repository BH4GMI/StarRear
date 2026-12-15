package io.github.starrear;

import android.content.SharedPreferences;
import android.os.Bundle;

/**
 * Immutable runtime configuration snapshot shared across SettingsActivity and host process.
 */
public final class RearConfig {
    public static final String KEY_ACTIVE_CHARACTER = "activeCharacter";
    public static final String KEY_ACTIVE_FPS = "activeFps";
    public static final String KEY_IDLE_FPS = "idleFps";
    public static final String KEY_AOD_FPS = "aodFps";
    public static final String KEY_AOD_BRIGHTNESS = "aodBrightness";
    public static final String KEY_BG_BRIGHTNESS = "bgBrightness";
    public static final String KEY_AOD_BG_BRIGHTNESS = "aodBgBrightness";
    public static final String KEY_AOD_LYRIC_BRIGHTNESS = "aodLyricBrightness";
    public static final String KEY_DEBUG_LOG = "debugLogEnabled";
    public static final String KEY_SCALE_MULTIPLIER = "scaleMultiplier";
    public static final String KEY_MOTION_AMPLITUDE_PERCENT = "motionAmplitudePercent";
    public static final String KEY_OFFSET_X_DELTA = "offsetXDelta";
    public static final String KEY_OFFSET_Y_DELTA = "offsetYDelta";

    public static final String KEY_BG_COLOR = "bgColor";
    public static final String KEY_BG_TYPE = "bgType";
    public static final String KEY_BG_MEDIA_VERSION = "bgMediaVersion";
    public static final String KEY_BG_GRADIENT_END = "bgGradientEnd";
    public static final String KEY_BG_GRADIENT_ANGLE = "bgGradientAngle";
    public static final String KEY_BG_BLUR_ENABLED = "bgBlurEnabled";
    public static final String KEY_BG_BLUR_RADIUS = "bgBlurRadius";
    public static final String KEY_BG_STORY_FILE = "bgStoryFile";
    public static final String KEY_WAVE_ENABLED = "waveEnabled";
    public static final String KEY_WAVE_COLOR = "waveColor";

    public static final String KEY_DUO_ENABLED = "duoEnabled";
    public static final String KEY_SECOND_CHARACTER = "secondCharacter";
    public static final String KEY_SECOND_SCALE = "secondScale";
    public static final String KEY_SECOND_OFFSET_X = "secondOffsetX";
    public static final String KEY_SECOND_OFFSET_Y = "secondOffsetY";

    public static final String KEY_VOICE_ENABLED = "voiceEnabled";
    public static final String KEY_VOICE_MODE = "voiceMode";
    public static final String KEY_FIXED_VOICE_FILE = "fixedVoiceFile";

    public static final String KEY_BADGE_NAME_ENABLED = "badgeNameEnabled";
    public static final String KEY_BADGE_TEXT = "badgeText";
    public static final String KEY_BADGE_NAME_COLOR = "badgeNameColor";
    public static final String KEY_BADGE_NAME_SCALE = "badgeNameScale";
    public static final String KEY_BADGE_NAME_X = "badgeNameX";
    public static final String KEY_BADGE_NAME_Y = "badgeNameY";

    public static final String KEY_BADGE_TIME_ENABLED = "badgeTimeEnabled";
    public static final String KEY_BADGE_TIME_COLOR = "badgeTimeColor";
    public static final String KEY_BADGE_TIME_SCALE = "badgeTimeScale";
    public static final String KEY_BADGE_TIME_X = "badgeTimeX";
    public static final String KEY_BADGE_TIME_Y = "badgeTimeY";

    public static final String KEY_TOUCH_ACTION = "touchActionEnabled";
    public static final String KEY_SELECTED_ACTIONS = "selectedActions";
    public static final String KEY_EYE_FOLLOW = "eyeFollowEnabled";
    public static final String KEY_IDLE_ACTION = "idleActionEnabled";
    public static final String KEY_IDLE_ACTION_INTERVAL = "idleActionIntervalSec";
    public static final String KEY_HOURLY_ACTION = "hourlyActionEnabled";
    public static final String KEY_CHARGING_ACTION = "chargingActionEnabled";
    public static final String KEY_DISABLE_LONG_PRESS_WALLPAPER = "disableLongPressWallpaper";
    public static final String KEY_DISABLE_MODULE = "disableModule";
    public static final String KEY_SMART_POWER = "smartPower";
    public static final String KEY_DIM_FREEZE = "dimFreeze";

    public static final String BG_TYPE_COLOR = "color";
    public static final String BG_TYPE_GRADIENT = "gradient";
    public static final String BG_TYPE_STORY = "story";
    public static final String BG_TYPE_IMAGE = "image";
    public static final String BG_TYPE_VIDEO = "video";

    public static final String VOICE_MODE_RANDOM = "random";
    public static final String VOICE_MODE_FIXED = "fixed";

    public static final float MIN_SCALE = 0.40f;
    public static final float MAX_SCALE = 2.50f;
    public static final int MIN_MOTION_AMPLITUDE_PERCENT = 75;
    public static final int MAX_MOTION_AMPLITUDE_PERCENT = 125;
    public static final float MIN_OFFSET_X = -3.00f;
    public static final float MAX_OFFSET_X = 3.00f;
    public static final float MIN_OFFSET_Y = -3.00f;
    public static final float MAX_OFFSET_Y = 3.00f;

    public static final float MIN_BADGE_SCALE = 0.50f;
    public static final float MAX_BADGE_SCALE = 2.00f;

    public static final RearConfig DEFAULTS = new Builder().build();

    public final String activeCharacter;
    public final int activeFps;
    public final int idleFps;
    public final int aodFps;
    public final float aodBrightness;
    public final float bgBrightness;
    public final float aodBgBrightness;
    public final float aodLyricBrightness;
    public final boolean debugLogEnabled;
    public final float scaleMultiplier;
    public final int motionAmplitudePercent;
    public final float offsetXDelta;
    public final float offsetYDelta;

    public final int bgColor;
    public final String bgType;
    public final long bgMediaVersion;
    public final int bgGradientEnd;
    public final int bgGradientAngle;
    public final boolean bgBlurEnabled;
    public final int bgBlurRadius;
    public final String bgStoryFile;
    public final boolean waveEnabled;
    public final int waveColor;

    public final boolean duoEnabled;
    public final String secondCharacter;
    public final float secondScale;
    public final float secondOffsetX;
    public final float secondOffsetY;

    public final boolean voiceEnabled;
    public final String voiceMode;
    public final String fixedVoiceFile;

    public final boolean badgeNameEnabled;
    public final String badgeText;
    public final int badgeNameColor;
    public final float badgeNameScale;
    public final float badgeNameX;
    public final float badgeNameY;

    public final boolean badgeTimeEnabled;
    public final int badgeTimeColor;
    public final float badgeTimeScale;
    public final float badgeTimeX;
    public final float badgeTimeY;

    public final boolean touchActionEnabled;
    public final String selectedActions;
    public final boolean eyeFollowEnabled;
    public final boolean idleActionEnabled;
    public final int idleActionIntervalSec;
    public final boolean hourlyActionEnabled;
    public final boolean chargingActionEnabled;
    public final boolean disableLongPressWallpaper;
    public final boolean disableModule;
    public final boolean smartPower;
    public final boolean dimFreeze;

    private RearConfig(Builder b) {
        String id = b.activeCharacter == null ? "" : b.activeCharacter.trim();
        this.activeCharacter = id.isEmpty() ? CharacterPack.DEFAULT_CHARACTER_ID : id;
        this.activeFps = clampInt(b.activeFps, 15, 60);
        this.idleFps = clampInt(b.idleFps, 5, 30);
        this.aodFps = clampInt(b.aodFps, 5, 15);
        this.aodBrightness = clampFloat(b.aodBrightness, 0.35f, 1.0f);
        this.bgBrightness = clampFloat(b.bgBrightness, 0.30f, 1.0f);
        this.aodBgBrightness = clampFloat(b.aodBgBrightness, 0.05f, 0.85f);
        this.aodLyricBrightness = clampFloat(b.aodLyricBrightness, 0.20f, 1.00f);
        this.debugLogEnabled = b.debugLogEnabled;
        this.scaleMultiplier = clampFloat(b.scaleMultiplier, MIN_SCALE, MAX_SCALE);
        this.motionAmplitudePercent = clampInt(b.motionAmplitudePercent,
                MIN_MOTION_AMPLITUDE_PERCENT, MAX_MOTION_AMPLITUDE_PERCENT);
        this.offsetXDelta = clampFloat(b.offsetXDelta, MIN_OFFSET_X, MAX_OFFSET_X);
        this.offsetYDelta = clampFloat(b.offsetYDelta, MIN_OFFSET_Y, MAX_OFFSET_Y);

        this.bgColor = (b.bgColor | 0xFF000000);
        this.bgType = normalizeBgType(b.bgType);
        this.bgMediaVersion = Math.max(0L, b.bgMediaVersion);
        this.bgGradientEnd = (b.bgGradientEnd | 0xFF000000);
        this.bgGradientAngle = normalizeGradientAngle(b.bgGradientAngle);
        this.bgBlurEnabled = b.bgBlurEnabled;
        this.bgBlurRadius = normalizeBlurRadius(b.bgBlurRadius);
        this.bgStoryFile = b.bgStoryFile == null ? "" : b.bgStoryFile.trim();
        this.waveEnabled = b.waveEnabled;
        this.waveColor = (b.waveColor | 0xFF000000);

        this.duoEnabled = b.duoEnabled;
        String sid = b.secondCharacter == null ? "" : b.secondCharacter.trim();
        this.secondCharacter = sid.isEmpty() ? "tomorin-live_01" : sid;
        this.secondScale = clampFloat(b.secondScale, MIN_SCALE, MAX_SCALE);
        this.secondOffsetX = clampFloat(b.secondOffsetX, MIN_OFFSET_X, MAX_OFFSET_X);
        this.secondOffsetY = clampFloat(b.secondOffsetY, MIN_OFFSET_Y, MAX_OFFSET_Y);

        this.voiceEnabled = b.voiceEnabled;
        this.voiceMode = VOICE_MODE_FIXED.equals(b.voiceMode) ? VOICE_MODE_FIXED : VOICE_MODE_RANDOM;
        this.fixedVoiceFile = b.fixedVoiceFile == null ? "" : b.fixedVoiceFile.trim();

        this.badgeNameEnabled = b.badgeNameEnabled;
        String bt = b.badgeText == null ? "" : b.badgeText.trim();
        this.badgeText = bt.length() > 32 ? bt.substring(0, 32) : bt;
        this.badgeNameColor = (b.badgeNameColor | 0xFF000000);
        this.badgeNameScale = clampFloat(b.badgeNameScale, MIN_BADGE_SCALE, MAX_BADGE_SCALE);
        this.badgeNameX = clampFloat(b.badgeNameX, 0.0f, 1.0f);
        this.badgeNameY = clampFloat(b.badgeNameY, 0.0f, 1.0f);

        this.badgeTimeEnabled = b.badgeTimeEnabled;
        this.badgeTimeColor = (b.badgeTimeColor | 0xFF000000);
        this.badgeTimeScale = clampFloat(b.badgeTimeScale, MIN_BADGE_SCALE, MAX_BADGE_SCALE);
        this.badgeTimeX = clampFloat(b.badgeTimeX, 0.0f, 1.0f);
        this.badgeTimeY = clampFloat(b.badgeTimeY, 0.0f, 1.0f);

        this.touchActionEnabled = b.touchActionEnabled;
        String sa = b.selectedActions == null ? "*" : b.selectedActions.trim();
        if (sa.isEmpty()) sa = "*";
        this.selectedActions = sa.length() > 512 ? sa.substring(0, 512) : sa;
        this.eyeFollowEnabled = b.eyeFollowEnabled;
        this.idleActionEnabled = b.idleActionEnabled;
        this.idleActionIntervalSec = clampInt(b.idleActionIntervalSec, 60, 300);
        this.hourlyActionEnabled = b.hourlyActionEnabled;
        this.chargingActionEnabled = b.chargingActionEnabled;
        this.disableLongPressWallpaper = b.disableLongPressWallpaper;
        this.disableModule = b.disableModule;
        this.smartPower = b.smartPower;
        this.dimFreeze = b.dimFreeze;
    }

    public Builder toBuilder() {
        return new Builder(this);
    }

    public RearConfig withBg(String nextBgType, int nextBgColor, long nextBgMediaVersion) {
        return toBuilder()
                .bgType(nextBgType)
                .bgColor(nextBgColor)
                .bgMediaVersion(nextBgMediaVersion)
                .build();
    }

    public static RearConfig fromBundle(Bundle b) {
        if (b == null) return DEFAULTS;
        try {
            return new Builder()
                    .activeCharacter(b.getString(KEY_ACTIVE_CHARACTER, DEFAULTS.activeCharacter))
                    .activeFps(b.getInt(KEY_ACTIVE_FPS, DEFAULTS.activeFps))
                    .idleFps(b.getInt(KEY_IDLE_FPS, DEFAULTS.idleFps))
                    .aodFps(b.getInt(KEY_AOD_FPS, DEFAULTS.aodFps))
                    .aodBrightness(b.getFloat(KEY_AOD_BRIGHTNESS, DEFAULTS.aodBrightness))
                    .bgBrightness(b.getFloat(KEY_BG_BRIGHTNESS, DEFAULTS.bgBrightness))
                    .aodBgBrightness(b.getFloat(KEY_AOD_BG_BRIGHTNESS, DEFAULTS.aodBgBrightness))
                    .aodLyricBrightness(b.getFloat(KEY_AOD_LYRIC_BRIGHTNESS, DEFAULTS.aodLyricBrightness))
                    .debugLogEnabled(b.getBoolean(KEY_DEBUG_LOG, DEFAULTS.debugLogEnabled))
                    .scaleMultiplier(b.getFloat(KEY_SCALE_MULTIPLIER, DEFAULTS.scaleMultiplier))
                    .motionAmplitudePercent(b.getInt(KEY_MOTION_AMPLITUDE_PERCENT, DEFAULTS.motionAmplitudePercent))
                    .offsetXDelta(b.getFloat(KEY_OFFSET_X_DELTA, DEFAULTS.offsetXDelta))
                    .offsetYDelta(b.getFloat(KEY_OFFSET_Y_DELTA, DEFAULTS.offsetYDelta))
                    .bgColor(b.getInt(KEY_BG_COLOR, DEFAULTS.bgColor))
                    .bgType(b.getString(KEY_BG_TYPE, DEFAULTS.bgType))
                    .bgMediaVersion(b.getLong(KEY_BG_MEDIA_VERSION, DEFAULTS.bgMediaVersion))
                    .bgGradientEnd(b.getInt(KEY_BG_GRADIENT_END, DEFAULTS.bgGradientEnd))
                    .bgGradientAngle(b.getInt(KEY_BG_GRADIENT_ANGLE, DEFAULTS.bgGradientAngle))
                    .bgBlurEnabled(b.getBoolean(KEY_BG_BLUR_ENABLED, DEFAULTS.bgBlurEnabled))
                    .bgBlurRadius(b.getInt(KEY_BG_BLUR_RADIUS, DEFAULTS.bgBlurRadius))
                    .bgStoryFile(b.getString(KEY_BG_STORY_FILE, DEFAULTS.bgStoryFile))
                    .waveEnabled(b.getBoolean(KEY_WAVE_ENABLED, DEFAULTS.waveEnabled))
                    .waveColor(b.getInt(KEY_WAVE_COLOR, DEFAULTS.waveColor))
                    .duoEnabled(b.getBoolean(KEY_DUO_ENABLED, DEFAULTS.duoEnabled))
                    .secondCharacter(b.getString(KEY_SECOND_CHARACTER, DEFAULTS.secondCharacter))
                    .secondScale(b.getFloat(KEY_SECOND_SCALE, DEFAULTS.secondScale))
                    .secondOffsetX(b.getFloat(KEY_SECOND_OFFSET_X, DEFAULTS.secondOffsetX))
                    .secondOffsetY(b.getFloat(KEY_SECOND_OFFSET_Y, DEFAULTS.secondOffsetY))
                    .voiceEnabled(b.getBoolean(KEY_VOICE_ENABLED, DEFAULTS.voiceEnabled))
                    .voiceMode(b.getString(KEY_VOICE_MODE, DEFAULTS.voiceMode))
                    .fixedVoiceFile(b.getString(KEY_FIXED_VOICE_FILE, DEFAULTS.fixedVoiceFile))
                    .badgeNameEnabled(b.getBoolean(KEY_BADGE_NAME_ENABLED, DEFAULTS.badgeNameEnabled))
                    .badgeText(b.getString(KEY_BADGE_TEXT, DEFAULTS.badgeText))
                    .badgeNameColor(b.getInt(KEY_BADGE_NAME_COLOR, DEFAULTS.badgeNameColor))
                    .badgeNameScale(b.getFloat(KEY_BADGE_NAME_SCALE, DEFAULTS.badgeNameScale))
                    .badgeNameX(b.getFloat(KEY_BADGE_NAME_X, DEFAULTS.badgeNameX))
                    .badgeNameY(b.getFloat(KEY_BADGE_NAME_Y, DEFAULTS.badgeNameY))
                    .badgeTimeEnabled(b.getBoolean(KEY_BADGE_TIME_ENABLED, DEFAULTS.badgeTimeEnabled))
                    .badgeTimeColor(b.getInt(KEY_BADGE_TIME_COLOR, DEFAULTS.badgeTimeColor))
                    .badgeTimeScale(b.getFloat(KEY_BADGE_TIME_SCALE, DEFAULTS.badgeTimeScale))
                    .badgeTimeX(b.getFloat(KEY_BADGE_TIME_X, DEFAULTS.badgeTimeX))
                    .badgeTimeY(b.getFloat(KEY_BADGE_TIME_Y, DEFAULTS.badgeTimeY))
                    .touchActionEnabled(b.getBoolean(KEY_TOUCH_ACTION, DEFAULTS.touchActionEnabled))
                    .selectedActions(b.getString(KEY_SELECTED_ACTIONS, DEFAULTS.selectedActions))
                    .eyeFollowEnabled(b.getBoolean(KEY_EYE_FOLLOW, DEFAULTS.eyeFollowEnabled))
                    .idleActionEnabled(b.getBoolean(KEY_IDLE_ACTION, DEFAULTS.idleActionEnabled))
                    .idleActionIntervalSec(b.getInt(KEY_IDLE_ACTION_INTERVAL, DEFAULTS.idleActionIntervalSec))
                    .hourlyActionEnabled(b.getBoolean(KEY_HOURLY_ACTION, DEFAULTS.hourlyActionEnabled))
                    .chargingActionEnabled(b.getBoolean(KEY_CHARGING_ACTION, DEFAULTS.chargingActionEnabled))
                    .disableLongPressWallpaper(b.getBoolean(KEY_DISABLE_LONG_PRESS_WALLPAPER, DEFAULTS.disableLongPressWallpaper))
                    .disableModule(b.getBoolean(KEY_DISABLE_MODULE, DEFAULTS.disableModule))
                    .smartPower(b.getBoolean(KEY_SMART_POWER, DEFAULTS.smartPower))
                    .dimFreeze(b.getBoolean(KEY_DIM_FREEZE, DEFAULTS.dimFreeze))
                    .build();
        } catch (Throwable ignored) {
            return DEFAULTS;
        }
    }

    public static RearConfig fromPrefs(SharedPreferences prefs) {
        if (prefs == null) return DEFAULTS;
        try {
            return new Builder()
                    .activeCharacter(prefs.getString(KEY_ACTIVE_CHARACTER, DEFAULTS.activeCharacter))
                    .activeFps(prefs.getInt(KEY_ACTIVE_FPS, DEFAULTS.activeFps))
                    .idleFps(prefs.getInt(KEY_IDLE_FPS, DEFAULTS.idleFps))
                    .aodFps(prefs.getInt(KEY_AOD_FPS, DEFAULTS.aodFps))
                    .aodBrightness(prefs.getFloat(KEY_AOD_BRIGHTNESS, DEFAULTS.aodBrightness))
                    .bgBrightness(prefs.getFloat(KEY_BG_BRIGHTNESS, DEFAULTS.bgBrightness))
                    .aodBgBrightness(prefs.getFloat(KEY_AOD_BG_BRIGHTNESS, DEFAULTS.aodBgBrightness))
                    .aodLyricBrightness(prefs.getFloat(KEY_AOD_LYRIC_BRIGHTNESS, DEFAULTS.aodLyricBrightness))
                    .debugLogEnabled(prefs.getBoolean(KEY_DEBUG_LOG, DEFAULTS.debugLogEnabled))
                    .scaleMultiplier(prefs.getFloat(KEY_SCALE_MULTIPLIER, DEFAULTS.scaleMultiplier))
                    .motionAmplitudePercent(prefs.getInt(KEY_MOTION_AMPLITUDE_PERCENT, DEFAULTS.motionAmplitudePercent))
                    .offsetXDelta(prefs.getFloat(KEY_OFFSET_X_DELTA, DEFAULTS.offsetXDelta))
                    .offsetYDelta(prefs.getFloat(KEY_OFFSET_Y_DELTA, DEFAULTS.offsetYDelta))
                    .bgColor(prefs.getInt(KEY_BG_COLOR, DEFAULTS.bgColor))
                    .bgType(prefs.getString(KEY_BG_TYPE, DEFAULTS.bgType))
                    .bgMediaVersion(prefs.getLong(KEY_BG_MEDIA_VERSION, DEFAULTS.bgMediaVersion))
                    .bgGradientEnd(prefs.getInt(KEY_BG_GRADIENT_END, DEFAULTS.bgGradientEnd))
                    .bgGradientAngle(prefs.getInt(KEY_BG_GRADIENT_ANGLE, DEFAULTS.bgGradientAngle))
                    .bgBlurEnabled(prefs.getBoolean(KEY_BG_BLUR_ENABLED, DEFAULTS.bgBlurEnabled))
                    .bgBlurRadius(prefs.getInt(KEY_BG_BLUR_RADIUS, DEFAULTS.bgBlurRadius))
                    .bgStoryFile(prefs.getString(KEY_BG_STORY_FILE, DEFAULTS.bgStoryFile))
                    .waveEnabled(prefs.getBoolean(KEY_WAVE_ENABLED, DEFAULTS.waveEnabled))
                    .waveColor(prefs.getInt(KEY_WAVE_COLOR, DEFAULTS.waveColor))
                    .duoEnabled(prefs.getBoolean(KEY_DUO_ENABLED, DEFAULTS.duoEnabled))
                    .secondCharacter(prefs.getString(KEY_SECOND_CHARACTER, DEFAULTS.secondCharacter))
                    .secondScale(prefs.getFloat(KEY_SECOND_SCALE, DEFAULTS.secondScale))
                    .secondOffsetX(prefs.getFloat(KEY_SECOND_OFFSET_X, DEFAULTS.secondOffsetX))
                    .secondOffsetY(prefs.getFloat(KEY_SECOND_OFFSET_Y, DEFAULTS.secondOffsetY))
                    .voiceEnabled(prefs.getBoolean(KEY_VOICE_ENABLED, DEFAULTS.voiceEnabled))
                    .voiceMode(prefs.getString(KEY_VOICE_MODE, DEFAULTS.voiceMode))
                    .fixedVoiceFile(prefs.getString(KEY_FIXED_VOICE_FILE, DEFAULTS.fixedVoiceFile))
                    .badgeNameEnabled(prefs.getBoolean(KEY_BADGE_NAME_ENABLED, DEFAULTS.badgeNameEnabled))
                    .badgeText(prefs.getString(KEY_BADGE_TEXT, DEFAULTS.badgeText))
                    .badgeNameColor(prefs.getInt(KEY_BADGE_NAME_COLOR, DEFAULTS.badgeNameColor))
                    .badgeNameScale(prefs.getFloat(KEY_BADGE_NAME_SCALE, DEFAULTS.badgeNameScale))
                    .badgeNameX(prefs.getFloat(KEY_BADGE_NAME_X, DEFAULTS.badgeNameX))
                    .badgeNameY(prefs.getFloat(KEY_BADGE_NAME_Y, DEFAULTS.badgeNameY))
                    .badgeTimeEnabled(prefs.getBoolean(KEY_BADGE_TIME_ENABLED, DEFAULTS.badgeTimeEnabled))
                    .badgeTimeColor(prefs.getInt(KEY_BADGE_TIME_COLOR, DEFAULTS.badgeTimeColor))
                    .badgeTimeScale(prefs.getFloat(KEY_BADGE_TIME_SCALE, DEFAULTS.badgeTimeScale))
                    .badgeTimeX(prefs.getFloat(KEY_BADGE_TIME_X, DEFAULTS.badgeTimeX))
                    .badgeTimeY(prefs.getFloat(KEY_BADGE_TIME_Y, DEFAULTS.badgeTimeY))
                    .touchActionEnabled(prefs.getBoolean(KEY_TOUCH_ACTION, DEFAULTS.touchActionEnabled))
                    .selectedActions(prefs.getString(KEY_SELECTED_ACTIONS, DEFAULTS.selectedActions))
                    .eyeFollowEnabled(prefs.getBoolean(KEY_EYE_FOLLOW, DEFAULTS.eyeFollowEnabled))
                    .idleActionEnabled(prefs.getBoolean(KEY_IDLE_ACTION, DEFAULTS.idleActionEnabled))
                    .idleActionIntervalSec(prefs.getInt(KEY_IDLE_ACTION_INTERVAL, DEFAULTS.idleActionIntervalSec))
                    .hourlyActionEnabled(prefs.getBoolean(KEY_HOURLY_ACTION, DEFAULTS.hourlyActionEnabled))
                    .chargingActionEnabled(prefs.getBoolean(KEY_CHARGING_ACTION, DEFAULTS.chargingActionEnabled))
                    .disableLongPressWallpaper(prefs.getBoolean(KEY_DISABLE_LONG_PRESS_WALLPAPER, DEFAULTS.disableLongPressWallpaper))
                    .disableModule(prefs.getBoolean(KEY_DISABLE_MODULE, DEFAULTS.disableModule))
                    .smartPower(prefs.getBoolean(KEY_SMART_POWER, DEFAULTS.smartPower))
                    .dimFreeze(prefs.getBoolean(KEY_DIM_FREEZE, DEFAULTS.dimFreeze))
                    .build();
        } catch (Throwable ignored) {
            return DEFAULTS;
        }
    }

    public Bundle toBundle() {
        Bundle b = new Bundle();
        b.putString(KEY_ACTIVE_CHARACTER, activeCharacter);
        b.putInt(KEY_ACTIVE_FPS, activeFps);
        b.putInt(KEY_IDLE_FPS, idleFps);
        b.putInt(KEY_AOD_FPS, aodFps);
        b.putFloat(KEY_AOD_BRIGHTNESS, aodBrightness);
        b.putFloat(KEY_BG_BRIGHTNESS, bgBrightness);
        b.putFloat(KEY_AOD_BG_BRIGHTNESS, aodBgBrightness);
        b.putFloat(KEY_AOD_LYRIC_BRIGHTNESS, aodLyricBrightness);
        b.putBoolean(KEY_DEBUG_LOG, debugLogEnabled);
        b.putFloat(KEY_SCALE_MULTIPLIER, scaleMultiplier);
        b.putInt(KEY_MOTION_AMPLITUDE_PERCENT, motionAmplitudePercent);
        b.putFloat(KEY_OFFSET_X_DELTA, offsetXDelta);
        b.putFloat(KEY_OFFSET_Y_DELTA, offsetYDelta);
        b.putInt(KEY_BG_COLOR, bgColor);
        b.putString(KEY_BG_TYPE, bgType);
        b.putLong(KEY_BG_MEDIA_VERSION, bgMediaVersion);
        b.putInt(KEY_BG_GRADIENT_END, bgGradientEnd);
        b.putInt(KEY_BG_GRADIENT_ANGLE, bgGradientAngle);
        b.putBoolean(KEY_BG_BLUR_ENABLED, bgBlurEnabled);
        b.putInt(KEY_BG_BLUR_RADIUS, bgBlurRadius);
        b.putString(KEY_BG_STORY_FILE, bgStoryFile);
        b.putBoolean(KEY_WAVE_ENABLED, waveEnabled);
        b.putInt(KEY_WAVE_COLOR, waveColor);
        b.putBoolean(KEY_DUO_ENABLED, duoEnabled);
        b.putString(KEY_SECOND_CHARACTER, secondCharacter);
        b.putFloat(KEY_SECOND_SCALE, secondScale);
        b.putFloat(KEY_SECOND_OFFSET_X, secondOffsetX);
        b.putFloat(KEY_SECOND_OFFSET_Y, secondOffsetY);
        b.putBoolean(KEY_VOICE_ENABLED, voiceEnabled);
        b.putString(KEY_VOICE_MODE, voiceMode);
        b.putString(KEY_FIXED_VOICE_FILE, fixedVoiceFile);
        b.putBoolean(KEY_BADGE_NAME_ENABLED, badgeNameEnabled);
        b.putString(KEY_BADGE_TEXT, badgeText);
        b.putInt(KEY_BADGE_NAME_COLOR, badgeNameColor);
        b.putFloat(KEY_BADGE_NAME_SCALE, badgeNameScale);
        b.putFloat(KEY_BADGE_NAME_X, badgeNameX);
        b.putFloat(KEY_BADGE_NAME_Y, badgeNameY);
        b.putBoolean(KEY_BADGE_TIME_ENABLED, badgeTimeEnabled);
        b.putInt(KEY_BADGE_TIME_COLOR, badgeTimeColor);
        b.putFloat(KEY_BADGE_TIME_SCALE, badgeTimeScale);
        b.putFloat(KEY_BADGE_TIME_X, badgeTimeX);
        b.putFloat(KEY_BADGE_TIME_Y, badgeTimeY);
        b.putBoolean(KEY_TOUCH_ACTION, touchActionEnabled);
        b.putString(KEY_SELECTED_ACTIONS, selectedActions);
        b.putBoolean(KEY_EYE_FOLLOW, eyeFollowEnabled);
        b.putBoolean(KEY_IDLE_ACTION, idleActionEnabled);
        b.putInt(KEY_IDLE_ACTION_INTERVAL, idleActionIntervalSec);
        b.putBoolean(KEY_HOURLY_ACTION, hourlyActionEnabled);
        b.putBoolean(KEY_CHARGING_ACTION, chargingActionEnabled);
        b.putBoolean(KEY_DISABLE_LONG_PRESS_WALLPAPER, disableLongPressWallpaper);
        b.putBoolean(KEY_DISABLE_MODULE, disableModule);
        b.putBoolean(KEY_SMART_POWER, smartPower);
        b.putBoolean(KEY_DIM_FREEZE, dimFreeze);
        return b;
    }

    public void saveToPrefs(SharedPreferences prefs) {
        prefs.edit()
                .putString(KEY_ACTIVE_CHARACTER, activeCharacter)
                .putInt(KEY_ACTIVE_FPS, activeFps)
                .putInt(KEY_IDLE_FPS, idleFps)
                .putInt(KEY_AOD_FPS, aodFps)
                .putFloat(KEY_AOD_BRIGHTNESS, aodBrightness)
                .putFloat(KEY_BG_BRIGHTNESS, bgBrightness)
                .putFloat(KEY_AOD_BG_BRIGHTNESS, aodBgBrightness)
                .putFloat(KEY_AOD_LYRIC_BRIGHTNESS, aodLyricBrightness)
                .putBoolean(KEY_DEBUG_LOG, debugLogEnabled)
                .putFloat(KEY_SCALE_MULTIPLIER, scaleMultiplier)
                .putInt(KEY_MOTION_AMPLITUDE_PERCENT, motionAmplitudePercent)
                .putFloat(KEY_OFFSET_X_DELTA, offsetXDelta)
                .putFloat(KEY_OFFSET_Y_DELTA, offsetYDelta)
                .putInt(KEY_BG_COLOR, bgColor)
                .putString(KEY_BG_TYPE, bgType)
                .putLong(KEY_BG_MEDIA_VERSION, bgMediaVersion)
                .putInt(KEY_BG_GRADIENT_END, bgGradientEnd)
                .putInt(KEY_BG_GRADIENT_ANGLE, bgGradientAngle)
                .putBoolean(KEY_BG_BLUR_ENABLED, bgBlurEnabled)
                .putInt(KEY_BG_BLUR_RADIUS, bgBlurRadius)
                .putString(KEY_BG_STORY_FILE, bgStoryFile)
                .putBoolean(KEY_WAVE_ENABLED, waveEnabled)
                .putInt(KEY_WAVE_COLOR, waveColor)
                .putBoolean(KEY_DUO_ENABLED, duoEnabled)
                .putString(KEY_SECOND_CHARACTER, secondCharacter)
                .putFloat(KEY_SECOND_SCALE, secondScale)
                .putFloat(KEY_SECOND_OFFSET_X, secondOffsetX)
                .putFloat(KEY_SECOND_OFFSET_Y, secondOffsetY)
                .putBoolean(KEY_VOICE_ENABLED, voiceEnabled)
                .putString(KEY_VOICE_MODE, voiceMode)
                .putString(KEY_FIXED_VOICE_FILE, fixedVoiceFile)
                .putBoolean(KEY_BADGE_NAME_ENABLED, badgeNameEnabled)
                .putString(KEY_BADGE_TEXT, badgeText)
                .putInt(KEY_BADGE_NAME_COLOR, badgeNameColor)
                .putFloat(KEY_BADGE_NAME_SCALE, badgeNameScale)
                .putFloat(KEY_BADGE_NAME_X, badgeNameX)
                .putFloat(KEY_BADGE_NAME_Y, badgeNameY)
                .putBoolean(KEY_BADGE_TIME_ENABLED, badgeTimeEnabled)
                .putInt(KEY_BADGE_TIME_COLOR, badgeTimeColor)
                .putFloat(KEY_BADGE_TIME_SCALE, badgeTimeScale)
                .putFloat(KEY_BADGE_TIME_X, badgeTimeX)
                .putFloat(KEY_BADGE_TIME_Y, badgeTimeY)
                .putBoolean(KEY_TOUCH_ACTION, touchActionEnabled)
                .putString(KEY_SELECTED_ACTIONS, selectedActions)
                .putBoolean(KEY_EYE_FOLLOW, eyeFollowEnabled)
                .putBoolean(KEY_IDLE_ACTION, idleActionEnabled)
                .putInt(KEY_IDLE_ACTION_INTERVAL, idleActionIntervalSec)
                .putBoolean(KEY_HOURLY_ACTION, hourlyActionEnabled)
                .putBoolean(KEY_CHARGING_ACTION, chargingActionEnabled)
                .putBoolean(KEY_DISABLE_LONG_PRESS_WALLPAPER, disableLongPressWallpaper)
                .putBoolean(KEY_DISABLE_MODULE, disableModule)
                .putBoolean(KEY_SMART_POWER, smartPower)
                .putBoolean(KEY_DIM_FREEZE, dimFreeze)
                .apply();
    }

    private static int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static float clampFloat(float v, float min, float max) {
        if (!Float.isFinite(v)) return min;
        return Math.max(min, Math.min(max, v));
    }

    private static String normalizeBgType(String t) {
        if (BG_TYPE_GRADIENT.equals(t)) return BG_TYPE_GRADIENT;
        if (BG_TYPE_STORY.equals(t)) return BG_TYPE_STORY;
        if (BG_TYPE_IMAGE.equals(t)) return BG_TYPE_IMAGE;
        if (BG_TYPE_VIDEO.equals(t)) return BG_TYPE_VIDEO;
        return BG_TYPE_COLOR;
    }

    private static int normalizeGradientAngle(int deg) {
        if (deg == 45 || deg == 90 || deg == 135 || deg == 180) return deg;
        return 135;
    }

    private static int normalizeBlurRadius(int r) {
        if (r <= 8) return 6;
        if (r <= 16) return 12;
        return 20;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof RearConfig)) return false;
        RearConfig other = (RearConfig) o;
        return activeFps == other.activeFps
                && idleFps == other.idleFps
                && aodFps == other.aodFps
                && Math.abs(aodBrightness - other.aodBrightness) < 0.001f
                && Math.abs(bgBrightness - other.bgBrightness) < 0.001f
                && Math.abs(aodBgBrightness - other.aodBgBrightness) < 0.001f
                && Math.abs(aodLyricBrightness - other.aodLyricBrightness) < 0.001f
                && debugLogEnabled == other.debugLogEnabled
                && Math.abs(scaleMultiplier - other.scaleMultiplier) < 0.001f
                && motionAmplitudePercent == other.motionAmplitudePercent
                && Math.abs(offsetXDelta - other.offsetXDelta) < 0.001f
                && Math.abs(offsetYDelta - other.offsetYDelta) < 0.001f
                && bgColor == other.bgColor
                && bgType.equals(other.bgType)
                && bgMediaVersion == other.bgMediaVersion
                && bgGradientEnd == other.bgGradientEnd
                && bgGradientAngle == other.bgGradientAngle
                && bgBlurEnabled == other.bgBlurEnabled
                && bgBlurRadius == other.bgBlurRadius
                && bgStoryFile.equals(other.bgStoryFile)
                && waveEnabled == other.waveEnabled
                && waveColor == other.waveColor
                && duoEnabled == other.duoEnabled
                && secondCharacter.equals(other.secondCharacter)
                && Math.abs(secondScale - other.secondScale) < 0.001f
                && Math.abs(secondOffsetX - other.secondOffsetX) < 0.001f
                && Math.abs(secondOffsetY - other.secondOffsetY) < 0.001f
                && voiceEnabled == other.voiceEnabled
                && voiceMode.equals(other.voiceMode)
                && fixedVoiceFile.equals(other.fixedVoiceFile)
                && badgeNameEnabled == other.badgeNameEnabled
                && badgeText.equals(other.badgeText)
                && badgeNameColor == other.badgeNameColor
                && Math.abs(badgeNameScale - other.badgeNameScale) < 0.001f
                && Math.abs(badgeNameX - other.badgeNameX) < 0.001f
                && Math.abs(badgeNameY - other.badgeNameY) < 0.001f
                && badgeTimeEnabled == other.badgeTimeEnabled
                && badgeTimeColor == other.badgeTimeColor
                && Math.abs(badgeTimeScale - other.badgeTimeScale) < 0.001f
                && Math.abs(badgeTimeX - other.badgeTimeX) < 0.001f
                && Math.abs(badgeTimeY - other.badgeTimeY) < 0.001f
                && touchActionEnabled == other.touchActionEnabled
                && selectedActions.equals(other.selectedActions)
                && eyeFollowEnabled == other.eyeFollowEnabled
                && idleActionEnabled == other.idleActionEnabled
                && idleActionIntervalSec == other.idleActionIntervalSec
                && hourlyActionEnabled == other.hourlyActionEnabled
                && chargingActionEnabled == other.chargingActionEnabled
                && disableLongPressWallpaper == other.disableLongPressWallpaper
                && disableModule == other.disableModule
                && smartPower == other.smartPower
                && dimFreeze == other.dimFreeze
                && activeCharacter.equals(other.activeCharacter);
    }

    @Override
    public int hashCode() {
        int r = activeCharacter.hashCode();
        r = 31 * r + activeFps;
        r = 31 * r + idleFps;
        r = 31 * r + aodFps;
        r = 31 * r + Math.round(aodBrightness * 100f);
        r = 31 * r + Math.round(bgBrightness * 100f);
        r = 31 * r + Math.round(aodBgBrightness * 100f);
        r = 31 * r + Math.round(aodLyricBrightness * 100f);
        r = 31 * r + (debugLogEnabled ? 1 : 0);
        r = 31 * r + Math.round(scaleMultiplier * 100f);
        r = 31 * r + motionAmplitudePercent;
        r = 31 * r + Math.round(offsetXDelta * 100f);
        r = 31 * r + Math.round(offsetYDelta * 100f);
        r = 31 * r + bgColor;
        r = 31 * r + bgType.hashCode();
        r = 31 * r + (int) (bgMediaVersion ^ (bgMediaVersion >>> 32));
        r = 31 * r + bgGradientEnd;
        r = 31 * r + bgGradientAngle;
        r = 31 * r + (bgBlurEnabled ? 1 : 0);
        r = 31 * r + bgBlurRadius;
        r = 31 * r + bgStoryFile.hashCode();
        r = 31 * r + (waveEnabled ? 1 : 0);
        r = 31 * r + waveColor;
        r = 31 * r + (duoEnabled ? 1 : 0);
        r = 31 * r + secondCharacter.hashCode();
        r = 31 * r + Math.round(secondScale * 100f);
        r = 31 * r + Math.round(secondOffsetX * 100f);
        r = 31 * r + Math.round(secondOffsetY * 100f);
        r = 31 * r + (voiceEnabled ? 1 : 0);
        r = 31 * r + voiceMode.hashCode();
        r = 31 * r + fixedVoiceFile.hashCode();
        r = 31 * r + (badgeNameEnabled ? 1 : 0);
        r = 31 * r + badgeText.hashCode();
        r = 31 * r + badgeNameColor;
        r = 31 * r + Math.round(badgeNameScale * 100f);
        r = 31 * r + Math.round(badgeNameX * 100f);
        r = 31 * r + Math.round(badgeNameY * 100f);
        r = 31 * r + (badgeTimeEnabled ? 1 : 0);
        r = 31 * r + badgeTimeColor;
        r = 31 * r + Math.round(badgeTimeScale * 100f);
        r = 31 * r + Math.round(badgeTimeX * 100f);
        r = 31 * r + Math.round(badgeTimeY * 100f);
        r = 31 * r + (touchActionEnabled ? 1 : 0);
        r = 31 * r + selectedActions.hashCode();
        r = 31 * r + (eyeFollowEnabled ? 1 : 0);
        r = 31 * r + (idleActionEnabled ? 1 : 0);
        r = 31 * r + idleActionIntervalSec;
        r = 31 * r + (hourlyActionEnabled ? 1 : 0);
        r = 31 * r + (chargingActionEnabled ? 1 : 0);
        r = 31 * r + (disableLongPressWallpaper ? 1 : 0);
        r = 31 * r + (disableModule ? 1 : 0);
        r = 31 * r + (smartPower ? 1 : 0);
        r = 31 * r + (dimFreeze ? 1 : 0);
        return r;
    }

    public static final class Builder {
        private String activeCharacter = CharacterPack.DEFAULT_CHARACTER_ID;
        private int activeFps = 30;
        private int idleFps = 12;
        private int aodFps = 10;
        private float aodBrightness = 0.65f;
        private float bgBrightness = 0.85f;
        private float aodBgBrightness = 0.40f;
        private float aodLyricBrightness = 0.74f;
        private boolean debugLogEnabled = true;
        private float scaleMultiplier = 1.75f;
        private int motionAmplitudePercent = 100;
        private float offsetXDelta = -0.20000005f;
        private float offsetYDelta = -1.1f;

        private int bgColor = 0xFFEDB5FF;
        private String bgType = BG_TYPE_VIDEO;
        private long bgMediaVersion = 0L;
        private int bgGradientEnd = 0xFF30395B;
        private int bgGradientAngle = 135;
        private boolean bgBlurEnabled = false;
        private int bgBlurRadius = 12;
        private String bgStoryFile = "";
        private boolean waveEnabled = true;
        private int waveColor = 0xFFF28EAE;

        private boolean duoEnabled = false;
        private String secondCharacter = "tomorin-live_01";
        private float secondScale = 1.0f;
        private float secondOffsetX = -0.55f;
        private float secondOffsetY = 0.0f;

        private boolean voiceEnabled = true;
        private String voiceMode = VOICE_MODE_RANDOM;
        private String fixedVoiceFile = "541b130b9121fd8029ffb1f7f857d4069bcaa697e161fea83e090662771ecd11.opus";

        private boolean badgeNameEnabled = false;
        private String badgeText = "";
        private int badgeNameColor = 0xFF161620;
        private float badgeNameScale = 1.0f;
        private float badgeNameX = 0.50f;
        private float badgeNameY = 0.22f;

        private boolean badgeTimeEnabled = true;
        private int badgeTimeColor = 0xFF906D9D;
        private float badgeTimeScale = 0.55f;
        private float badgeTimeX = 0.90f;
        private float badgeTimeY = 0.10f;

        private boolean touchActionEnabled = true;
        private String selectedActions = "*";
        private boolean eyeFollowEnabled = true;
        private boolean idleActionEnabled = true;
        private int idleActionIntervalSec = 60;
        private boolean hourlyActionEnabled = false;
        private boolean chargingActionEnabled = true;
        private boolean disableLongPressWallpaper = true;
        private boolean disableModule = false;
        private boolean smartPower = true;
        private boolean dimFreeze = false;

        public Builder() {}

        public Builder(RearConfig c) {
            this.activeCharacter = c.activeCharacter;
            this.activeFps = c.activeFps;
            this.idleFps = c.idleFps;
            this.aodFps = c.aodFps;
            this.aodBrightness = c.aodBrightness;
            this.bgBrightness = c.bgBrightness;
            this.aodBgBrightness = c.aodBgBrightness;
            this.aodLyricBrightness = c.aodLyricBrightness;
            this.debugLogEnabled = c.debugLogEnabled;
            this.scaleMultiplier = c.scaleMultiplier;
            this.motionAmplitudePercent = c.motionAmplitudePercent;
            this.offsetXDelta = c.offsetXDelta;
            this.offsetYDelta = c.offsetYDelta;
            this.bgColor = c.bgColor;
            this.bgType = c.bgType;
            this.bgMediaVersion = c.bgMediaVersion;
            this.bgGradientEnd = c.bgGradientEnd;
            this.bgGradientAngle = c.bgGradientAngle;
            this.bgBlurEnabled = c.bgBlurEnabled;
            this.bgBlurRadius = c.bgBlurRadius;
            this.bgStoryFile = c.bgStoryFile;
            this.waveEnabled = c.waveEnabled;
            this.waveColor = c.waveColor;
            this.duoEnabled = c.duoEnabled;
            this.secondCharacter = c.secondCharacter;
            this.secondScale = c.secondScale;
            this.secondOffsetX = c.secondOffsetX;
            this.secondOffsetY = c.secondOffsetY;
            this.voiceEnabled = c.voiceEnabled;
            this.voiceMode = c.voiceMode;
            this.fixedVoiceFile = c.fixedVoiceFile;
            this.badgeNameEnabled = c.badgeNameEnabled;
            this.badgeText = c.badgeText;
            this.badgeNameColor = c.badgeNameColor;
            this.badgeNameScale = c.badgeNameScale;
            this.badgeNameX = c.badgeNameX;
            this.badgeNameY = c.badgeNameY;
            this.badgeTimeEnabled = c.badgeTimeEnabled;
            this.badgeTimeColor = c.badgeTimeColor;
            this.badgeTimeScale = c.badgeTimeScale;
            this.badgeTimeX = c.badgeTimeX;
            this.badgeTimeY = c.badgeTimeY;
            this.touchActionEnabled = c.touchActionEnabled;
            this.selectedActions = c.selectedActions;
            this.eyeFollowEnabled = c.eyeFollowEnabled;
            this.idleActionEnabled = c.idleActionEnabled;
            this.idleActionIntervalSec = c.idleActionIntervalSec;
            this.hourlyActionEnabled = c.hourlyActionEnabled;
            this.chargingActionEnabled = c.chargingActionEnabled;
            this.disableLongPressWallpaper = c.disableLongPressWallpaper;
            this.disableModule = c.disableModule;
            this.smartPower = c.smartPower;
            this.dimFreeze = c.dimFreeze;
        }

        public Builder activeCharacter(String v) { this.activeCharacter = v; return this; }
        public Builder activeFps(int v) { this.activeFps = v; return this; }
        public Builder idleFps(int v) { this.idleFps = v; return this; }
        public Builder aodFps(int v) { this.aodFps = v; return this; }
        public Builder aodBrightness(float v) { this.aodBrightness = v; return this; }
        public Builder bgBrightness(float v) { this.bgBrightness = v; return this; }
        public Builder aodBgBrightness(float v) { this.aodBgBrightness = v; return this; }
        public Builder aodLyricBrightness(float v) { this.aodLyricBrightness = v; return this; }
        public Builder debugLogEnabled(boolean v) { this.debugLogEnabled = v; return this; }
        public Builder scaleMultiplier(float v) { this.scaleMultiplier = v; return this; }
        public Builder motionAmplitudePercent(int v) { this.motionAmplitudePercent = v; return this; }
        public Builder offsetXDelta(float v) { this.offsetXDelta = v; return this; }
        public Builder offsetYDelta(float v) { this.offsetYDelta = v; return this; }
        public Builder bgColor(int v) { this.bgColor = v; return this; }
        public Builder bgType(String v) { this.bgType = v; return this; }
        public Builder bgMediaVersion(long v) { this.bgMediaVersion = v; return this; }
        public Builder bgGradientEnd(int v) { this.bgGradientEnd = v; return this; }
        public Builder bgGradientAngle(int v) { this.bgGradientAngle = v; return this; }
        public Builder bgBlurEnabled(boolean v) { this.bgBlurEnabled = v; return this; }
        public Builder bgBlurRadius(int v) { this.bgBlurRadius = v; return this; }
        public Builder bgStoryFile(String v) { this.bgStoryFile = v; return this; }
        public Builder waveEnabled(boolean v) { this.waveEnabled = v; return this; }
        public Builder waveColor(int v) { this.waveColor = v; return this; }
        public Builder duoEnabled(boolean v) { this.duoEnabled = v; return this; }
        public Builder secondCharacter(String v) { this.secondCharacter = v; return this; }
        public Builder secondScale(float v) { this.secondScale = v; return this; }
        public Builder secondOffsetX(float v) { this.secondOffsetX = v; return this; }
        public Builder secondOffsetY(float v) { this.secondOffsetY = v; return this; }
        public Builder voiceEnabled(boolean v) { this.voiceEnabled = v; return this; }
        public Builder voiceMode(String v) { this.voiceMode = v; return this; }
        public Builder fixedVoiceFile(String v) { this.fixedVoiceFile = v; return this; }
        public Builder badgeNameEnabled(boolean v) { this.badgeNameEnabled = v; return this; }
        public Builder badgeText(String v) { this.badgeText = v; return this; }
        public Builder badgeNameColor(int v) { this.badgeNameColor = v; return this; }
        public Builder badgeNameScale(float v) { this.badgeNameScale = v; return this; }
        public Builder badgeNameX(float v) { this.badgeNameX = v; return this; }
        public Builder badgeNameY(float v) { this.badgeNameY = v; return this; }
        public Builder badgeTimeEnabled(boolean v) { this.badgeTimeEnabled = v; return this; }
        public Builder badgeTimeColor(int v) { this.badgeTimeColor = v; return this; }
        public Builder badgeTimeScale(float v) { this.badgeTimeScale = v; return this; }
        public Builder badgeTimeX(float v) { this.badgeTimeX = v; return this; }
        public Builder badgeTimeY(float v) { this.badgeTimeY = v; return this; }
        public Builder touchActionEnabled(boolean v) { this.touchActionEnabled = v; return this; }
        public Builder selectedActions(String v) { this.selectedActions = v; return this; }
        public Builder eyeFollowEnabled(boolean v) { this.eyeFollowEnabled = v; return this; }
        public Builder idleActionEnabled(boolean v) { this.idleActionEnabled = v; return this; }
        public Builder idleActionIntervalSec(int v) { this.idleActionIntervalSec = v; return this; }
        public Builder hourlyActionEnabled(boolean v) { this.hourlyActionEnabled = v; return this; }
        public Builder chargingActionEnabled(boolean v) { this.chargingActionEnabled = v; return this; }
        public Builder disableLongPressWallpaper(boolean v) { this.disableLongPressWallpaper = v; return this; }
        public Builder disableModule(boolean v) { this.disableModule = v; return this; }
        public Builder smartPower(boolean v) { this.smartPower = v; return this; }
        public Builder dimFreeze(boolean v) { this.dimFreeze = v; return this; }

        public RearConfig build() {
            return new RearConfig(this);
        }
    }
}
