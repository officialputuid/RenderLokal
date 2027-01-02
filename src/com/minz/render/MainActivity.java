package com.minz.render;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.AbsListView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** RenderLokal v4.0: render paket ZIP 2D/3D di HP pakai hardware encoder. Pilihan pengguna hanya resolusi + frame rate. */
public class MainActivity extends Activity {
    private SelectField spRes, spFps;
    private interface OnSelectedListener { void onSelected(int pos); }
    private TextView tvStatus, tvPackage, tvEta, tvBanner, tvLogState, tvDevice;
    private ListView logList;
    private ArrayAdapter<String> logAdapter;
    private final ArrayList<String> logLines = new ArrayList<String>();
    private final ArrayList<String> pendingLog = new ArrayList<String>();
    private final Handler logHandler = new Handler(Looper.getMainLooper());
    private boolean logFlushScheduled = false;
    private static final int MAX_LOG_LINES = 1000;
    private volatile boolean logStickBottom = true;
    private volatile boolean logTouching = false;
    private volatile boolean logScrolling = false;
    private LinearLayout rowOpenShare;
    private final Runnable logAutoScroll = new Runnable() {
        public void run() {
            if (logList == null || logAdapter == null) return;
            int n = logAdapter.getCount();
            if (n == 0 || !logStickBottom || logTouching) return;
            logList.setSelection(n - 1);
        }
    };
    private final Runnable logFlush = new Runnable() {
        public void run() {
            // Selama pengguna menggeser/fling log, tunda update baris supaya scroll mulus.
            if (logTouching || logScrolling) {
                synchronized (pendingLog) { logFlushScheduled = false; }
                return;
            }
            synchronized (pendingLog) {
                logFlushScheduled = false;
                if (pendingLog.isEmpty()) return;
                logLines.addAll(pendingLog);
                pendingLog.clear();
            }
            int overflow = logLines.size() - MAX_LOG_LINES;
            if (overflow > 0) logLines.subList(0, overflow).clear();
            if (logAdapter != null) logAdapter.notifyDataSetChanged();
            if (logList != null && logAdapter != null && logAdapter.getCount() > 0
                    && logStickBottom && !logTouching) {
                logList.removeCallbacks(logAutoScroll);
                logList.postDelayed(logAutoScroll, 16);
            }
        }
    };
    private void scheduleLogFlush(long delay) {
        boolean post;
        synchronized (pendingLog) {
            post = !pendingLog.isEmpty() && !logFlushScheduled;
            if (post) logFlushScheduled = true;
        }
        if (post) logHandler.postDelayed(logFlush, delay);
    }
    private ProgressBar pb;
    private Button btnCancel, btnOpen, btnShare, btnImport, btnRenderPkg, btnLang;
    private ImageButton btnCheckUpdate, btnClearLog, btnThemeAuto, btnThemeLight, btnThemeDark;
    private LinearLayout themeSeg;
    private FrameLayout previewFrame;
    private static volatile boolean cancelled;
    private static MainActivity instance;
    private long renderStartMs;
    private long lastNotifMs;
    private volatile boolean rendering;
    private Uri lastUri;
    private File lastFile, lastLogFile;
    private File pkgDir;
    private JSONObject pkgManifest;
    private final StringBuilder logBuf = new StringBuilder();
    private static final int REQ_ZIP = 42;
    private RenderWebView web3d;
    private final JsBridge bridge3d = new JsBridge();
    private volatile CountDownLatch latch3d;
    private volatile String frame3dData, error3d;
    private volatile CountDownLatch pageLatch3d;
    private volatile String stage3d = "belum mulai";
    private volatile File webRoot3d;
    private static final String WEB_ORIGIN_3D = "https://renderlokal.local";
    private final AtomicInteger seq3d = new AtomicInteger();

    private String[] ressLabels() {
        String fast = tr("cepat", "fast");
        return new String[]{"720 x 1280 (portrait, " + fast + ")", "1080 x 1920 (portrait, Full HD)",
            "1280 x 720 (landscape, " + fast + ")", "1920 x 1080 (landscape, Full HD)"};
    }
    private static final int[] RES_W = {720, 1080, 1280, 1920};
    private static final int[] RES_H = {1280, 1920, 720, 1080};
    private static final String[] FPSS = {"24 fps", "30 fps", "60 fps"};
    // Versi satu sumber: version.json -> build.sh membuat BuildInfo.java.
    static final int VERSION_CODE = BuildInfo.VERSION_CODE;
    static final String VERSION_NAME = BuildInfo.VERSION_NAME;
    static final String UPDATE_VERSION_URL =
        "https://raw.githubusercontent.com/officialputuid/RenderLokal/main/version.json";
    // Ping statistik anonim (maks 1x/hari): hanya UUID acak lokal + versi.
    // Ganti ABE_SUBDOMAIN dengan subdomain Cloudflare pemilik sebelum rilis;
    // selama placeholder, tidak ada yang dikirim. Lihat cloudflare-worker/.
    static final String STATS_URL =
        "https://renderlokal-stats.minz-airdrop.workers.dev/ping";

    // Material You: tema (auto/light/dark) + bahasa (default EN, bisa switch ID)
    // disimpan di SharedPreferences dan dipilih lewat ikon di top bar.
    private static final String PREF_NAME = "renderlokal";
    private static final String KEY_THEME = "theme_mode";
    private static final String KEY_LANG = "lang";
    private boolean dark, en;
    private String themeMode = "auto", langCode = "en";
    // Nama field lama dipertahankan supaya kode render/log tetap jalan.
    private int cBg, cSurface, cSurface2, cText, cMuted, cAccent, cLogBg, cLogText, cBorder, cGreen;
    // Peran warna Material 3 (dynamic color Android 12+, fallback seed brand).
    private int cPrimary, cOnPrimary, cPrimaryContainer, cOnPrimaryContainer,
        cSecContainer, cOnSecContainer, cTertiary, cOnTertiary,
        cContainerLow, cContainer, cContainerHigh, cContainerHighest, cContainerLowest,
        cOutline, cOutlineVariant,
        cErrorContainer, cOnErrorContainer, cSuccessContainer, cOnSuccessContainer;

    private String tr(String id, String enText) { return en ? enText : id; }

    private void initThemeLang() {
        SharedPreferences sp = getSharedPreferences(PREF_NAME, MODE_PRIVATE);
        themeMode = sp.getString(KEY_THEME, "auto");
        if (!"light".equals(themeMode) && !"dark".equals(themeMode) && !"auto".equals(themeMode))
            themeMode = "auto";
        langCode = sp.getString(KEY_LANG, "en");
        if (!"id".equals(langCode)) langCode = "en";
        en = !"id".equals(langCode);
        int night = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        boolean sysDark = night == Configuration.UI_MODE_NIGHT_YES;
        dark = "dark".equals(themeMode) || ("auto".equals(themeMode) && sysDark);
        buildScheme();
    }

    private Integer sysColor(String name) {
        try {
            int id = getResources().getIdentifier(name, "color", "android");
            if (id != 0) return getResources().getColor(id);
        } catch (Exception ignored) {}
        return null;
    }

    private static int blend(int a, int b, float t) {
        if (t <= 0f) return a;
        if (t >= 1f) return b;
        float u = 1f - t;
        return Color.rgb(
            Math.round(Color.red(a) * u + Color.red(b) * t),
            Math.round(Color.green(a) * u + Color.green(b) * t),
            Math.round(Color.blue(a) * u + Color.blue(b) * t));
    }
    private static int withAlpha(int c, float a) {
        return Color.argb(Math.round(a * 255), Color.red(c), Color.green(c), Color.blue(c));
    }
    private static double relLum(int c) {
        double r = Color.red(c) / 255.0, g = Color.green(c) / 255.0, b = Color.blue(c) / 255.0;
        r = r <= 0.03928 ? r / 12.92 : Math.pow((r + 0.055) / 1.055, 2.4);
        g = g <= 0.03928 ? g / 12.92 : Math.pow((g + 0.055) / 1.055, 2.4);
        b = b <= 0.03928 ? b / 12.92 : Math.pow((b + 0.055) / 1.055, 2.4);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }
    /** Geser warna seed ke rentang tonal yang aman untuk filled button. */
    private static int toneFill(int seed, boolean darkMode) {
        double l = relLum(seed);
        if (darkMode) {
            if (l < 0.5) seed = blend(seed, Color.WHITE,
                (float) Math.min(0.86, (0.5 - l) / Math.max(0.2, 1.0 - l) * 0.95));
        } else if (l > 0.2) {
            seed = blend(seed, Color.rgb(20, 12, 8),
                (float) Math.min(0.82, (l - 0.2) / l * 1.15));
        }
        return seed;
    }
    /** Palet Material You: dynamic color wallpaper di Android 12+, fallback oranye brand. */
    private void buildScheme() {
        int sp = Color.rgb(196, 92, 30);
        int ss = Color.rgb(122, 92, 70);
        int st = Color.rgb(52, 112, 92);
        if (Build.VERSION.SDK_INT >= 31) {
            Integer d1 = sysColor("system_accent1_500");
            Integer d2 = sysColor("system_accent2_500");
            Integer d3 = sysColor("system_accent3_500");
            if (d1 != null) sp = d1;
            if (d2 != null) ss = d2;
            if (d3 != null) st = d3;
        }
        int neutral = blend(sp, Color.rgb(128, 122, 116), 0.62f);
        int primary = toneFill(sp, dark);
        int secondary = toneFill(ss, dark);
        int tertiary = toneFill(st, dark);
        cPrimary = primary;
        cOnPrimary = relLum(primary) > 0.42 ? Color.rgb(32, 24, 16) : Color.WHITE;
        cAccent = primary;
        cGreen = primary;
        cTertiary = tertiary;
        cOnTertiary = relLum(tertiary) > 0.42 ? Color.rgb(24, 30, 24) : Color.WHITE;
        if (!dark) {
            int base = blend(Color.rgb(255, 250, 246), neutral, 0.07f);
            cBg = base;
            cContainerLowest = blend(Color.WHITE, neutral, 0.02f);
            cContainerLow = blend(base, neutral, 0.05f);
            cContainer = blend(base, neutral, 0.09f);
            cContainerHigh = blend(base, neutral, 0.13f);
            cContainerHighest = blend(base, neutral, 0.18f);
            cText = blend(Color.rgb(32, 27, 23), sp, 0.10f);
            cMuted = blend(Color.rgb(92, 82, 75), sp, 0.10f);
            cOutline = blend(Color.rgb(138, 124, 114), sp, 0.08f);
            cOutlineVariant = blend(Color.rgb(218, 205, 196), sp, 0.10f);
            cPrimaryContainer = blend(sp, Color.WHITE, 0.80f);
            cOnPrimaryContainer = blend(sp, Color.rgb(20, 10, 4), 0.72f);
            cSecContainer = blend(ss, Color.WHITE, 0.78f);
            cOnSecContainer = blend(ss, Color.rgb(20, 12, 8), 0.68f);
            cErrorContainer = Color.rgb(255, 218, 214);
            cOnErrorContainer = Color.rgb(65, 0, 2);
            int succ = Color.rgb(46, 125, 70);
            cSuccessContainer = blend(succ, Color.WHITE, 0.80f);
            cOnSuccessContainer = blend(succ, Color.rgb(4, 20, 10), 0.72f);
        } else {
            int base = blend(Color.rgb(22, 18, 15), neutral, 0.07f);
            cBg = base;
            cContainerLowest = blend(Color.rgb(15, 12, 10), neutral, 0.05f);
            cContainerLow = blend(base, Color.WHITE, 0.04f);
            cContainer = blend(base, Color.WHITE, 0.07f);
            cContainerHigh = blend(base, Color.WHITE, 0.10f);
            cContainerHighest = blend(base, Color.WHITE, 0.15f);
            cText = blend(Color.rgb(242, 230, 222), sp, 0.05f);
            cMuted = blend(Color.rgb(208, 192, 182), sp, 0.06f);
            cOutline = blend(Color.rgb(155, 140, 130), sp, 0.06f);
            cOutlineVariant = blend(Color.rgb(78, 68, 62), sp, 0.06f);
            cPrimaryContainer = blend(primary, Color.rgb(18, 10, 6), 0.66f);
            cOnPrimaryContainer = blend(sp, Color.WHITE, 0.82f);
            cSecContainer = blend(secondary, Color.rgb(18, 12, 8), 0.68f);
            cOnSecContainer = blend(ss, Color.WHITE, 0.80f);
            cErrorContainer = Color.rgb(147, 0, 10);
            cOnErrorContainer = Color.rgb(255, 218, 214);
            int succ = Color.rgb(120, 200, 140);
            cSuccessContainer = blend(succ, Color.rgb(10, 20, 12), 0.70f);
            cOnSuccessContainer = blend(succ, Color.WHITE, 0.45f);
        }
        // Alias untuk kode lama (log, status, dsb).
        cSurface = cContainerHigh;
        cSurface2 = cContainerLowest;
        cLogBg = cContainerLowest;
        cLogText = cText;
        cBorder = cOutlineVariant;
    }

