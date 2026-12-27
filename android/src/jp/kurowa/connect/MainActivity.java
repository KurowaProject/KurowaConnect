package jp.kurowa.connect;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * クロワコネクト v1.1
 * Linux PC（kurowa-connect-server）と LAN でつながるアプリ。
 * UIはブラウザ（Chromeの新しいタブ）風のタブ分けダークテーマ。
 */
public class MainActivity extends Activity {
    private static final int PORT = 8941;
    private static final int REQ_FILE = 1001;

    // Chrome風ダークテーマ
    private static final int BG = Color.rgb(32, 33, 36);          // #202124
    private static final int TOOLBAR = Color.rgb(53, 54, 58);     // #35363A
    private static final int CARD = Color.rgb(45, 46, 48);        // #2D2E30
    private static final int FIELD = Color.rgb(48, 49, 52);       // #303134
    private static final int CHIP = Color.rgb(60, 64, 67);        // #3C4043
    private static final int TEXT = Color.rgb(232, 234, 237);     // #E8EAED
    private static final int SUB = Color.rgb(154, 160, 166);      // #9AA0A6
    private static final int RED = Color.rgb(217, 58, 43);
    private static final int GREEN = Color.rgb(52, 168, 83);
    private static final int BLUE = Color.rgb(138, 180, 248);
    private static final int YELLOW = Color.rgb(253, 214, 99);

    private SharedPreferences prefs;
    private String host = "";
    private String token = "";
    private String pcName = "";
    private int currentTab = 0;
    private boolean resumed = false;

