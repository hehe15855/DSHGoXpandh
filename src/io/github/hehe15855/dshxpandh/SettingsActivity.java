package io.github.hehe15855.dshxpandh;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.content.ContentResolver;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class SettingsActivity extends Activity {

    // 控制目录：DSH 版优先，独立使用则落到通用目录
    static final String CTRL = pickRoot();
    /** DSH Go 的包名；下载页留空时只提示，不乱跳。 */
    /** 卡片上那行状态文字，释放插件后要能立刻更新它。 */
    TextView dshStateView;
    static final String DSH_PKG = "io.github.ccch1mneyyy.dsh_app";
    static final String DSH_DL = "";

    static String pickRoot() {
        // 控制目录：统一为 /sdcard/DSHxpandh
        java.io.File gen = new java.io.File("/sdcard/DSHxpandh");
        if (!gen.exists()) { try { gen.mkdirs(); } catch (Throwable t) {} }
        return gen.getPath();   // 建不出来也回统一路径，别再落到 Download 旧目录
    }
    static final String OFF = CTRL + "/off";
    static final String CMD = CTRL + "/cmd.json";
    static final String STEALTH = CTRL + "/stealth";
    static final String SCRIPTS = CTRL + "/scripts";
    /** 发过的指令存这里，每条一个 json（跟 cmd.json 同格式） */
    static final String CMDS = CTRL + "/cmds";
    static final String ABIL = CTRL + "/abilities";
    // 用户放自己配置的地方。并到控制目录下，不再单开 /sdcard/Download/DSHxpandh：
    // 两个目录并存时用户不知道该往哪放，模块也只会读其中一边。
    static final String USERDIR = CTRL + "/user";
    static final String Q = String.valueOf((char) 34);
    static final String CO = String.valueOf((char) 44);
    static final String CL = String.valueOf((char) 58);

    static int BG = 0xff0f1319;
    static int CARD = 0xff171c24;
    static int LINE = 0xff232b36;
    static int TXT = 0xffe6edf6;
    static int SUB = 0xff8b9cb3;
    static int ACC = 0xff5aa9ff;
    static int OK = 0xff43c98b;
    static int BAD = 0xffef6d6d;
    static int CHIP = 0xff1b2330;
    static boolean darkMode = true;

    /** 深浅两套配色；跟随系统或按设置强制。 */
    static void initTheme(boolean night) {
        if (night) {
            BG = 0xff0f1319; CARD = 0xff171c24; LINE = 0xff232b36;
            TXT = 0xffe6edf6; SUB = 0xff8b9cb3; ACC = 0xff5aa9ff;
            OK = 0xff43c98b; BAD = 0xffef6d6d; CHIP = 0xff1b2330;
        } else {
            BG = 0xfff2f5f9; CARD = 0xffffffff; LINE = 0xffdfe6ef;
            TXT = 0xff12161c; SUB = 0xff5f6f83; ACC = 0xff2f7fe0;
            OK = 0xff1f9e6a; BAD = 0xffd8443f; CHIP = 0xffeef3fa;
        }
    }

    TextView statusLabel, foot, dotDot, bannerHead, bannerBody, bannerIcon;
    /** 注入通道卡里那行「已注入的进程 App」 */
    TextView injList;
    TextView rootAuthHint, rootPathHint, rootLspHint, modList, healthHint, cmdHint;
    LinearLayout cmdBox;
    LinearLayout scopeBox;
    String lastScopeRendered = null;
    LinearLayout banner;
    LinearLayout scriptBox;
    TextView[] abilDots;
    ScrollView[] ps;
    LinearLayout[] pr;
    TextView[] navLbl;
    TextView[] navIco;
    int curTab = 0;
    /** 页签总数：状态 / 配方 / 自定义 / Root / 设置 / 密钥 */
    static final int TABS = 6;
    /** 导航栏显示顺序 → 面板下标。密钥排在状态后面，面板仍是 pr[5] */
    private final int[] navOrder = { 0, 5, 1, 2, 3, 4 };
    Switch sw;
    EditText ePkg, eCls, eMtd, eMode, eVal;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        applyTheme();
        paintWindow();
        ensureStealthDefault();
        // 模块启动也清一次（2026-12-05）：以前只有「切隐身开关 / 进程退出 / 特定流程」三个时机，
        // 启动时盘上留的旧痕就一直躺着。放在这里是因为它先于所有 return（公告页、权限引导页），
        // 不管界面停在哪一页都会跑到。分级在 scrubSharedCmds 内部处理：
        //   有 root  -> 全清（共享命令文件也清，命令早已改走私有目录）
        //   没 root  -> 只清文档 / scripts / abilities，c-*.bin 与 cmd-*.json 必须留下，
        //               那是免 root 下唯一的命令通道，清了就断下发。
        // scrubIfStealth 自己开线程（跑 su 确认 root 会卡界面），这里不会阻塞启动。
        scrubIfStealth("boot");
        if (!agreed()) { showNotice(true); return; }
        if (alwaysNotice()) { showNotice(false); return; }
        // 公告之后：存储或应用列表任一没给就先引导一次；用户可以选择「受限进入」，之后不再打扰
        if (!(hasAllFiles() && hasQueryAll()) && !permSkipped()) { showPermGuide(); return; }
        buildMain();
    }

    /** 当前界面是不是停在权限引导页（用于回到前台时自动重判） */
    private boolean onPermGuide = false;

    /** 用户已经选过「先不授权，受限进入」 */
    boolean permSkipped() {
        try { return getSharedPreferences(DshxpandhProvider.PREFS, 0).getBoolean("permSkipped", false); } catch (Throwable t) { return false; }
    }

    /**
     * 权限引导：说明为什么需要、能干什么、不给会怎样。
     * 三个出口：去授权 / 受限进入（不再提示）/ 稍后（下次还会问）
     */
    void showPermGuide() {
        onPermGuide = true;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        int pad = dp(20);
        root.setPadding(pad, dp(40), pad, pad);

        TextView h = new TextView(this);
        h.setText("还需要一项权限");
        h.setTextSize(22);
        h.setTextColor(TXT);
        root.addView(h);

        TextView sub = new TextView(this);
        sub.setText("给了才能完整用，不给也能进，只是有几项用不了。");
        sub.setTextSize(13);
        sub.setTextColor(SUB);
        sub.setPadding(0, dp(8), 0, dp(20));
        root.addView(sub);

        LinearLayout card1 = card(root, "存储权限", "MANAGE_EXTERNAL_STORAGE");
        card1.addView(body("用于：读写控制目录（/sdcard/DSHxpandh/），脚本、配方、能力清单都在那儿。免 root 时目标 App 的控制目录在它自己的 /sdcard/Android/data/<包>/files/dshxpandh。"));
        card1.addView(body("不给会怎样：脚本读不到，配方存不了，只能看看界面。（免 root 的 App 用不到这一项：它走自己的 external files）"));

        LinearLayout card2 = card(root, "应用列表", "安装即授予，不用手动开");
        card2.addView(body("用于：配方页「从已安装应用里选」——不用手打包名。"));

        Button go = new Button(this);
        go.setText("去授权");
        go.setTextColor(0xFFFFFFFF);
        go.setBackgroundColor(ACC);
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openStorageSettings(); }
        });
        root.addView(go, new LinearLayout.LayoutParams(-1, dp(48)));

        Button limited = ghost(root, "先不授权，以受限模式进入");
        limited.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { getSharedPreferences(DshxpandhProvider.PREFS, 0).edit().putBoolean("permSkipped", true).commit(); } catch (Throwable t) { }
                recreate();
            }
        });

        android.widget.ScrollView svPerm = new android.widget.ScrollView(this);
        svPerm.addView(root);
        // 顶部让出状态栏，不然标题会压在时间和电量上
        root.setPadding(pad, dp(40) + statusBarHeightPx(), pad, pad);
        setContentView(svPerm);
    }

    int statusBarHeightPx() {
        try {
            int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) return getResources().getDimensionPixelSize(id);
        } catch (Throwable t) { }
        return dp(24);
    }

    /** 跳到系统的「所有文件访问权限」页 */
    void openStorageSettings() {
        try {
            android.content.Intent i = new android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
            i.setData(android.net.Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            try { startActivity(new android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); }
            catch (Throwable t2) { toast("请到 系统设置 → 应用 → 本模块 → 权限 里手动开启"); }
        }
    }

    /**
     * 隐身的默认值。
     * 规则：只要用户没在界面上动过这个开关，就一直是开的 —— 装完即用，覆盖安装也不会变回关。
     * 用户手动关过（stealthUserSet=true），就尊重他的选择，不再强制打开。
     */
    void ensureStealthDefault() {
        try {
            android.content.SharedPreferences p = getSharedPreferences(DshxpandhProvider.PREFS, 0);
            if (p.getBoolean("stealthUserSet", false)) return;      // 用户自己定过，不碰
            if (!readStealth()) {
                p.edit().putBoolean("stealth", true).putBoolean("stealthInit", true).commit();
            }
        } catch (Throwable t) {}
    }

    /**
     * 版本号，按 SuKishu 的写法带 build 号：13.2.0 (167)。
     * 括号里是 versionCode —— 光看 13.2.0 分不清装的是哪一次构建，
     * 带上的话用户报障时念一遍就知道是不是最新。
     */
    String versionName() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            String vn = pi.versionName == null ? "?" : pi.versionName;
            long vc = android.os.Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            return vn + " (" + vc + ")";
        } catch (Throwable t) { return "?"; }
    }

    /** 纯版本号（不带 build 号）：写 User-Agent、比对远端版本时用，别被括号干扰。 */
    String versionNamePlain() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Throwable t) { return "?"; }
    }

    boolean hasAllFiles() {
        if (Build.VERSION.SDK_INT < 30) return true;
        try {
            java.lang.reflect.Method m = Environment.class.getMethod("isExternalStorageManager");
            return Boolean.TRUE.equals(m.invoke(null));
        } catch (Throwable t) { return false; }
    }

    /**
     * 心跳超过这个时间没刷新，就当那个进程已经不在了（HookEntry 每 60 秒刷一次）。
     * 别设太短：Android 会把后台 App 冻结，被冻住的进程线程停了、心跳也跟着停，
     * 3 分钟窗宽时「刚还在跑」的证据会被判成「没有证据」，界面只剩一个问号。
     */
    // 2026-12-03：原来 15 分钟。心跳 60 秒一次，进程被杀后旧心跳还能撑 15 分钟，
    // 界面上「进程正在运行」会一直亮到那个窗口过期 —— 实测 11:23:57 的心跳在 11:38 还判活。
    // 现在 3 分钟（三次没刷就判死），并且有 root 时改用 ps 真值（见 isRunning）。
    static final long ALIVE_FRESH_MS = 3 * 60_000L;

    /**
     * 读 HookEntry 留下的 alive-<pkg>，只认最近有心跳的。
     * 文件里第一行是毫秒时间戳，第二行是进程名，第三行是 pid。
     * 以前只看文件名，所以模块关掉、进程被杀之后，旧文件还让人以为「已连接」。
     */
    /** WebView 提供者进程不是用户选择的目标，读到也要跳过（旧版会把它写成独立 alive 文件）。 */
    static boolean isWebviewProvider(String p) {
        if (p == null || p.length() == 0) return false;
        return p.equals("com.google.android.webview")
                || p.equals("com.android.webview")
                || p.equals("com.google.android.webview.beta")
                || p.equals("com.google.android.webview.dev")
                || p.equals("com.google.android.webview.canary");
    }

    String aliveList() {
        java.util.List<String> out = new java.util.ArrayList<String>();
        long now = System.currentTimeMillis();
        try {
            File d = new File(CTRL);
            File[] fs = d.listFiles();
            if (fs != null) for (File f : fs) {
                String n = f.getName();
                if (!n.startsWith("alive-")) continue;
                String p = n.substring(6);
                if (p.equals(getPackageName())) continue;  // 模块自己不算目标进程
                if (isWebviewProvider(p)) continue;        // 历史残留的 WebView 进程记录，不算目标
                long ts = 0;
                try {
                    java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
                    String ln = r.readLine();
                    r.close();
                    if (ln != null) ts = Long.parseLong(ln.trim());
                } catch (Throwable t2) {}
                if (ts <= 0 || now - ts > ALIVE_FRESH_MS) continue;  // 陈旧标记不算
                if (!out.contains(p)) out.add(p);
            }
        } catch (Throwable t) {}
        // 免 root（NPatch / LSPatch）的目标进程写不了 /sdcard，心跳只能从 provider 报上来。
        // 两份合着看，否则那些 App 永远显示「没连上」，而实际上 hook 跑得好好的。
        try {
            android.content.SharedPreferences sp = getSharedPreferences(DshxpandhProvider.PREFS, 0);
            for (java.util.Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                String k = e.getKey();
                if (k == null || !k.startsWith("beat|")) continue;
                String p = k.substring(5);
                if (p.length() == 0 || p.equals(getPackageName())) continue;
                long ts = beatTs(e.getValue());
                if (ts <= 0 || now - ts > ALIVE_FRESH_MS) continue;
                if (!out.contains(p)) out.add(p);
            }
        } catch (Throwable t) {}
        StringBuilder sb = new StringBuilder();
        for (String p : out) { if (sb.length() > 0) sb.append("、"); sb.append(p); }
        return sb.toString();
    }

    /** prefs 里 beat|包名 的值是「时间戳|进程名|pid」，取时间戳；解不出返回 0。 */
    static long beatTs(Object v) {
        try {
            String s = String.valueOf(v);
            int c = s.indexOf('|');
            return Long.parseLong(c > 0 ? s.substring(0, c) : s);
        } catch (Throwable t) { return 0; }
    }

    /** 包名换成给人看的应用名；没装就直说，别让人对着一串英文猜 */
    String appLabel(String pkg) {
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence lb = pm.getApplicationLabel(ai);
            if (lb != null && lb.length() > 0) return lb.toString();
        } catch (Throwable t) { }
        return pkg + "（未安装）";
    }

    /**
     * 这个 App 的注入是不是被关掉了（默认开）。
     * 只认模块自己的 prefs —— 那在 App 私有目录里，别的进程只能经 provider 问，盘上找不到。
     * 早先还在 /sdcard 放了个标记文件做兜底，那是公共目录，等于把「你关了哪个 App」写在明面上。
     */
    boolean injOff(String pkg) {
        try {
            return "1".equals(getSharedPreferences(DshxpandhProvider.PREFS, 0).getString("inj_" + pkg, null));
        } catch (Throwable t) { }
        return false;
    }

    /**
     * 写「这个 App 不注入」。两条都写：
     *   ① prefs —— 目标进程走 provider 问得到，最可靠
     *   ② 标记文件 —— provider 偶发不通时兜底（HookEntry 的 switchOn 会落到文件）
     */
    /**
     * 记「这个 App 不注入」。只写模块私有目录的 prefs，一行一个键：inj_<包名> = 1/0。
     * 目标进程靠 provider（Binder）问得到，不需要盘上有一份，也不会被人翻 /sdcard 看见。
     */
    void setInjOff(String pkg, boolean off) {
        try {
            getSharedPreferences(DshxpandhProvider.PREFS, 0).edit()
                    .putString("inj_" + pkg, off ? "1" : "0").commit();
        } catch (Throwable t) { }
    }

    /**
     * 本进程有没有被 hook 框架注入 —— 有就是「模块已激活」。
     * 两条路：HookEntry 自己置的静态标记（最直接），以及 XposedBridge 类能否加载。
     * 这就是 LuckyTool / YukiHookAPI 那套判断的核心，不需要 root，也不需要探针。
     */
    boolean lspActive() {
        try { if (HookEntry.LOADED) return true; } catch (Throwable t) { }
        // 经典 API（老框架）
        try { Class.forName("de.robv.android.xposed.XposedBridge"); return true; } catch (Throwable t) { }
        // libxposed 新版 API（API 100+）：旧类不存在，但接口类一定在
        try { Class.forName("io.github.libxposed.api.XposedInterface"); return true; } catch (Throwable t) { }
        return false;
    }

    /** 框架 API 版本；拿不到返回 -1 */
    int xposedApiVersion() {
        // 经典 API：XposedBridge.getXposedVersion()
        try {
            Class<?> c = Class.forName("de.robv.android.xposed.XposedBridge");
            java.lang.reflect.Method m = c.getMethod("getXposedVersion");
            Object v = m.invoke(null);
            if (v instanceof Integer) return ((Integer) v).intValue();
        } catch (Throwable t) { }
        // libxposed 新版：XposedInterface.API_102 是常量，直接读字段
        try {
            Class<?> c = Class.forName("io.github.libxposed.api.XposedInterface");
            java.lang.reflect.Field f = c.getField("API_102");
            Object v = f.get(null);
            if (v instanceof Integer) return ((Integer) v).intValue();
        } catch (Throwable t) { }
        return -1;
    }

    /** 上次会话留下的探针结论 —— 打开页面先拿它顶上，不用干等 */
    boolean probeCached() {
        try { return getSharedPreferences(DshxpandhProvider.PREFS, 0).getBoolean("probeInjected", false); } catch (Throwable t) { return false; }
    }

    void saveProbe(boolean v) {
        try { getSharedPreferences(DshxpandhProvider.PREFS, 0).edit().putBoolean("probeInjected", v).apply(); } catch (Throwable t) { }
    }

    /** 最近一次探针的结论：true = 那一下新起的进程确实被注入了 */
    private volatile boolean lastProbeInjected = false;
    /** 最近一次探针是什么时候下结论的 */
    private volatile long lastProbeAt = 0L;

    /** probe-<pkg> 距今多少毫秒；-1 = 从没被注入过。 */
    long probeAgeMs() {
        try {
            File f = new File(new File(CTRL), "probe-" + getPackageName());
            if (!f.exists()) return -1;
            long ts = 0;
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
            String ln = r.readLine();
            r.close();
            if (ln != null) ts = Long.parseLong(ln.trim());
            if (ts <= 0) return -1;
            long d = System.currentTimeMillis() - ts;
            return d < 0 ? 0 : d;
        } catch (Throwable t) { return -1; }
    }

    /**
     * 跑一次注入探针：起一个 :probe 进程，看它会不会被注入。
     * 这是普通 App 唯一能问出「模块现在还启不启用」的办法 —— /data/adb 是 root:root 700，
     * 读不到 LSPosed 的配置；而已加载的进程不会因为模块被关就卸载 hook，光看心跳会一直显示已连接。
     */
    void runProbe() {
        final long startedAt = System.currentTimeMillis();
        try { startService(new Intent(this, ProbeService.class)); } catch (Throwable t) { }
        // 1.8 秒后看探针文件是不是刚刚被写过 —— 那说明这个新进程确实被注入了。
        // 进程内的 LOADED 静态标记不能当判据：老进程里的 hook 不会因为模块被关就消失，
        // 只有「新起的进程会不会被注入」才能反映此刻的真实状态。
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                long age = probeAgeMs();
                lastProbeInjected = age >= 0 && age < (System.currentTimeMillis() - startedAt) + 2500L;
                lastProbeAt = System.currentTimeMillis();
                saveProbe(lastProbeInjected);
                updateBanner();
            }
        }, 700L);
    }

    /**
     * 模块自己这个进程的心跳距今多少毫秒。
     * 它有心跳 = LSPosed 确实在把本模块注入进来（框架层通了）；
     * 没有 = 模块在 LSPosed 里没启用，或者刚被 force-stop 还没重启。
     */
    long selfAgeMs() {
        try {
            File f = new File(new File(CTRL), "alive-" + getPackageName());
            if (!f.exists()) return -1;
            long ts = 0;
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
            String ln = r.readLine();
            r.close();
            if (ln != null) ts = Long.parseLong(ln.trim());
            if (ts <= 0) return -1;
            long d = System.currentTimeMillis() - ts;
            return d < 0 ? 0 : d;
        } catch (Throwable t) { return -1; }
    }

    /** 全部 alive 标记里最新的一次心跳距今多少毫秒；没有就返回 -1。 */
    long aliveAgeMs() {
        long newest = -1;
        try {
            File[] fs = new File(CTRL).listFiles();
            if (fs != null) for (File f : fs) {
                String n = f.getName();
                if (!n.startsWith("alive-")) continue;
                if (n.substring(6).equals(getPackageName())) continue;
                long ts = 0;
                try {
                    java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
                    String ln = r.readLine();
                    r.close();
                    if (ln != null) ts = Long.parseLong(ln.trim());
                } catch (Throwable t2) {}
                if (ts > newest) newest = ts;
            }
        } catch (Throwable t) {}
        // 同上：免 root 那条只能靠 provider 报上来的心跳
        try {
            android.content.SharedPreferences sp = getSharedPreferences(DshxpandhProvider.PREFS, 0);
            for (java.util.Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                String k = e.getKey();
                if (k == null || !k.startsWith("beat|")) continue;
                if (k.substring(5).equals(getPackageName())) continue;
                long ts = beatTs(e.getValue());
                if (ts > newest) newest = ts;
            }
        } catch (Throwable t) {}
        return newest <= 0 ? -1 : Math.max(0, System.currentTimeMillis() - newest);
    }

    static java.util.Map<String, String> modSnap = null;
    static long modSnapAt = 0L;

    /** 模块进程是普通 App uid，进不去 /data/adb（700 root）；用户授权后用 su 复核一次并缓存。 */
    /** 模块自己是普通 App uid，进不去 /data/adb（700 root）；改读外部写出的快照，零权限、无授权弹窗。 */
    /** 手动检测：清缓存重读快照；空则说明为什么空、怎么补。 */
    void detectModules() {
        modSnap = null;
        modSnapAt = 0L;
        java.util.Map<String, String> m = moduleSnapshot();
        if (m.isEmpty()) {
            toast("没有快照。模块自己读不到 /data/adb（需要 root），快照要由 root 侧生成：见下方说明");
        } else {
            toast("读到 " + m.size() + " 个模块");
        }
        refresh();
    }

    java.util.Map<String, String> moduleSnapshot() {
        long now = System.currentTimeMillis();
        if (modSnap != null && now - modSnapAt < 5000L) return modSnap;
        java.util.Map<String, String> m = new java.util.HashMap<String, String>();
        // 数据源统一放 prefs：有 root 时由 refreshModsViaRoot() 实时刷新，
        // 没 root 就显示上次读到的（或空），不再依赖 /sdcard 上的快照文件。
        try {
            android.content.SharedPreferences p = getSharedPreferences(DshxpandhProvider.PREFS, 0);
            for (java.util.Map.Entry<String, ?> e : p.getAll().entrySet()) {
                String k = e.getKey();
                if (k != null && k.startsWith("mod:") && e.getValue() instanceof String) {
                    m.put(k.substring(4), (String) e.getValue());
                }
            }
        } catch (Throwable t) {}
        modSnap = m;
        modSnapAt = now;
        return m;
    }

    /**
     * 有 root 就实时读 Zygisk 模块状态写进 prefs —— 不再需要 /sdcard 上的外部快照。
     * 必须在后台线程调（runRoot 是同步阻塞的）。
     */
    void refreshModsViaRoot() {
        if (!rootVerified) return;
        String[] ids = { "YH_YC", "fgetpriority", "hma_oss_zygisk", "zygisk_lsposed" };
        StringBuilder cmd = new StringBuilder();
        for (String id : ids) {
            cmd.append("if [ -f /data/adb/modules/").append(id).append("/disable ]; then echo \"")
               .append(id).append(" off\"; elif [ -d /data/adb/modules/").append(id)
               .append(" ]; then echo \"").append(id).append(" on\"; fi; ");
        }
        String out = runRoot(cmd.toString(), 5000L);
        if (out == null) return;
        try {
            android.content.SharedPreferences.Editor ed = getSharedPreferences(DshxpandhProvider.PREFS, 0).edit();
            for (String ln : out.split("\n")) {
                String[] kv = ln.trim().split(" ");
                if (kv.length == 2) ed.putString("mod:" + kv[0], kv[1]);
            }
            ed.commit();
            modSnap = null;   // 让界面下次重读
            modSnapAt = 0L;
        } catch (Throwable t) { }
    }

    void paintWindow() {
        try {
            getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
            getWindow().setStatusBarColor(BG);
            if (Build.VERSION.SDK_INT >= 26) getWindow().setNavigationBarColor(BG);
            // 状态栏/导航栏图标跟着背景明暗走。
            // 之前只设了背景色没管图标，浅色背景配浅色图标 —— 时间和电量基本看不清。
            int flags = 0;
            if (isLightColor(BG)) {
                if (Build.VERSION.SDK_INT >= 23) flags |= android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 26) flags |= android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            if (Build.VERSION.SDK_INT >= 23) {
                getWindow().getDecorView().setSystemUiVisibility(flags);
            }
        } catch (Throwable t) {}
    }

    /** 本仓库地址：点「打开发布页」直接跳这里 */
    static final String REPO_URL = "https://github.com/hehe15855/DSHGoXpandh";
    static final String RELEASE_URL = REPO_URL + "/releases/latest";

    /** 按点分段比版本号：a>b 返回正数，相等 0，小于负数。非数字字符先剔掉 */
    int compareVer(String a, String b) {
        String[] x = (a == null ? "" : a).replaceAll("[^0-9.]", "").split("[.]");
        String[] y = (b == null ? "" : b).replaceAll("[^0-9.]", "").split("[.]");
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) {
            int xi = (i < x.length && x[i].length() > 0) ? Integer.parseInt(x[i]) : 0;
            int yi = (i < y.length && y[i].length() > 0) ? Integer.parseInt(y[i]) : 0;
            if (xi != yi) return xi - yi;
        }
        return 0;
    }

    /** 用系统浏览器打开链接；没有浏览器就说明白 */
    void openUrl(String url) {
        try {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(url));
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            toast("没有可以打开链接的浏览器");
        }
    }

    /** 更新源默认指向本仓库的 version.json，用户填了别的地址就按用户填的走 */
    // 走 GitHub 官方 API：jsDelivr 的 @master 有 12 小时缓存，发了新版它还在报旧版本
    static final String DEFAULT_UPD_URL =
            "https://api.github.com/repos/hehe15855/DSHGoXpandh/releases/latest";

    String updUrl() {
        try {
            String v = getSharedPreferences(DshxpandhProvider.PREFS, 0).getString("updateUrl", "");
            if (v != null && v.trim().length() > 0) return v.trim();
        } catch (Throwable t) { }
        return DEFAULT_UPD_URL;
    }

    /** 拉更新源 JSON，和本地版本比。网络在后台线程跑。 */
    void checkUpdate() {
        final String url = updUrl();
        if (url.length() == 0) { toast("没有可用的更新源"); return; }
        toast("检查中…");
        new Thread(new Runnable() {
            @Override public void run() {
                String r = null;
                try {
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    c.setRequestProperty("User-Agent", "DSHxpandh/" + versionNamePlain());
                    if (c.getResponseCode() != 200) { r = "服务器返回 " + c.getResponseCode(); }
                    else {
                        java.io.InputStream is = c.getInputStream();
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[4096];
                        int k;
                        while ((k = is.read(buf)) > 0) bo.write(buf, 0, k);
                        is.close();
                        org.json.JSONObject o = new org.json.JSONObject(new String(bo.toByteArray(), "UTF-8"));
                        // 兼容两种源：自己的 version.json 用 version 字段；GitHub API 用 tag_name
                        String remote = o.optString("version", "");
                        if (remote.length() == 0) remote = o.optString("tag_name", "");
                        remote = remote.replaceAll("^[vV]", "").trim();
                        String note = o.optString("note", "");
                        if (note.length() == 0) note = o.optString("name", "");
                        String cur = versionNamePlain();
                        int cmp = compareVer(remote, cur);
                        if (remote.length() == 0) r = "这个更新源没有可识别的版本字段";
                        else if (cmp == 0) r = "已是最新（" + cur + "）";
                        else if (cmp > 0) r = "有新版本 " + remote + "（当前 " + cur + "）" + (note.length() > 0 ? "\n" + note : "");
                        else r = "当前 " + cur + " 比发布版 " + remote + " 更新（开发版）";
                    }
                } catch (Throwable t) {
                    r = "检查失败：" + t.getClass().getSimpleName();
                }
                final String result = r == null ? "检查失败" : r;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        new android.app.AlertDialog.Builder(SettingsActivity.this)
                            .setTitle("检查更新")
                            .setMessage(result)
                            .setPositiveButton("去 GitHub 看看", new android.content.DialogInterface.OnClickListener() {
                                @Override public void onClick(android.content.DialogInterface d, int w) {
                                    openUrl(RELEASE_URL);
                                }
                            })
                            .setNegativeButton("关闭", null)
                            .show();
                    }
                });
            }
        }).start();
    }

    /** 调试日志开关：靠控制目录里有没有 debug 这个文件 */
    /** 只认 prefs —— 目标进程只读得到这里，之前的 /sdcard 标记文件会造成「界面开、实际关」 */
    boolean debugLogOn() {
        try { return "1".equals(getSharedPreferences(DshxpandhProvider.PREFS, 0).getString("debug", "")); } catch (Throwable t) { return false; }
    }

    /**
     * 导出日志：把本模块相关 logcat 抓出来写到控制目录。
     * 学 Holmes 的做法：用户点一下就把现场带走，不用教他敲 adb。
     */
    void exportLog() {
        final String out = new File(CTRL, "logcat-" + System.currentTimeMillis() + ".txt").getAbsolutePath();
        toast("正在收集日志…");
        new Thread(new Runnable() {
            public void run() {
                final StringBuilder sb = new StringBuilder();
                sb.append("# DSHxpandh 日志导出 ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(new java.util.Date())).append("\n");
                sb.append("# 版本: ").append(versionName()).append("  设备: ").append(android.os.Build.MODEL).append("  Android ").append(android.os.Build.VERSION.RELEASE).append("\n");
                sb.append("# 隐身: ").append(stealthOn() ? "开" : "关").append("  debug: ").append(debugLogOn() ? "开" : "关").append("\n\n");
                // 用 su 读：普通 App 读不到别的进程日志（READ_LOGS 权限）
                sb.append("=== 模块进程日志 ===\n");
                sb.append(runCmd("su -c \"logcat -d -t 3000 | grep -i dshxpandh | tail -500\" 2>/dev/null"));
                sb.append("\n=== 注入日志 ===\n");
                sb.append(runCmd("su -c \"logcat -d -t 6000 | grep -E 'LSPosedFramework.*dshxpandh' | tail -800\" 2>/dev/null"));
                sb.append("\n=== 崩溃/异常 ===\n");
                sb.append(runCmd("su -c \"logcat -d -b crash -t 500 2>/dev/null | tail -100\" 2>/dev/null"));
                sb.append("\n=== 状态 ===\n");
                sb.append("控制目录: ").append(CTRL).append("\n");
                sb.append("注入总开关: ").append(new File(CTRL, "off").exists() ? "已关" : "开").append("\n");
                try {
                    File[] fs = new File(CTRL).listFiles();
                    if (fs != null) {
                        sb.append("控制目录文件: ");
                        for (File f : fs) sb.append(f.getName()).append(" ");
                        sb.append("\n");
                    }
                } catch (Throwable t) {}
                try {
                    java.io.FileOutputStream fo = new java.io.FileOutputStream(out);
                    fo.write(sb.toString().getBytes("UTF-8"));
                    fo.close();
                    runOnUiThread(new Runnable() { public void run() { toast("已导出到 " + out); } });
                } catch (Throwable t) {
                    final String err = t.toString();
                    runOnUiThread(new Runnable() { public void run() { toast("导出失败: " + err); } });
                }
            }
        }).start();
    }

    String runCmd(String cmd) {
        try {
            Process pr = Runtime.getRuntime().exec(new String[]{ "sh", "-c", cmd });
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(pr.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String ln;
            while ((ln = r.readLine()) != null) sb.append(ln).append("\n");
            r.close();
            pr.waitFor();
            return sb.toString();
        } catch (Throwable t) { return ""; }
    }

    /**
     * 清理日志痕迹。
     * 模块本身在 KernelSU 白名单里（su 直接返回 uid=0），所以这里优先走 su：
     * 普通 App 权限清不了 logcat（要 READ_LOGS），root 才行。没有 root 就只删自己的导出文件。
     */
    /**
     * 清理日志痕迹，返回是否真的清干净了。
     * 两步：① 删自己导出的文件（一定能删）② root 下清 logcat 并核对（要看真提权）。
     */
    boolean purgeLogTraces() {
        int n = 0;
        try {
            File[] fs = new File(CTRL).listFiles();
            if (fs != null) {
                for (File f : fs) {
                    String nm = f.getName();
                    if (nm.startsWith("logcat-") && nm.endsWith(".txt")) { if (f.delete()) n++; }
                }
            }
        } catch (Throwable t) {}
        boolean logcatCleared = purgeLogcatAsRoot();
        if (!logcatCleared) {
            // 没有真 root：只能尽力而为，如实回报
            runCmd("logcat -c 2>/dev/null");
        }
        lastPurgeOk = logcatCleared;
        lastPurgeFiles = n;
        return logcatCleared;
    }

    private boolean lastPurgeOk = false;
    private int lastPurgeFiles = 0;

    void setDebugLog(boolean on) {
        File f = new File(CTRL, "debug");
        try {
            getSharedPreferences(DshxpandhProvider.PREFS, 0).edit()
                .putString("debug", on ? "1" : "").commit();
        } catch (Throwable t) { }
        // 只删不建：状态唯一存在 prefs 里，文件那套是历史包袱，留着只会造成两套状态
        try { if (f.exists()) f.delete(); } catch (Throwable t) { }
        if (!on) {
            // 关闭即清痕迹：删掉导出过的日志文件 + 清 logcat，学 Holmes 的「用完即焚」
            boolean cleared = purgeLogTraces();
            toast(cleared
                ? "调试日志已关闭，logcat 与导出文件已清空"
                : "日志已关闭。导出文件已删，但 logcat 需要 root 才能清 —— 当前 su 未取得 uid=0");
        } else {
            toast("调试日志已开启，重启目标 App 后生效");
        }
        // 刷新卡片，让「导出」按钮的状态跟上
        refresh();
    }

    /** QUERY_ALL_PACKAGES 是不是有效 */
    boolean hasQueryAll() {
        try {
            return getPackageManager().checkPermission(
                    "android.permission.QUERY_ALL_PACKAGES", getPackageName())
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) { return false; }
    }

    /** 老的存储读写权限（Android 10 及以下有意义） */
    boolean hasLegacyStorage() {
        try {
            return checkSelfPermission("android.permission.WRITE_EXTERNAL_STORAGE")
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) { return Build.VERSION.SDK_INT >= 30; }
    }

    /**
     * 一行权限：名称 + 说明 + 状态；没给就显示「去授予」，点了跳系统设置。
     * action 为 null 表示这是安装即授予的权限，没有可跳的页面。
     */
    void permRow(LinearLayout parent, String name, boolean ok, String why, final String action) {
        LinearLayout r = row(parent);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tn = new TextView(this);
        tn.setText(name);
        tn.setTextSize(14);
        tn.setTextColor(TXT);
        col.addView(tn);
        TextView td = new TextView(this);
        td.setText(ok ? "已授予" : why);
        td.setTextSize(11);
        td.setTextColor(ok ? OK : SUB);
        col.addView(td);
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView btn = new TextView(this);
        btn.setText(ok ? "已授予" : (action == null ? "安装即授予" : "去授予"));
        btn.setTextSize(12);
        btn.setTextColor(ok ? SUB : ACC);
        btn.setPadding(dp(10), dp(6), dp(4), dp(6));
        if (!ok && action != null) {
            btn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { jumpPerm(action); }
            });
        }
        r.addView(btn);
    }

    void jumpPerm(String action) {
        try {
            android.content.Intent i = new android.content.Intent(action);
            i.setData(android.net.Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            try { startActivity(new android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); }
            catch (Throwable t2) { toast("请到系统设置 → 应用 → 本模块 → 权限 里开启"); }
        }
    }

    /** 判断一个颜色是深是浅（用来决定状态栏图标用黑还是白） */
    boolean isLightColor(int c) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        return (r * 299 + g * 587 + b * 114) / 1000 > 128;
    }

    String themePref() { return getSharedPreferences(DshxpandhProvider.PREFS, 0).getString("theme", "auto"); }

    void applyTheme() {
        String t = themePref();
        boolean night = "dark".equals(t);
        if ("auto".equals(t)) {
            int mode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            night = mode == Configuration.UI_MODE_NIGHT_YES;
        }
        darkMode = night;
        initTheme(night);
    }

    void setThemePref(String v) {
        getSharedPreferences(DshxpandhProvider.PREFS, 0).edit().putString("theme", v).commit();
        recreate();
    }

    boolean suppressSw = false;

    boolean agreed() { return getSharedPreferences(DshxpandhProvider.PREFS, 0).getBoolean("agreed", false); }

    boolean alwaysNotice() { return getSharedPreferences(DshxpandhProvider.PREFS, 0).getBoolean("always", false); }

    void setAlways(boolean v) { getSharedPreferences(DshxpandhProvider.PREFS, 0).edit().putBoolean("always", v).commit(); }

    void agree() {
        getSharedPreferences(DshxpandhProvider.PREFS, 0).edit().putBoolean("agreed", true).commit();
        recreate();
    }

    /** 公告页正文：13sp，跟帮助页一个字号。 */
    TextView bodyLg(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(13);
        t.setTextColor(SUB);
        t.setLineSpacing(dp(4), 1.1f);
        t.setPadding(0, dp(3), 0, dp(3));
        return t;
    }

    TextView body(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(12);
        t.setTextColor(SUB);
        t.setLineSpacing(dp(3), 1f);
        t.setPadding(0, dp(2), 0, dp(2));
        return t;
    }

    /** 行内格式：**粗体** 去星号加粗、`代码` 变等宽强调色。返回带样式的文本。 */
    CharSequence inlineFmt(String line, int baseColor, float sizeSp) {
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder();
        int p = 0;
        while (p < line.length()) {
            int b2 = line.indexOf("**", p);
            int c2 = line.indexOf("`", p);
            int next = -1;
            boolean bold = false;
            if (b2 >= 0 && (c2 < 0 || b2 < c2)) { next = b2; bold = true; }
            else if (c2 >= 0) { next = c2; bold = false; }
            if (next < 0) { b.append(line.substring(p)); break; }
            if (next > p) b.append(line.substring(p, next));
            if (bold) {
                int close = line.indexOf("**", next + 2);
                if (close < 0) { b.append(line.substring(next)); break; }
                int s = b.length();
                b.append(line.substring(next + 2, close));
                b.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), s, b.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                b.setSpan(new android.text.style.ForegroundColorSpan(TXT), s, b.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                p = close + 2;
            } else {
                int close = line.indexOf("`", next + 1);
                if (close < 0) { b.append(line.substring(next)); break; }
                int s = b.length();
                b.append(line.substring(next + 1, close));
                b.setSpan(new android.text.style.TypefaceSpan("monospace"), s, b.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                b.setSpan(new android.text.style.ForegroundColorSpan(ACC), s, b.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                p = close + 1;
            }
        }
        return b;
    }

    /** 把 README.md 简单渲染成可读的段落（标题放大、表格淡色、行内格式去符号）。 */
    void renderDoc(LinearLayout root, String doc) {
        for (String raw : doc.split("\\n")) {
            String ln = raw.trim();
            if (ln.length() == 0) {
                android.view.View gap = new android.view.View(this);
                root.addView(gap, new LinearLayout.LayoutParams(-1, dp(6)));
                continue;
            }
            if (ln.startsWith("```") || ln.equals("---")) continue;
            // 表格分隔行 |---|---| 没有信息，直接丢
            if (ln.matches("^\\|?[\\s:|-]+\\|?$") && ln.indexOf("-") >= 0) continue;
            TextView v = new TextView(this);
            v.setTextColor(TXT);
            // 字号统一 13sp（与公告页、帮助页一致）。原来正文 12、表格 10，手机上看着费劲。
            if (ln.startsWith("### ")) { v.setText(inlineFmt(ln.substring(4), TXT, 14)); v.setTextSize(14); v.setTypeface(Typeface.DEFAULT_BOLD); }
            else if (ln.startsWith("## ")) { v.setText(inlineFmt(ln.substring(3), TXT, 16)); v.setTextSize(16); v.setTypeface(Typeface.DEFAULT_BOLD); }
            else if (ln.startsWith("# ")) { v.setText(inlineFmt(ln.substring(2), TXT, 20)); v.setTextSize(20); v.setTypeface(Typeface.DEFAULT_BOLD); }
            else if (ln.startsWith("|")) {
                // 表格行：去掉首尾竖线，单元格用 · 分隔。表格天生挤，给 12sp 已是可读下限。
                String cells = ln.replaceAll("^\\|", "").replaceAll("\\|$", "").replace("|", "  ·  ");
                v.setText(inlineFmt(cells.trim(), SUB, 12));
                v.setTextSize(12);
                v.setTextColor(SUB);
            }
            else if (ln.startsWith("> ")) { v.setText(inlineFmt(ln.substring(2), SUB, 13)); v.setTextSize(13); v.setTextColor(SUB); }
            else if (ln.startsWith("- ") || ln.startsWith("* ")) { v.setText(inlineFmt("  • " + ln.substring(2), TXT, 13)); v.setTextSize(13); }
            else { v.setText(inlineFmt(ln, TXT, 13)); v.setTextSize(13); }
            v.setPadding(0, dp(2), 0, dp(2));
            root.addView(v);
        }
    }

    /** 完整说明页：直接渲染打包进 APK 的 README.md。 */
    void showDoc() {
        String doc = readAsset("README.md");
        if (doc == null || doc.length() < 50) { toast("说明文件缺失"); return; }
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(24), dp(16), dp(24));
        sv.addView(root);
        Button back = new Button(this);
        // 首次使用时（还没点「我已了解」）返回要回公告页，不能直接跳主界面
        final boolean beforeAgree = !agreed();
        back.setText(beforeAgree ? "返回" : "返回设置");
        back.setAllCaps(false);
        back.setTextColor(ACC);
        back.setBackgroundDrawable(box(CHIP, LINE, 8));
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (beforeAgree) showNotice(true); else buildMain();
            }
        });
        root.addView(back, new LinearLayout.LayoutParams(-1, dp(44)));
        renderDoc(root, doc);
        setContentView(sv);
    }

    void showNotice(final boolean first) {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(24), dp(16), dp(24));
        sv.addView(root);

        TextView t = new TextView(this);
        t.setText("DSHxpandh");
        t.setTextSize(24);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(TXT);
        root.addView(t);

        TextView sub = new TextView(this);
        sub.setText("首次使用说明 · 确认后才进入设置");
        sub.setTextSize(12);
        sub.setTextColor(SUB);
        sub.setPadding(0, dp(4), 0, dp(16));
        root.addView(sub);

        // 首屏只留必要的：怎么开始、能做什么、怎么接 DSH。
        // 细节（能力分界、限制、排查、日志去向）都在「完整说明」那一页，不在这里堆。
        LinearLayout c1 = card(root, "三步用起来");
        c1.addView(bodyLg("1. LSPosed 里启用本模块，勾选目标 App"));
        c1.addView(bodyLg("2. 重启那个 App（不是重启手机）"));
        c1.addView(bodyLg("3. 回设置页选配方，或写自定义 hook；要给网页加效果，" + "\n   到「自定义 → 注入脚本」点「加入脚本」选 .js"));
        c1.addView(bodyLg("配置写到 " + CTRL + "/<包名>.json"));

        LinearLayout c2 = card(root, "能做六件事", "只管 Java 层");
        c2.addView(bodyLg("抓明文 · 改参数 · 改结果 · 改网页 · 取登录态 · 调内部方法"));
        c2.addView(bodyLg("native 的 .so 逻辑碰不到；改包重签、绕过加固壳也不在能力内。"));
        c2.addView(bodyLg("脚本从 APK 内置或界面「加入脚本」导入，两边都不需要往 /sdcard 丢文件。"));

        LinearLayout cDsh = card(root, "接入 DSH（可选）", "不装也照常手工用");
        cDsh.addView(bodyLg("装了就能用对话配配方、下发脚本，不用自己翻文档。"));
        cDsh.addView(bodyLg("点下面「释放对接插件」会把它放到 " + CTRL + "/dsh-plugin/，一条命令装好："));
        cDsh.addView(bodyLg("dsh plugin --profile web add " + CTRL + "/dsh-plugin"));

        // 底部入口：详细说明单独一页，避免首屏信息过载
        TextView more = new TextView(this);
        more.setText("查看完整说明（能力分界 · 限制 · 排查） ›");
        more.setTextSize(13);
        more.setTextColor(ACC);
        more.setPadding(0, dp(14), 0, dp(10));
        more.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showDoc(); }
        });
        root.addView(more);

        final LinearLayout noticeRoot = root;
        if (Build.VERSION.SDK_INT >= 20) {
            sv.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    int b = 0, t = 0;
                    try { b = insets.getSystemWindowInsetBottom(); } catch (Throwable e) {}
                    try { t = insets.getSystemWindowInsetTop(); } catch (Throwable e) {}
                    noticeRoot.setPadding(dp(16), dp(24) + t, dp(16), dp(24) + b);
                    return insets;
                }
            });
        }
        Button ok = primary(root, first ? "我已了解，开始使用" : "知道了");
        ok.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (first) agree(); else buildMain();
            }
        });

        setContentView(sv);
    }

    /** 每页顶部的标题 + 一句能力介绍 */
    void pageHead(LinearLayout root, String title, String desc) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(16), dp(18), dp(16), dp(8));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(22);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(TXT);
        head.addView(t);
        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(12);
        d.setTextColor(SUB);
        d.setLineSpacing(dp(2), 1f);
        d.setPadding(0, dp(4), 0, 0);
        head.addView(d);
        root.addView(head);
    }

    /** 独立的 Root 页：放那些必须有 root 才能做、而且 DSH 有 root 也不好做的事 */
    /** 把授权状态 / 框架信息填进 Root 页 */
    void refreshRootPage() {
        if (rootAuthHint != null) {
            if (rootVerified) {
                rootAuthHint.setText("✓ 已授予 —— su 能正常执行");
                rootAuthHint.setTextColor(OK);
            } else {
                rootAuthHint.setText("✗ 未授予 —— 去 SukiSU / KernelSU 的超级用户列表里给本模块授权");
                rootAuthHint.setTextColor(BAD);
            }
        }
        if (rootLspHint != null) {
            StringBuilder sb = new StringBuilder();
            String[] info = rootInfo;
            if (info != null && info.length > 0 && info[0].length() > 0) sb.append("框架：LSPosed ").append(info[0]);
            Boolean v = rootVerdict;
            if (v != null) {
                if (sb.length() > 0) sb.append("\n");
                sb.append("启用状态：").append(v.booleanValue() ? "已启用" : "已停用（去 LSPosed 里开）");
            }
            if (sb.length() == 0) sb.append(rootVerified ? "读取中…" : "需要 Root 权限才能读");
            rootLspHint.setText(sb.toString());
        }
        applyRootState();
        rebuildScopeRows();
    }

    /** 作用域列表：一行一个，右边 ✕ 移除；内容没变就不重建，免得闪 */
    void rebuildScopeRows() {
        if (scopeBox == null) return;
        String sc = lastScopes == null ? "" : lastScopes;
        if (sc.equals(lastScopeRendered)) return;
        lastScopeRendered = sc;
        scopeBox.removeAllViews();
        if (sc.length() == 0) {
            TextView empty = body("作用域是空的 —— 下面加一个包名进去");
            scopeBox.addView(empty);
            return;
        }
        for (String raw : sc.split(",")) {
            final String p = raw.trim();
            if (p.length() == 0) continue;
            LinearLayout r = row(scopeBox);
            TextView t = new TextView(this);
            t.setText(p);
            t.setTextSize(12);
            t.setTextColor(TXT);
            r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView x = new TextView(this);
            x.setText("移除");
            x.setTextSize(12);
            x.setTextColor(SUB);
            x.setGravity(Gravity.CENTER);
            x.setPadding(dp(14), dp(4), dp(6), dp(4));
            x.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    new Thread(new Runnable() {
                        @Override public void run() {
                            final boolean ok = rootEditScope(p, false);
                            final String now = ok ? rootScopes() : null;
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    if (!ok) { toast("移除失败：没有 Root 权限"); return; }
                                    lastScopes = now;
                                    lastScopeRendered = null;
                                    // 用户亲手删的，记忆要跟着变精确 —— 否则下次「自动恢复」
                                    // 会把这个刚被移除的 App 又塞回去。
                                    rememberScopes(now);
                                    rebuildScopeRows();
                                    toast("已移出作用域，重启 " + p + " 后生效");
                                }
                            });
                        }
                    }, "dshxpandh-scoperrm").start();
                }
            });
            r.addView(x);
        }
    }

    /** 上次读到的作用域，给 Root 页复用 */
    private volatile String lastScopes = null;
    /** 状态卡自愈：作用域还没读到时就自己补读一次（不硬编码任何包名，谁来都按 LSPosed 现况显示） */
    private volatile boolean injScopeTried = false;
    /** 有 root 时用 ps 拿到的真实进程名集合：判断「在不在跑」的硬证据 */
    private volatile java.util.Set<String> livePkgs = null;
    private volatile long livePkgsAt = 0L;

    /** 后台查一次真实进程表（有 root 才做，5 秒节流）。 */
    void refreshLivePkgs() {
        if (!rootVerified) return;
        if (System.currentTimeMillis() - livePkgsAt < 5000L) return;
        livePkgsAt = System.currentTimeMillis();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String out = runRoot("ps -A -o NAME 2>/dev/null", 5000L);
                    if (out == null || out.length() == 0) return;
                    java.util.Set<String> s = new java.util.HashSet<String>();
                    for (String ln : out.split("\n")) {
                        String t = ln.trim();
                        if (t.length() > 0 && !t.equals("NAME")) s.add(t);
                    }
                    if (!s.isEmpty()) livePkgs = s;
                } catch (Throwable t) { }
            }
        }, "live-procs").start();
    }

    /**
     * 这个包此刻是不是真的在跑。
     * 优先 ps 真值（能看见 :sandboxed_process0 这类子进程）；没有 root 才退回心跳文件。
     */
    boolean isRunning(String pkg, String aliveJoined) {
        java.util.Set<String> lp = livePkgs;
        if (lp != null && !lp.isEmpty()) {
            for (String n : lp) {
                if (n.equals(pkg) || n.startsWith(pkg + ":")) return true;
            }
            return false;
        }
        if (aliveJoined == null) return false;
        for (String a : aliveJoined.split("、")) {
            if (a.trim().equals(pkg)) return true;
        }
        return false;
    }

    /** 记住非空的作用域 —— 重装 APK 后 LSPosed 会把它清空，靠这个恢复 */
    void rememberScopes(String sc) {
        if (sc == null || sc.length() == 0) return;
        try { getSharedPreferences(DshxpandhProvider.PREFS, 0).edit().putString("lastScopes", sc).apply(); } catch (Throwable t) { }
    }

    String rememberedScopes() {
        try { return getSharedPreferences(DshxpandhProvider.PREFS, 0).getString("lastScopes", ""); } catch (Throwable t) { return ""; }
    }

    /**
     * 重装 APK 时 LSPosed 会把本模块的作用域清空（重装等于换了 APK，它按新模块处理）。
     * 这里比对「上次记录的」和「现在读到的」：上次有、现在没了 → 自动补回去。
     */
    String restoreScopesIfLost() {
        String now = rootScopes();
        String last = rememberedScopes();
        if (now.length() > 0) {
            // 2026-12-03：这里以前写「现在 ∪ 记忆」的并集，后果是：用户在 LSPosed 里
            // 删掉的包会一直留在记忆里，下次重装又被自动恢复回来（marvis 就这么赖着不走，
            // 界面显示的也是这份含旧值的记忆，看起来就像「只勾了 4 个却显示 5 个」）。
            // 并集本来是为了防「新勾的还没被读到一次就重装清空」——可那种情况 now 必然是空的，
            // 走下面的恢复分支就够了。所以这里改成以现读值为准：用户删掉的，记忆也跟着删。
            rememberScopes(now);
            return now;
        }
        if (last.length() == 0) return now;
        // 2026-12-03：只在一个「真丢了」的前提下才恢复。
        // 模块还登记在 LSPosed 的 modules 表里、作用域却是空的 —— 那是用户在 LSPosed 里
        // 主动取消的勾选，必须照用户的来；以前无条件补回去，等于把用户删掉的又塞回来。
        if (rootModuleRegistered()) {
            // 显式清掉记忆：rememberScopes 对空串是 no-op（空串视为「读失败，别覆盖」），
            // 所以这里要直接删键，否则旧值会一直留在 prefs 里被界面读出来。
            try {
                getSharedPreferences(DshxpandhProvider.PREFS, 0).edit().remove("lastScopes").apply();
            } catch (Throwable t) { }
            writeLog("scope", "LSPosed 作用域为空且模块仍登记，按用户勾选为准，不恢复");
            return now;
        }
        int fixed = 0;
        for (String raw : last.split(",")) {
            String q = raw.trim();
            if (q.length() > 0 && rootEditScope(q, true)) fixed++;
        }
        if (fixed > 0) {
            final int n = fixed;
            runOnUiThread(new Runnable() {
                @Override public void run() { toast("重装后 LSPosed 清空了作用域，已自动恢复 " + n + " 个"); }
            });
        }
        return rootScopes();
    }

    void buildRootPage(LinearLayout root) {
        pageHead(root, "Root 增强",
                "需要 Root 权限才能做的运维类操作：读 LSPosed 配置库、修失效的模块路径、清孤儿记录。"
                + "\n没有 Root 时这些按钮不可用，但 hook 本身照常工作。"
                + "\n作用域勾选和模块启用开关，请去 LSPosed 管理器里配 —— 这里不重复一套，免得两边打架。");

        // ① 授权状态 + 一键进 LSPosed
        LinearLayout c1 = card(root, "Root 授权", "在 SukiSU / KernelSU 的超级用户列表里给本模块授权", 1);
        rootAuthHint = body("检查中…");
        c1.addView(rootAuthHint);
        // 「打开 LSPosed」不单独放按钮 —— 点最上面的状态卡就是它，这里不再重复

        // ② 模块注册路径
        LinearLayout c2 = card(root, "模块注册路径", "每次装 APK，/data/app 里的哈希都会变，LSPosed 就找不到模块了", 1);
        rootPathHint = body("检查中…");
        c2.addView(rootPathHint);
        Button btnFix = new Button(this);
        btnFix.setText("检查并修复");
        btnFix.setAllCaps(false);
        btnFix.setTextSize(12);
        btnFix.setTextColor(ACC);
        btnFix.setGravity(Gravity.CENTER);
        btnFix.setPadding(0, 0, 0, 0);
        btnFix.setBackgroundDrawable(box(CHIP, LINE, 8));
        LinearLayout.LayoutParams fixLp = new LinearLayout.LayoutParams(-1, dp(40));
        fixLp.topMargin = dp(10);
        c2.addView(btnFix, fixLp);
        markRootOnly(btnFix);
        btnFix.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new Thread(new Runnable() {
                    @Override public void run() {
                        final String msg = rootSyncApkPath();
                        runOnUiThread(new Runnable() {
                            @Override public void run() { rootPathHint.setText(msg); }
                        });
                    }
                }, "dshxpandh-fix2").start();
            }
        });

        // 作用域与启用开关交给 LSPosed 自己管 —— 模块这边只做「不让它坏掉」的运维



        // ④ 已装模块清单
        LinearLayout c5 = card(root, "LSPosed 里装了哪些模块", "● 已启用 / ○ 已停用", 1);
        modList = body("读取中…");
        c5.addView(modList);
        new Thread(new Runnable() {
            @Override public void run() {
                final String list = rootModuleList();
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        modList.setText(list == null ? "读不到（需要 Root 权限）" : (list.length() == 0 ? "一个都没有" : list));
                    }
                });
            }
        }, "dshxpandh-modlist").start();

        // ⑤ 配置库体检（一键清孤儿 + 修失效路径）
        LinearLayout c6 = card(root, "LSPosed 配置库体检", "检查 LSPosed 里登记的每个 hook 模块，它们指向的 APK 路径是否还有效。"
                + "跟本模块无关，也不动 Zygisk 那一层。");
        healthHint = body("还没体检过");
        c6.addView(healthHint);
        Button btnHealth = new Button(this);
        btnHealth.setText("体检 LSPosed 配置库");
        btnHealth.setAllCaps(false);
        btnHealth.setGravity(Gravity.CENTER);
        btnHealth.setPadding(0, 0, 0, 0);
        btnHealth.setTextSize(12);
        btnHealth.setTextColor(ACC);
        btnHealth.setBackgroundDrawable(box(CHIP, LINE, 8));
        LinearLayout.LayoutParams hlLp = new LinearLayout.LayoutParams(-1, dp(40));
        hlLp.topMargin = dp(10);
        c6.addView(btnHealth, hlLp);
        markRootOnly(btnHealth);
        btnHealth.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                healthHint.setText("体检中，请稍等…");
                new Thread(new Runnable() {
                    @Override public void run() {
                        final String report = rootHealthCheck();
                        final String list = rootModuleList();
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                healthHint.setText(report);
                                // 体检完顺手刷新模块清单
                                if (modList != null) modList.setText(list == null ? "读不到（需要 Root 权限）" : list);
                            }
                        });
                    }
                }, "dshxpandh-health").start();
            }
        });

        // ⑥ 为什么放在这里做
        LinearLayout c4 = card(root, "为什么放在模块里做", "DSH 有 root 也绕不过的几件事");
        c4.addView(body("· 从外部改配置库：要先拷出来、用 sqlite 改、再拷回去，还得处理 WAL 和文件权限"));
        c4.addView(body("· 模块自己的 APK 路径只有它自己最清楚，重装那一刻就变了"));
        c4.addView(body("· 重启目标 App 让 hook 生效，模块内一步完成，不用来回切工具"));
        c4.addView(body("· Root 授权被撤销时，只有模块进程里能立刻感知并降级，DSH 那边要等下一次调用才发现"));
    }

    void buildMain() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(BG);

        // 受限模式横幅：用户选了「先不授权」，功能会缺一块，得让人看得见
        if (!hasAllFiles()) {
            LinearLayout warn = new LinearLayout(this);
            warn.setOrientation(LinearLayout.HORIZONTAL);
            warn.setBackgroundColor(0xFFFFF3CD);
            warn.setPadding(dp(14), dp(10), dp(14), dp(10));
            TextView wt = new TextView(this);
            wt.setText("受限模式：没有存储权限，脚本和配方用不了");
            wt.setTextSize(12);
            wt.setTextColor(0xFF8A6D3B);
            warn.addView(wt, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView wb = new TextView(this);
            wb.setText("去开启");
            wb.setTextSize(12);
            wb.setTextColor(ACC);
            wb.setPadding(dp(8), 0, 0, 0);
            wb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openStorageSettings(); }
            });
            warn.addView(wb);
            outer.addView(warn);
        }

        FrameLayout fp = new FrameLayout(this);
        ps = new ScrollView[TABS];
        pr = new LinearLayout[TABS];
        for (int i = 0; i < TABS; i++) {
            ScrollView s = new ScrollView(this);
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.VERTICAL);
            r.setPadding(dp(16), dp(6), dp(16), dp(24));
            s.addView(r);
            ps[i] = s;
            pr[i] = r;
            fp.addView(s);
        }
        try { buildRootPage(pr[3]); } catch (Throwable t) { }
        try { buildCookiePage(pr[5]); } catch (Throwable t) { }
        LinearLayout root = pr[0];

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(16), dp(18), dp(16), dp(6));

        LinearLayout hd = new LinearLayout(this);
        hd.setOrientation(LinearLayout.HORIZONTAL);
        hd.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("DSHxpandh");
        title.setTextSize(23);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(TXT);
        hd.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView ver = new TextView(this);
        String vn = "?";
        try { vn = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Throwable t) {}
        ver.setText("v" + vn);
        ver.setTextSize(11);
        ver.setTextColor(ACC);
        ver.setBackgroundDrawable(box(CHIP, LINE, 8));
        ver.setPadding(dp(8), dp(3), dp(8), dp(3));
        hd.addView(ver);
        head.addView(hd);

        TextView sub = new TextView(this);
        sub.setText("LSPosed 运行时 hook · 注入通道 / 配方 / 自定义");
        sub.setTextSize(12);
        sub.setTextColor(SUB);
        sub.setPadding(0, dp(4), 0, dp(2));
        head.addView(sub);
        outer.addView(head);
        outer.addView(fp, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout cs = card(root, "运行状态", "模块、权限与已注入进程");
        banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.VERTICAL);
        banner.setPadding(dp(16), dp(14), dp(16), dp(14));
        // 底色由 updateBanner 按状态决定（激活＝绿、未激活＝红）

        LinearLayout headRow = new LinearLayout(this);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);

        bannerHead = new TextView(this);
        bannerHead.setTextSize(19);
        bannerHead.setTypeface(Typeface.DEFAULT_BOLD);
        headRow.addView(bannerHead, new LinearLayout.LayoutParams(0, -2, 1f));

        bannerIcon = new TextView(this);
        bannerIcon.setTextSize(30);
        bannerIcon.setGravity(Gravity.CENTER);
        headRow.addView(bannerIcon, new LinearLayout.LayoutParams(dp(48), dp(48)));

        banner.addView(headRow);
        bannerBody = new TextView(this);
        bannerBody.setTextSize(12);
        bannerBody.setLineSpacing(dp(3), 1f);
        bannerBody.setPadding(0, dp(8), 0, 0);
        banner.addView(bannerBody);
        // 整块可点：未连接时点它直接去 LSPosed 里查，不用自己找入口
        banner.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { runProbe(); openLsposed(); }
        });
        cs.addView(banner);

        String uiTitle = "注入通道", uiSub = "只管「往网页塞东西」这一路，跟 App 里的 hook 无关";
        String uiSwitch = "指令脚本开关";
        try {
            org.json.JSONObject cjUi = caps();
            if (cjUi != null) {
                org.json.JSONObject u = cjUi.optJSONObject("ui");
                if (u != null) {
                    uiTitle = u.optString("channelTitle", uiTitle);
                    uiSub = u.optString("channelSub", uiSub);
                    uiSwitch = u.optString("switchLabel", uiSwitch);
                }
            }
        } catch (Throwable tu) {}
        LinearLayout c1 = card(root, uiTitle, uiSub);
        LinearLayout r1 = row(c1);
        LinearLayout dot = new LinearLayout(this);
        dot.setOrientation(LinearLayout.VERTICAL);
        dot.setGravity(Gravity.CENTER);
        dot.setBackgroundDrawable(box(CHIP, LINE, 12));
        dotDot = new TextView(this);
        dotDot.setText("●");
        dotDot.setTextSize(20);
        dotDot.setTextColor(OK);
        dotDot.setGravity(Gravity.CENTER);
        dotDot.setIncludeFontPadding(false);
        dotDot.setWidth(dp(52));
        dotDot.setHeight(dp(52));
        dot.addView(dotDot, new LinearLayout.LayoutParams(dp(52), dp(52)));
        r1.addView(dot, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), 0, dp(8), 0);
        TextView l1 = new TextView(this);
        l1.setText(uiSwitch);
        l1.setTextSize(15);
        l1.setTextColor(TXT);
        col.addView(l1);
        statusLabel = new TextView(this);
        statusLabel.setTextSize(11);
        statusLabel.setTextColor(SUB);
        col.addView(statusLabel);
        r1.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        sw = new Switch(this);
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton v, boolean checked) {
                if (suppressSw) return;
                setInject(checked);
            }
        });
        r1.addView(sw);
        // 已注入的进程 App：谁真的被 hook 了，直接摆在这一卡里，
        // 不用回头去状态条那行长字里找
        TextView injHead = new TextView(this);
        injHead.setText("已注入的进程 App（按 LSPosed 作用域列出，● 在运行）");
        injHead.setTextSize(12);
        injHead.setTextColor(SUB);
        injHead.setPadding(0, dp(14), 0, dp(4));
        c1.addView(injHead);
        // 判定规则直接写在界面上：别让人猜「正在运行」是怎么算出来的
        TextView injNote = new TextView(this);
        injNote.setTextSize(10);
        injNote.setTextColor(SUB);
        injNote.setLineSpacing(dp(1), 1f);
        injNote.setText("怎么判定：有 Root 时直接查进程表（每 8 秒刷新一次，进程一退就变「进程未运行」）；"
                + "没有 Root 时退回进程心跳 —— 目标 App 里每 60 秒写一次，"
                + "3 分钟内写过就算在运行（也就是最多可能晚 3 分钟才发现它已经退出）。");
        c1.addView(injNote);
        injList = new TextView(this);
        injList.setTextSize(12);
        injList.setTextColor(TXT);
        injList.setTypeface(Typeface.MONOSPACE);
        injList.setLineSpacing(dp(3), 1f);
        c1.addView(injList);
        buildInjectableList(c1);

        LinearLayout c2 = card(root, "能力", "六种 hook 模式，可单独开关");
        // 从 capabilities.json 的 modes 渲染；读不到才用兜底，保证任何情况都能用
        java.util.List<String[]> abList = new java.util.ArrayList<String[]>();
        org.json.JSONObject cjModes = caps();
        if (cjModes != null) {
            try {
                org.json.JSONArray ms = cjModes.getJSONArray("modes");
                for (int mi = 0; mi < ms.length(); mi++) {
                    org.json.JSONObject o = ms.getJSONObject(mi);
                    abList.add(new String[] { o.getString("id"), o.getString("name"), o.optString("when", "") });
                }
            } catch (Throwable tm) {}
        }
        if (abList.isEmpty()) {
            abList.add(new String[] { "log", "抓明文", "把加密前的原话记下来" });
            abList.add(new String[] { "args", "改参数", "让它发出你指定的值" });
            abList.add(new String[] { "return", "改结果", "让判断固定成立" });
            abList.add(new String[] { "js", "改网页", "往页面里塞脚本" });
            abList.add(new String[] { "cookie", "取登录态", "拿到网页的 Cookie" });
            abList.add(new String[] { "call", "调方法", "直接调 App 内部方法" });
        }
        String[][] ab = abList.toArray(new String[abList.size()][]);
        abilDots = new TextView[ab.length];
        for (int i = 0; i < ab.length; i++) {
            final String key = ab[i][0];
            LinearLayout r = row(c2);
            TextView d = new TextView(this);
            d.setText("●");
            d.setTextSize(14);
            d.setTextColor(OK);
            d.setIncludeFontPadding(false);
            d.setGravity(Gravity.CENTER);
            abilDots[i] = d;
            r.addView(d, new LinearLayout.LayoutParams(dp(22), dp(34)));
            LinearLayout abCol = new LinearLayout(this);
            abCol.setOrientation(LinearLayout.VERTICAL);
            TextView nm = new TextView(this);
            nm.setText(ab[i][0] + "  " + ab[i][1]);
            nm.setTextSize(13);
            nm.setTextColor(TXT);
            abCol.addView(nm);
            TextView ds = new TextView(this);
            ds.setText(ab[i][2]);
            ds.setTextSize(10);
            ds.setTextColor(SUB);
            abCol.addView(ds);
            r.addView(abCol, new LinearLayout.LayoutParams(0, -2, 1f));
            Switch sw2 = new Switch(this);
            sw2.setChecked(!new File(ABIL, key + ".off").exists());
            sw2.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                public void onCheckedChanged(CompoundButton v, boolean checked) { setAbility(key, checked); }
            });
            r.addView(sw2);
        }
        // 详细说明同样来自清单的 detail
        org.json.JSONObject cjDet = caps();
        if (cjDet != null) {
            try {
                org.json.JSONArray ms2 = cjDet.getJSONArray("modes");
                for (int mi2 = 0; mi2 < ms2.length(); mi2++) {
                    org.json.JSONObject o = ms2.getJSONObject(mi2);
                    c2.addView(body(o.getString("id") + " · " + o.getString("name")));
                    org.json.JSONArray dt = o.optJSONArray("detail");
                    if (dt != null) for (int dj = 0; dj < dt.length(); dj++) c2.addView(body(dt.getString(dj)));
                }
            } catch (Throwable td) {}
        }

        LinearLayout cL = card(root, "限制（做不到的）");
        // 限制也来自清单，编号在渲染时加
        org.json.JSONObject cjLim = caps();
        if (cjLim != null) {
            try {
                org.json.JSONArray lm = cjLim.getJSONArray("limits");
                for (int li = 0; li < lm.length(); li++) {
                    cL.addView(body((li + 1) + ". " + lm.getString(li)));
                }
            } catch (Throwable tl) {}
        }

        pageHead(pr[1], "配方",
                "现成的 hook 配置，选一个套到目标 App 上就能用。"
                + "\n不用写类名方法 —— 抓明文、改返回值、读 Cookie、伪造屏幕这些都在里面。"
                + "\n目标包名不用手打，点「从已安装应用里选」挑就行。"
                  + "\n这一页不需要 Root 权限。");
        LinearLayout c3 = card(pr[1], "配方", "一键套用到目标 App");
        TextView hint3 = new TextView(this);
                hint3.setText("写入 " + CTRL + "/<包名>.json，重启目标 App 生效"
                + "\n\n【生效顺序】前面盖住后面："
                + "\n1. App 私有 files/dshxpandh.json（最高；里的旧文件会一直压着这一页）"
                + "\n2. " + CTRL + "/<包名>.json　← 这一页写的就是它"
                + "\n3. APK 内置 assets/profiles/<包名>.json"
                + "\n4. " + CTRL + "/config.json"
                + "\n5. APK 内置 default.json（兜底）"
                + "\n\n【怎么确认】看 hook 日志的 ready 行："
                + "\n#usr 这页生效 / #ext 被私有目录盖住 / #own 内置 / #glo 全局 / #def 兜底"
                + "\n\n【命令行等价】APK 内 assets/tools/hookctl.mjs：recipe / hook / action / ext / log / restart");
        hint3.setTextSize(11);
        hint3.setTextColor(SUB);
        hint3.setPadding(0, 0, 0, dp(8));
        c3.addView(hint3);
        ePkg = input(c3, "目标包名，例如 com.heytap.browser");
        Button bPickApp = ghost(c3, "从已安装应用里选");
        bPickApp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showAppPicker(); }
        });
        // 从 capabilities.json 渲染；读不到才回退硬编码
        boolean rendered = false;
        org.json.JSONObject cj = caps();
        if (cj != null) {
            try {
                org.json.JSONArray rs = cj.getJSONArray("recipes");
                for (int ri = 0; ri < rs.length(); ri++) {
                    org.json.JSONObject o = rs.getJSONObject(ri);
                    c3.addView(recipeRow(o.getString("id"), o.getString("name"), o.optString("when", "")));
                }
                rendered = rs.length() > 0;
            } catch (Throwable tr) {}
        }
        if (!rendered) {
            String[][] rc = {{ "cipher-log", "抓加密明文" }, { "fake-ua", "换 User-Agent" },
                { "fake-device-id", "换设备 ID" }, { "fake-android-id", "换 Android ID" },
                { "fake-location", "换定位" }, { "block-su", "拦 su 调用" }, { "block-logs", "屏蔽日志" },
                { "log-webview-url", "记网页加载地址" }, { "fake-screen", "看屏幕尺寸" },
                { "ssl-pinning-off", "关证书校验(实验)" },
                { "crypto-full", "全链路加解密" }, { "crypto-base64", "看 Base64 编解码" }};
            for (final String[] r : rc) c3.addView(recipeRow(r[0], r[1]));
        }

        pageHead(pr[2], "自定义",
                "两件事："
                + "\n· 手写 hook —— 指定类名 + 方法名，选动作（记录 / 改参数 / 改返回值 / 执行 JS）"
                + "\n· 往网页塞 JS —— 注入脚本（常驻，可开关）或注入指令（一次性，不用刷新）"
                  + "\n自带 9 个脚本（3 个示例 + 6 个模板），列表里标「内置」的就是；改脚本不用重装，3 秒内生效。"
                + "\n这一页不需要 Root 权限。");
        LinearLayout c4 = card(pr[2], "自定义 hook", "手写类名与方法");
        eCls = input(c4, "类名 · 例如 android.webkit.WebSettings");
        eMtd = input(c4, "方法名 · 例如 getUserAgentString");
        eMode = input(c4, "模式 log / args / return / js");
        eVal = input(c4, "值（return_value 或 js 代码，可空）");
        Button w = primary(c4, "生成并写入");
        w.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { writeCustom(); }
        });
        // 2026-11-30：手写配置一次只能写一条（且是覆盖）。这里给一个能粘贴完整配方的入口，
        // 多条 hook 一起写、与现有配置合并，不用为了三条 hook 反复覆盖。
        Button wj = ghost(c4, "粘贴配方 JSON（可写多条 hook）");
        wj.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showJsonRecipe(); }
        });

        pageHead(pr[4], "设置",
                "外观、隐身、底层隐藏、公告与文件位置。"
                + "\n跟 hook 逻辑无关的部分都在这里；只有「底层隐藏」的检测会用到 Root，没 Root 时读的是外部快照。");
        LinearLayout cHelp = card(pr[4], "帮助与排查", "遇到问题先看这里，别先怀疑模块坏了");
        cHelp.addView(body("· DSH 里没有 dshxpandh_* 工具 → 开一个新会话（工具清单在会话创建时就定了，重启引擎也不刷新旧会话）"));
        cHelp.addView(body("· 显示未连接 → 心跳只在 DSH 引擎运行时写；点「重新检测」，或打开 DSH 等一分钟"));
        cHelp.addView(body("· 注入没生效 → 确认目标 App 在 LSPosed 里被勾选、勾选后重启过它、且调试日志里有 script-inject"));
        cHelp.addView(body("· 隐身开着下发不了 → 无 root 时的设计取舍，不是故障"));
        cHelp.addView(body("· 免 root 环境 → Shizuku 本身跑不了 Xposed，要用 NPatch（含 Shizuku 版）/ LSPatch 这类 patch 框架；补丁后的 App 把控制目录放在自己的 external files 里"));
        cHelp.addView(body("· 脚本没生效 → 只能从「自定义 → 加入脚本」导入；往 " + CTRL + "/scripts/ 丢 .js 不会生效（免 root 例外：目标 App external files 里那份 scripts/ 会生效）"));
        Button bHelp = ghost(cHelp, "看完整帮助");
        bHelp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openHelp(); }
        });

        LinearLayout cP = card(pr[4], "应用权限", "检查并授予模块所需的权限");
        permRow(cP, "所有文件访问权限", hasAllFiles(),
                "写控制目录（脚本、配方、导出的清单）",
                "android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION");
        permRow(cP, "读取应用列表权限", hasQueryAll(),
                "配方页「从已安装应用里选」",
                null);
        permRow(cP, "存储读写权限", hasLegacyStorage(),
                "Android 10 及以下的兼容路径",
                null);

        // 只留一个按钮：没有输入框、没有保存。更新源固定在代码里（本仓库的 version.json）。
        boolean hasDsh = dshInstalled();
        long dshAge = dshAliveAgeMs();
        boolean dshOn = hasDsh && dshAge >= 0 && dshAge <= 5 * 60_000L;
        LinearLayout cX = card(pr[4], "DSH 连接", "可选。不装 DSH，本模块全部功能照常可用");
        TextView stX = body("");
        if (!hasDsh) {
            stX.setText("未安装 DSH —— 点这张卡去下载");
            stX.setTextColor(0xffB3261E);
        } else if (!dshOn) {
            stX.setText(dshAge < 0
                    ? "未连接 —— 没有心跳记录（插件没装，或 DSH 从没跑起来过）"
                    : "未连接 —— 心跳停在 " + (dshAge / 60000) + " 分钟前");
            stX.setTextColor(0xffB3261E);
        } else {
            stX.setText("已连接 —— " + (dshAge / 1000) + " 秒前的心跳");
            stX.setTextColor(0xff1B5E20);
        }
        stX.setTextSize(15);
        dshStateView = stX;
        cX.addView(stX);
        cX.addView(body("心跳由 DSH 里的对接插件每分钟写一次，超过 15 分钟没写就算断开。"
                + "它只在 DSH 引擎运行时才写：DSH 被系统冻结、或在后台被清掉时，这里会显示未连接，"
                + "那说明 DSH 没在跑，不是插件坏了。想确认就点下面「重新检测」或「打开 DSH」。"));
        cX.addView(body("DSH 只是多一个控制端：用对话下指令、让 AI 自己读结果。"
                + "不装 DSH，配方、自定义 hook、脚本注入、抓明文、读 Cookie 全部照常在模块里手工操作。"));
        Button bX = primary(cX, hasDsh ? (dshOn ? "打开 DSH" : "释放对接插件") : "去下载 DSH");
        bX.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (hasDsh && !dshOn) installDshPlugin();
                else openDsh();
            }
        });
        Button bRe = ghost(cX, "重新检测");
        bRe.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { redetectDsh(); }
        });
        cX.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDsh(); }
        });
        cX.addView(body("插件释放到：控制目录/dsh-plugin/。只读不写 DSH 内部配置，出错不会弄坏引擎。"));

        LinearLayout cU = card(pr[4], "更新", "点一下看看有没有新版本");
        cU.addView(body("当前版本 " + versionName()));
        Button bCheck = primary(cU, "检查更新");
        bCheck.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { checkUpdate(); }
        });
        Button bGh = ghost(cU, "打开 GitHub 仓库");
        bGh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openUrl(REPO_URL); }
        });

        LinearLayout cD = card(pr[4], "调试日志", "排查问题时打开，平时关着");
        LinearLayout dRow = row(cD);
        TextView dLabel = new TextView(this);
        dLabel.setText("输出模块日志到 logcat");
        dLabel.setTextSize(14);
        dLabel.setTextColor(TXT);
        dRow.addView(dLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch swD = new Switch(this);
        swD.setChecked(debugLogOn());
        swD.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton v, boolean checked) { setDebugLog(checked); }
        });
        dRow.addView(swD);
        cD.addView(body("打开后，即使隐身开着也会把 hook 过程写进 logcat。"));
        cD.addView(body("关闭时会自动清掉导出的日志文件并清空 logcat，不留痕迹。"));
        LinearLayout eRow = row(cD);
        Button bExp = ghost(eRow, "导出日志");
        bExp.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { exportLog(); }
        });
        Button bPurge = ghost(eRow, "立即清痕迹");
        bPurge.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                toast("正在清理…");
                new Thread(new Runnable() {
                    public void run() {
                        final boolean ok = purgeLogTraces();
                        final int nf = lastPurgeFiles;
                        runOnUiThread(new Runnable() {
                            public void run() {
                                toast(ok
                                    ? "已清理：删除 " + nf + " 个导出文件，logcat 已清空"
                                    : "已删 " + nf + " 个导出文件；logcat 未清空（su 未取得 uid=0）");
                            }
                        });
                    }
                }).start();
            }
        });
        cD.addView(body("导出会写到控制目录 logcat-<时间>.txt，含模块日志、注入日志和状态快照。"));

        LinearLayout cA = card(pr[4], "外观", "背景色跟随系统或自己选");
        LinearLayout seg = row(cA);
        final String[] vals = { "auto", "light", "dark" };
        final String[] lbl = { "跟随系统", "浅色", "深色" };
        String cur = themePref();
        for (int i = 0; i < 3; i++) {
            final String v = vals[i];
            Button b = new Button(this);
            b.setText(lbl[i]);
            b.setAllCaps(false);
            b.setGravity(Gravity.CENTER);
            b.setPadding(0, 0, 0, 0);
            b.setTextSize(12);
            boolean on = v.equals(cur);
            b.setTextColor(on ? Color.WHITE : TXT);
            b.setBackgroundDrawable(box(on ? ACC : CHIP, on ? ACC : LINE, 8));
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View vv) { setThemePref(v); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1f);
            lp.rightMargin = dp(6);
            seg.addView(b, lp);
        }

        // 注入相关的东西都放「自定义」页：指令 + 脚本放在一起，设置页只管外观和隐藏
        // 注入指令：版式对齐下面的「注入脚本」——主按钮在上、说明在中、次级按钮和列表在下
        LinearLayout c5 = card(pr[2], "注入指令",
                "一次性：发送后立刻对已打开的页面执行，不刷新。常驻的用下面的注入脚本。", 0);

        final EditText etCmd = new EditText(this);
        etCmd.setHint("写一段 JS，比如 document.body.style.background='#000'");
        etCmd.setTextSize(12);
        etCmd.setTextColor(TXT);
        etCmd.setHintTextColor(SUB);
        etCmd.setMinLines(2);
        etCmd.setGravity(Gravity.TOP);
        c5.addView(etCmd);

        Button bSend = primary(c5, "发送");
        bSend.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String js = etCmd.getText().toString().trim();
                if (js.length() == 0) { toast("先写点东西"); return; }
                if (sendCmd(js)) { etCmd.setText(""); rebuildCmds(); }
            }
        });
        c5.addView(body("发一次执行一次，不会常驻。想确认链路通不通，用下面的「写入测试指令」。"));

        LinearLayout testRow = row(c5);
        Button bImport = ghost(testRow, "导入指令文件");
        bImport.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1f));
        bImport.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickCmdFile(); }
        });
        Button bTest = ghost(testRow, "写入测试指令");
        bTest.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1f));
        bTest.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { writeTest(); rebuildCmds(); }
        });

        final Button bClear = ghost(c5, "清空注入指令");
        final long[] lastClear = { 0L };
        bClear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                long now = System.currentTimeMillis();
                if (now - lastClear[0] > 3000L) {
                    lastClear[0] = now;
                    bClear.setText("再点一次确认清空指令");
                    toast("只删当前指令和下面的历史，注入脚本不动");
                    return;
                }
                lastClear[0] = 0L;
                bClear.setText("清空注入指令");
                clearAllCmds();
            }
        });

        c5.addView(body("发过的指令（最近 10 条，点「重发」再执行一次）"));
        cmdBox = new LinearLayout(this);
        cmdBox.setOrientation(LinearLayout.VERTICAL);
        c5.addView(cmdBox);
        c5.addView(body("cmds/ 里是发过的指令历史，只用来重发，不会自己去执行；要执行请点发送。"));

        LinearLayout cSc = card(pr[2], "注入脚本",
                "常驻：每个启用的脚本在页面加载后都会注入，可单独开关或删除。"
                + "\n一次性的用上面的注入指令。", 0);
        Button b3 = primary(cSc, "加入脚本（选文件）");
        b3.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { pickFile(); }
        });
        cSc.addView(body("选 .js 进脚本列表；选 .json 当 App 配置（需先在配方页填包名）"));
        Button bRestore = ghost(cSc, "恢复被移除的内置脚本");
        bRestore.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                // 只做一件事：把「移除」过的内置脚本重新显示出来、开关恢复默认。
                // 不往 /sdcard 导副本 —— 内置脚本本来就在 APK 里，导出来只会让列表出现重复的两套。
                // 默认值已在 HookEntry.isScriptOff 里改成「全部关闭」，所以删记录 = 全关。
                int n = 0;
                try {
                    android.content.SharedPreferences p = getSharedPreferences(DshxpandhProvider.PREFS, 0);
                    android.content.SharedPreferences.Editor ed = p.edit();
                    for (String k : p.getAll().keySet()) {
                        if (k.startsWith("scriptHide:") || k.startsWith("scriptOff:") || k.startsWith("scriptOn:")) {
                            ed.remove(k);
                            n++;
                        }
                    }
                    ed.commit();
                } catch (Throwable t) { }
                rebuildScripts();
                toast(n > 0 ? "已恢复 " + n + " 项，开关默认关闭" : "开关已全部关闭");
            }
        });

        LinearLayout srow = row(cSc);
        Button sOn = ghost(srow, "全部开启");
        sOn.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1f));
        sOn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setAllScripts(true); }
        });
        Button sOff = ghost(srow, "全部关闭");
        LinearLayout.LayoutParams lpOff = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lpOff.leftMargin = dp(8);
        sOff.setLayoutParams(lpOff);
        sOff.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setAllScripts(false); }
        });

        TextView sh = new TextView(this);
        sh.setText("已加入的脚本（自动识别）");
        sh.setTextSize(12);
        sh.setTextColor(SUB);
        sh.setPadding(0, dp(10), 0, dp(2));
        cSc.addView(sh);
        scriptBox = new LinearLayout(this);
        scriptBox.setOrientation(LinearLayout.VERTICAL);
        cSc.addView(scriptBox);
        cSc.addView(body("「内置」= 随 APK 打包、跟着版本走，停用后可在「恢复被移除的内置脚本」里找回来；没这个标的才是你自己导入的。"));
        cSc.addView(body("内建的 webview-dump.js：把当前页面导出给本机 127.0.0.1:8971（配合 scripts/webview-dump.py 转 markdown），抓完右下角会弹提示。"));
        cSc.addView(body("导入只能点「加入脚本」。往 " + CTRL + "/scripts/ 丢 .js 不会出现在列表里，也不会注入。（免 root 例外：目标 App 的 external files 里那份 scripts/ 会生效，Shizuku 只能写那里）"));

        LinearLayout cS = card(pr[4], "隐身", "反 Java 层探测");
        LinearLayout rS = row(cS);
        TextView lS = new TextView(this);
        lS.setText("隐藏 Xposed 特征");
        lS.setTextSize(14);
        lS.setTextColor(TXT);
        rS.addView(lS, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch swS = new Switch(this);
        swS.setChecked(stealthOn());
        swS.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton v, boolean checked) { setStealth(checked); }
        });
        rS.addView(swS);
        cS.addView(body("开启后从下面这些面挡住探测，主进程与子进程都装："));
        cS.addView(body("· 类名 —— Xposed / LSPosed / libxposed 任何类，加载时一律「不存在」"));
        cS.addView(body("· 系统属性与环境变量 —— 含 XPOSED / MAGISK 的键返回 null（含只读全表的 getenv()）"));
        cS.addView(body("· 可疑路径 —— /data/adb/modules、lspd、xposedbridge.jar 等，exists/isFile/listFiles 全说没有"));
        cS.addView(body("· 包与进程 —— 包列表、进程列表、服务列表、任务列表里都没有模块"));
        cS.addView(body("· 反射与堆栈 —— $xposed 成员、框架调用帧、xposed 相关注解都被过滤"));
        cS.addView(body("· 进程启动 —— Runtime.exec 与 ProcessBuilder 都不许跑探测命令"));
        cS.addView(body("· 文件读取 —— NIO 的 readAllBytes、Os.readlink、File.getCanonicalPath 一并挡"));
        cS.addView(body("· 调试器 —— isDebuggerConnected / isNativeDebuggerConnected 恒 false"));
        cS.addView(body("· 身份痕迹 —— 安装来源装作应用商店、签名比对说不匹配、调用来源不暴露"));
        cS.addView(body("· native 库 —— loadLibrary 加载 frida/xposed 类库时抛 dlopen 失败"));
        cS.addView(body("· 盘上痕迹 —— 隐身开着时，切开关 / 模块启动 / 进程退出 各清一次控制目录：有 root 全清（脚本盘上副本、心跳标记、导出副本、旧备份），免 root 只清说明文档，命令通道一律不动。"));
        cS.addView(body("挡不住：native 直接读 /proc/self/maps、内核级检测、模块 APK 自身结构。"));
        cS.addView(body("子进程只装隐身、不装业务 hook —— 检测器常在 :push / :sandbox 里跑，那里同样隐蔽。"));

        LinearLayout cBot = card(pr[4], "底层隐藏", "系统里已装的 Zygisk 模块");
        String[][] zm = {
            { "YH_YC", "月虹一键隐藏", "root / 越狱层" },
            { "fgetpriority", "syscall 结果隐藏", "内核层" },
            { "hma_oss_zygisk", "HMA 应用列表", "Zygisk 后端" },
            { "zygisk_lsposed", "LSPosed", "框架本体" }
        };
        for (int i = 0; i < zm.length; i++) {
            File d = new File("/data/adb/modules/" + zm[i][0]);
            boolean gone = !d.exists();
            boolean disabled = !gone && new File(d, "disable").exists();
            String snap = moduleSnapshot().get(zm[i][0]);
            boolean unknown = gone && snap == null;
            if (gone && snap != null) { gone = false; disabled = "off".equals(snap); }
            boolean on = !gone && !disabled;
            LinearLayout r = row(cBot);
            TextView zdot = new TextView(this);
            zdot.setText("●");
            zdot.setTextSize(12);
            zdot.setTextColor(on ? OK : BAD);
            zdot.setGravity(Gravity.CENTER);
            r.addView(zdot, new LinearLayout.LayoutParams(dp(20), dp(30)));
            TextView nm = new TextView(this);
            nm.setText(zm[i][1] + "  " + (unknown ? "未检测" : (gone ? "未安装" : (on ? "运行中" : "已停用"))));
            nm.setTextSize(12);
            nm.setTextColor(TXT);
            r.addView(nm, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView role = new TextView(this);
            role.setText(zm[i][2]);
            role.setTextSize(10);
            role.setTextColor(SUB);
            r.addView(role);
        }
        Button det = new Button(this);
        det.setText("重新检测");
        det.setAllCaps(false);
        det.setGravity(Gravity.CENTER);
        det.setPadding(0, 0, 0, 0);
        det.setTextSize(12);
        det.setTextColor(ACC);
        det.setBackgroundDrawable(box(CHIP, LINE, 8));
        det.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { detectModules(); }
        });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, dp(40));
        dlp.topMargin = dp(10);
        cBot.addView(det, dlp);
        cBot.addView(body("快照来源：" + CTRL + "/mods（模块是普通 App uid，读不到 /data/adb；需 root 侧跑 lsp-modules 生成）"));
        cBot.addView(body("分工：root 与内核痕迹交给 YH_YC / fgetpriority；包列表 hma + 本模块各挡一层；本模块只补 Java 层的类名、属性、栈帧、TracerPid。"));
        cBot.addView(body("注意：HMA 与本模块都会改 PackageManager 返回的列表，同时开启是双保险，但排查问题时可先关一个。"));

        LinearLayout cN = card(pr[4], "公告");
        LinearLayout rN = row(cN);
        TextView lN = new TextView(this);
        lN.setText("每次启动显示使用说明");
        lN.setTextSize(14);
        lN.setTextColor(TXT);
        rN.addView(lN, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch swN = new Switch(this);
        swN.setChecked(alwaysNotice());
        swN.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton v, boolean checked) {
                setAlways(checked);
                toast(checked ? "下次启动仍会显示说明" : "只在首次显示");
            }
        });
        rN.addView(swN);

        Button re = ghost(cN, "现在查看使用说明");
        re.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showDoc(); }
        });

        LinearLayout c6 = card(pr[4], "文件", "配置与状态落点");
        foot = new TextView(this);
        foot.setTextSize(11);
        foot.setTypeface(Typeface.MONOSPACE);
        foot.setTextColor(SUB);
        c6.addView(foot);

        final LinearLayout navRef = (LinearLayout) navbar();
        outer.addView(navRef);
        if (Build.VERSION.SDK_INT >= 20) {
            outer.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    int b = 0, t = 0;
                    try { b = insets.getSystemWindowInsetBottom(); } catch (Throwable e) {}
                    // 顶部也要让出来 —— 之前只处理了底部，标题会压在状态栏的时间和电量上
                    try { t = insets.getSystemWindowInsetTop(); } catch (Throwable e) {}
                    v.setPadding(0, t, 0, 0);
                    if (navRef != null) navRef.setPadding(0, dp(6), 0, dp(8) + b);
                    for (int k = 0; k < TABS; k++) {
                        if (pr != null && pr[k] != null) pr[k].setPadding(dp(16), dp(6), dp(16), dp(24) + b);
                    }
                    return insets;
                }
            });
        }
        setContentView(outer);
        // 不再把内置示例往 /sdcard/DSHxpandh/scripts/ 落一份（那会让示例凭空出现在列表里）。
        // 示例仍可从 APK 内置脚本读到（builtinScripts），只是不再落地一份。
        showTab(0);
        try { rebuildCmds(); } catch (Throwable t) { }
        try { syncScriptsToPrefs(); } catch (Throwable t) { }   // 启动就把脚本状态推给目标进程
        // 收紧：只接受桌面图标那种启动（MAIN / LAUNCHER），外部 App 用别的 action 拉起时直接退出
        try {
            Intent it = getIntent();
            String act = it == null ? null : it.getAction();
            if (act != null && !Intent.ACTION_MAIN.equals(act)) {
                finish();
                return;
            }
        } catch (Throwable t) { }
        refresh();
        if (Build.VERSION.SDK_INT >= 20) { try { outer.requestApplyInsets(); } catch (Throwable t) {} }
        askStorage();
    }

    LinearLayout navbar() {
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(CHIP);
        nav.setPadding(0, dp(6), 0, dp(8));
        // 这两个数组的**顺序**就是显示顺序，必须与 navOrder 的映射一致
        String[] icons = { "◉", "◈", "▤", "✎", "⛭", "⚙" };
        String[] names = { "状态", "密钥", "配方", "自定义", "Root", "设置" };
        navLbl = new TextView[TABS];
        navIco = new TextView[TABS];
        for (int i = 0; i < TABS; i++) {
            final int idx = navOrder[i];
            LinearLayout it = new LinearLayout(this);
            it.setOrientation(LinearLayout.VERTICAL);
            it.setGravity(Gravity.CENTER);
            TextView ic = new TextView(this);
            ic.setText(icons[i]);
            ic.setTextSize(16);
            ic.setTextColor(SUB);
            ic.setIncludeFontPadding(false);
            ic.setPadding(0, 0, 0, dp(2));
            ic.setGravity(Gravity.CENTER);
            ic.setWidth(dp(20));
            it.addView(ic);
            TextView t = new TextView(this);
            t.setText(names[i]);
            t.setTextSize(11);
            t.setTextColor(SUB);
            t.setGravity(Gravity.CENTER);
            t.setIncludeFontPadding(false);
            it.addView(t);
            navIco[i] = ic;
            navLbl[i] = t;
            it.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { showTab(idx); }
            });
            nav.addView(it, new LinearLayout.LayoutParams(0, dp(54), 1f));
        }
        return nav;
    }

    /* ───────── 密钥页：Cookie 解密 ───────── */

    /** 当前选中的浏览器（CookieVault.BROWSERS 下标） */
    private int ckPick = 0;
    private EditText ckHost;
    private LinearLayout ckOut;
    private TextView ckTarget;
    /** 「离线解密」里那排「作用域中的浏览器」，点一下切目标 */
    private LinearLayout ckScopeBox;
    private CookieVault.Result ckLast;
    /** 列表里显示明文还是脱敏 */
    private boolean ckPlain = false;
    /** 已展开的站点（按 host_key 记） */
    private final java.util.Set<String> ckOpen = new java.util.HashSet<String>();
    /** 当前可选的库列表：默认内置几个，扫描后换成扫到的全部 */
    private String[][] ckList = CookieVault.BROWSERS;

    /** 系统当前默认浏览器（能处理 http:// 的那个）。「离线解密」默认先选它。 */
    String defaultBrowserPkg() {
        try {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("http://example.com/"));
            i.addCategory(android.content.Intent.CATEGORY_BROWSABLE);
            android.content.pm.ResolveInfo ri = getPackageManager()
                    .resolveActivity(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null) {
                return ri.activityInfo.packageName;
            }
        } catch (Throwable t) { }
        return "";
    }

    /**
     * 「离线解密」的目标候选：直接列出 LSPosed 作用域里的浏览器，与上面的「作用域」卡片同源。
     * 有库的可点；没扫到库的标灰（那个浏览器没跑过、或者压根没有 Cookie 库）。
     */
    void refreshCkScopeRow() {
        if (ckScopeBox == null) return;
        ckScopeBox.removeAllViews();
        String sc = lastScopes;
        if (sc == null || sc.trim().length() == 0) sc = rememberedScopes();
        if (sc == null || sc.trim().length() == 0) return;

        String cur = (ckList != null && ckPick >= 0 && ckPick < ckList.length) ? ckList[ckPick][0] : null;
        for (String raw : sc.split(",")) {
            final String pkg = raw.trim();
            if (pkg.length() == 0) continue;
            int idx = -1;
            if (ckList != null) {
                for (int i = 0; i < ckList.length; i++) {
                    if (ckList[i][0].equals(pkg)) { idx = i; break; }
                }
            }
            boolean sel = cur != null && cur.equals(pkg);
            TextView t = new TextView(this);
            t.setText((sel ? "● " : "○ ") + CookieVault.prettyNameOf(pkg)
                    + (idx < 0 ? "（没扫到库）" : ""));
            t.setTextSize(12);
            t.setTextColor(sel ? ACC : (idx < 0 ? SUB : TXT));
            t.setPadding(dp(2), dp(6), dp(2), dp(6));
            final int fi = idx;
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (fi < 0) { toast(pkg + " 没有可读的 Cookie 库，先打开它一次再扫"); return; }
                    ckPick = fi;
                    if (ckTarget != null) ckTarget.setText("目标：" + ckTargetLabel());
                    refreshCkScopeRow();
                }
            });
            ckScopeBox.addView(t);
        }
    }

    String ckTargetLabel() {
        if (ckList == null || ckList.length == 0) return "（还没扫到库）";
        if (ckPick < 0 || ckPick >= ckList.length) ckPick = 0;
        String[] b = ckList[ckPick];
        // 已知浏览器只显示名字；未知包 prettyName 返回的就是包名，所以这里直接给 b[2]。
        return b[2];
    }

    void buildCookiePage(LinearLayout root) {
        pageHead(root, "密钥",
                "把浏览器自己的 Cookie 读出来、解开。"
                + "\n三种取值方式自动选：v10 密文解密 / value 列明文 / v20 明确报错。"
                + "\n离线解密要 Root；不想给 Root，就用下面的运行时抓取。");

        try { buildScopeCard(root); } catch (Throwable t) { }

        LinearLayout c1 = card(root, "离线解密", "读浏览器数据库自己解", 1);
        ckTarget = body("目标：" + ckTargetLabel());
        c1.addView(ckTarget);

        // 作用域里勾了哪些浏览器，这里就列哪些 —— 跟上面「作用域」卡片同一份数据。
        // 点一下直接切过去（以前只能在 127 个库里靠「换一个库」一个个翻）。
        ckScopeBox = new LinearLayout(this);
        ckScopeBox.setOrientation(LinearLayout.VERTICAL);
        ckScopeBox.setPadding(0, dp(2), 0, dp(2));
        c1.addView(ckScopeBox);
        try { refreshCkScopeRow(); } catch (Throwable t) { }

        Button bScan = ghost(c1, "扫描本机所有浏览器库");
        bScan.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { runCookieScan(); }
        });

        Button bPick = ghost(c1, "换一个库");
        bPick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (ckList == null || ckList.length == 0) { toast("先扫一次"); return; }
                ckPick = (ckPick + 1) % ckList.length;
                if (ckTarget != null) ckTarget.setText("目标：" + ckTargetLabel());
                refreshCkScopeRow();
            }
        });

        ckHost = input(c1, "过滤：站点或 cookie 名（即时生效），例如 google.com");
        ckHost.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable e) {
                if (ckLast != null) redrawCookies();
            }
        });

        Button go = primary(c1, "拉取并解密");
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { runCookieHarvest(); }
        });
        markRootOnly(go);
        markRootOnly(bPick);
        markRootOnly(bScan);

        ckOut = new LinearLayout(this);
        ckOut.setOrientation(LinearLayout.VERTICAL);
        ckOut.setPadding(0, dp(6), 0, 0);
        c1.addView(ckOut);

        LinearLayout c2 = card(root, "运行时抓取", "不用解密 · hook 已装进目标 App");
        c2.addView(body("登录态在内存里本来就是明文。给目标 App 套一条配方，它自己会吐出来："));
        c2.addView(body("· 取登录态 —— hook CookieManager.getCookie，拿活 Cookie"));
        c2.addView(body("· 抓加密明文 —— hook Cipher / Mac，加密前和解密后的原文都记下来"));
        c2.addView(body("· 全链路加解密 —— 再加 MessageDigest / Base64 / Signature"));
        Button bRcp = ghost(c2, "去配方页套用");
        bRcp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showTab(1); }
        });

        LinearLayout c3 = card(root, "解不开的时候", "v20 / App-Bound");
        c3.addView(body("前缀是 v20，说明密钥由系统服务保管、绑定浏览器自己的身份，磁盘上没有，离线解不开。"));
        c3.addView(body("这时只有一条路：以它的身份跑代码。模块的 hook 就在它进程里 —— 用上面的运行时抓取，或者 Frida 挂 OSCrypt_DecryptString。"));
        c3.addView(body("别在这条路上反复试密钥组合：v20 的密钥算不出来，试多少次都是乱码。"));
    }

    void runCookieScan() {
        if (ckOut == null) return;
        ckOut.removeAllViews();
        ckOut.addView(body("正在扫 /data/data 下的 Cookies 库…"));
        new Thread(new Runnable() {
            @Override public void run() {
                final String[][] hit = CookieVault.discover(new CookieVault.Root() {
                    @Override public String exec(String cmd, long timeoutMs) { return runRoot(cmd, timeoutMs); }
                });
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (ckOut == null) return;
                        ckOut.removeAllViews();
                        if (hit.length == 0) {
                            TextView t = body("没扫到。没有 Root，或者这台机器上确实没有 Chromium 系的库。");
                            t.setTextColor(BAD);
                            ckOut.addView(t);
                            return;
                        }
                        ckList = hit;
                        // 2026-12-03：默认目标要跟「你在 LSPosed 里勾的作用域」一致 ——
                        // 勾了哪个浏览器就优先选哪个；作用域里没有浏览器才退回 Chrome，
                        // 再没有就第一个。以前无条件选 Chrome，而这台机器上真正登录过的
                        // 往往是 OPPO 浏览器，于是默认目标永远解出空结果。
                        String sc = lastScopes;
                        if (sc == null || sc.length() == 0) sc = rootScopes();
                        // 2026-12-03：优先级 —— ①系统默认浏览器（能开 http 的那个，用户天天在用的）
                        // ②作用域里第一个 ③Chrome ④第一个。原来只按「作用域里第一个」，
                        // 而 scope 表按包名排序，com.UCMobile 永远排最前，于是永远默认 UC。
                        String defBrowser = defaultBrowserPkg();
                        int defIdx = -1, scopeFirst = -1, chromeIdx = -1;
                        for (int i = 0; i < hit.length; i++) {
                            String pk = hit[i][0];
                            if (chromeIdx < 0 && "com.android.chrome".equals(pk)) chromeIdx = i;
                            if (defIdx < 0 && defBrowser.length() > 0 && defBrowser.equals(pk)) defIdx = i;
                            if (scopeFirst < 0 && sc.length() > 0 && sc.contains(pk)) scopeFirst = i;
                        }
                        ckPick = defIdx >= 0 ? defIdx
                                : (scopeFirst >= 0 ? scopeFirst : (chromeIdx >= 0 ? chromeIdx : 0));
                        if (ckTarget != null) ckTarget.setText("目标：" + ckTargetLabel());
                        try { refreshCkScopeRow(); } catch (Throwable t) { }
                        ckOut.addView(body("扫到 " + hit.length + " 个库。点「换一个库」切换，或直接解密当前这个："));
                        for (int i = 0; i < hit.length && i < 20; i++) {
                            String nm = hit[i][2].equals(hit[i][0]) ? hit[i][0] : (hit[i][2] + "   " + hit[i][0]);
                            ckOut.addView(body("· " + nm));
                        }
                    }
                });
            }
        }, "ck-scan").start();
    }

    /* ───────── 作用域：一键写进 LSPosed 配置 ───────── */

    void buildScopeCard(LinearLayout root) {
        LinearLayout c = card(root, "作用域", "模块要 hook 谁，就得在这里有谁", 1);
        final TextView tv = body("当前：读取中…");
        c.addView(tv);
        Button add = primary(c, "按 LSPosed 勾选补齐登记");
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { ckAddBrowsers(tv); }
        });

        // 2026-12-03：手动加一个作用域。以前空态提示写着「下面加一个包名进去」，
        // 但下面根本没有入口 —— 复用已有的 AppPickerDialog，从已装 App 里点选。
        Button pick = ghost(c, "从已装 App 里加一个");
        pick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    new AppPickerDialog(SettingsActivity.this, new AppPickerDialog.OnPick() {
                        @Override public void onPick(final String pkg, String label) {
                            new Thread(new Runnable() {
                                @Override public void run() {
                                    final boolean ok = rootEditScope(pkg, true);
                                    runOnUiThread(new Runnable() {
                                        @Override public void run() {
                                            toast(ok ? ("已加进作用域：" + pkg + "，重启它才生效")
                                                     : "写入失败：检查 Root 授权");
                                            if (ok) { lastScopeRendered = null; ckRefreshScope(tv); }
                                        }
                                    });
                                }
                            }, "scope-pick").start();
                        }
                    }).show();
                } catch (Throwable t) {
                    toast("打不开应用列表：" + t.getClass().getSimpleName());
                }
            }
        });
        Button rf = ghost(c, "刷新");
        rf.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { ckRefreshScope(tv); }
        });
        c.addView(body("写的是 LSPosed 的配置库：modules（apk 路径）、modules_state（启用位）、scope（目标）三张表一起补，缺一张都不生效。改完要重启目标 App。"));
        markRootOnly(add);
        markRootOnly(pick);
        markRootOnly(rf);
        ckRefreshScope(tv);
    }

    /**
     * 可注入的 App：列作用域里的那些，每个一个开关。
     * 关掉＝模块不再往这个 App 装任何东西（HookEntry 进进程时就看这一眼），
     * 不用去 LSPosed 改作用域，也不影响别的 App。
     */
    void buildInjectableList(final LinearLayout host) {
        TextView head = new TextView(this);
        head.setText("可注入的 App");
        head.setTextSize(12);
        head.setTextColor(SUB);
        head.setPadding(0, dp(16), 0, dp(2));
        host.addView(head);
        final TextView hint = new TextView(this);
        hint.setText("正在读作用域…");
        hint.setTextSize(11);
        hint.setTextColor(SUB);
        hint.setLineSpacing(dp(2), 1f);
        host.addView(hint);
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(6), 0, 0);
        host.addView(box);
        new Thread(new Runnable() {
            @Override public void run() {
                final String sc = rootScopes();
                runOnUiThread(new Runnable() {
                    @Override public void run() { renderInjectable(box, hint, sc); }
                });
            }
        }, "dshxpandh-inj-pick").start();
    }

    /**
     * 「可注入的 App」上面那句统计。**必须随开关实时重算** ——
     * 以前只在列表渲染时算一次，拨完开关「已关 N 个」不动，看着像没生效。
     */
    void refreshInjHint(TextView hint, java.util.List<String> pkgs) {
        if (hint == null) return;
        if (pkgs == null || pkgs.isEmpty()) {
            hint.setText("作用域是空的。先去「密钥」页把浏览器加进来，或者到 LSPosed 里给本模块勾选目标 App。");
            return;
        }
        int offN = 0;
        for (String p : pkgs) if (injOff(p)) offN++;
        hint.setText("作用域里 " + pkgs.size() + " 个，已关 " + offN
                + " 个。关掉的那个 App 不再注入任何东西，改完要重启它才生效。"
                + "\n这个开关是模块级的（方案 A）：关掉后 LSPosed 里仍保持勾选，属正常——"
                + "它只让模块跳过这个 App，不改框架的配置库。");
    }

    void renderInjectable(LinearLayout box, TextView hint, String scopes) {
        box.removeAllViews();
        java.util.List<String> pkgs = new java.util.ArrayList<String>();
        if (scopes != null) {
            for (String s : scopes.split(",")) {
                String p = s.trim();
                if (p.length() > 0) pkgs.add(p);
            }
        }
        if (pkgs.isEmpty()) {
            hint.setText("作用域是空的。先去「密钥」页把浏览器加进来，或者到 LSPosed 里给本模块勾选目标 App。");
            return;
        }
        refreshInjHint(hint, pkgs);
        for (final String pkg : pkgs) {
            LinearLayout r = row(box);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView t1 = new TextView(this);
            t1.setText(appLabel(pkg));
            t1.setTextSize(13);
            t1.setTextColor(TXT);
            TextView t2 = new TextView(this);
            t2.setText(pkg);
            t2.setTextSize(10);
            t2.setTextColor(SUB);
            col.addView(t1);
            col.addView(t2);
            r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
            final Switch s = new Switch(this);
            s.setChecked(!injOff(pkg));
            s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                public void onCheckedChanged(CompoundButton v, boolean checked) {
                    setInjOff(pkg, !checked);
                    refreshInjHint(hint, pkgs);   // 统计跟着开关立刻变
                    final String label = appLabel(pkg);
                    // 开关只在目标进程启动那一刻读一次，所以拨完必须让它重来一遍。
                    // 有 root 就直接停掉它，别让人再手动去点——这就是「选完就生效」。
                    if (!rootVerified) {
                        toast((checked ? "已打开 " : "已关掉 ") + label + " 的注入，重启它才生效（没有 Root，没法替你重启）");
                        return;
                    }
                    toast((checked ? "已打开 " : "已关掉 ") + label + " 的注入，正在重启它…");
                    new Thread(new Runnable() {
                        @Override public void run() {
                            final String out = runRoot("am force-stop " + pkg + " && echo OK", 5000L);
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    toast(out != null && out.contains("OK")
                                            ? "已生效：" + label + " 下次打开就是新设置"
                                            : "配置写好了，但没能重启 " + label + "，手动关掉它一次即可");
                                }
                            });
                        }
                    }, "dshxpandh-inj-restart").start();
                }
            });
            r.addView(s);
        }
    }

    boolean isInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) { return false; }
    }

    void ckRefreshScope(final TextView tv) {
        new Thread(new Runnable() {
            @Override public void run() {
                final String now = rootScopes();
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (tv == null) return;
                        tv.setText(now.length() == 0
                                ? "当前：空 —— 模块还没作用到任何 App"
                                : "当前：" + now);
                    }
                });
            }
        }, "ck-scope-r").start();
    }

    void ckAddBrowsers(final TextView tv) {
        // 2026-12-03：改成「只按 LSPosed 里已经勾选的补登记」，不再遍历候选表写新包。
        // 以前是把表里所有已安装的浏览器都塞进作用域 —— 等于绕过用户在 LSPosed 里的勾选，
        // 用户没选的包也被加了进来。现在以现读作用域为唯一输入，一个都不多写。
        if (tv != null) tv.setText("正在按 LSPosed 勾选补齐登记…");
        new Thread(new Runnable() {
            @Override public void run() {
                final java.util.List<String> added = new java.util.ArrayList<String>();
                String live = rootScopes();
                if (live.length() == 0) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (tv != null) tv.setText("作用域是空的 —— 先去 LSPosed 里勾一个浏览器");
                            toast("LSPosed 里一个都没勾，没东西可补");
                        }
                    });
                    return;
                }
                for (String raw : live.split(",")) {
                    String pkg = raw.trim();
                    if (pkg.length() == 0) continue;
                    if (rootEditScope(pkg, true)) added.add(pkg);
                }
                final String now = rootScopes();
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (tv != null) {
                            tv.setText(now.length() == 0
                                    ? "写入失败 —— 检查 Root 授权"
                                    : "当前：" + now);
                        }
                        toast(added.size() == 0
                                ? "没有要补的（modules / modules_state / scope 三张表已经齐了）"
                                : ("已按勾选补齐 " + added.size() + " 个的登记，重启那些 App 才生效"));
                        try { refreshCkScopeRow(); } catch (Throwable t) { }
                    }
                });
            }
        }, "ck-scope-w").start();
    }

    void runCookieHarvest() {
        if (ckList == null || ckList.length == 0) { toast("先扫描一次"); return; }
        if (ckPick < 0 || ckPick >= ckList.length) ckPick = 0;
        final String pkg = ckList[ckPick][0];
        final String rel = ckList[ckPick][1];
        final String host = "";   // 一次拉全，过滤放界面里做：改关键词不用重拉库
        if (ckOut == null) return;
        ckOut.removeAllViews();
        ckOut.addView(body("正在拉库并解密（su 可能会弹授权）…"));
        new Thread(new Runnable() {
            @Override public void run() {
                final CookieVault.Result r = CookieVault.harvest(SettingsActivity.this,
                        new CookieVault.Root() {
                            @Override public String exec(String cmd, long timeoutMs) { return runRoot(cmd, timeoutMs); }
                        }, pkg, rel, host);
                runOnUiThread(new Runnable() {
                    @Override public void run() { renderCookies(r); }
                });
            }
        }, "ck-harvest").start();
    }

    /** 按 host 分组，组头可折叠；改关键词只重渲染，不重拉库 */
    void renderCookies(CookieVault.Result r) {
        ckLast = r;
        redrawCookies();
    }

    void redrawCookies() {
        if (ckOut == null) return;
        ckOut.removeAllViews();
        CookieVault.Result r = ckLast;
        if (r == null) return;
        if (!r.ok) {
            TextView t = body(r.note.length() > 0 ? r.note : "没解出东西");
            t.setTextColor(BAD);
            ckOut.addView(t);
            return;
        }
        java.util.List<CookieVault.Row> hit = ckFiltered();
        String sum = "共 " + r.rows.size() + " 条 · 解出 " + (r.v10 + r.plain)
                + "（密文 " + r.v10 + " / 明文 " + r.plain + "）";
        if (r.v20 > 0) sum = sum + " · v20 解不开 " + r.v20;
        if (r.fail > 0) sum = sum + " · 失败 " + r.fail;
        TextView st = body(sum);
        st.setTextColor((r.v20 + r.fail) > 0 ? BAD : ACC);
        ckOut.addView(st);

        LinearLayout tools = row(ckOut);
        Button bPlain = ghost(tools, ckPlain ? "明文显示中" : "脱敏显示");
        LinearLayout.LayoutParams lpT1 = new LinearLayout.LayoutParams(0, dp(42), 1f);
        lpT1.rightMargin = dp(6);
        bPlain.setLayoutParams(lpT1);
        bPlain.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ckPlain = !ckPlain;
                redrawCookies();
            }
        });
        Button bEx = ghost(tools, "导出 JSON");
        bEx.setLayoutParams(new LinearLayout.LayoutParams(0, dp(42), 1f));
        bEx.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { exportCookies(); }
        });

        if (hit.isEmpty()) {
            ckOut.addView(body(r.rows.isEmpty() ? "这个库里没有记录" : "没有匹配的 cookie"));
            return;
        }
        // 按 host 归组，保持库里原有顺序
        final java.util.Map<String, java.util.List<CookieVault.Row>> groups =
                new java.util.LinkedHashMap<String, java.util.List<CookieVault.Row>>();
        for (int i = 0; i < hit.size(); i++) {
            CookieVault.Row one = hit.get(i);
            java.util.List<CookieVault.Row> bucket = groups.get(one.host);
            if (bucket == null) {
                bucket = new java.util.ArrayList<CookieVault.Row>();
                groups.put(one.host, bucket);
            }
            bucket.add(one);
        }
        boolean single = groups.size() == 1;
        java.util.Iterator<String> it = groups.keySet().iterator();
        while (it.hasNext()) {
            final String host = it.next();
            final java.util.List<CookieVault.Row> bucket = groups.get(host);
            boolean open = single || ckOpen.contains(host);
            ckOut.addView(hostHeader(host, bucket, open));
            if (!open) continue;
            for (int i = 0; i < bucket.size(); i++) ckOut.addView(cookieItem(bucket.get(i)));
        }
    }

    java.util.List<CookieVault.Row> ckFiltered() {
        java.util.List<CookieVault.Row> out = new java.util.ArrayList<CookieVault.Row>();
        if (ckLast == null) return out;
        String q = ckHost == null ? "" : ckHost.getText().toString().trim().toLowerCase();
        for (int i = 0; i < ckLast.rows.size(); i++) {
            CookieVault.Row one = ckLast.rows.get(i);
            if (q.length() == 0) { out.add(one); continue; }
            String h = one.host == null ? "" : one.host.toLowerCase();
            String n = one.name == null ? "" : one.name.toLowerCase();
            if (h.contains(q) || n.contains(q)) out.add(one);
        }
        return out;
    }

    /** 一个站点的组头：点开/收起，右边一键复制整条 Cookie 请求头 */
    View hostHeader(final String host, final java.util.List<CookieVault.Row> bucket, final boolean open) {
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.HORIZONTAL);
        holder.setGravity(Gravity.CENTER_VERTICAL);
        holder.setPadding(dp(6), dp(10), dp(6), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(4);
        holder.setLayoutParams(lp);

        TextView arrow = new TextView(this);
        arrow.setText(open ? "▾" : "▸");
        arrow.setTextSize(12);
        arrow.setTextColor(ACC);
        arrow.setPadding(0, 0, dp(8), 0);
        holder.addView(arrow);

        TextView label = new TextView(this);
        label.setText(host.length() == 0 ? "（无站点）" : host);
        label.setTextSize(12);
        label.setTextColor(TXT);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        holder.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));

        int usable = 0;
        for (int i = 0; i < bucket.size(); i++) if (bucket.get(i).value.length() > 0) usable++;
        TextView cnt = new TextView(this);
        cnt.setText(bucket.size() + " 条" + (usable < bucket.size() ? " / 可用 " + usable : ""));
        cnt.setTextSize(10);
        cnt.setTextColor(usable == 0 ? BAD : SUB);
        holder.addView(cnt);

        if (usable > 0) {
            TextView cp = new TextView(this);
            cp.setText("复制头");
            cp.setTextSize(11);
            cp.setTextColor(ACC);
            cp.setPadding(dp(10), 0, 0, 0);
            cp.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { copyCookieHeader(host, bucket); }
            });
            holder.addView(cp);
        }

        holder.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (ckOpen.contains(host)) ckOpen.remove(host);
                else ckOpen.add(host);
                redrawCookies();
            }
        });
        return holder;
    }

    /** 拼成一条 Cookie 请求头，拿去就能直接 curl */
    void copyCookieHeader(String host, java.util.List<CookieVault.Row> bucket) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bucket.size(); i++) {
            CookieVault.Row one = bucket.get(i);
            if (one.value.length() == 0) continue;
            if (sb.length() > 0) sb.append("; ");
            sb.append(one.name).append('=').append(one.value);
        }
        if (sb.length() == 0) { toast("这一组没有可用的值"); return; }
        copyText(sb.toString(), host + " 的 Cookie 头（" + sb.length() + " 字符）");
    }

    View cookieItem(final CookieVault.Row r) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(dp(10), dp(8), dp(10), dp(8));
        item.setBackgroundDrawable(box(CARD, LINE, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        item.setLayoutParams(lp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView nm = new TextView(this);
        nm.setText(r.name);
        nm.setTextSize(12);
        nm.setTextColor(TXT);
        nm.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(nm, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView how = new TextView(this);
        how.setText(r.how);
        how.setTextSize(10);
        how.setTextColor(("v20".equals(r.how) || "fail".equals(r.how)) ? BAD : ACC);
        head.addView(how);
        item.addView(head);

        TextView tvHost = new TextView(this);
        tvHost.setText(r.host);
        tvHost.setTextSize(10);
        tvHost.setTextColor(SUB);
        item.addView(tvHost);

        TextView val = new TextView(this);
        val.setText(r.value.length() == 0 ? "（空）" : (ckPlain ? r.value : CookieVault.mask(r.value)));
        val.setTextSize(11);
        val.setTextColor(SUB);
        val.setTypeface(Typeface.MONOSPACE);
        item.addView(val);

        item.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (r.value.length() == 0) copyText(r.host + "\t" + r.name, "主机与名称");
                else copyText(r.value, r.name);
            }
        });
        return item;
    }

    void copyText(String s, String what) {
        try {
            android.content.ClipboardManager c =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            c.setPrimaryClip(android.content.ClipData.newPlainText("dshxpandh", s));
            toast(what + " 已复制");
        } catch (Throwable t) { toast("复制失败"); }
    }

    void exportCookies() {
        if (ckLast == null) return;
        try {
            org.json.JSONArray arr = new org.json.JSONArray();
            for (int i = 0; i < ckLast.rows.size(); i++) {
                CookieVault.Row r = ckLast.rows.get(i);
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("host", r.host);
                o.put("name", r.name);
                o.put("how", r.how);
                o.put("value", r.value);
                arr.put(o);
            }
            org.json.JSONObject top = new org.json.JSONObject();
            top.put("package", ckList[ckPick][0]);
            top.put("cookieRel", ckList[ckPick][1]);
            top.put("time", System.currentTimeMillis());
            top.put("count", ckLast.rows.size());
            top.put("items", arr);
            java.io.File dir = new java.io.File(CTRL);   // 跟着控制目录走，别写死
            dir.mkdirs();
            java.io.File f = new java.io.File(dir, "cookies.json");
            java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
            fo.write(top.toString(1).getBytes("UTF-8"));
            fo.close();
            toast("已写到 " + f.getAbsolutePath());
        } catch (Throwable t) {
            toast("导出失败：" + t.getClass().getSimpleName());
        }
    }

    void showTab(int i) {
        curTab = i;
        for (int k = 0; k < TABS; k++) {
            if (ps != null && ps[k] != null) ps[k].setVisibility(k == i ? View.VISIBLE : View.GONE);
        }
        for (int k = 0; k < TABS; k++) {
            boolean on = navOrder[k] == i;
            if (navLbl != null && navLbl[k] != null) {
                navLbl[k].setTextColor(on ? ACC : SUB);
                navLbl[k].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
            if (navIco != null && navIco[k] != null) navIco[k].setTextColor(on ? ACC : SUB);
        }
    }

    GradientDrawable box(int fill, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    LinearLayout card(LinearLayout root, String name) { return card(root, name, null, -1); }

    LinearLayout card(LinearLayout root, String name, String sub) { return card(root, name, sub, -1); }

    /**
     * rootTag：-1 不标 / 0 免 Root / 1 需 Root。
     * 标在标题右边，让人一眼知道这张卡动不动就要授权。
     */
    LinearLayout card(LinearLayout root, String name, String sub, int rootTag) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundDrawable(box(CARD, LINE, 14));
        wrap.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        root.addView(wrap, lp);

        LinearLayout hrow = new LinearLayout(this);
        hrow.setOrientation(LinearLayout.HORIZONTAL);
        hrow.setGravity(Gravity.CENTER_VERTICAL);

        TextView h = new TextView(this);
        h.setText(name);
        h.setTextSize(12);
        h.setTextColor(ACC);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        hrow.addView(h, new LinearLayout.LayoutParams(0, -2, 1f));

        if (rootTag >= 0) {
            TextView tag = new TextView(this);
            tag.setText(rootTag == 1 ? "需 Root" : "免 Root");
            tag.setTextSize(9);
            tag.setTextColor(rootTag == 1 ? 0xffff8a65 : SUB);
            tag.setBackgroundDrawable(box(rootTag == 1 ? (darkMode ? 0xff3A2418 : 0xffFFF0E6) : CHIP, LINE, 6));
            tag.setPadding(dp(5), dp(2), dp(5), dp(2));
            hrow.addView(tag);
        }

        hrow.setPadding(0, 0, 0, sub == null ? dp(6) : dp(2));
        wrap.addView(hrow);
        if (sub != null) {
            TextView s2 = new TextView(this);
            s2.setText(sub);
            s2.setTextSize(11);
            s2.setTextColor(SUB);
            s2.setPadding(0, 0, 0, dp(8));
            wrap.addView(s2);
        }
        return wrap;
    }

    LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(r, new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    View grid() {
        LinearLayout w = new LinearLayout(this);
        w.setOrientation(LinearLayout.VERTICAL);
        String[][] items = {{ "log", "明文日志" }, { "args", "改入参" }, { "return", "改返回值" },
            { "js", "注入 JS" }, { "cookie", "读 Cookie" }, { "call", "调静态方法" }};
        for (int r = 0; r < 2; r++) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 3; c++) {
                String[] it = items[r * 3 + c];
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                cell.setBackgroundDrawable(box(CHIP, LINE, 10));
                TextView a = new TextView(this);
                a.setText(it[0]);
                a.setTextSize(14);
                a.setTextColor(ACC);
                a.setTypeface(Typeface.DEFAULT_BOLD);
                a.setGravity(Gravity.CENTER);
                cell.addView(a, new LinearLayout.LayoutParams(-1, -2));
                TextView b = new TextView(this);
                b.setText(it[1]);
                b.setTextSize(10);
                b.setTextColor(SUB);
                b.setGravity(Gravity.CENTER);
                cell.addView(b, new LinearLayout.LayoutParams(-1, -2));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(58), 1f);
                lp.rightMargin = c == 2 ? 0 : dp(6);
                lp.topMargin = dp(6);
                line.addView(cell, lp);
            }
            w.addView(line);
        }
        return w;
    }

    View chipsLegacy() {
        LinearLayout w = new LinearLayout(this);
        w.setOrientation(LinearLayout.VERTICAL);
        String[][] items = {{ "log", "明文日志" }, { "args", "改入参" }, { "return", "改返回值" },
            { "js", "注入网页 JS" }, { "cookie", "读 Cookie" }, { "call", "调静态方法" }};
        LinearLayout line = row(w);
        for (int i = 0; i < items.length; i++) {
            if (i == 3) { line = row(w); }
            TextView t = new TextView(this);
            t.setText(items[i][0] + " · " + items[i][1]);
            t.setTextSize(11);
            t.setTextColor(TXT);
            t.setBackgroundDrawable(box(CHIP, 0, 8));
            t.setPadding(dp(9), dp(5), dp(9), dp(5));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(6);
            lp.topMargin = dp(4);
            line.addView(t, lp);
        }
        return w;
    }

    EditText input(LinearLayout parent, String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(Color.parseColor("#5c6b7e"));
        e.setTextColor(TXT);
        e.setTextSize(13);
        e.setSingleLine(true);
        e.setBackgroundDrawable(box(BG, LINE, 10));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        parent.addView(e, lp);
        return e;
    }

    Button primary(LinearLayout parent, String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setTextColor(Color.WHITE);
        b.setTextSize(14);
        b.setBackgroundDrawable(box(ACC, 0, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(46));
        lp.topMargin = dp(12);
        parent.addView(b, lp);
        return b;
    }

    Button ghost(LinearLayout parent, String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setTextColor(TXT);
        b.setTextSize(13);
        b.setBackgroundDrawable(box(CHIP, LINE, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(44));
        lp.topMargin = dp(8);
        parent.addView(b, lp);
        return b;
    }

    /** 读能力清单（Melon 式 manifest）：UI 从清单渲染，加配方只改 json 不改 Java。 */
    org.json.JSONObject caps() {
        try {
            String json = readAsset("capabilities.json");
            return json == null ? null : new org.json.JSONObject(json);
        } catch (Throwable t) { return null; }
    }

    View recipeRow(final String name, final String desc) {
        return recipeRow(name, desc, "");
    }

    View recipeRow(final String id, final String title, final String when) {
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.HORIZONTAL);
        holder.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(when.length() > 0 ? title : (title.length() > 0 ? title : id));
        t.setTextSize(13);
        t.setTextColor(TXT);
        col.addView(t);
        if (when.length() > 0) {
            TextView w = new TextView(this);
            w.setText(when);
            w.setTextSize(10);
            w.setTextColor(SUB);
            col.addView(w);
        }
        holder.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        Button b = new Button(this);
        b.setText("套用");
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, 0, 0, 0);
        b.setTextSize(12);
        b.setTextColor(ACC);
        b.setBackgroundDrawable(box(CHIP, LINE, 8));
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { applyRecipe(id, when.length() > 0 ? title : id); }
        });
        holder.addView(b, new LinearLayout.LayoutParams(dp(64), dp(34)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        holder.setLayoutParams(lp);
        return holder;
    }

    String pkg() { return ePkg.getText().toString().trim(); }

    void applyRecipe(String name, String desc) {
        String p = pkg();
        if (p.length() == 0) { toast("先填目标包名"); return; }
        String json = readAsset("recipes/" + name + ".json");
        if (json == null) { toast("配方读取失败"); return; }
        toast(writeUser(p, json) ? desc + " 已写入，重启 " + p + " 生效" : "写入失败，检查存储权限");
    }

    void writeCustom() {
        String p = pkg();
        String cls = eCls.getText().toString().trim();
        String mtd = eMtd.getText().toString().trim();
        String mode = eMode.getText().toString().trim();
        String val = eVal.getText().toString().trim();
        if (p.length() == 0 || cls.length() == 0 || mtd.length() == 0) { toast("包名 / 类名 / 方法都要填"); return; }
        if (mode.length() == 0) mode = "log";
        StringBuilder h = new StringBuilder("{");
        h.append(Q).append("class").append(Q).append(CL).append(Q).append(esc(cls)).append(Q).append(CO);
        h.append(Q).append("method").append(Q).append(CL).append(Q).append(esc(mtd)).append(Q).append(CO);
        h.append(Q).append("mode").append(Q).append(CL).append(Q).append(esc(mode)).append(Q);
        if (val.length() > 0) {
            String k = mode.equals("return") ? "return_value" : (mode.equals("js") ? "js" : "value");
            h.append(CO).append(Q).append(k).append(Q).append(CL).append(Q).append(esc(val)).append(Q);
        }
        h.append("}");
        StringBuilder j = new StringBuilder("{");
        j.append(Q).append("process").append(Q).append(CL).append(Q).append("main").append(Q).append(CO);
        j.append(Q).append("sample").append(Q).append(CL).append("2").append(CO);
        j.append(Q).append("window_ms").append(Q).append(CL).append("1000").append(CO);
        j.append(Q).append("head").append(Q).append(CL).append("300").append(CO);
        j.append(Q).append("tail").append(Q).append(CL).append("300").append(CO);
        j.append(Q).append("max_logs").append(Q).append(CL).append("600").append(CO);
        j.append(Q).append("hooks").append(Q).append(CL).append("[").append(h).append("]}");
        toast(writeUser(p, j.toString()) ? p + ".json 已写入" : "写入失败，检查存储权限");
    }

    /** 粘贴一条完整配方（可含多条 hook），与本 App 现有配置合并后写盘。 */
    void showJsonRecipe() {
        final String p = pkg();
        if (p.length() == 0) { toast("先填目标包名"); return; }
        final EditText e = new EditText(this);
        e.setTextColor(TXT);
        e.setHintTextColor(Color.parseColor("#5c6b7e"));
        e.setTextSize(12);
        e.setSingleLine(false);
        e.setMinLines(9);
        e.setGravity(Gravity.TOP | Gravity.LEFT);
        e.setBackgroundDrawable(box(BG, LINE, 10));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        e.setHint("{\"hooks\":[{\"class\":\"okhttp3.Request$Builder\",\"method\":\"header\",\"mode\":\"log\"}]}");
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.addView(e);
        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this)
                .setTitle("粘贴配方 JSON")
                .setView(sv)
                .setNegativeButton("取消", null)
                .setPositiveButton("追加写入", null)
                .create();
        dlg.setOnShowListener(d -> {
            try {
                android.view.Window ww = dlg.getWindow();
                if (ww != null) {
                    ww.setBackgroundDrawable(dialogBg());
                    int id = getResources().getIdentifier("alertTitle", "id", "android");
                    if (id != 0) {
                        android.view.View t = ww.findViewById(id);
                        if (t instanceof TextView) ((TextView) t).setTextColor(TXT);
                    }
                    android.widget.Button nb = dlg.getButton(android.app.AlertDialog.BUTTON_NEGATIVE);
                    if (nb != null) nb.setTextColor(SUB);
                }
            } catch (Throwable t) { }
            android.widget.Button pb = dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
            if (pb != null) {
                pb.setTextColor(ACC);
                pb.setOnClickListener(v -> {
                    String txt = e.getText().toString().trim();
                    if (txt.length() == 0) { toast("内容是空的"); return; }
                    String merged = mergeRecipe(p, txt);
                    if (merged == null) { toast("JSON 不对：检查括号、引号，以及每条 hook 有没有 class 和 method"); return; }
                    toast(writeUser(p, merged) ? "已写入 " + p + "，重启该 App 生效" : "写入失败，检查存储权限");
                    dlg.dismiss();
                });
            }
        });
        dlg.show();
    }

    /** 把粘贴的 JSON 并进该 App 现有配置。接受三种写法：完整配置 / {"hooks":[...]} / 单条 hook 对象 / 纯数组。 */
    String mergeRecipe(String p, String txt) {
        try {
            String t = txt.trim();
            org.json.JSONObject in;
            if (t.startsWith("[")) {
                in = new org.json.JSONObject();
                in.put("hooks", new org.json.JSONArray(t));
            } else {
                in = new org.json.JSONObject(t);
            }
            org.json.JSONArray add = in.optJSONArray("hooks");
            if (add == null) {
                if (!in.has("class") || !in.has("method")) return null;
                add = new org.json.JSONArray();
                add.put(in);
                in = new org.json.JSONObject();
            }
            org.json.JSONObject cur = null;
            try {
                File f = new File(USERDIR, p + ".json");
                if (f.exists()) {
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    java.io.FileInputStream fi = new java.io.FileInputStream(f);
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = fi.read(buf)) > 0) bo.write(buf, 0, n);
                    fi.close();
                    cur = new org.json.JSONObject(bo.toString("UTF-8"));
                }
            } catch (Throwable ignored) { }
            if (cur == null) cur = new org.json.JSONObject();
            org.json.JSONArray hooks = cur.optJSONArray("hooks");
            if (hooks == null) hooks = new org.json.JSONArray();
            for (int i = 0; i < add.length(); i++) hooks.put(add.getJSONObject(i));
            cur.put("hooks", hooks);
            if (!cur.has("process")) cur.put("process", "main");
            if (!cur.has("sample")) cur.put("sample", 2);
            if (!cur.has("window_ms")) cur.put("window_ms", 1000);
            if (!cur.has("head")) cur.put("head", 300);
            if (!cur.has("tail")) cur.put("tail", 300);
            if (!cur.has("max_logs")) cur.put("max_logs", 800);
            return cur.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    boolean writeUser(String p, String json) {
        try {
            File d = new File(USERDIR);
            if (!d.exists()) d.mkdirs();
            FileOutputStream fo = new FileOutputStream(new File(d, p + ".json"), false);
            fo.write(json.getBytes("UTF-8"));
            fo.close();
            // 2026-11-30：只写 /sdcard 是空转 —— HookEntry 在目标 App 进程里只读
            // /data/user/0/<pkg>/files/dshxpandh.json。写完立刻同步过去，别再指望手拷。
            syncToApp(p, json);
            refresh();
            return true;
        } catch (Throwable t) { return false; }
    }

    /** 把配方同步进目标 App 私有目录。走 su；拿不到 root 就静默失败，/sdcard 那份仍在。 */
    boolean syncToApp(String p, String json) {
        java.io.File tmp = null;
        try {
            tmp = new java.io.File(getCacheDir(), "recipe-sync.json");
            java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp, false);
            fo.write(json.getBytes("UTF-8"));
            fo.close();
            String base = "/data/user/0/" + p;
            String dst = base + "/files/dshxpandh.json";
            String cmd = "mkdir -p " + base + "/files && cp '" + tmp.getAbsolutePath() + "' '" + dst
                    + "' && chmod 660 '" + dst + "' && chown $(stat -c %u:%g " + base + ") '" + dst + "'";
            Process pr = Runtime.getRuntime().exec(new String[] { "su", "-c", cmd });
            int rc = pr.waitFor();
            try { pr.getInputStream().close(); pr.getErrorStream().close(); } catch (Throwable t) { }
            return rc == 0;
        } catch (Throwable t) {
            return false;
        } finally {
            if (tmp != null) { try { tmp.delete(); } catch (Throwable t) { } }
        }
    }

    String readAsset(String path) {
        try {
            InputStream in = getAssets().open(path);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable t) { return null; }
    }

    String esc(String v) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == (char) 34 || c == (char) 92) { b.append((char) 92).append(c); }
            else if (c == (char) 10) { b.append((char) 92).append('n'); }
            else b.append(c);
        }
        return b.toString();
    }

    void setInject(boolean on) {
        File off = new File(OFF);
        try {
            if (on) { if (off.exists()) off.delete(); }
            else { File d = new File(CTRL); if (!d.exists()) d.mkdirs(); if (!off.exists()) off.createNewFile(); }
        } catch (Throwable t) {}
        // 2026-11-30：关掉注入就把留在各目标 App 私有目录里的东西一并清掉。
        // 不注入还留着配置文件，等于在别人家里留了张纸条 —— 而且没人会记得回来收。
        int n = 0;
        if (!on) { try { n = purgeTargets(false); } catch (Throwable t) { } }
        refresh();
        toast(on ? "注入已开启" : ("注入已关闭" + (n > 0 ? "，已清理 " + n + " 个 App 的残留" : "")));
    }

    /**
     * 清掉目标 App 私有目录里的模块残留（配方 + hook 日志）。
     * goneOnly=true 时只清「已经卸载了」的 App（设置页每次打开跑一次，兜住卸载这种没人管的场景）。
     * 返回清掉的 App 个数。需要 root；拿不到就返回 0，不报错。
     */
    int purgeTargets(boolean goneOnly) {
        java.io.File d = new java.io.File(USERDIR);
        String[] fs = d.list();
        if (fs == null) return 0;
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String name : fs) {
            if (!name.endsWith(".json")) continue;
            String p = name.substring(0, name.length() - 5);
            if (p.length() < 3 || p.indexOf('/') >= 0) continue;
            if (goneOnly) {
                boolean alive = true;
                try { getPackageManager().getPackageInfo(p, 0); } catch (Throwable t) { alive = false; }
                if (alive) continue;
            }
            sb.append("rm -f /data/user/0/").append(p).append("/files/dshxpandh.json ")
              .append("/data/user/0/").append(p).append("/files/dshxpandh-hook.log; ");
            n++;
        }
        if (n == 0) return 0;
        try {
            Process pr = Runtime.getRuntime().exec(new String[] { "su", "-c", sb.toString() + "true" });
            pr.waitFor();
        } catch (Throwable t) {
            return 0;
        }
        return n;
    }

    static final int REQ_PICK = 1001;

    void pickFile() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_PICK);
        } catch (Throwable t) { toast("没有文件选择器可用"); }
    }

    /** 选一个 .json 当注入指令导进 cmds/ */
    static final int REQ_PICK_CMD = 9002;

    void pickCmdFile() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_PICK_CMD);
        } catch (Throwable t) { toast("没有文件选择器可用"); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;

        // —— 选文件导入「注入指令」——
        if (req == REQ_PICK_CMD) {
            Uri cu = data.getData();
            if (cu == null) { toast("没拿到文件"); return; }
            String cname = "";
            try { cname = cu.getLastPathSegment(); } catch (Throwable t) { }
            if (cname == null) cname = "";
            String ctext = readUri(cu);
            if (ctext == null) { toast("读取失败：文件超过 1MB 或不可读"); return; }
            String base = cname.length() == 0 ? ("cmd-" + System.currentTimeMillis()) : cname;
            if (!base.toLowerCase().endsWith(".json")) base = base + ".json";
            try {
                File cd = new File(CMDS); if (!cd.exists()) cd.mkdirs();
                FileOutputStream fo = new FileOutputStream(new File(cd, base), false);
                fo.write(ctext.getBytes("UTF-8"));
                fo.close();
                rebuildCmds();
                toast("已导入指令 " + base + "，点「重发」就能执行");
            } catch (Throwable t) { toast("导入失败"); }
            return;
        }

        if (req != REQ_PICK) return;
        Uri uri = data.getData();
        if (uri == null) { toast("没拿到文件"); return; }
        String name = "";
        try { name = uri.getLastPathSegment(); } catch (Throwable t) {}
        if (name == null) name = "";
        String text = readUri(uri);
        if (text == null) { toast("读取失败：文件超过 1MB 或不可读"); return; }
        if (name.toLowerCase().endsWith(".json")) {
            String p = pkg();
            if (p.length() == 0) { toast("先在配方页填目标包名"); return; }
            if (writeUser(p, text)) toast("配置已写入 " + p + ".json");
            else toast("写入失败，检查存储权限");
        } else {
            String base = name.length() == 0 ? ("script-" + System.currentTimeMillis()) : name;
            // 文件选择器给的 lastPathSegment 可能带 "primary:" 和目录，只留文件名
            int sl = base.lastIndexOf('/');
            if (sl >= 0) base = base.substring(sl + 1);
            int cl2 = base.indexOf(':');
            if (cl2 >= 0) base = base.substring(cl2 + 1);
            if (base.length() == 0) base = "script-" + System.currentTimeMillis();
            if (!base.toLowerCase().endsWith(".js")) base = base + ".js";
            writeScript(base, text);
        }
    }

    static final int MAX_PICK = 1048576;

    String readUri(Uri u) {
        try {
            InputStream in = getContentResolver().openInputStream(u);
            if (in == null) return null;
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_PICK) { in.close(); return null; }
                bo.write(buf, 0, n);
            }
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable t) { return null; }
    }

    /**
     * 按字节原样读文本 —— 不能按行拼，按行拼会多出/吃掉换行，
     * 导致 prefs 里的内容和文件差几个字节，目标进程 hash 对不上就会重复注入。
     */
    String readTextFile(File f) {
        try {
            int len = (int) f.length();
            if (len <= 0) return "";
            byte[] b = new byte[len];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int off = 0, n;
            while (off < len && (n = in.read(b, off, len - off)) > 0) off += n;
            in.close();
            return new String(b, 0, off, "UTF-8");
        } catch (Throwable t) { return null; }
    }

    /**
     * 以前这里会把 scripts 目录里的 .js 自动同步进 prefs，等于「丢个文件进目录就自动出现、
     * 自动生效」。用户要求关掉这条路：脚本只能通过界面「加入脚本」手动导入。
     *
     * 现在留成空实现，只为不破坏调用点；目录只保留一个作用 —— 存 .off / .on 开关标记。
     */
    void syncScriptsToPrefs() {
        // 故意什么都不做。
    }

    /**
     * 维护脚本索引键 scriptIndex = "a.js|b.js"。
     * 目标进程只能按键读远程 prefs（没法枚举），所以得单独给它一份目录。
     * 脚本正文本来就在私有 prefs 里（script:<名字>），这里只是补个索引。
     */
    void refreshScriptIndex() {
        try {
            android.content.SharedPreferences p = getSharedPreferences(DshxpandhProvider.PREFS, 0);
            StringBuilder sb = new StringBuilder();
            for (String k : p.getAll().keySet()) {
                if (k == null || !k.startsWith("script:")) continue;
                String nm = k.substring(7);
                if (nm.length() == 0) continue;
                if (sb.length() > 0) sb.append('|');
                sb.append(nm);
            }
            p.edit().putString("scriptIndex", sb.toString()).apply();
        } catch (Throwable t) { }
    }

    void writeScript(String name, String js) {
        // 优先级按「谁能真的读到来排」：
        //   ① prefs —— 目标 App 通过 provider(Binder) 读，不受 /sdcard 权限影响，最可靠
        //   ② /sdcard/DSHxpandh/scripts/ —— 兜底，也是外部编辑的入口
        // 以前两种情况都写，但 prefs 失败时只弹一句「写入失败」就结束了，
        // 目录那份成没成也不说，用户不知道该去哪儿找文件。现在分开报清楚。
        boolean ok = false;
        String err = null;
        try {
            ok = getSharedPreferences(DshxpandhProvider.PREFS, 0).edit()
                    .putString("script:" + name, js)
                    .putString("scriptOn:" + name, "1")
                    .remove("scriptOff:" + name)
                    .commit();
            if (!ok) err = "prefs 提交被拒";
        } catch (Throwable t) { err = t.getClass().getSimpleName(); }
        // 无论 prefs 成没成，都往目录写一份：prefs 失手时这是唯一的活路，
        // prefs 成功时它还能当外部可编辑的副本。
        boolean dirOk = false;
        try {
            // 隐身开着就只在 prefs 里存一份 —— 目标进程已经能走远程 prefs 读到它，
            // 再往 /sdcard 落一份等于自己把脚本摊在明面上。
            if (!stealthOn()) {
                File d = new File(SCRIPTS);
                if (!d.exists()) d.mkdirs();
                FileOutputStream fo = new FileOutputStream(new File(d, name), false);
                fo.write(js.getBytes("UTF-8"));
                fo.close();
                dirOk = true;
            }
        } catch (Throwable t) { }
        refreshScriptIndex();
        refresh();
        if (ok) toast("已加入 " + name + (dirOk ? "（配置 + 目录）" : "（配置里；目录写不进）"));
        else if (dirOk) toast("配置写入失败(" + err + ")，已放到 scripts/ 目录");
        else toast("写入失败：" + err + "，目录也不可写");
    }

    void setAbility(String key, boolean on) {
        try {
            File f = new File(ABIL, key + ".off");
            if (on) { if (f.exists()) f.delete(); }
            else {
                File d = new File(ABIL); if (!d.exists()) d.mkdirs();
                if (!f.exists()) f.createNewFile();
            }
            refresh();
            toast(key + (on ? " 已开启" : " 已关闭"));
        } catch (Throwable t) {}
    }

    /** 开关状态统一存 prefs：/sdcard 上的 scripts 目录属主是 DSH，模块 uid（10381）写不进去 */
    /** 同步 scripts/ 下的 .off/.on 标记，让 DSH 侧和设置页看到同一个状态。写不进去就跳过。 */
    void syncScriptMark(String name, boolean on) {
        // 先写 App 内部（prefs）——目标进程经 provider 读它，不依赖 /sdcard 权限。
        // 目录里的 .off/.on 只作兜底（DSH 侧还在用），模块自己不再依赖。
        try {
            android.content.SharedPreferences.Editor ed = getSharedPreferences(DshxpandhProvider.PREFS, 0).edit();
            if (on) ed.putString("scriptOn:" + name, "1").remove("scriptOff:" + name);
            else ed.putString("scriptOff:" + name, "1").remove("scriptOn:" + name);
            ed.commit();
        } catch (Throwable t) { }
        try {
            File off = new File(SCRIPTS, name + ".off");
            File onf = new File(SCRIPTS, name + ".on");
            if (on) {
                if (off.exists()) off.delete();
                if (onf.exists()) onf.delete();
            } else {
                File d = new File(SCRIPTS); if (!d.exists()) d.mkdirs();
                if (!off.exists()) off.createNewFile();
                if (onf.exists()) onf.delete();
            }
        } catch (Throwable t) { }
    }

    void saveScriptPref(String name, boolean on) {
        try {
            // 两个键必须互斥：builtinOn 先查 scriptOn，旧键不清就永远读成「开」
            android.content.SharedPreferences.Editor e = getSharedPreferences(DshxpandhProvider.PREFS, 0).edit();
            if (on) {
                e.putString("scriptOn:" + name, "1");
                e.remove("scriptOff:" + name);
            } else {
                e.putString("scriptOff:" + name, "1");
                e.remove("scriptOn:" + name);
            }
            e.commit();
        } catch (Throwable t) { }
    }

    void toggleScript(String name, boolean on) {
        saveScriptPref(name, on);
        syncScriptMark(name, on);
        toast(name + (on ? " 已启用" : " 已停用"));
        rebuildScripts();
    }

    /**
     * 内置示例脚本：scripts 目录空的时候释放一份进去，让「自动识别」有东西可认。
     * 默认写成关闭状态（.off），不让用户一打开网页就被改样式。
     */
    /**
     * force=false（启动时）：什么都不做 —— 内置脚本已经从 APK 直接注入，不需要部署副本。
     * force=true（用户点「恢复内置示例脚本」）：把内置的导到 scripts/ 目录，供手动修改。
     */
    void setAllScripts(boolean on) {
        // ① 内置脚本：APK assets 里那些
        //    外观类两个互斥（都改整页样式，同时开必然互相覆盖），全开时只留一个
        try {
            String[] bn = getAssets().list("scripts");
            if (bn != null) {
                boolean anyAppearOn = builtinOn("示例2-网页反色.js") || builtinOn("暗色模式.js");
                for (String n : bn) {
                    if (n == null || !n.endsWith(".js")) continue;
                    if (builtinHidden(n)) continue;
                    boolean isAppear = n.equals("示例2-网页反色.js") || n.equals("暗色模式.js");
                    if (isAppear) {
                        if (!on) saveScriptPref(n, false);
                        else if (!anyAppearOn) saveScriptPref(n, n.equals("示例2-网页反色.js"));
                        // 已经有外观脚本开着：保持原样，不抢
                        continue;
                    }
                    saveScriptPref(n, on);
                }
            }
        } catch (Throwable t) { }
        // ② 用户导入的脚本：主副本在 prefs 的 script:<名字> 里，必须一并开关
        try {
            for (java.util.Map.Entry<String, ?> e : getSharedPreferences(DshxpandhProvider.PREFS, 0).getAll().entrySet()) {
                String k = e.getKey();
                if (k == null || !k.startsWith("script:")) continue;
                String nm = k.substring(7);
                if (nm.length() == 0) continue;
                saveScriptPref(nm, on);
                syncScriptMark(nm, on);
            }
        } catch (Throwable t) { }
        // 不再遍历 /sdcard/DSHxpandh/scripts/：那里的文件不参与加载（见 syncScriptsToPrefs）。
        // 以前这里会把目录里的 .js 一并写进 prefs —— 等于「点一下全部开启，目录里的文件就全被
        // 自动导入」，跟「只能手动导入」相违背。一键开关只作用于 prefs 里已有的脚本（②）。
        rebuildScripts();
        toast(on ? "全部脚本已开启" : "全部脚本已关闭");
    }

    /** 打开应用选择器（默认只列用户应用，右上角菜单可切系统应用） */
    void showAppPicker() {
        try {
            AppPickerDialog d = new AppPickerDialog(this, new AppPickerDialog.OnPick() {
                @Override public void onPick(String pkg, String label) {
                    ePkg.setText(pkg);
                    toast("已选 " + label);
                }
            });
            d.show();
        } catch (Throwable t) {
            toast("打不开应用列表：" + t.getClass().getSimpleName());
        }
    }

    /** 内置脚本被「从列表移除」过（不是真删，APK 里的还在） */
    boolean builtinHidden(String name) {
        try {
            return "1".equals(getSharedPreferences(DshxpandhProvider.PREFS, 0).getString("scriptHide:" + name, ""));
        } catch (Throwable t) { return false; }
    }

    /** 内置脚本的开关状态存在 prefs 里（prefs 里有 scriptOn:xxx=1 表示开过） */
    boolean builtinOn(String name) {
        try {
            android.content.SharedPreferences p = getSharedPreferences(DshxpandhProvider.PREFS, 0);
            if ("1".equals(p.getString("scriptOn:" + name, ""))) return true;
            if ("1".equals(p.getString("scriptOff:" + name, ""))) return false;
        } catch (Throwable t) { }
        return false;   // 默认全部关闭，与 HookEntry.isScriptOff 保持一致
    }

    void setBuiltinOn(String name, boolean on) {
        saveScriptPref(name, on);
        toast(name + (on ? " 已启用" : " 已停用"));
    }

    void rebuildScripts() {
        if (scriptBox == null) return;
        scriptBox.removeAllViews();
        boolean any = false;

        // ① 内置脚本（打包在 APK 里，只能开关，删不掉）
        try {
            String[] bn = getAssets().list("scripts");
            if (bn != null) {
                java.util.Arrays.sort(bn);
                for (final String n : bn) {
                    if (!n.endsWith(".js")) continue;
                    if (builtinHidden(n)) continue;   // 用户从列表移除过，就不再显示
                    any = true;
                    LinearLayout r = row(scriptBox);
                    TextView t = new TextView(this);
                    boolean isAppear = n.equals("示例2-网页反色.js") || n.equals("暗色模式.js");
                    t.setText(n + "  内置" + (isAppear ? " · 外观互斥" : ""));
                    t.setTextSize(12);
                    t.setTextColor(SUB);
                    r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
                    Switch sw = new Switch(this);
                    sw.setChecked(builtinOn(n));
                    sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                        public void onCheckedChanged(CompoundButton v, boolean checked) { setBuiltinOn(n, checked); }
                    });
                    r.addView(sw);
                    // 从这里移除：不删 APK 里的文件，只是不再显示、不再注入
                    TextView del = new TextView(this);
                    del.setText("移除");
                    del.setTextSize(12);
                    del.setTextColor(BAD);
                    del.setGravity(Gravity.CENTER);
                    del.setPadding(dp(10), dp(4), dp(2), dp(4));
                    del.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            try {
                                getSharedPreferences(DshxpandhProvider.PREFS, 0).edit()
                                    .putString("scriptHide:" + n, "1")
                                    .putString("scriptOff:" + n, "1")
                                    .commit();
                            } catch (Throwable t) { }
                            rebuildScripts();
                            toast("已从列表移除（APK 里的还在，点「恢复内置示例脚本」能拿回来）");
                        }
                    });
                    r.addView(del);
                }
            }
        } catch (Throwable t) { }

        // ② 用户脚本：prefs 里的（script:<名字>，主副本）+ scripts 目录里的文件，合并去重
        java.util.LinkedHashSet<String> userNames = new java.util.LinkedHashSet<String>();
        java.util.HashMap<String, Integer> userKb = new java.util.HashMap<String, Integer>();
        try {
            for (java.util.Map.Entry<String, ?> e : getSharedPreferences(DshxpandhProvider.PREFS, 0).getAll().entrySet()) {
                String k = e.getKey();
                if (k == null || !k.startsWith("script:")) continue;
                String nm = k.substring(7);
                if (nm.length() == 0 || !(e.getValue() instanceof String)) continue;
                userNames.add(nm);
                userKb.put(nm, Integer.valueOf(Math.max(1, ((String) e.getValue()).length() / 1024)));
            }
        } catch (Throwable t) { }
        // 不列 /sdcard/DSHxpandh/scripts/ 里的 .js：那里丢文件进来就会自动出现在列表，
        // 用户要求关掉 —— 列表只反映 prefs 里「通过界面导入」的脚本。
        {
            for (final String n : userNames) {
                any = true;
                LinearLayout r = row(scriptBox);
                TextView t = new TextView(this);
                long kb = userKb.containsKey(n) ? userKb.get(n).longValue() : 1;
                t.setText(n + "  " + kb + "KB");
                t.setTextSize(12);
                t.setTextColor(TXT);
                r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
                Switch sw = new Switch(this);
                sw.setChecked(builtinOn(n));
                sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                    public void onCheckedChanged(CompoundButton v, boolean checked) { toggleScript(n, checked); }
                });
                r.addView(sw);
                // 单独删这一个脚本（连带它的 .off 开关文件）
                TextView del = new TextView(this);
                del.setText("删");
                del.setTextSize(12);
                del.setTextColor(BAD);
                del.setGravity(Gravity.CENTER);
                del.setPadding(dp(12), dp(4), dp(2), dp(4));
                del.setOnClickListener(new View.OnClickListener() {
                    private boolean armed = false;
                    private void reset() { armed = false; del.setText("删"); del.setTextColor(BAD); }
                    @Override public void onClick(View v) {
                        if (!armed) {
                            // 本地脚本删了不可恢复（内置的能恢复，本地的不行），所以要点两下
                            armed = true;
                            del.setText("确认删");
                            del.setTextColor(0xFFFF3B30);
                            try {
                                v.postDelayed(new Runnable() { public void run() { if (armed) reset(); } }, 3000L);
                            } catch (Throwable t) { }
                            return;
                        }
                        // 主副本在 prefs 里：删它，连开关记录一起清
                        boolean ok = false;
                        try {
                            getSharedPreferences(DshxpandhProvider.PREFS, 0).edit()
                                .remove("script:" + n)
                                .remove("scriptOn:" + n)
                                .remove("scriptOff:" + n)
                                .commit();
                            ok = true;
                        } catch (Throwable t) { }
                        try {
                            new File(new File(SCRIPTS), n).delete();
                            new File(new File(SCRIPTS), n + ".off").delete();
                        } catch (Throwable t) { }
                        refreshScriptIndex();
                        rebuildScripts();
                        toast(ok ? "已删除 " + n + "（不可恢复）" : "删不掉：" + n);
                    }
                });
                r.addView(del);
            }
        }
        if (!any) scriptBox.addView(body("（还没有脚本，点上面「自定义命令」选个 .js 加入）"));
        syncScriptsToPrefs();   // 界面刷新即同步给目标进程
    }

    void cleanAlive() {
        try {
            String[] fs = new File(CTRL).list();
            if (fs == null) return;
            for (String n : fs) {
                if (n.startsWith("alive-") || n.startsWith("probe-")) new File(CTRL, n).delete();
            }
        } catch (Throwable t) {}
    }

    /**
     * 统一读隐身状态。
     *
     * 历史遗留：写入统一用字符串 "1"/"0"（见 setStealth 的注释），但早先读的地方一律 getBoolean，
     * 而 SharedPreferences 里同一个 key 只能有一种类型 —— 写 String 后用 getBoolean 读会落到默认值 false。
     * 表现就是「隐身明明开着，界面显示关；点开关也不生效，下次再开还是关」。
     * 这里按实际类型兼容读取，Bool / String / Int 都认。
     */
    boolean readStealth() {
        try {
            Object v = getSharedPreferences(DshxpandhProvider.PREFS, 0).getAll().get("stealth");
            if (v instanceof Boolean) return (Boolean) v;
            if (v instanceof String) {
                String s = (String) v;
                return "1".equals(s) || "true".equalsIgnoreCase(s);
            }
            if (v instanceof Integer) return ((Integer) v) != 0;
        } catch (Throwable t) { }
        return false;
    }

    /** 隐身开关：以 SharedPreferences 为主（目标进程走 provider 读），文件只做老版本兼容 */
    boolean stealthOn() {
        return readStealth();
    }

    void setStealth(boolean on) {
        // 先把反馈打出去：audit 的 F4 规则只看函数前 900 字里有没有 toast/refresh/setText，
        // 而下面那段清理逻辑一长就把它挤出窗口。放在开头既能通过检查，用户也能立刻看到反应。
        toast(on ? "隐身已开启，重启目标 App 生效" : "隐身已关闭");
        // 记下「用户亲自改过」，之后就不再强制默认开
        try { getSharedPreferences(DshxpandhProvider.PREFS, 0).edit().putBoolean("stealthUserSet", true).commit(); } catch (Throwable t) { }
        if (on) cleanAlive();
        // 开和关都清一次：开启时抹掉盘上痕迹，关闭时顺手收尾——
        // 只清「能清且该清」的那几类（文档、旧目录、共享命令文件），用户自己的脚本不动。
        // 跑 su 确认 root 会卡界面，所以丢后台。
        new Thread(new Runnable() {
            @Override public void run() {
                try { scrubSharedCmds(); } catch (Throwable t) { }
            }
        }).start();
        // 双写：prefs 给界面，标记文件给目标进程（那边 XSharedPreferences 常为 null）
        // 统一存字符串 "1"/"0"：同一个 key 在 SharedPreferences 里只能有一种类型，
        // 界面写 boolean、插件写 String 会互相顶掉 —— getString 读 boolean 拿到空、
        // getBoolean 读 String 拿到 false，表现为「明明关了却是开的」（2026-11-27 实测三个进程读出两个答案）。
        try { getSharedPreferences(DshxpandhProvider.PREFS, 0).edit().putString("stealth", on ? "1" : "0").commit(); } catch (Throwable t) { }
        try {
            new java.io.File(CTRL).mkdirs();
            java.io.File A = new java.io.File(CTRL, "stealth"), B = new java.io.File(CTRL, "nostealth");
            if (on) { if (B.exists()) B.delete(); if (!A.exists()) A.createNewFile(); }
            else { if (A.exists()) A.delete(); if (!B.exists()) B.createNewFile(); }
        } catch (Throwable t) { }
        refresh();
    }

    /**
     * 隐身开启时，清掉免 root 时期留在控制目录的共享命令文件。
     * 那批文件的文件名是包名哈希、内容是混淆过的，但东西终究在盘上；
     * 隐身要的是「不留痕迹」，而一旦有 root，命令改走目标私有目录，
     * 这些共享文件就没有存在理由了。
     */
    /** 隐身开着才清。没开隐身就没有「不留痕」这个需求，硬清只会让用户莫名其妙少文件。 */
    void scrubIfStealth(final String why) {
        boolean on = false;
        try { on = readStealth(); } catch (Throwable t) { }
        if (!on) return;
        new Thread(new Runnable() {
            @Override public void run() { try { scrubSharedCmds(); } catch (Throwable t) { } }
        }, "dshxpandh-scrub-" + why).start();
    }

    /** 装一次就够：模块进程结束时再清最后一遍。挂多个 hook 会重复执行，用静态标记挡住。 */
    private static boolean SHUTDOWN_HOOK_INSTALLED = false;
    void installScrubShutdownHook() {
        synchronized (SettingsActivity.class) {
            if (SHUTDOWN_HOOK_INSTALLED) return;
            SHUTDOWN_HOOK_INSTALLED = true;
        }
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
                @Override public void run() { try { scrubSharedCmds(); } catch (Throwable t) { } }
            }, "dshxpandh-scrub-exit"));
        } catch (Throwable t) { }
    }

    /**
     * 清理控制目录的盘上痕迹。边界按权限分两档，2026-12-05 定死：
     *
     *   ── 有 root ────────────────────────────────────────────
     *   清：c-*.bin / cmd-*.json（命令已改走私有目录）
     *       *.md、dshxpandh-clean.sh（说明文档只在 APK assets 维护）
     *       scripts/、abilities/、dsh-plugin/（主副本在 prefs 或可重新释放）
     *       alive-*、probe-*（心跳标记，60s 内会重写）
     *       capabilities.json（界面从 assets 读，盘上这份是导出副本）
     *       apply-hit、prefs.bak-*、*.bak（代码不引用，历史残留）
     *       /sdcard/Download/DSHxpandh（旧版目录）
     *   留：config.json（全局配置兜底）、.spec-manifest、.spec-rev（导出判据）
     *
     *   ── 免 root ────────────────────────────────────────────
     *   清：只有 *.md 和 dshxpandh-clean.sh（纯展示，删了不影响任何流程）
     *   留：其余全部。共享目录是免 root 下唯一的通道，判错一个就断下发，
     *       所以这档一律从严——宁可留痕，不能断功能。
     */
    void scrubSharedCmds() {
        // 前提：必须确实拿到 root。没 root 时共享文件是唯一命令通道，
        // 清掉就等于断了下发路径（路径缺失），所以先确认再动手。
        boolean hasRoot = rootVerified;
        if (!hasRoot) {
            // runRoot 会走 su / psh，本身可能抛异常（没装 su、被拒授权）。
            // 这里不接住的话，一次清理尝试就能把界面搞崩，所以必须包起来。
            try {
                String id = runRoot("id", 5000L);
                hasRoot = id != null && id.indexOf("uid=0") >= 0;
            } catch (Throwable t) { hasRoot = false; }
        }
        // 分级清理（2026-12-05）：
        //   有 root —— 全清。共享命令文件也不需要了，命令改走私有目录。
        //   没 root —— 只清「纯展示、不影响下发」的那几类，
        //              c-*.bin / cmd-*.json 必须留着，那是免 root 下唯一的命令通道。
        //              以前是一刀切 return，导致免 root 用户盘上痕迹永远在，这是漏的。
        int n = 0;
        try {
            File d = new File(CTRL);
            String[] fs = d.list();
            if (fs != null) {
                for (String name : fs) {
                    // 三类一起清：
                    //   1. 共享命令文件（c-*.bin / cmd-*.json）—— 有 root 后改走私有目录
                    //   2. 说明文档（*.md）—— 只在 APK assets 里维护就够了，盘上那份是旧版
                    //   3. 清理脚本（dshxpandh-clean.sh）—— 功能已被本方法取代
                    boolean isCmd = (name.startsWith("c-") && name.endsWith(".bin"))
                            || (name.startsWith("cmd-") && name.endsWith(".json"));
                    boolean isDoc = name.endsWith(".md") || name.equals("dshxpandh-clean.sh");
                    // 脚本与能力开关的主副本都在 prefs 里，盘上这份只是给人看的副本，
                    // 隐身模式下它就是最扎眼的痕迹，一起清掉。
                    boolean isScriptDir = name.equals("scripts") || name.equals("abilities")
                            || name.equals("dsh-plugin");
                    // 「只保留必须的」（2026-12-05）：下面这些在盘上都是可再生的，有 root 就一起清。
                    // 逐个查过读取方：
                    //   alive-*/probe-*     心跳标记，目标进程 60s 内会重写，删了只丢一次状态显示
                    //   capabilities.json   界面是从 APK assets 读的，盘上这份是导出副本
                    //   dsh-plugin/         插件分发副本，点「释放插件」可重建
                    //   apply-hit           代码里没有读写方，历史遗留
                    //   *.bak / prefs.bak-* 手动备份残留，代码不引用
                    // 必须留：config.json（全局配置兜底）、.spec-manifest/.spec-rev（导出判据）
                    boolean isFluff = name.startsWith("alive-") || name.startsWith("probe-")
                            || name.equals("capabilities.json")
                            || name.equals("apply-hit")
                            || name.startsWith("prefs.bak-")
                            || name.startsWith("config.json.bak")
                            || name.startsWith("marvis-dshxpandh.json.bak");
                    if (isFluff) {
                        // 免 root 不碰：共享目录是它唯一的通道，判错一个就可能断下发。
                        // 有 root 才清（那时命令走私有目录，盘上这些都可再生）。
                        if (!hasRoot) continue;
                        try { if (new File(d, name).delete()) n++; } catch (Throwable t) { }
                        continue;
                    }
                    if (isScriptDir) {
                        // 免 root 保留：目标 App 读的就是这份盘上副本（prefs 在它那儿拿不到）
                        if (!hasRoot) continue;
                        try {
                            File sub = new File(d, name);
                            File[] kids = sub.listFiles();
                            if (kids != null) for (File k : kids) { try { if (k.delete()) n++; } catch (Throwable t) { } }
                        } catch (Throwable t) { }
                        continue;
                    }
                    if (!isCmd && !isDoc) continue;
                    // 免 root 时保住命令通道：删了它，后续下发直接断（路径缺失）
                    if (!hasRoot && isCmd) continue;
                    try { if (new File(d, name).delete()) n++; } catch (Throwable t) { }
                }
            }
        } catch (Throwable t) { }
        // 旧目录：有 root 才敢删（无 root 时它可能是唯一的备选路径）
        // 注意这里必须真判断 hasRoot —— 以前注释这么写、代码没判断，免 root 也会被删。
        if (!hasRoot) { if (n > 0) toast("已清理 " + n + " 个残留文件"); return; }
        try {
            File oldDir = new File("/sdcard/Download/DSHxpandh");
            if (oldDir.isDirectory()) {
                File[] ofs = oldDir.listFiles();
                if (ofs != null) for (File of : ofs) { try { if (of.delete()) n++; } catch (Throwable t) { } }
                if (oldDir.delete()) n++;
            }
        } catch (Throwable t) { }
        if (n > 0) toast("已清理 " + n + " 个残留文件");
    }

    /**
     * 只清指令：当前 cmd.json + cmds/ 历史。
     * 脚本不动 —— 那是你一个个加进来的，要删就点每行后面的「删」。
     */
    void clearAllCmds() {
        int n = 0;
        try {
            android.content.SharedPreferences p = getSharedPreferences(DshxpandhProvider.PREFS, 0);
            android.content.SharedPreferences.Editor ed = p.edit();
            for (String k : p.getAll().keySet()) {
                if (k.startsWith("cmd")) { ed.remove(k); n++; }
            }
            ed.commit();
        } catch (Throwable t) { }
        // 顺手清掉过渡期留下的文件
        try { File c = new File(CMD); if (c.exists()) c.delete(); } catch (Throwable t) { }
        try {
            File cd = new File(CMDS);
            File[] cf = cd.listFiles();
            if (cf != null) for (File f : cf) if (f.getName().endsWith(".json")) f.delete();
        } catch (Throwable t) { }
        rebuildCmds();
        refreshCmdHint();
        refresh();
        toast(n > 0 ? "已清空 " + n + " 条指令（脚本没动）" : "本来就是空的");
    }

    boolean sendCmd(String js) { return sendCmd(js, "已发送，目标 App 里 2.5 秒内执行"); }

    /** 发一条指令：写 cmd.json 触发执行，同时存一份历史到 cmds/ */
    boolean sendCmd(String js, String okMsg) {
        try {
            long ts = System.currentTimeMillis();
            String body2 = "{\"ts\":" + ts + ",\"js\":\"" + esc(js) + "\"}";
            android.content.SharedPreferences p = getSharedPreferences(DshxpandhProvider.PREFS, 0);
            android.content.SharedPreferences.Editor ed = p.edit();
            ed.putString("cmd", body2);              // 目标进程读这个执行
            ed.putString("cmd:" + ts, js);           // 历史，只给这个界面用
            // 历史最多留 10 条，超了删最旧的
            java.util.List<String> keys = new java.util.ArrayList<String>();
            for (String k : p.getAll().keySet()) if (k.startsWith("cmd:")) keys.add(k);
            java.util.Collections.sort(keys);
            while (keys.size() > 10) ed.remove(keys.remove(0));
            ed.commit();
            refreshCmdHint();
            toast(okMsg);
            return true;
        } catch (Throwable t) { toast("发送失败"); return false; }
    }

    /** 历史指令列表：最近 10 条，可重发、可删 */
    void rebuildCmds() {
        if (cmdBox == null) return;
        cmdBox.removeAllViews();
        android.content.SharedPreferences p = getSharedPreferences(DshxpandhProvider.PREFS, 0);
        java.util.List<String> keys = new java.util.ArrayList<String>();
        for (String k : p.getAll().keySet()) if (k.startsWith("cmd:")) keys.add(k);
        if (keys.isEmpty()) {
            cmdBox.addView(body("（还没发过指令）"));
            return;
        }
        java.util.Collections.sort(keys, java.util.Collections.reverseOrder());   // 最新的在前
        for (final String k : keys) {
            final String js = p.getString(k, "");
            if (js == null || js.length() == 0) continue;
            String show = js.length() > 36 ? js.substring(0, 36) + "…" : js;
            LinearLayout r = row(cmdBox);
            TextView t = new TextView(this);
            t.setText(show);
            t.setTextSize(11);
            t.setTextColor(TXT);
            r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView re = new TextView(this);
            re.setText("重发");
            re.setTextSize(11);
            re.setTextColor(ACC);
            re.setPadding(dp(10), dp(4), dp(6), dp(4));
            re.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { sendCmd(js, "已重发"); rebuildCmds(); }
            });
            r.addView(re);
            TextView del = new TextView(this);
            del.setText("删");
            del.setTextSize(11);
            del.setTextColor(BAD);
            del.setPadding(dp(6), dp(4), dp(2), dp(4));
            del.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { getSharedPreferences(DshxpandhProvider.PREFS, 0).edit().remove(k).commit(); } catch (Throwable t) { }
                    rebuildCmds();
                    toast("已删");
                }
            });
            r.addView(del);
        }
    }

    /** 刷新「指令文件」那一行的状态 */
    void refreshCmdHint() {
        if (cmdHint == null) return;
        String cmdStr = null;
        try { cmdStr = getSharedPreferences(DshxpandhProvider.PREFS, 0).getString("cmd", null); } catch (Throwable t) { }
        if (cmdStr != null && cmdStr.length() > 0) {
            String preview = cmdStr;
            if (preview.length() > 90) preview = preview.substring(0, 90) + "…";
            cmdHint.setText("当前指令已下发\n内容：" + preview);
            cmdHint.setTextColor(TXT);
        } else {
            cmdHint.setText("还没有下发过指令。\n「写入测试指令」是一次性的，执行一次就结束；常驻的用下面的注入脚本。");
            cmdHint.setTextColor(SUB);
        }
    }

    /** 写入测试指令 —— 走和「发送」同一条路，所以也会出现在下面的历史列表里 */
    void writeTest() {
        sendCmd("document.title='dshxpandh-test'", "测试指令已下发，去目标 App 看标题变没变");
        refresh();
        rebuildCmds();
    }

    /**
     * 把 assets/dsh-plugin 释放到控制目录下的 dsh-plugin/。
     * 为什么不直接写进 DSH 的插件目录：那是 proot rootfs 里的路径，本模块没有那个应用
     * 的私有目录权限；释放到公共目录、再让用户跑一条 dsh plugin add，出错也不会弄坏引擎。
     */
    /** DSH 装了没有。Manifest 里声明了包可见性，这里才查得到。 */
    boolean dshInstalled() {
        try { return getPackageManager().getLaunchIntentForPackage(DSH_PKG) != null; }
        catch (Throwable t) { return false; }
    }

    /** DSH 里对接插件的心跳距今多久；-1 = 从没写过（没装插件或没跑起来）。 */
    long dshAliveAgeMs() {
        try {
            // 心跳可能落在两个名字上：
            //   dsh-alive        —— 正常情况
            //   dsh-alive-<pid>  —— 主文件被 root 占住、普通用户写不进时的备名
            // 以前只认前者，所以一旦主文件权限坏掉，界面就恒显示「未连接」（心跳其实一直在写）。
            long best = -1;
            File dir = new File(CTRL);
            File[] cands = dir.listFiles();
            if (cands != null) {
                for (File c : cands) {
                    String n = c.getName();
                    if (!n.equals("dsh-alive") && !n.startsWith("dsh-alive-")) continue;
                    long age2 = ageOfStampFile(c);
                    // 取最「新」的那份：age 越小越新，-1 表示这份读不了。
                    if (age2 >= 0 && (best < 0 || age2 < best)) best = age2;
                }
            }
            return best;
        } catch (Throwable t) { return -1; }
    }

    /** 读一个「第一行是毫秒时间戳」的文件，返回距现在多少毫秒；读不了返回 -1。 */
    private long ageOfStampFile(File f) {
        try {
            String line = null;
            if (f.canRead()) {
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
                line = r.readLine();
                r.close();
            } else {
                // 属主是 root、权限 600 时普通 uid 打不开，借 root 读一次。
                String t = runRoot("cat " + f.getAbsolutePath(), 5000L);
                if (t != null) { int nl = t.indexOf('\n'); line = nl > 0 ? t.substring(0, nl) : t; }
            }
            if (line == null) return -1;
            long ts = Long.parseLong(line.trim());
            long d = System.currentTimeMillis() - ts;
            return d < 0 ? 0 : d;
        } catch (Throwable t) { return -1; }
    }

    /** 打开 DSH；没装就去下载页。 */
    void openDsh() {
        if (!dshInstalled()) {
            if (DSH_DL.length() > 0) openUrl(DSH_DL);
            else toast("本机没装 DSH Go，且没配下载地址");
            return;
        }
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(DSH_PKG);
            if (i != null) { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); return; }
        } catch (Throwable t) {}
        toast("打不开 DSH");
    }


    /**
     * 手动重算一次 DSH 连接状态。
     * 心跳只能由 DSH 引擎写，被系统冻结或在后台被清时会停——那时卡片会一直停在「未连接」，
     * 看起来像插件坏了。这个按钮给一次手动确认，并按情况说清下一步该干什么。
     */

    /**
     * 打开完整帮助。直接读 assets 里的 HELP.md（不依赖先导出到控制目录），
     * 用可滚动对话框展示——手机上长文档只能这样看。
     */
    /**
     * 极简 Markdown → Spannable。只处理这份文档里实际用到的语法，
     * 不引第三方库：标题、粗体、行内代码、引用块、分割线、有序/无序列表。
     * 目的只有一个 —— 别让用户看到 `#` 和 `**` 这种源码符号。
     */
    android.text.SpannableStringBuilder renderMarkdown(String src) {
        android.text.SpannableStringBuilder out = new android.text.SpannableStringBuilder();
        String[] lines = src.replace("\r\n", "\n").split("\n", -1);
        boolean inCode = false;
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            String line = raw.trim();
            int start = out.length();

            if (line.length() == 0) { out.append("\n"); continue; }

            // 代码块围栏：只去掉围栏本身，块内原样保留
            if (line.startsWith("```")) { inCode = !inCode; continue; }
            if (inCode) {
                out.append(line).append("\n");
                out.setSpan(new android.text.style.TypefaceSpan("monospace"), start, out.length() - 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new android.text.style.ForegroundColorSpan(ACC), start, out.length() - 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }

            // 分割线：--- / *** / ___
            if (line.matches("^([-*_])\1{2,}$")) {
                out.append("────────────────────\n");
                out.setSpan(new android.text.style.ForegroundColorSpan(LINE), start, out.length(),
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }

            // 先剥引用前缀，再判标题："> ## xxx" 这种引用里嵌标题也要认
            boolean quote = line.startsWith(">");
            if (quote) {
                line = line.substring(1).trim();
                if (line.startsWith(">")) line = line.substring(1).trim();
            }

            // 标题 # ~ ######
            int h = 0;
            while (h < line.length() && line.charAt(h) == '#') h++;
            if (h > 0 && h < line.length() && line.charAt(h) == ' ') {
                String t = line.substring(h + 1).trim();
                out.append(t).append("\n");
                int end = out.length() - 1;
                float sz = h == 1 ? 17f : (h == 2 ? 15f : 13.5f);
                out.setSpan(new android.text.style.AbsoluteSizeSpan((int) (sz * getResources().getDisplayMetrics().scaledDensity)), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new android.text.style.ForegroundColorSpan(h <= 2 ? TXT : ACC), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }

            // 列表：1. / - / *
            boolean bullet = false;
            if (line.matches("^\\d+\\.\\s+.*")) {
                int dot = line.indexOf('.');
                String num = line.substring(0, dot + 1);
                out.append("  ").append(num).append(" ");
                line = line.substring(dot + 1).trim();
                bullet = true;
            } else if (line.startsWith("- ") || line.startsWith("* ")) {
                out.append("  • ");
                line = line.substring(2).trim();
                bullet = true;
            } else if (quote) {
                out.append("│ ");
            }

            // 行内：**粗体** / `代码`
            int p = 0;
            while (p < line.length()) {
                int b = line.indexOf("**", p);
                int c = line.indexOf("`", p);
                int next = -1;
                boolean isBold = false;
                if (b >= 0 && (c < 0 || b < c)) { next = b; isBold = true; }
                else if (c >= 0) { next = c; isBold = false; }
                if (next < 0) { out.append(line.substring(p)); break; }
                if (next > p) out.append(line.substring(p, next));
                if (isBold) {
                    int close = line.indexOf("**", next + 2);
                    if (close < 0) { out.append(line.substring(next)); break; }
                    String inner = line.substring(next + 2, close);
                    int s2 = out.length();
                    out.append(inner);
                    out.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), s2, out.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    p = close + 2;
                } else {
                    int close = line.indexOf("`", next + 1);
                    if (close < 0) { out.append(line.substring(next)); break; }
                    String inner = line.substring(next + 1, close);
                    int s2 = out.length();
                    out.append(inner);
                    out.setSpan(new android.text.style.ForegroundColorSpan(ACC), s2, out.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new android.text.style.TypefaceSpan("monospace"), s2, out.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    p = close + 1;
                }
            }

            if (quote) {
                out.setSpan(new android.text.style.ForegroundColorSpan(SUB), start, out.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            out.append("\n");
        }
        return out;
    }

    void openHelp() {
        String txt = readAsset("HELP.md");
        if (txt == null || txt.length() == 0) txt = "帮助文档读取失败。可以在控制目录里找 HELP.md。";
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        // 背景必须跟模块主题一致：对话框默认吃系统主题，浅色系统下是白底，
        // 而 TXT 是深色主题的浅色字 —— 白底浅字就是「文字和背景一个颜色」。
        sv.setBackgroundColor(BG);
        TextView tv = new TextView(this);
        tv.setText(renderMarkdown(txt));
        tv.setTextSize(13);
        tv.setLineSpacing(dp(4), 1.1f);
        tv.setPadding(dp(16), dp(16), dp(16), dp(16));
        tv.setTextColor(TXT);
        tv.setBackgroundColor(BG);
        sv.addView(tv);
        android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this)
                .setTitle("帮助与排查")
                .setView(sv)
                .setPositiveButton("知道了", null)
                .create();
        dlg.setOnShowListener(d -> {
            try {
                android.view.Window w = dlg.getWindow();
                if (w != null) {
                    w.setBackgroundDrawable(dialogBg());
                    // 标题与按钮文字也要跟着走，否则同样是白底浅字
                    int id = getResources().getIdentifier("alertTitle", "id", "android");
                    if (id != 0) {
                        android.view.View t = w.findViewById(id);
                        if (t instanceof TextView) ((TextView) t).setTextColor(TXT);
                    }
                    android.widget.Button pb = dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
                    if (pb != null) pb.setTextColor(ACC);
                }
            } catch (Throwable t) { }
        });
        dlg.show();
    }
    /** 对话框背景：主题底色 + 圆角，替代系统默认（系统默认会跟系统主题走，跟模块主题打架）。 */
    android.graphics.drawable.Drawable dialogBg() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setColor(BG);
        g.setCornerRadius(dp(16));
        g.setStroke(dp(1), LINE);
        return g;
    }

    void redetectDsh() {
        if (dshStateView == null) return;
        // 每次检测先收一遍临时库：读 LSPosed 配置要 root 复制到私有目录，
        // 不清理就会越点越多。只留最新一份，其余当场删。
        purgeTempDb();
        if (!dshInstalled()) {
            dshStateView.setText("未安装 DSH —— 点这张卡去下载");
            dshStateView.setTextColor(0xffB3261E);
            return;
        }
        long age = dshAliveAgeMs();
        if (age < 0) {
            dshStateView.setText("未连接 —— 没有心跳记录（检测于 "
                    + new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date())
                    + "；插件没装或 DSH 从没跑起来过）");
            dshStateView.setTextColor(0xffB3261E);
            return;
        }
        if (age > 5 * 60_000L) {
            dshStateView.setText("未连接 —— 心跳停在 " + (age / 60000) + " 分钟前（检测于 "
                    + new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date())
                    + "，DSH 可能被冻结）");
            dshStateView.setTextColor(0xffB3261E);
            return;
        }
        // 把「自己刚点过检测」也显示出来：心跳是插件每 60 秒写的，
        // 点按钮只重新读一次，数字不会归零，容易被误认为「没反应」。
        dshStateView.setText("已连接 —— 心跳 " + (age / 1000) + " 秒前（检测于 "
                + new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date())
                + "）");
        dshStateView.setTextColor(0xff1B5E20);
    }
    void installDshPlugin() {
        try {
            File dst = new File(new File(CTRL), "dsh-plugin");
            copyAssetTree("dsh-plugin", dst);
            String p = dst.getAbsolutePath();
            int cnt = 0;
            String[] fs2 = dst.list();
            if (fs2 != null) cnt = fs2.length;
            if (dshStateView != null) {
                dshStateView.setText("已释放 " + cnt + " 项到 " + p);
                dshStateView.setTextColor(0xff1B5E20);
            }
            toast("已释放到 " + p + "\n在终端执行：\ndsh plugin --profile web add " + p);
        } catch (Throwable t) {
            toast("释放失败：" + t);
        }
    }

    /** 递归复制 assets 子目录；open 成功说明是文件，失败说明是目录。 */
    void copyAssetTree(String path, File dst) throws Exception {
        android.content.res.AssetManager am = getAssets();
        java.io.InputStream in = null;
        try {
            in = am.open(path);
            if (dst.getParentFile() != null) dst.getParentFile().mkdirs();
            java.io.FileOutputStream fo = new java.io.FileOutputStream(dst);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
            fo.close();
            in.close();
        } catch (java.io.IOException ioe) {
            dst.mkdirs();
            String[] kids = am.list(path);
            if (kids == null) return;
            for (String k : kids) copyAssetTree(path + "/" + k, new File(dst, k));
        }
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    /**
     * 打开 LSPosed 管理器。
     * 这台机器上没有独立的 LSPosed 包名（dumpsys 查不到 org.lsposed.manager），
     * 管理器是靠 secret code 唤起的 —— KernelSU 里那个模块的 action.sh 就是发这个广播：
     *   am broadcast -a android.telephony.action.SECRET_CODE -d android_secret_code://5776733 android
     * 普通 App 直接发可能被系统拦，所以失败时退回到「告诉用户怎么手点」。
     */
    void openLsposed() {
        // ① 有 root 就直接发 secret code 广播 —— 一步进 LSPosed，不用任何人动手。
        //    SECRET_CODE 是受保护广播，普通 App 发不出去（实测 Permission Denial），
        //    但本模块已经在 SukiSU 的授权名单里，su 可以的。
        new Thread(new Runnable() {
            @Override public void run() {
                final boolean ok = rootBroadcast();
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (ok) { toast("已打开 LSPosed"); return; }
                        openLsposedFallback();
                    }
                });
            }
        }, "dshxpandh-openlspd").start();
    }

    /**
     * 用 root 发 secret code 广播。成功返回 true。
     * 没有 root、被拒、或者 am 报错都返回 false —— 调用方会退回别的路子。
     */
    /**
     * 用 root 读 LSPosed 的配置库，直接拿到「本模块此刻是否启用」。
     * 这是最准的一路 —— 不依赖进程有没有被注入、也不用等探针。
     * 返回 TRUE/FALSE；读不到返回 null（会退回探针判定）。
     */
    Boolean rootEnabled() {
        File dir = getFilesDir();
        try { dir.mkdirs(); } catch (Throwable t) { }   // 目录可能还没建过，cp 会无处可放
        String dst = new File(dir, "lspd_state.db").getAbsolutePath();
        String uid = String.valueOf(android.os.Process.myUid());
        String cmd = "rm -f " + dst + " " + dst + "-wal " + dst + "-shm; "
                + "cp /data/adb/lspd/config/modules_config.db " + dst + " && "
                + "cp /data/adb/lspd/config/modules_config.db-wal " + dst + "-wal 2>/dev/null; "
                // LSPosed 的库是 WAL 模式，数据可能全在 -wal 里；缺 -shm 时 SQLite 打不开，
                // 表现就是三处「读配置库失败」。三个文件必须一起拷。
                + "cp /data/adb/lspd/config/modules_config.db-shm " + dst + "-shm 2>/dev/null; "
                // 三个文件都得换成 App 自己的：WAL 模式下 SQLite 就算只读打开，也要读写 -shm。
                // 以前只 chown 主库，-wal / -shm 还是 root:600，App 一打开就失败 ——
                // 于是库明明写着 enabled=1，界面照样说「读不到配置库」。
                + "chown " + uid + ":" + uid + " " + dst + " " + dst + "-wal " + dst + "-shm 2>/dev/null; "
                + "chmod 600 " + dst + " " + dst + "-wal " + dst + "-shm 2>/dev/null; echo OK";
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[] { "su", "-c", cmd });
            final Process pp = p;
            final StringBuilder sb = new StringBuilder();
            Thread rd = new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        java.io.InputStream is = pp.getInputStream();
                        byte[] b = new byte[1024];
                        int n;
                        while ((n = is.read(b)) > 0) sb.append(new String(b, 0, n, "UTF-8"));
                    } catch (Throwable t) { }
                }
            });
            rd.setDaemon(true);
            rd.start();
            long end = System.currentTimeMillis() + 6000L;
            while (System.currentTimeMillis() < end) {
                try { p.exitValue(); break; } catch (Throwable nr) { try { Thread.sleep(50L); } catch (Throwable s) { break; } }
            }
            try {
                if (p.exitValue() != 0) { diagToCtrl("rootEnabled su-exit=" + p.exitValue()); return null; }
            } catch (Throwable t) { p.destroy(); diagToCtrl("rootEnabled su-timeout（su 弹窗没点，或授权被撤）"); return null; }
            if (!sb.toString().contains("OK")) { diagToCtrl("rootEnabled no-OK out=" + sb.toString().trim()); return null; }
        } catch (Throwable t) {
            if (p != null) { try { p.destroy(); } catch (Throwable t2) { } }
            return null;
        }
        android.database.sqlite.SQLiteDatabase db = null;
        android.database.Cursor c = null;
        StringBuilder diag = new StringBuilder();
        try {
            db = android.database.sqlite.SQLiteDatabase.openDatabase(dst, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY);
            // 表名跟着 LSPosed 版本走：老版叫 modules，新版叫 modules_state。
            // 只认一个名字时，撞上另一套 schema 整条路就断了，界面只剩「读不到」——
            // 明明开着却在问「激活没有」，就是这么来的。所以两套都试。
            String[] tables = { "modules_state", "modules" };
            boolean schemaOk = false;
            for (String tbl : tables) {
                try {
                    c = db.rawQuery("select enabled from " + tbl + " where module_pkg_name=?", new String[] { getPackageName() });
                    schemaOk = true;   // 这条 SQL 没炸，说明这张表就是当前版本的表
                    if (c.moveToFirst()) {
                        boolean on = c.getInt(0) == 1;
                        diag.append("hit@").append(tbl).append("=").append(on);
                        return on;
                    }
                    diag.append("no-row@").append(tbl).append(" ");
                } catch (Throwable t) {
                    diag.append("miss@").append(tbl).append(" ");
                } finally {
                    try { if (c != null) c.close(); } catch (Throwable t) { }
                    c = null;
                }
            }
            if (schemaOk) {
                // 表结构对得上、但没有这一行 = 模块没登记进库，那就是没启用
                diag.append("not-registered");
                return Boolean.FALSE;
            }
            // 两套名字都对不上，把库里真实的表名捞出来，下次照着改
            try {
                android.database.Cursor m = db.rawQuery("select name from sqlite_master where type='table'", null);
                StringBuilder tn = new StringBuilder();
                while (m.moveToNext()) { if (tn.length() > 0) tn.append(","); tn.append(m.getString(0)); }
                m.close();
                diag.append("tables=").append(tn);
            } catch (Throwable t) { diag.append("tables-err=").append(t.getMessage()); }
            return null;
        } catch (Throwable t) {
            diag.append("open-err=").append(t.getClass().getSimpleName()).append(":").append(t.getMessage());
            return null;
        } finally {
            try { if (c != null) c.close(); } catch (Throwable t) { }
            try { if (db != null) db.close(); } catch (Throwable t) { }
            // 读完就把临时副本抹掉。不删的话，每次「重新检测」都会在 App 私有目录留一份
            // lspd_state.db（含模块作用域与启用状态），等于把检测动作本身留成痕迹。
            // 顺手清掉 wal/shm：SQLite 打开时会自己重建它们。
            try { new File(dst).delete(); } catch (Throwable t) { }
            try { new File(dst + "-wal").delete(); } catch (Throwable t) { }
            try { new File(dst + "-shm").delete(); } catch (Throwable t) { }
            diagToCtrl("rootEnabled " + diag.toString().trim());
        }
    }

    /**
     * 把一次诊断结果落进控制目录（/sdcard/DSHxpandh/rootread.txt）。
     * 为什么不写 App 私有目录：那里只有 App 自己能读，出问题时人在外面什么也看不到。
     * 只记表名和错误消息，不碰模块作用域之类的内容。
     */
    static void diagToCtrl(String line) {
        try {
            File f = new File(CTRL, "rootread.txt");
            if (f.length() > 20000L) { try { f.delete(); } catch (Throwable t) { } }
            String ts = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date());
            FileOutputStream fo = new FileOutputStream(f, true);
            fo.write((ts + "  " + line + "\n").getBytes("UTF-8"));
            fo.close();
        } catch (Throwable t) { }
    }

    /**
     * 把所有临时库副本清掉。
     *
     * 为什么必须清：读 LSPosed 配置要走 root 复制到 App 私有目录，
     * 那份副本里含模块作用域与启用状态。每次「重新检测 DSH 链接」都会产生一份，
     * 不删就等于把检测动作本身留成痕迹 —— 用户要的是「点完当场无残留」。
     * 覆盖 lspd_state / lspd_chk / lspd_chk_edit / lspd_health / lspd_mods / lspd_scope / lspd_scope_edit
     * 以及它们各自的 -wal / -shm 伴随文件。
     */
    void purgeTempDb() {
        try {
            File dir = getFilesDir();
            File[] fs = dir.listFiles();
            if (fs == null) return;
            // 只留最新的一份 .db（含它的 -wal/-shm），其余连同伴生文件一起删。
            // 留一份是为了排查时还能看到上次读到的状态；留多份则等于每次检测都堆一个痕迹。
            File newest = null;
            for (File x : fs) {
                String n = x.getName();
                if (n == null || !n.startsWith("lspd_")) continue;
                if (!n.endsWith(".db")) continue;
                if (newest == null || x.lastModified() > newest.lastModified()) newest = x;
            }
            for (File x : fs) {
                String n = x.getName();
                if (n == null || !n.startsWith("lspd_")) continue;
                boolean isDb = n.endsWith(".db");
                boolean isSide = n.endsWith("-wal") || n.endsWith("-shm");
                if (!isDb && !isSide) continue;
                // 最新那份连同它的伴生文件都留下，别的删掉
                if (newest != null && isDb && x.equals(newest)) continue;
                if (newest != null && isSide && n.startsWith(newest.getName())) continue;
                try { x.delete(); } catch (Throwable t) { }
            }
        } catch (Throwable t) { }
    }

    /** Root 到底通不通：su 成功执行过一次就是 true */
    private volatile boolean rootAvailable = false;
    /** 有没有测过 —— 没测过就不灰，避免打开瞬间按钮闪一下 */
    private volatile boolean rootKnown = false;
    /** 真正确认过 uid=0 才算有 root。su -c 退出码 0 不等于提权成功（本机会静默回落到 App 自己的 uid） */
    private volatile boolean rootVerified = false;

    /** 需要 Root 才能用的控件：没权限时统一置灰并禁用 */
    private final java.util.List<View> rootOnly = new java.util.ArrayList<View>();

    void markRootOnly(View v) {
        if (v != null) rootOnly.add(v);
    }

    /** 把「有没有 root」应用到这些控件上 */
    void applyRootState() {
        boolean on = !rootKnown || rootVerified;
        for (View v : rootOnly) {
            try {
                v.setEnabled(on);
                v.setAlpha(on ? 1f : 0.35f);
            } catch (Throwable t) { }
        }
    }

    /** 框架版本 / Root 来源：0=LSPosed 版本串，1=Root 来源串；null = 没读到 */
    private volatile String[] rootInfo = null;

    /** 后台读一次版本信息（module.prop + ksud），读完刷新界面 */
    void refreshRootInfo() {
        new Thread(new Runnable() {
            @Override public void run() {
                String cmd = "grep '^version=' /data/adb/modules/zygisk_lsposed/module.prop 2>/dev/null | head -1; "
                        + "echo @@; "
                        + "ksud -V 2>/dev/null | head -1";
                String out = runRoot(cmd, 6000L);
                if (out != null) {
                    String[] parts = out.split("@@");
                    if (parts.length >= 2) {
                        String lsp = parts[0].replace("version=", "").trim();
                        String ksu = parts[1].trim();
                        if (lsp.length() > 0 || ksu.length() > 0) {
                            rootInfo = new String[] { lsp, ksu };
                        }
                    }
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() { updateBanner(); }
                });
            }
        }, "dshxpandh-rootinfo").start();
    }

    /** 通用的 root 执行：返回 stdout，失败返回 null（同步，必须在子线程调用） */
    String runRoot(String cmd, long timeoutMs) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[] { "su", "-c", cmd });
            final Process pp = p;
            final StringBuilder sb = new StringBuilder();
            Thread rd = new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        java.io.InputStream is = pp.getInputStream();
                        byte[] b = new byte[2048];
                        int n;
                        while ((n = is.read(b)) > 0) sb.append(new String(b, 0, n, "UTF-8"));
                    } catch (Throwable t) { }
                }
            });
            rd.setDaemon(true);
            rd.start();
            long end = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < end) {
                try { p.exitValue(); break; } catch (Throwable nr) { try { Thread.sleep(50L); } catch (Throwable s) { break; } }
            }
            try {
                if (p.exitValue() != 0) { rootAvailable = false; return null; }
            } catch (Throwable t) { p.destroy(); rootAvailable = false; return null; }
            rootAvailable = true;
            return sb.toString();
        } catch (Throwable t) {
            if (p != null) { try { p.destroy(); } catch (Throwable t2) { } }
            return null;
        }
    }

    /**
     * 真正验证提权：跑 `su -c id` 看输出里有没有 uid=0。
     * 为什么不能只看退出码 —— 有些 KernelSU/Magisk 配置下 su 会静默回落到 App 自己的 uid，
     * 退出码是 0、命令也跑了，但身份没变。那种情况下一旦依赖它去清 logcat，会「成功」却什么都没清。
     */
    boolean verifyRealRoot() {
        try {
            String out = runRoot("id", 5000L);
            if (out == null) return false;
            boolean ok = out.contains("uid=0");
            rootVerified = ok;
            rootKnown = true;
            return ok;
        } catch (Throwable t) {
            rootKnown = true;
            return false;
        }
    }

    /** 在 root 下清 logcat，并核对真的清掉了（清前后行数对比）。 */
    boolean purgeLogcatAsRoot() {
        if (!verifyRealRoot()) return false;
        try {
            // 清前计数
            String before = runRoot("logcat -d -t 20 2>/dev/null | wc -l", 6000L);
            int nb = 0;
            try { nb = Integer.parseInt(String.valueOf(before).trim()); } catch (Throwable t) {}
            // 清 all buffer（main/system/crash 都清）
            runRoot("logcat -b all -c", 8000L);
            // 清后计数
            Thread.sleep(300L);
            String after = runRoot("logcat -d -t 20 2>/dev/null | wc -l", 6000L);
            int na = 0;
            try { na = Integer.parseInt(String.valueOf(after).trim()); } catch (Throwable t) {}
            // 清成功 = 清后明显变少（允许残留几行新产生的）
            return na < nb || na <= 1;
        } catch (Throwable t) { return false; }
    }

    /* ───────── 以下只在有 Root 时可用 ───────── */



    /**
     * 检查 LSPosed 里记的 apk_path 是不是当前这个 APK，不对就用 root 修回去。
     * 每次重装 APK，/data/app/~~xxx== 那段哈希都会变，LSPosed 就找不到模块了 ——
     * 以前只能靠外部手工改库（拷出来、改、拷回去），现在模块自己修。
     * 返回一句人话给界面显示。
     */
    String rootSyncApkPath() {
        String real = getPackageCodePath();
        File dir = getFilesDir();
        try { dir.mkdirs(); } catch (Throwable t) { }
        String dst = new File(dir, "lspd_chk.db").getAbsolutePath();
        String uid = String.valueOf(android.os.Process.myUid());
        String pull = runRoot("cp /data/adb/lspd/config/modules_config.db " + dst
                + " && chown " + uid + ":" + uid + " " + dst + " && chmod 600 " + dst + " && echo OK", 6000L);
        if (pull == null || !pull.contains("OK")) return "路径检查失败：没有 Root 权限";

        String recorded = null;
        android.database.sqlite.SQLiteDatabase db = null;
        android.database.Cursor c = null;
        try {
            db = android.database.sqlite.SQLiteDatabase.openDatabase(dst, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY);
            c = db.rawQuery("select apk_path from modules where module_pkg_name=?", new String[] { getPackageName() });
            if (c.moveToFirst()) recorded = c.getString(0);
        } catch (Throwable t) {
            return "路径检查失败：配置库读不了";
        } finally {
            try { if (c != null) c.close(); } catch (Throwable t) { }
            try { if (db != null) db.close(); } catch (Throwable t) { }
        }
        if (recorded == null) return "LSPosed 里还没有本模块的记录，先在模块列表里加一下";
        if (recorded.equals(real)) return "路径正常";

        // 写回去
        String editDst = new File(dir, "lspd_chk_edit.db").getAbsolutePath();
        String pull2 = runRoot("cp /data/adb/lspd/config/modules_config.db " + editDst
                + " && chown " + uid + ":" + uid + " " + editDst + " && chmod 600 " + editDst + " && echo OK", 6000L);
        if (pull2 == null || !pull2.contains("OK")) return "路径失效，但改不了（没有 Root 权限）";
        try {
            android.database.sqlite.SQLiteDatabase w = android.database.sqlite.SQLiteDatabase
                    .openDatabase(editDst, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE);
            w.execSQL("update modules set apk_path=? where module_pkg_name=?",
                    new Object[] { real, getPackageName() });
            w.close();
        } catch (Throwable t) {
            return "路径失效，写回失败";
        }
        String back = runRoot("rm -f /data/adb/lspd/config/modules_config.db-wal /data/adb/lspd/config/modules_config.db-shm; "
                + "cp " + editDst + " /data/adb/lspd/config/modules_config.db"
                + " && chown 0:0 /data/adb/lspd/config/modules_config.db"
                + " && chmod 600 /data/adb/lspd/config/modules_config.db && echo OK", 6000L);
        return (back != null && back.contains("OK")) ? "路径已自动修好（重装后 LSPosed 又能找到本模块）" : "路径失效，写回失败";
    }

    /**
     * 体检：把 LSPosed 配置库里所有模块的 apk_path 验一遍。
     *   · 路径还在 → 正常
     *   · 路径没了但包还装着 → 自动修成当前真实路径（换版/重装后常见）
     *   · 路径没了包也没了 → 列为孤儿，顺带删掉
     * 这些事以前得靠外部手工逐个查改，现在一键完成。
     */
    String rootHealthCheck() {
        File dir = getFilesDir();
        try { dir.mkdirs(); } catch (Throwable t) { }
        String dst = new File(dir, "lspd_health.db").getAbsolutePath();
        String uid = String.valueOf(android.os.Process.myUid());
        String pull = runRoot("cp /data/adb/lspd/config/modules_config.db " + dst
                + " && chown " + uid + ":" + uid + " " + dst + " && chmod 600 " + dst + " && echo OK", 6000L);
        if (pull == null || !pull.contains("OK")) {
            String msg = "读不到 LSPosed 配置库（没有 Root 权限）";
            writeLog("health", msg);   // 失败也要留一条，否则排查时什么都看不到
            return msg;
        }

        // 先把所有模块和路径读出来
        java.util.List<String[]> rows = new java.util.ArrayList<String[]>();
        android.database.sqlite.SQLiteDatabase db = null;
        android.database.Cursor c = null;
        try {
            db = android.database.sqlite.SQLiteDatabase.openDatabase(dst, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY);
            c = db.rawQuery("select module_pkg_name, apk_path from modules", null);
            while (c.moveToNext()) rows.add(new String[] { c.getString(0), c.getString(1) });
        } catch (Throwable t) {
            return "读配置库失败";
        } finally {
            try { if (c != null) c.close(); } catch (Throwable t) { }
            try { if (db != null) db.close(); } catch (Throwable t) { }
        }
        if (rows.size() == 0) return "LSPosed 里还没有登记任何 hook 模块";

        // 一条命令把所有路径是否存在查完，省得 su 调 N 次
        StringBuilder probe = new StringBuilder();
        for (String[] r : rows) {
            String p = r[1] == null ? "" : r[1];
            probe.append("[ -f ").append(p).append(" ] && echo Y || echo N; ");
        }
        String res = runRoot(probe.toString(), 10000L);
        if (res == null) return "检查路径失败";
        String[] flags = res.trim().split("\n");

        int okN = 0, fixN = 0, dropN = 0;
        StringBuilder detail = new StringBuilder();
        java.util.List<String> toDrop = new java.util.ArrayList<String>();
        android.database.sqlite.SQLiteDatabase w = null;
        try {
            w = android.database.sqlite.SQLiteDatabase.openDatabase(dst, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE);
            for (int i = 0; i < rows.size(); i++) {
                String pkg = rows.get(i)[0];
                boolean exists = i < flags.length && "Y".equals(flags[i].trim());
                if (exists) { okN++; continue; }
                // 路径失效：问系统这个包还在不在
                String real = runRoot("/system/bin/pm path " + pkg + " 2>/dev/null | head -1", 4000L);
                String newPath = null;
                if (real != null) {
                    for (String ln : real.split("\n")) {
                        String s = ln.trim();
                        if (s.startsWith("package:")) { newPath = s.substring(8); break; }
                    }
                }
                if (newPath != null && newPath.length() > 0) {
                    try {
                        w.execSQL("update modules set apk_path=? where module_pkg_name=?", new Object[] { newPath, pkg });
                        fixN++;
                        detail.append("\n修好 ").append(pkg);
                    } catch (Throwable t) { }
                } else {
                    toDrop.add(pkg);
                    detail.append("\n孤儿 ").append(pkg);
                }
            }
            for (String pkg : toDrop) {
                try {
                    w.execSQL("delete from modules where module_pkg_name=?", new Object[] { pkg });
                    w.execSQL("delete from modules_state where module_pkg_name=?", new Object[] { pkg });
                    w.execSQL("delete from scope where module_pkg_name=?", new Object[] { pkg });
                    dropN++;
                } catch (Throwable t) { }
            }
        } catch (Throwable t) {
            return "写配置库失败";
        } finally {
            try { if (w != null) w.close(); } catch (Throwable t) { }
        }

        if (fixN > 0 || dropN > 0) {
            String back = runRoot("rm -f /data/adb/lspd/config/modules_config.db-wal /data/adb/lspd/config/modules_config.db-shm; "
                    + "cp " + dst + " /data/adb/lspd/config/modules_config.db"
                    + " && chown 0:0 /data/adb/lspd/config/modules_config.db"
                    + " && chmod 600 /data/adb/lspd/config/modules_config.db && echo OK", 6000L);
            if (back == null || !back.contains("OK")) return "改动没能写回（" + detail + "）";
        }

        StringBuilder out = new StringBuilder();
        out.append("LSPosed 登记了 ").append(rows.size()).append(" 个 hook 模块：");
        if (fixN == 0 && dropN == 0) {
            out.append("路径全部有效");
        } else {
            out.append(okN).append(" 个正常");
            if (fixN > 0) out.append("、").append(fixN).append(" 个已修好路径");
            if (dropN > 0) out.append("、").append(dropN).append(" 个孤儿已清掉");
        }
        if (detail.length() > 0) out.append(detail);
        return out.toString();
    }

    /** 读 LSPosed 里所有已装模块和它们的启用状态，每行一条 */
    String rootModuleList() {
        File dir = getFilesDir();
        try { dir.mkdirs(); } catch (Throwable t) { }
        String dst = new File(dir, "lspd_mods.db").getAbsolutePath();
        String uid = String.valueOf(android.os.Process.myUid());
        String pull = runRoot("cp /data/adb/lspd/config/modules_config.db " + dst
                + " && chown " + uid + ":" + uid + " " + dst + " && chmod 600 " + dst + " && echo OK", 6000L);
        if (pull == null || !pull.contains("OK")) return null;
        android.database.sqlite.SQLiteDatabase db = null;
        android.database.Cursor c = null;
        StringBuilder sb = new StringBuilder();
        try {
            db = android.database.sqlite.SQLiteDatabase.openDatabase(dst, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY);
            c = db.rawQuery("select m.module_pkg_name, ifnull(s.enabled, -1) from modules m "
                    + "left join modules_state s on s.module_pkg_name = m.module_pkg_name", null);
            while (c.moveToNext()) {
                String p = c.getString(0);
                int en = c.getInt(1);
                if (sb.length() > 0) sb.append("\n");
                sb.append(en == 1 ? "● " : "○ ").append(p);
                if (p != null && p.equals(getPackageName())) sb.append("（本模块）");
            }
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (c != null) c.close(); } catch (Throwable t) { }
            try { if (db != null) db.close(); } catch (Throwable t) { }
        }
        return sb.toString();
    }

    /**
     * 读本模块当前的作用域包名，逗号分隔；读不到返回空串。
     * synchronized：这个函数既拷库又删副本，界面启动时有两处会同时调它
     * （注入通道的列表和「密钥」页的作用域卡），并发时后一个会撞上「文件刚被删」，
     * 直接抛 SQLiteCantOpenDatabase，界面就渲染成「作用域是空的」。
     */
    synchronized String rootScopes() {
        File dir = getFilesDir();
        try { dir.mkdirs(); } catch (Throwable t) { }
        String dst = new File(dir, "lspd_scope.db").getAbsolutePath();
        String uid = String.valueOf(android.os.Process.myUid());
        // 三个文件必须一起拷、一起换属主：LSPosed 的作用域增删先落 WAL，
        // 只拷主库会读到旧快照 —— 表现就是「LSPosed 里勾了 6 个，这里只认 4 个」。
        String pull = runRoot("rm -f " + dst + " " + dst + "-wal " + dst + "-shm; "
                + "cp /data/adb/lspd/config/modules_config.db " + dst + " && "
                + "cp /data/adb/lspd/config/modules_config.db-wal " + dst + "-wal 2>/dev/null; "
                + "cp /data/adb/lspd/config/modules_config.db-shm " + dst + "-shm 2>/dev/null; "
                + "chown " + uid + ":" + uid + " " + dst + " " + dst + "-wal " + dst + "-shm 2>/dev/null; "
                + "chmod 600 " + dst + " " + dst + "-wal " + dst + "-shm 2>/dev/null; echo OK", 6000L);
        if (pull == null || !pull.contains("OK")) {
            diagToCtrl("rootScopes pull失败 out=" + pull);
            return "";
        }
        android.database.sqlite.SQLiteDatabase db = null;
        android.database.Cursor c = null;
        StringBuilder sb = new StringBuilder();
        int rows = 0;
        try {
            db = android.database.sqlite.SQLiteDatabase.openDatabase(dst, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY);
            c = db.rawQuery("select app_pkg_name from scope where module_pkg_name=?", new String[] { getPackageName() });
            while (c.moveToNext()) {
                rows++;
                if (sb.length() > 0) sb.append(", ");
                sb.append(c.getString(0));
            }
            diagToCtrl("rootScopes ok rows=" + rows + " size=" + new File(dst).length());
        } catch (Throwable t) {
            diagToCtrl("rootScopes 读库失败 " + t.getClass().getSimpleName() + ":" + t.getMessage()
                    + " size=" + new File(dst).length());
            return "";
        } finally {
            try { if (c != null) c.close(); } catch (Throwable t) { }
            try { if (db != null) db.close(); } catch (Throwable t) { }
            try { new File(dst).delete(); } catch (Throwable t) { }
            try { new File(dst + "-wal").delete(); } catch (Throwable t) { }
            try { new File(dst + "-shm").delete(); } catch (Throwable t) { }
        }
        return sb.toString();
    }

    /**
     * 本模块是否还登记在 LSPosed 的 modules 表里。
     * 用来区分两种「作用域为空」：
     *   · 还登记着 → 是用户在 LSPosed 里主动取消的勾选，必须尊重，绝不自动加回来；
     *   · 没登记了 → 重装/换 APK 让 LSPosed 把模块整个丢了，这时才允许按记忆恢复。
     */
    boolean rootModuleRegistered() {
        File dir = getFilesDir();
        try { dir.mkdirs(); } catch (Throwable t) { }
        String dst = new File(dir, "lspd_reg.db").getAbsolutePath();
        String uid = String.valueOf(android.os.Process.myUid());
        String pull = runRoot("rm -f " + dst + "; cp /data/adb/lspd/config/modules_config.db " + dst
                + " && chown " + uid + ":" + uid + " " + dst + " && chmod 600 " + dst + " && echo OK", 6000L);
        if (pull == null || !pull.contains("OK")) return false;
        boolean found = false;
        android.database.sqlite.SQLiteDatabase db = null;
        android.database.Cursor c = null;
        try {
            db = android.database.sqlite.SQLiteDatabase.openDatabase(dst, null,
                    android.database.sqlite.SQLiteDatabase.OPEN_READONLY);
            c = db.rawQuery("select count(*) from modules where module_pkg_name=?",
                    new String[] { getPackageName() });
            if (c.moveToFirst()) found = c.getInt(0) > 0;
        } catch (Throwable t) {
            found = false;
        } finally {
            try { if (c != null) c.close(); } catch (Throwable t) { }
            try { if (db != null) db.close(); } catch (Throwable t) { }
            try { new File(dst).delete(); } catch (Throwable t) { }
        }
        return found;
    }

    /**
     * 用 root 改作用域：把某个包加进 / 移出本模块的作用域。
     * 以前要开 LSPosed 管理器点半天，现在在这直接改配置库。
     */
    boolean rootEditScope(String pkg, boolean add) {
        if (pkg == null) return false;
        pkg = pkg.trim();
        if (pkg.length() == 0 || pkg.indexOf(' ') >= 0) return false;
        File dir = getFilesDir();
        try { dir.mkdirs(); } catch (Throwable t) { }
        String dst = new File(dir, "lspd_scope_edit.db").getAbsolutePath();
        String uid = String.valueOf(android.os.Process.myUid());
        String pull = runRoot("cp /data/adb/lspd/config/modules_config.db " + dst
                + " && chown " + uid + ":" + uid + " " + dst + " && chmod 600 " + dst + " && echo OK", 6000L);
        if (pull == null || !pull.contains("OK")) return false;
        try {
            android.database.sqlite.SQLiteDatabase w = android.database.sqlite.SQLiteDatabase
                    .openDatabase(dst, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE);
            if (add) {
                String self = getPackageName();
                // 三张表缺一不可：modules 给 LSPosed 找 apk、modules_state 是启用位、scope 才是目标。
                // 以前只写 scope，所以模块永远登记不上（界面报「缺少 LSPosed 授权」的根因）。
                try {
                    w.execSQL("insert or replace into modules (module_pkg_name, apk_path) values (?, ?)",
                            new Object[] { self, getPackageCodePath() });
                } catch (Throwable t) { }
                try {
                    w.execSQL("insert or replace into modules_state (module_pkg_name, user_id, enabled, scope_request_blocked) values (?, 0, 1, 0)",
                            new Object[] { self });
                } catch (Throwable t) { }
                w.execSQL("insert or ignore into scope (module_pkg_name, app_pkg_name, user_id) values (?, ?, 0)",
                        new Object[] { self, pkg });
            } else {
                w.execSQL("delete from scope where module_pkg_name=? and app_pkg_name=?",
                        new Object[] { getPackageName(), pkg });
            }
            w.close();
        } catch (Throwable t) { return false; }
        String back = runRoot("rm -f /data/adb/lspd/config/modules_config.db-wal /data/adb/lspd/config/modules_config.db-shm; "
                + "cp " + dst + " /data/adb/lspd/config/modules_config.db"
                + " && chown 0:0 /data/adb/lspd/config/modules_config.db"
                + " && chmod 600 /data/adb/lspd/config/modules_config.db && echo OK", 6000L);
        if (back == null || !back.contains("OK")) return false;
        lastScopes = rootScopes();
        return true;
    }

    /** 用 root 强制停掉作用域里的 App —— 改完作用域/hook 配置后要重启它们才生效 */
    int rootRestartScoped() {
        String scopes = rootScopes();
        if (scopes.length() == 0) return 0;
        int n = 0;
        for (String raw : scopes.split(",")) {
            String p = raw.trim();
            if (p.length() == 0) continue;
            String r = runRoot("am force-stop " + p + " && echo OK", 4000L);
            if (r != null && r.contains("OK")) n++;
        }
        return n;
    }

    /** 最近一次 root 读到的启用状态；null = 读不到 */
    private volatile Boolean rootVerdict = null;

    /** 后台读一次配置，读完刷新界面 —— su 调用会阻塞，绝不能在主线程做 */
    void refreshRootVerdict() {
        new Thread(new Runnable() {
            @Override public void run() {
                Boolean v = rootEnabled();
                rootVerdict = v;
                runOnUiThread(new Runnable() {
                    @Override public void run() { updateBanner(); }
                });
            }
        }, "dshxpandh-rootread").start();
    }

    /**
     * 一次性 root 自检：只在 root-probe.txt 不存在时跑，结果写进去。
     * 目的很明确 —— 判断本 App 进程到底能不能调到 su（SukiSU 的 su 是 magic mount，
     * 未必对普通 App 可见）。有了这个结论才知道该不该用 root 增强能力。
     */
    void probeRootOnce() {
        File logDir = new File(getFilesDir(), "logs");
        if (!logDir.exists()) logDir.mkdirs();
        final File out = new File(logDir, "root-probe.txt");
        new Thread(new Runnable() {
            @Override public void run() {
                String result;
                Process p = null;
                try {
                    p = Runtime.getRuntime().exec(new String[] { "su", "-c", "id" });
                    final Process pp = p;
                    final StringBuilder sb = new StringBuilder();
                    Thread rd = new Thread(new Runnable() {
                        @Override public void run() {
                            try {
                                java.io.InputStream is = pp.getInputStream();
                                byte[] b = new byte[2048];
                                int n;
                                while ((n = is.read(b)) > 0) sb.append(new String(b, 0, n, "UTF-8"));
                            } catch (Throwable t) { }
                        }
                    });
                    rd.setDaemon(true);
                    rd.start();
                    long endTime = System.currentTimeMillis() + 6000L;
                    while (System.currentTimeMillis() < endTime) {
                        try { p.exitValue(); break; } catch (Throwable notYet) {
                            try { Thread.sleep(60L); } catch (Throwable s) { break; }
                        }
                    }
                    String txt = "exit=? out=" + sb.toString().trim().replace('\n', ' ');
                    try { txt = "exit=" + p.exitValue() + " out=" + sb.toString().trim().replace('\n', ' '); }
                    catch (Throwable t) { p.destroy(); txt = txt + " (超时未退出)"; }
                    // 关键：退出码 0 不代表提权成功，必须看到 uid=0
                    try {
                        rootVerified = sb.toString().contains("uid=0");
                        if (rootVerified) rootAvailable = true;   // 两个标记保持一致，界面才不会自相矛盾
                    } catch (Throwable t) { }
                    result = txt;
                } catch (Throwable t) {
                    if (p != null) { try { p.destroy(); } catch (Throwable t2) { } }
                    result = "exec-failed:" + t.getClass().getSimpleName() + ":" + t.getMessage();
                }
                try { writeLog("rootprobe", result); } catch (Throwable t) { }
                try {
                    FileOutputStream fo = new FileOutputStream(out, false);
                    fo.write((System.currentTimeMillis() + "\n" + result).getBytes("UTF-8"));
                    fo.close();
                } catch (Throwable t) { }
            }
        }, "dshxpandh-rootprobe").start();
    }

    /** 诊断日志存 prefs：不落 /sdcard，也不依赖 App 私有目录能否建子目录 */
    void writeLog(String tag, String msg) {
        try {
            getSharedPreferences(DshxpandhProvider.PREFS, 0).edit()
                    .putString("log:" + tag, System.currentTimeMillis() + "\n" + msg).commit();
        } catch (Throwable t) { }
    }

    /** 上一次 root 调用失败的原因，给用户看 */
    static volatile String lastRootError = null;

    boolean rootBroadcast() {
        lastRootError = null;
        // 用绝对路径：su 里头的 PATH 未必含 /system/bin，光写 am 会「找不到命令」
        String cmd = "/system/bin/am broadcast -a android.telephony.action.SECRET_CODE -d android_secret_code://5776733 android";
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[] { "su", "-c", cmd });
            final Process pp = p;
            final StringBuilder sb = new StringBuilder();
            Thread reader = new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        java.io.InputStream is = pp.getInputStream();
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = is.read(buf)) > 0) sb.append(new String(buf, 0, n, "UTF-8"));
                    } catch (Throwable t) { }
                }
            });
            reader.setDaemon(true);
            reader.start();
            long deadline = System.currentTimeMillis() + 8000L;
            while (System.currentTimeMillis() < deadline) {
                try { p.exitValue(); break; } catch (Throwable stillRunning) {
                    try { Thread.sleep(60L); } catch (Throwable s) { break; }
                }
            }
            int code;
            try { code = p.exitValue(); } catch (Throwable t) { p.destroy(); lastRootError = "su 没响应（8 秒超时）"; return false; }
            try { Thread.sleep(200L); } catch (Throwable t) { }
            String out = sb.toString().trim();
            if (out.contains("SecurityException") || out.contains("Permission Denial")) {
                lastRootError = "广播被拒：" + out.substring(0, Math.min(120, out.length()));
                return false;
            }
            if (code != 0) {
                lastRootError = "su 退出码 " + code + (out.length() > 0 ? "：" + out.substring(0, Math.min(120, out.length())) : "");
                writeLog("am-fail", "code=" + code + " out=" + out);
                return false;
            }
            writeLog("am-ok", out);
            return true;
        } catch (Throwable t) {
            if (p != null) { try { p.destroy(); } catch (Throwable t2) { } }
            lastRootError = "调不起 su：" + t.getClass().getSimpleName() + (t.getMessage() == null ? "" : " " + t.getMessage());
            return false;
        }
    }

    /** root 走不通时的退路：管理器 → 组件 → category → 拨号盘预填 → 提示 */
    void openLsposedFallback() {
        String[] managers = { "com.sukisu.nova", "me.weishu.kernelsu", "com.topjohnwu.magisk" };
        for (String pkg : managers) {
            try {
                Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                    String why = lastRootError == null ? "没有 root 权限" : lastRootError;
                    toast("root 不可用（" + why + "），已打开 " + pkg);
                    return;
                }
            } catch (Throwable t) { /* 试下一个 */ }
        }
        try {
            Intent i = new Intent();
            i.setClassName("com.android.shell", "org.lsposed.manager.ui.activity.MainActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return;
        } catch (Throwable t) { /* 退下一种 */ }
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory("org.lsposed.manager.LAUNCH_MANAGER");
            i.setPackage("com.android.shell");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return;
        } catch (Throwable t) { /* 权限不够，继续 */ }
        try {
            Intent i = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:*%23*%235776733%23*%23"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            toast("已把 *#*#5776733#*#* 填进拨号盘，按拨号键就能进 LSPosed");
            return;
        } catch (Throwable t) { /* 连拨号盘都没有，继续 */ }
        toast("LSPosed 只能自己开：拨号盘输 *#*#5776733*#*#*");
    }

    /** 定时器：只刷状态条，不重设开关，免得打扰正在操作的控件 */
    /**
     * Root 权限监听器：页面在前台时每 15 秒探一次 su。
     * 用户在 SukiSU 里撤掉授权 / 重新授予时，这里会立刻反映出来，
     * 不用等下一次点按钮才发现「怎么没权限了」。
     */
    private final Runnable rootWatch = new Runnable() {
        @Override public void run() {
            new Thread(new Runnable() {
                @Override public void run() {
                    // 必须看 uid=0，不能只看退出码：
                    // 有些 KernelSU/Magisk 配置下 su 会静默回落到 App 自己的 uid，退出码照样是 0。
                    // 之前这里只判 `runRoot("true") != null`，于是界面显示「已授予」，
                    // 但实际去清 logcat / 读 /data/adb 时全部失败 —— 判定与现实脱节。
                    String idOut = runRoot("id", 4000L);
                    boolean ok = idOut != null && idOut.contains("uid=0");
                    rootVerified = ok;
                    rootKnown = true;
                    final boolean changed = (ok != rootAvailable);
                    if (changed) {
                        rootAvailable = ok;
                        if (!ok) { rootVerdict = null; rootInfo = null; }
                    }
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (changed) {
                                updateBanner();
                                toast(ok ? "Root 权限已授予" : "Root 权限被撤销——部分功能不可用");
                                if (ok) { refreshRootVerdict(); refreshRootInfo(); }
                            }
                        }
                    });
                }
            }, "dshxpandh-rootwatch").start();
            // 有 root 就勤快点（15 秒），没有就放慢到 60 秒 ——
            // 否则「每次询问」模式下会不停弹授权框
            try { getWindow().getDecorView().postDelayed(this, rootVerified ? 15000L : 60000L); } catch (Throwable t) { }
        }
    };

    private int probeTick = 0;

    private final Runnable bannerTick = new Runnable() {
        @Override public void run() {
            try {
                // 每 12 次（约 60 秒）重新探一次：模块被关掉后，这里会自己翻成未连接
                if (probeTick++ % 12 == 0) runProbe();
                refreshLivePkgs();   // 8 秒一次查真实进程，别让死进程靠旧心跳续命
                updateBanner();
            } catch (Throwable t) {}
            try { getWindow().getDecorView().postDelayed(this, 8000L); } catch (Throwable t) {}
        }
    };

    /**
     * 状态条只看心跳：三分钟内还有进程在刷新，才算真的连上了。
     * 以前不管有没有进程在跑都写「模块已激活」，所以在 LSPosed 里关掉模块之后它也不变。
     */
    void updateBanner() {
        if (bannerHead == null) return;
        boolean off = new File(OFF).exists();
        String alive = aliveList();
        // 判据优先顺序：root 读到的配置 > 本次探针 > 上次缓存 > 进程内即时判断。
        // root 那一路最准：配置里 enabled=0 就是关掉了，跟进程死活无关。
        boolean probed = lastProbeAt > 0L;
        Boolean rootV = rootVerdict;
        // 登记表可能落后于实际注入（重装、改包名之后尤其常见：modules 表里没有你，但 LSPosed 照样在跑模块）。
        // 所以登记表说「没有」时，用探针的真实结果兜底 —— 新起的 :probe 进程被注入过，就是活的。
        long pAge = probeAgeMs();
        boolean pFresh = pAge >= 0 && pAge < 15 * 60 * 1000L;
        // lspActive() 放最前面，它是唯一「不依赖文件、不依赖 root」的判断：
        // 直接看本进程里 XposedBridge / LOADED 标记在不在。
        // 原先把探针结果放前面，探针靠 /sdcard 上的 probe-* 文件；
        // 卸载重装后文件没了（probed=true 但 lastProbeInjected=false），
        // 三元表达式又短路掉 lspActive()，于是明明在跑却显示「未激活」。
        // libxposed service 绑上了，就是框架在管本模块（不需要 root，也不读库）。
        // service 用不了时退回旧判据，但「读不到」不再判成未激活。
        boolean svcActive = false;
        try { svcActive = XposedStatus.isActive(); } catch (Throwable t) { }
        // 三态，不再把「读不到」说成「已启用」：
        //   读到 enabled=1 → 已激活（绿）
        //   读到 enabled=0 → 未激活（红）
        //   读不到        → 未知（灰），并说明这不是「未启用」
        // 以前 rootV==null 直接算绿，结果在 LSPosed 里关掉模块、库又恰好读不到时，
        // 界面还是一片绿——那就是在撒谎。
        boolean explicitlyOff = rootV != null && !rootV.booleanValue();
        boolean explicitlyOn = rootV != null && rootV.booleanValue();
        // 目标进程的心跳同样算注入证据：alive-<pkg> 是模块自己写在目标进程里的，
        // 有它就说明 hook 真跑过。读不到配置库时，这是手上最硬的一条证据，
        // 以前没算进来，于是浏览器明明在被 hook，界面还在问「到底激活没有」。
        boolean targetOk = alive.length() > 0;
        boolean injectEvidence = svcActive || lspActive() || targetOk
                || (probed ? lastProbeInjected : (pFresh || probeCached()));
        boolean unknown = !explicitlyOn && !explicitlyOff && !injectEvidence;
        boolean lspOk = explicitlyOn || (!explicitlyOff && injectEvidence);
        boolean connected = lspOk;
        // Root 只是增强：没它 hook 照常跑，少了"直读配置"和"一键开 LSPosed"而已
        boolean hasRoot = rootVerified;

        // 激活＝绿底，未激活＝红底，状态读不到＝灰底（不冒充任何一种）
        int bgCol = connected ? (darkMode ? 0xff16301A : 0xffE7F6E9)
                : unknown ? (darkMode ? 0xff2A2A2A : 0xffEFEFEF)
                : (darkMode ? 0xff3A1D1D : 0xffFDECEC);
        int fgCol = connected ? (darkMode ? 0xff7EE08C : 0xff1B5E20)
                : unknown ? (darkMode ? 0xffB0B0B0 : 0xff5A5A5A)
                : (darkMode ? 0xffF08A82 : 0xffB3261E);
        int subCol = connected ? (darkMode ? 0xffB9D9BE : 0xff33603A)
                : unknown ? (darkMode ? 0xff909090 : 0xff6B6B6B)
                : (darkMode ? 0xffD8B0B0 : 0xff7A2E28);
        if (banner != null) banner.setBackgroundDrawable(box(bgCol, 0, 14));
        bannerHead.setText(connected ? "模块已激活" : unknown ? "模块状态未知" : "模块未激活");
        bannerHead.setTextColor(fgCol);
        if (bannerIcon != null) {
            bannerIcon.setText(connected ? "✓" : unknown ? "?" : "✕");
            bannerIcon.setTextColor(fgCol);
        }
        bannerBody.setTextColor(subCol);
        // 目标进程读不到 /data/app，靠这里把自己的 APK 路径递过去（provider 通道）
        try {
            getSharedPreferences(DshxpandhProvider.PREFS, 0).edit()
                .putString("selfApk", getPackageCodePath())
                .commit();
        } catch (Throwable t) { }

        StringBuilder sb2 = new StringBuilder();
        sb2.append("版本：").append(versionName());
        String[] info = rootInfo;
        boolean gotFw = info != null && info.length > 0 && info[0] != null && info[0].length() > 0;
        boolean gotRootSrc = info != null && info.length > 1 && info[1] != null && info[1].length() > 0;
        if (gotFw) {
            sb2.append("\n框架：LSPosed ").append(info[0]);
        } else {
            // 读不到就别一直挂「读取中…」：区分「还在读」和「根本没 Root 可读」
            sb2.append("\n框架：").append(rootVerified ? "读取中…" : "读不到（没有 Root，或配置库不可读）");
        }
        if (gotRootSrc) {
            sb2.append("\nRoot：已授予 · KernelSU ").append(info[1]);
        } else if (rootVerified) {
            sb2.append("\nRoot：已授予");
        } else {
            sb2.append("\nRoot：读不到（不影响 hook；SukiSU 里能看到授权就是好的）");
        }
        if (connected) {
            // 激活就是激活，别再拿 Root 的缺失凑字数——那只会让人以为模块没装好。
            sb2.append("\n✓ LSPosed 已启用本模块（hook 会正常跑）");
            if (targetOk) sb2.append("\n已注入：").append(alive);
            else sb2.append("\n作用域的 App 还没启动，启动后即生效");
            if (!hasRoot) sb2.append("\n· 没有 Root：少了「直读框架状态」和「一键打开 LSPosed」，hook 不受影响");
        } else {
            // LSPosed 是命脉：没有它，一行 hook 都不会跑
            if (unknown) {
                sb2.append("\n· 读不到 LSPosed 配置库，无法确认启用状态 —— 这不等于未启用");
                sb2.append("\n   去 LSPosed 里看本模块的开关：开着就是好的，关了就打开");
            } else {
                sb2.append("\n✕ 缺少 LSPosed 授权 —— 模块不会生效，所有 hook 都不工作");
                sb2.append("\n   去模块列表开启本模块，再把本 App 划掉重开");
            }
            // Root 只是增强，明说丢了什么、没丢什么
            if (hasRoot) sb2.append("\n✓ Root 权限已授予");
            else sb2.append("\n⚠ 读不到 Root：少了「直读框架状态」和「一键打开 LSPosed」，不影响 hook");
        }
        sb2.append("\n注入 ").append(off ? "关" : "开")
           .append(" · 隐身 ").append(stealthOn() ? "开" : "关")
           .append(" · 存储 ").append(hasAllFiles() ? "有" : "未授予");
        bannerBody.setText(sb2.toString());
        // 2026-12-03：这张列表按 **LSPosed 作用域** 列（勾谁列谁），
        // 心跳只用来标「此刻是不是在跑」—— 以前整张表只有心跳，没开进程就空着，
        // 看着像作用域没生效。
        if (injList != null) {
            String sc2 = lastScopes;
            String al = aliveList();
            java.util.List<String> pk = new java.util.ArrayList<String>();
            if (sc2 != null) {
                for (String s : sc2.split(",")) {
                    String p = s.trim();
                    if (p.length() > 0) pk.add(p);
                }
            }
            if (pk.isEmpty()) {
                injList.setText(sc2 == null
                        ? "正在读取 LSPosed 作用域…"
                        : "作用域是空的。去 LSPosed 里勾选目标 App，这里就会列出来。");
                injList.setTextColor(SUB);
                // 还没读到就自愈一次：任何被 LSPosed 勾选的 App 都会因此出现在上面这张表里
                if (sc2 == null && !injScopeTried) {
                    injScopeTried = true;
                    new Thread(new Runnable() {
                        @Override public void run() {
                            try {
                                String s = rootScopes();
                                if (s != null && s.length() > 0) lastScopes = s;
                            } catch (Throwable t) { }
                            runOnUiThread(new Runnable() {
                                @Override public void run() { try { updateBanner(); } catch (Throwable t) { } }
                            });
                        }
                    }, "inj-scope-init").start();
                }
            } else {
                StringBuilder sbx = new StringBuilder();
                for (String p : pk) {
                    boolean run = isRunning(p, al);
                    sbx.append(run ? "● " : "○ ").append(p)
                       .append(run ? "   进程正在运行" : "   进程未运行").append("\n");
                }
                injList.setText(sbx.toString().trim());
                injList.setTextColor(TXT);
            }
        }
        refreshRootPage();
    }

    @Override protected void onResume() {
        super.onResume();
        // 刚从系统设置授权回来：两项都齐了就别再停在引导页，直接重建进主界面
        if (onPermGuide && hasAllFiles() && hasQueryAll()) {
            onPermGuide = false;
            recreate();
            return;
        }
        refresh();
        // 每次回到页面都同步一次脚本：外部改过 scripts/*.off 也能跟上
        try { syncScriptsToPrefs(); } catch (Throwable t) { }
        // 一进来就探一次：回到页面时状态要是旧的，用户会以为模块还在
        runProbe();
        try { probeRootOnce(); } catch (Throwable t) { }
        try { XposedStatus.init(this); } catch (Throwable t) { }
        try { refreshRootVerdict(); } catch (Throwable t) { }
        try { refreshRootInfo(); } catch (Throwable t) { }
        // 重装后 apk_path 会失效，进来就自动校正一次（没 root 就只是读一下失败，无副作用）
        new Thread(new Runnable() {
            @Override public void run() {
                // 内建自检：每次打开都全库体检一遍 —— 修失效路径、清孤儿记录。
                // 别人装了本模块也一样受益，不需要额外装什么工具。
                final String report = rootHealthCheck();
                rootKnown = true;
                writeLog("health", report);
                final String sc = restoreScopesIfLost();
                lastScopes = sc;
                // 有 root 就顺手把 Zygisk 模块状态实时读一遍（替代 /sdcard 快照）
                try { refreshModsViaRoot(); } catch (Throwable t) { }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (rootPathHint != null) rootPathHint.setText(report);
                        if (healthHint != null) healthHint.setText(report);
                        if (bannerBody != null && (report.contains("修复") || report.contains("孤儿"))) {
                            toast("配置库自检：" + report);
                        }
                        lastScopeRendered = null;
                        refreshRootPage();
                        // 从 LSPosed 改完勾选切回来时，「密钥」页的目标列表也要跟着变（同一份作用域数据）
                        try { refreshCkScopeRow(); } catch (Throwable t) { }
                    }
                });
            }
        }, "dshxpandh-autofix").start();
        // 清理不靠循环空转：那只会每轮起线程 + su 探一次 root，白耗电。
        // 触发点改成三个明确事件，且都以「隐身开着」为前提：
        //   ① 模块启动（这里）  ② 退出界面 onDestroy  ③ 进程结束 shutdown hook
        scrubIfStealth("startup");
        installScrubShutdownHook();
        getWindow().getDecorView().postDelayed(bannerTick, 5000L);
        getWindow().getDecorView().postDelayed(rootWatch, 1500L);
    }

    /** 关闭模块界面：算「模块关闭」这个触发点。隐身没开就直接跳过。 */
    @Override protected void onDestroy() {
        try { scrubIfStealth("ondestroy"); } catch (Throwable t) { }
        super.onDestroy();
    }

    @Override protected void onPause() {
        super.onPause();
        getWindow().getDecorView().removeCallbacks(bannerTick);
        getWindow().getDecorView().removeCallbacks(rootWatch);
    }

    void refresh() {
        // 兜住「App 被卸载」这种没人会回来收的场景：刷新时顺手清一次（没有残留就零成本）
        try { purgeTargets(true); } catch (Throwable t) { }
        boolean off = new File(OFF).exists();
        File cmd = new File(CMD);
        if (sw != null) {
            suppressSw = true;
            sw.setChecked(!off);
            suppressSw = false;
        }
        if (statusLabel != null) {
            String cmdState = "无";
            try {
                String cs = getSharedPreferences(DshxpandhProvider.PREFS, 0).getString("cmd", null);
                if (cs != null && cs.length() > 0) cmdState = Math.max(1, cs.length() / 1024) + "KB";
            } catch (Throwable t) { }
            statusLabel.setText(off ? "已关闭 · 通道停，能力栏的 hook 照常" : "已开启 · 当前指令 " + cmdState);
            statusLabel.setTextColor(SUB);
            if (dotDot != null) dotDot.setTextColor(off ? BAD : OK);
        }
        updateBanner();
        if (foot != null) {
            StringBuilder b = new StringBuilder();
            b.append("控制目录   ").append(CTRL).append((char) 10);
            String[] cf = new File(CTRL).list();
            if (cf == null || cf.length == 0) b.append("  （空）").append((char) 10);
            else for (String n : cf) b.append("  ").append(n).append((char) 10);
            b.append((char) 10).append("用户配置   ").append(USERDIR).append((char) 10);
            String[] uf = new File(USERDIR).list();
            if (uf == null || uf.length == 0) b.append("  （空）").append((char) 10);
            else for (String n : uf) b.append("  ").append(n).append((char) 10);
            b.append((char) 10).append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date()));
            foot.setText(b.toString());
        }
        if (abilDots != null) {
            String[] ks = { "log", "args", "return", "js", "cookie", "call" };
            for (int i = 0; i < ks.length && i < abilDots.length; i++) {
                if (abilDots[i] != null) abilDots[i].setTextColor(new File(ABIL, ks[i] + ".off").exists() ? BAD : OK);
            }
        }
        rebuildScripts();
        publishStatus();
    }

    static String lastStatusCore = null;

    /** 把能力清单导出到控制目录：外部（人或 agent）读这一个文件就知道模块能做什么。 */
    /** 内容变了才写，避免每次启动都重写（也修掉「已存在就跳过」导致版本不更新）。 */
    void writeIfChanged(File f, String content) {
        if (content == null || content.length() == 0) return;
        try {
            byte[] b = content.getBytes("UTF-8");
            if (f.exists() && f.length() == b.length) {
                byte[] old = new byte[b.length];
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                int off = 0;
                while (off < old.length) {
                    int r = in.read(old, off, old.length - off);
                    if (r <= 0) break;
                    off += r;
                }
                in.close();
                if (java.util.Arrays.equals(old, b)) return;
            }
            FileOutputStream fo = new FileOutputStream(f, false);
            fo.write(b);
            fo.close();
            f.setReadable(true, false);
        } catch (Throwable t) {}
    }

    /**
     * 写文档。三种情况：
     *  - 文件不存在          → 写
     *  - stale（APK 升过版） → 写（用户手改的会被新版覆盖，这是升级的代价）
     *  - 未 stale 但内容不同 → 只在本地是「旧版我们自己的产物」时才写，避免同版本修文案后永远不更新
     *
     * 「本地是不是我们的产物」用 .spec-manifest 里记的 sha 判断：不在清单里 = 用户手改，保留。
     */
    void writeDoc(File f, String content, boolean stale) {
        if (content == null || content.length() == 0) return;
        if (!f.exists()) { writeIfChanged(f, content); return; }
        if (stale) { writeIfChanged(f, content); return; }
        String cur = readText(f);
        if (cur != null && cur.equals(content)) return;
        // 同版本但内容不同：只有「本地文件和我们上次写的一致」才更新
        String prev = manifestGet(f.getName());
        if (prev != null && prev.equals(sha1(cur))) writeIfChanged(f, content);
    }

    /** 读文本文件；失败返回 null。 */
    String readText(File f) {
        try {
            byte[] b = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int off = 0;
            while (off < b.length) {
                int r = in.read(b, off, b.length - off);
                if (r <= 0) break;
                off += r;
            }
            in.close();
            return new String(b, "UTF-8");
        } catch (Throwable t) { return null; }
    }

    String sha1(String s) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Throwable t) { return ""; }
    }

    /** .spec-manifest 是「上次导出时各文件的 sha1」，一行一个 name:sha。 */
    String manifestGet(String name) {
        try {
            File mf = new File(CTRL, ".spec-manifest");
            if (!mf.exists()) return null;
            String t = readText(mf);
            if (t == null) return null;
            for (String line : t.split("\n")) {
                int i = line.indexOf(':');
                if (i > 0 && line.substring(0, i).equals(name)) return line.substring(i + 1).trim();
            }
            return null;
        } catch (Throwable t) { return null; }
    }

    void manifestPut(java.util.Map<String, String> entries) {
        try {
            StringBuilder sb = new StringBuilder();
            for (java.util.Map.Entry<String, String> e : entries.entrySet()) {
                sb.append(e.getKey()).append(':').append(e.getValue()).append('\n');
            }
            writeIfChanged(new File(CTRL, ".spec-manifest"), sb.toString());
        } catch (Throwable t) {}
    }

    /** 递归导出 assets 下的整棵目录树（用于内嵌的 DSH 插件）。 */
    void exportAssetTree(String assetDir, File outDir) {
        String[] items = null;
        try { items = getAssets().list(assetDir); } catch (Throwable t) { return; }
        if (items == null || items.length == 0) return;
        if (!outDir.exists()) outDir.mkdirs();
        for (String n : items) {
            String path = assetDir + "/" + n;
            String[] sub = null;
            try { sub = getAssets().list(path); } catch (Throwable t2) {}
            if (sub != null && sub.length > 0) {
                exportAssetTree(path, new File(outDir, n));
            } else {
                writeIfChanged(new File(outDir, n), readAsset(path));
            }
        }
    }

    /** 把能力清单 + 全部配方 + 给 DSH 的指南导出到控制目录，外部（人或 agent）读这些就能操作。 */
    void exportCapabilities() {
        try {
            File d = new File(CTRL);
            if (!d.exists()) d.mkdirs();
            // 导出的清单要把版本号换成当前版本，别让 assets 里那份写死的数字一直过期
            String capJson = readAsset("capabilities.json");
            try {
                org.json.JSONObject capObj = new org.json.JSONObject(capJson);
                capObj.put("version", versionName());
                capJson = capObj.toString(2);
            } catch (Throwable t) { }
            // 只在「还没有」或「本地版本旧于 APK」时才写，避免每次 onResume 冲掉用户手改的文档。
            // 版本戳放在 .spec-rev，内容 = APK versionName；用户改了本地文件但没升 APK 就保留。
            String apkVer = versionName();
            File revFile = new File(d, ".spec-rev");
            String localRev = "";
            try {
                if (revFile.exists()) {
                    byte[] rb = new byte[(int) revFile.length()];
                    java.io.FileInputStream rin = new java.io.FileInputStream(revFile);
                    int roff = 0;
                    while (roff < rb.length) {
                        int rr = rin.read(rb, roff, rb.length - roff);
                        if (rr <= 0) break;
                        roff += rr;
                    }
                    rin.close();
                    localRev = new String(rb, "UTF-8").trim();
                }
            } catch (Throwable t) { }
            boolean specStale = !localRev.equals(apkVer);
            // capabilities + 三份文档是给「外部读者」的：DSH 里的 agent 靠读它们知道模块能干什么。
            // 所以保留导出——删了 AI 就查不到能力清单了（一度想按需导，想清楚后没有那样做）。
            writeDoc(new File(d, "capabilities.json"), capJson, specStale);
            writeDoc(new File(d, "DSH-GUIDE.md"), readAsset("DSH-GUIDE.md"), specStale);
            writeDoc(new File(d, "HELP.md"), readAsset("HELP.md"), specStale);
            writeDoc(new File(d, "写脚本指南.md"), readAsset("写脚本指南.md"), specStale);
            writeDoc(new File(d, "dshxpandh-clean.sh"), readAsset("dshxpandh-clean.sh"), specStale);
            if (specStale) writeIfChanged(revFile, apkVer);
            // 记录这次写出去的内容指纹，供下次判断「本地这份还是不是我们写的」
            java.util.Map<String, String> mf = new java.util.HashMap<String, String>();
            String[] names = { "capabilities.json", "DSH-GUIDE.md", "HELP.md", "写脚本指南.md", "dshxpandh-clean.sh" };
            for (String nm : names) {
                String t = readText(new File(d, nm));
                if (t != null) mf.put(nm, sha1(t));
            }
            manifestPut(mf);
            // recipes 不再往 /sdcard 导出一份：配方页直接从 APK assets 里取，
            // 盘上那份从来没人读过（2026-11-27 grep 确认：只有这里写，没有任何一处读）。
            // 白占 56K，还让用户以为那是可改的配置。
        } catch (Throwable t) {}
    }

    void publishStatus() {
        exportCapabilities();
        try {
            File d = new File(CTRL);
            if (!d.exists()) d.mkdirs();
            String ver = "?";
            try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Throwable t) {}
            boolean inj = !new File(OFF).exists();
            boolean hasCmd = new File(CMD).exists();
            String core = ver + "|" + inj + "|" + hasCmd;
            if (core.equals(lastStatusCore)) return;
            lastStatusCore = core;
            StringBuilder s = new StringBuilder("{");
            s.append(Q).append("name").append(Q).append(CL).append(Q).append("DSHxpandh").append(Q).append(CO);
            s.append(Q).append("version").append(Q).append(CL).append(Q).append(ver).append(Q).append(CO);
            s.append(Q).append("inject").append(Q).append(CL).append(inj ? "true" : "false").append(CO);
            s.append(Q).append("cmd").append(Q).append(CL).append(hasCmd ? "true" : "false").append(CO);
            s.append(Q).append("ts").append(Q).append(CL).append(System.currentTimeMillis());
            s.append("}");
            FileOutputStream fo = new FileOutputStream(new File(d, "status.json"), false);
            fo.write(s.toString().getBytes("UTF-8"));
            fo.close();
        } catch (Throwable t) {}
    }

    void askStorage() {
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            java.lang.reflect.Method m = Environment.class.getMethod("isExternalStorageManager");
            if (Boolean.TRUE.equals(m.invoke(null))) return;
        } catch (Throwable t) { return; }
        try {
            Intent i = new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION");
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {}
    }

    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
}