    @Override protected void onCreate(Bundle b) {
        initThemeLang();
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar
                      : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(b);
        // Satu layar tetap: hanya panel log yang scroll internal, jadi tampilan
        // tidak bergeser saat log bertambah.
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(12);
        root.setPadding(pad, dp(8), pad, dp(6));
        root.setBackgroundColor(cBg);

        // ---------- Top bar: brand, tema (ikon saja), bahasa ----------
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        logo.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        logo.setBackground(rounded(cPrimaryContainer, 11));
        int logoPad = dp(4);
        logo.setPadding(logoPad, logoPad, logoPad, logoPad);
        top.addView(logo, new LinearLayout.LayoutParams(dp(32), dp(32)));

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.VERTICAL);
        brand.setPadding(dp(8), 0, 0, 0);
        TextView h = tv("RenderLokal", 18, cText, true);
        h.setPadding(0, 0, 0, 0);
        h.setIncludeFontPadding(false);
        brand.addView(h);
        TextView ver = tv("v" + VERSION_NAME, 11, cMuted, false);
        ver.setPadding(0, dp(1), 0, 0);
        ver.setIncludeFontPadding(false);
        brand.addView(ver);
        top.addView(brand, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        themeSeg = buildThemeSwitch();
        top.addView(themeSeg);

        btnLang = new Button(this);
        btnLang.setText(en ? "EN" : "ID");
        btnLang.setContentDescription(en
            ? tr("Ganti bahasa ke Indonesia", "Switch language to Indonesian")
            : tr("Ganti bahasa ke Inggris", "Switch language to English"));
        btnLang.setTextSize(12);
        btnLang.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnLang.setTextColor(cOnSecContainer);
        btnLang.setAllCaps(false);
        btnLang.setPadding(0, 0, 0, 0);
        btnLang.setMinWidth(0); btnLang.setMinimumWidth(0);
        btnLang.setMinHeight(0); btnLang.setMinimumHeight(0);
        btnLang.setStateListAnimator(null);
        btnLang.setIncludeFontPadding(false);
        btnLang.setBackground(ripple(cSecContainer, withAlpha(cOnSecContainer, 0.16f), 999, 0, 0));
        btnLang.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { toggleLanguage(); }
        });
        LinearLayout.LayoutParams langLp = new LinearLayout.LayoutParams(dp(42), dp(32));
        langLp.setMargins(dp(6), 0, 0, 0);
        top.addView(btnLang, langLp);

        // Cek update (ikon refresh) di sebelah switch bahasa.
        btnCheckUpdate = iconBtn(R.drawable.ic_refresh, cOnSecContainer, cSecContainer,
            tr("Cek update", "Check for updates"), 32);
        btnCheckUpdate.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { checkForUpdate(true); }
        });
        LinearLayout.LayoutParams updLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        updLp.setMargins(dp(4), 0, 0, 0);
        top.addView(btnCheckUpdate, updLp);
        root.addView(top);

        // ---------- Impor paket (filled tonal) ----------
        btnImport = materialBtn(tr("Impor paket ZIP", "Import ZIP package"),
            R.drawable.ic_upload_file, cSecContainer, cOnSecContainer, false, 46);
        btnImport.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { pickZip(); }
        });
        root.addView(btnImport);

        tvPackage = tv(tr("Belum ada paket terimpor.", "No package imported yet."), 12, cMuted, false);
        tvPackage.setMinLines(2);
        tvPackage.setMaxLines(2);
        tvPackage.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tvPackage.setLineSpacing(0, 1.08f);
        tvPackage.setPadding(dp(4), dp(5), dp(4), 0);
        root.addView(tvPackage);

        // ---------- Info GPU & hardware encoder perangkat ----------
        tvDevice = tv(tr("GPU: mendeteksi...", "GPU: detecting..."), 11, cMuted, false);
        tvDevice.setLineSpacing(0, 1.12f);
        tvDevice.setPadding(dp(10), dp(7), dp(10), dp(7));
        tvDevice.setBackground(rounded(cContainerLow, 14));
        LinearLayout.LayoutParams devLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        devLp.setMargins(0, dp(6), 0, 0);
        tvDevice.setLayoutParams(devLp);
        root.addView(tvDevice);

        // ---------- Pratinjau dalam frame rounded ----------
        previewFrame = new FrameLayout(this);
        previewFrame.setBackground(roundedStroke(cContainerLow, 20, 1, cOutlineVariant));
        previewFrame.setPadding(dp(6), dp(6), dp(6), dp(6));
        LinearLayout.LayoutParams pfLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pfLp.setMargins(0, dp(6), 0, 0);
        previewFrame.setLayoutParams(pfLp);
        web3d = new RenderWebView(this);
        web3d.setBackground(rounded(cLogBg, 14));
        web3d.setClipToOutline(true);
        setupWeb3d();
        previewFrame.addView(web3d);
        updatePreviewAspect(1080, 1920);
        root.addView(previewFrame);

        // ---------- Kartu opsi + aksi ----------
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(cContainerLow, 24));
        card.setPadding(dp(12), dp(10), dp(12), dp(12));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.setMargins(0, dp(6), 0, 0);
        card.setLayoutParams(cardLp);

        LinearLayout optRow = new LinearLayout(this);
        optRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout colRes = new LinearLayout(this);
        colRes.setOrientation(LinearLayout.VERTICAL);
        colRes.addView(label(tr("Resolusi", "Resolution")));
        spRes = new SelectField(tr("Resolusi", "Resolution"), ressLabels());
        spRes.setSelection(1);
        colRes.addView(spRes, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(42)));
        spRes.setOnItemSelectedListener(new OnSelectedListener() {
            public void onSelected(int pos) {
                updatePreviewAspect(RES_W[pos], RES_H[pos]);
            }
        });
        LinearLayout colFps = new LinearLayout(this);
        colFps.setOrientation(LinearLayout.VERTICAL);
        colFps.addView(label("Frame rate"));
        spFps = new SelectField("Frame rate", FPSS);
        spFps.setSelection(1);
        colFps.addView(spFps, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(42)));
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        colLp.setMargins(0, 0, dp(5), 0);
        optRow.addView(colRes, colLp);
        LinearLayout.LayoutParams colLp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        colLp2.setMargins(dp(5), 0, 0, 0);
        optRow.addView(colFps, colLp2);
        card.addView(optRow);

        LinearLayout actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        // Tombol aksi: ikon di kiri teks, ukuran & bentuk pill sama rata.
        btnRenderPkg = materialBtn("RENDER", R.drawable.ic_play_arrow, cPrimary, cOnPrimary, false, 46);
        setBtnEnabled(btnRenderPkg, false);
        btnRenderPkg.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startRenderPackage(); }
        });
        btnCancel = materialBtn(tr("Batalkan", "Cancel").toUpperCase(Locale.ROOT), R.drawable.ic_close,
            Color.TRANSPARENT, cText, true, 46);
        setBtnEnabled(btnCancel, false);
        btnCancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                cancelled = true;
                status(tr("Membatalkan render...", "Cancelling render..."));
                log(tr("Batal diminta pengguna.", "Cancel requested by user."));
            }
        });
        LinearLayout.LayoutParams renderLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        renderLp.setMargins(0, dp(10), dp(4), 0);
        actRow.addView(btnRenderPkg, renderLp);
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        cancelLp.setMargins(dp(4), dp(10), 0, 0);
        actRow.addView(btnCancel, cancelLp);
        card.addView(actRow);
        root.addView(card);

        pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100); pb.setProgress(0);
        pb.setProgressTintList(ColorStateList.valueOf(cPrimary));
        pb.setProgressBackgroundTintList(ColorStateList.valueOf(cContainerHighest));
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(8));
        pbLp.setMargins(0, dp(10), 0, 0);
        pb.setLayoutParams(pbLp);
        root.addView(pb);

        tvStatus = tv(tr("Siap.", "Ready."), 14, cText, true);
        tvStatus.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvStatus.setMaxLines(1);
        tvStatus.setPadding(0, dp(6), 0, 0);
        tvStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);
        root.addView(tvStatus);
        tvEta = tv(tr("Waktu render: -", "Render time: -"), 12, cMuted, false);
        tvEta.setMaxLines(1);
        tvEta.setPadding(0, dp(2), 0, dp(4));
        tvEta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        root.addView(tvEta);

        tvBanner = tv("", 14, cOnSuccessContainer, true);
        tvBanner.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvBanner.setPadding(dp(14), dp(11), dp(14), dp(11));
        tvBanner.setMaxLines(3);
        tvBanner.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tvBanner.setVisibility(android.view.View.GONE);
        LinearLayout.LayoutParams bannerLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bannerLp.setMargins(0, dp(4), 0, 0);
        tvBanner.setLayoutParams(bannerLp);
        root.addView(tvBanner);

        LinearLayout row = new LinearLayout(this);
        rowOpenShare = row;
        row.setVisibility(android.view.View.GONE);
        row.setOrientation(LinearLayout.HORIZONTAL);
        btnOpen = materialBtn(tr("Buka video", "Open video"), R.drawable.ic_open_in_new,
            cPrimary, cOnPrimary, false, 44);
        btnShare = materialBtn(tr("Bagikan video", "Share video"), R.drawable.ic_share,
            Color.TRANSPARENT, cText, true, 44);
        setBtnEnabled(btnOpen, false); setBtnEnabled(btnShare, false);
        btnOpen.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openLast(); }
        });
        btnShare.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { shareLast(); }
        });
        LinearLayout.LayoutParams lpOpen = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lpOpen.setMargins(0, dp(6), dp(4), 0);
        row.addView(btnOpen, lpOpen);
        LinearLayout.LayoutParams lpShare = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lpShare.setMargins(dp(4), dp(6), 0, 0);
        row.addView(btnShare, lpShare);
        root.addView(row);

        // ---------- Header log + cek update (ikon) ----------
        LinearLayout logHead = new LinearLayout(this);
        logHead.setOrientation(LinearLayout.HORIZONTAL);
        logHead.setGravity(Gravity.CENTER_VERTICAL);
        logHead.setPadding(0, dp(4), 0, 0);
        TextView logTitle = label(tr("Log proses", "Process log"));
        logTitle.setPadding(dp(2), 0, 0, 0);
        logHead.addView(logTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        tvLogState = tv(tr("mengikuti log terbaru", "following latest log"), 11, cMuted, false);
        tvLogState.setSingleLine(true);
        tvLogState.setPadding(0, 0, dp(4), 0);
        logHead.addView(tvLogState);
        btnClearLog = iconBtn(R.drawable.ic_delete, cOnSecContainer, cSecContainer,
            tr("Bersihkan log", "Clear log"), 30);
        btnClearLog.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { clearLog(); }
        });
        logHead.addView(btnClearLog);
        root.addView(logHead);

        // Log pakai ListView (baris didaur ulang) supaya tetap ringan saat
        // isinya ribuan baris; TextView raksasa di ScrollView bikin lag.
        logList = new ListView(this);
        logList.setBackground(roundedStroke(cLogBg, 20, 1, cOutlineVariant));
        logList.setDivider(null);
        logList.setDividerHeight(0);
        logList.setSelector(new ColorDrawable(Color.TRANSPARENT));
        logList.setCacheColorHint(Color.TRANSPARENT);
        logList.setVerticalScrollBarEnabled(true);
        logList.setScrollbarFadingEnabled(false);
        logList.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        logList.setSmoothScrollbarEnabled(true);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setColor(cPrimary);
        thumb.setCornerRadius(dp(4));
        thumb.setSize(dp(5), dp(36));
        try { // API 29+; di API lebih lama scrollbar bawaan tetap tampil
            logList.getClass().getMethod("setVerticalScrollbarThumbDrawable",
                android.graphics.drawable.Drawable.class).invoke(logList, thumb);
        } catch (Exception ignored) {}
        logList.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        logList.setFocusable(false);
        logList.setMinimumHeight(dp(72));
        logList.setPadding(dp(4), dp(6), dp(4), dp(6));
        logList.setClipToPadding(false);
        logAdapter = new ArrayAdapter<String>(this, 0, logLines) {
            @Override public int getCount() { return logLines.size(); }
            @Override public View getView(int position, View convertView, android.view.ViewGroup parent) {
                TextView t;
                if (convertView instanceof TextView) {
                    t = (TextView) convertView;
                } else {
                    t = new TextView(MainActivity.this);
                    t.setTextColor(cLogText);
                    t.setTextSize(10.5f);
                    t.setLineSpacing(0, 1.06f);
                    t.setTypeface(Typeface.MONOSPACE);
                    t.setPadding(dp(10), dp(2), dp(10), dp(2));
                    t.setFocusable(false);
                    t.setClickable(false);
                    t.setLongClickable(false);
                    t.setTextIsSelectable(false);
                    t.setMovementMethod(null);
                    t.setLayoutParams(new AbsListView.LayoutParams(
                        AbsListView.LayoutParams.MATCH_PARENT, AbsListView.LayoutParams.WRAP_CONTENT));
                }
                t.setText(logLines.get(position));
                return t;
            }
        };
        logList.setAdapter(logAdapter);
        // Sentuhan di panel log hanya menggeser log, tidak pernah halaman.
        // Selama jari menempel, auto-scroll ke bawah DIMATIKAN supaya tidak
        // melawan geseran jari.
        View.OnTouchListener logTouch = new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
                    logTouching = true;
                    logList.removeCallbacks(logAutoScroll);
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    logTouching = false;
                    scheduleLogFlush(0);
                    // Setelah fling berhenti, putuskan lagi ikut bawah atau dijeda.
                    logList.postDelayed(new Runnable() { public void run() {
                        if (logTouching) return;
                        boolean atBottom = logAtBottom();
                        logStickBottom = atBottom;
                        updateLogState(atBottom);
                    }}, 350);
                }
                return false;
            }
        };
        logList.setOnTouchListener(logTouch);
        logList.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int scrollState) {
                if (scrollState == AbsListView.OnScrollListener.SCROLL_STATE_IDLE) {
                    logScrolling = false;
                    scheduleLogFlush(0);
                } else {
                    logScrolling = true;
                    logList.removeCallbacks(logAutoScroll);
                }
            }
            @Override public void onScroll(AbsListView view, int firstVisibleItem,
                    int visibleItemCount, int totalItemCount) {
                if (totalItemCount == 0) return;
                boolean atBottom = logAtBottom();
                if (atBottom != logStickBottom) {
                    logStickBottom = atBottom;
                    updateLogState(atBottom);
                }
            }
        });
        LinearLayout.LayoutParams lsp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        lsp.setMargins(0, dp(4), 0, 0);
        logList.setLayoutParams(lsp);
        root.addView(logList);
        setContentView(root);
        applySystemBars();
        instance = this;
        requestNotifPermission();
        checkForUpdate(false);
        pingStats();
        log(tr("RenderLokal v" + VERSION_NAME + " siap. Impor paket ZIP, pilih resolusi dan frame rate, lalu render.",
            "RenderLokal v" + VERSION_NAME + " ready. Import a ZIP package, choose resolution and frame rate, then render."));
        loadDeviceInfo();
    }

    /** Deteksi GPU (lewat EGL offscreen) + hardware encoder video/audio, tampil di kartu info & log. */
    private void loadDeviceInfo() {
        new Thread(new Runnable() { public void run() {
            final String gpu = detectGpu();
            final String enc = detectHardwareEncoders();
            runOnUiThread(new Runnable() { public void run() {
                if (tvDevice != null) {
                    String line1 = tr("GPU: ", "GPU: ") + gpu;
                    String line2 = tr("Encoder HW: ", "HW encoder: ") + enc;
                    tvDevice.setText(line1 + "\n" + line2);
                }
            }});
            log(tr("Perangkat - GPU: ", "Device - GPU: ") + gpu
                + tr(" | Encoder HW: ", " | HW encoder: ") + enc);
        }}).start();
    }

    private static String detectGpu() {
        EGLDisplay dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (dpy == null || dpy == EGL14.EGL_NO_DISPLAY) return "?";
        int[] ver = new int[2];
        if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) return "?";
        EGLConfig[] cfgs = new EGLConfig[1];
        int[] ncfg = new int[1];
        int[] cfgAttr = {
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_NONE
        };
        if (!EGL14.eglChooseConfig(dpy, cfgAttr, 0, cfgs, 0, 1, ncfg, 0) || ncfg[0] == 0) {
            EGL14.eglTerminate(dpy);
            return "?";
        }
        int[] ctxAttr = { EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE };
        EGLContext ctx = EGL14.eglCreateContext(dpy, cfgs[0], EGL14.EGL_NO_CONTEXT, ctxAttr, 0);
        int[] pbAttr = { EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE };
        EGLSurface surf = EGL14.eglCreatePbufferSurface(dpy, cfgs[0], pbAttr, 0);
        if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT || surf == null || surf == EGL14.EGL_NO_SURFACE) {
            if (ctx != null && ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx);
            if (surf != null && surf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, surf);
            EGL14.eglTerminate(dpy);
            return "?";
        }
        String renderer = "?";
        String vendor = "";
        try {
            if (EGL14.eglMakeCurrent(dpy, surf, surf, ctx)) {
                String r = GLES20.glGetString(GLES20.GL_RENDERER);
                String v = GLES20.glGetString(GLES20.GL_VENDOR);
                if (r != null && r.length() > 0) renderer = r;
                if (v != null) vendor = v;
            }
        } catch (Throwable ignored) {}
        try {
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(dpy, surf);
            EGL14.eglDestroyContext(dpy, ctx);
            EGL14.eglTerminate(dpy);
        } catch (Throwable ignored) {}
        if (vendor.length() > 0 && !renderer.toLowerCase(Locale.ROOT).contains(vendor.toLowerCase(Locale.ROOT)))
            return renderer + " (" + vendor + ")";
        return renderer;
    }

    private static boolean isSoftwareCodecName(String name) {
        if (name == null) return true;
        String n = name.toLowerCase(Locale.ROOT);
        return n.startsWith("omx.google.") || n.startsWith("c2.android.")
            || n.contains("ffmpeg") || n.contains(".sw.") || n.contains("software");
    }

    private static String detectHardwareEncoders() {
        String avc = null, aac = null, avcFallback = null, aacFallback = null;
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (!info.isEncoder()) continue;
                String[] types = info.getSupportedTypes();
                boolean hasAvc = false, hasAac = false;
                for (String t : types) {
                    if ("video/avc".equalsIgnoreCase(t)) hasAvc = true;
                    else if ("audio/mp4a-latm".equalsIgnoreCase(t)) hasAac = true;
                }
                if (!hasAvc && !hasAac) continue;
                String name = info.getName();
                boolean hw;
                if (Build.VERSION.SDK_INT >= 29) {
                    // isHardwareAccelerated() baru ada di API 29; dipanggil via refleksi
                    // karena kompilasi memakai android.jar API 23.
                    Boolean hwObj = null;
                    try {
                        Object r = MediaCodecInfo.class.getMethod("isHardwareAccelerated")
                            .invoke(info);
                        if (r instanceof Boolean) hwObj = (Boolean) r;
                    } catch (Throwable ignored) {}
                    hw = hwObj != null ? hwObj.booleanValue() : !isSoftwareCodecName(name);
                } else {
                    hw = !isSoftwareCodecName(name);
                }
                if (hasAvc) {
                    if (avcFallback == null) avcFallback = name;
                    if (hw && avc == null) avc = name;
                }
                if (hasAac) {
                    if (aacFallback == null) aacFallback = name;
                    if (hw && aac == null) aac = name;
                }
            }
        } catch (Throwable ignored) {}
        if (avc == null) avc = avcFallback;
        if (aac == null) aac = aacFallback;
        StringBuilder sb = new StringBuilder();
        sb.append("H.264 ").append(avc != null ? avc : "?");
        if (aac != null) sb.append(" | AAC ").append(aac);
        return sb.toString();
    }

    private void applySystemBars() {
        try {
            getWindow().setStatusBarColor(cBg);
            getWindow().setNavigationBarColor(cBg);
            if (Build.VERSION.SDK_INT >= 23) {
                View decor = getWindow().getDecorView();
                int flags = decor.getSystemUiVisibility();
                if (dark) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                else flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 26) {
                    int lightNav = 0x10; // View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR (API 26)
                    if (dark) flags &= ~lightNav; else flags |= lightNav;
                }
                decor.setSystemUiVisibility(flags);
            }
        } catch (Exception ignored) {}
    }

    private void applyThemeMode(String mode) {
        if (rendering || mode == null || mode.equals(themeMode)) return;
        getSharedPreferences(PREF_NAME, MODE_PRIVATE).edit().putString(KEY_THEME, mode).apply();
        recreate();
    }

    private void toggleLanguage() {
        if (rendering) return;
        String next = "id".equals(langCode) ? "en" : "id";
        getSharedPreferences(PREF_NAME, MODE_PRIVATE).edit().putString(KEY_LANG, next).apply();
        recreate();
    }

    private LinearLayout buildThemeSwitch() {
        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setGravity(Gravity.CENTER_VERTICAL);
        seg.setBackground(rounded(cContainerHigh, 999));
        seg.setPadding(dp(3), dp(3), dp(3), dp(3));
        btnThemeAuto = themeSegmentBtn(R.drawable.ic_theme_auto, "auto",
            tr("Tema otomatis (ikut sistem)", "Auto theme (follow system)"));
        btnThemeLight = themeSegmentBtn(R.drawable.ic_theme_light, "light",
            tr("Tema terang", "Light theme"));
        btnThemeDark = themeSegmentBtn(R.drawable.ic_theme_dark, "dark",
            tr("Tema gelap", "Dark theme"));
        seg.addView(btnThemeAuto);
        seg.addView(btnThemeLight);
        seg.addView(btnThemeDark);
        return seg;
    }

    private ImageButton themeSegmentBtn(int iconRes, final String mode, String desc) {
        boolean sel = mode.equals(themeMode);
        int size = 30;
        ImageButton btn = new ImageButton(this);
        btn.setImageResource(iconRes);
        btn.setColorFilter(sel ? cOnPrimaryContainer : cMuted, PorterDuff.Mode.SRC_IN);
        btn.setBackground(ripple(sel ? cPrimaryContainer : Color.TRANSPARENT,
            withAlpha(sel ? cOnPrimaryContainer : cMuted, 0.16f), 999, 0, 0));
        btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btn.setPadding(dp(5), dp(5), dp(5), dp(5));
        btn.setMinimumWidth(0); btn.setMinimumHeight(0);
        btn.setContentDescription(desc);
        btn.setSelected(sel);
        btn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { applyThemeMode(mode); }
        });
        btn.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return btn;
    }

    /** Ping statistik anonim ke Cloudflare Worker pemilik, maks 1x/hari.
     *  Isi hanya UUID acak (dibuat + disimpan lokal), versi, "android".
     *  Tanpa data pribadi/isi paket. Sepenuhnya senyap: tidak menulis
     *  ke log UI, berhasil maupun gagal.
     *  Placeholder ABE_SUBDOMAIN belum diganti = tidak mengirim apa pun. */
    private void pingStats() {
        if (STATS_URL.contains("ABE_SUBDOMAIN")) return;
        final SharedPreferences sp = getSharedPreferences("renderlokal", MODE_PRIVATE);
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        if (today.equals(sp.getString("stats_last_ping_day", ""))) return;
        String uuid = sp.getString("stats_uuid", "");
        if (uuid.length() == 0) uuid = UUID.randomUUID().toString();
        // Tandai hari ini SEBELUM kirim: percobaan gagal pun tidak diulang
        // hari yang sama, jadi benar-benar maks 1x/hari.
        sp.edit().putString("stats_uuid", uuid)
            .putString("stats_last_ping_day", today).apply();
        final String body = "{\"id\":\"" + uuid + "\",\"version\":\"" + VERSION_NAME
            + "\",\"platform\":\"android\"}";
        new Thread(new Runnable() { public void run() {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(STATS_URL).openConnection();
                c.setConnectTimeout(5000); c.setReadTimeout(5000);
                c.setRequestMethod("POST");
                c.setRequestProperty("Content-Type", "application/json");
                c.setRequestProperty("User-Agent", "RenderLokal/" + VERSION_NAME);
                c.setDoOutput(true);
                OutputStream os = c.getOutputStream();
                os.write(body.getBytes("UTF-8")); os.close();
                c.getResponseCode();
            } catch (Exception e) {
                // Senyap: ping statistik tidak pernah mengganggu pengguna.
            } finally { if (c != null) c.disconnect(); }
        }}).start();
    }

    /** Cek update dari version.json GitHub. Tanpa tracking.
     *  Otomatis saat dibuka: gagal/offline hanya di log.
     *  Manual (tombol Cek update): hasil selalu ditampilkan jelas ke pengguna. */
    private void checkForUpdate(final boolean manual) {
        if (manual) {
            setBtnEnabled(btnCheckUpdate, false);
            status(tr("Mengecek update...","Checking for updates..."));
            log(tr("Cek update manual dimulai.","Manual update check started."));
        }
        new Thread(new Runnable() { public void run() {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(UPDATE_VERSION_URL).openConnection();
                c.setConnectTimeout(5000); c.setReadTimeout(5000);
                c.setRequestProperty("User-Agent", "RenderLokal/" + VERSION_NAME);
                if (c.getResponseCode() != 200) {
                    String msg = tr("Server menjawab HTTP ","Server replied HTTP ") + c.getResponseCode() + tr(" saat mengambil version.json."," while fetching version.json.");
                    log(tr("Cek update: ","Update check: ") + msg);
                    if (manual) showUpdateResult(tr("Gagal cek update","Update check failed"), msg, "");
                    return;
                }
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                InputStream in = c.getInputStream(); byte[] buf = new byte[4096]; int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                in.close();
                JSONObject j = new JSONObject(bos.toString("UTF-8"));
                final int code = j.optInt("versionCode", 0);
                final String name = j.optString("versionName", "");
                final String url = j.optString("url", "");
                final String note = j.optString("catatan", "");
                if (code > VERSION_CODE) {
                    log(tr("Update tersedia: v","Update available: v") + name + " (versionCode " + code + tr(", terinstall v",", installed v")
                        + VERSION_NAME + " versionCode " + VERSION_CODE + ").");
                    showUpdateResult(tr("Ada update: RenderLokal v","Update available: RenderLokal v") + name,
                        (note.length() > 0 ? note + "\n\n" : "")
                        + tr("Versi terinstall: v","Installed version: v") + VERSION_NAME + tr(". Ketuk Download untuk mengambil APK baru.",". Tap Download to get the new APK."),
                        url);
                } else {
                    log(tr("Cek update: sudah versi terbaru (v","Update check: already latest (v") + VERSION_NAME + ").");
                    if (manual) showUpdateResult(tr("Sudah versi terbaru","Already up to date"),
                        "RenderLokal v" + VERSION_NAME + tr(" adalah versi terbaru."," is the latest version."), "");
                }
            } catch (Exception e) {
                String msg = tr("Tidak bisa mengambil version.json (offline/server tidak terjangkau): ",
                    "Could not fetch version.json (offline/server unreachable): ") + e.getMessage();
                log(tr("Cek update gagal: ","Update check failed: ") + msg);
                if (manual) showUpdateResult(tr("Gagal cek update","Update check failed"), msg, "");
            } finally {
                if (c != null) c.disconnect();
                if (manual) runOnUiThread(new Runnable() { public void run() {
                    setBtnEnabled(btnCheckUpdate, true);
                }});
            }
        }}).start();
    }
    private void showUpdateResult(final String title, final String message, final String downloadUrl) {
        runOnUiThread(new Runnable() { public void run() {
            setBtnEnabled(btnCheckUpdate, true);
            status(title + ".");
            if (isFinishing()) return;
            AlertDialog.Builder b = new AlertDialog.Builder(MainActivity.this);
            b.setTitle(title);
            b.setMessage(message);
            if (downloadUrl != null && downloadUrl.length() > 0) {
                b.setPositiveButton("Download", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl))); }
                        catch (Exception e) { logError("buka link update", e); }
                    }});
                b.setNegativeButton(tr("Nanti","Later"), null);
            } else b.setPositiveButton("OK", null);
            AlertDialog d = b.create();
            d.setOnShowListener(new DialogInterface.OnShowListener() {
                public void onShow(DialogInterface dialog) {
                    AlertDialog ad = (AlertDialog) dialog;
                    if (ad.getButton(AlertDialog.BUTTON_POSITIVE) != null)
                        ad.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(cPrimary);
                    if (ad.getButton(AlertDialog.BUTTON_NEGATIVE) != null)
                        ad.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(cMuted);
                }
            });
            d.show();
        }});
    }
    @Override protected void onPause() {
        super.onPause();
        // WebView Chromium men-throttle/menghentikan timer, rAF, dan WebGL
        // saat window aplikasi tidak terlihat (user tekan Home / pindah app).
        // Selama render berjalan, paksa WebView tetap aktif di background.
        if (rendering && web3d != null) {
            try { web3d.resumeTimers(); } catch (Exception ignored) {}
            web3d.setRenderActive(true);
        }
    }
    @Override protected void onResume() {
        super.onResume();
        if (web3d != null) {
            try { web3d.resumeTimers(); } catch (Exception ignored) {}
        }
    }
    @Override protected void onDestroy() {
        if (web3d != null) { try { web3d.stopLoading(); web3d.destroy(); } catch (Exception ignored) {} }
        if (instance == this) instance = null;
        super.onDestroy();
    }

    /** WebView yang tetap dianggap visible selama render agar JS timer/rAF/WebGL
     *  tidak di-pause Chromium ketika aplikasi masuk background. */
    private static class RenderWebView extends WebView {
        private boolean renderActive = false;
        RenderWebView(Context ctx) { super(ctx); }
        void setRenderActive(boolean active) {
            renderActive = active;
            if (active) {
                try { resumeTimers(); } catch (Exception ignored) {}
                // Pastikan Chromium melihat window visible walau activity sudah di background.
                super.onWindowVisibilityChanged(View.VISIBLE);
            } else {
                super.onWindowVisibilityChanged(getWindowVisibility());
            }
        }
        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(renderActive ? View.VISIBLE : visibility);
        }
    }
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
    private TextView tv(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, dp(6), 0, dp(6));
        return t;
    }
    private TextView label(String s) {
        TextView t = tv(s, 12, cMuted, true);
        t.setLetterSpacing(0.04f);
        t.setPadding(dp(2), 0, 0, dp(4));
        t.setIncludeFontPadding(false);
        return t;
    }
    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }
    private GradientDrawable roundedStroke(int color, int radiusDp, int strokeDp, int strokeColor) {
        GradientDrawable g = rounded(color, radiusDp);
        if (strokeDp > 0) g.setStroke(dp(strokeDp), strokeColor);
        return g;
    }
    private Drawable ripple(int fill, int rippleColor, int radiusDp, int strokeDp, int strokeColor) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(fill);
        content.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) content.setStroke(dp(strokeDp), strokeColor);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(radiusDp));
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }
    /** Tombol dengan ikon menempel di kiri tombol; teks tetap center di tombol. */
    private static class IconLeftButton extends Button {
        private final Drawable leftIcon;
        private final int leftPad;
        IconLeftButton(Context ctx, Drawable icon, int leftPad) {
            super(ctx);
            this.leftIcon = icon;
            this.leftPad = leftPad;
        }
        @Override protected void onDraw(Canvas canvas) {
            if (leftIcon != null) {
                int top = (getHeight() - leftIcon.getBounds().height()) / 2;
                canvas.save();
                canvas.translate(leftPad, top);
                leftIcon.draw(canvas);
                canvas.restore();
            }
            super.onDraw(canvas);
        }
    }
    private Button materialBtn(String s, int iconRes, int bg, int fg, boolean outlined, int heightDp) {
        Button btn;
        if (iconRes != 0) {
            Drawable ic = getResources().getDrawable(iconRes).mutate();
            ic.setTint(fg);
            int sz = dp(18);
            ic.setBounds(0, 0, sz, sz);
            btn = new IconLeftButton(this, ic, dp(12));
        } else {
            btn = new Button(this);
        }
        btn.setText(s);
        btn.setTextSize(15);
        btn.setTextColor(fg);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btn.setAllCaps(false);
        btn.setLetterSpacing(0.01f);
        btn.setStateListAnimator(null);
        btn.setMinWidth(0); btn.setMinimumWidth(0);
        btn.setMinHeight(0); btn.setMinimumHeight(0);
        btn.setGravity(Gravity.CENTER);
        btn.setIncludeFontPadding(false);
        btn.setBackground(ripple(outlined ? Color.TRANSPARENT : bg,
            withAlpha(fg, 0.16f), 999, outlined ? 1 : 0, outlined ? cOutline : 0));
        btn.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(heightDp));
        p.setMargins(0, dp(8), 0, 0);
        btn.setLayoutParams(p);
        return btn;
    }
    private ImageButton iconBtn(int iconRes, int tint, int fill, String desc, int sizeDp) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(iconRes);
        b.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
        b.setBackground(ripple(fill, withAlpha(tint, 0.16f), 999, 0, 0));
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int ip = Math.max(4, (sizeDp - 22) / 2);
        b.setPadding(dp(ip), dp(ip), dp(ip), dp(ip));
        b.setMinimumWidth(0); b.setMinimumHeight(0);
        b.setContentDescription(desc);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return b;
    }
    private Drawable selectBg() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cContainerHigh);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), cOutlineVariant);
        Drawable chev = getResources().getDrawable(R.drawable.ic_chevron_down).mutate();
        chev.setTint(cMuted);
        LayerDrawable ld = new LayerDrawable(new Drawable[]{bg, chev});
        ld.setLayerGravity(1, Gravity.END | Gravity.CENTER_VERTICAL);
        ld.setLayerWidth(1, dp(18));
        ld.setLayerHeight(1, dp(18));
        ld.setLayerInset(1, 0, 0, dp(10), 0);
        return ld;
    }
    private Drawable tinted(int res, int tint, int sizeDp) {
        Drawable d = getResources().getDrawable(res).mutate();
        d.setTint(tint);
        int sz = dp(sizeDp);
        d.setBounds(0, 0, sz, sz);
        return d;
    }

    /** Pengganti Spinner: field pilihan + menu dialog dengan warna Material You sendiri,
     *  jadi tidak ada bocoran warna aksen default tema platform (pink/hijau). */
    private class SelectField extends TextView {
        final String title;
        final String[] items;
        int selected = 0;
        OnSelectedListener listener;

        SelectField(String title, String[] items) {
            super(MainActivity.this);
            this.title = title;
            this.items = items;
            setTextSize(14);
            setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            setTextColor(cText);
            setSingleLine(true);
            setEllipsize(android.text.TextUtils.TruncateAt.END);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(12), 0, dp(36), 0);
            setBackground(selectBg());
            setClickable(true);
            setFocusable(true);
            setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (isEnabled()) showSelectMenu(SelectField.this);
                }
            });
            refreshText();
        }
        void setSelection(int pos) { setSelection(pos, true); }
        void setSelection(int pos, boolean notify) {
            if (items.length == 0) return;
            pos = Math.max(0, Math.min(items.length - 1, pos));
            boolean changed = pos != selected;
            selected = pos;
            refreshText();
            if (changed && notify && listener != null) listener.onSelected(pos);
        }
        int getSelectedItemPosition() { return selected; }
        void setOnItemSelectedListener(OnSelectedListener l) { listener = l; }
        void refreshText() {
            setText(items.length > 0 ? items[selected] : "");
        }
    }

    private void showSelectMenu(final SelectField field) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(cContainerHigh, 28));
        box.setPadding(dp(8), dp(8), dp(8), dp(8));

        TextView head = new TextView(this);
        head.setText(field.title);
        head.setTextSize(12);
        head.setLetterSpacing(0.04f);
        head.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        head.setTextColor(cMuted);
        head.setPadding(dp(16), dp(10), dp(16), dp(8));
        box.addView(head, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        for (int i = 0; i < field.items.length; i++) {
            final int idx = i;
            final boolean sel = i == field.selected;
            TextView row = new TextView(this);
            row.setText(field.items[i]);
            row.setTextSize(15);
            row.setTextColor(sel ? cOnPrimaryContainer : cText);
            row.setTypeface(Typeface.create("sans-serif-medium",
                sel ? Typeface.BOLD : Typeface.NORMAL));
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(13), dp(16), dp(13));
            row.setBackground(ripple(sel ? cPrimaryContainer : Color.TRANSPARENT,
                withAlpha(sel ? cOnPrimaryContainer : cText, 0.12f), 18, 0, 0));
            if (sel) {
                row.setCompoundDrawablesRelative(null, null,
                    tinted(R.drawable.ic_check, cOnPrimaryContainer, 18), null);
                row.setCompoundDrawablePadding(dp(10));
            }
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    d.dismiss();
                    field.setSelection(idx);
                }
            });
            box.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        d.setContentView(box);
        Window win = d.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
            lp.copyFrom(win.getAttributes());
            lp.width = Math.min(dp(360),
                getResources().getDisplayMetrics().widthPixels - dp(40));
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.CENTER;
            lp.dimAmount = 0.45f;
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setAttributes(lp);
        }
        d.show();
    }
    private void setBtnEnabled(View btn, boolean on) {
        if (btn == null) return;
        btn.setEnabled(on);
        btn.setAlpha(on ? 1f : 0.42f);
    }
    private boolean logAtBottom() {
        if (logList == null || logAdapter == null) return true;
        int n = logAdapter.getCount();
        if (n == 0) return true;
        int last = logList.getLastVisiblePosition();
        if (last < 0) return true;
        return last >= n - 1;
    }
    private void clearLog() {
        synchronized (pendingLog) {
            pendingLog.clear();
            logFlushScheduled = false;
            logHandler.removeCallbacks(logFlush);
        }
        logLines.clear();
        if (logAdapter != null) logAdapter.notifyDataSetChanged();
        if (logList != null) logList.setSelection(0);
        logStickBottom = true;
        updateLogState(true);
    }
    private void updateLogState(boolean atBottom) {
        if (tvLogState != null) tvLogState.setText(atBottom
            ? tr("mengikuti log terbaru", "following latest log")
            : tr("dijeda, geser ke bawah untuk lanjut", "paused, scroll down to resume"));
    }

    private void setUiRendering(final boolean on) {
        runOnUiThread(new Runnable() { public void run() {
            rendering = on;
            if (web3d != null) {
                web3d.setRenderActive(on);
            }
            spRes.setEnabled(!on); spRes.setAlpha(on ? 0.5f : 1f);
            spFps.setEnabled(!on); spFps.setAlpha(on ? 0.5f : 1f);
            setBtnEnabled(btnImport, !on);
            setBtnEnabled(btnRenderPkg, !on && pkgManifest != null);
            setBtnEnabled(btnCancel, on);
            // Ganti tema/bahasa tidak boleh saat render: recreate() akan mematikan proses render.
            setBtnEnabled(btnLang, !on);
            if (themeSeg != null) {
                themeSeg.setAlpha(on ? 0.42f : 1f);
                for (int i = 0; i < themeSeg.getChildCount(); i++) themeSeg.getChildAt(i).setEnabled(!on);
            }
        }});
    }
    private void log(final String msg) {
        final String line = "[" + new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "] " + msg;
        synchronized (logBuf) { logBuf.append(line).append('\n'); if (logBuf.length() > 300000) logBuf.delete(0, logBuf.length() - 200000); }
        // Batch beberapa baris log lalu update UI sekaligus supaya hemat & tidak lag.
        synchronized (pendingLog) { pendingLog.add(line); }
        scheduleLogFlush(30);
    }
    private void logError(String where, Exception e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        log("ERROR " + where + ": " + e);
        log(sw.toString());
    }
    private void saveLogBeside(File out) {
        try {
            File lf = new File(out.getParentFile(), out.getName().replace(".mp4", "") + "-log.txt");
            FileOutputStream fos = new FileOutputStream(lf);
            synchronized (logBuf) { fos.write(logBuf.toString().getBytes("UTF-8")); }
            fos.close();
            lastLogFile = lf;
            log("Log disimpan: " + lf.getAbsolutePath());
        } catch (Exception e) { logError("simpan log", e); }
    }
    private void status(final String s) {
        runOnUiThread(new Runnable() { public void run() { tvStatus.setText(s); }});
    }
    private void progress(final int pct) {
        runOnUiThread(new Runnable() { public void run() { pb.setProgress(pct); }});
    }
    String fmtDur(double sec) {
        if (sec < 0 || Double.isNaN(sec) || Double.isInfinite(sec)) return "—";
        long t = Math.round(sec);
        boolean enL = en;
        if (t < 60) return t + (enL ? " sec" : " dtk");
        if (t < 3600) return (t / 60) + (enL ? " min " : " mnt ") + (t % 60) + (enL ? " sec" : " dtk");
        return (t / 3600) + (enL ? " hr " : " jam ") + ((t % 3600) / 60) + (enL ? " min" : " mnt");
    }
    /** Elapsed + ETA + kecepatan, tampil di UI, log berkala, dan notifikasi. */
    private void updateEta(int frame, int total, double elapsedSec) {
        double speed = frame / Math.max(0.1, elapsedSec);
        double eta = frame > 0 ? (total - frame) / Math.max(0.01, speed) : -1;
        final int pct = total > 0 ? (int) (100L * frame / total) : 0;
        final String text = String.format(Locale.getDefault(),
            tr("⏱ Berjalan %s • sisa ~%s • %.1f frame/dtk • frame %d/%d (%d%%)",
               "⏱ Elapsed %s • remaining ~%s • %.1f frames/sec • frame %d/%d (%d%%)"),
            fmtDur(elapsedSec), fmtDur(eta), speed, frame, total, pct);
        runOnUiThread(new Runnable() { public void run() { if (tvEta != null) tvEta.setText(text); }});
        long now = System.currentTimeMillis();
        if (now - lastNotifMs > 1000) {
            lastNotifMs = now;
            serviceCommand(RenderService.ACTION_UPDATE, pct,
                pct + tr("% • berjalan ","% • elapsed ") + fmtDur(elapsedSec) + tr(" • sisa ~"," • remaining ~") + fmtDur(eta)
                + String.format(Locale.getDefault(), tr(" • %.1f frame/dtk"," • %.1f frames/sec"), speed));
        }
    }
    private void requestNotifPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 43);
            log("Meminta izin notifikasi (Android 13+) untuk progres render background.");
        }
    }
    private void serviceCommand(String action, int pct, String text) {
        try {
            Intent i = new Intent(this, RenderService.class);
            i.setAction(action);
            i.putExtra("pct", pct);
            i.putExtra("text", text);
            if (Build.VERSION.SDK_INT >= 26 && RenderService.ACTION_START.equals(action)) {
                try {
                    getClass().getMethod("startForegroundService", Intent.class).invoke(this, i);
                    return;
                } catch (Exception ignored) {}
            }
            startService(i);
        } catch (Exception e) { logError("service " + action, e); }
    }
    private void startBackgroundRender(String what) {
        renderStartMs = System.currentTimeMillis();
        lastNotifMs = 0;
        requestNotifPermission();
        serviceCommand(RenderService.ACTION_START, 0, tr("Menyiapkan ","Preparing ") + what + "…");
        log("Foreground service dimulai: render lanjut di background, notifikasi progres aktif, wake lock dipegang.");
        runOnUiThread(new Runnable() { public void run() {
            if (tvEta != null) tvEta.setText(tr("⏱ Berjalan 0 dtk • sisa ~—","⏱ Elapsed 0 sec • remaining ~—"));
        }});
    }
    /** Banner akhir tegas: kind = BERHASIL / GAGAL / DIBATALKAN. Baris terakhir log = kesimpulan sama. */
    private void showResult(final String kind, final String detail) {
        double el = renderStartMs > 0 ? (System.currentTimeMillis() - renderStartMs) / 1000.0 : 0;
        final String head = "BERHASIL".equals(kind) ? tr("✅ RENDER BERHASIL","✅ RENDER SUCCEEDED")
            : "GAGAL".equals(kind) ? tr("❌ RENDER GAGAL","❌ RENDER FAILED") : tr("⛔ RENDER DIBATALKAN","⛔ RENDER CANCELLED");
        final int bg = "BERHASIL".equals(kind) ? cSuccessContainer
            : "GAGAL".equals(kind) ? cErrorContainer : cSecContainer;
        final int fg = "BERHASIL".equals(kind) ? cOnSuccessContainer
            : "GAGAL".equals(kind) ? cOnErrorContainer : cOnSecContainer;
        final String text = head + "\n" + detail;
        log("=== " + head + " === " + detail + tr(" | total waktu "," | total time ") + fmtDur(el));
        runOnUiThread(new Runnable() { public void run() {
            if (tvBanner != null) {
                tvBanner.setText(text);
                tvBanner.setTextColor(fg);
                tvBanner.setBackground(rounded(bg, 18));
                tvBanner.setVisibility(android.view.View.VISIBLE);
            }
            if (tvStatus != null) tvStatus.setText(detail);
            if (tvEta != null) tvEta.setText(tr("⏱ Total waktu render: ","⏱ Total render time: ") + fmtDur(el));
            boolean ok = "BERHASIL".equals(kind);
            if (rowOpenShare != null) rowOpenShare.setVisibility(ok
                ? android.view.View.VISIBLE : android.view.View.GONE);
            setBtnEnabled(btnOpen, ok);
            setBtnEnabled(btnShare, ok);
        }});
    }
    private void stopBackgroundRender(String result) {
        serviceCommand(RenderService.ACTION_STOP, 100, result);
    }
    static void requestCancelFromNotification() {
        cancelled = true;
        MainActivity a = instance;
        if (a != null) a.log(a.tr("Batal diminta dari notifikasi.","Cancel requested from notification."));
    }

    /** Pratinjau mengikuti orientasi pilihan/paket: 9:16 portrait atau 16:9
     *  landscape, utuh tidak terpotong, dibatasi supaya panel log tetap
     *  kebagian ruang untuk digeser jari. */
    private void updatePreviewAspect(final int w, final int h) {
        if (web3d == null) return;
        Runnable r = new Runnable() { public void run() {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int availW = Math.max(dp(160), dm.widthPixels - dp(40));
            int maxPreviewH = Math.min(dp(140), Math.round(dm.heightPixels * 0.16f));
            int previewW = availW;
            int previewH = Math.round(previewW * (h / (float) w));
            if (previewH > maxPreviewH) {
                previewH = maxPreviewH;
                previewW = Math.round(previewH * (w / (float) h));
            }
            FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(previewW, previewH);
            wlp.gravity = Gravity.CENTER_HORIZONTAL;
            web3d.setLayoutParams(wlp);
            web3d.requestLayout();
            if (previewFrame != null) previewFrame.requestLayout();
        }};
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) r.run();
        else runOnUiThread(r);
    }
    static String orientationName(int w, int h) {
        return w > h ? "landscape" : (w < h ? "portrait" : "persegi");
    }

    // ---------- Paket ZIP ----------
    private void pickZip() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        try { startActivityForResult(i, REQ_ZIP); }
        catch (Exception e) { logError("buka pemilih file", e); }
    }
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_ZIP || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        log("Impor ZIP: " + uri);
        new Thread(new Runnable() { public void run() {
            try { importZip(uri); }
            catch (Exception e) {
                logError("impor ZIP", e);
                status(tr("Impor gagal: ","Import failed: ") + e.getMessage());
            }
        }}).start();
    }
    private void deleteRec(File f) {
        if (f.isDirectory()) { File[] ks = f.listFiles(); if (ks != null) for (File k : ks) deleteRec(k); }
        f.delete();
    }
    private void importZip(Uri uri) throws Exception {
        File base = new File(getCacheDir(), "paket-render");
        if (base.exists()) deleteRec(base);
        base.mkdirs();
        String baseCanon = base.getCanonicalPath();
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("file ZIP tidak bisa dibuka");
        ZipInputStream zis = new ZipInputStream(new BufferedInputStream(in));
        byte[] buf = new byte[65536];
        int count = 0; long totalBytes = 0;
        ZipEntry e;
        while ((e = zis.getNextEntry()) != null) {
            String name = e.getName().replace('\\', '/');
            if (name.startsWith("__MACOSX/") || name.endsWith("/.DS_Store")) { zis.closeEntry(); continue; }
            File out = new File(base, name);
            if (!out.getCanonicalPath().startsWith(baseCanon + File.separator))
                throw new Exception("entri ZIP berbahaya ditolak: " + name);
            if (e.isDirectory()) { out.mkdirs(); }
            else {
                out.getParentFile().mkdirs();
                FileOutputStream fos = new FileOutputStream(out);
                int n; long sz = 0;
                while ((n = zis.read(buf)) > 0) { fos.write(buf, 0, n); sz += n; }
                fos.close();
                count++; totalBytes += sz;
                log("  unzip: " + name + " (" + sz + " byte)");
            }
            zis.closeEntry();
        }
        zis.close(); in.close();
        log("Unzip selesai: " + count + " file, " + totalBytes + " byte.");
        Object[] normalized = normalizePackage(base);
        JSONObject mf = (JSONObject) normalized[0];
        File dir = (File) normalized[1];
        validateManifest(mf, dir);
        pkgDir = dir; pkgManifest = mf;
        String modeInfo = "gltf".equals(mf.optString("mode", "2d"))
            ? "mode glTF/GLB Blender (" + mf.optString("model", "model.glb") + ")"
            : "3d".equals(mf.optString("mode", "2d"))
            ? "mode 3D Three.js (" + mf.optString("entry", "engine.html") + ")"
            : "frames".equals(mf.optString("mode", "2d"))
            ? "mode urutan frame (" + mf.optJSONArray("frames").length() + " gambar)"
            : mf.getJSONArray("scenes").length() + " adegan";
        final String info = mf.optString("title", tr("Tanpa judul","Untitled"))
            + "\n" + mf.optInt("width", 1080) + "x" + mf.optInt("height", 1920)
            + " " + orientationName(mf.optInt("width", 1080), mf.optInt("height", 1920))
            + " @ " + mf.optInt("fps", 30) + "fps, " + mf.optDouble("duration", 0) + " detik, "
            + modeInfo
            + (mf.has("audio") && !mf.isNull("audio") ? ", audio: " + mf.optString("audio") : ", tanpa audio");
        log("Manifest OK: " + info.replace('\n', ' '));
        final int mfW = mf.optInt("width", 1080);
        final int mfH = mf.optInt("height", 1920);
        final int mfFps = mf.optInt("fps", 30);
        runOnUiThread(new Runnable() { public void run() {
            tvPackage.setText(info);
            boolean land = mfW > mfH;
            spRes.setSelection(land ? (Math.max(mfW, mfH) <= 1280 ? 2 : 3)
                                    : (Math.max(mfW, mfH) <= 1280 ? 0 : 1));
            updatePreviewAspect(mfW, mfH);
            spFps.setSelection(mfFps <= 24 ? 0 : (mfFps >= 60 ? 2 : 1));
            setBtnEnabled(btnRenderPkg, !rendering);
            status(tr("Paket siap dirender.","Package ready to render."));
        }});
        log("Default dari manifest: " + mf.optInt("width", 1080) + "x" + mf.optInt("height", 1920)
            + " " + orientationName(mf.optInt("width", 1080), mf.optInt("height", 1920))
            + " @" + mfFps + "fps. Pilihan resolusi/frame rate di UI menimpanya bila diubah.");
    }
    // ---------- Normalisasi paket: terima varian dari Muse/AI lain ----------
    private void collectFiles(File dir, List<File> out) {
        File[] ks = dir.listFiles();
        if (ks == null) return;
        java.util.Arrays.sort(ks, new java.util.Comparator<File>() {
            public int compare(File a, File b) { return a.getName().compareToIgnoreCase(b.getName()); }
        });
        for (File k : ks) {
            if (k.isDirectory()) collectFiles(k, out);
            else out.add(k);
        }
    }
    private String relPath(File base, File f) {
        try {
            String b = base.getCanonicalPath(), p = f.getCanonicalPath();
            if (p.equals(b)) return "";
            if (p.startsWith(b + File.separator)) return p.substring(b.length() + 1).replace('\\', '/');
        } catch (Exception ignored) {}
        return f.getName();
    }
    private int depthOf(String rel) {
        int d = 0; for (int i = 0; i < rel.length(); i++) if (rel.charAt(i) == '/') d++;
        return d;
    }
    private boolean hasExt(String name, String... exts) {
        String n = name.toLowerCase(Locale.US);
        for (String e : exts) if (n.endsWith(e)) return true;
        return false;
    }
    private List<JSONObject> aliasSources(JSONObject mf) {
        List<JSONObject> src = new ArrayList<JSONObject>();
        src.add(mf);
        String[] nested = {"project", "meta", "metadata", "video", "render", "output", "config", "settings", "story"};
        for (String k : nested) {
            JSONObject o = mf.optJSONObject(k);
            if (o != null) src.add(o);
        }
        return src;
    }
    private Object aliasValue(JSONObject mf, String... keys) {
        for (JSONObject src : aliasSources(mf))
            for (String k : keys)
                if (src.has(k) && !src.isNull(k)) return src.opt(k);
        return null;
    }
    private String aliasString(JSONObject mf, String... keys) {
        Object v = aliasValue(mf, keys);
        if (v == null) return "";
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            String[] inner = {"file", "path", "src", "name", "title", "value"};
            for (String k : inner) if (o.has(k) && !o.isNull(k)) return o.optString(k, "");
            return "";
        }
        return String.valueOf(v).trim();
    }
    private double aliasDouble(JSONObject mf, double def, String... keys) {
        Object v = aliasValue(mf, keys);
        if (v == null) return def;
        if (v instanceof Number) return ((Number) v).doubleValue();
        try { return Double.parseDouble(String.valueOf(v).replaceAll("[^0-9.\\-]", "")); }
        catch (Exception e) { return def; }
    }
    private JSONArray aliasArray(JSONObject mf, String... keys) {
        Object v = aliasValue(mf, keys);
        return v instanceof JSONArray ? (JSONArray) v : null;
    }
    private File findByName(List<File> files, File base, String... names) {
        File best = null; int bestScore = Integer.MAX_VALUE;
        for (File f : files) {
            String rel = relPath(base, f);
            for (int i = 0; i < names.length; i++) {
                if (f.getName().equalsIgnoreCase(names[i])) {
                    int score = i * 100 + depthOf(rel);
                    if (score < bestScore) { bestScore = score; best = f; }
                }
            }
        }
        return best;
    }
    private File findHtml(List<File> files, File base) {
        File f = findByName(files, base, "engine.html", "index.html", "player.html", "render.html", "main.html", "scene.html");
        if (f != null) return f;
        File best = null;
        for (File x : files) if (hasExt(x.getName(), ".html", ".htm"))
            if (best == null || depthOf(relPath(base, x)) < depthOf(relPath(base, best))) best = x;
        return best;
    }
    private File findAudioFile(List<File> files, File base) {
        File f = findByName(files, base, "audio.m4a", "audio.wav", "audio.mp3", "mix.m4a", "mix.wav",
            "voice.m4a", "voice.wav", "voiceover.m4a", "narration.m4a", "sound.m4a");
        if (f != null) return f;
        File best = null; int bestScore = Integer.MAX_VALUE;
        for (File x : files) {
            if (!hasExt(x.getName(), ".m4a", ".wav", ".mp3", ".aac")) continue;
            String n = x.getName().toLowerCase(Locale.US);
            int score = depthOf(relPath(base, x)) * 10;
            if (n.contains("audio") || n.contains("mix")) score -= 5;
            else if (n.contains("voice") || n.contains("narra")) score -= 4;
            else if (n.contains("bgm") || n.contains("music") || n.contains("sfx")) score += 20;
            if (score < bestScore) { bestScore = score; best = x; }
        }
        return best;
    }
    private List<File> findFrameSequence(List<File> files, File base) {
        Map<String, List<File>> groups = new HashMap<String, List<File>>();
        for (File f : files) {
            if (!hasExt(f.getName(), ".png", ".jpg", ".jpeg", ".webp")) continue;
            String parent = f.getParentFile() == null ? "" : relPath(base, f.getParentFile());
            List<File> g = groups.get(parent);
            if (g == null) { g = new ArrayList<File>(); groups.put(parent, g); }
            g.add(f);
        }
        List<File> best = null; int bestScore = -1;
        for (Map.Entry<String, List<File>> en : groups.entrySet()) {
            List<File> g = en.getValue();
            if (g.size() < 2) continue;
            int numeric = 0, frameNamed = 0;
            for (File f : g) {
                String n = f.getName().toLowerCase(Locale.US);
                if (n.matches(".*\\d+\\.(png|jpe?g|webp)$")) numeric++;
                if (n.contains("frame")) frameNamed++;
            }
            String parent = en.getKey().toLowerCase(Locale.US);
            int score = g.size();
            if (parent.contains("frame")) score += 1000;
            if (frameNamed >= Math.max(2, g.size() / 2)) score += 500;
            if (numeric >= Math.max(2, g.size() / 2)) score += 250;
            if (score > bestScore) { bestScore = score; best = g; }
        }
        if (best == null) return null;
        // Hanya anggap sequence bila folder/nama memang frame atau mayoritas bernomor urut.
        String parent = best.get(0).getParentFile() == null ? "" : relPath(base, best.get(0).getParentFile()).toLowerCase(Locale.US);
        int numeric = 0, frameNamed = 0;
        for (File f : best) {
            String n = f.getName().toLowerCase(Locale.US);
            if (n.matches(".*\\d+\\.(png|jpe?g|webp)$")) numeric++;
            if (n.contains("frame")) frameNamed++;
        }
        if (!parent.contains("frame") && frameNamed < 2 && numeric < Math.max(2, best.size() * 3 / 4)) return null;
        java.util.Collections.sort(best, new java.util.Comparator<File>() {
            public int compare(File a, File b) {
                long na = trailingNumber(a.getName()), nb = trailingNumber(b.getName());
                if (na != nb) return na < nb ? -1 : 1;
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        return best;
    }
    private long trailingNumber(String name) {
        String stem = name.replaceAll("\\.[^.]+$", "");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)$").matcher(stem);
        if (!m.find()) return Long.MAX_VALUE;
        try { return Long.parseLong(m.group(1)); } catch (Exception e) { return Long.MAX_VALUE; }
    }
    private double probeAudioDuration(File f) {
        if (f == null || !f.exists()) return 0;
        try {
            MediaExtractor ex = new MediaExtractor();
            ex.setDataSource(f.getAbsolutePath());
            double best = 0;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat fmt = ex.getTrackFormat(i);
                String mime = fmt.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/") && fmt.containsKey(MediaFormat.KEY_DURATION))
                    best = Math.max(best, fmt.getLong(MediaFormat.KEY_DURATION) / 1000000.0);
            }
            ex.release();
            if (best > 0) return best;
        } catch (Exception ignored) {}
        if (f.getName().toLowerCase(Locale.US).endsWith(".wav")) {
            // Perkiraan kasar PCM16 stereo 48k bila extractor gagal.
            return Math.max(0, (f.length() - 44) / 192000.0);
        }
        return 0;
    }
    private double sceneTime(JSONObject s, double def, String... keys) {
        for (String k : keys) {
            if (!s.has(k) || s.isNull(k)) continue;
            double v = s.optDouble(k, Double.NaN);
            if (Double.isNaN(v)) {
                try { v = Double.parseDouble(s.optString(k, "").replaceAll("[^0-9.\\-]", "")); }
                catch (Exception e) { continue; }
            }
            if (k.toLowerCase(Locale.US).endsWith("ms")) v /= 1000.0;
            return v;
        }
        return def;
    }
    private String sceneString(JSONObject s, String... keys) {
        for (String k : keys) {
            if (!s.has(k) || s.isNull(k)) continue;
            Object v = s.opt(k);
            if (v instanceof JSONArray) {
                JSONArray a = (JSONArray) v; StringBuilder sb = new StringBuilder();
                for (int i = 0; i < a.length(); i++) {
                    if (sb.length() > 0) sb.append(' ');
                    Object item = a.opt(i);
                    sb.append(item instanceof JSONObject
                        ? ((JSONObject) item).optString("text", ((JSONObject) item).optString("line", ""))
                        : String.valueOf(item));
                }
                if (sb.toString().trim().length() > 0) return sb.toString().trim();
            } else if (v instanceof JSONObject) {
                JSONObject o = (JSONObject) v;
                String[] inner = {"text", "line", "name", "file", "path", "src"};
                for (String ik : inner) if (o.optString(ik, "").length() > 0) return o.optString(ik, "");
            } else if (String.valueOf(v).trim().length() > 0) return String.valueOf(v).trim();
        }
        return "";
    }
    private JSONArray normalizeCharacters(Object raw) throws Exception {
        JSONArray out = new JSONArray();
        String[] shirts = {"#14b8a6", "#7f1d2d", "#f59e0b", "#6366f1", "#ec4899", "#22c55e"};
        if (raw instanceof JSONArray) {
            JSONArray a = (JSONArray) raw;
            for (int i = 0; i < a.length(); i++) {
                Object item = a.opt(i);
                JSONObject ch = new JSONObject();
                if (item instanceof JSONObject) {
                    JSONObject o = (JSONObject) item;
                    ch.put("name", sceneString(o, "name", "id", "character", "who"));
                    double x = sceneTime(o, Double.NaN, "x");
                    if (Double.isNaN(x)) {
                        JSONArray pos = o.optJSONArray("position");
                        if (pos == null) pos = o.optJSONArray("at");
                        if (pos != null && pos.length() > 0) x = pos.optDouble(0, 0);
                    }
                    if (Double.isNaN(x)) x = a.length() == 1 ? 0.5 : 0.25 + 0.5 * i / Math.max(1, a.length() - 1);
                    if (x > 1) x = x > 20 ? x / 1080.0 : 0.5 + x / 4.0;
                    if (x < 0) x = 0.5 + x / 4.0;
                    ch.put("x", Math.max(0.08, Math.min(0.92, x)));
                    double y = sceneTime(o, 0.90, "y");
                    if (y > 1) y = y > 20 ? y / 1920.0 : 0.90;
                    ch.put("y", Math.max(0.3, Math.min(0.97, y)));
                    ch.put("scale", o.optDouble("scale", 1.0));
                    ch.put("pose", sceneString(o, "pose", "action", "expression").length() > 0
                        ? sceneString(o, "pose", "action") : "bob");
                    ch.put("shirt", sceneString(o, "shirt", "color", "outfitColor", "top").length() > 0
                        ? sceneString(o, "shirt", "color", "outfitColor", "top") : shirts[i % shirts.length]);
                    ch.put("pants", sceneString(o, "pants", "bottom").length() > 0
                        ? sceneString(o, "pants", "bottom") : "#3c3c6e");
                    ch.put("skin", sceneString(o, "skin").length() > 0 ? sceneString(o, "skin") : "#ffd6b2");
                    ch.put("hair", sceneString(o, "hair", "hairColor").length() > 0
                        ? sceneString(o, "hair", "hairColor") : "#33261e");
                    ch.put("head", sceneString(o, "head", "headwear"));
                } else {
                    ch.put("name", String.valueOf(item));
                    ch.put("x", a.length() == 1 ? 0.5 : 0.25 + 0.5 * i / Math.max(1, a.length() - 1));
                    ch.put("y", 0.90); ch.put("scale", 1.0); ch.put("pose", "bob");
                    ch.put("shirt", shirts[i % shirts.length]); ch.put("pants", "#3c3c6e");
                    ch.put("skin", "#ffd6b2"); ch.put("hair", "#33261e"); ch.put("head", "");
                }
                out.put(ch);
            }
        } else if (raw instanceof JSONObject) {
            JSONObject map = (JSONObject) raw;
            java.util.Iterator<String> it = map.keys();
            int i = 0;
            while (it.hasNext()) {
                String name = it.next();
                JSONObject o = map.optJSONObject(name);
                JSONObject wrap = new JSONObject();
                if (o != null) {
                    java.util.Iterator<String> kit = o.keys();
                    while (kit.hasNext()) { String k = kit.next(); wrap.put(k, o.opt(k)); }
                }
                if (!wrap.has("name")) wrap.put("name", name);
                JSONArray one = normalizeCharacters(new JSONArray().put(wrap));
                if (one.length() > 0) {
                    JSONObject ch = one.getJSONObject(0);
                    if (!ch.has("shirt") || ch.optString("shirt").length() == 0)
                        ch.put("shirt", shirts[i % shirts.length]);
                    out.put(ch);
                }
                i++;
            }
        }
        return out;
    }
    private JSONArray normalizeScenes(JSONArray raw, JSONObject story) throws Exception {
        List<JSONObject> items = new ArrayList<JSONObject>();
        if (raw != null) for (int i = 0; i < raw.length(); i++) {
            Object item = raw.opt(i);
            JSONObject s = new JSONObject();
            if (item instanceof JSONObject) {
                JSONObject o = (JSONObject) item;
                double start = sceneTime(o, Double.NaN, "start", "startTime", "from", "begin", "t0", "time", "at", "t", "startMs", "start_ms");
                double end = sceneTime(o, Double.NaN, "end", "endTime", "to", "until", "t1", "endMs", "end_ms");
                double dur = sceneTime(o, Double.NaN, "duration", "dur", "length", "durationMs", "durMs");
                if (Double.isNaN(start)) start = items.isEmpty() ? 0 : items.get(items.size() - 1).optDouble("end", 0);
                if (Double.isNaN(end)) end = start + (Double.isNaN(dur) || dur <= 0 ? 2.5 : dur);
                if (end <= start) end = start + (Double.isNaN(dur) || dur <= 0 ? 2.5 : dur);
                s.put("start", start); s.put("end", end);
                String bg = sceneString(o, "bg", "backgroundColor", "sky", "color");
                if (bg.startsWith("#")) s.put("bg", bg);
                JSONArray sky = null;
                JSONObject setObj = o.optJSONObject("set");
                if (story != null && o.optString("set", "").length() > 0) {
                    JSONObject sets = story.optJSONObject("sets");
                    if (sets != null) setObj = sets.optJSONObject(o.optString("set", ""));
                }
                if (setObj != null) {
                    JSONObject skyObj = setObj.optJSONObject("sky");
                    if (skyObj != null) sky = skyObj.optJSONArray("colors");
                    JSONObject ground = setObj.optJSONObject("ground");
                    if (ground != null && ground.optString("color", "").startsWith("#"))
                        s.put("ground", ground.optString("color"));
                }
                if (sky != null && sky.length() > 0) {
                    s.put("bg", sky.optString(0, "#7cc3ee"));
                    if (sky.length() > 1) s.put("bg2", sky.optString(1, "#ffe3b0"));
                }
                if (!s.has("bg")) s.put("bg", "#7cc3ee");
                if (!s.has("bg2")) s.put("bg2", sceneString(o, "bg2", "background2").length() > 0
                    ? sceneString(o, "bg2", "background2") : "#ffe3b0");
                if (!s.has("ground")) s.put("ground", "#e8cf9f");
                s.put("house", sceneString(o, "house").length() > 0 ? sceneString(o, "house") : "#f1e4c3");
                String sign = sceneString(o, "sign", "location", "place");
                if (sign.length() == 0 && o.optString("set", "").length() > 0)
                    sign = o.optString("set", "").replace('_', ' ').toUpperCase(Locale.US);
                if (sign.length() > 0) s.put("sign", sign);
                String img = sceneString(o, "image", "background", "bgImage", "src", "file");
                if (img.length() > 0 && hasExt(img, ".png", ".jpg", ".jpeg", ".webp")) s.put("image", img);
                s.put("speaker", sceneString(o, "speaker", "who", "character"));
                s.put("subtitle", sceneString(o, "subtitle", "text", "dialogue", "line", "caption", "narration"));
                Object chars = o.has("characters") ? o.opt("characters")
                    : o.has("cast") ? o.opt("cast")
                    : o.has("actors") ? o.opt("actors")
                    : o.has("stage") ? o.opt("stage") : null;
                if (chars != null) s.put("characters", normalizeCharacters(chars));
                Object props = o.has("props") ? o.opt("props") : o.has("objects") ? o.opt("objects") : null;
                if (props instanceof JSONArray) s.put("props", props);
            } else {
                double start = items.isEmpty() ? 0 : items.get(items.size() - 1).optDouble("end", 0);
                s.put("start", start); s.put("end", start + 2.5);
                s.put("bg", "#7cc3ee"); s.put("bg2", "#ffe3b0"); s.put("ground", "#e8cf9f");
                s.put("house", "#f1e4c3"); s.put("subtitle", String.valueOf(item));
            }
            items.add(s);
        }
        java.util.Collections.sort(items, new java.util.Comparator<JSONObject>() {
            public int compare(JSONObject a, JSONObject b) {
                double d = a.optDouble("start", 0) - b.optDouble("start", 0);
                return d < 0 ? -1 : d > 0 ? 1 : 0;
            }
        });
        // Isi end dari start adegan berikut bila end awal hanya tebakan tumpang tindih.
        for (int i = 0; i + 1 < items.size(); i++) {
            JSONObject cur = items.get(i), nxt = items.get(i + 1);
            if (cur.optDouble("end", 0) > nxt.optDouble("start", 0) + 0.001
                    && nxt.optDouble("start", 0) > cur.optDouble("start", 0))
                cur.put("end", nxt.optDouble("start", 0));
        }
        JSONArray out = new JSONArray();
        for (JSONObject s : items) out.put(s);
        return out;
    }
    private JSONArray scenesFromLines(JSONArray lines) throws Exception {
        JSONArray raw = new JSONArray();
        for (int i = 0; i < lines.length(); i++) {
            Object item = lines.opt(i);
            if (item instanceof JSONObject) raw.put(item);
            else raw.put(new JSONObject().put("text", String.valueOf(item)));
        }
        return normalizeScenes(raw, null);
    }
    private void attachLinesToScenes(JSONArray scenes, JSONArray lines) throws Exception {
        if (scenes == null || lines == null) return;
        for (int i = 0; i < lines.length(); i++) {
            JSONObject line = lines.optJSONObject(i);
            if (line == null) continue;
            double t = sceneTime(line, -1, "t", "start", "time", "at", "startMs");
            String text = sceneString(line, "text", "line", "dialogue", "subtitle");
            if (text.length() == 0) continue;
            for (int j = 0; j < scenes.length(); j++) {
                JSONObject s = scenes.getJSONObject(j);
                if (t >= s.optDouble("start", 0) - 0.001 && t < s.optDouble("end", 0)) {
                    if (s.optString("subtitle", "").length() == 0) {
                        s.put("subtitle", text);
                        String who = sceneString(line, "who", "speaker", "character");
                        if (who.length() > 0 && s.optString("speaker", "").length() == 0) s.put("speaker", who);
                    }
                    break;
                }
            }
        }
    }
    private String foundFilesSummary(List<File> files, File base) {
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(files.size(), 30);
        for (int i = 0; i < limit; i++) {
            if (i > 0) sb.append(", ");
            sb.append(relPath(base, files.get(i)));
        }
        if (files.size() > limit) sb.append(", … (+").append(files.size() - limit).append(" file lain)");
        return sb.length() == 0 ? "(ZIP kosong)" : sb.toString();
    }
    /** Kembalikan {manifest ternormalisasi, folder paket}. */
    private Object[] normalizePackage(File base) throws Exception {
        List<File> files = new ArrayList<File>();
        collectFiles(base, files);
        log("Deteksi paket: " + files.size() + " file ditemukan: " + foundFilesSummary(files, base));
        // Kandidat manifest: manifest.json terdekat root; alternatif render/config/project.json.
        File manifestFile = findByName(files, base, "manifest.json");
        if (manifestFile == null) {
            String[] altNames = {"render.json", "render-manifest.json", "config.json", "project.json", "package.json"};
            for (String alt : altNames) {
                File cand = findByName(files, base, alt);
                if (cand == null) continue;
                try {
                    JSONObject test = new JSONObject(readText(cand));
                    if (test.has("scenes") || test.has("shots") || test.has("timeline")
                            || test.has("segments") || test.has("clips") || test.has("lines")
                            || test.has("mode") || test.has("entry") || test.has("model") || test.has("gltf") || test.has("duration")
                            || test.has("durationMs") || test.has("fps") || test.has("frameRate")
                            || test.has("resolution") || test.has("title") || test.has("project")
                            || test.has("video")) {
                        manifestFile = cand;
                        log("Manifest alternatif dipakai: " + relPath(base, cand));
                        break;
                    }
                } catch (Exception ignored) {}
            }
        }
        File storyFile = findByName(files, base, "story.json", "storyboard.json", "script.json", "episode.json");
        File htmlFile = findHtml(files, base);
        List<File> frameSeq = findFrameSequence(files, base);
        File audioFound = findAudioFile(files, base);
        File modelFound = null;
        {
            File pref = findByName(files, base, "model.glb", "scene.glb", "model.gltf", "scene.gltf", "animasi.glb", "animation.glb");
            if (pref != null) modelFound = pref;
            else {
                int bestScore = Integer.MAX_VALUE;
                for (File f : files) if (hasExt(f.getName(), ".glb", ".gltf")) {
                    int score = depthOf(relPath(base, f)) * 10 + (hasExt(f.getName(), ".glb") ? 0 : 1);
                    if (score < bestScore) { bestScore = score; modelFound = f; }
                }
            }
            if (modelFound != null) log("Model glTF terdeteksi: " + relPath(base, modelFound)
                + " (" + modelFound.length() + " byte)");
        }

        File dir = base;
        JSONObject mf = new JSONObject();
        boolean synthesized = false;
        if (manifestFile != null) {
            dir = manifestFile.getParentFile();
            try { mf = new JSONObject(readText(manifestFile)); }
            catch (Exception e) {
                log("Manifest " + relPath(base, manifestFile) + " tidak bisa dibaca (" + e.getMessage()
                    + ") — dicoba sintesis dari file lain.");
                mf = new JSONObject(); synthesized = true;
            }
            if (!dir.equals(base)) log("Paket berada di folder bersarang: " + relPath(base, dir) + "/");
        } else {
            synthesized = true;
            // Root = folder bersama file kunci terdekat root.
            // Bila semua file berada dalam satu folder pembungkus, folder itu root-nya;
            // bila file tersebar, root adalah root ZIP.
            String top = null; boolean singleTop = !files.isEmpty();
            for (File f : files) {
                String rel = relPath(base, f);
                int slash = rel.indexOf('/');
                if (slash < 0) { singleTop = false; break; }
                String seg = rel.substring(0, slash);
                if (top == null) top = seg;
                else if (!top.equals(seg)) { singleTop = false; break; }
            }
            if (singleTop && top != null) dir = new File(base, top);
            if (!dir.equals(base)) log("Tanpa manifest; root paket ditebak: " + relPath(base, dir) + "/");
            log("manifest.json tidak ada — manifest disintesis dari file yang ditemukan.");
        }
        JSONObject story = null;
        if (storyFile != null) {
            try {
                story = new JSONObject(readText(storyFile));
                log("Story ditemukan: " + relPath(base, storyFile)
                    + (story.optString("title", "").length() > 0 ? " — " + story.optString("title", "") : ""));
            } catch (Exception e) {
                log("Story " + relPath(base, storyFile) + " tidak valid JSON: " + e.getMessage());
            }
        }
        // Gabung field story yang belum ada di manifest.
        if (story != null) {
            String[] mergeKeys = {"title", "subtitle", "fps", "duration", "size", "width", "height"};
            for (String k : mergeKeys)
                if (!mf.has(k) && story.has(k)) mf.put(k, story.opt(k));
        }
        // --- Alias judul / resolusi / fps ---
        String title = aliasString(mf, "title", "name", "judul", "projectTitle", "episodeTitle");
        if (title.length() == 0 && story != null) title = story.optString("title", "");
        if (title.length() == 0) title = dir.equals(base) ? "Paket Render" : dir.getName();
        mf.put("title", title.replace('\n', ' ').trim());
        int w = (int) Math.round(aliasDouble(mf, 0, "width", "w"));
        int h = (int) Math.round(aliasDouble(mf, 0, "height", "h"));
        Object res = aliasValue(mf, "resolution", "size", "dimensions", "canvasSize", "outputSize");
        if ((w <= 0 || h <= 0) && res instanceof JSONArray) {
            JSONArray a = (JSONArray) res;
            if (a.length() >= 2) { w = a.optInt(0, 0); h = a.optInt(1, 0); }
        } else if ((w <= 0 || h <= 0) && res instanceof JSONObject) {
            JSONObject o = (JSONObject) res;
            w = o.optInt("width", o.optInt("w", 0)); h = o.optInt("height", o.optInt("h", 0));
        } else if ((w <= 0 || h <= 0) && res != null) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*[x×]\\s*(\\d+)")
                .matcher(String.valueOf(res));
            if (m.find()) { w = Integer.parseInt(m.group(1)); h = Integer.parseInt(m.group(2)); }
        }
        if (w <= 0 || h <= 0) { w = 1080; h = 1920; log("Resolusi manifest tidak ada — default 1080x1920."); }
        if ((w % 2) != 0) w++;
        if ((h % 2) != 0) h++;
        w = Math.max(144, Math.min(2160, w)); h = Math.max(144, Math.min(3840, h));
        String orient = aliasString(mf, "orientation", "orientasi").toLowerCase(Locale.US);
        if ((orient.contains("landscape") || orient.contains("horizontal")) && w < h) {
            int tmp = w; w = h; h = tmp;
            log("Orientasi manifest landscape — resolusi ditukar jadi " + w + "x" + h + ".");
        } else if ((orient.contains("portrait") || orient.contains("vertical")) && w > h) {
            int tmp = w; w = h; h = tmp;
            log("Orientasi manifest portrait — resolusi ditukar jadi " + w + "x" + h + ".");
        }
        mf.put("width", w); mf.put("height", h);
        mf.put("orientation", orientationName(w, h));
        double fpsD = aliasDouble(mf, 0, "fps", "frameRate", "framerate", "frame_rate", "framesPerSecond");
        int fps = fpsD > 0 ? (int) Math.round(fpsD) : (frameSeq != null ? 24 : 30);
        if (fps < 1) fps = 30;
        if (fps > 60) { log("FPS manifest " + fps + " dibatasi ke 60."); fps = 60; }
        mf.put("fps", fps);
        int bitrate = (int) Math.round(aliasDouble(mf, 0, "bitrate", "videoBitrate", "bitRate"));
        if (bitrate > 0 && bitrate < 100000) bitrate *= 1000; // kbps -> bps
        if (bitrate > 0) mf.put("bitrate", bitrate);

        // --- Adegan dari alias / story ---
        JSONArray rawScenes = aliasArray(mf, "scenes", "shots", "timeline", "segments", "clips");
        String scenesKey = mf.has("scenes") ? "scenes" : rawScenes != null ? "shots/timeline/segments/clips" : "";
        if (rawScenes == null && story != null) {
            rawScenes = story.optJSONArray("scenes");
            if (rawScenes == null) rawScenes = story.optJSONArray("shots");
            if (rawScenes != null) scenesKey = "story.shots/scenes";
        }
        JSONArray scenes = rawScenes != null ? normalizeScenes(rawScenes, story) : null;
        JSONArray lines = aliasArray(mf, "lines", "dialogue", "dialogues", "subtitles");
        if (lines == null && story != null) lines = story.optJSONArray("lines");
        if ((scenes == null || scenes.length() == 0) && lines != null && lines.length() > 0) {
            scenes = scenesFromLines(lines);
            scenesKey = "lines/dialogue";
        } else if (scenes != null && lines != null) {
            attachLinesToScenes(scenes, lines);
        }
        if (lines != null && lines.length() > 0) mf.put("lines", lines);
        if (scenes != null && scenes.length() > 0) {
            mf.put("scenes", scenes);
            if (!"scenes".equals(scenesKey)) log("Adegan diambil dari kunci alternatif: " + scenesKey
                + " (" + scenes.length() + " adegan).");
        }

        // --- Audio ---
        String audioRel = aliasString(mf, "audio", "audioFile", "sound", "voice", "voiceover", "narration", "music");
        File audioFile = null;
        if (audioRel.length() > 0) {
            File cand = new File(dir, audioRel);
            if (cand.exists() && cand.isFile()) audioFile = cand;
            else {
                String baseName = new File(audioRel).getName();
                for (File f : files) if (f.getName().equalsIgnoreCase(baseName)) { audioFile = f; break; }
                if (audioFile != null) log("Audio manifest '" + audioRel + "' ditemukan di " + relPath(base, audioFile) + ".");
                else log("Audio manifest '" + audioRel + "' tidak ada di ZIP — dicari file audio lain.");
            }
        }
        if (audioFile == null) audioFile = audioFound;
        if (audioFile != null) {
            mf.put("audio", relPath(dir, audioFile));
            log("Audio terdeteksi: " + relPath(base, audioFile));
        } else if (mf.has("audio")) mf.remove("audio");

        // --- Model glTF/GLB (ekspor Blender) ---
        String modelRel = aliasString(mf, "model", "modelFile", "gltf", "glb", "file3d", "modelPath", "mesh");
        File modelFile = null;
        if (modelRel.length() > 0 && hasExt(modelRel, ".glb", ".gltf")) {
            File cand = new File(dir, modelRel);
            if (cand.exists() && cand.isFile()) modelFile = cand;
            else {
                String baseName = new File(modelRel).getName();
                for (File f : files) if (f.getName().equalsIgnoreCase(baseName)) { modelFile = f; break; }
                if (modelFile != null) log("Model manifest '" + modelRel + "' ditemukan di " + relPath(base, modelFile) + ".");
                else log("Model manifest '" + modelRel + "' tidak ada di ZIP — dicari file .glb/.gltf lain.");
            }
        }
        if (modelFile == null) modelFile = modelFound;
        if (modelFile != null) mf.put("model", relPath(dir, modelFile));
        else if (mf.has("model")) mf.remove("model");

        // --- Entry HTML ---
        String entryRel = aliasString(mf, "entry", "html", "entryHtml", "main", "index", "engine", "entryFile");
        File entryFile = null;
        if (entryRel.length() > 0 && hasExt(entryRel, ".html", ".htm")) {
            File cand = new File(dir, entryRel);
            if (cand.exists() && cand.isFile()) entryFile = cand;
            else {
                String baseName = new File(entryRel).getName();
                for (File f : files) if (f.getName().equalsIgnoreCase(baseName)) { entryFile = f; break; }
            }
        }
        if (entryFile == null) entryFile = htmlFile;
        boolean htmlLooks3d = false;
        if (entryFile != null) {
            mf.put("entry", relPath(dir, entryFile));
            try {
                String html = readText(entryFile);
                String low = html.toLowerCase(Locale.US);
                htmlLooks3d = html.contains("RenderLokal3D") || low.contains("three") || low.contains("webgl")
                    || low.contains("<canvas");
                if (!html.contains("RenderLokal3D"))
                    log("Peringatan: entry HTML tidak punya window.RenderLokal3D — render 3D mungkin gagal "
                        + "di tahap init (kontrak init/renderFrame wajib).");
            } catch (Exception ignored) {}
            log("Entry HTML terdeteksi: " + relPath(base, entryFile) + (htmlLooks3d ? " (terlihat 3D/canvas)" : ""));
        }

        // --- Mode ---
        String modeRaw = aliasString(mf, "mode", "type", "renderMode", "engineType", "kind").toLowerCase(Locale.US);
        String mode = "";
        if (modeRaw.contains("gltf") || modeRaw.contains("glb") || modeRaw.contains("blender")) mode = "gltf";
        else if (modeRaw.contains("3d") || modeRaw.contains("three") || modeRaw.contains("webgl")
                || modeRaw.contains("html") || modeRaw.contains("webview")) mode = "3d";
        else if (modeRaw.contains("frame") || modeRaw.contains("image") || modeRaw.contains("sequence")) mode = "frames";
        else if (modeRaw.contains("2d") || modeRaw.contains("canvas") || modeRaw.contains("scene")) mode = "2d";
        else if (modeRaw.length() > 0) log("Mode manifest '" + modeRaw + "' tidak dikenal — mode ditebak dari isi ZIP.");
        boolean hasScenes = scenes != null && scenes.length() > 0;
        if (mode.length() == 0) {
            if (modelFile != null) mode = "gltf";
            else if (entryFile != null && (htmlLooks3d || !hasScenes)) mode = "3d";
            else if (hasScenes) mode = "2d";
            else if (frameSeq != null) mode = "frames";
            else if (entryFile != null) mode = "3d";
            if (mode.length() > 0) log("Mode ditebak dari isi ZIP: " + mode + ".");
        }
        if ("gltf".equals(mode) && modelFile == null) {
            if (entryFile != null) { log("Mode gltf tanpa model .glb/.gltf — beralih ke mode 3d."); mode = "3d"; }
            else if (hasScenes) { log("Mode gltf tanpa model — beralih ke mode 2d dari adegan."); mode = "2d"; }
            else if (frameSeq != null) { log("Mode gltf tanpa model — beralih ke urutan frame."); mode = "frames"; }
        }
        if ("3d".equals(mode) && entryFile == null) {
            if (hasScenes) { log("Mode 3d tanpa entry HTML — beralih ke mode 2d dari adegan."); mode = "2d"; }
            else if (frameSeq != null) { log("Mode 3d tanpa entry HTML — beralih ke urutan frame."); mode = "frames"; }
        }
        if ("2d".equals(mode) && !hasScenes) {
            if (entryFile != null) { log("Mode 2d tanpa adegan tetapi ada entry HTML — beralih ke mode 3d."); mode = "3d"; }
            else if (frameSeq != null) { log("Mode 2d tanpa adegan — beralih ke urutan frame."); mode = "frames"; }
        }
        if ("frames".equals(mode) && frameSeq == null) {
            if (hasScenes) mode = "2d";
            else if (entryFile != null) mode = "3d";
        }
        if (mode.length() == 0 || ("2d".equals(mode) && !hasScenes)
                || ("3d".equals(mode) && entryFile == null)
                || ("gltf".equals(mode) && modelFile == null)
                || ("frames".equals(mode) && frameSeq == null)) {
            throw new Exception("Paket ZIP tidak didukung. Isi yang ditemukan: " + foundFilesSummary(files, base)
                + ". Yang bisa dirender: (1) manifest.json + scenes/shots, (2) engine.html/index.html "
                + "mode 3D (window.RenderLokal3D), (3) model.glb/model.gltf ekspor Blender, "
                + "(4) story.json, atau (5) folder frames/ berisi "
                + "gambar berurutan frame_0001.png dst. Audio .m4a/.wav/.mp3 opsional.");
        }
        mf.put("mode", mode);
        if ("frames".equals(mode)) {
            JSONArray frames = new JSONArray();
            for (File f : frameSeq) frames.put(relPath(dir, f));
            mf.put("frames", frames);
            mf.put("sourceFps", fps);
            log("Mode urutan frame: " + frames.length() + " gambar dari "
                + relPath(base, frameSeq.get(0).getParentFile()) + "/");
        }

        // --- Durasi ---
        double dur = aliasDouble(mf, 0, "duration", "durationSec", "durationSeconds", "length", "totalDuration", "runtime");
        if (dur <= 0) {
            double durMs = aliasDouble(mf, 0, "durationMs", "duration_ms", "lengthMs");
            if (durMs > 0) dur = durMs / 1000.0;
        }
        if (dur <= 0 && hasScenes) {
            for (int i = 0; i < scenes.length(); i++)
                dur = Math.max(dur, scenes.getJSONObject(i).optDouble("end", 0));
            if (dur > 0) log("Durasi diambil dari adegan terakhir: " + dur + " detik.");
        }
        if (dur <= 0 && "frames".equals(mode)) {
            dur = frameSeq.size() / (double) fps;
            log("Durasi diambil dari jumlah frame/" + fps + "fps: " + dur + " detik.");
        }
        if (dur <= 0 && audioFile != null) {
            dur = probeAudioDuration(audioFile);
            if (dur > 0) log("Durasi diambil dari audio: " + dur + " detik.");
        }
        if (dur <= 0) {
            dur = 10;
            log("Durasi tidak diketahui — dipakai 10 detik. Tambahkan \"duration\" di manifest bila salah.");
        }
        if (dur > 600) { log("Durasi " + dur + " detik dibatasi ke 600 detik."); dur = 600; }
        mf.put("duration", dur);
        if (synthesized) log("Manifest hasil sintesis: " + mf.optString("title") + " mode=" + mode
            + " " + w + "x" + h + " @" + fps + "fps " + dur + "s.");
        log("Mode terdeteksi: " + mode
            + ("3d".equals(mode) ? " entry=" + mf.optString("entry", "") : "")
            + ("gltf".equals(mode) ? " model=" + mf.optString("model", "") : "")
            + ("2d".equals(mode) ? " adegan=" + (hasScenes ? scenes.length() : 0) : "")
            + ("frames".equals(mode) ? " frame=" + frameSeq.size() : "")
            + " audio=" + (audioFile != null ? relPath(base, audioFile) : "tidak ada") + ".");
        return new Object[]{mf, dir};
    }
    private String readText(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] b = new byte[8192]; int n;
        while ((n = in.read(b)) > 0) bos.write(b, 0, n);
        in.close();
        return bos.toString("UTF-8");
    }
    private void validateManifest(JSONObject mf, File dir) throws Exception {
        int w = mf.optInt("width", 1080), h = mf.optInt("height", 1920);
        int fps = mf.optInt("fps", 30);
        double dur = mf.optDouble("duration", 0);
        if (w < 144 || w > 2160 || h < 144 || h > 3840 || (w % 2) != 0 || (h % 2) != 0)
            throw new Exception("width/height tidak valid (harus genap): " + w + "x" + h);
        if (fps < 1 || fps > 60) throw new Exception("fps tidak valid: " + fps);
        if (dur <= 0 || dur > 600) throw new Exception("duration tidak valid: " + dur);
        String mode = mf.optString("mode", "2d");
        int sceneCount = 0;
        String dirCanon = dir.getCanonicalPath();
        if ("gltf".equals(mode)) {
            String model = mf.optString("model", "model.glb");
            File modf = new File(dir, model);
            if (!modf.exists()) throw new Exception("mode gltf: model tidak ada di ZIP: " + model);
            if (!modf.getCanonicalPath().startsWith(dirCanon + File.separator))
                throw new Exception("mode gltf: model di luar paket ditolak: " + model);
            if (model.toLowerCase(Locale.US).endsWith(".glb")) {
                FileInputStream fis = new FileInputStream(modf);
                byte[] magic = new byte[4]; int n = fis.read(magic); fis.close();
                if (n < 4 || magic[0] != 'g' || magic[1] != 'l' || magic[2] != 'T' || magic[3] != 'F')
                    throw new Exception("mode gltf: " + model + " bukan GLB valid (magic glTF tidak ada)");
            } else {
                try {
                    JSONObject g = new JSONObject(readText(modf));
                    if (!g.has("asset")) log("Peringatan: .gltf tanpa field asset — tetap dicoba.");
                    else log("glTF asset version: " + g.optJSONObject("asset").optString("version", "?")
                        + " generator: " + g.optJSONObject("asset").optString("generator", "?"));
                } catch (Exception e) { throw new Exception("mode gltf: " + model + " bukan JSON glTF valid: " + e.getMessage()); }
            }
            log("Mode glTF/GLB Blender: model=" + model + " (" + modf.length() + " byte)"
                + (mf.has("animation") ? " animasi=" + mf.optString("animation") : " animasi=semua klip"));
        } else if ("3d".equals(mode)) {
            String entry = mf.optString("entry", "engine.html");
            File ef = new File(dir, entry);
            if (!ef.exists()) throw new Exception("mode 3d: entry tidak ada di ZIP: " + entry);
            if (!ef.getCanonicalPath().startsWith(dirCanon + File.separator)
                    && !ef.getCanonicalPath().equals(dirCanon))
                throw new Exception("mode 3d: entry di luar paket ditolak: " + entry);
            log("Mode 3D Three.js: entry=" + entry + " (" + ef.length() + " byte)");
        } else if ("frames".equals(mode)) {
            JSONArray frames = mf.optJSONArray("frames");
            if (frames == null || frames.length() == 0)
                throw new Exception("mode urutan frame: daftar frame kosong");
            for (int i = 0; i < frames.length(); i++) {
                File ff = new File(dir, frames.optString(i, ""));
                if (!ff.exists()) throw new Exception("frame tidak ada di ZIP: " + frames.optString(i, ""));
                if (!ff.getCanonicalPath().startsWith(dirCanon + File.separator))
                    throw new Exception("frame di luar paket ditolak: " + frames.optString(i, ""));
            }
            log("Mode urutan frame: " + frames.length() + " gambar.");
        } else if ("2d".equals(mode)) {
            JSONArray scenes = mf.optJSONArray("scenes");
            if (scenes == null || scenes.length() == 0)
                throw new Exception("Tidak ada adegan yang bisa dirender (scenes/shots/timeline kosong "
                    + "dan tidak ada engine.html/story.json/frames di ZIP).");
            sceneCount = scenes.length();
            for (int i = 0; i < scenes.length(); i++) {
                JSONObject sc = scenes.getJSONObject(i);
                if (sc.optDouble("end", 0) <= sc.optDouble("start", 0))
                    throw new Exception("adegan " + i + ": end harus > start");
                String img = sc.optString("image", "");
                if (img.length() > 0 && !new File(dir, img).exists()) {
                    log("Peringatan: gambar adegan " + i + " tidak ada (" + img + ") — latar prosedural dipakai.");
                    sc.remove("image");
                }
            }
        } else throw new Exception("manifest.mode tidak dikenal: " + mode + " (pakai 2d, 3d, gltf, atau frames)");
        if (mf.has("audio") && !mf.isNull("audio")) {
            String a = mf.optString("audio", "");
            if (a.length() > 0 && !new File(dir, a).exists()) {
                log("Peringatan: file audio tidak ada di ZIP: " + a + " — render tanpa audio.");
                mf.remove("audio");
            }
        }
        log("Validasi manifest lolos: mode=" + mode + " " + w + "x" + h + " " + orientationName(w, h)
            + " @" + fps + "fps " + dur + "s"
            + (sceneCount > 0 ? ", " + sceneCount + " adegan" : "") + ".");
    }
    private void startRenderPackage() {
        if (rendering || pkgManifest == null) return;
        final JSONObject mf = pkgManifest;
        final File dir = pkgDir;
        final int resPos = Math.max(0, Math.min(RES_W.length - 1, spRes.getSelectedItemPosition()));
        final int chosenW = RES_W[resPos];
        final int chosenH = RES_H[resPos];
        final int chosenFps = new int[]{24, 30, 60}[spFps.getSelectedItemPosition()];
        cancelled = false;
        runOnUiThread(new Runnable() { public void run() {
            if (tvBanner != null) tvBanner.setVisibility(android.view.View.GONE);
            setBtnEnabled(btnOpen, false); setBtnEnabled(btnShare, false);
        }});
        setUiRendering(true);
        progress(0);
        startBackgroundRender("paket ZIP");
        new Thread(new Runnable() { public void run() {
            long t0 = System.currentTimeMillis();
            try {
                log("=== RENDER PAKET: " + mf.optString("title", "") + " ===");
                File out = renderPackage(mf, dir, chosenW, chosenH, chosenFps);
                if (cancelled) { showResult("DIBATALKAN", tr("Dibatalkan oleh pengguna sebelum selesai.","Cancelled by user before finishing.")); return; }
                lastFile = out;
                lastUri = publish(out);
                log("Dipublikasikan ke galeri: Movies/RenderLokal/" + out.getName());
                saveLogBeside(out);
                showResult("BERHASIL", "File: Movies/RenderLokal/" + out.getName()
                    + " (" + String.format(Locale.US, "%.1f", out.length() / 1048576.0) + " MB)");
                saveLogBeside(out);
                runOnUiThread(new Runnable() { public void run() {
                    Toast.makeText(MainActivity.this, tr("✅ Render berhasil 🎉","✅ Render succeeded 🎉"), Toast.LENGTH_LONG).show();
                }});
            } catch (final Exception e) {
                logError("render paket", e);
                if (cancelled) showResult("DIBATALKAN", tr("Dibatalkan oleh pengguna.","Cancelled by user."));
                else showResult("GAGAL", tr("Penyebab: ","Cause: ") + e.getMessage());
                if (lastFile != null) saveLogBeside(lastFile);
            } finally { stopBackgroundRender(cancelled ? tr("⛔ Render dibatalkan","⛔ Render cancelled") : tr("Render selesai — lihat banner di aplikasi","Render finished — see banner in app")); setUiRendering(false); }
        }}).start();
    }

    private void openLast() {
        if (lastUri == null) return;
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(lastUri, "video/mp4");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(i); } catch (Exception e) { Toast.makeText(this, tr("Tidak ada pemutar video","No video player found"), Toast.LENGTH_SHORT).show(); }
    }
    private void shareLast() {
        if (lastUri == null) return;
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("video/mp4");
        i.putExtra(Intent.EXTRA_STREAM, lastUri);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, tr("Bagikan video", "Share video")));
    }

    /** Salin file hasil ke MediaStore Movies/RenderLokal supaya muncul di galeri. */
    private Uri publish(File src) throws Exception {
        String name = src.getName();
        ContentResolver cr = getContentResolver();
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Video.Media.DISPLAY_NAME, name);
        cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        Uri uri;
        if (Build.VERSION.SDK_INT >= 29) {
            cv.put("relative_path", Environment.DIRECTORY_MOVIES + "/RenderLokal");
            cv.put("is_pending", 1);
            uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new Exception("MediaStore menolak");
            OutputStream os = cr.openOutputStream(uri);
            FileInputStream in = new FileInputStream(src);
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            in.close(); os.close();
            cv.clear(); cv.put("is_pending", 0);
            cr.update(uri, cv, null, null);
            return uri;
        } else {
            cv.put(MediaStore.Video.Media.DATA, src.getAbsolutePath());
            uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
            return uri != null ? uri : Uri.fromFile(src);
        }
    }

    // ---------- Encoder ----------
    interface FrameDrawer { void draw(Canvas c, int w, int h, double t) throws Exception; }
    static class AudioTrack {
        MediaFormat format;
        List<byte[]> samples = new ArrayList<byte[]>();
        List<Long> ptsUs = new ArrayList<Long>();
        List<Integer> flags = new ArrayList<Integer>();
    }
    private File renderGeneric(int w, int h, int fps, double durSec, int bitrate,
                               File audioFile, String outPrefix, FrameDrawer drawer) throws Exception {
        File dir = new File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "RenderLokal");
        if (!dir.exists()) dir.mkdirs();
        String name = outPrefix + "-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".mp4";
        File outFile = new File(dir, name);
        lastFile = outFile;
        AudioTrack audio = null;
        if (audioFile != null) {
            log("Menyiapkan audio: " + audioFile.getName() + " (" + audioFile.length() + " byte)");
            audio = prepareAudio(audioFile);
            log("Audio siap: " + audio.samples.size() + " sample AAC, format " + audio.format);
        }
        log("Encoder video: AVC " + w + "x" + h + " @" + fps + "fps bitrate " + bitrate
            + ", durasi " + durSec + "s, total " + (int) Math.round(fps * durSec) + " frame");
        log("Output: " + outFile.getAbsolutePath());

        MediaFormat fmt = MediaFormat.createVideoFormat("video/avc", w, h);
        fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        fmt.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
        fmt.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        MediaCodec codec = MediaCodec.createEncoderByType("video/avc");
        codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        Surface input = codec.createInputSurface();
        codec.start();

        MediaMuxer muxer = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        int track = -1;
        boolean muxStarted = false;
        GlBlit gl = new GlBlit(input, w, h);
        int total = (int) Math.round(fps * durSec);
        long renderT0 = System.currentTimeMillis();
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        try {
            for (int f = 0; f < total && !cancelled; f++) {
                double t = f / (double) fps;
                Canvas c = gl.lockCanvas();
                drawer.draw(c, w, h, t);
                gl.unlockAndBlit(f * 1000000000L / fps);
                // drain
                int idx;
                while ((idx = codec.dequeueOutputBuffer(info, 0)) != MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = muxer.addTrack(codec.getOutputFormat());
                        int at = audio != null ? muxer.addTrack(audio.format) : -1;
                        muxer.start(); muxStarted = true;
                        log("Muxer start, track video=" + track + (audio != null ? " audio=" + at : ""));
                        if (audio != null) writeAudio(muxer, at, audio);
                    } else if (idx >= 0) {
                        ByteBuffer buf = codec.getOutputBuffer(idx);
                        if (buf != null && info.size > 0 && muxStarted
                                && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            buf.position(info.offset); buf.limit(info.offset + info.size);
                            muxer.writeSampleData(track, buf, info);
                        }
                        codec.releaseOutputBuffer(idx, false);
                    }
                }
                if (f % Math.max(1, total / 50) == 0) progress((int) (100L * f / total));
                if (f > 0 && f % Math.max(1, fps / 2) == 0) {
                    double el = (System.currentTimeMillis() - renderT0) / 1000.0;
                    updateEta(f, total, el);
                    if (f % Math.max(1, fps * 2) == 0) {
                        double speed = f / Math.max(0.1, el);
                        log(String.format(Locale.US,
                            "Frame %d/%d (%.0f%%) • berjalan %s • sisa ~%s • kecepatan %.1f frame/dtk",
                            f, total, 100.0 * f / total, fmtDur(el),
                            fmtDur((total - f) / Math.max(0.01, speed)), speed));
                    }
                }
            }
            codec.signalEndOfInputStream();
            boolean done = false;
            while (!done) {
                int idx = codec.dequeueOutputBuffer(info, 10000);
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (!muxStarted) {
                        track = muxer.addTrack(codec.getOutputFormat());
                        int at = audio != null ? muxer.addTrack(audio.format) : -1;
                        muxer.start(); muxStarted = true;
                        log("Muxer start (akhir), track video=" + track + (audio != null ? " audio=" + at : ""));
                        if (audio != null) writeAudio(muxer, at, audio);
                    }
                } else if (idx >= 0) {
                    ByteBuffer buf = codec.getOutputBuffer(idx);
                    if (buf != null && info.size > 0 && muxStarted
                            && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        buf.position(info.offset); buf.limit(info.offset + info.size);
                        muxer.writeSampleData(track, buf, info);
                    }
                    codec.releaseOutputBuffer(idx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) done = true;
                }
            }
            progress(100);
        } finally {
            gl.release();
            try { codec.stop(); } catch (Exception ignored) {}
            codec.release();
            input.release();
            if (muxStarted) { try { muxer.stop(); } catch (Exception ignored) {} }
            muxer.release();
            if (cancelled && outFile.exists()) outFile.delete();
        }
        log("Render selesai: " + outFile.getName() + " (" + outFile.length() + " byte) dalam "
            + String.format(Locale.US, "%.1f", (System.currentTimeMillis() - renderT0) / 1000.0) + " detik.");
        return outFile;
    }

    // ---------- Audio paket: WAV/MP3 -> AAC, M4A(AAC) passthrough ----------
    private void writeAudio(MediaMuxer muxer, int track, AudioTrack audio) {
        MediaCodec.BufferInfo ai = new MediaCodec.BufferInfo();
        for (int i = 0; i < audio.samples.size(); i++) {
            byte[] s = audio.samples.get(i);
            ByteBuffer bb = ByteBuffer.wrap(s);
            ai.set(0, s.length, audio.ptsUs.get(i), audio.flags.get(i));
            muxer.writeSampleData(track, bb, ai);
        }
        log("Audio ditulis ke muxer: " + audio.samples.size() + " sample.");
    }
    private AudioTrack prepareAudio(File f) throws Exception {
        String name = f.getName().toLowerCase(Locale.US);
        if (name.endsWith(".wav")) {
            log("Audio WAV: parse PCM lalu encode AAC…");
            Object[] pcm = parseWav(f);
            return encodeAac((byte[]) pcm[0], (Integer) pcm[1], (Integer) pcm[2]);
        }
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(f.getAbsolutePath());
        int ti = -1; MediaFormat af = null;
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat fmt = ex.getTrackFormat(i);
            String mime = fmt.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) { ti = i; af = fmt; break; }
        }
        if (ti < 0) { ex.release(); throw new Exception("track audio tidak ditemukan di " + f.getName()); }
        String mime = af.getString(MediaFormat.KEY_MIME);
        log("Track audio: " + mime + " " + af);
        ex.selectTrack(ti);
        try {
            if ("audio/mp4a-latm".equals(mime)) {
                log("Audio AAC: passthrough tanpa encode ulang.");
                AudioTrack at = new AudioTrack();
                at.format = af;
                ByteBuffer buf = ByteBuffer.allocate(256 * 1024);
                while (true) {
                    int n = ex.readSampleData(buf, 0);
                    if (n < 0) break;
                    byte[] s = new byte[n];
                    buf.position(0); buf.get(s);
                    at.samples.add(s);
                    at.ptsUs.add(ex.getSampleTime());
                    at.flags.add((ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                        ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                    ex.advance();
                }
                return at;
            }
            log("Audio " + mime + ": decode ke PCM lalu encode AAC…");
            Object[] pcm = decodeToPcm(ex, af);
            return encodeAac((byte[]) pcm[0], (Integer) pcm[1], (Integer) pcm[2]);
        } finally { ex.release(); }
    }
    private Object[] parseWav(File f) throws Exception {
        byte[] all = new byte[(int) f.length()];
        FileInputStream in = new FileInputStream(f);
        int off = 0, n;
        while (off < all.length && (n = in.read(all, off, all.length - off)) > 0) off += n;
        in.close();
        if (all.length < 44 || all[0] != 'R' || all[1] != 'I' || all[2] != 'F' || all[3] != 'F')
            throw new Exception("WAV tidak valid (bukan RIFF)");
        int channels = 2, sampleRate = 48000, bits = 16, audioFmt = 1;
        byte[] data = null;
        int p = 12;
        while (p + 8 <= all.length) {
            String id = new String(all, p, 4, "US-ASCII");
            int size = le32(all, p + 4);
            if ("fmt ".equals(id)) {
                audioFmt = le16(all, p + 8);
                channels = le16(all, p + 10);
                sampleRate = le32(all, p + 12);
                bits = le16(all, p + 22);
            } else if ("data".equals(id)) {
                int len = Math.min(size, all.length - (p + 8));
                data = new byte[len];
                System.arraycopy(all, p + 8, data, 0, len);
                break;
            }
            p += 8 + size + (size % 2);
        }
        if (data == null) throw new Exception("chunk data WAV tidak ditemukan");
        if (audioFmt != 1 || bits != 16) throw new Exception("WAV harus PCM 16-bit (format=" + audioFmt + " bits=" + bits + ")");
        log("WAV PCM16: " + sampleRate + "Hz " + channels + "ch, " + data.length + " byte");
        return new Object[]{data, sampleRate, channels};
    }
    private int le16(byte[] b, int o) { return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8); }
    private int le32(byte[] b, int o) { return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24); }
    private Object[] decodeToPcm(MediaExtractor ex, MediaFormat af) throws Exception {
        String mime = af.getString(MediaFormat.KEY_MIME);
        MediaCodec dec = MediaCodec.createDecoderByType(mime);
        dec.configure(af, null, null, 0);
        dec.start();
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        int sr = af.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? af.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
        int ch = af.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? af.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        boolean inDone = false, outDone = false;
        try {
            while (!outDone) {
                if (!inDone) {
                    int ii = dec.dequeueInputBuffer(10000);
                    if (ii >= 0) {
                        ByteBuffer ib = dec.getInputBuffer(ii);
                        int n = ex.readSampleData(ib, 0);
                        if (n < 0) {
                            dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            dec.queueInputBuffer(ii, 0, n, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int oi = dec.dequeueOutputBuffer(info, 10000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = dec.getOutputFormat();
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                } else if (oi >= 0) {
                    ByteBuffer ob = dec.getOutputBuffer(oi);
                    if (ob != null && info.size > 0) {
                        byte[] s = new byte[info.size];
                        ob.position(info.offset); ob.get(s);
                        pcm.write(s);
                    }
                    dec.releaseOutputBuffer(oi, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                }
            }
        } finally {
            try { dec.stop(); } catch (Exception ignored) {}
            dec.release();
        }
        log("Decode PCM selesai: " + sr + "Hz " + ch + "ch, " + pcm.size() + " byte");
        return new Object[]{pcm.toByteArray(), sr, ch};
    }
    private AudioTrack encodeAac(byte[] pcm, int sampleRate, int channels) throws Exception {
        if (channels < 1) channels = 1;
        if (channels > 2) channels = 2;
        MediaFormat fmt = MediaFormat.createAudioFormat("audio/mp4a-latm", sampleRate, channels);
        fmt.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        fmt.setInteger(MediaFormat.KEY_BIT_RATE, 128000);
        fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536);
        MediaCodec enc = MediaCodec.createEncoderByType("audio/mp4a-latm");
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        enc.start();
        AudioTrack at = new AudioTrack();
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        int frameBytes = 1024 * channels * 2;
        int pos = 0;
        boolean inDone = false, outDone = false;
        try {
            while (!outDone) {
                if (!inDone) {
                    int ii = enc.dequeueInputBuffer(10000);
                    if (ii >= 0) {
                        ByteBuffer ib = enc.getInputBuffer(ii);
                        ib.clear();
                        if (pos >= pcm.length) {
                            enc.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            int n = Math.min(Math.min(frameBytes, ib.capacity()), pcm.length - pos);
                            ib.put(pcm, pos, n);
                            long pts = (long) pos / (channels * 2) * 1000000L / sampleRate;
                            enc.queueInputBuffer(ii, 0, n, pts, 0);
                            pos += n;
                        }
                    }
                }
                int oi = enc.dequeueOutputBuffer(info, 10000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    at.format = enc.getOutputFormat();
                } else if (oi >= 0) {
                    ByteBuffer ob = enc.getOutputBuffer(oi);
                    if (ob != null && info.size > 0
                            && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        byte[] s = new byte[info.size];
                        ob.position(info.offset); ob.get(s);
                        at.samples.add(s);
                        at.ptsUs.add(info.presentationTimeUs);
                        at.flags.add(info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME);
                    }
                    enc.releaseOutputBuffer(oi, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                }
            }
        } finally {
            try { enc.stop(); } catch (Exception ignored) {}
            enc.release();
        }
        if (at.format == null) throw new Exception("encoder AAC tidak memberi format");
        log("Encode AAC selesai: " + at.samples.size() + " sample.");
        return at;
    }

    // ---------- Render paket ZIP ----------
    private File renderPackage(final JSONObject mf, final File dir,
                               final int w, final int h, final int fps) throws Exception {
        log("Pilihan pengguna: resolusi " + w + "x" + h + " " + orientationName(w, h)
            + ", frame rate " + fps + " fps"
            + " (manifest: " + mf.optInt("width", 1080) + "x" + mf.optInt("height", 1920)
            + " @" + mf.optInt("fps", 30) + "fps) — pilihan pengguna yang dipakai.");
        final double dur = mf.optDouble("duration", 10);
        int bitrate = mf.optInt("bitrate", w >= 1080 ? 16000000 : 8000000);
        File audio = null;
        String a = mf.optString("audio", "");
        if (a.length() > 0) audio = new File(dir, a);
        final Map<String, Bitmap> bitmaps = new HashMap<String, Bitmap>();
        String slug = mf.optString("title", "paket").toLowerCase(Locale.US)
            .replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (slug.length() == 0) slug = "paket";
        if (slug.length() > 40) slug = slug.substring(0, 40);
        final boolean isGltf = "gltf".equals(mf.optString("mode", "2d"));
        final boolean is3d = isGltf || "3d".equals(mf.optString("mode", "2d"));
        final boolean isFrames = "frames".equals(mf.optString("mode", "2d"));
        log("Paket: " + mf.optString("title", "") + " | mode="
            + (isGltf ? "glTF/GLB Blender" : is3d ? "3D Three.js" : isFrames ? "urutan frame" : "2D")
            + (isGltf ? " model=" + mf.optString("model", "model.glb")
                    : is3d ? " entry=" + mf.optString("entry", "engine.html")
                    : isFrames ? " " + mf.optJSONArray("frames").length() + " gambar"
                    : " " + mf.getJSONArray("scenes").length() + " adegan")
            + " | audio=" + (audio != null ? audio.getName() : "tidak ada"));
        if (isGltf) prepareGltfPlayer(mf, dir);
        if (is3d) initWeb3d(mf, dir, w, h, fps);
        return renderGeneric(w, h, fps, dur, bitrate, audio, slug, new FrameDrawer() {
            public void draw(Canvas c, int ww, int hh, double t) throws Exception {
                if (is3d) drawFrame3d(c, ww, hh, t);
                else if (isFrames) drawFrameSequence(c, mf, dir, bitmaps, ww, hh, t);
                else drawPackageScene(c, mf, dir, bitmaps, ww, hh, t);
            }
        });
    }
    private int parseColor(String s, int fallback) {
        if (s == null || s.length() == 0) return fallback;
        try { return Color.parseColor(s); } catch (Exception e) { return fallback; }
    }
    private void drawFrameSequence(Canvas c, JSONObject mf, File dir, Map<String, Bitmap> bitmaps,
                                   int w, int h, double t) throws Exception {
        JSONArray frames = mf.getJSONArray("frames");
        double sourceFps = mf.optDouble("sourceFps", mf.optInt("fps", 24));
        if (sourceFps <= 0) sourceFps = 24;
        int idx = (int) Math.floor(t * sourceFps);
        if (idx < 0) idx = 0;
        if (idx >= frames.length()) idx = frames.length() - 1;
        String rel = frames.optString(idx, "");
        Bitmap bmp = bitmaps.get("frame:" + rel);
        if (bmp == null) {
            // Cache satu frame saja agar urutan panjang tidak memenuhi memori.
            for (String k : new ArrayList<String>(bitmaps.keySet())) {
                if (k.startsWith("frame:")) {
                    Bitmap old = bitmaps.remove(k);
                    if (old != null) old.recycle();
                }
            }
            bmp = BitmapFactory.decodeFile(new File(dir, rel).getAbsolutePath());
            if (bmp == null) throw new Exception("frame gambar tidak bisa dibaca: " + rel);
            bitmaps.put("frame:" + rel, bmp);
            if (idx == 0) log("Urutan frame: frame pertama " + rel + " " + bmp.getWidth() + "x" + bmp.getHeight());
        }
        c.drawColor(Color.BLACK);
        float scale = Math.min((float) w / bmp.getWidth(), (float) h / bmp.getHeight());
        float dw = bmp.getWidth() * scale, dh = bmp.getHeight() * scale;
        c.drawBitmap(bmp, null, new RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), paint);
    }
    private void drawPackageScene(Canvas c, JSONObject mf, File dir, Map<String, Bitmap> bitmaps,
                                  int w, int h, double t) throws Exception {
        JSONArray scenes = mf.getJSONArray("scenes");
        JSONObject sc = scenes.getJSONObject(scenes.length() - 1);
        for (int i = 0; i < scenes.length(); i++) {
            JSONObject s = scenes.getJSONObject(i);
            if (t >= s.optDouble("start", 0) && t < s.optDouble("end", 0)) { sc = s; break; }
        }
        double local = t - sc.optDouble("start", 0);
        // latar
        String img = sc.optString("image", "");
        Bitmap bmp = null;
        if (img.length() > 0) {
            bmp = bitmaps.get(img);
            if (bmp == null && !bitmaps.containsKey(img)) {
                bmp = BitmapFactory.decodeFile(new File(dir, img).getAbsolutePath());
                bitmaps.put(img, bmp);
                log("Aset gambar dimuat: " + img + (bmp != null ? " " + bmp.getWidth() + "x" + bmp.getHeight() : " GAGAL"));
            }
        }
        if (bmp != null) {
            float scale = Math.max((float) w / bmp.getWidth(), (float) h / bmp.getHeight());
            float dw = bmp.getWidth() * scale, dh = bmp.getHeight() * scale;
            c.drawBitmap(bmp, null, new RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), paint);
        } else {
            int top = parseColor(sc.optString("bg", "#7cc3ee"), Color.rgb(124, 195, 238));
            int bot = parseColor(sc.optString("bg2", "#ffe3b0"), Color.rgb(255, 227, 176));
            paint.setShader(new LinearGradient(0, 0, 0, h, top, bot, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
            // matahari + awan
            paint.setColor(Color.rgb(255, 243, 196));
            c.drawCircle(w * 0.82f, h * 0.09f, w * 0.06f, paint);
            paint.setColor(Color.argb(200, 255, 255, 255));
            for (int i = 0; i < 3; i++) {
                float cx = (float) ((w * (0.2 + i * 0.3) + t * w * 0.008) % (w * 1.2)) - w * 0.1f;
                float cy = h * (0.07f + i * 0.035f);
                c.drawCircle(cx, cy, w * 0.055f, paint);
                c.drawCircle(cx + w * 0.05f, cy + h * 0.008f, w * 0.042f, paint);
                c.drawCircle(cx - w * 0.05f, cy + h * 0.008f, w * 0.042f, paint);
            }
            // rumah latar
            paint.setColor(parseColor(sc.optString("house", "#f1e4c3"), Color.rgb(241, 228, 195)));
            c.drawRect(w * 0.06f, h * 0.30f, w * 0.94f, h * 0.72f, paint);
            paint.setColor(Color.rgb(184, 85, 107));
            Path roof = new Path();
            roof.moveTo(w * 0.02f, h * 0.31f); roof.lineTo(w * 0.50f, h * 0.20f); roof.lineTo(w * 0.98f, h * 0.31f);
            roof.close(); c.drawPath(roof, paint);
            paint.setColor(Color.rgb(122, 90, 67));
            c.drawRect(w * 0.12f, h * 0.46f, w * 0.30f, h * 0.72f, paint);
            paint.setColor(Color.rgb(191, 227, 239));
            c.drawRect(w * 0.66f, h * 0.40f, w * 0.88f, h * 0.56f, paint);
            paint.setColor(Color.rgb(246, 239, 224));
            c.drawRect(w * 0.755f, h * 0.40f, w * 0.785f, h * 0.56f, paint);
            c.drawRect(w * 0.66f, h * 0.47f, w * 0.88f, h * 0.495f, paint);
            // tanah
            paint.setColor(parseColor(sc.optString("ground", "#e8cf9f"), Color.rgb(232, 207, 159)));
            c.drawRect(0, h * 0.72f, w, h, paint);
            paint.setColor(Color.argb(70, 160, 120, 70));
            Random rnd = new Random(11);
            for (int i = 0; i < 60; i++)
                c.drawCircle(rnd.nextFloat() * w, h * 0.73f + rnd.nextFloat() * h * 0.25f, w * 0.006f, paint);
        }
        // papan diegetik
        String sign = sc.optString("sign", "");
        if (sign.length() > 0) {
            paint.setColor(Color.rgb(92, 151, 91));
            float sw = w * 0.52f;
            c.drawRoundRect(new RectF(w / 2f - sw / 2, h * 0.155f, w / 2f + sw / 2, h * 0.215f), w * 0.02f, w * 0.02f, paint);
            paint.setColor(Color.WHITE);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(w * 0.042f);
            c.drawText(sign, w / 2f, h * 0.198f, paint);
        }
        // prop
        JSONArray props = sc.optJSONArray("props");
        if (props != null) for (int i = 0; i < props.length(); i++) {
            JSONObject pr = props.getJSONObject(i);
            drawProp(c, pr.optString("type", "box"), (float) pr.optDouble("x", 0.5) * w,
                (float) pr.optDouble("y", 0.82) * h, (float) pr.optDouble("scale", 1.0) * w * 0.16f, t, pr);
        }
        // karakter
        JSONArray chars = sc.optJSONArray("characters");
        if (chars != null) for (int i = 0; i < chars.length(); i++) {
            JSONObject ch = chars.getJSONObject(i);
            float cx = (float) ch.optDouble("x", 0.5) * w;
            float gy = (float) ch.optDouble("y", 0.90) * h;
            float s = (float) ch.optDouble("scale", 1.0) * w * 0.34f;
            String pose = ch.optString("pose", "bob");
            double bob = t * 4 + i * 1.7;
            if ("cheer".equals(pose) || "wave".equals(pose)) bob = t * 7 + i;
            if ("sit".equals(pose)) gy -= s * 0.18f;
            blockyChar(c, cx, gy, s,
                parseColor(ch.optString("shirt", "#28b4be"), Color.rgb(40, 180, 190)),
                parseColor(ch.optString("pants", "#3c3c6e"), Color.rgb(60, 60, 110)),
                bob, parseColor(ch.optString("skin", "#ffd6b2"), Color.rgb(255, 214, 178)));
            // rambut / hijab / topi
            String hair = ch.optString("hair", "");
            if (hair.length() > 0) {
                paint.setColor(parseColor(hair, Color.rgb(40, 30, 30)));
                float hy = gy + (float) Math.sin(bob) * s * 0.03f;
                if ("hijab".equals(ch.optString("head", ""))) {
                    c.drawRoundRect(new RectF(cx - s * 0.36f, hy - s * 1.70f, cx + s * 0.36f, hy - s * 0.92f), s * 0.18f, s * 0.18f, paint);
                    paint.setColor(parseColor(ch.optString("skin", "#ffd6b2"), Color.rgb(255, 214, 178)));
                    c.drawRoundRect(new RectF(cx - s * 0.24f, hy - s * 1.54f, cx + s * 0.24f, hy - s * 1.06f), s * 0.12f, s * 0.12f, paint);
                    paint.setColor(Color.rgb(30, 25, 25));
                    c.drawCircle(cx - s * 0.10f, hy - s * 1.32f, s * 0.033f, paint);
                    c.drawCircle(cx + s * 0.10f, hy - s * 1.32f, s * 0.033f, paint);
                } else if ("cap".equals(ch.optString("head", ""))) {
                    c.drawRoundRect(new RectF(cx - s * 0.32f, hy - s * 1.72f, cx + s * 0.32f, hy - s * 1.46f), s * 0.12f, s * 0.12f, paint);
                    c.drawRoundRect(new RectF(cx - s * 0.44f, hy - s * 1.50f, cx + s * 0.44f, hy - s * 1.42f), s * 0.04f, s * 0.04f, paint);
                } else if ("ponytail".equals(ch.optString("head", ""))) {
                    c.drawCircle(cx + s * 0.34f, hy - s * 1.30f, s * 0.13f, paint);
                    c.drawRoundRect(new RectF(cx + s * 0.26f, hy - s * 1.34f, cx + s * 0.42f, hy - s * 0.92f), s * 0.08f, s * 0.08f, paint);
                }
            }
            // label nama
            String nm = ch.optString("name", "");
            if (nm.length() > 0) {
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTypeface(Typeface.DEFAULT_BOLD);
                paint.setTextSize(w * 0.030f);
                float tw = paint.measureText(nm) + w * 0.03f;
                paint.setColor(Color.argb(190, 20, 16, 48));
                c.drawRoundRect(new RectF(cx - tw / 2, gy + h * 0.008f, cx + tw / 2, gy + h * 0.008f + w * 0.045f), w * 0.02f, w * 0.02f, paint);
                paint.setColor(Color.WHITE);
                c.drawText(nm, cx, gy + h * 0.008f + w * 0.035f, paint);
            }
        }
        // kartu judul
        if (mf.optBoolean("titleCard", true) && t < 1.8) {
            paint.setColor(Color.argb((int) (120 * Math.min(1, (1.8 - t) / 0.5)), 10, 8, 30));
            c.drawRect(0, 0, w, h, paint);
            textPop(c, mf.optString("title", ""), mf.optString("subtitle", ""), w, h, t, 0.30f, Color.rgb(255, 225, 90));
        }
        // subtitle
        String sub = sc.optString("subtitle", "");
        if (sub.length() > 0) {
            List<String> lines = wrap(sub, 30);
            float ts = w * 0.047f;
            float boxH = lines.size() * ts * 1.25f + w * 0.05f;
            float boxY = h * 0.965f - boxH;
            paint.setColor(Color.argb(205, 12, 10, 34));
            c.drawRoundRect(new RectF(w * 0.05f, boxY, w * 0.95f, h * 0.965f), w * 0.03f, w * 0.03f, paint);
            String speaker = sc.optString("speaker", "");
            if (speaker.length() > 0) {
                paint.setTypeface(Typeface.DEFAULT_BOLD);
                paint.setTextSize(w * 0.032f);
                float tw = paint.measureText(speaker) + w * 0.04f;
                paint.setColor(Color.rgb(255, 170, 40));
                c.drawRoundRect(new RectF(w * 0.07f, boxY - w * 0.038f, w * 0.07f + tw, boxY + w * 0.012f), w * 0.02f, w * 0.02f, paint);
                paint.setColor(Color.rgb(30, 20, 10));
                paint.setTextAlign(Paint.Align.LEFT);
                c.drawText(speaker, w * 0.09f, boxY - w * 0.002f, paint);
            }
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(ts);
            paint.setColor(Color.WHITE);
            float y = boxY + w * 0.028f + ts;
            for (String line : lines) { c.drawText(line, w / 2f, y, paint); y += ts * 1.25f; }
        }
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.FILL);
    }
    private void drawProp(Canvas c, String type, float cx, float gy, float s, double t, JSONObject pr) {
        if ("pot".equals(type)) {
            paint.setColor(Color.rgb(201, 111, 74));
            Path p = new Path();
            p.moveTo(cx - s * 0.42f, gy - s * 0.55f); p.lineTo(cx + s * 0.42f, gy - s * 0.55f);
            p.lineTo(cx + s * 0.30f, gy); p.lineTo(cx - s * 0.30f, gy); p.close();
            c.drawPath(p, paint);
            paint.setColor(Color.rgb(93, 160, 60));
            c.drawCircle(cx - s * 0.20f, gy - s * 0.85f, s * 0.26f, paint);
            c.drawCircle(cx + s * 0.20f, gy - s * 0.92f, s * 0.24f, paint);
            c.drawCircle(cx, gy - s * 1.05f, s * 0.26f, paint);
            paint.setColor(Color.rgb(220, 50, 50));
            c.drawCircle(cx - s * 0.28f, gy - s * 0.78f, s * 0.07f, paint);
            c.drawCircle(cx + s * 0.30f, gy - s * 0.88f, s * 0.07f, paint);
            // sendok label
            paint.setColor(Color.rgb(220, 228, 235));
            c.save(); c.rotate(-10, cx + s * 0.30f, gy - s * 0.55f);
            c.drawRoundRect(new RectF(cx + s * 0.27f, gy - s * 1.05f, cx + s * 0.33f, gy - s * 0.55f), s * 0.03f, s * 0.03f, paint);
            c.drawOval(new RectF(cx + s * 0.20f, gy - s * 1.28f, cx + s * 0.40f, gy - s * 1.02f), paint);
            c.restore();
        } else if ("spoon".equals(type)) {
            float bob = (float) Math.sin(t * 3) * s * 0.05f;
            paint.setColor(Color.rgb(225, 232, 240));
            c.save(); c.rotate(18, cx, gy - s * 0.6f);
            c.drawRoundRect(new RectF(cx - s * 0.05f, gy - s * 0.95f + bob, cx + s * 0.05f, gy + bob), s * 0.04f, s * 0.04f, paint);
            c.drawOval(new RectF(cx - s * 0.20f, gy - s * 1.45f + bob, cx + s * 0.20f, gy - s * 0.92f + bob), paint);
            c.restore();
        } else if ("chili".equals(type)) {
            paint.setColor(Color.rgb(220, 50, 50));
            Path p = new Path();
            p.moveTo(cx, gy - s * 0.9f);
            p.quadTo(cx + s * 0.45f, gy - s * 0.45f, cx + s * 0.10f, gy);
            p.quadTo(cx - s * 0.25f, gy - s * 0.45f, cx, gy - s * 0.9f);
            c.drawPath(p, paint);
            paint.setColor(Color.rgb(60, 150, 70));
            c.drawRoundRect(new RectF(cx - s * 0.06f, gy - s * 1.08f, cx + s * 0.06f, gy - s * 0.86f), s * 0.04f, s * 0.04f, paint);
        } else if ("table".equals(type)) {
            paint.setColor(Color.rgb(219, 147, 82));
            c.drawRoundRect(new RectF(cx - s * 0.95f, gy - s * 0.62f, cx + s * 0.95f, gy - s * 0.48f), s * 0.05f, s * 0.05f, paint);
            paint.setColor(Color.rgb(138, 90, 54));
            c.drawRect(cx - s * 0.85f, gy - s * 0.48f, cx - s * 0.72f, gy, paint);
            c.drawRect(cx + s * 0.72f, gy - s * 0.48f, cx + s * 0.85f, gy, paint);
        } else if ("tree".equals(type)) {
            paint.setColor(Color.rgb(120, 80, 50));
            c.drawRect(cx - s * 0.09f, gy - s * 0.9f, cx + s * 0.09f, gy, paint);
            paint.setColor(Color.rgb(70, 160, 80));
            c.drawCircle(cx, gy - s * 1.35f, s * 0.55f, paint);
            c.drawCircle(cx - s * 0.42f, gy - s * 1.05f, s * 0.40f, paint);
            c.drawCircle(cx + s * 0.42f, gy - s * 1.05f, s * 0.40f, paint);
        } else if ("lantern".equals(type)) {
            float sway = (float) Math.sin(t * 2.2 + cx) * s * 0.06f;
            paint.setColor(Color.rgb(90, 70, 60));
            c.drawLine(cx, gy - s * 1.6f, cx + sway, gy - s * 1.15f, paint);
            paint.setColor(Color.rgb(255, 150, 90));
            c.drawOval(new RectF(cx + sway - s * 0.34f, gy - s * 1.15f, cx + sway + s * 0.34f, gy - s * 0.45f), paint);
            paint.setColor(Color.rgb(255, 220, 150));
            c.drawOval(new RectF(cx + sway - s * 0.18f, gy - s * 1.02f, cx + sway + s * 0.18f, gy - s * 0.58f), paint);
        } else if ("sign".equals(type)) {
            paint.setColor(Color.rgb(120, 80, 50));
            c.drawRect(cx - s * 0.05f, gy - s * 0.8f, cx + s * 0.05f, gy, paint);
            paint.setColor(Color.rgb(255, 240, 200));
            c.drawRoundRect(new RectF(cx - s * 0.75f, gy - s * 1.35f, cx + s * 0.75f, gy - s * 0.78f), s * 0.08f, s * 0.08f, paint);
            paint.setColor(Color.rgb(60, 40, 30));
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(s * 0.30f);
            c.drawText(pr.optString("label", ""), cx, gy - s * 0.97f, paint);
        } else { // box
            paint.setColor(Color.rgb(205, 160, 105));
            c.drawRoundRect(new RectF(cx - s * 0.5f, gy - s * 0.75f, cx + s * 0.5f, gy), s * 0.05f, s * 0.05f, paint);
            paint.setColor(Color.rgb(170, 125, 75));
            c.drawRect(cx - s * 0.5f, gy - s * 0.75f, cx + s * 0.5f, gy - s * 0.60f, paint);
            c.drawRect(cx - s * 0.06f, gy - s * 0.75f, cx + s * 0.06f, gy, paint);
            String label = pr.optString("label", "");
            if (label.length() > 0) {
                paint.setColor(Color.WHITE);
                c.drawRoundRect(new RectF(cx - s * 0.38f, gy - s * 0.48f, cx + s * 0.38f, gy - s * 0.16f), s * 0.04f, s * 0.04f, paint);
                paint.setColor(Color.rgb(60, 40, 30));
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTypeface(Typeface.DEFAULT_BOLD);
                paint.setTextSize(s * 0.22f);
                c.drawText(label, cx, gy - s * 0.26f, paint);
            }
        }
    }

    // ---------- Adegan (Canvas) ----------
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private void drawScene(Canvas c, int template, String title, String sub, int w, int h, double t, int dur) {
        if (template == 0) scenePasarMalam(c, title, sub, w, h, t, dur);
        else if (template == 1) sceneHook(c, title, sub, w, h, t, dur);
        else sceneCountdown(c, title, sub, w, h, t, dur);
    }

    private float easeOutBack(double x) {
        double c1 = 1.70158, c3 = c1 + 1;
        double u = x - 1;
        return (float) (1 + c3 * u * u * u + c1 * u * u);
    }
    private void textPop(Canvas c, String title, String sub, int w, int h, double t, float cyFrac, int titleColor) {
        double in = Math.min(1, t / 0.45);
        float scale = easeOutBack(in);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        List<String> lines = wrap(title, 14);
        float ts = w * 0.105f * scale;
        paint.setTextSize(ts);
        float y = h * cyFrac;
        for (String line : lines) {
            paint.setColor(Color.rgb(20, 12, 40));
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(ts * 0.16f);
            c.drawText(line, w / 2f, y, paint);
            paint.setStyle(Paint.Style.FILL); paint.setColor(titleColor);
            c.drawText(line, w / 2f, y, paint);
            y += ts * 1.12f;
        }
        if (sub != null && sub.length() > 0 && t > 0.5) {
            float a = (float) Math.min(1, (t - 0.5) / 0.4);
            paint.setTextSize(w * 0.045f);
            paint.setColor(Color.argb((int) (255 * a), 255, 255, 255));
            c.drawText(sub, w / 2f, y + w * 0.03f, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }
    private List<String> wrap(String s, int maxChars) {
        List<String> out = new ArrayList<String>();
        if (s == null || s.length() == 0) { out.add(""); return out; }
        String[] words = s.split(" ");
        String cur = "";
        for (String wd : words) {
            if (cur.length() > 0 && (cur + " " + wd).length() > maxChars) { out.add(cur); cur = wd; }
            else cur = cur.length() == 0 ? wd : cur + " " + wd;
        }
        if (cur.length() > 0) out.add(cur);
        return out;
    }
    private void blockyChar(Canvas c, float cx, float groundY, float s, int shirt, int pants, double bob, int skin) {
        float y = groundY + (float) Math.sin(bob) * s * 0.03f;
        // kaki
        paint.setColor(pants);
        c.drawRoundRect(new RectF(cx - s * 0.26f, y - s * 0.42f, cx - s * 0.03f, y), s * 0.06f, s * 0.06f, paint);
        c.drawRoundRect(new RectF(cx + s * 0.03f, y - s * 0.42f, cx + s * 0.26f, y), s * 0.06f, s * 0.06f, paint);
        // badan
        paint.setColor(shirt);
        c.drawRoundRect(new RectF(cx - s * 0.34f, y - s * 1.02f, cx + s * 0.34f, y - s * 0.38f), s * 0.12f, s * 0.12f, paint);
        // lengan melambai
        float wave = (float) Math.sin(bob * 1.7) * s * 0.10f;
        c.drawRoundRect(new RectF(cx - s * 0.50f, y - s * 0.98f + wave, cx - s * 0.32f, y - s * 0.55f + wave), s * 0.08f, s * 0.08f, paint);
        c.drawRoundRect(new RectF(cx + s * 0.32f, y - s * 0.98f - wave, cx + s * 0.50f, y - s * 0.55f - wave), s * 0.08f, s * 0.08f, paint);
        // kepala
        paint.setColor(skin);
        c.drawRoundRect(new RectF(cx - s * 0.30f, y - s * 1.62f, cx + s * 0.30f, y - s * 1.02f), s * 0.14f, s * 0.14f, paint);
        paint.setColor(Color.rgb(40, 30, 30));
        c.drawRoundRect(new RectF(cx - s * 0.30f, y - s * 1.66f, cx + s * 0.30f, y - s * 1.44f), s * 0.10f, s * 0.10f, paint);
        // mata + senyum
        paint.setColor(Color.rgb(30, 25, 25));
        c.drawCircle(cx - s * 0.12f, y - s * 1.28f, s * 0.035f, paint);
        c.drawCircle(cx + s * 0.12f, y - s * 1.28f, s * 0.035f, paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(s * 0.03f);
        c.drawArc(new RectF(cx - s * 0.13f, y - s * 1.30f, cx + s * 0.13f, y - s * 1.08f), 15, 150, false, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void scenePasarMalam(Canvas c, String title, String sub, int w, int h, double t, int dur) {
        paint.setShader(new LinearGradient(0, 0, 0, h, Color.rgb(24, 18, 64), Color.rgb(96, 44, 110), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
        Random rnd = new Random(42);
        paint.setColor(Color.WHITE);
        for (int i = 0; i < 90; i++) {
            float x = rnd.nextFloat() * w, y = rnd.nextFloat() * h * 0.5f;
            paint.setAlpha(120 + (int) (120 * Math.abs(Math.sin(t * 2 + i))));
            c.drawCircle(x, y, w * 0.004f, paint);
        }
        paint.setAlpha(255);
        // bulan
        paint.setColor(Color.rgb(255, 240, 190));
        c.drawCircle(w * 0.82f, h * 0.10f, w * 0.07f, paint);
        // bianglala
        float fx = w * 0.50f, fy = h * 0.42f, fr = w * 0.36f;
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(w * 0.012f);
        paint.setColor(Color.rgb(255, 200, 120));
        c.drawCircle(fx, fy, fr, paint);
        int cabins = 8;
        int[] cols = {Color.rgb(255,110,110), Color.rgb(255,200,80), Color.rgb(120,230,160), Color.rgb(110,190,255)};
        for (int i = 0; i < cabins; i++) {
            double a = t * 0.35 + i * Math.PI * 2 / cabins;
            float x = fx + (float) Math.cos(a) * fr, y = fy + (float) Math.sin(a) * fr;
            paint.setColor(Color.argb(160, 255, 220, 160));
            c.drawLine(fx, fy, x, y, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(cols[i % cols.length]);
            c.drawRoundRect(new RectF(x - w * 0.045f, y, x + w * 0.045f, y + w * 0.07f), w * 0.02f, w * 0.02f, paint);
            paint.setStyle(Paint.Style.STROKE);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(70, 50, 110));
        Path leg = new Path();
        leg.moveTo(fx - fr * 0.55f, h * 0.80f); leg.lineTo(fx, fy); leg.lineTo(fx + fr * 0.55f, h * 0.80f);
        leg.lineTo(fx + fr * 0.42f, h * 0.80f); leg.lineTo(fx, fy + fr * 0.25f); leg.lineTo(fx - fr * 0.42f, h * 0.80f);
        leg.close(); c.drawPath(leg, paint);
        // tanah + tenda
        paint.setColor(Color.rgb(46, 32, 78));
        c.drawRect(0, h * 0.80f, w, h, paint);
        for (int i = 0; i < 3; i++) {
            float tx = w * (0.08f + i * 0.32f), tw = w * 0.26f, ty = h * 0.80f;
            paint.setColor(Color.rgb(90, 60, 60));
            c.drawRect(tx, ty - h * 0.07f, tx + tw, ty, paint);
            paint.setColor(cols[i % cols.length]);
            Path roof = new Path();
            roof.moveTo(tx - tw * 0.08f, ty - h * 0.07f);
            roof.lineTo(tx + tw / 2, ty - h * 0.13f);
            roof.lineTo(tx + tw * 1.08f, ty - h * 0.07f);
            roof.close(); c.drawPath(roof, paint);
        }
        // lampu gantung
        for (int i = 0; i <= 10; i++) {
            float x = w * i / 10f;
            float y = h * 0.055f + (float) Math.sin(i / 10.0 * Math.PI) * h * 0.03f;
            paint.setColor(cols[i % cols.length]);
            paint.setAlpha(140 + (int) (115 * Math.abs(Math.sin(t * 3 + i * 1.3))));
            c.drawCircle(x, y, w * 0.016f, paint);
        }
        paint.setAlpha(255);
        // karakter
        blockyChar(c, w * 0.34f, h * 0.94f, w * 0.30f, Color.rgb(40,180,190), Color.rgb(60,60,110), t * 4, Color.rgb(255,214,178));
        blockyChar(c, w * 0.66f, h * 0.94f, w * 0.30f, Color.rgb(250,190,60), Color.rgb(150,60,60), t * 4 + 2, Color.rgb(240,190,150));
        textPop(c, title, sub, w, h, t, 0.16f, Color.rgb(255, 225, 90));
    }

    private void sceneHook(Canvas c, String title, String sub, int w, int h, double t, int dur) {
        paint.setColor(Color.rgb(255, 196, 40));
        c.drawRect(0, 0, w, h, paint);
        // garis diagonal bergerak
        paint.setColor(Color.rgb(255, 170, 30));
        float off = (float) ((t * w * 0.25) % (w * 0.30));
        for (float x = -h; x < w + h; x += w * 0.30f) {
            Path p = new Path();
            p.moveTo(x + off, h); p.lineTo(x + off + h * 0.5f, 0);
            p.lineTo(x + off + h * 0.5f + w * 0.13f, 0); p.lineTo(x + off + w * 0.13f, h);
            p.close(); c.drawPath(p, paint);
        }
        // lingkaran denyut
        float pulse = 1f + 0.05f * (float) Math.sin(t * 6);
        paint.setColor(Color.WHITE);
        c.drawCircle(w / 2f, h * 0.40f, w * 0.42f * pulse, paint);
        paint.setColor(Color.rgb(230, 60, 60));
        c.drawCircle(w / 2f, h * 0.40f, w * 0.38f * pulse, paint);
        textPop(c, title, sub, w, h, t, 0.36f, Color.WHITE);
        blockyChar(c, w * 0.50f, h * 0.96f, w * 0.34f, Color.rgb(40,120,220), Color.rgb(50,50,80), t * 5, Color.rgb(255,214,178));
        // tanda seru melompat
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(w * 0.16f);
        paint.setColor(Color.rgb(230, 60, 60));
        float jy = h * 0.70f - Math.abs((float) Math.sin(t * 5)) * h * 0.03f;
        c.drawText("!", w * 0.80f, jy, paint);
        c.drawText("?", w * 0.20f, jy + h * 0.02f, paint);
    }

    private void sceneCountdown(Canvas c, String title, String sub, int w, int h, double t, int dur) {
        paint.setShader(new LinearGradient(0, 0, 0, h, Color.rgb(10, 30, 70), Color.rgb(20, 90, 140), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
        // confetti jatuh
        Random rnd = new Random(7);
        int[] cols = {Color.rgb(255,110,110), Color.rgb(255,210,80), Color.rgb(120,230,160), Color.rgb(140,200,255), Color.rgb(255,150,220)};
        for (int i = 0; i < 70; i++) {
            float x0 = rnd.nextFloat() * w;
            float speed = 0.10f + rnd.nextFloat() * 0.18f;
            float y = (float) (((rnd.nextFloat() + t * speed) % 1.1) * h);
            float x = x0 + (float) Math.sin(t * 3 + i) * w * 0.02f;
            paint.setColor(cols[i % cols.length]);
            c.save(); c.translate(x, y); c.rotate((float) (t * 160 + i * 40));
            c.drawRect(-w * 0.012f, -w * 0.006f, w * 0.012f, w * 0.006f, paint);
            c.restore();
        }
        double remain = dur - t;
        String big;
        if (remain > 3.5) big = String.valueOf((int) Math.ceil(remain - 0.5));
        else if (remain > 0.5) big = String.valueOf((int) Math.ceil(remain - 0.5));
        else big = "GO!";
        double frac = 1 - (remain - Math.floor(remain));
        float scale = 0.7f + 0.5f * easeOutBack(Math.min(1, frac * 2.2));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(w * 0.42f * scale);
        paint.setColor(Color.rgb(10, 20, 50));
        c.drawText(big, w / 2f + w * 0.012f, h * 0.52f + w * 0.012f, paint);
        paint.setColor(Color.rgb(255, 225, 90));
        c.drawText(big, w / 2f, h * 0.52f, paint);
        // cincin progres
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(w * 0.02f);
        paint.setColor(Color.argb(90, 255, 255, 255));
        c.drawCircle(w / 2f, h * 0.42f, w * 0.40f, paint);
        paint.setColor(Color.rgb(255, 225, 90));
        c.drawArc(new RectF(w / 2f - w * 0.40f, h * 0.42f - w * 0.40f, w / 2f + w * 0.40f, h * 0.42f + w * 0.40f),
            -90, (float) (360 * t / dur), false, paint);
        paint.setStyle(Paint.Style.FILL);
        textPop(c, title, sub, w, h, t, 0.78f, Color.WHITE);
    }


    // ---------- Mode 3D Three.js (WebView + JS bridge) ----------
    /** Kontrak paket 3D: window.RenderLokal3D = { init(w,h,fps)->Promise, renderFrame(t)->Promise<dataURL jpeg/png> } */
    public class JsBridge {
        @JavascriptInterface public void onReady(String info) {
            log("3D siap: " + info);
            CountDownLatch l = latch3d; if (l != null) l.countDown();
        }
        @JavascriptInterface public void onFrame(int seq, String dataUrl) {
            frame3dData = dataUrl;
            CountDownLatch l = latch3d; if (l != null) l.countDown();
        }
        @JavascriptInterface public void onError(String msg) {
            error3d = msg;
            log("3D ERROR dari halaman: " + msg);
            CountDownLatch l = latch3d; if (l != null) l.countDown();
        }
        @JavascriptInterface public void onLog(String msg) { log("3D: " + msg); }
        @JavascriptInterface public void onHeartbeat(String stage) {
            stage3d = stage; log("3D heartbeat: " + stage);
        }
    }
    private java.util.Map<String, String> webHeaders() {
        java.util.Map<String, String> h = new HashMap<String, String>();
        h.put("Cache-Control", "no-store");
        h.put("Access-Control-Allow-Origin", "*");
        return h;
    }
    private WebResourceResponse webTextResponse(int code, String reason, String body) {
        try {
            return new WebResourceResponse("text/plain", "utf-8", code, reason, webHeaders(),
                new java.io.ByteArrayInputStream(body.getBytes("UTF-8")));
        } catch (Exception e) {
            return new WebResourceResponse("text/plain", "utf-8",
                new java.io.ByteArrayInputStream(new byte[0]));
        }
    }
    private String mimeFor(String name) {
        String n = name.toLowerCase(Locale.US);
        if (n.endsWith(".html") || n.endsWith(".htm")) return "text/html";
        if (n.endsWith(".js") || n.endsWith(".mjs")) return "text/javascript";
        if (n.endsWith(".json") || n.endsWith(".gltf")) return "application/json";
        if (n.endsWith(".glb")) return "model/gltf-binary";
        if (n.endsWith(".bin")) return "application/octet-stream";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".css")) return "text/css";
        if (n.endsWith(".woff2")) return "font/woff2";
        if (n.endsWith(".woff")) return "font/woff";
        if (n.endsWith(".ttf")) return "font/ttf";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".m4a")) return "audio/mp4";
        if (n.endsWith(".wav")) return "audio/wav";
        if (n.endsWith(".mp4")) return "video/mp4";
        return "application/octet-stream";
    }
    private String webUrlFor(File dir, String rel) {
        String[] parts = rel.replace('\\', '/').split("/");
        StringBuilder sb = new StringBuilder(WEB_ORIGIN_3D);
        for (String part : parts) {
            if (part.length() == 0 || ".".equals(part)) continue;
            sb.append('/').append(Uri.encode(part));
        }
        return sb.toString();
    }
    private void setupWeb3d() {
        WebSettings ws = web3d.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(false);
        try {
            ws.getClass().getMethod("setAllowFileAccessFromFileURLs", boolean.class).invoke(ws, true); // legacy; jalur utama origin virtual renderlokal.local
            ws.getClass().getMethod("setAllowUniversalAccessFromFileURLs", boolean.class).invoke(ws, true);
        } catch (Exception ignored) {}
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setCacheMode(WebSettings.LOAD_NO_CACHE);
        web3d.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null);
        web3d.addJavascriptInterface(bridge3d, "AndroidBridge");
        web3d.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage cm) {
                log("3D console [" + cm.messageLevel() + "] " + cm.message());
                return true;
            }
        });
        web3d.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                Uri uri = req.getUrl();
                String u = String.valueOf(uri);
                // Origin virtual paket: fetch()/modul/GLTFLoader di Android WebView
                // menolak file:// ("Failed to fetch"), jadi file paket dilayani
                // dari https://renderlokal.local/ lewat intercept ini. Ini bukan
                // jaringan sungguhan: hanya file di folder paket yang dibaca,
                // termasuk .glb dan buffer/tekstur eksternal .gltf.
                if ("renderlokal.local".equals(uri.getHost())) {
                    try {
                        File root = webRoot3d;
                        if (root == null) throw new Exception("folder paket 3D belum disiapkan");
                        String rel = uri.getPath() == null ? "" : uri.getPath();
                        while (rel.startsWith("/")) rel = rel.substring(1);
                        File f = new File(root, rel);
                        String rootCanon = root.getCanonicalPath();
                        String fileCanon = f.getCanonicalPath();
                        if (!fileCanon.equals(rootCanon)
                                && !fileCanon.startsWith(rootCanon + File.separator))
                            throw new Exception("path di luar paket ditolak: " + rel);
                        if (!f.isFile()) {
                            log("3D: file paket tidak ditemukan: " + rel);
                            return webTextResponse(404, "Not Found", "tidak ada di paket: " + rel);
                        }
                        return new WebResourceResponse(mimeFor(f.getName()), "utf-8", 200, "OK",
                            webHeaders(), new BufferedInputStream(new FileInputStream(f)));
                    } catch (Exception e) {
                        log("3D: gagal melayani file paket " + u + ": " + e.getMessage());
                        return webTextResponse(500, "Error", String.valueOf(e.getMessage()));
                    }
                }
                if (u.startsWith("data:") || u.startsWith("blob:"))
                    return null; // data/blob hasil engine sendiri
                log("3D: permintaan jaringan diblokir (offline): " + u);
                return webTextResponse(403, "Blocked", "offline: hanya file paket lokal");
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest req,
                                                  android.webkit.WebResourceError err) {
                log("3D WebView error: " + req.getUrl() + " " + err.getDescription());
            }
            @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap fav) {
                stage3d = "halaman mulai dimuat"; log("3D heartbeat: halaman mulai dimuat " + url);
            }
            @Override public void onPageFinished(WebView v, String url) {
                stage3d = "halaman selesai dimuat"; log("3D heartbeat: halaman selesai dimuat");
                CountDownLatch l = pageLatch3d; if (l != null) l.countDown();
            }
        });
    }
    private void evalJs(final String js) {
        runOnUiThread(new Runnable() { public void run() {
            if (Build.VERSION.SDK_INT >= 19) web3d.evaluateJavascript(js,
                new android.webkit.ValueCallback<String>() {
                    public void onReceiveValue(String v) { if (v != null && !"null".equals(v)) log("3D eval hasil: " + v); }
                });
            else web3d.loadUrl("javascript:" + js);
        }});
    }
    /** Mode glTF: salin player Three.js+GLTFLoader offline dari assets APK ke folder paket,
     *  tulis config.js dari manifest, lalu pakai jalur WebView 3D yang sama. */
    private void prepareGltfPlayer(JSONObject mf, File dir) throws Exception {
        File pdir = new File(dir, ".renderlokal-gltf");
        if (!pdir.exists() && !pdir.mkdirs()) throw new Exception("gagal membuat folder player glTF");
        String[] assetFiles = {"three.module.min.js", "three.core.min.js", "GLTFLoader.js", "BufferGeometryUtils.js", "player.html"};
        for (String name : assetFiles) {
            InputStream in = getAssets().open("gltf/" + name);
            FileOutputStream fos = new FileOutputStream(new File(pdir, name));
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            fos.close(); in.close();
        }
        JSONObject cfg = new JSONObject();
        cfg.put("model", "../" + mf.optString("model", "model.glb"));
        String[] pass = {"title", "subtitle", "titleCard", "background", "bg", "background2", "bg2",
            "camera", "animation", "loop", "timeOffset", "exposure", "lines", "dialogue", "subtitles"};
        for (String k : pass) if (mf.has(k) && !mf.isNull(k)) cfg.put(k, mf.opt(k));
        FileOutputStream fos = new FileOutputStream(new File(pdir, "config.js"));
        fos.write(("window.__RL_GLTF__=" + cfg.toString() + ";\n").getBytes("UTF-8"));
        fos.close();
        mf.put("entry", ".renderlokal-gltf/player.html");
        log("Player glTF offline disiapkan (Three.js + GLTFLoader dari assets aplikasi), model="
            + cfg.optString("model") + (mf.has("animation") ? " animasi=" + mf.optString("animation") : "")
            + (mf.has("camera") ? " kamera=" + mf.optString("camera") : " kamera=scene/auto-fit"));
    }
    private void initWeb3d(JSONObject mf, File dir, final int w, final int h, final int fps) throws Exception {
        final String entryRel = mf.optString("entry", "engine.html");
        final File entry = new File(dir, entryRel);
        webRoot3d = dir.getCanonicalFile();
        final String url = webUrlFor(dir, entryRel);
        // v3.1: JANGAN eval sebelum onPageFinished — script di konteks halaman lama
        // (about:blank) mati saat navigasi commit, itu penyebab timeout 60 dtk tanpa error.
        Exception lastErr = null;
        for (int attempt = 1; attempt <= 2 && !cancelled; attempt++) {
            final int iw = attempt == 1 ? w : Math.min(w, 720);
            final int ih0 = attempt == 1 ? h : (int) Math.round(h * (iw / (double) w));
            final int ih = (ih0 % 2 != 0) ? ih0 + 1 : ih0;
            long t0 = System.currentTimeMillis();
            error3d = null; stage3d = "memuat halaman";
            latch3d = new CountDownLatch(1);
            pageLatch3d = new CountDownLatch(1);
            log("3D: percobaan " + attempt + "/2 memuat " + url + " (origin virtual paket, fetch model/buffer/tekstur dilayani lokal) target " + iw + "x" + ih + " @" + fps + "fps"
                + (attempt == 2 ? " (fallback canvas lebih kecil, frame di-scale ke " + w + "x" + h + ")" : ""));
            runOnUiThread(new Runnable() { public void run() {
                web3d.stopLoading(); web3d.clearCache(true); web3d.loadUrl(url);
            }});
            if (!pageLatch3d.await(20, TimeUnit.SECONDS)) {
                lastErr = new Exception("3D tahap halaman: onPageFinished tidak datang 20 dtk (tahap terakhir: " + stage3d + ")");
                log("3D: " + lastErr.getMessage()); continue;
            }
            log("3D: halaman siap dalam " + (System.currentTimeMillis() - t0) + " ms, memasang handler error + init");
            String js = "(function(){"
                + "function hb(s){try{AndroidBridge.onHeartbeat(s)}catch(e){}}"
                + "window.onerror=function(m,src,ln){try{AndroidBridge.onError('JS error: '+m+' @'+ln)}catch(e){}};"
                + "window.addEventListener('unhandledrejection',function(ev){try{AndroidBridge.onError('JS rejection: '+String(ev.reason&&ev.reason.message||ev.reason))}catch(e){}});"
                + "hb('bridge terhubung, handler error terpasang');"
                + "if(window.__rlInitStarted){hb('init sudah berjalan, menunggu');return 'already';}"
                + "if(!(window.RenderLokal3D&&window.RenderLokal3D.init)){hb('kontrak RenderLokal3D belum ada');return 'no-contract';}"
                + "window.__rlInitStarted=true;hb('kontrak ditemukan, init mulai');"
                + "Promise.resolve(window.RenderLokal3D.init(" + iw + "," + ih + "," + fps + "))"
                + ".then(function(r){hb('init selesai');AndroidBridge.onReady(JSON.stringify(r||{}))})"
                + ".catch(function(e){window.__rlInitStarted=false;AndroidBridge.onError('init: '+String(e&&e.message||e))});"
                + "return 'started';})()";
            long deadline = System.currentTimeMillis() + 35000;
            long nextEval = 0;
            while (System.currentTimeMillis() < deadline && !cancelled) {
                if (error3d != null) break;
                if (System.currentTimeMillis() >= nextEval) { evalJs(js); nextEval = System.currentTimeMillis() + 3000; }
                if (latch3d.await(500, TimeUnit.MILLISECONDS)) break;
            }
            if (error3d == null && latch3d.getCount() == 0) {
                log("3D: engine siap dalam " + (System.currentTimeMillis() - t0) + " ms, mulai minta frame.");
                return;
            }
            lastErr = new Exception(error3d != null ? "3D init gagal: " + error3d
                : "3D init timeout 35 dtk di tahap: " + stage3d);
            log("3D: percobaan " + attempt + " gagal — " + lastErr.getMessage());
        }
        throw lastErr != null ? lastErr : new Exception("3D init dibatalkan");
    }
    private Bitmap lastBmp3d;
    private void drawFrame3d(Canvas c, int w, int h, double t) throws Exception {
        final int seq = seq3d.incrementAndGet();
        error3d = null; frame3dData = null;
        latch3d = new CountDownLatch(1);
        evalJs("(function(){try{Promise.resolve(window.RenderLokal3D.renderFrame("
            + String.format(Locale.US, "%.6f", t) + "))"
            + ".then(function(u){AndroidBridge.onFrame(" + seq + ",String(u))})"
            + ".catch(function(e){AndroidBridge.onError(String(e&&e.message||e))});}"
            + "catch(e){AndroidBridge.onError(String(e&&e.message||e))}})()");
        if (!latch3d.await(30, TimeUnit.SECONDS))
            throw new Exception("3D frame timeout 30 dtk di t=" + t + " (GPU/WebView macet?)");
        if (error3d != null) throw new Exception("3D renderFrame gagal di t=" + t + ": " + error3d);
        String data = frame3dData;
        if (data == null) throw new Exception("3D frame kosong di t=" + t);
        int comma = data.indexOf(',');
        String b64 = comma >= 0 ? data.substring(comma + 1) : data;
        byte[] bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
        Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        if (bmp == null) throw new Exception("3D frame bukan gambar valid di t=" + t);
        c.drawColor(Color.BLACK);
        c.drawBitmap(bmp, null, new RectF(0, 0, w, h), paint);
        if (lastBmp3d != null && lastBmp3d != bmp) lastBmp3d.recycle();
        lastBmp3d = bmp;
    }

    // ---------- GL blit: Canvas -> SurfaceTexture -> encoder surface (timestamp deterministik) ----------
    static class GlBlit implements SurfaceTexture.OnFrameAvailableListener {
        private EGLDisplay display; private EGLContext context; private EGLSurface eglSurface;
        private SurfaceTexture st; private Surface canvasSurface;
        private int texId, program, aPos, aTex, uTex, uMatrix;
        private final float[] matrix = new float[16];
        private CountDownLatch latch;
        private final int w, h;
        private final FloatBuffer verts, uvs;

        GlBlit(Surface encoderSurface, int w, int h) {
            this.w = w; this.h = h;
            verts = floatBuf(new float[]{-1,-1, 1,-1, -1,1, 1,1});
            uvs = floatBuf(new float[]{0,0, 1,0, 0,1, 1,1});
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] ver = new int[2];
            EGL14.eglInitialize(display, ver, 0, ver, 1);
            int[] cfgAttr = {EGL14.EGL_RED_SIZE,8, EGL14.EGL_GREEN_SIZE,8, EGL14.EGL_BLUE_SIZE,8,
                EGL14.EGL_ALPHA_SIZE,8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                0x3142 /*EGL_RECORDABLE_ANDROID*/, 1, EGL14.EGL_NONE};
            EGLConfig[] cfgs = new EGLConfig[1]; int[] num = new int[1];
            if (!EGL14.eglChooseConfig(display, cfgAttr, 0, cfgs, 0, 1, num, 0) || num[0] == 0) {
                cfgAttr[cfgAttr.length - 3] = EGL14.EGL_NONE;
                EGL14.eglChooseConfig(display, cfgAttr, 0, cfgs, 0, 1, num, 0);
            }
            int[] ctxAttr = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
            context = EGL14.eglCreateContext(display, cfgs[0], EGL14.EGL_NO_CONTEXT, ctxAttr, 0);
            int[] surfAttr = {EGL14.EGL_NONE};
            eglSurface = EGL14.eglCreateWindowSurface(display, cfgs[0], encoderSurface, surfAttr, 0);
            EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context);
            int[] tex = new int[1];
            GLES20.glGenTextures(1, tex, 0);
            texId = tex[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            st = new SurfaceTexture(texId);
            st.setDefaultBufferSize(w, h);
            st.setOnFrameAvailableListener(this, new Handler(Looper.getMainLooper()));
            canvasSurface = new Surface(st);
            program = buildProgram();
            aPos = GLES20.glGetAttribLocation(program, "aPos");
            aTex = GLES20.glGetAttribLocation(program, "aTex");
            uTex = GLES20.glGetUniformLocation(program, "uTex");
            uMatrix = GLES20.glGetUniformLocation(program, "uMatrix");
            GLES20.glViewport(0, 0, w, h);
        }
        private FloatBuffer floatBuf(float[] a) {
            ByteBuffer bb = ByteBuffer.allocateDirect(a.length * 4);
            bb.order(ByteOrder.nativeOrder());
            FloatBuffer fb = bb.asFloatBuffer(); fb.put(a); fb.position(0);
            return fb;
        }
        private int shader(int type, String src) {
            int s = GLES20.glCreateShader(type);
            GLES20.glShaderSource(s, src); GLES20.glCompileShader(s);
            return s;
        }
        private int buildProgram() {
            String vs = "attribute vec4 aPos; attribute vec2 aTex; uniform mat4 uMatrix; varying vec2 vTex;"
                + "void main(){ gl_Position=aPos; vTex=(uMatrix*vec4(aTex,0.0,1.0)).xy; }";
            String fs = "#extension GL_OES_EGL_image_external : require\n"
                + "precision mediump float; varying vec2 vTex; uniform samplerExternalOES uTex;"
                + "void main(){ gl_FragColor=texture2D(uTex,vTex); }";
            int p = GLES20.glCreateProgram();
            GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs));
            GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs));
            GLES20.glLinkProgram(p);
            return p;
        }
        public void onFrameAvailable(SurfaceTexture s) {
            CountDownLatch l = latch;
            if (l != null) l.countDown();
        }
        Canvas lockCanvas() { currentCanvas = canvasSurface.lockCanvas(null); return currentCanvas; }
        void unlockAndBlit(long ptsNs) throws Exception {
            latch = new CountDownLatch(1);
            // ambil canvas yg sedang terkunci: unlock lewat surface yg sama
            canvasSurface.unlockCanvasAndPost(currentCanvas);
            latch.await(2, TimeUnit.SECONDS);
            st.updateTexImage();
            st.getTransformMatrix(matrix);
            GLES20.glClearColor(0, 0, 0, 1);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            GLES20.glUseProgram(program);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
            GLES20.glUniform1i(uTex, 0);
            GLES20.glUniformMatrix4fv(uMatrix, 1, false, matrix, 0);
            GLES20.glEnableVertexAttribArray(aPos);
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, verts);
            GLES20.glEnableVertexAttribArray(aTex);
            GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, uvs);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            EGLExt.eglPresentationTimeANDROID(display, eglSurface, ptsNs);
            EGL14.eglSwapBuffers(display, eglSurface);
        }
        private Canvas currentCanvas;
        void release() {
            try { canvasSurface.release(); } catch (Exception ignored) {}
            try { st.release(); } catch (Exception ignored) {}
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(display, eglSurface);
            EGL14.eglDestroyContext(display, context);
            EGL14.eglTerminate(display);
        }
    }
}