    // 保存済みPC一覧: [name, host, token]
    private final List<String[]> savedPcs = new ArrayList<>();
    // 状態グラフ用履歴（%）
    private final List<Float> cpuHistory = new ArrayList<>();
    private final List<Float> memHistory = new ArrayList<>();
    // アプリ一覧: [id, name]
    private final List<String[]> appList = new ArrayList<>();
    private boolean appsLoaded = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            if (resumed && currentTab == 0 && !host.isEmpty() && !token.isEmpty()) {
                refreshStatus(true);
            }
            handler.postDelayed(this, 4000);
        }
    };

    private final Runnable screenRunnable = new Runnable() {
        @Override
        public void run() {
            if (resumed && currentTab == 3 && !screenPaused) {
                fetchScreenFrame();
            }
            handler.postDelayed(this, 350);
        }
    };

    private TextView[] tabViews;
    private ScrollView[] tabPages;
    private TextView addressText;
    private View statusDot;
    private TextView pcStatusView;
    private GraphView graphView;
    private LinearLayout pcListView;
    private LinearLayout savedPcView;
    private LinearLayout shareListView;
    private LinearLayout appListView;
    private LinearLayout execHistoryView;
    private EditText ipInput;
    private EditText codeInput;
    private EditText clipInput;
    private EditText notifyTitleInput;
    private EditText notifyBodyInput;
    private EditText urlInput;
    private EditText appSearchInput;
    private EditText execInput;
    private TextView execOutputView;
    private TextView connInfoView;
    private TextView volumeLabel;
    private SeekBar volumeBar;
    private ImageView screenshotView;
    private ProgressBar progressBar;
    private TextView progressLabel;
    private ImageView screenView;
    private TextView screenStatusView;
    private EditText screenTextInput;
    private Button screenPauseButton;
    private boolean screenPaused = false;
    private boolean screenFetching = false;
    private int screenBitmapW = 0;
    private int screenBitmapH = 0;
    private float lastTouchX = 0.5f;
    private float lastTouchY = 0.5f;
    private float touchDownX = 0;
    private float touchDownY = 0;
    private long touchDownTime = 0;
    private long lastMoveSent = 0;
    private boolean dragging = false;
    private float twoFingerY = 0;
    private float twoFingerAccum = 0;

    // ---------- UI 部品 ----------
    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp((int) radiusDp));
        return d;
    }

    private GradientDrawable roundedTop(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        float r = dp((int) radiusDp);
        d.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return d;
    }

    private GradientDrawable oval(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    private TextView label(String text, float size, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout.LayoutParams matchWrap(int top, int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(top);
        lp.bottomMargin = dp(bottom);
        return lp;
    }

    private Button pillButton(String text, boolean primary, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(primary ? Color.WHITE : TEXT);
        b.setBackground(rounded(primary ? RED : CHIP, 24));
        b.setPadding(dp(18), dp(10), dp(18), dp(10));
        b.setOnClickListener(listener);
        b.setLayoutParams(matchWrap(6, 6));
        return b;
    }

    private Button smallButton(String text, boolean primary, View.OnClickListener listener) {
        Button b = pillButton(text, primary, listener);
        b.setTextSize(14);
        b.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private EditText input(String hint, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(SUB);
        e.setInputType(inputType);
        e.setTextColor(TEXT);
        e.setTextSize(15);
        e.setBackground(rounded(FIELD, 24));
        e.setPadding(dp(18), dp(12), dp(18), dp(12));
        e.setLayoutParams(matchWrap(6, 6));
        return e;
    }

    private LinearLayout card(String title) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(CARD, 16));
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        box.setLayoutParams(matchWrap(8, 8));
        if (title != null) box.addView(label(title, 16, true, TEXT));
        return box;
    }

    private TextView chip(String text, View.OnClickListener listener) {
        TextView t = label(text, 13, false, TEXT);
        t.setBackground(rounded(CHIP, 16));
        t.setPadding(dp(14), dp(7), dp(14), dp(7));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        t.setLayoutParams(lp);
        t.setOnClickListener(listener);
        return t;
    }

    private View shortcut(String initial, String text, int color, int textColor,
                          View.OnClickListener listener) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView circle = label(initial, 20, true, textColor);
        circle.setGravity(Gravity.CENTER);
        circle.setBackground(oval(color));
        circle.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(56)));
        box.addView(circle);
        TextView name = label(text, 11, false, TEXT);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        name.setLayoutParams(lp);
        box.addView(name);
        box.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.setOnClickListener(listener);
        return box;
    }

    /** CPU/メモリの折れ線グラフ */
    private class GraphView extends View {
        private final Paint gridPaint = new Paint();
        private final Paint cpuPaint = new Paint();
        private final Paint memPaint = new Paint();
        private final Paint textPaint = new Paint();

        GraphView(Context context) {
            super(context);
            gridPaint.setColor(CHIP);
            gridPaint.setStrokeWidth(1f);
            cpuPaint.setColor(RED);
            cpuPaint.setStrokeWidth(dp(2));
            cpuPaint.setStyle(Paint.Style.STROKE);
            cpuPaint.setAntiAlias(true);
            memPaint.setColor(BLUE);
            memPaint.setStrokeWidth(dp(2));
            memPaint.setStyle(Paint.Style.STROKE);
            memPaint.setAntiAlias(true);
            textPaint.setColor(SUB);
            textPaint.setTextSize(dp(10));
            textPaint.setAntiAlias(true);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            for (int i = 0; i <= 4; i++) {
                float y = h * i / 4f;
                canvas.drawLine(0, y, w, y, gridPaint);
            }
            canvas.drawText("CPU", dp(4), dp(12), textPaint);
            Paint memLabel = new Paint(textPaint);
            memLabel.setColor(BLUE);
            canvas.drawText("メモリ", dp(36), dp(12), memLabel);
            drawLine(canvas, cpuHistory, cpuPaint);
            drawLine(canvas, memHistory, memPaint);
            if (cpuHistory.size() < 2) {
                canvas.drawText("接続すると推移が出るよ", dp(4), h - dp(6), textPaint);
            }
        }

        private void drawLine(Canvas canvas, List<Float> data, Paint paint) {
            if (data.size() < 2) return;
            int w = getWidth();
            int h = getHeight();
            Path path = new Path();
            for (int i = 0; i < data.size(); i++) {
                float x = w * i / (float) (Math.max(data.size(), 30) - 1);
                float v = Math.max(0f, Math.min(100f, data.get(i)));
                float y = h - (h * v / 100f);
                if (i == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            canvas.drawPath(path, paint);
        }
    }

    // ---------- 画面 ----------
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("kurowa_connect", MODE_PRIVATE);
        loadSavedPcs();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.addView(buildTabBar());
        root.addView(buildToolbar());
        root.addView(buildBookmarkBar());

        FrameLayout content = new FrameLayout(this);
        content.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        tabPages = new ScrollView[]{buildHomePage(), buildFilePage(),
                buildClipPage(), buildScreenPage(), buildOtherPage()};
        for (ScrollView page : tabPages) content.addView(page);
        root.addView(content);
        setContentView(root);

        if (savedInstanceState != null) {
            currentTab = savedInstanceState.getInt("tab", 0);
            ipInput.setText(savedInstanceState.getString("ip", ipInput.getText().toString()));
            codeInput.setText(savedInstanceState.getString("code", ""));
            clipInput.setText(savedInstanceState.getString("clip", ""));
            notifyTitleInput.setText(savedInstanceState.getString("ntitle", ""));
            notifyBodyInput.setText(savedInstanceState.getString("nbody", ""));
            urlInput.setText(savedInstanceState.getString("url", ""));
            execInput.setText(savedInstanceState.getString("exec", ""));
        }
        selectTab(currentTab);
        updateConnectionLabel();
        renderSavedPcs();
        renderExecHistory();
        if (!host.isEmpty() && !token.isEmpty()) {
            refreshStatus(true);
            refreshFiles();
            refreshVolume();
        }
        handleShareIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShareIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        handler.removeCallbacks(pollRunnable);
        handler.postDelayed(pollRunnable, 4000);
        handler.removeCallbacks(screenRunnable);
        handler.postDelayed(screenRunnable, 350);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        handler.removeCallbacks(pollRunnable);
        handler.removeCallbacks(screenRunnable);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", currentTab);
        out.putString("ip", ipInput.getText().toString());
        out.putString("code", codeInput.getText().toString());
        out.putString("clip", clipInput.getText().toString());
        out.putString("ntitle", notifyTitleInput.getText().toString());
        out.putString("nbody", notifyBodyInput.getText().toString());
        out.putString("url", urlInput.getText().toString());
        out.putString("exec", execInput.getText().toString());
    }

    private View buildTabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(BG);
        bar.setPadding(dp(8), dp(8), dp(8), 0);
        String[] names = {"ホーム", "ファイル", "クリップボード", "画面", "その他"};
        tabViews = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            TextView tab = label(names[i], 13, false, SUB);
            tab.setGravity(Gravity.CENTER);
            tab.setSingleLine(true);
            tab.setEllipsize(TextUtils.TruncateAt.END);
            tab.setPadding(dp(4), dp(10), dp(4), dp(10));
            tab.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tab.setOnClickListener(v -> selectTab(index));
            tabViews[i] = tab;
            bar.addView(tab);
        }
        return bar;
    }

    private void selectTab(int index) {
        currentTab = index;
        for (int i = 0; i < tabViews.length; i++) {
            boolean active = i == index;
            tabViews[i].setBackground(active ? roundedTop(TOOLBAR, 12) : null);
            tabViews[i].setTextColor(active ? TEXT : SUB);
            tabViews[i].setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tabPages[i].setVisibility(active ? View.VISIBLE : View.GONE);
        }
        if (index == 4 && appsLoaded == false && !host.isEmpty() && !token.isEmpty()) {
            refreshApps();
        }
    }

    private View buildToolbar() {
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.VERTICAL);
        toolbar.setBackgroundColor(TOOLBAR);
        toolbar.setPadding(dp(12), dp(8), dp(12), dp(4));

        LinearLayout addressBar = new LinearLayout(this);
        addressBar.setOrientation(LinearLayout.HORIZONTAL);
        addressBar.setGravity(Gravity.CENTER_VERTICAL);
        addressBar.setBackground(rounded(BG, 24));
        addressBar.setPadding(dp(16), dp(10), dp(16), dp(10));
        addressText = label("PCに接続していません", 14, false, TEXT);
        addressText.setSingleLine(true);
        addressText.setEllipsize(TextUtils.TruncateAt.END);
        addressText.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        addressBar.addView(addressText);
        statusDot = new View(this);
        statusDot.setBackground(oval(SUB));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(10), dp(10));
        dotLp.leftMargin = dp(10);
        statusDot.setLayoutParams(dotLp);
        addressBar.addView(statusDot);
        toolbar.addView(addressBar);
        return toolbar;
    }

    private View buildBookmarkBar() {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setBackgroundColor(TOOLBAR);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(12), dp(6), dp(12), dp(10));
        row.addView(chip("状態を更新", v -> {
            selectTab(0);
            refreshStatus(false);
        }));
        row.addView(chip("ファイル送信", v -> {
            selectTab(1);
            pickFile();
        }));
        row.addView(chip("クリップボード送信", v -> {
            selectTab(2);
            sendClipboard();
        }));
        row.addView(chip("画面操作", v -> selectTab(3)));
        row.addView(chip("PCへ通知", v -> selectTab(4)));
        row.addView(chip("アプリ起動", v -> {
            selectTab(4);
            refreshApps();
        }));
        scroll.addView(row);
        return scroll;
    }

    private ScrollView page(LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(16), dp(20), dp(28));
        scroll.addView(content);
        return scroll;
    }

    private ScrollView buildHomePage() {
        LinearLayout home = new LinearLayout(this);
        home.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView icon = new ImageView(this);
        int iconId = getResources().getIdentifier("ic_launcher", "mipmap", getPackageName());
        if (iconId != 0) icon.setImageResource(iconId);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(72), dp(72));
        iconLp.topMargin = dp(12);
        iconLp.gravity = Gravity.CENTER_HORIZONTAL;
        icon.setLayoutParams(iconLp);
        home.addView(icon);

        TextView logo = label("クロワコネクト", 34, true, TEXT);
        logo.setGravity(Gravity.CENTER);
        logo.setLayoutParams(matchWrap(8, 2));
        home.addView(logo);
        TextView sub = label("Linux PCとつながるアプリ", 13, false, SUB);
        sub.setGravity(Gravity.CENTER);
        sub.setLayoutParams(matchWrap(0, 18));
        home.addView(sub);

        // 検索バー風のIP入力＋探す
        LinearLayout searchBar = new LinearLayout(this);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setBackground(rounded(FIELD, 28));
        searchBar.setPadding(dp(18), dp(4), dp(6), dp(4));
        searchBar.setLayoutParams(matchWrap(4, 8));
        ipInput = new EditText(this);
        ipInput.setHint("PCのIPアドレスを入力");
        ipInput.setHintTextColor(SUB);
        ipInput.setTextColor(TEXT);
        ipInput.setTextSize(15);
        ipInput.setBackground(null);
        ipInput.setSingleLine(true);
        ipInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        if (!host.isEmpty()) ipInput.setText(host);
        ipInput.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        searchBar.addView(ipInput);
        searchBar.addView(smallButton("探す", true, v -> discover()));
        home.addView(searchBar);

        pcListView = new LinearLayout(this);
        pcListView.setOrientation(LinearLayout.VERTICAL);
        pcListView.setLayoutParams(matchWrap(0, 4));
        home.addView(pcListView);

        // ペアリングコード＋接続
        LinearLayout pairRow = new LinearLayout(this);
        pairRow.setOrientation(LinearLayout.HORIZONTAL);
        pairRow.setGravity(Gravity.CENTER_VERTICAL);
        pairRow.setLayoutParams(matchWrap(4, 2));
        codeInput = input("ペアリングコード（6桁）", InputType.TYPE_CLASS_NUMBER);
        codeInput.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pairRow.addView(codeInput);
        Button pairButton = smallButton("ペアリング", true, v -> pair());
        LinearLayout.LayoutParams pairLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pairLp.leftMargin = dp(8);
        pairButton.setLayoutParams(pairLp);
        pairRow.addView(pairButton);
        home.addView(pairRow);
        TextView codeNote = label("コードはPCで kurowa-connect-server code と打つと出るよ",
                12, false, SUB);
        codeNote.setLayoutParams(matchWrap(2, 4));
        home.addView(codeNote);

        // 保存済みPC
        savedPcView = new LinearLayout(this);
        savedPcView.setOrientation(LinearLayout.VERTICAL);
        savedPcView.setLayoutParams(matchWrap(4, 4));
        home.addView(savedPcView);

        // PCの状態＋グラフ
        LinearLayout statusCard = card("PCの状態");
        pcStatusView = label("まだ接続してないよ", 14, false, TEXT);
        pcStatusView.setLineSpacing(0, 1.3f);
        pcStatusView.setLayoutParams(matchWrap(6, 4));
        statusCard.addView(pcStatusView);
        graphView = new GraphView(this);
        graphView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(90)));
        statusCard.addView(graphView);
        home.addView(statusCard);

        // メディア＋音量
        LinearLayout mediaCard = card("メディア / 音量");
        LinearLayout mediaRow = new LinearLayout(this);
        mediaRow.setOrientation(LinearLayout.HORIZONTAL);
        mediaRow.setLayoutParams(matchWrap(6, 2));
        mediaRow.addView(mediaButton("前へ", "previous"));
        mediaRow.addView(mediaButton("再生 / 一時停止", "play-pause"));
        mediaRow.addView(mediaButton("次へ", "next"));
        mediaCard.addView(mediaRow);
        volumeLabel = label("音量", 13, false, SUB);
        volumeLabel.setLayoutParams(matchWrap(8, 0));
        mediaCard.addView(volumeLabel);
        volumeBar = new SeekBar(this);
        volumeBar.setMax(100);
        volumeBar.setProgressTintList(ColorStateList.valueOf(RED));
        volumeBar.setThumbTintList(ColorStateList.valueOf(RED));
        volumeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                volumeLabel.setText("音量 " + progress + "%");
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                setVolume(bar.getProgress());
            }
        });
        mediaCard.addView(volumeBar);
        home.addView(mediaCard);

        // ショートカット列
        LinearLayout shortcuts = new LinearLayout(this);
        shortcuts.setOrientation(LinearLayout.HORIZONTAL);
        shortcuts.setLayoutParams(matchWrap(14, 4));
        shortcuts.addView(shortcut("F", "ファイル", RED, Color.WHITE, v -> selectTab(1)));
        shortcuts.addView(shortcut("C", "クリップボード", BLUE, BG, v -> selectTab(2)));
        shortcuts.addView(shortcut("N", "通知", YELLOW, BG, v -> selectTab(4)));
        shortcuts.addView(shortcut("U", "URL", GREEN, Color.WHITE, v -> selectTab(4)));
        home.addView(shortcuts);
        return page(home);
    }

    private Button mediaButton(String text, final String action) {
        Button b = smallButton(text, false, v -> mediaAction(action));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(3);
        lp.rightMargin = dp(3);
        b.setLayoutParams(lp);
        return b;
    }

    private ScrollView buildFilePage() {
        LinearLayout box = new LinearLayout(this);
        TextView title = label("ファイル", 24, true, TEXT);
        title.setLayoutParams(matchWrap(4, 4));
        box.addView(title);
        box.addView(label("スマホとPCでファイルをやり取りするよ", 13, false, SUB));
        box.addView(pillButton("ファイルを選んでPCへ送る", true, v -> pickFile()));
        progressLabel = label("", 13, false, SUB);
        box.addView(progressLabel);
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgressTintList(ColorStateList.valueOf(RED));
        progressBar.setVisibility(View.GONE);
        progressBar.setLayoutParams(matchWrap(4, 8));
        box.addView(progressBar);

        LinearLayout shareCard = card("PCの共有フォルダ");
        shareListView = new LinearLayout(this);
        shareListView.setOrientation(LinearLayout.VERTICAL);
        shareCard.addView(shareListView);
        shareCard.addView(pillButton("一覧を更新", false, v -> refreshFiles()));
        box.addView(shareCard);
        return page(box);
    }

    private ScrollView buildClipPage() {
        LinearLayout box = new LinearLayout(this);
        TextView title = label("クリップボード", 24, true, TEXT);
        title.setLayoutParams(matchWrap(4, 4));
        box.addView(title);
        box.addView(label("テキストをPCとやり取りするよ", 13, false, SUB));
        clipInput = input("送りたいテキスト（空欄ならスマホのクリップボードを送る）",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        clipInput.setMinLines(5);
        clipInput.setGravity(Gravity.TOP);
        clipInput.setBackground(rounded(CARD, 16));
        box.addView(clipInput);
        box.addView(pillButton("PCへ送る", true, v -> sendClipboard()));
        box.addView(pillButton("PCから受け取る", false, v -> receiveClipboard()));
        return page(box);
    }

    private ScrollView buildOtherPage() {
        LinearLayout box = new LinearLayout(this);
        TextView title = label("その他", 24, true, TEXT);
        title.setLayoutParams(matchWrap(4, 4));
        box.addView(title);

        // アプリ起動
        LinearLayout appsCard = card("PCのアプリを起動");
        appSearchInput = input("アプリを検索", InputType.TYPE_CLASS_TEXT);
        appSearchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                renderApps(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        appsCard.addView(appSearchInput);
        appListView = new LinearLayout(this);
        appListView.setOrientation(LinearLayout.VERTICAL);
        appsCard.addView(appListView);
        appsCard.addView(pillButton("アプリ一覧を更新", false, v -> refreshApps()));
        box.addView(appsCard);

        // コマンド実行
        LinearLayout execCard = card("PCでコマンド実行");
        execInput = input("コマンド（例: uname -a）", InputType.TYPE_CLASS_TEXT);
        execCard.addView(execInput);
        execHistoryView = new LinearLayout(this);
        execHistoryView.setOrientation(LinearLayout.VERTICAL);
        execCard.addView(execHistoryView);
        execCard.addView(pillButton("実行", true, v -> runExec()));
        execOutputView = label("", 12, false, TEXT);
        execOutputView.setTypeface(Typeface.MONOSPACE);
        execOutputView.setBackground(rounded(BG, 12));
        execOutputView.setPadding(dp(12), dp(10), dp(12), dp(10));
        execOutputView.setLayoutParams(matchWrap(6, 4));
        execOutputView.setVisibility(View.GONE);
        execCard.addView(execOutputView);
        box.addView(execCard);

        // 画面 / 電源
        LinearLayout screenCard = card("PCの画面 / 電源");
        screenCard.addView(pillButton("PCの画面を見る", false, v -> fetchScreenshot()));
        screenshotView = new ImageView(this);
        screenshotView.setAdjustViewBounds(true);
        screenshotView.setLayoutParams(matchWrap(6, 6));
        screenshotView.setVisibility(View.GONE);
        screenCard.addView(screenshotView);
        LinearLayout powerRow = new LinearLayout(this);
        powerRow.setOrientation(LinearLayout.HORIZONTAL);
        Button lockButton = smallButton("ロック", false,
                v -> confirmPower("lock", "PCをロックする？"));
        lockButton.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        powerRow.addView(lockButton);
        Button suspendButton = smallButton("サスペンド", false,
                v -> confirmPower("suspend", "PCをサスペンドする？"));
        LinearLayout.LayoutParams suspendLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        suspendLp.leftMargin = dp(8);
        suspendButton.setLayoutParams(suspendLp);
        powerRow.addView(suspendButton);
        screenCard.addView(powerRow);
        box.addView(screenCard);

        // 通知 / URL
        LinearLayout notifyCard = card("PCへ通知");
        notifyTitleInput = input("通知のタイトル", InputType.TYPE_CLASS_TEXT);
        notifyBodyInput = input("通知の本文", InputType.TYPE_CLASS_TEXT);
        notifyCard.addView(notifyTitleInput);
        notifyCard.addView(notifyBodyInput);
        notifyCard.addView(pillButton("通知を送る", true, v -> sendNotify()));
        box.addView(notifyCard);

        LinearLayout urlCard = card("PCでURLを開く");
        urlInput = input("https://...", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        urlCard.addView(urlInput);
        urlCard.addView(pillButton("PCで開く", true, v -> openUrl()));
        box.addView(urlCard);

        // 接続情報 / 切断
        LinearLayout connCard = card("接続");
        connInfoView = label("", 14, false, TEXT);
        connInfoView.setLayoutParams(matchWrap(6, 4));
        connCard.addView(connInfoView);
        connCard.addView(pillButton("切断する", false, v -> disconnect()));
        box.addView(connCard);
        return page(box);
    }

    // ---------- 保存済みPC ----------
    private void loadSavedPcs() {
        savedPcs.clear();
        try {
            JSONArray arr = new JSONArray(prefs.getString("pcs", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                savedPcs.add(new String[]{o.optString("name"), o.optString("host"),
                        o.optString("token")});
            }
        } catch (Exception ignored) {
        }
        if (savedPcs.isEmpty()) {
            // 旧バージョン（単一保存）からの移行
            String oldHost = prefs.getString("host", "");
            String oldToken = prefs.getString("token", "");
            String oldName = prefs.getString("pc_name", "");
            if (!oldHost.isEmpty() && !oldToken.isEmpty()) {
                savedPcs.add(new String[]{oldName, oldHost, oldToken});
            }
        }
        int current = prefs.getInt("current_pc", 0);
        if (current >= 0 && current < savedPcs.size()) {
            String[] pc = savedPcs.get(current);
            pcName = pc[0];
            host = pc[1];
            token = pc[2];
        }
    }

    private void savePrefs() {
        try {
            JSONArray arr = new JSONArray();
            int current = 0;
            for (int i = 0; i < savedPcs.size(); i++) {
                String[] pc = savedPcs.get(i);
                JSONObject o = new JSONObject();
                o.put("name", pc[0]);
                o.put("host", pc[1]);
                o.put("token", pc[2]);
                arr.put(o);
                if (pc[1].equals(host)) current = i;
            }
            prefs.edit().putString("pcs", arr.toString())
                    .putInt("current_pc", current)
                    // 旧キーも残しておく（ダウングレード時用）
                    .putString("host", host).putString("token", token)
                    .putString("pc_name", pcName).apply();
        } catch (Exception ignored) {
        }
    }

    private void upsertSavedPc(String name, String pcHost, String pcToken) {
        for (String[] pc : savedPcs) {
            if (pc[1].equals(pcHost)) {
                pc[0] = name;
                pc[2] = pcToken;
                return;
            }
        }
        savedPcs.add(new String[]{name, pcHost, pcToken});
    }

    private void renderSavedPcs() {
        savedPcView.removeAllViews();
        if (savedPcs.isEmpty()) return;
        TextView head = label("保存済みのPC", 13, true, SUB);
        head.setLayoutParams(matchWrap(6, 4));
        savedPcView.addView(head);
        for (final String[] pc : savedPcs) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(rounded(CARD, 16));
            row.setPadding(dp(16), dp(10), dp(8), dp(10));
            row.setLayoutParams(matchWrap(4, 4));
            boolean active = pc[1].equals(host) && !token.isEmpty();
            TextView name = label((active ? "● " : "○ ")
                    + (pc[0].isEmpty() ? pc[1] : pc[0] + "  (" + pc[1] + ")"),
                    14, active, TEXT);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(name);
            TextView delete = label("×", 18, false, SUB);
            delete.setPadding(dp(10), dp(2), dp(10), dp(2));
            delete.setOnClickListener(v -> {
                savedPcs.remove(pc);
                if (pc[1].equals(host)) {
                    token = "";
                    if (!savedPcs.isEmpty()) {
                        String[] next = savedPcs.get(0);
                        pcName = next[0];
                        host = next[1];
                        token = next[2];
                    } else {
                        pcName = "";
                        host = "";
                    }
                    ipInput.setText(host);
                }
                savePrefs();
                renderSavedPcs();
                updateConnectionLabel();
            });
            row.addView(delete);
            row.setOnClickListener(v -> switchPc(pc));
            savedPcView.addView(row);
        }
    }

    private void switchPc(String[] pc) {
        pcName = pc[0];
        host = pc[1];
        token = pc[2];
        ipInput.setText(host);
        cpuHistory.clear();
        memHistory.clear();
        graphView.invalidate();
        appsLoaded = false;
        savePrefs();
        renderSavedPcs();
        updateConnectionLabel();
        toast((pcName.isEmpty() ? host : pcName) + " に切り替えたよ");
        refreshStatus(false);
        refreshFiles();
        refreshVolume();
    }

    private void disconnect() {
        token = "";
        savePrefs();
        renderSavedPcs();
        updateConnectionLabel();
        pcStatusView.setText("まだ接続してないよ");
        toast("切断したよ。再接続は保存済みPCをタップしてね");
    }

    private void updateConnectionLabel() {
        if (!host.isEmpty() && !token.isEmpty()) {
            addressText.setText("🔒 kurowa://" + host + ":" + PORT
                    + (pcName.isEmpty() ? "" : "  ·  " + pcName));
            statusDot.setBackground(oval(GREEN));
            connInfoView.setText("接続先: " + (pcName.isEmpty() ? host : pcName)
                    + "\nアドレス: " + host + ":" + PORT);
        } else {
            addressText.setText("PCに接続していません");
            statusDot.setBackground(oval(SUB));
            connInfoView.setText("接続していません。ホームタブでペアリングしてね。");
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    private void setProgress(final int percent, final String text) {
        runOnUiThread(() -> {
            if (percent < 0) {
                progressBar.setVisibility(View.GONE);
                progressLabel.setText(text == null ? "" : text);
            } else {
                progressBar.setVisibility(View.VISIBLE);
                progressBar.setProgress(percent);
                progressLabel.setText(text + " " + percent + "%");
            }
        });
    }

    // ---------- ネットワーク ----------
    private interface JsonCallback {
        void onResult(JSONObject json, String error);
    }

    private String baseUrl() {
        return "http://" + host + ":" + PORT;
    }

    private JSONObject httpJson(String method, String path, JSONObject body,
                                boolean auth) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(baseUrl() + path).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(20000);
        if (auth && !token.isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + token);
        }
        if (body != null) {
            byte[] bytes = body.toString().getBytes("UTF-8");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setFixedLengthStreamingMode(bytes.length);
            OutputStream os = conn.getOutputStream();
            os.write(bytes);
            os.close();
        }
        int code = conn.getResponseCode();
        InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String text = readAll(is);
        JSONObject json;
        try {
            json = new JSONObject(text);
        } catch (Exception e) {
            throw new Exception("PCからの返事が読めなかったよ (HTTP " + code + ")");
        }
        if (code >= 400) {
            throw new Exception(json.optString("error", "エラー (HTTP " + code + ")"));
        }
        return json;
    }

    private String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[4096];
        int n;
        while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
        br.close();
        return sb.toString();
    }

    private void callJson(final String method, final String path, final JSONObject body,
                          final boolean auth, final JsonCallback cb) {
        new Thread(() -> {
            try {
                final JSONObject json = httpJson(method, path, body, auth);
                runOnUiThread(() -> cb.onResult(json, null));
            } catch (final Exception e) {
                runOnUiThread(() -> cb.onResult(null, friendlyError(e)));
            }
        }).start();
    }

    private String friendlyError(Exception e) {
        String msg = e.getMessage();
        if (msg == null || msg.isEmpty()) msg = e.getClass().getSimpleName();
        if (msg.contains("ECONNREFUSED") || msg.contains("Failed to connect")) {
            return "PCにつながらなかったよ。サーバーが起動してるか、同じWi-Fiか確認してね";
        }
        if (msg.contains("timed out") || msg.contains("ETIMEDOUT")) {
            return "PCから返事がなかったよ（タイムアウト）";
        }
        return msg;
    }

    private boolean requireConnection() {
        if (host.isEmpty() || token.isEmpty()) {
            toast("先にPCとペアリングしてね");
            selectTab(0);
            return false;
        }
        return true;
    }

    // ---------- PC発見 ----------
    private void discover() {
        toast("LAN内のPCを探してるよ…");
        pcListView.removeAllViews();
        new Thread(() -> {
            final List<String[]> found = new ArrayList<>();
            WifiManager.MulticastLock lock = null;
            DatagramSocket sock = null;
            try {
                WifiManager wm = (WifiManager) getApplicationContext()
                        .getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    lock = wm.createMulticastLock("kurowa-connect");
                    lock.setReferenceCounted(false);
                    lock.acquire();
                }
                sock = new DatagramSocket();
                sock.setBroadcast(true);
                sock.setSoTimeout(400);
                byte[] msg = "KUROWA_CONNECT_DISCOVER".getBytes("UTF-8");
                Set<String> targets = new HashSet<>();
                targets.add("255.255.255.255");
                try {
                    if (wm != null && wm.getDhcpInfo() != null) {
                        int ip = wm.getDhcpInfo().ipAddress;
                        int mask = wm.getDhcpInfo().netmask;
                        int bcast = (ip & mask) | ~mask;
                        targets.add(String.format("%d.%d.%d.%d",
                                bcast & 0xff, (bcast >> 8) & 0xff,
                                (bcast >> 16) & 0xff, (bcast >> 24) & 0xff));
                    }
                } catch (Exception ignored) {
                }
                for (String target : targets) {
                    try {
                        sock.send(new DatagramPacket(msg, msg.length,
                                InetAddress.getByName(target), PORT));
                    } catch (Exception ignored) {
                    }
                }
                Set<String> seen = new HashSet<>();
                long end = System.currentTimeMillis() + 2500;
                byte[] buf = new byte[2048];
                while (System.currentTimeMillis() < end) {
                    try {
                        DatagramPacket packet = new DatagramPacket(buf, buf.length);
                        sock.receive(packet);
                        String text = new String(packet.getData(), 0, packet.getLength(), "UTF-8");
                        JSONObject json = new JSONObject(text);
                        if (!"kurowa-connect".equals(json.optString("app"))) continue;
                        String ip = packet.getAddress().getHostAddress();
                        if (seen.add(ip)) {
                            found.add(new String[]{json.optString("name", ip), ip});
                        }
                    } catch (Exception ignored) {
                        // タイムアウトは無視して待つ
                    }
                }
            } catch (final Exception e) {
                runOnUiThread(() -> toast("探索に失敗したよ: " + friendlyError(e)));
            } finally {
                if (sock != null) sock.close();
                if (lock != null && lock.isHeld()) lock.release();
            }
            runOnUiThread(() -> {
                pcListView.removeAllViews();
                if (found.isEmpty()) {
                    TextView none = label("PCが見つからなかったよ。サーバーが起動してるか確認してね",
                            13, false, SUB);
                    none.setLayoutParams(matchWrap(4, 4));
                    pcListView.addView(none);
                    return;
                }
                for (final String[] pc : found) {
                    TextView row = label(pc[0] + "  (" + pc[1] + ")", 15, false, TEXT);
                    row.setBackground(rounded(CARD, 16));
                    row.setPadding(dp(16), dp(12), dp(16), dp(12));
                    row.setLayoutParams(matchWrap(4, 4));
                    row.setOnClickListener(v -> {
                        ipInput.setText(pc[1]);
                        toast(pc[0] + " を選んだよ。コードを入れてペアリングしてね");
                    });
                    pcListView.addView(row);
                }
            });
        }).start();
    }

    // ---------- ペアリング ----------
    private void pair() {
        final String ip = ipInput.getText().toString().trim();
        final String code = codeInput.getText().toString().trim();
        if (ip.isEmpty()) {
            toast("PCのIPアドレスを入れるか、PCを探して選んでね");
            return;
        }
        if (code.length() != 6) {
            toast("ペアリングコードは6桁だよ");
            return;
        }
        host = ip;
        try {
            JSONObject body = new JSONObject();
            body.put("code", code);
            body.put("device", Build.MODEL);
            callJson("POST", "/api/pair", body, false, (json, error) -> {
                if (error != null) {
                    toast("ペアリングできなかったよ: " + error);
                    return;
                }
                token = json.optString("token", "");
                pcName = json.optString("hostname", "");
                upsertSavedPc(pcName, host, token);
                savePrefs();
                renderSavedPcs();
                updateConnectionLabel();
                toast(pcName + " とペアリングできたよ！");
                refreshStatus(false);
                refreshFiles();
                refreshVolume();
            });
        } catch (Exception e) {
            toast("エラー: " + e.getMessage());
        }
    }

    // ---------- PCの状態 ----------
    private void refreshStatus(final boolean silent) {
        if (host.isEmpty() || token.isEmpty()) {
            if (!silent) requireConnection();
            return;
        }
        if (!silent) pcStatusView.setText("読み込み中…");
        callJson("GET", "/api/status", null, true, (json, error) -> {
            if (error != null) {
                if (!silent) pcStatusView.setText("状態を取れなかったよ: " + error);
                return;
            }
            JSONObject s = json.optJSONObject("status");
            if (s == null) {
                if (!silent) pcStatusView.setText("状態を取れなかったよ");
                return;
            }
            pcName = s.optString("hostname", pcName);
            upsertSavedPc(pcName, host, token);
            savePrefs();
            updateConnectionLabel();
            StringBuilder sb = new StringBuilder();
            sb.append("ホスト名: ").append(s.optString("hostname")).append("\n");
            sb.append("OS: ").append(s.optString("os")).append("\n");
            if (!s.isNull("cpu_percent")) {
                double cpu = s.optDouble("cpu_percent");
                sb.append("CPU使用率: ").append(cpu).append("%\n");
                cpuHistory.add((float) cpu);
                if (cpuHistory.size() > 30) cpuHistory.remove(0);
            }
            JSONObject mem = s.optJSONObject("memory");
            if (mem != null && !mem.isNull("total") && mem.optLong("total") > 0) {
                sb.append("メモリ: ").append(humanSize(mem.optLong("used")))
                        .append(" / ").append(humanSize(mem.optLong("total"))).append("\n");
                memHistory.add((float) (mem.optLong("used") * 100.0 / mem.optLong("total")));
                if (memHistory.size() > 30) memHistory.remove(0);
            }
            JSONObject disk = s.optJSONObject("disk");
            if (disk != null) {
                sb.append("ディスク空き: ").append(humanSize(disk.optLong("free")))
                        .append(" / ").append(humanSize(disk.optLong("total"))).append("\n");
            }
            if (!s.isNull("uptime_seconds")) {
                sb.append("稼働時間: ").append(humanDuration(s.optLong("uptime_seconds"))).append("\n");
            }
            JSONObject battery = s.optJSONObject("battery");
            if (battery != null) {
                sb.append("バッテリー: ").append(battery.optInt("capacity")).append("%");
                if (!battery.isNull("status")) {
                    sb.append(" (").append(battery.optString("status")).append(")");
                }
                sb.append("\n");
            }
            pcStatusView.setText(sb.toString().trim());
            graphView.invalidate();
        });
    }

    // ---------- メディア / 音量 / 電源 ----------
    private void mediaAction(String action) {
        if (!requireConnection()) return;
        try {
            JSONObject body = new JSONObject();
            body.put("action", action);
            callJson("POST", "/api/media", body, true, (json, error) -> {
                if (error != null) {
                    toast(error);
                    return;
                }
                String title = json.optString("title", "");
                toast(title.isEmpty() ? json.optString("message", "送ったよ")
                        : json.optString("status", "") + ": " + title);
            });
        } catch (Exception e) {
            toast("エラー: " + e.getMessage());
        }
    }

    private void refreshVolume() {
        if (host.isEmpty() || token.isEmpty()) return;
        callJson("GET", "/api/volume", null, true, (json, error) -> {
            if (error != null) {
                volumeLabel.setText("音量: " + error);
                return;
            }
            int volume = json.optInt("volume", 0);
            volumeBar.setProgress(volume);
            volumeLabel.setText("音量 " + volume + "%"
                    + (json.optBoolean("muted") ? "（ミュート中）" : ""));
        });
    }

    private void setVolume(int percent) {
        if (!requireConnection()) return;
        try {
            JSONObject body = new JSONObject();
            body.put("percent", percent);
            callJson("POST", "/api/volume", body, true, (json, error) -> {
                if (error != null) toast(error);
            });
        } catch (Exception e) {
            toast("エラー: " + e.getMessage());
        }
    }

    private void confirmPower(final String action, String message) {
        if (!requireConnection()) return;
        new AlertDialog.Builder(this)
                .setTitle("確認")
                .setMessage(message)
                .setPositiveButton("実行する", (dialog, which) -> {
                    try {
                        JSONObject body = new JSONObject();
                        body.put("action", action);
                        callJson("POST", "/api/power", body, true, (json, error) -> {
                            if (error != null) toast(error);
                            else toast(json.optString("message", "実行したよ"));
                        });
                    } catch (Exception e) {
                        toast("エラー: " + e.getMessage());
                    }
                })
                .setNegativeButton("やめる", null)
                .show();
    }

    // ---------- ファイル送信 ----------
    private void pickFile() {
        if (!requireConnection()) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, REQ_FILE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FILE && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            final Uri uri = data.getData();
            new Thread(() -> uploadOne(uri)).start();
        }
    }

    /** 共有インテント（他アプリから「共有」）を受ける */
    private void handleShareIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_SEND.equals(action)
                && !Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            return;
        }
        final List<Uri> uris = new ArrayList<>();
        String sharedText = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (Intent.ACTION_SEND.equals(action)) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) uris.add(uri);
        } else {
            ArrayList<Uri> list = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (list != null) uris.addAll(list);
        }
        if (uris.isEmpty() && (sharedText == null || sharedText.isEmpty())) return;
        if (host.isEmpty() || token.isEmpty()) {
            selectTab(0);
            toast("共有を受け取ったけど、まだPCとつながってないよ。先にペアリングしてね");
            if (sharedText != null && !sharedText.isEmpty()) {
                clipInput.setText(sharedText);
            }
            return;
        }
        if (!uris.isEmpty()) {
            selectTab(1);
            toast(uris.size() + "個のファイルをPCへ送るよ");
            new Thread(() -> {
                for (Uri uri : uris) uploadOne(uri);
            }).start();
        } else {
            clipInput.setText(sharedText);
            selectTab(2);
            sendClipboard();
        }
    }

    private void uploadOne(final Uri uri) {
        String name = "file";
        long size = -1;
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE},
                    null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx);
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx);
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        final String fileName = name;
        try {
            HttpURLConnection conn = (HttpURLConnection)
                    new URL(baseUrl() + "/api/upload").openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(0);
            conn.setDoOutput(true);
            conn.setRequestProperty("Authorization", "Bearer " + token);
            conn.setRequestProperty("X-Filename", URLEncoder.encode(fileName, "UTF-8"));
            conn.setRequestProperty("Content-Type", "application/octet-stream");
            InputStream rawIs = getContentResolver().openInputStream(uri);
            if (rawIs == null) throw new Exception("ファイルを開けなかったよ");
            if (size < 0) {
                File tmp = File.createTempFile("upload", ".bin", getCacheDir());
                FileOutputStream fos = new FileOutputStream(tmp);
                byte[] spoolBuf = new byte[64 * 1024];
                int sn;
                long total = 0;
                while ((sn = rawIs.read(spoolBuf)) > 0) {
                    fos.write(spoolBuf, 0, sn);
                    total += sn;
                }
                fos.close();
                rawIs.close();
                size = total;
                rawIs = new java.io.FileInputStream(tmp);
                tmp.deleteOnExit();
            }
            conn.setFixedLengthStreamingMode(size);
            InputStream is = rawIs;
            OutputStream os = conn.getOutputStream();
            byte[] buf = new byte[64 * 1024];
            long sent = 0;
            int n;
            setProgress(0, fileName + " を送信中");
            while ((n = is.read(buf)) > 0) {
                os.write(buf, 0, n);
                sent += n;
                if (size > 0) {
                    setProgress((int) (sent * 100 / size), fileName + " を送信中");
                }
            }
            os.flush();
            os.close();
            is.close();
            int code = conn.getResponseCode();
            String text = readAll(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
            JSONObject json = new JSONObject(text);
            if (code >= 400) throw new Exception(json.optString("error", "HTTP " + code));
            final String saved = json.optString("name", fileName);
            setProgress(-1, "");
            runOnUiThread(() -> toast("送れたよ！ PCの「クロワコネクト受信」に " + saved + " があるはず"));
        } catch (final Exception e) {
            setProgress(-1, "");
            runOnUiThread(() -> toast("送信できなかったよ: " + friendlyError(e)));
        }
    }

    // ---------- 共有ファイル ----------
    private void refreshFiles() {
        if (host.isEmpty() || token.isEmpty()) return;
        callJson("GET", "/api/files", null, true, (json, error) -> {
            shareListView.removeAllViews();
            if (error != null) {
                shareListView.addView(label("一覧を取れなかったよ: " + error, 13, false, SUB));
                return;
            }
            JSONArray files = json.optJSONArray("files");
            if (files == null || files.length() == 0) {
                shareListView.addView(label("共有フォルダは空っぽだよ", 13, false, SUB));
                return;
            }
            for (int i = 0; i < files.length(); i++) {
                JSONObject f = files.optJSONObject(i);
                if (f == null) continue;
                final String name = f.optString("name");
                long size = f.optLong("size");
                TextView row = label(name + "\n" + humanSize(size), 14, false, TEXT);
                row.setBackground(rounded(FIELD, 12));
                row.setPadding(dp(14), dp(10), dp(14), dp(10));
                row.setLayoutParams(matchWrap(4, 4));
                row.setOnClickListener(v -> downloadFile(name));
                shareListView.addView(row);
            }
        });
    }

    private void downloadFile(final String name) {
        new Thread(() -> {
            try {
                String url = baseUrl() + "/api/download?name=" + URLEncoder.encode(name, "UTF-8");
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(0);
                conn.setRequestProperty("Authorization", "Bearer " + token);
                int code = conn.getResponseCode();
                if (code >= 400) {
                    String text = readAll(conn.getErrorStream());
                    String msg = "HTTP " + code;
                    try {
                        msg = new JSONObject(text).optString("error", msg);
                    } catch (Exception ignored) {
                    }
                    throw new Exception(msg);
                }
                long total = conn.getContentLength();
                InputStream is = conn.getInputStream();
                OutputStream os = openDownloadOutput(name);
                byte[] buf = new byte[64 * 1024];
                long got = 0;
                int n;
                setProgress(0, name + " を受信中");
                while ((n = is.read(buf)) > 0) {
                    os.write(buf, 0, n);
                    got += n;
                    if (total > 0) setProgress((int) (got * 100 / total), name + " を受信中");
                }
                os.flush();
                os.close();
                is.close();
                setProgress(-1, "");
                runOnUiThread(() -> toast("受け取れたよ！ ダウンロードフォルダの " + name));
            } catch (final Exception e) {
                setProgress(-1, "");
                runOnUiThread(() -> toast("受信できなかったよ: " + friendlyError(e)));
            }
        }).start();
    }

    private OutputStream openDownloadOutput(String name) throws Exception {
        ContentResolver resolver = getContentResolver();
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, name);
            values.put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream");
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new Exception("ダウンロードフォルダに作れなかったよ");
            OutputStream os = resolver.openOutputStream(uri);
            if (os == null) throw new Exception("ダウンロードフォルダに書けなかったよ");
            return os;
        }
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (!dir.exists()) dir.mkdirs();
        File out = new File(dir, name);
        int i = 1;
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        while (out.exists()) {
            out = new File(dir, base + " (" + (i++) + ")" + ext);
        }
        return new FileOutputStream(out);
    }

    // ---------- クリップボード ----------
    private void sendClipboard() {
        if (!requireConnection()) return;
        String text = clipInput.getText().toString();
        if (text.isEmpty()) {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            CharSequence clip = null;
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                clip = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            }
            if (clip == null || clip.length() == 0) {
                toast("送るテキストが空っぽだよ");
                return;
            }
            text = clip.toString();
            clipInput.setText(text);
        }
        try {
            JSONObject body = new JSONObject();
            body.put("text", text);
            callJson("POST", "/api/clipboard", body, true, (json, error) -> {
                if (error != null) toast("送れなかったよ: " + error);
                else toast(json.optString("message", "送れたよ"));
            });
        } catch (Exception e) {
            toast("エラー: " + e.getMessage());
        }
    }

    private void receiveClipboard() {
        if (!requireConnection()) return;
        callJson("GET", "/api/clipboard", null, true, (json, error) -> {
            if (error != null) {
                toast("受け取れなかったよ: " + error);
                return;
            }
            String text = json.optString("text", "");
            if (text.isEmpty()) {
                toast("PCのクリップボードが空っぽみたい");
                return;
            }
            clipInput.setText(text);
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("kurowa-connect", text));
            }
            toast("受け取ってコピーしたよ");
        });
    }

    // ---------- 通知 / URL ----------
    private void sendNotify() {
        if (!requireConnection()) return;
        String title = notifyTitleInput.getText().toString().trim();
        String body = notifyBodyInput.getText().toString().trim();
        if (title.isEmpty() && body.isEmpty()) {
            toast("タイトルか本文を入れてね");
            return;
        }
        try {
            JSONObject json = new JSONObject();
            json.put("title", title.isEmpty() ? "クロワコネクト" : title);
            json.put("body", body);
            callJson("POST", "/api/notify", json, true, (res, error) -> {
                if (error != null) toast("送れなかったよ: " + error);
                else toast(res.optString("message", "送れたよ"));
            });
        } catch (Exception e) {
            toast("エラー: " + e.getMessage());
        }
    }

    private void openUrl() {
        if (!requireConnection()) return;
        String url = urlInput.getText().toString().trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            toast("http:// か https:// で始まるURLを入れてね");
            return;
        }
        try {
            JSONObject json = new JSONObject();
            json.put("url", url);
            callJson("POST", "/api/open-url", json, true, (res, error) -> {
                if (error != null) toast("開けなかったよ: " + error);
                else toast(res.optString("message", "PCで開いたよ"));
            });
        } catch (Exception e) {
            toast("エラー: " + e.getMessage());
        }
    }

    // ---------- アプリ起動 ----------
    private void refreshApps() {
        if (!requireConnection()) return;
        appListView.removeAllViews();
        appListView.addView(label("読み込み中…", 13, false, SUB));
        callJson("GET", "/api/apps", null, true, (json, error) -> {
            if (error != null) {
                appListView.removeAllViews();
                appListView.addView(label("一覧を取れなかったよ: " + error, 13, false, SUB));
                return;
            }
            appList.clear();
            JSONArray apps = json.optJSONArray("apps");
            if (apps != null) {
                for (int i = 0; i < apps.length(); i++) {
                    JSONObject a = apps.optJSONObject(i);
                    if (a != null) {
                        appList.add(new String[]{a.optString("id"), a.optString("name")});
                    }
                }
            }
            appsLoaded = true;
            renderApps(appSearchInput.getText().toString());
        });
    }

    private void renderApps(String query) {
        appListView.removeAllViews();
        String q = query == null ? "" : query.trim().toLowerCase();
        int shown = 0;
        for (final String[] app : appList) {
            if (!q.isEmpty() && !app[1].toLowerCase().contains(q)
                    && !app[0].toLowerCase().contains(q)) {
                continue;
            }
            TextView row = label(app[1], 15, false, TEXT);
            row.setSingleLine(true);
            row.setEllipsize(TextUtils.TruncateAt.END);
            row.setBackground(rounded(FIELD, 12));
            row.setPadding(dp(14), dp(10), dp(14), dp(10));
            row.setLayoutParams(matchWrap(3, 3));
            row.setOnClickListener(v -> launchApp(app[0], app[1]));
            appListView.addView(row);
            shown++;
            if (shown >= 100) break;
        }
        if (shown == 0) {
            appListView.addView(label(appList.isEmpty()
                    ? "まだ一覧を読み込んでないよ" : "見つからなかったよ", 13, false, SUB));
        }
    }

    private void launchApp(String id, final String name) {
        if (!requireConnection()) return;
        try {
            JSONObject body = new JSONObject();
            body.put("id", id);
            callJson("POST", "/api/apps/launch", body, true, (json, error) -> {
                if (error != null) toast(error);
                else toast(json.optString("message", name + " を起動したよ"));
            });
        } catch (Exception e) {
            toast("エラー: " + e.getMessage());
        }
    }

    // ---------- コマンド実行 ----------
    private void runExec() {
        if (!requireConnection()) return;
        final String command = execInput.getText().toString().trim();
        if (command.isEmpty()) {
            toast("コマンドを入れてね");
            return;
        }
        saveExecHistory(command);
        execOutputView.setVisibility(View.VISIBLE);
        execOutputView.setText("実行中…");
        try {
            JSONObject body = new JSONObject();
            body.put("command", command);
            callJson("POST", "/api/exec", body, true, (json, error) -> {
                if (error != null) {
                    execOutputView.setText(error);
                    return;
                }
                StringBuilder sb = new StringBuilder();
                sb.append("$ ").append(command).append("\n");
                String stdout = json.optString("stdout", "");
                String stderr = json.optString("stderr", "");
                if (!stdout.isEmpty()) sb.append(stdout);
                if (!stderr.isEmpty()) sb.append(stderr);
                sb.append("\n[終了コード ").append(json.optInt("exit_code")).append("]");
                if (json.optBoolean("truncated")) sb.append("（出力は途中で切り詰めたよ）");
                execOutputView.setText(sb.toString());
            });
        } catch (Exception e) {
            execOutputView.setText("エラー: " + e.getMessage());
        }
    }

    private void saveExecHistory(String command) {
        List<String> history = loadExecHistory();
        history.remove(command);
        history.add(0, command);
        while (history.size() > 5) history.remove(history.size() - 1);
        try {
            JSONArray arr = new JSONArray();
            for (String h : history) arr.put(h);
            prefs.edit().putString("exec_history", arr.toString()).apply();
        } catch (Exception ignored) {
        }
        renderExecHistory();
    }

    private List<String> loadExecHistory() {
        List<String> history = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("exec_history", "[]"));
            for (int i = 0; i < arr.length(); i++) history.add(arr.optString(i));
        } catch (Exception ignored) {
        }
        return history;
    }

    private void renderExecHistory() {
        execHistoryView.removeAllViews();
        for (final String command : loadExecHistory()) {
            TextView row = label("履歴: " + command, 12, false, SUB);
            row.setSingleLine(true);
            row.setEllipsize(TextUtils.TruncateAt.END);
            row.setPadding(dp(4), dp(4), dp(4), dp(4));
            row.setOnClickListener(v -> execInput.setText(command));
            execHistoryView.addView(row);
        }
    }

    // ---------- スクリーンショット ----------
    private void fetchScreenshot() {
        if (!requireConnection()) return;
        toast("PCの画面を撮ってるよ…");
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(baseUrl() + "/api/screenshot").openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(20000);
                conn.setRequestProperty("Authorization", "Bearer " + token);
                int code = conn.getResponseCode();
                if (code >= 400) {
                    String text = readAll(conn.getErrorStream());
                    String msg = "HTTP " + code;
                    try {
                        msg = new JSONObject(text).optString("error", msg);
                    } catch (Exception ignored) {
                    }
                    throw new Exception(msg);
                }
                InputStream is = conn.getInputStream();
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
                is.close();
                final Bitmap bitmap = BitmapFactory.decodeByteArray(
                        baos.toByteArray(), 0, baos.size());
                if (bitmap == null) throw new Exception("画像を読めなかったよ");
                runOnUiThread(() -> {
                    screenshotView.setImageBitmap(bitmap);
                    screenshotView.setVisibility(View.VISIBLE);
                });
            } catch (final Exception e) {
                runOnUiThread(() -> toast(friendlyError(e)));
            }
        }).start();
    }

    // ---------- 画面タブ（Screen Control） ----------
    private ScrollView buildScreenPage() {
        LinearLayout box = new LinearLayout(this);
        TextView title = label("画面", 24, true, TEXT);
        title.setLayoutParams(matchWrap(4, 4));
        box.addView(title);
        screenStatusView = label("PC画面を表示するよ。タップでクリック、長押しで右クリック、"
                + "ドラッグで移動、二本指スワイプでスクロール。", 13, false, SUB);
        screenStatusView.setLayoutParams(matchWrap(2, 6));
        box.addView(screenStatusView);

        screenView = new ImageView(this);
        screenView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        screenView.setBackground(rounded(CARD, 12));
        screenView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(320)));
        screenView.setOnTouchListener((view, event) -> onScreenTouch(event));
        box.addView(screenView);

        LinearLayout controlRow = new LinearLayout(this);
        controlRow.setOrientation(LinearLayout.HORIZONTAL);
        controlRow.setLayoutParams(matchWrap(8, 2));
        screenPauseButton = smallButton("一時停止", false, v -> {
            screenPaused = !screenPaused;
            screenPauseButton.setText(screenPaused ? "再開" : "一時停止");
            if (!screenPaused) fetchScreenFrame();
        });
        screenPauseButton.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        controlRow.addView(screenPauseButton);
        Button retry = smallButton("再試行", false, v -> fetchScreenFrame());
        LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        retryLp.leftMargin = dp(8);
        retry.setLayoutParams(retryLp);
        controlRow.addView(retry);
        box.addView(controlRow);

        LinearLayout clickRow = new LinearLayout(this);
        clickRow.setOrientation(LinearLayout.HORIZONTAL);
        clickRow.setLayoutParams(matchWrap(4, 2));
        clickRow.addView(screenButton("左クリック", () -> sendClick("left")));
        clickRow.addView(screenButton("右クリック", () -> sendClick("right")));
        clickRow.addView(screenButton("スクロール↑", () -> sendScroll(3)));
        clickRow.addView(screenButton("スクロール↓", () -> sendScroll(-3)));
        box.addView(clickRow);

        LinearLayout textRow = new LinearLayout(this);
        textRow.setOrientation(LinearLayout.HORIZONTAL);
        textRow.setGravity(Gravity.CENTER_VERTICAL);
        textRow.setLayoutParams(matchWrap(6, 2));
        screenTextInput = input("PCへ打つ文字（ASCIIのみ）", InputType.TYPE_CLASS_TEXT);
        screenTextInput.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        textRow.addView(screenTextInput);
        Button sendText = smallButton("送信", true, v -> {
            String text = screenTextInput.getText().toString();
            if (text.isEmpty()) {
                toast("文字を入れてね");
                return;
            }
            try {
                JSONObject body = new JSONObject();
                body.put("type", "text");
                body.put("text", text);
                sendInput(body);
                screenTextInput.setText("");
            } catch (Exception e) {
                toast("エラー: " + e.getMessage());
            }
        });
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sendLp.leftMargin = dp(8);
        sendText.setLayoutParams(sendLp);
        textRow.addView(sendText);
        box.addView(textRow);

        HorizontalScrollView keyScroll = new HorizontalScrollView(this);
        keyScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout keyRow = new LinearLayout(this);
        keyRow.setOrientation(LinearLayout.HORIZONTAL);
        keyRow.setPadding(0, dp(6), 0, dp(6));
        String[][] keys = {{"Enter", "enter"}, {"BS", "backspace"}, {"Tab", "tab"},
                {"Esc", "esc"}, {"↑", "up"}, {"↓", "down"}, {"←", "left"},
                {"→", "right"}, {"Ctrl+C", "ctrl+c"}, {"Ctrl+V", "ctrl+v"},
                {"Alt+Tab", "alt+tab"}, {"Super", "super"}};
        for (final String[] key : keys) {
            keyRow.addView(chip(key[0], v -> sendKey(key[1])));
        }
        keyScroll.addView(keyRow);
        box.addView(keyScroll);
        return page(box);
    }

    private Button screenButton(String text, final Runnable action) {
        Button b = smallButton(text, false, v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(3);
        lp.rightMargin = dp(3);
        b.setLayoutParams(lp);
        return b;
    }

    private void sendInput(JSONObject body) {
        if (!requireConnection()) return;
        callJson("POST", "/api/input", body, true, (json, error) -> {
            if (error != null) toast(error);
        });
    }

    private void sendClick(String button) {
        try {
            JSONObject body = new JSONObject();
            body.put("type", "click");
            body.put("button", button);
            body.put("x", lastTouchX);
            body.put("y", lastTouchY);
            sendInput(body);
        } catch (Exception ignored) {
        }
    }

    private void sendScroll(int dy) {
        try {
            JSONObject body = new JSONObject();
            body.put("type", "scroll");
            body.put("dy", dy);
            sendInput(body);
        } catch (Exception ignored) {
        }
    }

    private void sendKey(String key) {
        try {
            JSONObject body = new JSONObject();
            body.put("type", "key");
            body.put("key", key);
            sendInput(body);
        } catch (Exception ignored) {
        }
    }

    private void sendPointer(String type, String button, float x, float y) {
        try {
            JSONObject body = new JSONObject();
            body.put("type", type);
            if (button != null) body.put("button", button);
            body.put("x", x);
            body.put("y", y);
            sendInput(body);
        } catch (Exception ignored) {
        }
    }

    /** 表示画像の実描画矩形基準で正規化座標へ変換。範囲外はクランプ。 */
    private float[] toNormalized(float viewX, float viewY) {
        if (screenBitmapW <= 0 || screenBitmapH <= 0) return null;
        float viewW = screenView.getWidth();
        float viewH = screenView.getHeight();
        float scale = Math.min(viewW / screenBitmapW, viewH / screenBitmapH);
        float drawW = screenBitmapW * scale;
        float drawH = screenBitmapH * scale;
        float left = (viewW - drawW) / 2f;
        float top = (viewH - drawH) / 2f;
        float x = (viewX - left) / drawW;
        float y = (viewY - top) / drawH;
        x = Math.max(0f, Math.min(1f, x));
        y = Math.max(0f, Math.min(1f, y));
        return new float[]{x, y};
    }

    private boolean onScreenTouch(android.view.MotionEvent event) {
        if (host.isEmpty() || token.isEmpty()) {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                toast("先にホームで接続してね");
            }
            return true;
        }
        int action = event.getActionMasked();
        if (event.getPointerCount() >= 2) {
            float avgY = (event.getY(0) + event.getY(1)) / 2f;
            if (action == android.view.MotionEvent.ACTION_POINTER_DOWN) {
                twoFingerY = avgY;
                twoFingerAccum = 0;
            } else if (action == android.view.MotionEvent.ACTION_MOVE) {
                twoFingerAccum += avgY - twoFingerY;
                twoFingerY = avgY;
                int steps = (int) (twoFingerAccum / dp(40));
                if (steps != 0) {
                    // 指を下へ動かす＝コンテンツを下へ＝ホイール上（正）
                    sendScroll(Math.max(-10, Math.min(10, steps)));
                    twoFingerAccum -= steps * dp(40);
                }
            }
            return true;
        }
        float[] pos = toNormalized(event.getX(), event.getY());
        if (pos == null) return true;
        lastTouchX = pos[0];
        lastTouchY = pos[1];
        switch (action) {
            case android.view.MotionEvent.ACTION_DOWN:
                touchDownTime = System.currentTimeMillis();
                touchDownX = event.getX();
                touchDownY = event.getY();
                dragging = false;
                break;
            case android.view.MotionEvent.ACTION_MOVE:
                if (!dragging && Math.hypot(event.getX() - touchDownX,
                        event.getY() - touchDownY) > dp(12)) {
                    dragging = true;
                    float[] start = toNormalized(touchDownX, touchDownY);
                    if (start != null) sendPointer("down", "left", start[0], start[1]);
                }
                if (dragging) {
                    long now = System.currentTimeMillis();
                    if (now - lastMoveSent > 50) {
                        lastMoveSent = now;
                        sendPointer("move", null, pos[0], pos[1]);
                    }
                }
                break;
            case android.view.MotionEvent.ACTION_UP:
                if (dragging) {
                    sendPointer("up", "left", pos[0], pos[1]);
                    dragging = false;
                } else if (System.currentTimeMillis() - touchDownTime >= 500) {
                    sendPointer("click", "right", pos[0], pos[1]);
                } else {
                    sendPointer("click", "left", pos[0], pos[1]);
                }
                break;
            case android.view.MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    sendPointer("up", "left", pos[0], pos[1]);
                    dragging = false;
                }
                break;
            default:
                break;
        }
        return true;
    }

    private void fetchScreenFrame() {
        if (screenFetching || host.isEmpty() || token.isEmpty()) {
            if (host.isEmpty() || token.isEmpty()) {
                screenStatusView.setText("先にホームで接続してね");
            }
            return;
        }
        screenFetching = true;
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(baseUrl() + "/api/screenshot").openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("Authorization", "Bearer " + token);
                int code = conn.getResponseCode();
                if (code >= 400) {
                    String text = readAll(conn.getErrorStream());
                    String msg = "HTTP " + code;
                    try {
                        msg = new JSONObject(text).optString("error", msg);
                    } catch (Exception ignored) {
                    }
                    throw new Exception(msg);
                }
                InputStream is = conn.getInputStream();
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
                is.close();
                final Bitmap bitmap = BitmapFactory.decodeByteArray(
                        baos.toByteArray(), 0, baos.size());
                if (bitmap == null) throw new Exception("画像を読めなかったよ");
                runOnUiThread(() -> {
                    screenBitmapW = bitmap.getWidth();
                    screenBitmapH = bitmap.getHeight();
                    screenView.setImageBitmap(bitmap);
                    screenStatusView.setText("タップでクリック、長押しで右クリック、"
                            + "ドラッグで移動、二本指スワイプでスクロール。");
                });
            } catch (final Exception e) {
                runOnUiThread(() -> screenStatusView.setText(
                        "画面を取れなかったよ: " + friendlyError(e) + "（再試行ボタンで再取得）"));
            } finally {
                screenFetching = false;
            }
        }).start();
    }

    // ---------- 表示用ヘルパー ----------
    private String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        String[] units = {"KB", "MB", "GB", "TB"};
        double v = bytes;
        int i = -1;
        while (v >= 1024 && i < units.length - 1) {
            v /= 1024;
            i++;
        }
        return String.format("%.1f %s", v, units[i]);
    }

    private String humanDuration(long seconds) {
        long days = seconds / 86400;
        long hours = (seconds % 86400) / 3600;
        long minutes = (seconds % 3600) / 60;
        if (days > 0) return days + "日" + hours + "時間";
        if (hours > 0) return hours + "時間" + minutes + "分";
        return minutes + "分";
    }
}
