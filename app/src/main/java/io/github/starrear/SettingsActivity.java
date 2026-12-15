package io.github.starrear;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.SurfaceTexture;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;


import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class SettingsActivity extends Activity {
    private static final String PREF_SHOW_ADVANCED = "showAdvancedOptions";
    private static final String PREF_FIRST_LAUNCH_HOST_DETAILS = "firstLaunchHostDetailsShown";
    private static final String PREF_LAST_INSTALL_PROMPT = "lastInstallHostDetailsPrompt";
    private static final long CONFIG_BROADCAST_INTERVAL_MS = 40L;
    private static final int BG_PAGE = 0xFF101411;
    private static final int BG_CARD = 0xFF1C241E;
    private static final int BG_CARD_ALT = 0xFF2A362E;
    private static final int COLOR_ACCENT = 0xFF47775C;
    private static final int COLOR_DANGER = 0xFFEF4444;
    private static final int COLOR_TEXT = 0xFFFFFFFF;
    private static final int COLOR_SUB = 0xFFB3BFB6;
    private static final int COLOR_DIVIDER = 0xFF304038;

    private static final int[] BG_PRESETS = new int[]{
            0xFF000000, // 纯黑 OLED
            0xFF1A1D24, // 曜石深灰
            0xFF0E172A, // 午夜深蓝
            0xFF172554, // 钴蓝夜色
            0xFF1F1638, // 暗夜紫韵
            0xFF3B194D, // 星光紫罗兰
            0xFF281421, // 星云粉黑
            0xFF3D1720, // 绯红暗调
            0xFF0E2429, // 深青墨绿
            0xFF142E22, // 森林松绿
            0xFF241911  // 暖棕夜幕
    };

    private static final int REQ_PICK_IMAGE = 1001;
    private static final int REQ_PICK_VIDEO = 1002;
    private static final int REQ_PICK_CHAR_ZIP = 1003;
    private TextView envLspText;
    private TextView envNotifText;
    private TextView envBatteryText;
    private TextView envPackCountText;
    private TextView envHostModuleText;

    private static final int PAGE_HOME = 0;
    private static final int PAGE_CHARACTER = 1;
    private static final int PAGE_FRAMING = 2;
    private static final int PAGE_INTERACTION = 3;
    private static final int PAGE_POWER = 4;
    private static final int PAGE_BACKGROUND = 6;
    private static final int PAGE_BADGE = 7;
    private static final int PAGE_COLOR_EDITOR = 8;
    private static final int PAGE_DUO = 9;
    private static final int PAGE_VOICE = 10;
    private static final int PAGE_WAVE = 11;
    private static final int PAGE_SETTINGS = 12;
    private static final int PAGE_ONBOARDING = 13;
    private static final int PAGE_ACTION = 14;

    private static final int COLOR_TARGET_BG_START = 0;
    private static final int COLOR_TARGET_BG_END = 1;
    private static final int COLOR_TARGET_BADGE_NAME = 2;
    private static final int COLOR_TARGET_BADGE_TIME = 3;
    private static final int COLOR_TARGET_WAVE = 4;

    private float dp;
    private SharedPreferences prefs;
    private RearConfig appliedConfig;
    private RearConfig draftConfig;
    private final List<CharacterPack.Summary> characters = new ArrayList<>();
    private final List<CharacterPack.StoryBackground> storyBackgrounds = new ArrayList<>();
    private final VoicePlayer previewVoicePlayer = new VoicePlayer();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int currentPage = PAGE_HOME;
    private int homeScrollY;
    private int characterListScrollY;
    private boolean restoringHomeScroll;
    private int colorReturnPage = PAGE_HOME;
    private int colorTarget = COLOR_TARGET_BG_START;
    private int colorOriginalBeforeEdit = 0xFF000000;
    private final float[] editorHsv = new float[]{220f, 0.65f, 0.30f};
    private boolean badgeEditingTime = false;
    private int editSlot = 0; // 0 = Role 1, 1 = Role 2
    private String selectedBandFilter = "";
    private String selectedMemberKey = "";
    private boolean showingCostumes = false;
    private boolean updatingUi = false;
    private String lastCharactersJson = null;

    // Top bar
    private LinearLayout rootLayout;
    private TextView backBtn;
    private TextView topTitle;
    private TextView settingsButton;
    private LinearLayout pageSettings;
    private TextView setupGuideBanner;
    private final Runnable sendConfigUpdate = this::broadcastConfigUpdate;
    private ScrollView mainScroll;

    // Pages
    private LinearLayout pageHome;
    private LinearLayout pageCharacter;
    private LinearLayout pageFraming;
    private LinearLayout pageInteraction;
    private LinearLayout pagePower;
    private LinearLayout pagesHost;
    private LinearLayout pageBackground;
    private LinearLayout pageWave;
    private LinearLayout pageBadge;
    private LinearLayout pageColorEditor;
    private LinearLayout pageDuo;
    private LinearLayout pageVoice;
    private LinearLayout pageOnboarding;
    private LinearLayout pageAction;

    // Preview & Home summaries
    private LinearLayout previewSlot;
    private RealRearPreviewCard previewCard;
    private TextView homeStatusText;
    private TextView sumCharacter;
    private TextView sumDuo;
    private TextView sumFraming;
    private TextView sumBackground;
    private TextView sumWave;
    private TextView sumBadge;
    private TextView sumVoice;
    private TextView sumInteraction;
    private TextView sumAction;
    private TextView sumPower;
    private TextView valMotionAmplitude;
    private SeekBar seekMotionAmplitude;
    private boolean showAdvancedOptions = false;
    private final List<View> advancedHomeViews = new ArrayList<>();
    private HyperToggle toggleShowAdvanced;
    private final List<ColorSwatchView> swatchViews = new ArrayList<>();
    private CustomColorSwatchView customSwatchView;

    // Background page controls
    private TextView bgTabColor;
    private TextView bgTabGradient;
    private TextView bgTabStory;
    private TextView bgTabImage;
    private TextView bgTabVideo;
    private LinearLayout bgColorSection;
    private LinearLayout bgGradientSection;
    private LinearLayout bgStorySection;
    private LinearLayout bgStoryListContainer;
    private LinearLayout bgImageSection;
    private LinearLayout bgVideoSection;
    private LinearLayout bgBlurCard;
    private HyperToggle toggleWave;
    private View waveColorDot;
    private TextView waveColorHex;
    private TextView musicSourceStatus;

    // Duo & Voice & Slot selectors
    private HyperToggle toggleDuo;
    private TextView duoRole1Summary;
    private TextView duoRole2Summary;
    private TextView charSlotBanner;
    private HorizontalScrollView bandFilterScroll;
    private LinearLayout bandFilterRow;
    private TextView framingSlotBanner;
    private HyperToggle toggleVoiceEnabled;
    private TextView voiceModeRandomBtn;
    private TextView voiceModeFixedBtn;
    private LinearLayout voiceListContainer;
    private View bgSolidDot;
    private TextView bgSolidHex;
    private View bgGradStartDot;
    private TextView bgGradStartHex;
    private View bgGradEndDot;
    private TextView bgGradEndHex;
    private TextView gradAng90Btn;
    private TextView gradAng180Btn;
    private TextView gradAng135Btn;
    private TextView gradAng45Btn;
    private TextView bgImageInfoText;
    private HyperToggle toggleBgBlur;
    private LinearLayout bgBlurStrengthRow;
    private TextView blurLightBtn;
    private TextView blurMidBtn;
    private TextView blurStrongBtn;
    private TextView bgVideoInfoText;

    // Badge page controls
    private HyperToggle toggleBadgeName;
    private HyperToggle toggleBadgeTime;
    private TextView badgeTabNameBtn;
    private TextView badgeTabTimeBtn;
    private LinearLayout badgeNameEditorBox;
    private LinearLayout badgeTimeEditorBox;
    private View badgeNameColorDot;
    private TextView badgeNameColorHex;
    private TextView badgeTextValue;
    private TextView valBadgeNameScale;
    private TextView valBadgeNameX;
    private TextView valBadgeNameY;
    private SeekBar seekBadgeNameScale;
    private SeekBar seekBadgeNameX;
    private SeekBar seekBadgeNameY;
    private View badgeTimeColorDot;
    private TextView badgeTimeColorHex;
    private TextView valBadgeTimeScale;
    private TextView valBadgeTimeX;
    private TextView valBadgeTimeY;
    private SeekBar seekBadgeTimeScale;
    private SeekBar seekBadgeTimeX;
    private SeekBar seekBadgeTimeY;

    // Live HSV Color Editor controls
    private ColorPickerViews.SvPlaneView colorSvPlane;
    private ColorPickerViews.HueBarView colorHueBar;
    private View colorEditorSwatch;
    private TextView colorEditorHex;
    private final List<ColorSwatchView> editorSwatchViews = new ArrayList<>();

    // Character picker container
    private LinearLayout characterListContainer;
    private LinearLayout actionListContainer;

    // Framing controls
    private TextView valScale;
    private TextView valOffsetX;
    private TextView valOffsetY;
    private SeekBar seekScale;
    private SeekBar seekOffsetX;
    private SeekBar seekOffsetY;

    // Interaction controls
    private HyperToggle toggleTouchAction;
    private HyperToggle toggleEyeFollow;
    private HyperToggle toggleIdleAction;
    private LinearLayout rowIdleInterval;
    private TextView valIdleInterval;
    private SeekBar seekIdleInterval;
    private HyperToggle toggleChargingAction;
    private HyperToggle toggleHourlyAction;
    private HyperToggle toggleDisableLongPress;
    private HyperToggle toggleDisableModule;
    private SeekBar seekBgBright;
    private TextView valBgBright;
    private SeekBar seekAodBgBright;
    private TextView valAodBgBright;
    private SeekBar seekAodLyricBright;
    private TextView valAodLyricBright;
    private HyperToggle toggleDebugLog;

    // Power controls
    private HyperToggle toggleSmartPower;
    private HyperToggle toggleDimFreeze;
    private LinearLayout rowIdleFps;
    private TextView valActiveFps;
    private TextView valIdleFps;
    private TextView valAodFps;
    private SeekBar seekActiveFps;
    private SeekBar seekIdleFps;
    private SeekBar seekAodFps;

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            refreshLiveFromPrefs();
            long delay = 1500L;
            handler.postDelayed(this, delay);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            homeScrollY = savedInstanceState.getInt("homeScrollY");
        }
        dp = getResources().getDisplayMetrics().density;
        prefs = RearConfigProvider.prefs(this);
        appliedConfig = RearConfig.fromPrefs(prefs);
        draftConfig = appliedConfig;
        getWindow().setStatusBarColor(BG_PAGE);
        getWindow().setNavigationBarColor(BG_PAGE);
        openEditor();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("homeScrollY", currentPage == PAGE_HOME && !restoringHomeScroll
                ? mainScroll.getScrollY() : homeScrollY);
    }

    private void openEditor() {
        buildRootLayout();
        loadCharactersFromPrefs();
        switchToPage(PAGE_HOME, false);
        DisplayStateHub.applyConfig(draftConfig);
        syncUiFromConfig();
        refreshLiveFromPrefs();
        refreshEnvDiagnostics();
        MusicMonitorService.ensureBound(this);
        previewCard.setMirrorActive(true);
        handler.removeCallbacks(pollRunnable);
        handler.postDelayed(pollRunnable, 400L);
        long installTime = currentInstallTime();
        boolean promptedThisInstall = prefs.getLong(PREF_LAST_INSTALL_PROMPT, 0L) == installTime;
        if (installTime > 0L && !promptedThisInstall) {
            switchToPage(PAGE_ONBOARDING, false);
        } else {
            handler.postDelayed(this::maybeShowFirstRunImportGuide, 600L);
        }
    }

    private long currentInstallTime() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    /** Dismisses the first-launch guide and marks it handled for this install. */
    private void dismissOnboarding() {
        prefs.edit()
                .putBoolean(PREF_FIRST_LAUNCH_HOST_DETAILS, true)
                .putLong(PREF_LAST_INSTALL_PROMPT, currentInstallTime())
                .apply();
        if (currentPage == PAGE_ONBOARDING) {
            switchToPage(PAGE_HOME, true);
        }
        handler.postDelayed(this::maybeShowFirstRunImportGuide, 350L);
    }

    private boolean firstRunGuideShown = false;

    /** Shows an import guide when no character pack is installed yet (first install / data cleared). */
    private void maybeShowFirstRunImportGuide() {
        if (firstRunGuideShown || isFinishing() || isDestroyed()) return;
        if (!CharacterPack.listAvailable(this).isEmpty()) return;
        firstRunGuideShown = true;
        new android.app.AlertDialog.Builder(this)
                .setTitle("欢迎使用 RearNative")
                .setMessage("尚未检测到角色资源包。\n\n"
                        + "1. 准备资源包 ZIP（如 StarRear-AssetPack-Full.zip，或单个角色 ZIP）\n"
                        + "2. 点击下方「选择资源包」并选中该 ZIP\n"
                        + "3. 导入完成后会自动通过 Root 同步到背屏宿主\n\n"
                        + "存放位置：\n"
                        + "· 本应用：files/rear-native/{characters,voices,backgrounds}\n"
                        + "· 背屏宿主：/data/user/0/com.xiaomi.subscreencenter/files/rear-native/\n\n"
                        + "之后也可在「角色」页随时导入更多资源包。")
                .setPositiveButton("选择资源包", (d, w) -> launchMediaPicker("application/zip", REQ_PICK_CHAR_ZIP))
                .setNegativeButton("稍后", null)
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        previewCard.setMirrorActive(true);
        appliedConfig = RearConfig.fromPrefs(prefs);
        draftConfig = appliedConfig;
        DisplayStateHub.setMamlPaused(false);
        DisplayStateHub.applyConfig(draftConfig);
        syncUiFromConfig();
        refreshLiveFromPrefs();
        refreshEnvDiagnostics();
        MusicMonitorService.ensureBound(this);
        handler.removeCallbacks(pollRunnable);
        if (handler.hasCallbacks(sendConfigUpdate)) {
            handler.removeCallbacks(sendConfigUpdate);
            broadcastConfigUpdate();
        }
        handler.postDelayed(pollRunnable, 400L);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(pollRunnable);
        if (handler.hasCallbacks(sendConfigUpdate)) {
            handler.removeCallbacks(sendConfigUpdate);
            broadcastConfigUpdate();
        }
        if (previewCard != null) previewCard.setMirrorActive(false);
        DisplayStateHub.setMamlPaused(true);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        previewVoicePlayer.stop();
        if (previewCard != null) {
            previewCard.release();
        }
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (currentPage == PAGE_ONBOARDING) {
            dismissOnboarding();
        } else if (currentPage == PAGE_COLOR_EDITOR) {
            switchToPage(colorReturnPage, true);
        } else if (currentPage == PAGE_CHARACTER && showingCostumes) {
            showingCostumes = false;
            selectedMemberKey = null;
            topTitle.setText("角色与服装");
            rebuildCharacterPickerList();
            final int restoreY = characterListScrollY;
            mainScroll.getViewTreeObserver().addOnPreDrawListener(
                    new android.view.ViewTreeObserver.OnPreDrawListener() {
                        @Override
                        public boolean onPreDraw() {
                            mainScroll.getViewTreeObserver().removeOnPreDrawListener(this);
                            if (currentPage == PAGE_CHARACTER && !showingCostumes) {
                                mainScroll.scrollTo(0, restoreY);
                            }
                            return true;
                        }
                    });
        } else if (currentPage != PAGE_HOME) {
            switchToPage(PAGE_HOME, true);
        } else {
            super.onBackPressed();
        }
    }

    private void buildRootLayout() {
        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(BG_PAGE);
        rootLayout.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int top = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()).top;
                int bottom = insets.getInsets(WindowInsets.Type.systemBars()).bottom;
                v.setPadding(0, top, 0, bottom);
                return insets;
            }
        });

        // Top Navigation Bar (56dp)
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(16), dp(8), dp(16), dp(8));
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56));
        topBar.setLayoutParams(tbLp);

        backBtn = new TextView(this);
        backBtn.setText("‹");
        backBtn.setContentDescription("返回");
        backBtn.setTextColor(COLOR_TEXT);
        backBtn.setTextSize(28f);
        backBtn.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        backBtn.setPadding(dp(4), 0, dp(16), dp(2));
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                onBackPressed();
            }
        });
        topBar.addView(backBtn, new LinearLayout.LayoutParams(dp(64), LinearLayout.LayoutParams.MATCH_PARENT));

        topTitle = new TextView(this);
        topTitle.setTextColor(COLOR_TEXT);
        topTitle.setTextSize(18f);
        topTitle.setTypeface(Typeface.DEFAULT_BOLD);
        topTitle.setGravity(Gravity.CENTER);
        topBar.addView(topTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        settingsButton = new TextView(this);
        settingsButton.setText("设置");
        settingsButton.setContentDescription("打开设置");
        settingsButton.setTextColor(COLOR_TEXT);
        settingsButton.setTextSize(14f);
        settingsButton.setGravity(Gravity.CENTER);
        settingsButton.setOnClickListener(v -> switchToPage(PAGE_SETTINGS));
        topBar.addView(settingsButton, new LinearLayout.LayoutParams(dp(64), dp(48)));

        rootLayout.addView(topBar);

        // The pinned preview masks the list except outside its lower rounded border.
        previewSlot = new PreviewFrame(this);
        previewSlot.setOrientation(LinearLayout.VERTICAL);
        previewSlot.setPadding(dp(16), dp(4), dp(16), dp(8));
        previewCard = new RealRearPreviewCard(this, new RealRearPreviewCard.FramingGestureListener() {
            @Override
            public void onFramingChanged(float scaleMul, float ox, float oy) {
                if (editSlot == 1 && draftConfig.duoEnabled) {
                    draftConfig = draftConfig.toBuilder()
                            .secondScale(scaleMul)
                            .secondOffsetX(ox)
                            .secondOffsetY(oy)
                            .build();
                } else {
                    draftConfig = draftConfig.toBuilder()
                            .scaleMultiplier(scaleMul)
                            .offsetXDelta(ox)
                            .offsetYDelta(oy)
                            .build();
                }
                updatingUi = true;
                try {
                    applyChangedConfig();
                    syncFramingControls();
                } finally {
                    updatingUi = false;
                }
            }

            @Override
            public void onFramingReset() {
                previewCard.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                resetFramingToDefault();
            }
        });
        previewSlot.addView(previewCard, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        mainScroll = new ScrollView(this);
        mainScroll.setFillViewport(true);
        mainScroll.setClipToPadding(false);
        previewSlot.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop,
                oldRight, oldBottom) -> updatePreviewScrollInset());
        pagesHost = new LinearLayout(this);
        pagesHost.setOrientation(LinearLayout.VERTICAL);
        pagesHost.setPadding(dp(16), dp(4), dp(16), dp(28));
        mainScroll.addView(pagesHost);
        FrameLayout content = new FrameLayout(this);
        content.addView(mainScroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        content.addView(previewSlot, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        rootLayout.addView(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        pageHome = buildHomePage();
        pageCharacter = buildCharacterPage();
        pageDuo = buildDuoPage();
        pageFraming = buildFramingPage();
        pageBackground = buildBackgroundPage();
        pageWave = buildWavePage();
        pageBadge = buildBadgePage();
        pageColorEditor = buildColorEditorPage();
        pageVoice = buildVoicePage();
        pageInteraction = buildInteractionPage();
        pagePower = buildPowerPage();
        pageOnboarding = buildOnboardingPage();
        pageAction = buildActionPage();

        pagesHost.addView(pageHome);
        pagesHost.addView(pageCharacter);
        pagesHost.addView(pageDuo);
        pagesHost.addView(pageFraming);
        pagesHost.addView(pageBackground);
        pagesHost.addView(pageWave);
        pagesHost.addView(pageBadge);
        pagesHost.addView(pageColorEditor);
        pagesHost.addView(pageVoice);
        pagesHost.addView(pageInteraction);
        pagesHost.addView(pagePower);
        pagesHost.addView(pageOnboarding);
        pagesHost.addView(pageAction);

        setContentView(rootLayout);
    }

    private LinearLayout buildOnboardingPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        TextView heroTitle = new TextView(this);
        heroTitle.setText("欢迎使用 StarRear");
        heroTitle.setTextColor(COLOR_TEXT);
        heroTitle.setTextSize(22f);
        heroTitle.setTypeface(Typeface.DEFAULT_BOLD);
        heroTitle.setPadding(dp(6), dp(10), dp(6), dp(6));
        page.addView(heroTitle);

        TextView heroDesc = new TextView(this);
        heroDesc.setText("完成下面的步骤后，角色会替换背屏原版壁纸，并接管长按与互动。");
        heroDesc.setTextColor(COLOR_SUB);
        heroDesc.setTextSize(13f);
        heroDesc.setLineSpacing(dp(3), 1f);
        heroDesc.setPadding(dp(6), 0, dp(6), dp(6));
        page.addView(heroDesc);

        page.addView(sectionTitle("首次使用步骤"));
        LinearLayout stepsCard = createCard();
        addGuideStep(stepsCard, "1", "启用 LSPosed 模块并授权作用域",
                "在 LSPosed 中启用 StarRear，并勾选「背屏中心」(com.xiaomi.subscreencenter)");
        addDivider(stepsCard);
        addGuideStep(stepsCard, "2", "重启背屏宿主",
                "打开背屏应用详情页，点击「结束运行」；也可稍后在「设置」中操作");
        addDivider(stepsCard);
        addGuideStep(stepsCard, "3", "点亮背屏",
                "重新点亮背屏后即可看到角色替换原版壁纸");
        page.addView(stepsCard, cardLp());

        page.addView(sectionTitle("快捷入口（可选）"));
        TextView openDetailsBtn = makeActionBtn("打开背屏应用详情页", BG_CARD_ALT);
        openDetailsBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            openHostAppDetails();
        });
        page.addView(openDetailsBtn, cardLp());

        TextView startBtn = makeActionBtn("进入 StarRear", COLOR_ACCENT);
        startBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            dismissOnboarding();
        });
        page.addView(startBtn, cardLp());

        page.addView(makeHint("「打开背屏应用详情页」只是快捷按钮，不会自动跳转。你也可以直接进入 StarRear，稍后在「设置 → 环境与宿主管理」中重启宿主。"));
        return page;
    }

    private void addGuideStep(LinearLayout parent, String number, String title, String desc) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(18), dp(14), dp(18), dp(14));

        TextView badge = new TextView(this);
        badge.setText(number);
        badge.setTextColor(COLOR_TEXT);
        badge.setTextSize(13f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(pillDrawable(COLOR_ACCENT, dp(15)));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(28), dp(28));
        blp.rightMargin = dp(12);
        row.addView(badge, blp);

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(COLOR_TEXT);
        t.setTextSize(15f);
        copy.addView(t);
        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextColor(COLOR_SUB);
        d.setTextSize(12f);
        d.setLineSpacing(dp(2), 1f);
        d.setPadding(0, dp(3), 0, 0);
        copy.addView(d);
        row.addView(copy, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        parent.addView(row);
    }

    private LinearLayout buildHomePage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        homeStatusText = new TextView(this);
        homeStatusText.setTextColor(COLOR_SUB);
        homeStatusText.setTextSize(12f);
        homeStatusText.setGravity(Gravity.CENTER);
        homeStatusText.setPadding(dp(8), 0, dp(8), dp(12));
        page.addView(homeStatusText);

        setupGuideBanner = makeActionBtn("", COLOR_ACCENT);
        setupGuideBanner.setVisibility(View.GONE);
        page.addView(setupGuideBanner, cardLp());

        showAdvancedOptions = prefs.getBoolean(PREF_SHOW_ADVANCED, true);
        advancedHomeViews.clear();

        page.addView(sectionTitle("角色与画面"));
        LinearLayout cardRole = createCard();
        sumCharacter = new TextView(this);
        addNavRow(cardRole, "角色与服装", "按乐队与成员切换背屏 Live2D 造型", sumCharacter, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchToPage(PAGE_CHARACTER);
            }
        });
        addDivider(cardRole);
        sumFraming = new TextView(this);
        addNavRow(cardRole, "构图与位置", "调整人物大小与上下左右偏移", sumFraming, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchToPage(PAGE_FRAMING);
            }
        });
        addDivider(cardRole);
        advancedHomeViews.add(cardRole.getChildAt(cardRole.getChildCount() - 1));
        sumDuo = new TextView(this);
        addNavRow(cardRole, "双角色同屏", "同时显示两位角色并独立调整构图", sumDuo, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchToPage(PAGE_DUO);
            }
        });
        advancedHomeViews.add(cardRole.getChildAt(cardRole.getChildCount() - 1));
        addDivider(cardRole);
        advancedHomeViews.add(cardRole.getChildAt(cardRole.getChildCount() - 1));
        sumBadge = new TextView(this);
        addNavRow(cardRole, "名字 / 时间框", "在背屏显示角色名与实时时钟", sumBadge, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchToPage(PAGE_BADGE);
            }
        });
        advancedHomeViews.add(cardRole.getChildAt(cardRole.getChildCount() - 1));
        page.addView(cardRole, cardLp());

        page.addView(sectionTitle("背景与音乐"));
        LinearLayout cardScene = createCard();
        sumBackground = new TextView(this);
        addNavRow(cardScene, "背景设置", "纯色、渐变、故事背景与图片视频", sumBackground, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchToPage(PAGE_BACKGROUND);
            }
        });
        addDivider(cardScene);
        sumWave = new TextView(this);
        addNavRow(cardScene, "音乐壁纸与律动", "模糊封面、同步歌词、频谱与节奏摇摆", sumWave, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchToPage(PAGE_WAVE);
            }
        });
        page.addView(cardScene, cardLp());

        // Quick Solid Color Swatches + Live Rainbow Color Picker shortcut
        LinearLayout cardColor = createCard();
        cardColor.setPadding(dp(18), dp(14), dp(18), dp(16));

        LinearLayout bgHead = new LinearLayout(this);
        bgHead.setOrientation(LinearLayout.HORIZONTAL);
        bgHead.setGravity(Gravity.CENTER_VERTICAL);
        bgHead.setPadding(0, 0, 0, dp(12));

        TextView colorTitle = new TextView(this);
        colorTitle.setText("快捷背景颜色");
        colorTitle.setTextColor(COLOR_TEXT);
        colorTitle.setTextSize(15f);
        bgHead.addView(colorTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView moreBgBtn = new TextView(this);
        moreBgBtn.setText("渐变 / 媒体 ›");
        moreBgBtn.setTextColor(COLOR_ACCENT);
        moreBgBtn.setTextSize(13f);
        moreBgBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                switchToPage(PAGE_BACKGROUND);
            }
        });
        bgHead.addView(moreBgBtn);
        cardColor.addView(bgHead);

        swatchViews.clear();
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = dp(10);

        for (int i = 0; i < BG_PRESETS.length; i++) {
            final int col = BG_PRESETS[i];
            ColorSwatchView sv = new ColorSwatchView(this, col);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            sv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    draftConfig = draftConfig.withBg(RearConfig.BG_TYPE_COLOR, col, draftConfig.bgMediaVersion);
                    syncUiFromConfig();
                }
            });
            swatchViews.add(sv);
            (i < 6 ? row1 : row2).addView(sv, slp);
        }
        customSwatchView = new CustomColorSwatchView(this);
        customSwatchView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (!RearConfig.BG_TYPE_COLOR.equals(draftConfig.bgType)
                        && !RearConfig.BG_TYPE_GRADIENT.equals(draftConfig.bgType)) {
                    draftConfig = draftConfig.toBuilder().bgType(RearConfig.BG_TYPE_COLOR).build();
                    syncUiFromConfig();
                }
                openColorEditor(COLOR_TARGET_BG_START, PAGE_HOME);
            }
        });
        row2.addView(customSwatchView, new LinearLayout.LayoutParams(0, dp(42), 1f));
        cardColor.addView(row1);
        cardColor.addView(row2, r2Lp);

        page.addView(cardColor, cardLp());

        page.addView(sectionTitle("互动与语音"));
        LinearLayout cardInteract = createCard();
        sumInteraction = new TextView(this);
        addNavRow(cardInteract, "互动与彩蛋", "点击动作、视线跟随、充电与整点彩蛋", sumInteraction, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchToPage(PAGE_INTERACTION);
            }
        });
        addDivider(cardInteract);
        sumVoice = new TextView(this);
        addNavRow(cardInteract, "语音自定义", "点击原声开关、随机/固定语音与试听", sumVoice, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchToPage(PAGE_VOICE);
            }
        });
        page.addView(cardInteract, cardLp());

        page.addView(sectionTitle("系统与高级"));
        LinearLayout cardSystem = createCard();
        addNavRow(cardSystem, "环境与宿主管理", "模块开关、权限体检、重载宿主与恢复默认", new TextView(this), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchToPage(PAGE_SETTINGS);
            }
        });
        addDivider(cardSystem);
        advancedHomeViews.add(cardSystem.getChildAt(cardSystem.getChildCount() - 1));
        sumPower = new TextView(this);
        addNavRow(cardSystem, "帧率与省电", "亮屏静止降频与 AOD 低功耗控制", sumPower, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchToPage(PAGE_POWER);
            }
        });
        advancedHomeViews.add(cardSystem.getChildAt(cardSystem.getChildCount() - 1));
        addDivider(cardSystem);
        advancedHomeViews.add(cardSystem.getChildAt(cardSystem.getChildCount() - 1));
        valMotionAmplitude = new TextView(this);
        seekMotionAmplitude = addStepSliderRow(cardSystem, "动作幅度", valMotionAmplitude,
                RearConfig.MAX_MOTION_AMPLITUDE_PERCENT - RearConfig.MIN_MOTION_AMPLITUDE_PERCENT, 1);
        seekMotionAmplitude.setContentDescription("角色动作幅度");
        advancedHomeViews.add(cardSystem.getChildAt(cardSystem.getChildCount() - 1));
        addDivider(cardSystem);
        toggleShowAdvanced = addSwitchRow(cardSystem, "显示高级选项", "展开动作幅度、双角色同屏、名字/时间框与帧率省电",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        showAdvancedOptions = checked;
                        prefs.edit().putBoolean(PREF_SHOW_ADVANCED, checked).apply();
                        applyAdvancedOptionsVisibility();
                    }
                });
        toggleShowAdvanced.setChecked(showAdvancedOptions);
        page.addView(cardSystem, cardLp());
        applyAdvancedOptionsVisibility();

        return page;
    }

    private void applyAdvancedOptionsVisibility() {
        int vis = showAdvancedOptions ? View.VISIBLE : View.GONE;
        for (View v : advancedHomeViews) {
            if (v != null) v.setVisibility(vis);
        }
    }

    private TextView sectionTitle(String title) {
        TextView heading = new TextView(this);
        heading.setText(title);
        heading.setTextSize(13f);
        heading.setTextColor(COLOR_SUB);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setLetterSpacing(0.04f);
        heading.setPadding(dp(6), dp(14), dp(6), dp(8));
        heading.setAccessibilityHeading(true);
        return heading;
    }

    private LinearLayout buildSettingsPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        page.addView(sectionTitle("模块控制"));
        LinearLayout rootActionsCard = createCard();
        toggleDisableModule = addSwitchRow(rootActionsCard,
                "关闭模块（恢复原版壁纸）",
                "打开后恢复系统原版壁纸与长按行为，关闭后 StarRear 重新接管背屏",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = draftConfig.toBuilder().disableModule(checked).build();
                        syncUiFromConfig();
                    }
                });
        updatingUi = true;
        try {
            toggleDisableModule.setChecked(draftConfig.disableModule);
        } finally {
            updatingUi = false;
        }
        addDivider(rootActionsCard);
        addNavRow(rootActionsCard, "一键重载背屏宿主", "重启背屏宿主，更新模块后生效", new TextView(this),
                v -> reloadSubscreenHostAsync());
        page.addView(rootActionsCard, cardLp());

        page.addView(sectionTitle("环境体检"));
        LinearLayout envCard = createCard();
        envLspText = new TextView(this);
        addNavRow(envCard, "LSPosed 模块状态", "需启用模块并勾选「背屏中心」作用域", envLspText,
                v -> showLsposedGuideDialog());
        addDivider(envCard);
        envNotifText = new TextView(this);
        addNavRow(envCard, "通知使用权", "用于识别音乐播放状态、同步歌词", envNotifText, v -> {
            try {
                startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
            } catch (Throwable ignored) {}
        });
        addDivider(envCard);
        envBatteryText = new TextView(this);
        addNavRow(envCard, "电池优化白名单", "防止后台休眠导致歌词重连变慢", envBatteryText, v -> {
            try {
                Intent intent = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Throwable t) {
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                } catch (Throwable ignored) {}
            }
        });
        addDivider(envCard);
        envPackCountText = new TextView(this);
        addNavRow(envCard, "本地角色包", "可在角色页导入 .zip 扩展角色", envPackCountText, v -> switchToPage(PAGE_CHARACTER));
        page.addView(envCard, cardLp());

        page.addView(sectionTitle("快捷操作"));
        LinearLayout actionCard = createCard();
        addNavRow(actionCard, "重启背屏服务（强行停止）", "打开背屏应用详情页，点击「结束运行」", new TextView(this),
                v -> openHostAppDetails());
        addDivider(actionCard);
        addNavRow(actionCard, "刷新背屏资源", "通知背屏按需加载已导入的角色、语音和背景", new TextView(this),
                v -> notifyHostReloadAssets());
        page.addView(actionCard, cardLp());

        page.addView(sectionTitle("诊断信息"));
        LinearLayout diagCard = createCard();
        envHostModuleText = new TextView(this);
        addNavRow(diagCard, "宿主模块加载状态", "检测宿主是否仍在运行旧版模块", envHostModuleText,
                v -> openHostAppDetails());
        addDivider(diagCard);
        addNavRow(diagCard, "查看详细诊断信息", "设备/系统/宿主 hook/挂载/渲染状态，可复制反馈", new TextView(this),
                v -> showDiagnosticsDialog());
        addDivider(diagCard);
        addNavRow(diagCard, "复制诊断信息", "复制完整诊断文本，发给作者排查", new TextView(this),
                v -> copyDiagnosticsToClipboard());
        addDivider(diagCard);
        addNavRow(diagCard, "分享诊断信息", "直接通过系统分享发送诊断文本", new TextView(this),
                v -> shareDiagnosticsText());
        page.addView(diagCard, cardLp());

        TextView resetBtn = new TextView(this);
        resetBtn.setText("恢复默认设置");
        resetBtn.setTextColor(COLOR_SUB);
        resetBtn.setTextSize(14f);
        resetBtn.setGravity(Gravity.CENTER);
        resetBtn.setBackground(pillDrawable(BG_CARD, dp(20)));
        resetBtn.setPadding(dp(16), dp(14), dp(16), dp(14));
        resetBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                new AlertDialog.Builder(SettingsActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("恢复默认设置")
                        .setMessage("将角色选择、构图、背景、语音、互动和帧率恢复为默认设置？已导入的资源会保留。")
                        .setPositiveButton("恢复", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                draftConfig = RearConfig.DEFAULTS;
                                syncUiFromConfig();
                            }
                        })
                        .setNegativeButton("取消", null)
                        .show();
            }
        });
        LinearLayout.LayoutParams rlp = cardLp();
        rlp.topMargin = dp(4);
        page.addView(resetBtn, rlp);

        return page;
    }

    private boolean openHostAppDetails() {
        try {
            Intent intent = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + RearConfigProvider.HOST));
            startActivity(intent);
            return true;
        } catch (Throwable t) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_SETTINGS));
                return true;
            } catch (Throwable ignored) {
                Toast.makeText(this, "无法打开背屏应用设置页", Toast.LENGTH_SHORT).show();
                return false;
            }
        }
    }

    private String buildDiagnosticsText() {
        SharedPreferences p = RearConfigProvider.prefs(this);
        long statusTime = p.getLong(RearConfigProvider.PREF_STATUS_TIME, 0L);
        long diagTime = p.getLong(RearConfigProvider.PREF_DIAG_TIME, 0L);
        String status = p.getString(RearConfigProvider.PREF_STATUS, "");
        String diag = p.getString(RearConfigProvider.PREF_DIAG, "");
        StringBuilder sb = new StringBuilder();
        String version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable ignored) {}
        sb.append("StarRear ").append(version).append('\n');
        sb.append("device=").append(android.os.Build.MANUFACTURER).append(' ')
                .append(android.os.Build.MODEL).append(" (").append(android.os.Build.DEVICE).append(")\n");
        sb.append("android=").append(android.os.Build.VERSION.RELEASE)
                .append(" sdk=").append(android.os.Build.VERSION.SDK_INT).append('\n');
        String miName = HostDiagnostics.getProp("ro.mi.os.version.name");
        String miCode = HostDiagnostics.getProp("ro.mi.os.version.code");
        if (miName != null || miCode != null) {
            sb.append("hyperos=").append(miName).append(" code=").append(miCode).append('\n');
        }
        sb.append("incremental=").append(android.os.Build.VERSION.INCREMENTAL).append('\n');
        sb.append("hostPkg=").append(RearConfigProvider.HOST).append('\n');
        String hostVer = "";
        try {
            hostVer = getPackageManager().getPackageInfo(RearConfigProvider.HOST, 0).versionName;
        } catch (Throwable ignored) {}
        sb.append("hostVersion=").append(hostVer).append('\n');
        sb.append("statusTime=").append(formatAge(statusTime)).append('\n');
        sb.append("hostStatus=").append(status == null || status.isEmpty() ? "(none)" : status).append('\n');
        sb.append("diagTime=").append(formatAge(diagTime)).append('\n');
        if (diag != null && !diag.isEmpty()
                && !diag.contains("moduleBuild=" + HostDiagnostics.MODULE_BUILD)) {
            sb.append("warning=STALE_HOST_PROCESS: 背屏宿主仍在运行旧版模块，")
                    .append("请在背屏应用详情页点「结束运行」后重新点亮背屏再复制\n");
        }
        sb.append(diag == null || diag.isEmpty()
                ? "(no host diagnostics yet: enable LSPosed scope com.xiaomi.subscreencenter, then force-stop host)"
                : diag).append('\n');
        return sb.toString();
    }

    private String formatAge(long ts) {
        if (ts <= 0L) return "never";
        long diff = Math.max(0L, System.currentTimeMillis() - ts);
        if (diff < 60_000L) return (diff / 1000L) + "s ago";
        if (diff < 3_600_000L) return (diff / 60_000L) + "m ago";
        return (diff / 3_600_000L) + "h ago";
    }

    private void showDiagnosticsDialog() {
        final Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] active = new boolean[]{true};
        final TextView statusView = new TextView(this);
        statusView.setTextSize(11f);
        statusView.setTextColor(COLOR_ACCENT);
        statusView.setPadding(dp(16), dp(10), dp(16), dp(2));
        final TextView tv = new TextView(this);
        final String[] lastText = new String[]{buildDiagnosticsText()};
        tv.setText(lastText[0]);
        tv.setTextSize(11.5f);
        tv.setTextColor(COLOR_TEXT);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(16), dp(8), dp(16), dp(12));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.addView(statusView);
        content.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(380)));
        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                if (!active[0]) return;
                String next = buildDiagnosticsText();
                if (!next.equals(lastText[0])) {
                    lastText[0] = next;
                    tv.setText(next);
                }
                long diagTime = RearConfigProvider.prefs(SettingsActivity.this)
                        .getLong(RearConfigProvider.PREF_DIAG_TIME, 0L);
                statusView.setText("自动刷新中 · 最近上报 " + formatAge(diagTime));
                handler.postDelayed(this, 1000L);
            }
        };
        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("诊断信息")
                .setView(content)
                .setPositiveButton("复制", (d, w) -> copyDiagnosticsToClipboard())
                .setNeutralButton("分享", (d, w) -> shareDiagnosticsText())
                .setNegativeButton("关闭", null)
                .show();
        dialog.setOnDismissListener(d -> {
            active[0] = false;
            handler.removeCallbacks(refresh);
        });
        handler.post(refresh);
    }

    private void shareDiagnosticsText() {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, "StarRear 诊断信息");
            send.putExtra(Intent.EXTRA_TEXT, buildDiagnosticsText());
            startActivity(Intent.createChooser(send, "分享诊断信息"));
        } catch (Throwable t) {
            Toast.makeText(this, "分享失败，请使用复制", Toast.LENGTH_SHORT).show();
        }
    }

    private void copyDiagnosticsToClipboard() {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText(
                        "StarRear diagnostics", buildDiagnosticsText()));
            }
            Toast.makeText(this, "诊断信息已复制", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(this, "复制失败", Toast.LENGTH_SHORT).show();
        }
    }

    private void showLsposedGuideDialog() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("LSPosed 启用与生效引导")
                .setMessage("1. 打开 LSPosed 管理器（可在拨号盘输入 *#*#5776733#*#* 或从通知栏进入）\n"
                        + "2. 在「模块」中启用 RearNative\n"
                        + "3. 勾选作用域：背屏中心 (" + RearConfigProvider.HOST + ")\n"
                        + "4. 点击下方「打开背屏应用信息」，点「强行停止」重启背屏，再点亮一次背屏即可生效。")
                .setPositiveButton("打开背屏应用信息", (d, w) -> openHostAppDetails())
                .setNeutralButton("尝试打开 LSPosed", (d, w) -> {
                    try {
                        Intent launch = getPackageManager().getLaunchIntentForPackage("org.lsposed.manager");
                        if (launch != null) {
                            startActivity(launch);
                            return;
                        }
                        Intent dial = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode("*#*#5776733#*#*")));
                        startActivity(dial);
                    } catch (Throwable ignored) {
                        Toast.makeText(this, "请从通知栏或拨号盘 *#*#5776733#*#* 打开 LSPosed", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void refreshEnvDiagnostics() {
        if (envLspText != null) {
            long lastStatusMs = RearConfigProvider.prefs(this).getLong(RearConfigProvider.PREF_STATUS_TIME, 0L);
            boolean active = lastStatusMs > 0L && (System.currentTimeMillis() - lastStatusMs) < 30L * 60L * 1000L;
            envLspText.setText(active ? "已激活" : "未检测到");
            envLspText.setTextColor(active ? COLOR_ACCENT : COLOR_DANGER);
        }
        if (envNotifText != null) {
            boolean notifOk = false;
            try {
                String flat = android.provider.Settings.Secure.getString(
                        getContentResolver(), "enabled_notification_listeners");
                notifOk = flat != null && flat.contains(getPackageName());
            } catch (Throwable ignored) {}
            envNotifText.setText(notifOk ? "已开启" : "未开启");
            envNotifText.setTextColor(notifOk ? COLOR_ACCENT : COLOR_DANGER);
        }
        if (envBatteryText != null) {
            boolean ignoring = false;
            try {
                android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
                ignoring = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
            } catch (Throwable ignored) {}
            envBatteryText.setText(ignoring ? "已放行" : "受限");
            envBatteryText.setTextColor(ignoring ? COLOR_ACCENT : COLOR_SUB);
        }
        if (envPackCountText != null) {
            envPackCountText.setText(characters.size() + " 套");
        }
        if (envHostModuleText != null) {
            String diag = RearConfigProvider.prefs(this).getString(RearConfigProvider.PREF_DIAG, "");
            boolean hasDiag = diag != null && !diag.isEmpty();
            boolean stale = hasDiag
                    && !diag.contains("moduleBuild=" + HostDiagnostics.MODULE_BUILD);
            envHostModuleText.setText(!hasDiag ? "未收到" : (stale ? "旧模块运行中" : "最新"));
            envHostModuleText.setTextColor(!hasDiag ? COLOR_SUB : (stale ? COLOR_DANGER : COLOR_ACCENT));
        }
        refreshSetupGuideBanner();
    }

    private void refreshSetupGuideBanner() {
        if (setupGuideBanner == null) return;
        boolean hasRealPack = !CharacterPack.listAvailable(this).isEmpty() || characters.size() > 1;
        if (!hasRealPack) {
            setupGuideBanner.setText("① 尚未导入资源包 — 点击导入 .zip 角色/资源包");
            setupGuideBanner.setVisibility(View.VISIBLE);
            setupGuideBanner.setOnClickListener(v -> launchMediaPicker("application/zip", REQ_PICK_CHAR_ZIP));
            return;
        }
        boolean notifOk = false;
        try {
            String flat = android.provider.Settings.Secure.getString(
                    getContentResolver(), "enabled_notification_listeners");
            notifOk = flat != null && flat.contains(getPackageName());
        } catch (Throwable ignored) {}
        if (!notifOk) {
            setupGuideBanner.setText("② 未开启通知使用权 — 点击开启以同步音乐与歌词");
            setupGuideBanner.setVisibility(View.VISIBLE);
            setupGuideBanner.setOnClickListener(v -> {
                try {
                    startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                } catch (Throwable ignored) {}
            });
            return;
        }
        setupGuideBanner.setVisibility(View.GONE);
    }

    private void reloadSubscreenHostAsync() {
        Toast.makeText(this, "正在通过 Root 重载背屏宿主...", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                try {
                    Process p = Runtime.getRuntime().exec(new String[]{
                            "su", "-c", "am force-stop com.xiaomi.subscreencenter"});
                    ok = (p.waitFor() == 0);
                } catch (Throwable ignored) {}
                final boolean success = ok;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(SettingsActivity.this,
                                success ? "已重载背屏宿主，亮屏后将自动恢复" : "Root 重载失败，请检查 Root 授权",
                                Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }, "RearReloadHost").start();
    }

    private LinearLayout buildCharacterPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        charSlotBanner = makeActionBtn("当前编辑：角色 1（点击切换角色 2）", BG_CARD);
        charSlotBanner.setVisibility(View.GONE);
        charSlotBanner.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                editSlot = (editSlot == 0) ? 1 : 0;
                syncUiFromConfig();
                rebuildCharacterPickerList();
            }
        });
        page.addView(charSlotBanner, cardLp());

        bandFilterScroll = new HorizontalScrollView(this);
        bandFilterScroll.setContentDescription("按乐队筛选");
        bandFilterRow = new LinearLayout(this);
        bandFilterRow.setOrientation(LinearLayout.HORIZONTAL);
        bandFilterRow.setPadding(0, 0, 0, dp(4));
        bandFilterScroll.addView(bandFilterRow, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        page.addView(bandFilterScroll, cardLp());

        characterListContainer = createCard();
        page.addView(characterListContainer, cardLp());

        TextView importZipBtn = makeActionBtn("导入角色 / 资源包 (.zip)", BG_CARD);
        importZipBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                launchMediaPicker("application/zip", REQ_PICK_CHAR_ZIP);
            }
        });
        page.addView(importZipBtn, cardLp());

        return page;
    }

    private LinearLayout buildDuoPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        LinearLayout card1 = createCard();
        toggleDuo = addSwitchRow(card1, "双角色同屏", "同时渲染两位 Live2D 角色，分别支持点击互动与原声",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        if (!checked) editSlot = 0;
                        draftConfig = draftConfig.toBuilder().duoEnabled(checked).build();
                        syncUiFromConfig();
                    }
                });
        addDivider(card1);
        duoRole1Summary = new TextView(this);
        addNavRow(card1, "选择角色 1", "主位角色与服装", duoRole1Summary, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editSlot = 0;
                switchToPage(PAGE_CHARACTER);
            }
        });
        addDivider(card1);
        duoRole2Summary = new TextView(this);
        addNavRow(card1, "选择角色 2", "副位角色与服装", duoRole2Summary, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editSlot = 1;
                switchToPage(PAGE_CHARACTER);
            }
        });
        addDivider(card1);
        addNavRow(card1, "调整双角色位置", "在构图页分别微调角色 1 / 角色 2 位置与大小", new TextView(this), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchToPage(PAGE_FRAMING);
            }
        });
        page.addView(card1, cardLp());

        page.addView(makeHint("关闭双角色时第二角色模型将完全释放，保持单角色极致低功耗。"));
        return page;
    }

    private LinearLayout buildVoicePage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        page.addView(sectionTitle("播放设置"));
        LinearLayout card1 = createCard();
        toggleVoiceEnabled = addSwitchRow(card1, "点击与彩蛋语音", "轻点角色或插线充电时播放角色原声（AOD 自动静音）",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = draftConfig.toBuilder().voiceEnabled(checked).build();
                        syncUiFromConfig();
                    }
                });
        addDivider(card1);
        LinearLayout modeBox = new LinearLayout(this);
        modeBox.setOrientation(LinearLayout.VERTICAL);
        modeBox.setPadding(dp(18), dp(14), dp(18), dp(14));
        TextView mTitle = new TextView(this);
        mTitle.setText("播放方式");
        mTitle.setTextColor(COLOR_TEXT);
        mTitle.setTextSize(15f);
        mTitle.setPadding(0, 0, 0, dp(10));
        modeBox.addView(mTitle);
        LinearLayout mRow = new LinearLayout(this);
        mRow.setOrientation(LinearLayout.HORIZONTAL);
        voiceModeRandomBtn = makeActionBtn("随机轮播", COLOR_ACCENT);
        voiceModeRandomBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                draftConfig = draftConfig.toBuilder().voiceMode(RearConfig.VOICE_MODE_RANDOM).build();
                syncUiFromConfig();
            }
        });
        voiceModeFixedBtn = makeActionBtn("固定所选语音", BG_CARD_ALT);
        voiceModeFixedBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                draftConfig = draftConfig.toBuilder().voiceMode(RearConfig.VOICE_MODE_FIXED).build();
                syncUiFromConfig();
            }
        });
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        vLp.rightMargin = dp(8);
        mRow.addView(voiceModeRandomBtn, vLp);
        mRow.addView(voiceModeFixedBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        modeBox.addView(mRow);
        card1.addView(modeBox);
        page.addView(card1, cardLp());

        page.addView(sectionTitle("当前角色语音"));
        page.addView(makeHint("点击试听并设为固定语音；轻点角色或充电时播放。"));
        voiceListContainer = createCard();
        page.addView(voiceListContainer, cardLp());
        return page;
    }

    private LinearLayout buildFramingPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        framingSlotBanner = makeActionBtn("当前编辑：角色 1（点击切换角色 2）", BG_CARD);
        framingSlotBanner.setVisibility(View.GONE);
        framingSlotBanner.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                editSlot = (editSlot == 0) ? 1 : 0;
                syncUiFromConfig();
            }
        });
        page.addView(framingSlotBanner, cardLp());

        page.addView(makeHint("此页上方预览用于编辑构图。单指移动角色，双指缩放，双击复原。返回画面页可测试角色互动。"));

        page.addView(sectionTitle("构图参数"));
        LinearLayout card = createCard();
        valScale = new TextView(this);
        seekScale = addStepSliderRow(card, "人物大小", valScale,
                Math.round((RearConfig.MAX_SCALE - RearConfig.MIN_SCALE) * 100f), 5);
        addDivider(card);
        valOffsetX = new TextView(this);
        seekOffsetX = addStepSliderRow(card, "左右位置", valOffsetX,
                Math.round((RearConfig.MAX_OFFSET_X - RearConfig.MIN_OFFSET_X) * 100f), 2);
        addDivider(card);
        valOffsetY = new TextView(this);
        seekOffsetY = addStepSliderRow(card, "上下位置", valOffsetY,
                Math.round((RearConfig.MAX_OFFSET_Y - RearConfig.MIN_OFFSET_Y) * 100f), 2);
        page.addView(card, cardLp());

        TextView resetFrame = new TextView(this);
        resetFrame.setText("恢复默认构图");
        resetFrame.setTextColor(COLOR_TEXT);
        resetFrame.setTextSize(14f);
        resetFrame.setGravity(Gravity.CENTER);
        resetFrame.setBackground(pillDrawable(BG_CARD, dp(20)));
        resetFrame.setPadding(dp(16), dp(14), dp(16), dp(14));
        resetFrame.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                resetFramingToDefault();
            }
        });
        page.addView(resetFrame, cardLp());
        return page;
    }

    private void resetFramingToDefault() {
        if (editSlot == 1 && draftConfig.duoEnabled) {
            draftConfig = draftConfig.toBuilder()
                    .secondScale(RearConfig.DEFAULTS.secondScale)
                    .secondOffsetX(RearConfig.DEFAULTS.secondOffsetX)
                    .secondOffsetY(RearConfig.DEFAULTS.secondOffsetY)
                    .build();
        } else {
            draftConfig = draftConfig.toBuilder()
                    .scaleMultiplier(1.0f)
                    .offsetXDelta(0.0f)
                    .offsetYDelta(0.0f)
                    .build();
        }
        syncUiFromConfig();
    }

    private LinearLayout buildBackgroundPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        page.addView(sectionTitle("背景类型"));
        // Mode segmented bar
        LinearLayout segCard = createCard();
        segCard.setPadding(dp(10), dp(12), dp(10), dp(12));
        LinearLayout segRow = new LinearLayout(this);
        segRow.setOrientation(LinearLayout.HORIZONTAL);
        bgTabColor = makeBgTabBtn("纯色", RearConfig.BG_TYPE_COLOR);
        bgTabGradient = makeBgTabBtn("渐变", RearConfig.BG_TYPE_GRADIENT);
        bgTabStory = makeBgTabBtn("故事", RearConfig.BG_TYPE_STORY);
        bgTabImage = makeBgTabBtn("图片", RearConfig.BG_TYPE_IMAGE);
        bgTabVideo = makeBgTabBtn("视频", RearConfig.BG_TYPE_VIDEO);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        sLp.rightMargin = dp(5);
        segRow.addView(bgTabColor, new LinearLayout.LayoutParams(sLp));
        segRow.addView(bgTabGradient, new LinearLayout.LayoutParams(sLp));
        segRow.addView(bgTabStory, new LinearLayout.LayoutParams(sLp));
        segRow.addView(bgTabImage, new LinearLayout.LayoutParams(sLp));
        segRow.addView(bgTabVideo, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        segCard.addView(segRow);
        page.addView(segCard, cardLp());

        // Background brightness card (shared across all background modes)
        LinearLayout bgBrightCard = createCard();
        valBgBright = new TextView(this);
        seekBgBright = addSliderRow(bgBrightCard, "背景亮度", valBgBright, 70, false); // 30..100
        seekBgBright.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser || updatingUi) return;
                draftConfig = draftConfig.toBuilder().bgBrightness((30 + progress) / 100f).build();
                syncUiFromConfig();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        page.addView(bgBrightCard, cardLp());

        // Section 1: Solid color
        bgColorSection = createCard();
        bgSolidDot = new View(this);
        bgSolidHex = new TextView(this);
        addColorNavRow(bgColorSection, "背景颜色", "点击打开实时色板与彩虹色相条", bgSolidDot, bgSolidHex, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openColorEditor(COLOR_TARGET_BG_START, PAGE_BACKGROUND);
            }
        });
        page.addView(bgColorSection, cardLp());

        // Section 2: Gradient
        bgGradientSection = createCard();
        bgGradStartDot = new View(this);
        bgGradStartHex = new TextView(this);
        addColorNavRow(bgGradientSection, "渐变起始颜色", "点击打开实时色板调节", bgGradStartDot, bgGradStartHex, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openColorEditor(COLOR_TARGET_BG_START, PAGE_BACKGROUND);
            }
        });
        addDivider(bgGradientSection);
        bgGradEndDot = new View(this);
        bgGradEndHex = new TextView(this);
        addColorNavRow(bgGradientSection, "渐变结束颜色", "点击打开实时色板调节", bgGradEndDot, bgGradEndHex, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openColorEditor(COLOR_TARGET_BG_END, PAGE_BACKGROUND);
            }
        });
        addDivider(bgGradientSection);
        LinearLayout angBox = new LinearLayout(this);
        angBox.setOrientation(LinearLayout.VERTICAL);
        angBox.setPadding(dp(18), dp(14), dp(18), dp(14));
        TextView angTitle = new TextView(this);
        angTitle.setText("渐变方向");
        angTitle.setTextColor(COLOR_TEXT);
        angTitle.setTextSize(15f);
        angTitle.setPadding(0, 0, 0, dp(10));
        angBox.addView(angTitle);
        LinearLayout angRow = new LinearLayout(this);
        angRow.setOrientation(LinearLayout.HORIZONTAL);
        gradAng90Btn = makeAngleBtn("横向", 90);
        gradAng180Btn = makeAngleBtn("纵向", 180);
        gradAng135Btn = makeAngleBtn("斜向", 135);
        gradAng45Btn = makeAngleBtn("反向", 45);
        angRow.addView(gradAng90Btn, new LinearLayout.LayoutParams(sLp));
        angRow.addView(gradAng180Btn, new LinearLayout.LayoutParams(sLp));
        angRow.addView(gradAng135Btn, new LinearLayout.LayoutParams(sLp));
        angRow.addView(gradAng45Btn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        angBox.addView(angRow);
        bgGradientSection.addView(angBox);
        page.addView(bgGradientSection, cardLp());

        // Section 2.5: Story Backgrounds (21 built-in BanG Dream scenes)
        bgStorySection = createCard();
        bgStoryListContainer = new LinearLayout(this);
        bgStoryListContainer.setOrientation(LinearLayout.VERTICAL);
        bgStorySection.addView(bgStoryListContainer);
        page.addView(bgStorySection, cardLp());

        // Section 3: Image picker
        bgImageSection = createCard();
        LinearLayout imgPickBox = new LinearLayout(this);
        imgPickBox.setOrientation(LinearLayout.VERTICAL);
        imgPickBox.setPadding(dp(18), dp(14), dp(18), dp(14));
        TextView pickImgBtn = makeActionBtn("从相册选择背景图片", COLOR_ACCENT);
        pickImgBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                launchMediaPicker("image/*", REQ_PICK_IMAGE);
            }
        });
        imgPickBox.addView(pickImgBtn);
        bgImageInfoText = new TextView(this);
        bgImageInfoText.setTextColor(COLOR_SUB);
        bgImageInfoText.setTextSize(12f);
        bgImageInfoText.setPadding(dp(2), dp(8), dp(2), 0);
        imgPickBox.addView(bgImageInfoText);
        bgImageSection.addView(imgPickBox);
        page.addView(bgImageSection, cardLp());

        // Shared Blur card for both Story and Custom Image
        bgBlurCard = createCard();
        toggleBgBlur = addSwitchRow(bgBlurCard, "图片模糊", "柔和虚化背景，更突出 Live2D 角色",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = draftConfig.toBuilder().bgBlurEnabled(checked).build();
                        syncUiFromConfig();
                    }
                });
        addDivider(bgBlurCard);
        bgBlurStrengthRow = new LinearLayout(this);
        bgBlurStrengthRow.setOrientation(LinearLayout.VERTICAL);
        bgBlurStrengthRow.setPadding(dp(18), dp(12), dp(18), dp(14));
        TextView blurTitle = new TextView(this);
        blurTitle.setText("模糊强度");
        blurTitle.setTextColor(COLOR_TEXT);
        blurTitle.setTextSize(15f);
        blurTitle.setPadding(0, 0, 0, dp(8));
        bgBlurStrengthRow.addView(blurTitle);
        LinearLayout blurBtns = new LinearLayout(this);
        blurBtns.setOrientation(LinearLayout.HORIZONTAL);
        blurLightBtn = makeBlurBtn("轻", 6);
        blurMidBtn = makeBlurBtn("中", 12);
        blurStrongBtn = makeBlurBtn("强", 20);
        blurBtns.addView(blurLightBtn, new LinearLayout.LayoutParams(sLp));
        blurBtns.addView(blurMidBtn, new LinearLayout.LayoutParams(sLp));
        blurBtns.addView(blurStrongBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        bgBlurStrengthRow.addView(blurBtns);
        bgBlurCard.addView(bgBlurStrengthRow);
        page.addView(bgBlurCard, cardLp());

        // Section 4: Video
        bgVideoSection = createCard();
        LinearLayout vidPickBox = new LinearLayout(this);
        vidPickBox.setOrientation(LinearLayout.VERTICAL);
        vidPickBox.setPadding(dp(18), dp(14), dp(18), dp(14));
        TextView pickVidBtn = makeActionBtn("从相册选择背景视频", COLOR_ACCENT);
        pickVidBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                launchMediaPicker("video/*", REQ_PICK_VIDEO);
            }
        });
        vidPickBox.addView(pickVidBtn);
        bgVideoInfoText = new TextView(this);
        bgVideoInfoText.setTextColor(COLOR_SUB);
        bgVideoInfoText.setTextSize(12f);
        bgVideoInfoText.setPadding(dp(2), dp(8), dp(2), 0);
        vidPickBox.addView(bgVideoInfoText);
        bgVideoSection.addView(vidPickBox);
        page.addView(bgVideoSection, cardLp());

        page.addView(makeHint("纯色与渐变由 GPU 着色器直接渲染，零纹理内存占用；视频在 AOD 暗屏态自动暂停省电。"));
        return page;
    }

    private LinearLayout buildWavePage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        page.addView(sectionTitle("音乐数据源"));
        // Music wallpaper & lyric data source onboarding card
        LinearLayout sourceCard = createCard();
        musicSourceStatus = new TextView(this);
        addNavRow(sourceCard, "音乐壁纸与歌词数据源", "播放中有同步歌词时显示音乐壁纸，音波律动可单独开关", musicSourceStatus, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } catch (Throwable t) {
                    Toast.makeText(SettingsActivity.this, "请在系统设置中搜索“通知使用权”并开启 RearNative", Toast.LENGTH_LONG).show();
                }
            }
        });
        page.addView(sourceCard, cardLp());
        page.addView(makeHint("使用方式：点击上方授权“通知使用权”，并在网易云音乐 / QQ音乐 / 酷狗等 App 设置中开启「状态栏歌词」。播放音乐时将自动切换为模糊封面音乐壁纸 + 两行交错背景歌词，并自动忽略哔哩哔哩等视频声音。"));

        page.addView(sectionTitle("音波与颜色"));
        LinearLayout waveCard = createCard();
        toggleWave = addSwitchRow(waveCard, "音波律动", "播放音乐时显示频谱与节拍摇摆，AOD 下采用低帧率律动",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = draftConfig.toBuilder().waveEnabled(checked).build();
                        syncUiFromConfig();
                    }
                });
        addDivider(waveCard);
        waveColorDot = new View(this);
        waveColorHex = new TextView(this);
        addColorNavRow(waveCard, "音波颜色", "点击打开实时色板调节", waveColorDot, waveColorHex, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openColorEditor(COLOR_TARGET_WAVE, PAGE_WAVE);
            }
        });
        page.addView(waveCard, cardLp());

        page.addView(makeHint("律动预览仅在本页生效；实际背屏仅在播放音乐时激活，无音乐时零音频功耗。"));
        return page;
    }

    private LinearLayout buildBadgePage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        page.addView(sectionTitle("显示开关"));
        LinearLayout swCard = createCard();
        toggleBadgeName = addSwitchRow(swCard, "显示角色名字框", "在画面中叠加胶囊名字标签",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = draftConfig.toBuilder().badgeNameEnabled(checked).build();
                        syncUiFromConfig();
                    }
                });
        addDivider(swCard);
        toggleBadgeTime = addSwitchRow(swCard, "显示时间框", "实时显示当前时间（HH:mm），每分钟自动刷新",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = draftConfig.toBuilder().badgeTimeEnabled(checked).build();
                        syncUiFromConfig();
                    }
                });
        page.addView(swCard, cardLp());

        // Tabs: Name badge vs Time badge
        page.addView(sectionTitle("编辑对象"));
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        badgeTabNameBtn = makeActionBtn("编辑名字框", COLOR_ACCENT);
        badgeTabNameBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                badgeEditingTime = false;
                syncUiFromConfig();
            }
        });
        badgeTabTimeBtn = makeActionBtn("编辑时间框", BG_CARD_ALT);
        badgeTabTimeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                badgeEditingTime = true;
                syncUiFromConfig();
            }
        });
        LinearLayout.LayoutParams tLp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tLp1.rightMargin = dp(8);
        tabRow.addView(badgeTabNameBtn, tLp1);
        tabRow.addView(badgeTabTimeBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout tabCard = createCard();
        tabCard.setPadding(dp(10), dp(10), dp(10), dp(10));
        tabCard.addView(tabRow);
        page.addView(tabCard, cardLp());

        // Name badge editor
        badgeNameEditorBox = createCard();
        badgeNameColorDot = new View(this);
        badgeNameColorHex = new TextView(this);
        addColorNavRow(badgeNameEditorBox, "名字框颜色", "文字颜色将按底色明暗自动反色", badgeNameColorDot, badgeNameColorHex,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openColorEditor(COLOR_TARGET_BADGE_NAME, PAGE_BADGE);
                    }
                });
        addDivider(badgeNameEditorBox);
        badgeTextValue = new TextView(this);
        addNavRow(badgeNameEditorBox, "自定义名字文字", "留空时自动使用当前角色名称", badgeTextValue, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showBadgeTextInputDialog();
            }
        });
        addDivider(badgeNameEditorBox);
        valBadgeNameScale = new TextView(this);
        seekBadgeNameScale = addStepSliderRow(badgeNameEditorBox, "名字框大小", valBadgeNameScale, 150, 5); // 0.50..2.00
        addDivider(badgeNameEditorBox);
        valBadgeNameX = new TextView(this);
        seekBadgeNameX = addStepSliderRow(badgeNameEditorBox, "左右位置", valBadgeNameX, 100, 4); // 0.00..1.00
        addDivider(badgeNameEditorBox);
        valBadgeNameY = new TextView(this);
        seekBadgeNameY = addStepSliderRow(badgeNameEditorBox, "上下位置", valBadgeNameY, 100, 4); // 0.00..1.00
        page.addView(badgeNameEditorBox, cardLp());

        // Time badge editor
        badgeTimeEditorBox = createCard();
        badgeTimeColorDot = new View(this);
        badgeTimeColorHex = new TextView(this);
        addColorNavRow(badgeTimeEditorBox, "时间框颜色", "文字颜色将按底色明暗自动反色", badgeTimeColorDot, badgeTimeColorHex,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openColorEditor(COLOR_TARGET_BADGE_TIME, PAGE_BADGE);
                    }
                });
        addDivider(badgeTimeEditorBox);
        valBadgeTimeScale = new TextView(this);
        seekBadgeTimeScale = addStepSliderRow(badgeTimeEditorBox, "时间框大小", valBadgeTimeScale, 150, 5);
        addDivider(badgeTimeEditorBox);
        valBadgeTimeX = new TextView(this);
        seekBadgeTimeX = addStepSliderRow(badgeTimeEditorBox, "左右位置", valBadgeTimeX, 100, 4);
        addDivider(badgeTimeEditorBox);
        valBadgeTimeY = new TextView(this);
        seekBadgeTimeY = addStepSliderRow(badgeTimeEditorBox, "上下位置", valBadgeTimeY, 100, 4);
        page.addView(badgeTimeEditorBox, cardLp());

        TextView resetBadgeBtn = new TextView(this);
        resetBadgeBtn.setText("恢复当前框默认位置与大小");
        resetBadgeBtn.setTextColor(COLOR_TEXT);
        resetBadgeBtn.setTextSize(14f);
        resetBadgeBtn.setGravity(Gravity.CENTER);
        resetBadgeBtn.setBackground(pillDrawable(BG_CARD, dp(20)));
        resetBadgeBtn.setPadding(dp(16), dp(14), dp(16), dp(14));
        resetBadgeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (badgeEditingTime) {
                    draftConfig = draftConfig.toBuilder()
                            .badgeTimeScale(RearConfig.DEFAULTS.badgeTimeScale)
                            .badgeTimeX(RearConfig.DEFAULTS.badgeTimeX)
                            .badgeTimeY(RearConfig.DEFAULTS.badgeTimeY)
                            .build();
                } else {
                    draftConfig = draftConfig.toBuilder()
                            .badgeNameScale(RearConfig.DEFAULTS.badgeNameScale)
                            .badgeNameX(RearConfig.DEFAULTS.badgeNameX)
                            .badgeNameY(RearConfig.DEFAULTS.badgeNameY)
                            .build();
                }
                syncUiFromConfig();
            }
        });
        page.addView(resetBadgeBtn, cardLp());
        return page;
    }

    private LinearLayout buildColorEditorPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        page.addView(makeHint("上方色板调明暗与浓淡，下方彩虹条调色相，拖动时顶部背屏实时预览。"));

        LinearLayout card = createCard();
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        colorSvPlane = new ColorPickerViews.SvPlaneView(this);
        colorSvPlane.setListener(new ColorPickerViews.SvPlaneView.Listener() {
            @Override
            public void onSvChanged(float s, float v) {
                editorHsv[1] = s;
                editorHsv[2] = v;
                applyEditorColorLive();
            }
        });
        card.addView(colorSvPlane, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(168)));

        colorHueBar = new ColorPickerViews.HueBarView(this);
        colorHueBar.setListener(new ColorPickerViews.HueBarView.Listener() {
            @Override
            public void onHueChanged(float hue) {
                editorHsv[0] = hue;
                colorSvPlane.setHsv(editorHsv[0], editorHsv[1], editorHsv[2]);
                applyEditorColorLive();
            }
        });
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(38));
        hLp.topMargin = dp(12);
        card.addView(colorHueBar, hLp);

        // Current color swatch + HEX button + undo
        LinearLayout metaRow = new LinearLayout(this);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = dp(12);
        metaRow.setLayoutParams(mLp);

        colorEditorSwatch = new View(this);
        metaRow.addView(colorEditorSwatch, new LinearLayout.LayoutParams(dp(36), dp(36)));

        colorEditorHex = new TextView(this);
        colorEditorHex.setTextColor(COLOR_TEXT);
        colorEditorHex.setTextSize(15f);
        colorEditorHex.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        colorEditorHex.setBackground(pillDrawable(BG_CARD_ALT, dp(10)));
        colorEditorHex.setPadding(dp(12), dp(7), dp(12), dp(7));
        colorEditorHex.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showHexInputDialog();
            }
        });
        LinearLayout.LayoutParams hexLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hexLp.leftMargin = dp(12);
        metaRow.addView(colorEditorHex, hexLp);

        View spacer = new View(this);
        metaRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView undoBtn = new TextView(this);
        undoBtn.setText("撤销修改");
        undoBtn.setTextColor(COLOR_SUB);
        undoBtn.setTextSize(13f);
        undoBtn.setBackground(pillDrawable(BG_CARD_ALT, dp(12)));
        undoBtn.setPadding(dp(12), dp(7), dp(12), dp(7));
        undoBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                setEditorColor(colorOriginalBeforeEdit);
                applyEditorColorLive();
            }
        });
        metaRow.addView(undoBtn);
        card.addView(metaRow);

        // Quick preset dots inside editor
        editorSwatchViews.clear();
        LinearLayout pr1 = new LinearLayout(this);
        pr1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout pr2 = new LinearLayout(this);
        pr2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams pr1Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pr1Lp.topMargin = dp(14);
        LinearLayout.LayoutParams pr2Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pr2Lp.topMargin = dp(8);
        for (int i = 0; i < BG_PRESETS.length; i++) {
            final int col = BG_PRESETS[i];
            ColorSwatchView sv = new ColorSwatchView(this, col);
            sv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    setEditorColor(col);
                    applyEditorColorLive();
                }
            });
            editorSwatchViews.add(sv);
            (i < 6 ? pr1 : pr2).addView(sv, new LinearLayout.LayoutParams(0, dp(38), 1f));
        }
        // Add a bright pink/cyan/white preset dot in slot 12 for badges/gradients
        final int accentPreset = 0xFFF28EAE;
        ColorSwatchView pinkSv = new ColorSwatchView(this, accentPreset);
        pinkSv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                setEditorColor(accentPreset);
                applyEditorColorLive();
            }
        });
        editorSwatchViews.add(pinkSv);
        pr2.addView(pinkSv, new LinearLayout.LayoutParams(0, dp(38), 1f));
        card.addView(pr1, pr1Lp);
        card.addView(pr2, pr2Lp);

        page.addView(card, cardLp());
        return page;
    }

    private LinearLayout buildInteractionPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        page.addView(sectionTitle("动作设置"));
        LinearLayout actionCard = createCard();
        sumAction = new TextView(this);
        addNavRow(actionCard, "角色动作", "选择点击、定时与彩蛋触发时播放的动作", sumAction,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        switchToPage(PAGE_ACTION);
                    }
                });
        page.addView(actionCard, cardLp());

        page.addView(sectionTitle("触摸互动"));
        LinearLayout card1 = createCard();
        toggleTouchAction = addSwitchRow(card1, "点击互动", "轻点背屏角色时触发动作与表情",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = withInteractionFlags(draftConfig, checked,
                                draftConfig.eyeFollowEnabled, draftConfig.idleActionEnabled);
                        syncUiFromConfig();
                    }
                });
        addDivider(card1);
        toggleEyeFollow = addSwitchRow(card1, "视线跟随", "触摸拖动时眼神与头部轻微朝向指尖",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = withInteractionFlags(draftConfig, draftConfig.touchActionEnabled,
                                checked, draftConfig.idleActionEnabled);
                        syncUiFromConfig();
                    }
                });
        page.addView(card1, cardLp());

        page.addView(sectionTitle("定时动作"));
        LinearLayout card2 = createCard();
        toggleIdleAction = addSwitchRow(card2, "定时待机动作", "亮屏期间每隔固定时间自动播放一个动作",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = draftConfig.toBuilder().idleActionEnabled(checked).build();
                        syncUiFromConfig();
                    }
                });
        addDivider(card2);
        valIdleInterval = new TextView(this);
        seekIdleInterval = addSliderRow(card2, "触发间隔", valIdleInterval, 8, false); // 60..300 step 30
        rowIdleInterval = (LinearLayout) seekIdleInterval.getParent();
        page.addView(card2, cardLp());

        page.addView(sectionTitle("彩蛋与防误触"));
        LinearLayout card3 = createCard();
        toggleChargingAction = addSwitchRow(card3, "插线充电彩蛋", "接入电源时自动触发一次角色动作与表情",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = draftConfig.toBuilder().chargingActionEnabled(checked).build();
                        syncUiFromConfig();
                    }
                });
        addDivider(card3);
        toggleHourlyAction = addSwitchRow(card3, "整点报时彩蛋", "每个整点在亮屏期间自动触发一次动作",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = draftConfig.toBuilder().hourlyActionEnabled(checked).build();
                        syncUiFromConfig();
                    }
                });
        addDivider(card3);
        toggleDisableLongPress = addSwitchRow(card3, "禁用长按换壁纸", "防止轻抚或长按背屏时误触弹出换壁纸界面",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = draftConfig.toBuilder().disableLongPressWallpaper(checked).build();
                        syncUiFromConfig();
                    }
                });
        page.addView(card3, cardLp());

        return page;
    }

    private LinearLayout buildActionPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        page.addView(makeHint("动作来自当前角色资源包，默认全选；可多选，取消勾选的动作不会在点击、定时待机、整点报时与充电彩蛋中出现。点「预览」可在上方背屏镜像查看效果。"));
        actionListContainer = createCard();
        page.addView(actionListContainer, cardLp());
        return page;
    }

    private LinearLayout buildPowerPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        page.addView(sectionTitle("省电策略"));
        LinearLayout card1 = createCard();
        toggleSmartPower = addSwitchRow(card1, "智能省电降频", "亮屏无触摸 5 秒后自动降至静止帧率",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = draftConfig.toBuilder().smartPower(checked).build();
                        syncUiFromConfig();
                    }
                });
        addDivider(card1);
        toggleDimFreeze = addSwitchRow(card1, "AOD 暗屏冻结", "背景渐暗完成后，静止时每分钟刷新一次；音乐歌词或动作播放时继续刷新",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = draftConfig.toBuilder().dimFreeze(checked).build();
                        syncUiFromConfig();
                    }
                });
        page.addView(card1, cardLp());

        page.addView(sectionTitle("渲染帧率"));
        LinearLayout card2 = createCard();
        valActiveFps = new TextView(this);
        seekActiveFps = addSliderRow(card2, "亮屏互动帧率", valActiveFps, 45, false); // 15..60
        addDivider(card2);
        valIdleFps = new TextView(this);
        seekIdleFps = addSliderRow(card2, "亮屏静止帧率", valIdleFps, 25, false); // 5..30
        rowIdleFps = (LinearLayout) seekIdleFps.getParent();
        addDivider(card2);
        valAodFps = new TextView(this);
        seekAodFps = addSliderRow(card2, "AOD 基础帧率", valAodFps, 10, false); // 5..15

        page.addView(card2, cardLp());

        page.addView(sectionTitle("AOD 与调试"));
        LinearLayout advCard = createCard();
        valAodBgBright = new TextView(this);
        seekAodBgBright = addSliderRow(advCard, "AOD 背景亮度", valAodBgBright, 80, false); // 5..85
        seekAodBgBright.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser || updatingUi) return;
                draftConfig = draftConfig.toBuilder().aodBgBrightness((5 + progress) / 100f).build();
                syncUiFromConfig();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        addDivider(advCard);
        valAodLyricBright = new TextView(this);
        seekAodLyricBright = addSliderRow(advCard, "AOD 字幕与律动亮度", valAodLyricBright, 80, false); // 20..100
        seekAodLyricBright.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser || updatingUi) return;
                draftConfig = draftConfig.toBuilder().aodLyricBrightness((20 + progress) / 100f).build();
                syncUiFromConfig();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        addDivider(advCard);
        toggleDebugLog = addSwitchRow(advCard, "日志收集", "开启后输出渲染心跳和帧耗时，默认关闭",
                new HyperToggle.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(boolean checked) {
                        if (updatingUi) return;
                        draftConfig = draftConfig.toBuilder().debugLogEnabled(checked).build();
                        syncUiFromConfig();
                    }
                });
        page.addView(advCard, cardLp());

        page.addView(makeHint("背屏完全关闭时暂停背屏渲染，预览开启时仍可继续显示。"));
        return page;
    }

    private TextView makeActionBtn(String label, int color) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(COLOR_TEXT);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(pillDrawable(color, dp(14)));
        tv.setPadding(dp(12), dp(11), dp(12), dp(11));
        return tv;
    }

    private void updatePreviewScrollInset() {
        int inset = previewSlot.getVisibility() == View.VISIBLE ? previewSlot.getHeight() : 0;
        if (mainScroll.getPaddingTop() != inset) {
            mainScroll.setPadding(0, inset, 0, 0);
        }
    }

    private void switchToPage(int page) {
        switchToPage(page, true);
    }

    private void switchToPage(int page, boolean animate) {
        boolean goingBack = (page == PAGE_HOME && currentPage != PAGE_HOME);
        if (currentPage == PAGE_HOME && page != PAGE_HOME && !restoringHomeScroll) {
            homeScrollY = mainScroll.getScrollY();
        }
        if (page != currentPage) {
            // These lists are rebuilt on entry. Do not keep the hidden row trees.
            switch (currentPage) {
                case PAGE_CHARACTER:
                    characterListContainer.removeAllViews();
                    break;
                case PAGE_BACKGROUND:
                    bgStoryListContainer.removeAllViews();
                    break;
                case PAGE_VOICE:
                    voiceListContainer.removeAllViews();
                    break;
                default:
                    break;
            }
        }
        currentPage = page;
        boolean showPreview = (page == PAGE_HOME || page == PAGE_CHARACTER || page == PAGE_DUO
                || page == PAGE_FRAMING || page == PAGE_BACKGROUND || page == PAGE_BADGE
                || page == PAGE_COLOR_EDITOR || page == PAGE_WAVE || page == PAGE_ACTION);
        previewSlot.setVisibility(showPreview ? View.VISIBLE : View.GONE);
        updatePreviewScrollInset();
        previewCard.setFramingMode(page == PAGE_FRAMING);
        backBtn.setVisibility(page == PAGE_HOME ? View.INVISIBLE : View.VISIBLE);
        settingsButton.setVisibility(page == PAGE_HOME ? View.VISIBLE : View.INVISIBLE);

        pageHome.setVisibility(page == PAGE_HOME ? View.VISIBLE : View.GONE);
        pageCharacter.setVisibility(page == PAGE_CHARACTER ? View.VISIBLE : View.GONE);
        pageDuo.setVisibility(page == PAGE_DUO ? View.VISIBLE : View.GONE);
        pageFraming.setVisibility(page == PAGE_FRAMING ? View.VISIBLE : View.GONE);
        pageBackground.setVisibility(page == PAGE_BACKGROUND ? View.VISIBLE : View.GONE);
        pageWave.setVisibility(page == PAGE_WAVE ? View.VISIBLE : View.GONE);
        pageBadge.setVisibility(page == PAGE_BADGE ? View.VISIBLE : View.GONE);
        pageColorEditor.setVisibility(page == PAGE_COLOR_EDITOR ? View.VISIBLE : View.GONE);
        pageVoice.setVisibility(page == PAGE_VOICE ? View.VISIBLE : View.GONE);
        pageInteraction.setVisibility(page == PAGE_INTERACTION ? View.VISIBLE : View.GONE);
        pagePower.setVisibility(page == PAGE_POWER ? View.VISIBLE : View.GONE);
        if (pageSettings != null) pageSettings.setVisibility(page == PAGE_SETTINGS ? View.VISIBLE : View.GONE);
        if (pageOnboarding != null) pageOnboarding.setVisibility(page == PAGE_ONBOARDING ? View.VISIBLE : View.GONE);
        if (pageAction != null) pageAction.setVisibility(page == PAGE_ACTION ? View.VISIBLE : View.GONE);

        View activePage = pageHome;
        switch (page) {
            case PAGE_CHARACTER:
                showingCostumes = false;
                topTitle.setText("角色与服装");
                activePage = pageCharacter;
                rebuildCharacterPickerList();
                break;
            case PAGE_DUO:
                topTitle.setText("双角色同屏");
                activePage = pageDuo;
                break;
            case PAGE_FRAMING:
                topTitle.setText("构图与位置");
                activePage = pageFraming;
                break;
            case PAGE_BACKGROUND:
                topTitle.setText("背景设置");
                activePage = pageBackground;
                rebuildStoryBackgroundList();
                break;
            case PAGE_WAVE:
                topTitle.setText("音波律动");
                activePage = pageWave;
                break;
            case PAGE_BADGE:
                topTitle.setText("名字 / 时间框");
                activePage = pageBadge;
                break;
            case PAGE_COLOR_EDITOR:
                topTitle.setText(getColorTargetTitle(colorTarget));
                activePage = pageColorEditor;
                break;
            case PAGE_VOICE:
                topTitle.setText("语音自定义");
                activePage = pageVoice;
                rebuildVoiceList();
                break;
            case PAGE_INTERACTION:
                topTitle.setText("互动与彩蛋");
                activePage = pageInteraction;
                break;
            case PAGE_POWER:
                topTitle.setText("帧率与省电");
                activePage = pagePower;
                break;
            case PAGE_SETTINGS:
                topTitle.setText("设置");
                if (pageSettings == null) {
                    pageSettings = buildSettingsPage();
                    pagesHost.addView(pageSettings);
                }
                activePage = pageSettings;
                refreshEnvDiagnostics();
                break;
            case PAGE_ONBOARDING:
                topTitle.setText("开始使用");
                activePage = pageOnboarding;
                break;
            case PAGE_ACTION:
                topTitle.setText("角色动作");
                activePage = pageAction;
                rebuildActionList();
                break;
            case PAGE_HOME:
            default:
                topTitle.setText("背屏桌宠");
                activePage = pageHome;
                break;
        }
        if (page == PAGE_HOME) {
            restoreHomeScrollAfterLayout();
        } else {
            mainScroll.scrollTo(0, 0);
        }
        if (animate) {
            activePage.animate().cancel();
            activePage.setAlpha(0f);
            activePage.setTranslationX(goingBack ? -dp(18) : dp(18));
            activePage.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(160L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    private void restoreHomeScrollAfterLayout() {
        if (restoringHomeScroll) return;
        restoringHomeScroll = true;
        // The previous page may be shorter than Home. Wait for Home's measured scroll range.
        mainScroll.getViewTreeObserver().addOnPreDrawListener(
                new android.view.ViewTreeObserver.OnPreDrawListener() {
                    @Override
                    public boolean onPreDraw() {
                        mainScroll.getViewTreeObserver().removeOnPreDrawListener(this);
                        restoringHomeScroll = false;
                        if (currentPage == PAGE_HOME) mainScroll.scrollTo(0, homeScrollY);
                        return true;
                    }
                });
    }

    private void loadCharactersFromPrefs() {
        characters.clear();
        String json = prefs.getString(RearConfigProvider.PREF_CHARACTERS_JSON, "");
        characters.addAll(CharacterPack.parseSummaries(json));
        List<CharacterPack.Summary> localList = CharacterPack.listAvailable(this);
        if (localList.size() > characters.size()) {
            characters.clear();
            characters.addAll(localList);
        }
        if (characters.isEmpty()) {
            characters.add(new CharacterPack.Summary(
                    CharacterPack.DEFAULT_CHARACTER_ID,
                    "千早爱音 · 演出服 01",
                    "cubism4",
                    true));
        }
        storyBackgrounds.clear();
        storyBackgrounds.addAll(CharacterPack.listStoryBackgrounds(this));
    }

    private void syncUiFromConfig() {
        updatingUi = true;
        try {
            applyChangedConfig();
            seekMotionAmplitude.setProgress(
                    draftConfig.motionAmplitudePercent - RearConfig.MIN_MOTION_AMPLITUDE_PERCENT);
            valMotionAmplitude.setText(draftConfig.motionAmplitudePercent + "%");
            String activeName = findCharacterName(draftConfig.activeCharacter);
            String secondName = findCharacterName(draftConfig.secondCharacter);
            previewCard.updateBadge(draftConfig.duoEnabled ? (activeName + " + " + secondName) : activeName);

            sumCharacter.setText(activeName);
            sumDuo.setText(draftConfig.duoEnabled ? ("已开启 · " + secondName) : "已关闭");
            sumBackground.setText(formatBgSummary(draftConfig));
            sumWave.setText(draftConfig.waveEnabled ? ("已开启 · " + formatHex(draftConfig.waveColor)) : "已关闭");
            sumBadge.setText(formatBadgeSummary(draftConfig));
            sumVoice.setText(draftConfig.voiceEnabled
                    ? (RearConfig.VOICE_MODE_FIXED.equals(draftConfig.voiceMode) ? "开启 · 固定" : "开启 · 随机")
                    : "已关闭");
            sumInteraction.setText((draftConfig.touchActionEnabled ? "点击开" : "点击关")
                    + " · " + (draftConfig.chargingActionEnabled ? "充电开" : "充电关"));
            if (sumAction != null) {
                sumAction.setText(formatActionSummary(draftConfig.selectedActions));
            }
            sumPower.setText(draftConfig.dimFreeze
                    ? (draftConfig.activeFps + " / " + draftConfig.idleFps + " / 冻结")
                    : (draftConfig.activeFps + " / " + draftConfig.idleFps + " / " + draftConfig.aodFps + " fps"));

            // Duo & Slot banners
            if (!draftConfig.duoEnabled) editSlot = 0;
            toggleDuo.setChecked(draftConfig.duoEnabled);
            duoRole1Summary.setText(activeName);
            duoRole2Summary.setText(secondName);
            String slotLabel = editSlot == 1
                    ? "当前编辑：角色 2 · " + secondName + "（点击切换角色 1）"
                    : "当前编辑：角色 1 · " + activeName + "（点击切换角色 2）";
            charSlotBanner.setVisibility(draftConfig.duoEnabled ? View.VISIBLE : View.GONE);
            charSlotBanner.setText(slotLabel);
            framingSlotBanner.setVisibility(draftConfig.duoEnabled ? View.VISIBLE : View.GONE);
            framingSlotBanner.setText(slotLabel);

            // Voice page controls
            toggleVoiceEnabled.setChecked(draftConfig.voiceEnabled);
            boolean isFixedVoice = RearConfig.VOICE_MODE_FIXED.equals(draftConfig.voiceMode);
            voiceModeRandomBtn.setBackground(pillDrawable(!isFixedVoice ? COLOR_ACCENT : BG_CARD_ALT, dp(14)));
            voiceModeFixedBtn.setBackground(pillDrawable(isFixedVoice ? COLOR_ACCENT : BG_CARD_ALT, dp(14)));

            boolean isColorMode = RearConfig.BG_TYPE_COLOR.equals(draftConfig.bgType);
            boolean isGradMode = RearConfig.BG_TYPE_GRADIENT.equals(draftConfig.bgType);
            boolean isStoryMode = RearConfig.BG_TYPE_STORY.equals(draftConfig.bgType);
            boolean isImageMode = RearConfig.BG_TYPE_IMAGE.equals(draftConfig.bgType);
            boolean isVideoMode = RearConfig.BG_TYPE_VIDEO.equals(draftConfig.bgType);

            styleBgTab(bgTabColor, isColorMode);
            styleBgTab(bgTabGradient, isGradMode);
            styleBgTab(bgTabStory, isStoryMode);
            styleBgTab(bgTabImage, isImageMode);
            styleBgTab(bgTabVideo, isVideoMode);
            bgColorSection.setVisibility(isColorMode ? View.VISIBLE : View.GONE);
            bgGradientSection.setVisibility(isGradMode ? View.VISIBLE : View.GONE);
            bgStorySection.setVisibility(isStoryMode ? View.VISIBLE : View.GONE);
            bgImageSection.setVisibility(isImageMode ? View.VISIBLE : View.GONE);
            bgBlurCard.setVisibility((isStoryMode || isImageMode) ? View.VISIBLE : View.GONE);
            bgVideoSection.setVisibility(isVideoMode ? View.VISIBLE : View.GONE);
            toggleWave.setChecked(draftConfig.waveEnabled);
            waveColorDot.setBackground(colorDotDrawable(draftConfig.waveColor));
            waveColorHex.setText(formatHex(draftConfig.waveColor));
            if (musicSourceStatus != null) {
                boolean granted = MusicMonitorService.isNotificationAccessGranted(this);
                musicSourceStatus.setText(granted ? "已授权" : "未授权 · 去开启");
                musicSourceStatus.setTextColor(granted ? 0xFF34D399 : COLOR_ACCENT);
            }

            boolean matchedPreset = false;
            for (ColorSwatchView sv : swatchViews) {
                boolean match = isColorMode && (sv.color == draftConfig.bgColor);
                if (match) matchedPreset = true;
                sv.setSelectedSwatch(match);
            }
            if (customSwatchView != null) {
                customSwatchView.setState(draftConfig.bgColor, (isColorMode && !matchedPreset) || isGradMode);
            }

            // Background page details
            bgSolidDot.setBackground(colorDotDrawable(draftConfig.bgColor));
            bgSolidHex.setText(formatHex(draftConfig.bgColor));
            bgGradStartDot.setBackground(colorDotDrawable(draftConfig.bgColor));
            bgGradStartHex.setText(formatHex(draftConfig.bgColor));
            bgGradEndDot.setBackground(colorDotDrawable(draftConfig.bgGradientEnd));
            bgGradEndHex.setText(formatHex(draftConfig.bgGradientEnd));
            styleSegPill(gradAng90Btn, draftConfig.bgGradientAngle == 90);
            styleSegPill(gradAng180Btn, draftConfig.bgGradientAngle == 180);
            styleSegPill(gradAng135Btn, draftConfig.bgGradientAngle == 135);
            styleSegPill(gradAng45Btn, draftConfig.bgGradientAngle == 45);

            File imgFile = RearConfigProvider.getBgImageFile(this);
            bgImageInfoText.setText(imgFile.isFile()
                    ? "已加载图片 (" + formatBytes(imgFile.length()) + ") · 自动居中裁切铺满"
                    : "尚未选择图片，点击上方按钮从相册导入");
            toggleBgBlur.setChecked(draftConfig.bgBlurEnabled);
            bgBlurStrengthRow.setAlpha(draftConfig.bgBlurEnabled ? 1.0f : 0.36f);
            blurLightBtn.setEnabled(draftConfig.bgBlurEnabled);
            blurMidBtn.setEnabled(draftConfig.bgBlurEnabled);
            blurStrongBtn.setEnabled(draftConfig.bgBlurEnabled);
            styleSegPill(blurLightBtn, draftConfig.bgBlurRadius == 6);
            styleSegPill(blurMidBtn, draftConfig.bgBlurRadius == 12);
            styleSegPill(blurStrongBtn, draftConfig.bgBlurRadius == 20);

            File vidFile = RearConfigProvider.getBgVideoFile(this);
            bgVideoInfoText.setText(vidFile.isFile()
                    ? "已加载视频 (" + formatBytes(vidFile.length()) + ") · AOD 自动暂停以省电"
                    : "尚未选择视频，点击上方按钮从相册导入（支持 MP4）");

            // Badge page controls
            toggleBadgeName.setChecked(draftConfig.badgeNameEnabled);
            toggleBadgeTime.setChecked(draftConfig.badgeTimeEnabled);
            badgeTabNameBtn.setBackground(pillDrawable(!badgeEditingTime ? COLOR_ACCENT : BG_CARD_ALT, dp(14)));
            badgeTabTimeBtn.setBackground(pillDrawable(badgeEditingTime ? COLOR_ACCENT : BG_CARD_ALT, dp(14)));
            badgeNameEditorBox.setVisibility(badgeEditingTime ? View.GONE : View.VISIBLE);
            badgeTimeEditorBox.setVisibility(badgeEditingTime ? View.VISIBLE : View.GONE);

            badgeNameColorDot.setBackground(colorDotDrawable(draftConfig.badgeNameColor));
            badgeNameColorHex.setText(formatHex(draftConfig.badgeNameColor));
            badgeTextValue.setText(draftConfig.badgeText.isEmpty() ? "默认（角色名）" : draftConfig.badgeText);
            seekBadgeNameScale.setProgress(Math.round((draftConfig.badgeNameScale - RearConfig.MIN_BADGE_SCALE) * 100f));
            seekBadgeNameX.setProgress(Math.round(draftConfig.badgeNameX * 100f));
            seekBadgeNameY.setProgress(Math.round(draftConfig.badgeNameY * 100f));
            valBadgeNameScale.setText(String.format(Locale.US, "%.2fx", draftConfig.badgeNameScale));
            valBadgeNameX.setText(Math.round(draftConfig.badgeNameX * 100f) + "%");
            valBadgeNameY.setText(Math.round(draftConfig.badgeNameY * 100f) + "%");

            badgeTimeColorDot.setBackground(colorDotDrawable(draftConfig.badgeTimeColor));
            badgeTimeColorHex.setText(formatHex(draftConfig.badgeTimeColor));
            seekBadgeTimeScale.setProgress(Math.round((draftConfig.badgeTimeScale - RearConfig.MIN_BADGE_SCALE) * 100f));
            seekBadgeTimeX.setProgress(Math.round(draftConfig.badgeTimeX * 100f));
            seekBadgeTimeY.setProgress(Math.round(draftConfig.badgeTimeY * 100f));
            valBadgeTimeScale.setText(String.format(Locale.US, "%.2fx", draftConfig.badgeTimeScale));
            valBadgeTimeX.setText(Math.round(draftConfig.badgeTimeX * 100f) + "%");
            valBadgeTimeY.setText(Math.round(draftConfig.badgeTimeY * 100f) + "%");

            syncFramingControls();

            // Interaction & easter eggs controls
            toggleTouchAction.setChecked(draftConfig.touchActionEnabled);
            toggleEyeFollow.setChecked(draftConfig.eyeFollowEnabled);
            toggleIdleAction.setChecked(draftConfig.idleActionEnabled);
            seekIdleInterval.setProgress((draftConfig.idleActionIntervalSec - 60) / 30);
            valIdleInterval.setText(draftConfig.idleActionIntervalSec + " 秒");
            toggleChargingAction.setChecked(draftConfig.chargingActionEnabled);
            toggleHourlyAction.setChecked(draftConfig.hourlyActionEnabled);
            toggleDisableLongPress.setChecked(draftConfig.disableLongPressWallpaper);
            if (toggleDisableModule != null) {
                toggleDisableModule.setChecked(draftConfig.disableModule);
            }

            // Power controls
            toggleSmartPower.setChecked(draftConfig.smartPower);
            toggleDimFreeze.setChecked(draftConfig.dimFreeze);
            seekActiveFps.setProgress(draftConfig.activeFps - 15);
            seekIdleFps.setProgress(draftConfig.idleFps - 5);
            seekAodFps.setProgress(draftConfig.aodFps - 5);
            seekBgBright.setProgress(Math.round(draftConfig.bgBrightness * 100f) - 30);
            seekAodBgBright.setProgress(Math.round(draftConfig.aodBgBrightness * 100f) - 5);
            seekAodLyricBright.setProgress(Math.round(draftConfig.aodLyricBrightness * 100f) - 20);
            toggleDebugLog.setChecked(draftConfig.debugLogEnabled);
            valActiveFps.setText(draftConfig.activeFps + " fps");
            valIdleFps.setText(draftConfig.idleFps + " fps");
            valAodFps.setText(draftConfig.aodFps + " fps");
            valBgBright.setText(Math.round(draftConfig.bgBrightness * 100f) + "%");
            valAodBgBright.setText(Math.round(draftConfig.aodBgBrightness * 100f) + "%");
            valAodLyricBright.setText(Math.round(draftConfig.aodLyricBrightness * 100f) + "%");


            // Dependent controls enable/dim state
            setSliderRowEnabled(rowIdleInterval, seekIdleInterval, draftConfig.idleActionEnabled);
            setSliderRowEnabled(rowIdleFps, seekIdleFps, draftConfig.smartPower);

            if (currentPage == PAGE_CHARACTER) rebuildCharacterPickerList();
            if (currentPage == PAGE_ACTION) rebuildActionList();
        } finally {
            updatingUi = false;
        }
    }

    private void syncFramingControls() {
        boolean second = editSlot == 1 && draftConfig.duoEnabled;
        float scale = second ? draftConfig.secondScale : draftConfig.scaleMultiplier;
        float x = second ? draftConfig.secondOffsetX : draftConfig.offsetXDelta;
        float y = second ? draftConfig.secondOffsetY : draftConfig.offsetYDelta;
        sumFraming.setText(String.format(Locale.US, "%.2fx · X%+.2f Y%+.2f",
                draftConfig.scaleMultiplier, draftConfig.offsetXDelta, draftConfig.offsetYDelta));
        seekScale.setProgress(Math.round((scale - RearConfig.MIN_SCALE) * 100f));
        seekOffsetX.setProgress(Math.round((x - RearConfig.MIN_OFFSET_X) * 100f));
        seekOffsetY.setProgress(Math.round((y - RearConfig.MIN_OFFSET_Y) * 100f));
        valScale.setText(String.format(Locale.US, "%.2fx", scale));
        valOffsetX.setText(String.format(Locale.US, "%+.2f", x));
        valOffsetY.setText(String.format(Locale.US, "%+.2f", y));
        previewCard.syncFramingState(scale, x, y);
    }

    private void setSliderRowEnabled(LinearLayout row, SeekBar seekBar, boolean enabled) {
        if (row != null) {
            row.setAlpha(enabled ? 1.0f : 0.36f);
        }
        if (seekBar != null) {
            seekBar.setEnabled(enabled);
        }
    }

    private void refreshLiveFromPrefs() {
        String rawChars = prefs.getString(RearConfigProvider.PREF_CHARACTERS_JSON, "");
        boolean charsChanged = !rawChars.equals(lastCharactersJson);
        if (charsChanged) {
            lastCharactersJson = rawChars;
            loadCharactersFromPrefs();
        }

        String st = prefs.getString(RearConfigProvider.PREF_STATUS, "");
        long ts = prefs.getLong(RearConfigProvider.PREF_STATUS_TIME, 0L);
        homeStatusText.setText(formatHumanStatus(st, ts, characters.size()));
        applyRearDimensionsFromStatus(st);

        if (currentPage == PAGE_CHARACTER && charsChanged) {
            rebuildCharacterPickerList();
        }
    }

    private void applyRearDimensionsFromStatus(String raw) {
        if (previewCard == null || raw == null || raw.isEmpty()) return;
        int idx = raw.indexOf("size=");
        if (idx < 0) return;
        int start = idx + 5;
        int end = start;
        while (end < raw.length()) {
            char c = raw.charAt(end);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') break;
            end++;
        }
        String token = raw.substring(start, end);
        int sep = token.indexOf('x');
        if (sep <= 0 || sep >= token.length() - 1) return;
        try {
            int rw = Integer.parseInt(token.substring(0, sep));
            int rh = Integer.parseInt(token.substring(sep + 1));
            if (rw > 0 && rh > 0) {
                previewCard.setRearDimensions(rw, rh);
            }
        } catch (Throwable ignored) {}
    }

    private String formatHumanStatus(String raw, long ts, int charCount) {
        if (raw == null || raw.isEmpty() || ts <= 0L) {
            return "● 待连接背屏  ·  已挂载 " + charCount + " 套造型";
        }
        String modeLabel = "运行中";
        if (raw.contains("mode=AOD")) modeLabel = "AOD 暗屏";
        else if (raw.contains("mode=IDLE")) modeLabel = "静止省电";
        else if (raw.contains("mode=ACTIVE")) modeLabel = "亮屏互动";
        else if (raw.contains("mode=PAUSED")) modeLabel = "已休眠";

        String fpsText = "";
        int idx = raw.indexOf("actual=");
        if (idx >= 0) {
            int end = raw.indexOf(' ', idx);
            String val = end > idx ? raw.substring(idx + 7, end) : raw.substring(idx + 7);
            try {
                int rounded = Math.round(Float.parseFloat(val));
                fpsText = " " + rounded + "fps";
            } catch (Throwable ignored) {}
        }
        return "● 背屏" + modeLabel + fpsText + "  ·  " + charCount + " 套造型";
    }

    private static String extractMemberKey(CharacterPack.Summary s) {
        if (s == null || s.id == null) return "";
        int dash = s.id.indexOf('-');
        return dash > 0 ? s.id.substring(0, dash) : s.id;
    }

    private static String extractMemberDisplayName(CharacterPack.Summary s) {
        if (s == null || s.displayName == null) return "";
        String name = s.displayName.trim();
        int idx = name.indexOf('·');
        if (idx > 0) return name.substring(0, idx).trim();
        idx = name.indexOf(' ');
        if (idx > 0) return name.substring(0, idx).trim();
        idx = name.indexOf('（');
        if (idx > 0) return name.substring(0, idx).trim();
        idx = name.indexOf('(');
        if (idx > 0) return name.substring(0, idx).trim();
        return name;
    }

    private static String extractCostumeDisplayName(CharacterPack.Summary s, String memberName) {
        if (s == null || s.displayName == null) return "";
        String name = s.displayName.trim();
        if (memberName != null && !memberName.isEmpty() && name.startsWith(memberName)) {
            String rest = name.substring(memberName.length()).trim();
            if (rest.startsWith("·") || rest.startsWith("-") || rest.startsWith("—")) {
                rest = rest.substring(1).trim();
            }
            if (!rest.isEmpty()) return rest;
        }
        return name;
    }

    private void rebuildCharacterPickerList() {
        // 1. Dynamic band filter pills (visible only in Character list view)
        bandFilterScroll.setVisibility(showingCostumes ? View.GONE : View.VISIBLE);
        if (!showingCostumes) {
            int filterScrollX = bandFilterScroll.getScrollX();
            bandFilterRow.removeAllViews();
            List<String> bands = new ArrayList<>();
            for (CharacterPack.Summary s : characters) {
                if (!bands.contains(s.band)) bands.add(s.band);
            }
            if (!bands.contains(selectedBandFilter)) {
                String targetId = (editSlot == 1 && draftConfig.duoEnabled)
                        ? draftConfig.secondCharacter
                        : draftConfig.activeCharacter;
                String targetBand = null;
                for (CharacterPack.Summary s : characters) {
                    if (s.id.equals(targetId)) {
                        targetBand = s.band;
                        break;
                    }
                }
                selectedBandFilter = (targetBand != null && bands.contains(targetBand))
                        ? targetBand
                        : (bands.isEmpty() ? "" : bands.get(0));
            }
            for (int i = 0; i < bands.size(); i++) {
                final String bName = bands.get(i);
                boolean active = bName.equals(selectedBandFilter);
                TextView pill = new TextView(this);
                pill.setText(bName);
                pill.setSingleLine(true);
                pill.setMaxWidth(dp(240));
                pill.setEllipsize(TextUtils.TruncateAt.END);
                pill.setMinHeight(dp(48));
                pill.setSelected(active);
                pill.setFocusable(true);
                pill.setTextColor(active ? COLOR_TEXT : COLOR_SUB);
                pill.setTextSize(12.5f);
                pill.setTypeface(Typeface.DEFAULT_BOLD);
                pill.setGravity(Gravity.CENTER);
                pill.setBackground(pillDrawable(active ? COLOR_ACCENT : BG_CARD, dp(14)));
                pill.setPadding(dp(14), dp(8), dp(14), dp(8));
                pill.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        selectedBandFilter = bName;
                        rebuildCharacterPickerList();
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                if (i > 0) lp.leftMargin = dp(8);
                bandFilterRow.addView(pill, lp);
            }
            bandFilterScroll.post(() -> bandFilterScroll.scrollTo(filterScrollX, 0));
        }

        String currentTargetId = (editSlot == 1 && draftConfig.duoEnabled)
                ? draftConfig.secondCharacter
                : draftConfig.activeCharacter;

        // 2. Group costumes by character (member)
        java.util.LinkedHashMap<String, List<CharacterPack.Summary>> memberGroups = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, String> memberNames = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, String> memberBands = new java.util.LinkedHashMap<>();
        String activeMemberKey = "";
        for (CharacterPack.Summary s : characters) {
            if (!showingCostumes && !s.band.equals(selectedBandFilter)) continue;
            String mKey = extractMemberKey(s);
            List<CharacterPack.Summary> list = memberGroups.get(mKey);
            if (list == null) {
                list = new ArrayList<>();
                memberGroups.put(mKey, list);
                memberNames.put(mKey, extractMemberDisplayName(s));
                memberBands.put(mKey, s.band);
            }
            list.add(s);
            if (s.id.equals(currentTargetId)) {
                activeMemberKey = mKey;
            }
        }

        characterListContainer.removeAllViews();

        if (!showingCostumes) {
            // Level 1: Vertical list of characters under the selected band
            topTitle.setText("角色与服装");
            List<String> keys = new ArrayList<>(memberGroups.keySet());
            for (int i = 0; i < keys.size(); i++) {
                final String mKey = keys.get(i);
                final String mName = memberNames.get(mKey);
                final String mBand = memberBands.get(mKey);
                final int count = memberGroups.get(mKey).size();
                boolean isCurrent = mKey.equals(activeMemberKey);

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(18), dp(15), dp(18), dp(15));
                row.setBackground(pressRowDrawable());
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        characterListScrollY = mainScroll.getScrollY();
                        selectedMemberKey = mKey;
                        showingCostumes = true;
                        rebuildCharacterPickerList();
                        mainScroll.scrollTo(0, 0);
                    }
                });

                LinearLayout left = new LinearLayout(this);
                left.setOrientation(LinearLayout.VERTICAL);
                TextView t = new TextView(this);
                t.setText(mName);
                t.setTextColor(COLOR_TEXT);
                t.setTextSize(15.5f);
                left.addView(t);

                TextView sub = new TextView(this);
                sub.setText(mBand + " · " + count + " 套服装");
                sub.setTextColor(COLOR_SUB);
                sub.setTextSize(12f);
                left.addView(sub);
                row.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                if (isCurrent) {
                    TextView tag = new TextView(this);
                    tag.setText("当前");
                    tag.setTextColor(COLOR_TEXT);
                    tag.setTextSize(11.5f);
                    tag.setBackground(pillDrawable(COLOR_ACCENT, dp(10)));
                    tag.setPadding(dp(8), dp(3), dp(8), dp(3));
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    tlp.rightMargin = dp(8);
                    row.addView(tag, tlp);
                }

                TextView arrow = new TextView(this);
                arrow.setText("›");
                arrow.setTextColor(COLOR_SUB);
                arrow.setTextSize(20f);
                row.addView(arrow);

                characterListContainer.addView(row);
                if (i < keys.size() - 1) {
                    addDivider(characterListContainer);
                }
            }
            return;
        }

        // Level 2: Costume list for the selected character
        List<CharacterPack.Summary> costumes = memberGroups.get(selectedMemberKey);
        String selectedMemberName = memberNames.get(selectedMemberKey);
        topTitle.setText(selectedMemberName != null && !selectedMemberName.isEmpty()
                ? (selectedMemberName + " · 服装")
                : "选择服装");
        if (costumes == null) return;

        for (int i = 0; i < costumes.size(); i++) {
            final CharacterPack.Summary s = costumes.get(i);
            boolean selected = s.id.equals(currentTargetId);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(18), dp(14), dp(18), dp(14));
            row.setBackground(pressRowDrawable());
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    if (editSlot == 1 && draftConfig.duoEnabled) {
                        draftConfig = draftConfig.toBuilder().secondCharacter(s.id).build();
                    } else {
                        draftConfig = draftConfig.toBuilder().activeCharacter(s.id).build();
                    }
                    syncUiFromConfig();
                }
            });

            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            TextView t = new TextView(this);
            t.setText(extractCostumeDisplayName(s, selectedMemberName));
            t.setTextColor(COLOR_TEXT);
            t.setTextSize(15f);
            left.addView(t);

            TextView sub = new TextView(this);
            String voiceTag = s.voiceCount > 0 ? (s.voiceCount + "语音") : "无语音";
            sub.setText(s.band + " · " + voiceTag);
            sub.setTextColor(COLOR_SUB);
            sub.setTextSize(12f);
            left.addView(sub);
            row.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView check = new TextView(this);
            check.setText(selected ? "✓" : "");
            check.setTextColor(COLOR_TEXT);
            check.setTextSize(13f);
            check.setTypeface(Typeface.DEFAULT_BOLD);
            check.setGravity(Gravity.CENTER);
            check.setBackground(pillDrawable(selected ? COLOR_ACCENT : BG_CARD_ALT, dp(12)));
            row.addView(check, new LinearLayout.LayoutParams(dp(24), dp(24)));

            characterListContainer.addView(row);
            if (i < costumes.size() - 1) {
                addDivider(characterListContainer);
            }
        }
    }

    private void rebuildStoryBackgroundList() {
        bgStoryListContainer.removeAllViews();
        if (storyBackgrounds.isEmpty()) {
            storyBackgrounds.addAll(CharacterPack.listStoryBackgrounds(this));
        }
        if (storyBackgrounds.isEmpty()) {
            TextView empty = makeHint("暂无内置故事背景");
            empty.setPadding(dp(18), dp(16), dp(18), dp(16));
            bgStoryListContainer.addView(empty);
            return;
        }
        for (int i = 0; i < storyBackgrounds.size(); i++) {
            final CharacterPack.StoryBackground sb = storyBackgrounds.get(i);
            boolean selected = RearConfig.BG_TYPE_STORY.equals(draftConfig.bgType)
                    && sb.file.equals(draftConfig.bgStoryFile);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(18), dp(13), dp(18), dp(13));
            row.setBackground(pressRowDrawable());
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    draftConfig = draftConfig.toBuilder()
                            .bgType(RearConfig.BG_TYPE_STORY)
                            .bgStoryFile(sb.file)
                            .build();
                    syncUiFromConfig();
                    rebuildStoryBackgroundList();
                }
            });

            TextView title = new TextView(this);
            title.setText(sb.name);
            title.setTextColor(COLOR_TEXT);
            title.setTextSize(14.5f);
            row.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView check = new TextView(this);
            check.setText(selected ? "✓" : "");
            check.setTextColor(COLOR_TEXT);
            check.setTextSize(13f);
            check.setTypeface(Typeface.DEFAULT_BOLD);
            check.setGravity(Gravity.CENTER);
            check.setBackground(pillDrawable(selected ? COLOR_ACCENT : BG_CARD_ALT, dp(12)));
            row.addView(check, new LinearLayout.LayoutParams(dp(24), dp(24)));

            bgStoryListContainer.addView(row);
            if (i < storyBackgrounds.size() - 1) {
                addDivider(bgStoryListContainer);
            }
        }
    }

    private void rebuildVoiceList() {
        voiceListContainer.removeAllViews();
        List<String> voices = new ArrayList<>();
        try {
            CharacterPack p = CharacterPack.loadById(this, draftConfig.activeCharacter);
            voices.addAll(p.voices);
        } catch (Throwable ignored) {}
        if (voices.isEmpty()) {
            TextView empty = makeHint("当前角色暂无内置语音文件");
            empty.setPadding(dp(18), dp(16), dp(18), dp(16));
            voiceListContainer.addView(empty);
            return;
        }
        for (int i = 0; i < voices.size(); i++) {
            final String vFile = voices.get(i);
            final int num = i + 1;
            boolean selected = vFile.equals(draftConfig.fixedVoiceFile);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(18), dp(13), dp(14), dp(13));
            row.setBackground(pressRowDrawable());
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    previewVoicePlayer.play(SettingsActivity.this, vFile);
                    draftConfig = draftConfig.toBuilder()
                            .voiceEnabled(true)
                            .voiceMode(RearConfig.VOICE_MODE_FIXED)
                            .fixedVoiceFile(vFile)
                            .build();
                    syncUiFromConfig();
                    rebuildVoiceList();
                }
            });

            TextView title = new TextView(this);
            title.setText("原声台词 #" + num);
            title.setTextColor(COLOR_TEXT);
            title.setTextSize(14.5f);
            row.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView playTag = new TextView(this);
            playTag.setText(selected ? "▶ 已选" : "▶ 试听");
            playTag.setTextColor(selected ? COLOR_TEXT : COLOR_SUB);
            playTag.setTextSize(12f);
            playTag.setBackground(pillDrawable(selected ? COLOR_ACCENT : BG_CARD_ALT, dp(12)));
            playTag.setPadding(dp(10), dp(5), dp(10), dp(5));
            row.addView(playTag);

            voiceListContainer.addView(row);
            if (i < voices.size() - 1) {
                addDivider(voiceListContainer);
            }
        }
    }

    private void rebuildActionList() {
        if (actionListContainer == null) return;
        actionListContainer.removeAllViews();
        CharacterPack p = null;
        try {
            p = CharacterPack.loadById(this, draftConfig.activeCharacter);
        } catch (Throwable ignored) {}
        List<String> actions = new ArrayList<>();
        String idleGroup = p != null ? p.idleGroup : "";
        if (p != null) {
            for (String g : p.motions.keySet()) {
                if (g == null || g.isEmpty()) continue;
                if (g.equals(idleGroup) || g.startsWith("idle")) continue;
                if (!actions.contains(g)) actions.add(g);
            }
        }
        if (actions.isEmpty()) {
            TextView empty = makeHint("当前角色暂无可用动作");
            empty.setPadding(dp(18), dp(14), dp(18), dp(14));
            actionListContainer.addView(empty);
            return;
        }
        String sel = draftConfig.selectedActions;
        boolean anyMatch = true;
        if (sel != null && !sel.isEmpty() && !"*".equals(sel)) {
            anyMatch = false;
            for (String a : actions) {
                if (isActionSelected(sel, a)) {
                    anyMatch = true;
                    break;
                }
            }
        }
        for (int i = 0; i < actions.size(); i++) {
            String a = actions.get(i);
            String friendly = actionDisplayName(a);
            if (i > 0) addDivider(actionListContainer);
            addActionRow(actionListContainer, a, friendly,
                    friendly.equals(a) ? "角色资源包动作" : a,
                    isActionSelected(sel, a), actions);
        }
        if (!anyMatch) {
            addDivider(actionListContainer);
            TextView note = makeHint("已选动作不属于当前角色，将自动使用该角色的全部动作。");
            note.setPadding(dp(18), dp(14), dp(18), dp(14));
            actionListContainer.addView(note);
        }
    }

    private static boolean isActionSelected(String selection, String action) {
        if (selection == null || selection.isEmpty() || "*".equals(selection)) return true;
        for (String part : selection.split(",")) {
            if (part.trim().equals(action)) return true;
        }
        return false;
    }

    private void toggleActionSelection(String action, List<String> allActions) {
        if (action == null || action.isEmpty()) return;
        boolean wasSelected = isActionSelected(draftConfig.selectedActions, action);
        List<String> next = new ArrayList<>();
        for (String a : allActions) {
            boolean selected = a.equals(action) ? !wasSelected
                    : isActionSelected(draftConfig.selectedActions, a);
            if (selected) next.add(a);
        }
        if (next.isEmpty()) {
            Toast.makeText(this, "至少保留一个动作", Toast.LENGTH_SHORT).show();
            return;
        }
        String stored = next.size() == allActions.size() ? "*" : TextUtils.join(",", next);
        draftConfig = draftConfig.toBuilder().selectedActions(stored).build();
        syncUiFromConfig();
    }

    private void sendActionPreview(String action) {
        try {
            Intent intent = new Intent(RearConfigProvider.ACTION_PREVIEW_ACTION);
            intent.setPackage(RearConfigProvider.HOST);
            intent.putExtra(RearConfigProvider.EXTRA_PREVIEW_ACTION, action);
            sendBroadcast(intent);
        } catch (Throwable ignored) {}
    }

    private void addActionRow(LinearLayout parent, final String actionKey,
            String title, String subtitle, boolean selected, final List<String> allActions) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(14), dp(18), dp(14));
        row.setBackground(pressRowDrawable());
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                toggleActionSelection(actionKey, allActions);
            }
        });

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(COLOR_TEXT);
        t.setTextSize(15f);
        left.addView(t);
        TextView d = new TextView(this);
        d.setText(subtitle);
        d.setTextColor(COLOR_SUB);
        d.setTextSize(12f);
        d.setLineSpacing(dp(2), 1f);
        d.setPadding(0, dp(3), dp(8), 0);
        left.addView(d);
        row.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView preview = new TextView(this);
        preview.setText("▶ 预览");
        preview.setTextColor(COLOR_SUB);
        preview.setTextSize(12f);
        preview.setGravity(Gravity.CENTER);
        preview.setBackground(pillDrawable(BG_CARD_ALT, dp(12)));
        preview.setPadding(dp(10), dp(5), dp(10), dp(5));
        preview.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                sendActionPreview(actionKey);
            }
        });
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pLp.rightMargin = dp(8);
        row.addView(preview, pLp);

        TextView check = new TextView(this);
        check.setText(selected ? "✓" : "");
        check.setTextColor(COLOR_TEXT);
        check.setTextSize(13f);
        check.setTypeface(Typeface.DEFAULT_BOLD);
        check.setGravity(Gravity.CENTER);
        check.setBackground(pillDrawable(selected ? COLOR_ACCENT : BG_CARD_ALT, dp(12)));
        check.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                toggleActionSelection(actionKey, allActions);
            }
        });
        row.addView(check, new LinearLayout.LayoutParams(dp(26), dp(26)));
        parent.addView(row);
    }

    private static String actionDisplayName(String key) {
        if (key == null || key.isEmpty()) return "";
        String lower = key.toLowerCase(Locale.US);
        String prefix = lower.replaceAll("[0-9_]+$", "");
        String name;
        if (prefix.startsWith("smile")) name = "微笑";
        else if (prefix.startsWith("angry")) name = "生气";
        else if (prefix.startsWith("cry")) name = "哭泣";
        else if (prefix.startsWith("surprised")) name = "惊讶";
        else if (prefix.startsWith("thinking")) name = "思考";
        else if (prefix.startsWith("wink")) name = "眨眼";
        else if (prefix.startsWith("nod")) name = "点头";
        else if (prefix.startsWith("denial")) name = "摇头";
        else if (prefix.startsWith("sad")) name = "难过";
        else if (prefix.startsWith("serious")) name = "认真";
        else if (prefix.startsWith("bye")) name = "告别";
        else if (prefix.startsWith("check")) name = "确认";
        else if (prefix.startsWith("look")) name = "张望";
        else if (prefix.startsWith("question")) name = "疑问";
        else if (prefix.startsWith("kime")) name = "摆拍";
        else if (prefix.startsWith("join")) name = "加入";
        else if (prefix.startsWith("sleep")) name = "困倦";
        else if (prefix.startsWith("happy") || prefix.startsWith("joy")) name = "开心";
        else if (prefix.startsWith("shy")) name = "害羞";
        else if (prefix.startsWith("shock")) name = "震惊";
        else if (prefix.startsWith("panic")) name = "慌张";
        else if (prefix.startsWith("dance")) name = "起舞";
        else name = key;
        return name;
    }

    private static String formatActionSummary(String selection) {
        if (selection == null || selection.isEmpty() || "*".equals(selection)) return "全部动作";
        List<String> list = new ArrayList<>();
        for (String part : selection.split(",")) {
            String t = part.trim();
            if (!t.isEmpty() && !list.contains(t)) list.add(t);
        }
        if (list.isEmpty()) return "全部动作";
        if (list.size() == 1) {
            String friendly = actionDisplayName(list.get(0));
            return friendly.equals(list.get(0)) ? friendly : friendly + " · " + list.get(0);
        }
        return "已选 " + list.size() + " 项";
    }

    private void applyChangedConfig() {
        if (draftConfig.equals(appliedConfig)) return;
        draftConfig.saveToPrefs(prefs);
        appliedConfig = draftConfig;
        DisplayStateHub.applyConfig(appliedConfig);
        if (!handler.hasCallbacks(sendConfigUpdate)) {
            handler.postDelayed(sendConfigUpdate, CONFIG_BROADCAST_INTERVAL_MS);
        }
    }

    private void broadcastConfigUpdate() {
        Intent intent = new Intent(RearConfigProvider.ACTION_CONFIG_CHANGED);
        intent.setPackage(RearConfigProvider.HOST);
        sendBroadcast(intent);
    }

    private SeekBar addStepSliderRow(LinearLayout parent, String title, TextView valueView, final int max, final int step) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(12));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(COLOR_TEXT);
        label.setTextSize(15f);
        head.addView(label, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        valueView.setTextColor(COLOR_ACCENT);
        valueView.setTextSize(14f);
        valueView.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(valueView);
        box.addView(head);

        LinearLayout ctrlRow = new LinearLayout(this);
        ctrlRow.setOrientation(LinearLayout.HORIZONTAL);
        ctrlRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(8);

        final SeekBar sb = new SeekBar(this);
        sb.setMax(max);
        sb.setProgressTintList(ColorStateList.valueOf(COLOR_ACCENT));
        sb.setThumbTintList(ColorStateList.valueOf(COLOR_TEXT));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(BG_CARD_ALT));

        TextView minusBtn = makeStepBtn("−");
        minusBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                int next = Math.max(0, sb.getProgress() - step);
                if (next != sb.getProgress()) {
                    sb.setProgress(next);
                    commitSlidersToDraft(sb);
                }
            }
        });

        TextView plusBtn = makeStepBtn("+");
        plusBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                int next = Math.min(max, sb.getProgress() + step);
                if (next != sb.getProgress()) {
                    sb.setProgress(next);
                    commitSlidersToDraft(sb);
                }
            }
        });

        ctrlRow.addView(minusBtn, new LinearLayout.LayoutParams(dp(30), dp(30)));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        slp.leftMargin = dp(6);
        slp.rightMargin = dp(6);
        ctrlRow.addView(sb, slp);
        ctrlRow.addView(plusBtn, new LinearLayout.LayoutParams(dp(30), dp(30)));
        box.addView(ctrlRow, rlp);

        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || updatingUi) return;
                commitSlidersToDraft(seekBar);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!updatingUi) {
                    seekBar.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    commitSlidersToDraft(seekBar);
                }
            }
        });

        parent.addView(box);
        return sb;
    }

    private TextView makeStepBtn(String symbol) {
        TextView tv = new TextView(this);
        tv.setText(symbol);
        tv.setTextColor(COLOR_TEXT);
        tv.setTextSize(16f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(pillDrawable(BG_CARD_ALT, dp(15)));
        return tv;
    }

    private SeekBar addSliderRow(LinearLayout parent, String title, TextView valueView, int max, final boolean ignored) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(12));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(COLOR_TEXT);
        label.setTextSize(15f);
        head.addView(label, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        valueView.setTextColor(COLOR_ACCENT);
        valueView.setTextSize(14f);
        valueView.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(valueView);
        box.addView(head);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max);
        sb.setProgressTintList(ColorStateList.valueOf(COLOR_ACCENT));
        sb.setThumbTintList(ColorStateList.valueOf(COLOR_TEXT));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(BG_CARD_ALT));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(8);
        box.addView(sb, slp);

        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || updatingUi) return;
                commitSlidersToDraft(seekBar);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!updatingUi) {
                    seekBar.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    commitSlidersToDraft(seekBar);
                }
            }
        });

        parent.addView(box);
        return sb;
    }

    private void commitSlidersToDraft(SeekBar changed) {
        if (changed == seekMotionAmplitude) {
            int percent = RearConfig.MIN_MOTION_AMPLITUDE_PERCENT + changed.getProgress();
            draftConfig = draftConfig.toBuilder().motionAmplitudePercent(percent).build();
            valMotionAmplitude.setText(draftConfig.motionAmplitudePercent + "%");
            applyChangedConfig();
            return;
        }
        float scale = RearConfig.MIN_SCALE + seekScale.getProgress() / 100f;
        float ox = RearConfig.MIN_OFFSET_X + seekOffsetX.getProgress() / 100f;
        float oy = RearConfig.MIN_OFFSET_Y + seekOffsetY.getProgress() / 100f;
        int idleSec = 60 + seekIdleInterval.getProgress() * 30;
        int aFps = seekActiveFps.getProgress() + 15;
        int iFps = seekIdleFps.getProgress() + 5;
        int aodF = seekAodFps.getProgress() + 5;

        // Enforce logical FPS hierarchy: activeFps >= idleFps >= aodFps
        if (changed == seekActiveFps) {
            if (iFps > aFps) iFps = aFps;
            if (aodF > iFps) aodF = iFps;
        } else if (changed == seekIdleFps) {
            if (aFps < iFps) aFps = iFps;
            if (aodF > iFps) aodF = iFps;
        } else if (changed == seekAodFps) {
            if (iFps < aodF) iFps = aodF;
            if (aFps < iFps) aFps = iFps;
        }

        RearConfig.Builder b = draftConfig.toBuilder()
                .activeFps(aFps)
                .idleFps(iFps)
                .aodFps(aodF)
                .idleActionIntervalSec(idleSec)
                .badgeNameScale(RearConfig.MIN_BADGE_SCALE + seekBadgeNameScale.getProgress() / 100f)
                .badgeNameX(seekBadgeNameX.getProgress() / 100f)
                .badgeNameY(seekBadgeNameY.getProgress() / 100f)
                .badgeTimeScale(RearConfig.MIN_BADGE_SCALE + seekBadgeTimeScale.getProgress() / 100f)
                .badgeTimeX(seekBadgeTimeX.getProgress() / 100f)
                .badgeTimeY(seekBadgeTimeY.getProgress() / 100f);
        if (editSlot == 1 && draftConfig.duoEnabled) {
            b.secondScale(scale).secondOffsetX(ox).secondOffsetY(oy);
        } else {
            b.scaleMultiplier(scale).offsetXDelta(ox).offsetYDelta(oy);
        }
        draftConfig = b.build();
        syncUiFromConfig();
    }

    private HyperToggle addSwitchRow(
            LinearLayout parent, String title, String desc,
            HyperToggle.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(14), dp(18), dp(14));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(COLOR_TEXT);
        t.setTextSize(15f);
        copy.addView(t);

        if (desc != null && !desc.isEmpty()) {
            TextView d = new TextView(this);
            d.setText(desc);
            d.setTextColor(COLOR_SUB);
            d.setTextSize(12f);
            d.setLineSpacing(dp(2), 1f);
            d.setPadding(0, dp(3), dp(10), 0);
            copy.addView(d);
        }
        row.addView(copy, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        final HyperToggle toggle = new HyperToggle(this, dp);
        toggle.setOnCheckedChangeListener(listener);
        row.addView(toggle, new LinearLayout.LayoutParams(dp(50), dp(28)));
        row.setBackground(pressRowDrawable());
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                toggle.toggle();
            }
        });
        parent.addView(row);
        return toggle;
    }

    private void addNavRow(
            LinearLayout parent, String title, String subtitle,
            TextView summaryView, final View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(14), dp(14), dp(14));
        row.setBackground(pressRowDrawable());
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                onClick.onClick(v);
            }
        });

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(COLOR_TEXT);
        t.setTextSize(15f);
        left.addView(t);

        TextView d = new TextView(this);
        d.setText(subtitle);
        d.setTextColor(COLOR_SUB);
        d.setTextSize(12f);
        d.setLineSpacing(dp(2), 1f);
        d.setPadding(0, dp(3), dp(12), 0);
        left.addView(d);
        row.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        summaryView.setTextColor(COLOR_SUB);
        summaryView.setTextSize(12.5f);
        summaryView.setSingleLine(true);
        summaryView.setEllipsize(TextUtils.TruncateAt.END);
        summaryView.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        summaryView.setMaxWidth(dp(118));
        row.addView(summaryView);

        TextView chev = new TextView(this);
        chev.setText("›");
        chev.setTextColor(COLOR_SUB);
        chev.setTextSize(18f);
        chev.setGravity(Gravity.CENTER_VERTICAL);
        chev.setPadding(dp(6), 0, 0, 0);
        row.addView(chev);

        parent.addView(row);
    }

    private LinearLayout createCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(pillDrawable(BG_CARD, dp(20)));
        return card;
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        return lp;
    }

    private void addDivider(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(COLOR_DIVIDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = dp(18);
        lp.rightMargin = dp(18);
        parent.addView(line, lp);
    }

    private TextView makeHint(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(COLOR_SUB);
        tv.setTextSize(12.5f);
        tv.setLineSpacing(dp(2), 1f);
        tv.setPadding(dp(8), dp(4), dp(8), dp(14));
        return tv;
    }

    private GradientDrawable pillDrawable(int color, int radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(radiusPx);
        return gd;
    }

    private StateListDrawable pressRowDrawable() {
        StateListDrawable sld = new StateListDrawable();
        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(0x18FFFFFF);
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(0x00000000);
        sld.addState(new int[]{android.R.attr.state_pressed}, pressed);
        sld.addState(new int[]{}, normal);
        return sld;
    }

    private int dp(int val) {
        return Math.round(val * dp);
    }

    private String findCharacterName(String id) {
        for (CharacterPack.Summary s : characters) {
            if (s.id.equals(id)) return s.displayName;
        }
        return id;
    }

    private static RearConfig withInteractionFlags(RearConfig c, boolean touch, boolean eye, boolean idleAct) {
        return c.toBuilder()
                .touchActionEnabled(touch)
                .eyeFollowEnabled(eye)
                .idleActionEnabled(idleAct)
                .build();
    }

    private TextView makeBgTabBtn(String label, final String bgType) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(8), dp(9), dp(8), dp(9));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                draftConfig = draftConfig.withBg(bgType, draftConfig.bgColor, draftConfig.bgMediaVersion);
                syncUiFromConfig();
            }
        });
        return tv;
    }

    private void styleBgTab(TextView tv, boolean active) {
        if (tv == null) return;
        tv.setTextColor(active ? COLOR_TEXT : COLOR_SUB);
        tv.setBackground(pillDrawable(active ? COLOR_ACCENT : BG_CARD_ALT, dp(12)));
    }

    @SuppressWarnings("deprecation")
    private void launchMediaPicker(String mime, int reqCode) {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType(mime);
            startActivityForResult(intent, reqCode);
        } catch (Throwable t) {
            Toast.makeText(this, "无法打开文件选择器: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (requestCode == REQ_PICK_IMAGE) {
            importBackgroundMediaAsync(uri, false);
        } else if (requestCode == REQ_PICK_VIDEO) {
            importBackgroundMediaAsync(uri, true);
        } else if (requestCode == REQ_PICK_CHAR_ZIP) {
            importCharacterZipAsync(uri);
        }
    }

    private boolean assetOperationRunning;

    private AlertDialog showAssetProgressDialog(String title, String initialMsg,
            android.widget.ProgressBar[] barOut, TextView[] msgOut) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, dp(14), pad, dp(16));

        TextView tv = new TextView(this);
        tv.setText(initialMsg);
        tv.setTextSize(14f);
        tv.setTextColor(0xFFEAECEF);
        box.addView(tv);

        android.widget.ProgressBar bar = new android.widget.ProgressBar(
                this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        bar.setMax(100);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(14));
        blp.topMargin = dp(12);
        box.addView(bar, blp);

        barOut[0] = bar;
        msgOut[0] = tv;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(box)
                .setCancelable(false)
                .create();
        dialog.show();
        return dialog;
    }

    private void importCharacterZipAsync(final Uri uri) {
        if (assetOperationRunning) return;
        assetOperationRunning = true;
        final android.widget.ProgressBar[] barRef = new android.widget.ProgressBar[1];
        final TextView[] msgRef = new TextView[1];
        final AlertDialog progressDialog = showAssetProgressDialog(
                "导入资源包", "正在准备解压…", barRef, msgRef);
        new Thread(() -> {
            final PackImporter.Result res = PackImporter.importZip(
                    SettingsActivity.this, uri, (stage, percent, doneFiles, doneBytes) ->
                            runOnUiThread(() -> {
                                if (isFinishing() || isDestroyed() || !progressDialog.isShowing()) return;
                                android.widget.ProgressBar bar = barRef[0];
                                TextView tv = msgRef[0];
                                if (percent >= 0) {
                                    if (bar != null) {
                                        bar.setIndeterminate(false);
                                        bar.setProgress(Math.min(100, percent));
                                    }
                                    if (tv != null) {
                                        double mb = doneBytes / (1024.0 * 1024.0);
                                        tv.setText(String.format(Locale.US, "%s %d%% (%d 文件 · %.0f MB)",
                                                stage, percent, doneFiles, mb));
                                    }
                                } else {
                                    if (bar != null) bar.setIndeterminate(true);
                                    if (tv != null) tv.setText(stage);
                                }
                            }));
            runOnUiThread(() -> {
                assetOperationRunning = false;
                try {
                    if (progressDialog.isShowing()) progressDialog.dismiss();
                } catch (Throwable ignored) {}
                if (isFinishing() || isDestroyed()) return;
                if (res.error != null || res.extractedFiles == 0) {
                    Toast.makeText(SettingsActivity.this,
                            "导入失败" + (res.error != null ? ": " + res.error : "（压缩包内无有效文件）"),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                List<CharacterPack.Summary> localList = CharacterPack.listAvailable(SettingsActivity.this);
                for (CharacterPack.Summary s : localList) {
                    boolean exists = false;
                    for (CharacterPack.Summary old : characters) {
                        if (old.id.equals(s.id)) {
                            exists = true;
                            break;
                        }
                    }
                    if (!exists) characters.add(s);
                }
                storyBackgrounds.clear();
                storyBackgrounds.addAll(CharacterPack.listStoryBackgrounds(SettingsActivity.this));
                rebuildCharacterPickerList();
                refreshEnvDiagnostics();
                notifyHostReloadAssets();
            });
        }, "RearImportCharZip").start();
    }

    private void notifyHostReloadAssets() {
        Intent intent = new Intent(RearConfigProvider.ACTION_CONFIG_CHANGED);
        intent.setPackage(RearConfigProvider.HOST);
        intent.putExtra(RearConfigProvider.EXTRA_RELOAD_CHARACTER_ASSETS, true);
        sendBroadcast(intent);
        Toast.makeText(this, "资源导入完成，已通知背屏刷新", Toast.LENGTH_SHORT).show();
    }

    private void importBackgroundMediaAsync(final Uri uri, final boolean isVideo) {
        Toast.makeText(this, isVideo ? "正在导入背景视频..." : "正在导入背景图片...", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (isVideo) {
                        File dst = RearConfigProvider.getBgVideoFile(SettingsActivity.this);
                        File tmp = new File(dst.getParentFile(), "bg_video.tmp");
                        long total = 0L;
                        try (InputStream in = getContentResolver().openInputStream(uri);
                             FileOutputStream out = new FileOutputStream(tmp)) {
                            if (in == null) throw new IllegalStateException("无法读取视频文件");
                            byte[] buf = new byte[32768];
                            int n;
                            while ((n = in.read(buf)) >= 0) {
                                total += n;
                                if (total > 80L * 1024L * 1024L) {
                                    throw new IllegalStateException("视频超过 80MB 上限");
                                }
                                out.write(buf, 0, n);
                            }
                        }
                        if (dst.exists()) //noinspection ResultOfMethodCallIgnored
                            dst.delete();
                        if (!tmp.renameTo(dst)) throw new IllegalStateException("保存视频失败");
                    } else {
                        Bitmap decoded;
                        try (InputStream in = getContentResolver().openInputStream(uri)) {
                            if (in == null) throw new IllegalStateException("无法读取图片文件");
                            decoded = BitmapFactory.decodeStream(in);
                        }
                        if (decoded == null) throw new IllegalStateException("图片解码失败");
                        int maxEdge = 1080;
                        Bitmap scaled = decoded;
                        if (decoded.getWidth() > maxEdge || decoded.getHeight() > maxEdge) {
                            float ratio = Math.min((float) maxEdge / decoded.getWidth(), (float) maxEdge / decoded.getHeight());
                            scaled = Bitmap.createScaledBitmap(
                                    decoded,
                                    Math.max(1, Math.round(decoded.getWidth() * ratio)),
                                    Math.max(1, Math.round(decoded.getHeight() * ratio)),
                                    true);
                            if (scaled != decoded) decoded.recycle();
                        }
                        File dst = RearConfigProvider.getBgImageFile(SettingsActivity.this);
                        try (FileOutputStream out = new FileOutputStream(dst)) {
                            scaled.compress(Bitmap.CompressFormat.JPEG, 88, out);
                        } finally {
                            scaled.recycle();
                        }
                    }

                    final long ver = System.currentTimeMillis();
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            draftConfig = draftConfig.withBg(
                                    isVideo ? RearConfig.BG_TYPE_VIDEO : RearConfig.BG_TYPE_IMAGE,
                                    draftConfig.bgColor,
                                    ver);
                            syncUiFromConfig();
                            Toast.makeText(SettingsActivity.this,
                                    isVideo ? "已更换背景视频" : "已更换背景图片",
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
                } catch (final Throwable t) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing()) {
                                Toast.makeText(SettingsActivity.this, "导入失败: " + t.getMessage(), Toast.LENGTH_LONG).show();
                            }
                        }
                    });
                }
            }
        }, "RearNativeBgImport").start();
    }

    private void openColorEditor(int target, int returnPage) {
        colorTarget = target;
        colorReturnPage = returnPage;
        int cur = getCurrentTargetColor(target);
        colorOriginalBeforeEdit = cur;
        setEditorColor(cur);
        switchToPage(PAGE_COLOR_EDITOR, true);
    }

    private int getCurrentTargetColor(int target) {
        switch (target) {
            case COLOR_TARGET_BG_END:
                return draftConfig.bgGradientEnd;
            case COLOR_TARGET_BADGE_NAME:
                return draftConfig.badgeNameColor;
            case COLOR_TARGET_BADGE_TIME:
                return draftConfig.badgeTimeColor;
            case COLOR_TARGET_WAVE:
                return draftConfig.waveColor;
            case COLOR_TARGET_BG_START:
            default:
                return draftConfig.bgColor;
        }
    }

    private static String getColorTargetTitle(int target) {
        switch (target) {
            case COLOR_TARGET_BG_END:
                return "渐变结束颜色";
            case COLOR_TARGET_BADGE_NAME:
                return "名字框颜色";
            case COLOR_TARGET_BADGE_TIME:
                return "时间框颜色";
            case COLOR_TARGET_WAVE:
                return "音波律动颜色";
            case COLOR_TARGET_BG_START:
            default:
                return "背景颜色";
        }
    }

    private void setEditorColor(int color) {
        Color.colorToHSV(color, editorHsv);
        if ((color & 0xFFFFFF) == 0) {
            editorHsv[0] = 220f;
            editorHsv[1] = 0f;
            editorHsv[2] = 0f;
        }
        colorSvPlane.setHsv(editorHsv[0], editorHsv[1], editorHsv[2]);
        colorHueBar.setHue(editorHsv[0]);
        refreshColorEditorReadout(color);
    }

    private void applyEditorColorLive() {
        int col = Color.HSVToColor(editorHsv);
        refreshColorEditorReadout(col);
        RearConfig.Builder b = draftConfig.toBuilder();
        switch (colorTarget) {
            case COLOR_TARGET_BG_END:
                b.bgGradientEnd(col);
                break;
            case COLOR_TARGET_BADGE_NAME:
                b.badgeNameColor(col);
                break;
            case COLOR_TARGET_BADGE_TIME:
                b.badgeTimeColor(col);
                break;
            case COLOR_TARGET_WAVE:
                b.waveColor(col);
                break;
            case COLOR_TARGET_BG_START:
            default:
                b.bgColor(col);
                break;
        }
        draftConfig = b.build();
        syncUiFromConfig();
    }

    private void refreshColorEditorReadout(int col) {
        if (colorEditorSwatch != null) {
            colorEditorSwatch.setBackground(colorDotDrawable(col));
        }
        if (colorEditorHex != null) {
            colorEditorHex.setText(formatHex(col));
        }
        for (ColorSwatchView sv : editorSwatchViews) {
            sv.setSelectedSwatch(sv.color == col);
        }
    }

    private void showHexInputDialog() {
        final EditText input = new EditText(this);
        input.setText(formatHex(getCurrentTargetColor(colorTarget)));
        input.setTextColor(COLOR_TEXT);
        input.setSingleLine(true);
        input.setSelection(input.getText().length());
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(dp(20), dp(12), dp(20), dp(4));
        wrap.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("输入 HEX 色值")
                .setMessage("例如 #172554 或 #F28EAE")
                .setView(wrap)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String raw = input.getText().toString().trim();
                        if (!raw.startsWith("#")) raw = "#" + raw;
                        try {
                            int parsed = Color.parseColor(raw) | 0xFF000000;
                            setEditorColor(parsed);
                            applyEditorColorLive();
                        } catch (Throwable t) {
                            Toast.makeText(SettingsActivity.this, "无效的颜色格式", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showBadgeTextInputDialog() {
        final EditText input = new EditText(this);
        input.setText(draftConfig.badgeText);
        input.setHint("留空使用当前角色名称");
        input.setTextColor(COLOR_TEXT);
        input.setHintTextColor(COLOR_SUB);
        input.setSingleLine(true);
        input.setSelection(input.getText().length());
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(dp(20), dp(12), dp(20), dp(4));
        wrap.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("自定义名字框文字")
                .setView(wrap)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        draftConfig = draftConfig.toBuilder()
                                .badgeText(input.getText().toString().trim())
                                .build();
                        syncUiFromConfig();
                    }
                })
                .setNeutralButton("恢复默认", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        draftConfig = draftConfig.toBuilder().badgeText("").build();
                        syncUiFromConfig();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void addColorNavRow(
            LinearLayout parent, String title, String subtitle,
            View dotView, TextView hexView, final View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(14), dp(14), dp(14));
        row.setBackground(pressRowDrawable());
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                onClick.onClick(v);
            }
        });

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(COLOR_TEXT);
        t.setTextSize(15f);
        left.addView(t);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView d = new TextView(this);
            d.setText(subtitle);
            d.setTextColor(COLOR_SUB);
            d.setTextSize(12f);
            d.setLineSpacing(dp(2), 1f);
            d.setPadding(0, dp(3), dp(10), 0);
            left.addView(d);
        }
        row.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        hexView.setTextColor(COLOR_SUB);
        hexView.setTextSize(12.5f);
        hexView.setTypeface(Typeface.MONOSPACE);
        hexView.setGravity(Gravity.CENTER_VERTICAL);
        hexView.setPadding(0, 0, dp(8), 0);
        row.addView(hexView);

        row.addView(dotView, new LinearLayout.LayoutParams(dp(24), dp(24)));

        TextView chev = new TextView(this);
        chev.setText("›");
        chev.setTextColor(COLOR_SUB);
        chev.setTextSize(18f);
        chev.setGravity(Gravity.CENTER_VERTICAL);
        chev.setPadding(dp(6), 0, 0, 0);
        row.addView(chev);

        parent.addView(row);
    }

    private TextView makeAngleBtn(String label, final int angleDeg) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(8), dp(8), dp(8), dp(8));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                draftConfig = draftConfig.toBuilder().bgGradientAngle(angleDeg).build();
                syncUiFromConfig();
            }
        });
        return tv;
    }

    private TextView makeBlurBtn(String label, final int radius) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(8), dp(8), dp(8), dp(8));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                draftConfig = draftConfig.toBuilder().bgBlurEnabled(true).bgBlurRadius(radius).build();
                syncUiFromConfig();
            }
        });
        return tv;
    }

    private void styleSegPill(TextView tv, boolean active) {
        if (tv == null) return;
        tv.setTextColor(active ? COLOR_TEXT : COLOR_SUB);
        tv.setBackground(pillDrawable(active ? COLOR_ACCENT : BG_CARD_ALT, dp(12)));
    }

    private GradientDrawable colorDotDrawable(int color) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(color);
        gd.setStroke(dp(1), 0x55FFFFFF);
        return gd;
    }

    private static String formatHex(int color) {
        return String.format(Locale.US, "#%06X", color & 0xFFFFFF);
    }

    private static String formatBgSummary(RearConfig c) {
        if (RearConfig.BG_TYPE_GRADIENT.equals(c.bgType)) return "渐变背景";
        if (RearConfig.BG_TYPE_STORY.equals(c.bgType)) return c.bgBlurEnabled ? "故事背景 · 模糊" : "故事背景";
        if (RearConfig.BG_TYPE_IMAGE.equals(c.bgType)) return c.bgBlurEnabled ? "图片 · 模糊" : "自定义图片";
        if (RearConfig.BG_TYPE_VIDEO.equals(c.bgType)) return "自定义视频";
        return "纯色 " + formatHex(c.bgColor);
    }

    private static String formatBadgeSummary(RearConfig c) {
        if (c.badgeNameEnabled && c.badgeTimeEnabled) return "名字 + 时间";
        if (c.badgeNameEnabled) return "仅名字框";
        if (c.badgeTimeEnabled) return "仅时间框";
        return "已关闭";
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    /**
     * Live mirror of the real rear-screen GL renderer (zero duplicate Live2D rendering),
     * framed with the exact Xiaomi rear-camera phone shell mask (assets/rear_frame_mask.png).
     */
    private static final class PreviewFrame extends LinearLayout {
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float outerLeft;
        private float outerRight;
        private float outerBottom;
        private float outerRadius;
        private float arcTop;

        PreviewFrame(Context context) {
            super(context);
            borderPaint.setColor(BG_PAGE);
            setWillNotDraw(false);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            RealRearPreviewCard card = (RealRearPreviewCard) getChildAt(0);
            int border = getPaddingBottom();
            outerLeft = card.getLeft() - border;
            outerRight = card.getRight() + border;
            outerBottom = card.getBottom() + border;
            outerRadius = card.cornerRadius() + border;
            arcTop = outerBottom - outerRadius;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            // The upper corners and side gutters are opaque down to the start of the lower arc.
            canvas.drawRect(0, 0, getWidth(), arcTop, borderPaint);
            canvas.drawRoundRect(outerLeft, arcTop - outerRadius, outerRight, outerBottom,
                    outerRadius, outerRadius, borderPaint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() != MotionEvent.ACTION_DOWN) return true;
            float y = event.getY();
            if (y <= arcTop) return true;
            float x = event.getX();
            float dx = Math.max(0f, Math.max(outerLeft + outerRadius - x,
                    x - (outerRight - outerRadius)));
            float dy = y - arcTop;
            return dx * dx + dy * dy <= outerRadius * outerRadius;
        }
    }

    private static final class CameraOverlayView extends View {
        private static final float LENS_X = 135f;
        private static final float TOP_LENS_Y = 135.5f;
        private static final float BOTTOM_LENS_Y = 380.5f;
        private static final float LENS_RADIUS = 105f;

        private final Bitmap bitmap;
        private final BitmapShader shader;
        private final android.graphics.Matrix shaderMatrix = new android.graphics.Matrix();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private float scaleX;
        private float scaleY;
        private float radius;

        CameraOverlayView(Context context, Bitmap bitmap) {
            super(context);
            this.bitmap = bitmap;
            // The circular outline supplies the alpha, including over pinholes in the source.
            bitmap.setHasAlpha(false);
            shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            paint.setShader(shader);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            scaleX = (float) w / bitmap.getWidth();
            scaleY = (float) h / bitmap.getHeight();
            radius = LENS_RADIUS * Math.min(scaleX, scaleY);
            shaderMatrix.setScale(scaleX, scaleY);
            shader.setLocalMatrix(shaderMatrix);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawCircle(LENS_X * scaleX, TOP_LENS_Y * scaleY, radius, paint);
            canvas.drawCircle(LENS_X * scaleX, BOTTOM_LENS_Y * scaleY, radius, paint);
        }
    }

    private static final class RealRearPreviewCard extends FrameLayout implements TextureView.SurfaceTextureListener {
        interface FramingGestureListener {
            void onFramingChanged(float scaleMul, float ox, float oy);
            void onFramingReset();
        }

        // Default rear-screen aspect ratio (904x572) with cameras-only overlay from reference image
        private static final float DEFAULT_ASPECT_H_OVER_W = 572f / 904f;

        private float screenAspectHOverW = DEFAULT_ASPECT_H_OVER_W;
        private CameraOverlayView cameraOverlayView;
        private final TextureView mirrorView;
        private final android.graphics.Matrix mirrorTransform = new android.graphics.Matrix();
        private final android.graphics.Matrix inverseMirrorTransform = new android.graphics.Matrix();
        private final float[] mirrorTouchPoint = new float[2];
        private boolean mirrorActive;
        private long lastMirrorFrameAt;
        private long mirrorRetryDelay = 2_000L;
        private final FramingGestureListener gestureListener;
        private final ScaleGestureDetector scaleDetector;
        private final GestureDetector doubleTapDetector;

        private Surface activeMirrorSurface;
        private boolean framingMode = false;
        private float curScale = 1.0f;
        private float curOx = 0.0f;
        private float curOy = 0.0f;
        private float downTouchX = 0f;
        private float downTouchY = 0f;
        private long downTouchTime = 0L;
        private float lastTouchX = 0f;
        private float lastTouchY = 0f;
        private boolean touchTracking = false;
        private boolean dragging = false;
        private float dragSlopPx;
        private boolean mirrorTouchActive;

        RealRearPreviewCard(Context context, FramingGestureListener listener) {
            super(context);
            this.gestureListener = listener;
            float d = context.getResources().getDisplayMetrics().density;
            this.dragSlopPx = Math.max(android.view.ViewConfiguration.get(context).getScaledTouchSlop(), 14f * d);
            setBackgroundColor(0xFF000000);
            setClipToOutline(true);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    float radius = cornerRadius();
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                }
            });

            mirrorView = new TextureView(context);
            mirrorView.setOpaque(true);
            mirrorView.setSurfaceTextureListener(this);
            addView(mirrorView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            try (InputStream is = context.getAssets().open("rear_cameras_overlay.png")) {
                Bitmap maskBmp = BitmapFactory.decodeStream(is);
                if (maskBmp != null) {
                    cameraOverlayView = new CameraOverlayView(context, maskBmp);
                    addView(cameraOverlayView,
                            new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                }
            } catch (Throwable ignored) {}

            scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override
                public boolean onScale(ScaleGestureDetector detector) {
                    if (!framingMode || gestureListener == null) return false;
                    float next = Math.max(RearConfig.MIN_SCALE,
                            Math.min(RearConfig.MAX_SCALE, curScale * detector.getScaleFactor()));
                    curScale = Math.round(next * 100f) / 100f;
                    gestureListener.onFramingChanged(curScale, curOx, curOy);
                    return true;
                }
            });

            doubleTapDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDoubleTap(MotionEvent e) {
                    if (framingMode && gestureListener != null) {
                        touchTracking = false;
                        dragging = false;
                        gestureListener.onFramingReset();
                        return true;
                    }
                    return false;
                }
            });
        }

        void setRearDimensions(int rw, int rh) {
            if (rw <= 0 || rh <= 0) return;
            float nextAspect = Math.max(0.35f, Math.min(2.0f, (float) rh / (float) rw));
            if (cameraOverlayView != null) {
                boolean isLegacy17ProAspect = Math.abs(nextAspect - DEFAULT_ASPECT_H_OVER_W) < 0.03f;
                cameraOverlayView.setVisibility(isLegacy17ProAspect ? View.VISIBLE : View.GONE);
            }
            if (Math.abs(nextAspect - screenAspectHOverW) > 0.005f) {
                screenAspectHOverW = nextAspect;
                requestLayout();
            }
        }

        void setMirrorActive(boolean active) {
            if (mirrorActive == active) return;
            mirrorActive = active;
            if (active) {
                refreshMirrorSurface();
                scheduleMirrorCheck();
            } else {
                removeCallbacks(checkMirrorFrames);
                cancelMirrorTouch();
                sendMirrorSurface(null, 0, 0);
            }
        }

        private final Runnable checkMirrorFrames = this::checkMirrorFrames;

        private void scheduleMirrorCheck() {
            removeCallbacks(checkMirrorFrames);
            mirrorRetryDelay = 2_000L;
            lastMirrorFrameAt = android.os.SystemClock.uptimeMillis();
            if (mirrorActive && activeMirrorSurface != null) postDelayed(checkMirrorFrames, mirrorRetryDelay);
        }

        private void checkMirrorFrames() {
            if (!mirrorActive || activeMirrorSurface == null || !isAttachedToWindow()) return;
            if (isShown() && getWindowVisibility() == View.VISIBLE
                    && android.os.SystemClock.uptimeMillis() - lastMirrorFrameAt >= 2_000L) {
                refreshMirrorSurface();
                mirrorRetryDelay = Math.min(8_000L, mirrorRetryDelay * 2L);
            }
            postDelayed(checkMirrorFrames, mirrorRetryDelay);
        }

        private void refreshMirrorSurface() {
            if (mirrorActive && activeMirrorSurface != null && activeMirrorSurface.isValid()) {
                sendMirrorSurface(activeMirrorSurface, mirrorView.getWidth(), mirrorView.getHeight());
            }
        }

        private void sendMirrorSurface(Surface surface, int w, int h) {
            SurfaceTexture texture = mirrorView.getSurfaceTexture();
            if (surface != null && texture != null && w > 0 && h > 0) {
                texture.setDefaultBufferSize(w, h);
            }
            try {
                Intent i = new Intent(RearConfigProvider.ACTION_PREVIEW_SURFACE);
                i.setPackage(RearConfigProvider.HOST);
                if (surface != null) {
                    i.putExtra("surface", surface);
                }
                i.putExtra("width", w);
                i.putExtra("height", h);
                getContext().sendBroadcast(i);
            } catch (Throwable ignored) {}
        }

        @Override
        public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
            if (activeMirrorSurface != null) {
                try { activeMirrorSurface.release(); } catch (Throwable ignored) {}
            }
            activeMirrorSurface = new Surface(st);
            if (mirrorActive) sendMirrorSurface(activeMirrorSurface, width, height);
            scheduleMirrorCheck();
        }

        @Override
        public void onSurfaceTextureSizeChanged(SurfaceTexture st, int width, int height) {
            if (mirrorActive && activeMirrorSurface != null && activeMirrorSurface.isValid()) {
                sendMirrorSurface(activeMirrorSurface, width, height);
            }
        }

        @Override
        public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
            removeCallbacks(checkMirrorFrames);
            sendMirrorSurface(null, 0, 0);
            if (activeMirrorSurface != null) {
                try { activeMirrorSurface.release(); } catch (Throwable ignored) {}
                activeMirrorSurface = null;
            }
            return true;
        }

        @Override
        public void onSurfaceTextureUpdated(SurfaceTexture st) {
            lastMirrorFrameAt = android.os.SystemClock.uptimeMillis();
            mirrorRetryDelay = 2_000L;
        }

        void setFramingMode(boolean enabled) {
            if (framingMode == enabled) return;
            cancelMirrorTouch();
            dragging = false;
            framingMode = enabled;
            setContentDescription(enabled ? "构图编辑预览" : "角色互动预览");
        }

        void syncFramingState(float scale, float ox, float oy) {
            this.curScale = scale;
            this.curOx = ox;
            this.curOy = oy;
        }

        void updateBadge(String charName) {
            // Host rear-screen mirror renders live badges directly
        }

        void release() {
            removeCallbacks(checkMirrorFrames);
            sendMirrorSurface(null, 0, 0);
            if (activeMirrorSurface != null) {
                try { activeMirrorSurface.release(); } catch (Throwable ignored) {}
                activeMirrorSurface = null;
            }
        }

        private void cancelMirrorTouch() {
            if (!mirrorTouchActive) return;
            mirrorTouchActive = false;
            sendMirrorTouch(0f, 0f, MotionEvent.ACTION_CANCEL, android.os.SystemClock.uptimeMillis());
        }

        private void sendMirrorTouch(float nx, float ny, int action, long eventTime) {
            Intent intent = new Intent(RearConfigProvider.ACTION_PREVIEW_TOUCH);
            intent.setPackage(RearConfigProvider.HOST);
            intent.putExtra("nx", nx);
            intent.putExtra("ny", ny);
            intent.putExtra("action", action);
            intent.putExtra("eventTime", eventTime);
            getContext().sendBroadcast(intent);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            return true;
        }

        private float cornerRadius() {
            return getHeight() * 0.165f;
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                float radius = cornerRadius();
                float x = event.getX();
                float y = event.getY();
                float dx = Math.max(0f, Math.max(radius - x, x - (getWidth() - radius)));
                float dy = Math.max(0f, Math.max(radius - y, y - (getHeight() - radius)));
                if (dx * dx + dy * dy > radius * radius) return false;
            }
            return super.dispatchTouchEvent(event);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (!framingMode) {
                if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
                    action = MotionEvent.ACTION_CANCEL;
                }
                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE
                        || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    if (action == MotionEvent.ACTION_DOWN) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    int width = mirrorView.getWidth();
                    int height = mirrorView.getHeight();
                    if (width == 0 || height == 0) return true;
                    mirrorView.getTransform(mirrorTransform);
                    if (!mirrorTransform.invert(inverseMirrorTransform)) return true;
                    mirrorTouchPoint[0] = event.getX() - mirrorView.getLeft();
                    mirrorTouchPoint[1] = event.getY() - mirrorView.getTop();
                    inverseMirrorTransform.mapPoints(mirrorTouchPoint);
                    float nx = Math.max(0f, Math.min(1f, mirrorTouchPoint[0] / width));
                    float ny = Math.max(0f, Math.min(1f, mirrorTouchPoint[1] / height));
                    if (action == MotionEvent.ACTION_DOWN) mirrorTouchActive = true;
                    if (!mirrorTouchActive) return true;
                    sendMirrorTouch(nx, ny, action, event.getEventTime());
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        mirrorTouchActive = false;
                    }
                }
                return true;
            }
            getParent().requestDisallowInterceptTouchEvent(true);
            doubleTapDetector.onTouchEvent(event);
            scaleDetector.onTouchEvent(event);

            if (action == MotionEvent.ACTION_DOWN) {
                downTouchX = event.getX();
                downTouchY = event.getY();
                downTouchTime = event.getEventTime();
                lastTouchX = downTouchX;
                lastTouchY = downTouchY;
                touchTracking = true;
                dragging = false;
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (touchTracking && !scaleDetector.isInProgress() && event.getPointerCount() == 1) {
                    float curX = event.getX();
                    float curY = event.getY();
                    if (!dragging) {
                        float dist = (float) Math.hypot(curX - downTouchX, curY - downTouchY);
                        long elapsed = Math.max(0L, event.getEventTime() - downTouchTime);
                        // Prevent short single/double taps from being misclassified as drags
                        float requiredSlop = elapsed < 110L ? dragSlopPx * 2.2f : dragSlopPx;
                        if (dist > requiredSlop) {
                            dragging = true;
                            lastTouchX = curX;
                            lastTouchY = curY;
                        }
                        return true;
                    }
                    float dx = curX - lastTouchX;
                    float dy = curY - lastTouchY;
                    lastTouchX = curX;
                    lastTouchY = curY;
                    float h = Math.max(1f, mirrorView.getHeight());
                    curOx = Math.max(RearConfig.MIN_OFFSET_X,
                            Math.min(RearConfig.MAX_OFFSET_X, curOx + (dx / h) * 2.0f));
                    curOy = Math.max(RearConfig.MIN_OFFSET_Y,
                            Math.min(RearConfig.MAX_OFFSET_Y, curOy - (dy / h) * 2.0f));
                    if (gestureListener != null) {
                        gestureListener.onFramingChanged(curScale, curOx, curOy);
                    }
                }
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                touchTracking = false;
                dragging = false;
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                touchTracking = false;
                dragging = false;
            }
            return true;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w = MeasureSpec.getSize(widthMeasureSpec);
            int h = Math.round(w * screenAspectHOverW);
            int hSpec = MeasureSpec.makeMeasureSpec(Math.max(100, h), MeasureSpec.EXACTLY);
            super.onMeasure(widthMeasureSpec, hSpec);
        }
    }



    /**
     * HyperOS circular color swatch dot with blue outer selection ring.
     */
    private static final class ColorSwatchView extends View {
        final int color;
        private boolean selected;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;

        ColorSwatchView(Context context, int color) {
            super(context);
            this.color = color;
            this.density = context.getResources().getDisplayMetrics().density;
            ring.setStyle(Paint.Style.STROKE);
        }

        void setSelectedSwatch(boolean sel) {
            if (this.selected == sel) return;
            this.selected = sel;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float outerR = Math.min(cx, cy) - 2 * density;
            float innerR = outerR - 4.5f * density;

            fill.setColor(color);
            canvas.drawCircle(cx, cy, innerR, fill);

            // Subtle inner border so #000000 OLED black swatch remains visible on dark card
            ring.setColor(0x44FFFFFF);
            ring.setStrokeWidth(1 * density);
            canvas.drawCircle(cx, cy, innerR, ring);

            if (selected) {
                ring.setColor(COLOR_ACCENT);
                ring.setStrokeWidth(2.5f * density);
                canvas.drawCircle(cx, cy, outerR, ring);
            }
        }
    }

    /**
     * Rainbow-ring custom color picker swatch button.
     */
    private static final class CustomColorSwatchView extends View {
        private int currentColor = 0xFF3B82F6;
        private boolean selected = false;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;

        CustomColorSwatchView(Context context) {
            super(context);
            this.density = context.getResources().getDisplayMetrics().density;
            ring.setStyle(Paint.Style.STROKE);
            textPaint.setColor(0xFFFFFFFF);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(15f * density);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        }

        void setState(int color, boolean sel) {
            if (currentColor == color && selected == sel) return;
            currentColor = color;
            selected = sel;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float outerR = Math.min(cx, cy) - 2 * density;
            float innerR = outerR - 4.5f * density;

            fill.setColor(selected ? currentColor : 0xFF2C2C2E);
            canvas.drawCircle(cx, cy, innerR, fill);

            ring.setShader(new SweepGradient(cx, cy,
                    new int[]{0xFFFF5F6D, 0xFFFFC371, 0xFF4ADE80, 0xFF38BDF8, 0xFFA855F7, 0xFFFF5F6D},
                    null));
            ring.setStrokeWidth((selected ? 2.8f : 2.0f) * density);
            canvas.drawCircle(cx, cy, selected ? outerR : innerR, ring);
            ring.setShader(null);

            if (!selected) {
                Paint.FontMetrics fm = textPaint.getFontMetrics();
                canvas.drawText("+", cx, cy - (fm.ascent + fm.descent) * 0.5f, textPaint);
            }
        }
    }

    /**
     * HyperOS animated pill switch toggle.
     */
    private static final class HyperToggle extends View {
        interface OnCheckedChangeListener {
            void onCheckedChanged(boolean checked);
        }

        private final float dpVal;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF track = new RectF();
        private boolean checked = false;
        private float thumbFraction = 0f;
        private ValueAnimator anim;
        private OnCheckedChangeListener listener;

        HyperToggle(Context context, float dpVal) {
            super(context);
            this.dpVal = dpVal;
        }

        void setOnCheckedChangeListener(OnCheckedChangeListener l) {
            this.listener = l;
        }

        void setChecked(boolean c) {
            if (this.checked == c && (anim == null || !anim.isRunning())) {
                thumbFraction = c ? 1f : 0f;
                return;
            }
            this.checked = c;
            if (anim != null) anim.cancel();
            thumbFraction = c ? 1f : 0f;
            invalidate();
        }

        void toggle() {
            checked = !checked;
            animateThumb(checked ? 1f : 0f);
            if (listener != null) {
                listener.onCheckedChanged(checked);
            }
        }

        private void animateThumb(float target) {
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(thumbFraction, target);
            anim.setDuration(150L);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    thumbFraction = (Float) animation.getAnimatedValue();
                    invalidate();
                }
            });
            anim.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float r = h * 0.5f;
            track.set(0, 0, w, h);
            paint.setColor(blendColor(0xFF3A3A3C, COLOR_ACCENT, thumbFraction));
            canvas.drawRoundRect(track, r, r, paint);

            float knobR = r - 3 * dpVal;
            float kx = r + (w - 2f * r) * thumbFraction;
            paint.setColor(COLOR_TEXT);
            canvas.drawCircle(kx, r, knobR, paint);
        }

        private static int blendColor(int c0, int c1, float t) {
            int r = Math.round(Color.red(c0) + (Color.red(c1) - Color.red(c0)) * t);
            int g = Math.round(Color.green(c0) + (Color.green(c1) - Color.green(c0)) * t);
            int b = Math.round(Color.blue(c0) + (Color.blue(c1) - Color.blue(c0)) * t);
            return Color.rgb(r, g, b);
        }
    }
}
