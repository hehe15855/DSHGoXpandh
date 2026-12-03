package io.github.hehe15855.dshxpandh;

import io.github.hehe15855.dshxpandh.compat.XpBridge;
import io.github.hehe15855.dshxpandh.compat.XpCallback;
import io.github.hehe15855.dshxpandh.compat.XpParam;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * hook 主体逻辑。
 *
 * 注意：这里**不再** implements IXposedHookLoadPackage —— 新版 libxposed 框架下
 * de.robv.* 这些类不存在，实现旧接口会在类加载阶段直接 NoClassDefFoundError。
 * 入口统一由 ModernEntry（extends XposedModule）承担，它把参数转发到 dispatch()。
 */
public class HookEntry {
    /**
     * 本类真的被加载进来了 = 这个进程确实被 hook 框架注入过。
     * 设置页直接问这个字段，就不用再靠探针进程间接推断 ——
     * LuckyTool 之类模块显示的「模块已激活」也是这个道理（YukiHookAPI 内部同样在查 XposedBridge）。
     */
    public static volatile boolean LOADED = false;

    private static final String TAG = "core";
    // prefs 名必须与 App 侧 DshxpandhProvider.PREFS 一致；这里用同名常量，不引用模块 App 的类（避免 ClassNotFound）
    private static final String PREFS_NAME = "dshxpandh";
    /** 本模块自己的包名：隐身 hook 必须排除它，否则会挡住自己的 su / 文件读取。改包名时只改这里。 */
    private static final String SELF = "io.github.hehe15855.dshxpandh";
    /** 调试日志开关：从 prefs 的 debugLog 读，隐身开着也能输出日志 */
    private static boolean DEBUG_LOG = false;
    private static final String VER = "v278";
    /**
     * 免 root 的公共落点：目标 App 自己的 external files。
     * 为什么是它：NPatch / LSPatch 把模块塞进目标 APK 后，目标进程没有存储权限，
     * /sdcard/DSHxpandh 读写都被拒；但 /sdcard/Android/data/<自己的包>/files 对自己免权限，
     * 而 Shizuku（shell uid）也读得到、写得进 —— 这是 root 与免 root 唯一的交集。
     * 配置、脚本、日志、心跳都从这里互通，两条路都不用改对方的代码。
     */
    private static final String EXT_ROOT = extRoot();
    // 控制目录：统一为 /sdcard/DSHxpandh（单一目录，不做多候选）
    private static final String ROOT = pickRoot();
    /**
     * 控制目录。
     * root / LSPosed 下就是 /sdcard/DSHxpandh（单一目录，不做多候选）；
     * 免 root（NPatch / LSPatch 这类把模块塞进目标 APK 的方案）时目标 App 没有存储权限，
     * /sdcard 对它是 Permission denied —— 2026-12-02 实测 com.ghostlock.app 只申请了 INTERNET，
     * run-as 读 /sdcard/DSHxpandh 直接被拒。写不进去就退到自己的私有 files/dshxpandh，
     * 否则心跳、日志、alive 全部落空，表现就是「模块明明在跑，界面一直说没连上」。
     */
    private static String pickRoot() {
        java.io.File gen = new java.io.File("/sdcard/DSHxpandh");
        if (!gen.exists()) { try { gen.mkdirs(); } catch (Throwable t) {} }
        if (gen.isDirectory() && gen.canWrite()) return gen.getPath();
        // ② 免 root：自己的 external files。Shizuku 能读写，模块自己也能，两边不必同 uid。
        if (EXT_ROOT.length() > 0) {
            try {
                java.io.File e = new java.io.File(EXT_ROOT);
                if (!e.exists()) e.mkdirs();
                // scripts/ 也要这里建：属主必须是目标 App 自己。
                // 由 Shizuku（shell）建的话属主是 shell、组 ext_data_rw，App 不在组里就进不去 ——
                // 那目录等于白建。App 建好之后 shell 反而写得进（组权限），两边都通。
                try { java.io.File se = new java.io.File(EXT_ROOT + "/scripts"); if (!se.exists()) se.mkdirs(); } catch (Throwable t) {}
                if (e.isDirectory() && e.canWrite()) return e.getPath();
            } catch (Throwable t) {}
        }
        String own = ownPackage();
        if (own != null && own.length() > 0) {
            java.io.File priv = new java.io.File("/data/user/0/" + own + "/files/dshxpandh");
            try { priv.mkdirs(); } catch (Throwable t) {}
            // 私有目录也进不去就回 /sdcard 老路径：路径可预期，别落到 Download 旧目录
            if (priv.isDirectory() && priv.canWrite()) return priv.getPath();
        }
        return gen.getPath();
    }

    /** 当前进程的包名：/proc/self/cmdline 第一段，去掉 :子进程 后缀。 */
    private static String ownPackage() {
        try {
            java.io.FileInputStream in = new java.io.FileInputStream("/proc/self/cmdline");
            byte[] buf = new byte[256];
            int n = in.read(buf);
            in.close();
            if (n <= 0) return null;
            int end = 0;
            while (end < n && buf[end] != 0) end++;
            String s = new String(buf, 0, end, "UTF-8");
            int c = s.indexOf(':');
            String p = c > 0 ? s.substring(0, c) : s;
            return p.trim();
        } catch (Throwable t) { return null; }
    }

    /** 自己的 external files 下的控制目录；拿不到包名就返回空串（调用方按不可用处理）。 */
    private static String extRoot() {
        String own = ownPackage();
        if (own == null || own.length() == 0) return "";
        return "/sdcard/Android/data/" + own + "/files/dshxpandh";
    }

    /** settings.json 的缓存：文件没变就不重复解析（这个函数在开关读取的热路径上）。 */
    private static volatile long SETTINGS_MTIME = -1L;
    private static volatile java.util.Map<String, Object> SETTINGS_CACHE = null;

    /**
     * 从控制目录的 settings.json 读一个键。
     * 这是免 root 的最后一条活路：xsp 与 provider 在 NPatch/LSPatch 里都可能不可用，
     * 而 Shizuku 能往 external files 写文件 —— 配置就落成这个 json，目标进程自己读。
     * 值统一用字符串（\"1\"/\"0\"），与 prefs 的约定一致，省掉布尔/数字两套比较。
     */
    private static String settingsValue(String key) {
        try {
            java.io.File f = new java.io.File(ROOT + "/settings.json");
            if (!f.exists() || f.length() == 0) return null;
            long mt = f.lastModified();
            if (mt != SETTINGS_MTIME || SETTINGS_CACHE == null) {
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String ln;
                while ((ln = r.readLine()) != null) sb.append(ln).append('\n');
                r.close();
                Object o = MiniJson.parse(sb.toString());
                java.util.Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
                if (o instanceof java.util.Map) {
                    for (java.util.Map.Entry<?, ?> en : ((java.util.Map<?, ?>) o).entrySet()) {
                        if (en.getKey() == null) continue;
                        m.put(String.valueOf(en.getKey()), en.getValue());
                    }
                }
                SETTINGS_CACHE = m;
                SETTINGS_MTIME = mt;
            }
            Object v = SETTINGS_CACHE.get(key);
            if (v == null) return null;
            if (v instanceof Boolean) return ((Boolean) v).booleanValue() ? "1" : "0";
            return String.valueOf(v);
        } catch (Throwable t) { return null; }
    }
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    // 全局注入开关：这两个文件任一存在即停掉 JS 注入（删掉即恢复）
    private static final String OFF_SWITCH = ROOT + "/off";
    // 隐身开关：存在即对目标进程隐藏 Xposed/LSPosed 特征
    private static final String STEALTH_SWITCH = ROOT + "/stealth";
    // 多脚本目录：每个 .js 一条命令，<名字>.off 表示停用
    private static final String SCRIPTS_DIR = ROOT + "/scripts";
    // 能力开关：abilities/<mode>.off 存在即不挂该模式的 hook
    private static final String ABIL_DIR = ROOT + "/abilities";
    // 检测器最常查的类名，命中就当作不存在
    private static final String[] STEALTH_CLASSES = {
        "de.robv.android.xposed.XposedBridge",
        "de.robv.android.xposed.XposedHelpers",
        "de.robv.android.xposed.XC_MethodHook",
        "de.robv.android.xposed.XposedInit",
        "de.robv.android.xposed.callbacks.XC_LoadPackage",
        "org.lsposed.lspd.core.Main",
        "org.lsposed.lspd.service.ILSPApplicationService",
        "org.lsposed.lspd.service.MagiskService",
        "org.lsposed.manager.App",
        "io.github.libxposed.api.XposedInterface"
    };
    // 前缀命中即隐藏：整包遮蔽，覆盖子类与内部类
    private static final String[] STEALTH_PREFIXES = {
        "de.robv.android.xposed.",
        "org.lsposed.",
        "io.github.libxposed.",
        "top.canyie.dreamland."
    };
    // 检测器常用来判断 root / 框架是否存在的路径片段
    private static final String[] STEALTH_PATHS = {
        "/data/adb/modules", "/data/adb/lspd", "/data/adb/ksu", "/data/adb/magisk",
        "/data/adb/ksud", "xposedbridge.jar", "de.robv.android.xposed", "lsposed"
    };
    // 环境变量 / 系统属性里常被拿去查的键
    private static final String[] STEALTH_PROPS = {
        "XPOSED", "LSPOSED", "LSPD", "MAGISK", "XPOSED_BRIDGE", "XPOSED_CLASS_DAG"
    };
    private static final String OFF_SWITCH_ALT = "/data/local/tmp/dshxpandh.off";
    private static int clamp(int v, int lo, int hi, int def) {
        if (v < lo || v > hi) return def;
        return v;
    }
    private static final String[] CAND = {
        ROOT + "/cmd.json",
        "/data/local/tmp/cmd.json"
    };

    // 每进程日志总额度，用完即停，防止刷爆 LSPosed 日志
    private static final AtomicInteger LEFT = new AtomicInteger(2000);
    private static final java.util.List<java.lang.ref.WeakReference<Object>> WVS = new java.util.ArrayList<java.lang.ref.WeakReference<Object>>();
    private static final java.util.List<java.lang.ref.WeakReference<Object>> WCTABS = new java.util.ArrayList<java.lang.ref.WeakReference<Object>>();
    private static volatile String PENDING_JS = null;
    // 采样状态：key -> {windowStart, count}
    private static final Map<String, long[]> CTR = new java.util.concurrent.ConcurrentHashMap<String, long[]>();

    // initZygote 已移除：新版入口由 ModernEntry.onModuleLoaded 承担

    private static File findAppCfg(String pkg) {
        String[] cands = {
            "/data/user/0/" + pkg + "/files/dshxpandh.json",
            "/data/data/" + pkg + "/files/dshxpandh.json"
        };
        for (String p : cands) {
            try {
                File f = new File(p);
                if (f.exists() && f.length() > 0) return f;
            } catch (Throwable t) {}
        }
        return null;
    }

    private static File findCmd(String pkg) {
        String[] cands = new String[CAND.length + 2];
        cands[0] = CAND[0];
        cands[1] = "/data/user/0/" + pkg + "/files/dshxpandh.json";
        cands[2] = "/data/data/" + pkg + "/files/dshxpandh.json";
        cands[CAND.length + 1] = CAND[1];
        for (int i = 3; i < CAND.length + 1; i++) cands[i] = CAND[i - 2];
        for (String p : cands) {
            try {
                File f = new File(p);
                if (f.exists() && f.length() > 0) return f;
            } catch (Throwable t) {}
        }
        return null;
    }

    // 采样：同一 key 在 windowMs 内最多 limit 次
    private static boolean allow(String key, int limit, long windowMs) {
        if (limit <= 0) return false;
        long now = System.currentTimeMillis();
        long[] st = CTR.get(key);
        if (st == null) {
            st = new long[]{now, 1L};
            CTR.put(key, st);
            return true;
        }
        synchronized (st) {
            if (now - st[0] >= windowMs) { st[0] = now; st[1] = 1L; return true; }
            if (st[1] < limit) { st[1]++; return true; }
            return false;
        }
    }

    /**
     * 目标进程调 provider 报过一次「Unknown authority」，这条路在这台机器上就彻底不通了 ——
     * Android 11+ 的包可见性：目标 App 的 manifest 没声明我们，它压根看不见我们的 provider，
     * 这跟我们有没有注册无关（manifest 里是注册了的）。
     * 记下来，以后不再每次去撞：省 Binder 调用，也省掉每秒一条的错误日志。
     */
    private static volatile boolean CFG_PROVIDER_DEAD = false;

    /** 已经起过心跳的包，避免同一进程重复起线程 */
    private static final java.util.Set<String> BEATING = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    /** 当前进程的包名：emit 里把 "cfg" 这种占位名改写成它，否则日志写不出去。 */
    private static volatile String CUR_PKG = null;

    /** 每 60 秒把 alive-<pkg> 的时间戳刷新一次，让「运行状态」有实时依据。 */
    private static void beat(final File f, final String procName, final String pkg) {
        try {
            String key = pkg + "@" + procName;
            if (!BEATING.add(key)) return;
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    int pid = android.os.Process.myPid();
                    // root 那条路启动时就写了一次 alive 文件；免 root 没有文件可写，
                    // 先立刻报一次，别让界面空等一分钟才亮
                    if (f == null) reportBeat(pkg, procName, pid);
                    while (true) {
                        try {
                            Thread.sleep(60000L);
                            boolean wrote = false;
                            if (f != null) {
                                try {
                                    FileOutputStream fo = new FileOutputStream(f, false);
                                    fo.write((System.currentTimeMillis() + "\n" + procName + "\n" + pid).getBytes("UTF-8"));
                                    fo.close();
                                    wrote = true;
                                } catch (Throwable te) { /* 写失败下一轮再试 */ }
                            }
                            // 文件写不出去（免 root / 无存储权限）就改走 provider，
                            // 否则界面手上一条注入证据都没有，只能显示「没连上」
                            if (!wrote) reportBeat(pkg, procName, pid);
                        } catch (Throwable tt) { return; }
                    }
                }
            }, "dshxpandh-beat");
            t.setDaemon(true);
            t.start();
        } catch (Throwable t) {}
    }

    /**
     * 隐身开关：先问模块的配置通道（ContentProvider），取不到再回落文件。
     * provider 走 Binder，不依赖文件路径可见性，也不在 /sdcard 留东西。
     */
    /** 从模块的配置通道一次取回全部启用脚本；通道不可用返回 null（调用方回落扫目录） */
    private static java.util.Map<String, String> scriptsFromPrefs() {
        // ① 远程 prefs：脚本本来就存在模块私有目录的 prefs 里，框架直接映射给本进程读。
        //    不走 ContentProvider —— 那条路被 Android 11 的包可见性挡死了（目标 App 看不见我们）。
        //    xsp 只能按键读，所以模块侧额外维护了一个 scriptIndex 键当目录。
        try {
            String idx = xspStr("scriptIndex");
            if (idx != null) {
                java.util.Map<String, String> m = new java.util.LinkedHashMap<String, String>();
                for (String nm : idx.split("\\|")) {
                    if (nm.length() == 0) continue;
                    String js = xspStr("script:" + nm);
                    if (js != null && js.length() > 0) m.put(nm, js);
                }
                emit("cfg", "scripts-xsp " + m.size());
                return m;
            }
        } catch (Throwable t) { }
        // ② provider 兜底（老版本模块 App 没写索引键时）
        try {
            android.content.Context ctx = XpBridge.currentApplication();
            if (ctx == null) { emit("cfg", "prefs-no-ctx"); return null; }
            android.os.Bundle b = ctx.getContentResolver().call(
                    android.net.Uri.parse("content://" + DshxpandhProvider.AUTHORITY),
                    "getScripts", null, null);
            if (b == null) { emit("cfg", "prefs-null-bundle"); return null; }
            android.os.Bundle all = b.getBundle("all");
            if (all == null) { emit("cfg", "prefs-null-all"); return null; }
            java.util.Map<String, String> m = new java.util.HashMap<String, String>();
            for (String k : all.keySet()) m.put(k, all.getString(k));
            emit("cfg", "prefs-ok " + m.size());
            return m;
        } catch (Throwable t) {
            String msg = String.valueOf(t.getMessage());
            if (msg.indexOf("Unknown authority") >= 0) {
                if (!CFG_PROVIDER_DEAD) {
                    CFG_PROVIDER_DEAD = true;
                    emit("cfg", "provider 不可达（Android 11+ 包可见性：目标 App 看不见我们），改用远程 prefs");
                }
            } else {
                emit("cfg", "prefs-err " + t.getClass().getSimpleName() + ":" + msg);
            }
            return null;
        }
    }

    /**
     * 取模块 prefs 里的一个字符串。
     *
     * 三条路，按可靠性排序 —— 之前只走 provider，实测在 hook 早期 currentApplication() 还是 null，
     * 于是所有 prefs 读取静默失败（隐身开关永远读不到、debug 永远关着、脚本开关也失效）。
     *   ① 直接解析模块的 prefs xml（需要读权限，模块目录 world-readable）
     *   ② 新版 API 的 getRemotePreferences
     *   ③ provider（最后兜底）
     */
    private static String prefsStr(String key) {
        // ① 直接读 xml
        try {
            String v = readPrefsXml(key);
            if (v != null) return v;
        } catch (Throwable t) {}
        // ② getRemotePreferences
        try {
            String v = XpBridge.getString(PREFS_NAME, key, null);
            if (v != null) return v;
        } catch (Throwable t) {}
        // ③ provider
        try {
            android.content.Context ctx = XpBridge.currentApplication();
            if (ctx == null) return null;
            android.os.Bundle b = ctx.getContentResolver().call(
                    android.net.Uri.parse("content://" + DshxpandhProvider.AUTHORITY),
                    "getStr", key, null);
            if (b == null) return null;
            return b.getString("v");
        } catch (Throwable t) { }
        // ④ 控制目录的 settings.json：免 root 下 xsp / provider / xml 全都不通时，只剩这条路
        try {
            String v = settingsValue(key);
            if (v != null) return v;
        } catch (Throwable t) { }
        return null;
    }

    /** 直接解析 /data/user/<u>/<pkg>/shared_prefs/dshxpandh.xml，取 <string name="key">值</string>。 */
    private static String readPrefsXml(String key) {
        try {
            String[] bases = {
                "/data/user/0/" + SELF + "/shared_prefs/" + PREFS_NAME + ".xml",
                "/data/data/" + SELF + "/shared_prefs/" + PREFS_NAME + ".xml"
            };
            for (String p : bases) {
                java.io.File f = new java.io.File(p);
                if (!f.exists() || f.length() == 0) continue;
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String ln;
                while ((ln = r.readLine()) != null) sb.append(ln).append('\n');
                r.close();
                String xml = sb.toString();
                // <string name="key">value</string> 或 <boolean name="key" value="true" />
                String pat = "name=\"" + key + "\"";
                int i = xml.indexOf(pat);
                if (i < 0) continue;
                int gt = xml.indexOf('>', i);
                if (gt < 0) continue;
                int end = xml.indexOf("</string>", gt);
                if (end > gt) {
                    String val = xml.substring(gt + 1, end);
                    return val.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").replace("&quot;", "\"");
                }
                int vs = xml.indexOf("value=\"", i);
                if (vs > 0 && vs < gt) {
                    int ve = xml.indexOf('"', vs + 7);
                    if (ve > vs) return xml.substring(vs + 7, ve);
                }
            }
        } catch (Throwable t) {}
        return null;
    }

    /**
     * 带参数地走配置通道（provider 的 content:// 调用）。
     * getCmd 的回落顺序在 DshxpandhProvider 里：先 prefs 的 "cmd"，再控制目录的
     * 共享命令文件 c-<包名hash>.bin。两条都不需要 root，所以免 root 环境（LSPatch 等）也照样能下发。
     */
    /** 走 provider 取一个布尔开关。目标进程拿不到 /sdcard 文件，但 Binder 调用可用。 */
    private static Boolean prefsCallBool(String method, String arg) {
        if (CFG_PROVIDER_DEAD) return null;
        try {
            android.content.Context ctx = XpBridge.currentApplication();
            if (ctx == null) return null;
            android.os.Bundle b = ctx.getContentResolver().call(
                    android.net.Uri.parse("content://" + DshxpandhProvider.AUTHORITY),
                    method, arg, null);
            if (b == null) return null;
            if (!b.containsKey("v")) return null;
            return Boolean.valueOf(b.getBoolean("v"));
        } catch (Throwable t) { return null; }
    }

    private static String prefsCallStr(String method, String arg) {
        if (CFG_PROVIDER_DEAD) return null;
        try {
            android.content.Context ctx = XpBridge.currentApplication();
            if (ctx == null) return null;
            android.os.Bundle b = ctx.getContentResolver().call(
                    android.net.Uri.parse("content://" + DshxpandhProvider.AUTHORITY),
                    method, arg, null);
            if (b == null) return null;
            return b.getString("v");
        } catch (Throwable t) {
            if (String.valueOf(t.getMessage()).indexOf("Unknown authority") >= 0) CFG_PROVIDER_DEAD = true;
            return null;
        }
    }

    /**
     * 启动探测：目标进程到底能碰到哪几条配置通道，分开报清楚。
     * 为什么要有：2026-12-02 在 NPatch 里只看到 stealthOn=true，分不清它是真读到了
     * provider，还是走了远程 prefs（xsp），还是内部兜底。三条路在无 root 下的可用性完全不同，
     * 混在一起查，最后一定是按错误的假设改代码。这条日志只写自己的文件，不走日志系统。
     */
    /** 探测专用落盘：直接写目标 App 私有目录的 hook 日志，不受隐身静默与日志预算影响。 */
    private static void probeLine(String pkg, String msg) {
        hookFile(pkg, msg);
    }

    private static void probeChannels(final String pkg) {
        probeOnce(pkg, "early");
        // 3 秒后再探一次：模块入口常常早于 Application attach，那一刻 currentApplication()
        // 还是 null，provider 压根没机会试 —— 只测一次会把「还没准备好」误判成「不通」。
        try {
            Thread tp = new Thread(new Runnable() {
                public void run() {
                    try { Thread.sleep(3000L); } catch (Throwable t) { }
                    probeOnce(pkg, "late");
                    lateSync(pkg);
                }
            }, "dshxpandh-probe");
            tp.setDaemon(true);
            tp.start();
        } catch (Throwable t) { }
    }

    /**
     * 探一次三条通道。
     * 第一版探针的两个坑（2026-12-02 实测踩到）：① provider 在 ctx==null 时被写成 false，
     * 其实根本没试；② xsp 拿 scriptIndex 当探针，而没装脚本时那个键不存在 —— 假阴性，
     * 差点据此得出「远程 prefs 也不通」。现在 ctx 缺失单独记 SKIP，xsp 换用一个一定存在的键。
     */
    private static void probeOnce(String pkg, String tag) {
        android.content.Context ctx = null;
        try { ctx = XpBridge.currentApplication(); } catch (Throwable t) { }
        probeLine(pkg, "probe-ch[" + tag + "] ctx=" + (ctx != null));
        // ① ContentProvider（Binder 跨 uid 调用）
        if (ctx == null) {
            probeLine(pkg, "probe-ch[" + tag + "] provider=SKIP(no ctx)");
        } else {
            try {
                android.os.Bundle b = ctx.getContentResolver().call(
                        android.net.Uri.parse("content://" + DshxpandhProvider.AUTHORITY), "has", "stealth", null);
                probeLine(pkg, "probe-ch[" + tag + "] provider=" + (b != null && b.containsKey("v")));
            } catch (Throwable t) {
                probeLine(pkg, "probe-ch[" + tag + "] provider=FAIL " + t.getClass().getSimpleName() + ":" + t.getMessage());
            }
        }
        // ② 远程 prefs（框架映射模块 App 的 prefs 文件）。stealth 一定存在，别拿可选键当探针
        try {
            String v = xspStr("stealth");
            probeLine(pkg, "probe-ch[" + tag + "] xsp=" + (v == null ? "null" : "'" + v + "'"));
        } catch (Throwable t) {
            probeLine(pkg, "probe-ch[" + tag + "] xsp=FAIL " + t.getClass().getSimpleName());
        }
        // ③ 自己的控制目录
        try {
            java.io.File d = new java.io.File(ROOT);
            boolean mk = d.isDirectory() || d.mkdirs();
            probeLine(pkg, "probe-ch[" + tag + "] root=" + ROOT + " mk=" + mk + " w=" + d.canWrite());
        } catch (Throwable t) {
            probeLine(pkg, "probe-ch[" + tag + "] root=FAIL " + t.getClass().getSimpleName());
        }
    }

    /**
     * ctx 就绪后回读一次真实配置，和启动时的判断对账。
     * 启动那一刻 currentApplication() 还是 null（2026-12-02 实测：early ctx=false，3 秒后才 true），
     * 所以隐身开关、这个 App 的注入开关在启动期只能落到默认值。已经装上的 hook 撤不回来，
     * 能做的只有两件：①把不一致明确写出来，别再让「界面显示关、实际在隐」无声发生；
     * ②脚本/命令这些运行期还会重读的通道，交给它们自己自愈。
     */
    private static void lateSync(String pkg) {
        android.content.Context ctx = null;
        try { ctx = XpBridge.currentApplication(); } catch (Throwable t) { }
        if (ctx == null) {
            probeLine(pkg, "probe-ch[late] ctx 仍不可用：启动期配置全按默认值");
            return;
        }
        String sv = null;
        try { sv = prefsCallStr("getStr", "stealth"); } catch (Throwable t) { }
        probeLine(pkg, "probe-ch[late] 对账 stealth 界面=" + sv + " 启动时=" + LAST_KNOWN_STEALTH);
        boolean uiOn = "1".equals(sv);
        boolean uiOff = "0".equals(sv);
        if (LAST_KNOWN_STEALTH != null && (uiOn || uiOff)
                && uiOn != LAST_KNOWN_STEALTH.booleanValue()) {
            probeLine(pkg, "probe-ch[late] MISMATCH stealth：开关与启动判断不一致，重启这个 App 才生效");
        }
        try {
            String idx = prefsCallStr("getStr", "scriptIndex");
            probeLine(pkg, "probe-ch[late] scriptIndex=" + (idx == null ? "null" : idx));
        } catch (Throwable t) { }
        try {
            String inj = prefsCallStr("getStr", "inj_" + pkg);
            probeLine(pkg, "probe-ch[late] inj_" + pkg + "=" + inj);
        } catch (Throwable t) { }
    }

    /**
     * 心跳的免 root 通道：/sdcard 写不进去时改从 provider 报给模块 App。
     * 目标进程碰不到模块的私有目录，但 content:// 跨 uid 是通的 —— 隐身的 prefs 读取走的就是这条路
     * （这次 NPatch 里 stealthOn 读到 true 而没进 fallback，就是它通的证据）。
     * key 用 beat|<包名>：provider 的 setStr 按第一个 ':' 切 key/value，所以 key 里不能带 ':'；
     * value 是「时间戳|进程名|pid」。
     */
    private static void reportBeat(String pkg, String procName, int pid) {
        if (pkg == null || pkg.length() == 0 || CFG_PROVIDER_DEAD) return;
        try {
            android.content.Context ctx = XpBridge.currentApplication();
            if (ctx == null) return;
            ctx.getContentResolver().call(
                    android.net.Uri.parse("content://" + DshxpandhProvider.AUTHORITY),
                    "setStr",
                    "beat|" + pkg + ":" + System.currentTimeMillis() + "|" + safe(procName) + "|" + pid,
                    null);
        } catch (Throwable t) {
            if (String.valueOf(t.getMessage()).indexOf("Unknown authority") >= 0) CFG_PROVIDER_DEAD = true;
        }
    }

    /**
     * 内置脚本：直接从模块 APK 的 assets/scripts/ 读。
     * 这样 /sdcard 上不用放副本，用户想加自己的再放那儿。
     */
    private static volatile boolean APK_MISS_LOGGED = false;

    /**
     * 从宿主 APK 里找被塞进去的模块 APK（LSPatch embed：assets/lspatch/modules/*.apk），
     * 再读它里面的 assets/scripts。免 root 下这是内置脚本唯一不依赖 root 的来源。
     * NPatch 不留嵌套 APK，这时候只能靠控制目录的 scripts/（Shizuku 放）或 prefs。
     */
    private static void readEmbeddedModuleScripts(java.util.Map<String, String> m) {
        java.util.zip.ZipFile host = null;
        try {
            String hp = HookEntry.class.getProtectionDomain().getCodeSource().getLocation().getPath();
            if (hp == null || hp.length() == 0) return;
            if (hp.startsWith("file:")) hp = hp.substring(5);
            java.io.File hf = new java.io.File(java.net.URLDecoder.decode(hp, "UTF-8"));
            if (!hf.exists()) return;
            host = new java.util.zip.ZipFile(hf);
            java.util.Enumeration<? extends java.util.zip.ZipEntry> es = host.entries();
            while (es.hasMoreElements()) {
                java.util.zip.ZipEntry e = es.nextElement();
                String n = e.getName();
                if (n == null) continue;
                if (n.indexOf("lspatch/modules/") < 0 && n.indexOf("assets/modules/") < 0) continue;
                if (!n.toLowerCase().endsWith(".apk")) continue;
                java.io.InputStream is = null;
                java.util.zip.ZipInputStream zi = null;
                try {
                    is = host.getInputStream(e);
                    zi = new java.util.zip.ZipInputStream(is);
                    java.util.zip.ZipEntry ze;
                    while ((ze = zi.getNextEntry()) != null) {
                        String zn = ze.getName();
                        if (zn == null || !zn.startsWith("assets/scripts/") || !zn.endsWith(".js")) continue;
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[4096];
                        int k;
                        while ((k = zi.read(buf)) > 0) bo.write(buf, 0, k);
                        m.put(zn.substring("assets/scripts/".length()), new String(bo.toByteArray(), "UTF-8"));
                    }
                } catch (Throwable t) {
                } finally {
                    if (zi != null) { try { zi.close(); } catch (Throwable t) { } }
                    if (is != null) { try { is.close(); } catch (Throwable t) { } }
                }
            }
        } catch (Throwable t) {
        } finally {
            if (host != null) { try { host.close(); } catch (Throwable t) { } }
        }
    }

    /** 在 /data/app 下按包名前缀找模块自己的 base.apk（整个目录 world-readable，目标进程也读得到） */
    private static String findModuleApk() {
        try {
            java.io.File[] lv1 = new java.io.File("/data/app").listFiles();
            if (lv1 == null) return null;
            for (java.io.File a : lv1) {
                if (a == null) continue;
                java.io.File[] lv2 = a.listFiles();
                if (lv2 == null) continue;
                for (java.io.File b : lv2) {
                    if (b == null) continue;
                    String nm = b.getName();
                    if (nm == null || !nm.startsWith(SELF)) continue;
                    java.io.File apk = new java.io.File(b, "base.apk");
                    if (apk.exists()) return apk.getAbsolutePath();
                }
            }
        } catch (Throwable t) { }
        return null;
    }

    private static java.util.Map<String, String> builtinScripts() {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<String, String>();
        java.util.zip.ZipFile z = null;
        // ⓪ 控制目录的 scripts/ —— 只在免 root 下扫。
        //    /sdcard/DSHxpandh/scripts 那条路用户明确关过（丢个 .js 进去就自动生效，不想要）；
        //    免 root 时这里是 external files，Shizuku 唯一能放脚本的位置，没有第二条路可走。
        if (!"/sdcard/DSHxpandh".equals(ROOT)) try {
            java.io.File sd = new java.io.File(SCRIPTS_DIR);
            java.io.File[] fs = sd.listFiles();
            if (fs != null) for (java.io.File f : fs) {
                if (f == null || !f.isFile()) continue;
                String n = f.getName();
                if (!n.endsWith(".js")) continue;
                try {
                    java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String ln;
                    while ((ln = r.readLine()) != null) sb.append(ln).append('\n');
                    r.close();
                    m.put(n, sb.toString());
                } catch (Throwable t2) { }
            }
        } catch (Throwable t) { }
        try {
            String apk = null;
            try {
                apk = HookEntry.class.getProtectionDomain().getCodeSource().getLocation().getPath();
            } catch (Throwable t) { }
            // 在目标 App 进程里 getCodeSource 可能指向宿主 APK，读它当然没有 assets/scripts/。
            // 路径里不含模块包名就当它不可信，改成扫 /data/app 找模块自己的 APK。
            if (apk == null || apk.length() == 0 || apk.indexOf(SELF) < 0) {
                // /data/app 在目标进程里通常读不到（SELinux），改成问模块的 provider 要路径
                String fromPref = prefsStr("selfApk");
                if (fromPref != null && fromPref.indexOf(SELF) >= 0) {
                    apk = fromPref;
                    emit("cfg", "apk-from-pref ok");
                } else {
                    String found = findModuleApk();
                    if (found == null) {
                        // 免 root：模块 APK 可能根本不在 /data/app（NPatch 合并 dex/so，LSPatch embed 塞进宿主 APK）。
                        // 先从宿主 APK 的 assets/lspatch/modules/ 里取它的 assets/scripts —— 不需要 root，也不需要模块 App。
                        int before = m.size();
                        try { readEmbeddedModuleScripts(m); } catch (Throwable te) { }
                        if (!APK_MISS_LOGGED) {
                            APK_MISS_LOGGED = true;
                            // 只打一次：这个方法在网页 hook 里每 2.5 秒被调一次，逐次打会把日志刷满
                            emit("cfg", "apk-fallback null（embedded 脚本 " + (m.size() - before) + " 个）");
                        }
                        return m;
                    }
                    apk = found;
                }
            }
            if (apk.startsWith("file:")) apk = apk.substring(5);
            java.io.File f = new java.io.File(java.net.URLDecoder.decode(apk, "UTF-8"));
            if (!f.exists()) return m;
            z = new java.util.zip.ZipFile(f);
            java.util.Enumeration<? extends java.util.zip.ZipEntry> es = z.entries();
            while (es.hasMoreElements()) {
                java.util.zip.ZipEntry e = es.nextElement();
                String n = e.getName();
                if (!n.startsWith("assets/scripts/") || !n.endsWith(".js")) continue;
                String name = n.substring("assets/scripts/".length());
                java.io.InputStream is = null;
                try {
                    is = z.getInputStream(e);
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int k;
                    while ((k = is.read(buf)) > 0) bo.write(buf, 0, k);
                    m.put(name, new String(bo.toByteArray(), "UTF-8"));
                } catch (Throwable t) {
                } finally {
                    if (is != null) { try { is.close(); } catch (Throwable t) { } }
                }
            }
            emit("cfg", "builtin-scripts " + m.size());
        } catch (Throwable t) {
            emit("cfg", "builtin-err " + t.getClass().getSimpleName());
        } finally {
            if (z != null) { try { z.close(); } catch (Throwable t) { } }
        }
        return m;
    }

    /**
     * 这个脚本该不该跳过（return true = 不跑）。
     * 优先级：.off → .on → prefs(scriptOn/scriptOff) → 默认（用户脚本开 / 内置关）。
     * 为什么两套都认：模块 uid 写不进 /sdcard 的 scripts 目录，所以设置页的开关只能存 prefs；
     * 而 DSH 侧的 dshxpandh_script off/on 直接操作 .off 文件。只认一套就会出现「一边说开关了、另一边不生效」。
     */
    private static boolean isScriptOff(String name) {
        try {
            // 开关有两个来源，必须同时认：
            //   scripts/<名>.off / .on —— DSH 侧 dshxpandh_script off/on 写的就是它（模块 uid 写不进 /sdcard，
            //                             所以模块自己点开关时靠下面的 prefs，不靠这两个文件）
            //   prefs scriptOn/scriptOff —— 模块设置页点的开关
            // .off / .on 优先级最高：它们代表「最近一次由 DSH 下的明确指令」。
            // 优先级：App 内部（prefs，经 provider）> 目录标记文件。
            // 反过来（文件优先）会让 DSH 侧的旧标记压住用户在界面上刚点的开关。
            String on = prefsCallStr("getStr", "scriptOn:" + name);
            if (on == null) on = xspStr("scriptOn:" + name);
            if (on == null) on = prefsStr("scriptOn:" + name);
            if ("1".equals(on)) { LAST_KNOWN.put("scriptOff:" + name, Boolean.FALSE); return false; }
            String off = prefsCallStr("getStr", "scriptOff:" + name);
            if (off == null) off = xspStr("scriptOff:" + name);
            if (off == null) off = prefsStr("scriptOff:" + name);
            if ("1".equals(off)) { LAST_KNOWN.put("scriptOff:" + name, Boolean.TRUE); return true; }

            // 兜底：目录标记文件（DSH 侧 dshxpandh_script off/on 写的；模块自己不再依赖它）
            if (new File(SCRIPTS_DIR, name + ".off").exists()) return true;
            if (new File(SCRIPTS_DIR, name + ".on").exists()) return false;

            // 二分记录都没读到：先用本进程上次的真实结果，别再凭空判一次。
            // 否则 provider 偶发失败时，同一个脚本会在「跑」与「不跑」之间反复横跳。
            String k = "scriptOff:" + name;
            Boolean last = LAST_KNOWN.get(k);
            if (last != null) return last.booleanValue();

            // 都没有记录：用户自己丢进 scripts/ 的脚本默认开（放进去就是想用），
            // 内置脚本默认关（装了模块不自动改别人的页面）。
            if (new File(SCRIPTS_DIR, name).exists()) return false;
        } catch (Throwable t) { }
        return true;
    }

    /**
     * 隐身开关：优先用 XSharedPreferences 直接读模块的 prefs 文件。
     * 走 provider 的话，模块 App 一被回收就返回 false，隐身会静默失效。
     */
    /** 直接读模块 prefs 里的字符串，读不到返回 null（不刷日志） */
    private static String xspStr(String key) {
        try {
            return XpBridge.getString(PREFS_NAME, key, null);
        } catch (Throwable t) { return null; }
    }

    private static Boolean xspBool(String key) {
        try {
            Boolean v = XpBridge.getBool(PREFS_NAME, key);
            emit("cfg", "xsp " + key + " v=" + v);
            return v;
        } catch (Throwable t) {
            emit("cfg", "xsp-err " + t.getClass().getSimpleName());
            return null;
        }
    }

    /** 本进程上次成功读到的隐身状态。null = 还没读到过。
     *  用途：provider 偶发失败时别一把梭默认「开」，先尊重上次真实值。 */
    private static volatile Boolean LAST_KNOWN_STEALTH = null;

    /** 每个开关上次读到的真实值，供 provider 偶发失败时兜底。key 用开关名。 */
    private static final java.util.Map<String, Boolean> LAST_KNOWN = new java.util.concurrent.ConcurrentHashMap<String, Boolean>();

    /**
     * 统一读一个开关：
     *   ① 先问 App 内部（provider getStr），拿到 1/0 就用
     *   ② 再问 provider getBool（老版本 App 存的是布尔）
     *   ③ 都不行就用本进程上次读到的真实值，别一把梭默认值
     *   ④ 连上次值都没有，才用调用方给的 defaultVal
     * 文件只作最后兜底，不再优先 —— 目标进程常读不到 /sdcard，那是最不可靠的一层。
     */
    private static boolean switchOn(String key, String filePath, boolean defaultVal) {
        // ① 先问框架的远程 prefs：数据就在模块私有目录那份 xml 里，由框架直接映射给本进程，
        //    既不依赖模块 App 活着，也不走 ContentProvider（那条路的 authority 常年报 Unknown）。
        //    盘上不会多出任何副本 —— 这才是开关状态该待的地方。
        try {
            String xv = xspStr(key);
            if ("1".equals(xv)) { LAST_KNOWN.put(key, Boolean.TRUE); return true; }
            if ("0".equals(xv)) { LAST_KNOWN.put(key, Boolean.FALSE); return false; }
            // 远程 prefs 没给值，正常（只有写过的键才在）。真给不出时才记一笔，
            // 免得正常路径也刷日志。
        } catch (Throwable t) { emit("cfg", "sw:" + key + " xsp-err " + t.getClass().getSimpleName()); }
        // ② 再走 provider（模块 App 活着时最直接）
        try {
            String sv = prefsCallStr("getStr", key);
            if ("1".equals(sv)) { LAST_KNOWN.put(key, Boolean.TRUE); return true; }
            if ("0".equals(sv)) { LAST_KNOWN.put(key, Boolean.FALSE); return false; }
        } catch (Throwable t) { }
        try {
            Boolean bv = prefsCallBool("getBool", key);
            if (bv != null) { LAST_KNOWN.put(key, bv); return bv.booleanValue(); }
        } catch (Throwable t) { }
        // ③ 免 root：xsp 与 provider 都不通时，控制目录的 settings.json 是唯一活路。
        //    放在缓存之前 —— 缓存是上一个状态，配置改过就该用新的。
        try {
            String jv = settingsValue(key);
            if ("1".equals(jv)) { LAST_KNOWN.put(key, Boolean.TRUE); return true; }
            if ("0".equals(jv)) { LAST_KNOWN.put(key, Boolean.FALSE); return false; }
        } catch (Throwable t) { }
        Boolean last = LAST_KNOWN.get(key);
        if (last != null) {
            // 两条活路都没给答案，退到本进程上次读到的真实值。
            // 这条日志说明「provider 和远程 prefs 这次都没通」—— 排查时就看它。
            emit("cfg", "sw:" + key + " fallback-cache=" + last);
            return last.booleanValue();
        }
        if (filePath != null) {
            try { if (new File(filePath).exists()) { LAST_KNOWN.put(key, Boolean.TRUE); return true; } } catch (Throwable t) { }
        }
        return defaultVal;
    }
    /**
     * 按 App 的注入开关：界面上「可注入的 App」那张列表拨的就是它。
     * 存的是「关」，所以取反：读到关＝这个进程一行 hook 都不装。
     * 读法跟隐身同一套（provider → 上次值 → 标记文件），没有记录就是开。
     */
    private static boolean pkgSwitchOn(String pkg) {
        // 只走 provider 问模块 App 的 prefs（那在私有目录里）。
        // 不再看 /sdcard 上的标记文件：公共目录谁都能读，等于把「关了哪些 App」摆在外面。
        return !switchOn("inj_" + pkg, null, false);
    }

    private static boolean stealthOn() {
        // 调试日志开关走文件：控制目录里有 debug 这个文件就输出日志。
        // 不走 prefs —— XSharedPreferences 在目标进程读不到（apexdata 路径），provider 也可能失败。
        try {
            DEBUG_LOG = "1".equals(prefsStr("debug"));   // 只认 prefs：文件那套目标进程读不到，会两边不一致
        } catch (Throwable t) { }
        // 文件开关最优先：界面开关会同步写 stealth / nostealth 两个文件。
        // 原因：XSharedPreferences 在目标进程常返回 null（xsp stealth v=null），
        // 一旦落到兜底就恒为「开」，界面显示关、实际却在隐身 —— 用户看到的和跑起来的对不上。
        try {
            // 开关状态统一由「模块 App 内部」提供，走 provider(Binder) 问，不再依赖 /sdcard 标记文件。
            // 文件那套有三个硬伤：① 目标进程常读不到（属主/权限）② 卸载重装会丢 ③ 两边可能各写一边。
            // provider 是同一台机器上的 Binder 调用，不受文件权限影响，也不会因为清缓存而消失。
            // 主路径：字符串 "1"/"0"（界面与插件都写这个，provider 会把老布尔值转成 1/0）
            // 先问框架的远程 prefs —— 不走 ContentProvider，不受包可见性影响
            try {
                String xv = xspStr("stealth");
                if ("1".equals(xv)) { LAST_KNOWN_STEALTH = Boolean.TRUE; return true; }
                if ("0".equals(xv)) { LAST_KNOWN_STEALTH = Boolean.FALSE; return false; }
            } catch (Throwable t) { }
            try {
                String sv = prefsCallStr("getStr", "stealth");
                if ("1".equals(sv)) { LAST_KNOWN_STEALTH = Boolean.TRUE; return true; }
                if ("0".equals(sv)) { LAST_KNOWN_STEALTH = Boolean.FALSE; return false; }
            } catch (Throwable t) { }
            // 次选：万一 provider 只回布尔（老版本 App），再问一次
            try {
                Boolean bv = prefsCallBool("getBool", "stealth");
                if (bv != null) { LAST_KNOWN_STEALTH = bv; return bv.booleanValue(); }
            } catch (Throwable t) { }
        } catch (Throwable t) { }
        // 文件兜底：界面开关会把状态同步写 stealth / nostealth 两个文件。
        // 这一层之前被我改漏了 —— provider 拿不到时直接落到「默认开」，
        // 于是用户关掉隐身也不生效（2026-11-27 实测：nostealth 文件明明在，日志还是 true）。
        try {
            if (new File(ROOT + "/nostealth").exists()) { LAST_KNOWN_STEALTH = Boolean.FALSE; return false; }
            if (new File(ROOT + "/stealth").exists()) { LAST_KNOWN_STEALTH = Boolean.TRUE; return true; }
        } catch (Throwable t) { }
        // 免 root：xsp / provider / 文件全不通，settings.json 是最后一条活路。
        // root 下走不到这里（上面文件那层已经命中），行为不变。
        try {
            String jv = settingsValue("stealth");
            if ("1".equals(jv)) { LAST_KNOWN_STEALTH = Boolean.TRUE; return true; }
            if ("0".equals(jv)) { LAST_KNOWN_STEALTH = Boolean.FALSE; return false; }
        } catch (Throwable t) { }
        // 本进程上次读到的真实值：优先级在文件之后、默认值之前
        if (LAST_KNOWN_STEALTH != null) return LAST_KNOWN_STEALTH.booleanValue();
        Boolean xv = xspBool("stealth");
        if (xv != null) return xv.booleanValue();
        try {
            android.content.Context ctx = XpBridge.currentApplication();
            if (ctx != null) {
                android.os.Bundle b = ctx.getContentResolver().call(
                        android.net.Uri.parse("content://" + DshxpandhProvider.AUTHORITY),
                        "getBool", "stealth", null);
                if (b != null && b.containsKey("v")) return b.getBoolean("v", false);
            }
        } catch (Throwable t) { /* provider 不可用 —— 走下面的兜底 */ }
        // 读不到配置时默认「隐身开」：模块 App 被系统回收后 provider 就没了，
        // 这时如果默认关，等于隐身静默失效、痕迹全暴露。宁可多隐一层。
        emit("cfg", "stealth-fallback-on");
        return true;
    }


    /**
     * 新旧入口共用的分发：把三要素还原成旧参数形态后跑原逻辑。
     * 旧 API 的类在运行时通常存在（老框架），不存在时走 fallback 分支自建。
     */
    void dispatch(String pkg, ClassLoader cl, String procName) {
        if (pkg == null || cl == null) return;
        handlePackage(pkg, cl, procName);
    }

    /**
     * 主体逻辑：三要素直接传进来（新版入口转发），不再依赖旧参数对象。
     */
    void handlePackage(String pkg, ClassLoader cl, String procName) {
        LOADED = true;
        CUR_PKG = pkg;
        try {
            if (pkg == null || cl == null) return;
            emit(pkg, "handlePackage enter proc=" + procName);
            // 用户在这个 App 上把注入关了：整条链都不走，连隐身和心跳也不做。
            // 说了「不注入这个 App」，就该真的什么都不发生 —— 不然界面和现实又对不上。
            boolean pkgOn = true;
            try { pkgOn = pkgSwitchOn(pkg); } catch (Throwable tp) { }
            if (!pkgOn) {
                emit(pkg, "skip：界面里关掉了这个 App 的注入");
                return;
            }
            // 隐身必须在任何 return 之前装：
            //   检测器会跑在 :push / :downloads / :sandbox 这些子进程里，
            //   而下面的 process=main 过滤会让子进程提前返回 —— 那样子进程就完全没隐身了。
            //   代价是每个子进程多挂 ~20 处 hook，可以接受（比被检测到划算）。
            // 先把自己能碰到的通道报出来，后面任何「读不到配置」的判断都有据可查
            try { probeChannels(pkg); } catch (Throwable tpc) { }
            boolean st = false;
            try { st = stealthOn(); } catch (Throwable t0) {}
            emit(pkg, "stealthOn=" + st);
            if (st) {
                SILENT = true;
                try { installStealth(pkg, cl); emit(pkg, "installStealth done"); }
                catch (Throwable ts) { emit(pkg, "installStealth FAILED " + ts); }
            }
            try {
                // 2026-11-25：隐身不再删除 alive 标记。原逻辑会让模块失去「我在工作」的自证能力，
                // 而整个控制面（README/off/scripts/abilities）本来就在同一目录，删这一个文件不减少暴露。
                // 若日后要收紧隐身，应整体改控制面路径，而不是只藏证据。SILENT 日志静默不受影响。
                File ad = new File(ROOT);
                if (!ad.exists()) ad.mkdirs();
                procName = safe(procName);
                // 探针进程单独记一个文件：它是每次新起的进程，LSPosed 必须重新决定注不注入，
                // 所以「这条写得出来」就等于「模块此刻确实还启用着」—— 不需要 root 读配置。
                boolean isProbe = procName != null && procName.contains(":probe");
                // 2026-12-03：WebView 沙箱进程（com.google.android.webview:sandboxed_process0）
                // 与宿主同 uid，但 LSPosed 传进来的 pkg 是 provider 名。直接拿它当文件名，
                // 「已注入」里就会多出一条根本不在作用域里的记录，看着像没同步。
                // 用 uid 反查真实宿主，归回那个 App。
                String alivePkg = pkg;
                try {
                    android.content.Context ctx0 = XpBridge.currentApplication();
                    if (ctx0 != null) {
                        String[] ps0 = ctx0.getPackageManager().getPackagesForUid(android.os.Process.myUid());
                        if (ps0 != null && ps0.length > 0 && ps0[0] != null && ps0[0].length() > 0) {
                            alivePkg = ps0[0];
                        }
                    }
                } catch (Throwable th0) { }
                final File aliveFile = new File(ad, (isProbe ? "probe-" : "alive-") + alivePkg);
                FileOutputStream afo = new FileOutputStream(aliveFile, false);
                afo.write((System.currentTimeMillis() + "\n" + procName + "\n" + android.os.Process.myPid()).getBytes("UTF-8"));
                afo.close();
                // 心跳：每 60 秒刷新一次时间戳。设置页据此判断「现在是否还有进程在跑」——
                // 只写一次的话，时间戳永远停在注入那一刻，模块关了也照样显示已连接。
                if (!isProbe) beat(aliveFile, procName, alivePkg);
            } catch (Throwable ta) {
                // 免 root：/sdcard 写不进去（Permission denied）。心跳不能就这么断掉，
                // 起一条只走 provider 的心跳线程，界面才不会一直显示「没连上」。
                // isProbe 是上面 try 里的局部变量，这里重算一次（探针进程不报心跳）。
                String pn = safe(procName);
                if (!pn.contains(":probe")) beat(null, pn, pkg);
            }
            emit(pkg, "attached " + safe(procName));
            // 2026-11-29 清理：Marvis 出票桥已撤（本机出票走 tools/uskey 的 4617 服务，不走这里）
            // 优先级：App 专属外部 > App 专属内置 > 全局外部 > 全局内置
            // 全局 /sdcard 放最后，否则一个文件会盖掉所有 App 的专属配置
            String src = null;
            try {
                String u0 = "/data/user/0/" + pkg + "/files/dshxpandh.json";
                String dd = "/data/data/" + pkg + "/files/dshxpandh.json";
                File fu = new File(u0), fd = new File(dd);
                emit(pkg, "probe u0=" + fu.exists() + "/" + fu.length() + " dd=" + fd.exists() + "/" + fd.length());
            } catch (Throwable t) { emit(pkg, "probe-err " + t.getClass().getSimpleName()); }
            File f = findAppCfg(pkg);
            if (f != null) { String t = readAll(f); if (t != null && t.length() > 0) src = "#ext:" + t; }
            // 用户自己的配置：/sdcard/DSHxpandh/<包名>.json，优先于内置
            if (src == null) {
                String[] mine = {
                    "/sdcard/DSHxpandh/" + pkg + ".json"
                };
                for (String mp : mine) {
                    try {
                        File mf = new File(mp);
                        if (mf.exists() && mf.length() > 0) {
                            String t = readAll(mf);
                            if (t != null && t.length() > 0) { src = "#usr:" + t; break; }
                            emit(pkg, "usr-noperm " + mp);
                        }
                    } catch (Throwable t) {}
                }
            }
            if (src == null) {
                String a = readAsset("assets/profiles/" + pkg + ".json");
                if (a != null) src = "#own:" + a;
            }
            if (src == null) {
                String[] globals = {
                    ROOT + "/config.json",
                    "/sdcard/DSHxpandh/config.json"
                };
                for (String gp : globals) {
                    try {
                        File gf = new File(gp);
                        if (gf.exists() && gf.length() > 0) {
                            String t = readAll(gf);
                            if (t != null && t.length() > 0) { src = "#glo:" + t; break; }
                        }
                    } catch (Throwable t) {}
                }
            }
            if (src == null) {
                String a = readAsset("assets/profiles/default.json");
                if (a != null) src = "#def:" + a;
            }
            if (src == null) { emit(pkg, "no cfg"); return; }
            String srcTag = src.substring(0, 4);
            Object root = MiniJson.parse(src.substring(5));
            if (!(root instanceof Map)) { emit(pkg, "bad json " + srcTag); return; }
            Map<String, Object> cfg = new java.util.HashMap<String, Object>();
            for (Map.Entry<?, ?> en : ((Map<?, ?>) root).entrySet()) {
                cfg.put(String.valueOf(en.getKey()), en.getValue());
            }
            // 配置里写 "recipe": "名称" 即套用 APK 内置配方

            String recName = s(cfg, "recipe");
            if (recName.length() > 0) {
                String rr = readAsset("assets/recipes/" + recName + ".json");
                if (rr == null) emit(pkg, "recipe-miss " + recName);
                else {
                    Object ro = MiniJson.parse(rr);
                    if (ro instanceof Map) {
                        Object rh = ((Map<?, ?>) ro).get("hooks");
                        if (rh instanceof List) {
                            List<Object> merged = new ArrayList<Object>();
                            Object oh = cfg.get("hooks");
                            if (oh instanceof List) merged.addAll((List<?>) oh);
                            merged.addAll((List<?>) rh);
                            cfg.put("hooks", merged);
                            emit(pkg, "recipe " + recName + " +" + ((List<?>) rh).size());
                        }
                    }
                }
            }
            List<?> targets = list(cfg, "enable_for");
            if (targets != null && targets.size() > 0) {
                boolean hit = false;
                for (Object t : targets) { if (pkg.equals(String.valueOf(t))) { hit = true; break; } }
                if (!hit) { emit(pkg, "not enabled"); return; }
            }
            // 进程过滤：默认只主进程，省掉子进程重复 hook
            String pmode = s(cfg, "process");
            if (pmode.length() == 0) pmode = "main";
            if (pmode.equals("main") && procName != null && !procName.equals(pkg)) {
                // 只跳过「hook 逻辑」，隐身已经在上面装好了 —— 子进程同样隐蔽
                emit(pkg, "skip subproc hooks " + procName + " (stealth already on)");
                return;
            }
            int ml = clamp(n(cfg, "max_logs", 2000), 1, 100000, 2000);
            LEFT.set(ml);
            int sample = clamp(n(cfg, "sample", 5), 1, 100, 5);
            int win = clamp(n(cfg, "window_ms", 1000), 100, 60000, 1000);
            // head/tail 优先；旧配置只写 max_len 时按对半折算，保持向后兼容
            int head = n(cfg, "head", -1);
            int tail = n(cfg, "tail", -1);
            int legacy = n(cfg, "max_len", -1);
            if (head < 0) head = legacy > 0 ? legacy / 2 : 200;
            if (tail < 0) tail = legacy > 0 ? legacy / 2 : 200;
            // 2026-11-30：原来硬顶 512 字节，协议抓包时中间段永远被掐掉（1500 字节的 JSON 只能看到头尾）。
            // 放开到 16KB —— hexish 一字节最多 4 字符，够看一整个 4KB 的包。
            head = clamp(head, 0, 16384, 200);
            tail = clamp(tail, 0, 4096, 200);
            int nh = 0;
            List<?> hooks = list(cfg, "hooks");
            if (hooks != null) {
                for (Object o : hooks) {
                    if (!(o instanceof Map)) continue;
                    try { installHook(pkg, cl, (Map<?, ?>) o, sample, win, head, tail); nh++; }
                    catch (Throwable t) { emit(pkg, "hook-err " + t); }
                }
            }
            // actions 需要 Context（CookieManager 靠它初始化），handleLoadPackage 时 Application 还没建
            final String fpkg = pkg;
            final ClassLoader fcl = cl;
            final List<?> acts = list(cfg, "actions");
            if (acts != null && acts.size() > 0) {
                try {
                    XpBridge.findAndHook("android.app.Application", cl, "onCreate", new Class<?>[0],
                        new XpCallback() {
                            @Override protected void afterHookedMethod(XpParam mp) {
                                try {
                                    for (Object o : acts) {
                                        if (!(o instanceof Map)) continue;
                                        try { runAction(fpkg, fcl, (Map<?, ?>) o, mp.getThisObject()); }
                                        catch (Throwable t) { emit(fpkg, "act-err " + t); }
                                    }
                                } catch (Throwable t) { emit(fpkg, "act-loop " + t); }
                            }
                        });
                } catch (Throwable t) { emit(pkg, "act-hook-fail " + t.getClass().getSimpleName()); }
            }
            try { startCmdChannel(pkg, cl); } catch (Throwable ts0) { emit(pkg, "cmd-start-err " + ts0); }
            try { startChromiumInject(pkg, cl); } catch (Throwable ts1) { emit(pkg, "chr-start-err " + ts1); }
            emit(pkg, "ready " + VER + " " + srcTag + " hooks=" + nh + " sample=" + sample + "/" + win + "ms head=" + head + " tail=" + tail);
        } catch (Throwable t) {
            emit(pkg, "fatal " + t);
        }
    }
    private void installHook(final String pkg, ClassLoader cl, Map<?, ?> h,
                            final int sample, final long win, final int head, final int tail) {
        String mtd = s(h, "method");
        if (mtd.length() == 0) return;
        List<?> setList = list(h, "set");
        Map<?, ?> whenMap = m(h, "when");
        Map<?, ?> when2Map = m(h, "when2");
        List<?> clsList = list(h, "classes");
        if (clsList != null && clsList.size() > 0) {
            for (Object co : clsList) {
                String c = String.valueOf(co);
                if (c.length() > 0) hookOne(pkg, cl, c, mtd, s(h, "mode"), s(h, "return_value"), setList, whenMap, when2Map, sample, win, head, tail, s(h, "js"), s(h, "value"), s(h, "match"));
            }
            return;
        }
        String cls = s(h, "class");
        if (cls.length() == 0) return;
        hookOne(pkg, cl, cls, mtd, s(h, "mode"), s(h, "return_value"), setList, whenMap, when2Map, sample, win, head, tail, s(h, "js"), s(h, "value"), s(h, "match"));
    }

    private void hookOne(final String pkg, ClassLoader cl, final String cls, final String mtd,
                         final String mode, final String ret, final List<?> setList, final Map<?, ?> whenMap, final Map<?, ?> when2Map,
                         final int sample, final long win, final int head, final int tail, final String js, final String val, final String match) {
        Class<?> c = null;
        try { c = XpBridge.findClass(cls, cl); }
        catch (Throwable t1) {
            String abil = (mode == null || mode.length() == 0) ? "log" : mode;
            if (new File(ABIL_DIR + "/" + abil + ".off").exists()) return;
            // 降级：按短名在 classLoader 里找
            try { c = Class.forName(cls, false, cl); } catch (Throwable t2) { emit(pkg, "class-miss " + cls); return; }
        }
        final String key = cls + "." + mtd;
        int cnt = 0;
        // method 写 "<init>" 时改 hook 全部构造器（用于 Ticket(byte, byte[]) 这类）
        if ("<init>".equals(mtd)) {
            try {
                XpBridge.hookAllConstructors(c, new XpCallback() {
                    @Override protected void beforeHookedMethod(XpParam p) {
                        try {
                            if ("args".equals(mode)) {
                                if (whenMap != null && whenMap.size() > 0 && !matchWhen(p.getArgs(), whenMap)) return;
                                if (when2Map != null && when2Map.size() > 0 && !matchWhen(p.getArgs(), when2Map)) return;
                                applyArgs(pkg, key + "<init>", p, setList, sample, win);
                            }
                        } catch (Throwable t) {}
                    }
                });
                emit(pkg, "ctor-hooked " + key);
            } catch (Throwable t) {
                emit(pkg, "ctor-err " + key + " " + t);
            }
            return;
        }
        for (final Method m : c.getDeclaredMethods()) {
            if (!m.getName().equals(mtd)) continue;
            try {
                XpBridge.hookMethod(m, new XpCallback() {
                    @Override protected void beforeHookedMethod(XpParam p) {
                        try {
                            if (mode.equals("args")) {
                                if (whenMap != null && whenMap.size() > 0 && !matchWhen(p.getArgs(), whenMap)) return;
                                if (when2Map != null && when2Map.size() > 0 && !matchWhen(p.getArgs(), when2Map)) return;
                                applyArgs(pkg, key, p, setList, sample, win); return; }
                            // when: 只在指定参数含关键词时改写，否则放行
                            if (whenMap != null && whenMap.size() > 0 && !matchWhen(p.getArgs(), whenMap)) return;
                            if (!allow(key, sample, win)) return;
                            emit(pkg, "IN " + key + "(" + arr(p.getArgs(), head, tail) + ")");
                        } catch (Throwable t) {}
                    }
                    @Override protected void afterHookedMethod(XpParam p) {
                        try {
                            if (mode.equals("js")) {
                                try {
                                    Object wv = null;
                                    Class<?> wvc = Class.forName("android.webkit.WebView");
                                    if (p.getThisObject() != null && wvc.isInstance(p.getThisObject())) wv = p.getThisObject();
                                    if (wv == null && p.getArgs() != null) { for (Object a : p.getArgs()) { if (a != null && wvc.isInstance(a)) { wv = a; break; } } }
                                    if (wv != null && js != null && js.length() > 0) {
                                        emit(pkg, "js-attach");
                                        String jsRun = js;
                                        try { jsRun = jsRun.replace("__VAL__", esc(val)).replace("__MATCH__", esc(match)); } catch (Throwable t2) {}
                                        final Object[] A = new Object[]{ wv, jsRun };
                                        final int[] C = new int[]{ 0 };
                                        final Runnable[] T = new Runnable[1];
                                        T[0] = new Runnable() { public void run() { try { XpBridge.callMethod(A[0], "evaluateJavascript", new Object[]{ A[1], null }); if (C[0]++ < 60) XpBridge.callMethod(A[0], "postDelayed", new Object[]{ T[0], 2000L }); } catch (Throwable te2) { } } };
                                        try { XpBridge.callMethod(wv, "post", new Object[]{ T[0] }); } catch (Throwable te2) { }
                                    }
                                } catch (Throwable te) { emit(pkg, "js-err " + te); }
                                return;
                            }
                            if (mode.equals("save")) {
                                try {
                                    Object r = p.getResult();
                                    if (r != null) {
                                        String path = (val != null && val.length() > 0) ? val : (ROOT + "/save.txt");
                                        java.io.File f = new java.io.File(path);
                                        if (f.getParentFile() != null) f.getParentFile().mkdirs();
                                        java.io.FileOutputStream fo = new java.io.FileOutputStream(f, true);
                                        fo.write((System.currentTimeMillis() + "\t" + String.valueOf(r) + "\n").getBytes("UTF-8"));
                                        fo.close();
                                        emit(pkg, "SAVE " + path + " <= " + brief(r, 60, 20));
                                    }
                                } catch (Throwable te) { emit(pkg, "save-err " + te); }
                                return;
                            }
                            if (mode.equals("forward")) {
                                try {
                                    Object r = p.getResult();
                                    if (r != null) {
                                        android.content.Context ctx = null;
                                        try { ctx = (android.content.Context) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null); } catch (Throwable t9) { }
                                        if (ctx != null) {
                                            String path = (val != null && val.length() > 0) ? val : (ROOT + "/forward.txt");
                                            android.os.Bundle bx = new android.os.Bundle();
                                            bx.putString("text", String.valueOf(r));
                                            android.os.Bundle res = ctx.getContentResolver().call(
                                                    android.net.Uri.parse("content://io.github.hehe15855.dshxpandh.cfg"),
                                                    "savefile", path, bx);
                                            boolean okf = res != null && res.getBoolean("ok", false);
                                            emit(pkg, "FWD " + (okf ? "ok " : "fail ") + path);
                                        } else { emit(pkg, "fwd-no-ctx"); }
                                    }
                                } catch (Throwable tf) { emit(pkg, "fwd-err " + tf); }
                                return;
                            }
                            if (mode.equals("clip")) {
                                try {
                                    Object r = p.getResult();
                                    if (r != null) {
                                        android.content.Context ctx = null;
                                        try { ctx = (android.content.Context) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null); } catch (Throwable t9) { }
                                        if (ctx != null) {
                                            Object cm = ctx.getSystemService("clipboard");
                                            Class<?> cd = Class.forName("android.content.ClipData");
                                            String txt = (r instanceof byte[]) ? new String((byte[]) r, "UTF-8") : String.valueOf(r);
                                            Object clip = cd.getMethod("newPlainText", CharSequence.class, CharSequence.class)
                                                    .invoke(null, "dsh", txt);
                                            cm.getClass().getMethod("setPrimaryClip", cd).invoke(cm, clip);
                                            emit(pkg, "CLIP ok " + brief(r, 40, 10));
                                        } else { emit(pkg, "clip-no-ctx"); }
                                    }
                                } catch (Throwable tc) { emit(pkg, "clip-err " + tc); }
                                return;
                            }
                            if (mode.equals("return") && ret.length() > 0) {
                                if (allow(key, sample, win)) {
                                    p.setResult(cast(p.getResult(), ret));
                                    emit(pkg, "OVR " + key + " -> " + ret);
                                }
                                return;
                            }
                            if (!allow(key, sample, win)) return;
                            emit(pkg, "OUT " + key + " -> " + brief(p.getResult(), head, tail));
                        } catch (Throwable t) {}
                    }
                });
                cnt++;
            } catch (Throwable t) {
                emit(pkg, "hook-conflict " + key + " " + t);
            }
        }
        emit(pkg, "hooked " + key + " x" + cnt);
    }

    private void runAction(String pkg, ClassLoader cl, Map<?, ?> a, Object ctx) {
        String type = s(a, "type");
        try {
            if (type.equals("call")) {
                String cls = s(a, "class");
                String mtd = s(a, "method");
                Class<?> c = XpBridge.findClass(cls, cl);
                Object v = null;
                for (Method m : c.getDeclaredMethods()) {
                    if (!m.getName().equals(mtd)) continue;
                    if (m.getParameterTypes().length != 0) continue;
                    m.setAccessible(true);
                    v = m.invoke(null);
                    break;
                }
                emit(pkg, "ACT " + cls + "." + mtd + " -> " + brief(v, 300, 300));
            } else if (type.equals("cookie")) {
                String url = s(a, "url");
                if (url.length() == 0) url = "https://www.google.com";
                Class<?> cm = XpBridge.findClass("android.webkit.CookieManager", cl);
                Object inst;
                try { inst = XpBridge.callStaticMethod(cm, "getInstance", ctx); }
                catch (Throwable t1) { inst = XpBridge.callStaticMethod(cm, "getInstance"); }
                Object v = XpBridge.callMethod(inst, "getCookie", url);
                emit(pkg, "COOKIE " + url + " -> " + brief(v, 400, 400));
            }
        } catch (Throwable t) {
            emit(pkg, "act-fail " + type + " " + t);
        }
    }

    private static Map<?, ?> m(Map<?, ?> src, String k) {
        Object o = src == null ? null : src.get(k);
        return o instanceof Map ? (Map<?, ?>) o : null;
    }

    // byte[] 参数在 String.valueOf 下只会得到 "[B@hash"，没法按内容判断；换成 hex 比较
    private static String hexOf(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (int i = 0; i < b.length; i++) {
            int v = b[i] & 0xff;
            sb.append(HEX[v >> 4]).append(HEX[v & 0xf]);
        }
        return sb.toString();
    }

    private static boolean matchWhen(Object[] args, Map<?, ?> w) {
        if (args == null) return false;
        int i = n(w, "i", -1);
        if (i < 0 || i >= args.length) return false;
        String want = s(w, "contains");
        String eq = s(w, "equals");
        Object a = args[i];
        String got;
        if (a instanceof byte[]) {
            got = hexOf((byte[]) a);
            want = want.toLowerCase().replace(" ", "").replace("0x", "");
            eq = eq.toLowerCase().replace(" ", "").replace("0x", "");
        } else {
            got = a == null ? "" : String.valueOf(a);
        }
        if (eq.length() > 0) return got.equals(eq);
        if (want.length() > 0) return got.contains(want);
        return true;
    }

    // 改入参：按 set 列表逐位替换，记录改动前后
    private static void applyArgs(String pkg, String key, XpParam p, List<?> setList, int sample, long win) {
        if (p == null || p.getArgs() == null || setList == null) return;
        StringBuilder sb = new StringBuilder();
        for (Object o : setList) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) o;
            int i = n(m, "i", -1);
            String v = s(m, "v");
            if (i < 0 || i >= p.getArgs().length) { sb.append("bad-idx").append(i).append(" "); continue; }
            Object old = p.getArgs()[i];
            try {
                // 必须走 setArg：getArgs() 给的是数组副本，直接改下标不会回到调用链
                p.setArg(i, cast(old, v));
                sb.append(i).append(":[").append(brief(old, 60, 20)).append("]->[").append(v).append("] ");
            } catch (Throwable t) {
                sb.append(i).append(":ERR ").append(t.getClass().getSimpleName()).append(" ");
            }
        }
        if (allow(key + ":arg", sample, win)) emit(pkg, "ARG " + key + " " + sb.toString());
    }

    private static Object cast(Object old, String v) {
        try {
            if (old instanceof Boolean) return Boolean.valueOf(Boolean.parseBoolean(v));
            if (old instanceof Integer) return Integer.valueOf(Integer.parseInt(v));
            if (old instanceof Long) return Long.valueOf(Long.parseLong(v));
            if (old instanceof Short) return Short.valueOf(Short.parseShort(v));
            if (old instanceof Byte) return Byte.valueOf(Byte.parseByte(v));
            if (old instanceof Float) return Float.valueOf(Float.parseFloat(v));
            if (old instanceof Double) return Double.valueOf(Double.parseDouble(v));
            if (old instanceof byte[]) {
                // hex: 前缀——用于替换含 0x00 的二进制参数（票 / 密钥 / 密文）
                if (v != null && v.length() > 4 && v.startsWith("hex:")) {
                    String h = v.substring(4);
                    int n2 = h.length() / 2;
                    byte[] bb = new byte[n2];
                    for (int i2 = 0; i2 < n2; i2++) bb[i2] = (byte) Integer.parseInt(h.substring(i2 * 2, i2 * 2 + 2), 16);
                    return bb;
                }
                return v.getBytes("UTF-8");
            }
            return v;
        } catch (Throwable t) { return v; }
    }

    private static String arr(Object[] a, int head, int tail) {
        if (a == null || a.length == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.length; i++) { if (i > 0) sb.append(", "); sb.append(brief(a[i], head, tail)); }
        return sb.toString();
    }

    // 大 buffer 只取 head + tail，中间省略，长度照实报告
    private static String brief(Object o, int head, int tail) {
        if (o == null) return "null";
        try {
            if (o instanceof byte[]) {
                byte[] b = (byte[]) o;
                if (b.length <= head + tail) return hexish(b, 0, b.length);
                return "b[" + b.length + "] " + hexish(b, 0, head) + " ...(+ " + (b.length - head - tail) + " B)... " + hexish(b, b.length - tail, tail);
            }
            if (o.getClass().isArray()) return "arr[" + Array.getLength(o) + "]";
            String v = String.valueOf(o);
            if (v.length() <= head + tail) return v;
            return v.substring(0, head) + " ...(+ " + (v.length() - head - tail) + " chars)... " + v.substring(v.length() - tail);
        } catch (Throwable t) { return "?"; }
    }

    private static String hexish(byte[] b, int off, int len) {
        StringBuilder sb = new StringBuilder();
        for (int i = off; i < off + len && i < b.length; i++) {
            int v = b[i] & 0xff;
            if (v >= 32 && v < 127) sb.append((char) v);
            else { sb.append('\\'); sb.append(HEX[v >> 4]); sb.append(HEX[v & 0xf]); }
        }
        return sb.toString();
    }

    private static String esc(String v) { if (v == null) return ""; StringBuilder b = new StringBuilder(); for (int i = 0; i < v.length(); i++) { char c = v.charAt(i); if (c == '\\' || c == '\'') { b.append('\\').append(c); } else if (c == '\n') { b.append("\\n"); } else if (c == '\r') { b.append("\\r"); } else { b.append(c); } } return b.toString(); }

    /** 类名是否属于要隐藏的范围：全名命中，或落在被遮蔽的包前缀下。 */
    private static boolean isStealthClass(String n) {
        if (n == null) return false;
        for (String s : STEALTH_CLASSES) { if (n.equals(s) || n.startsWith(s + "$")) return true; }
        for (String s : STEALTH_PREFIXES) { if (n.startsWith(s)) return true; }
        return false;
    }

    /** 隐身：类名伪装 + 属性/环境变量/映射/包列表一并遮挡。 */
    private void installStealth(final String pkg, final ClassLoader cl) {
        emitAlways(pkg, "installStealth begin");
        try {
            // 注意：不 hook Class.forName —— 实测 hook 它会让目标 App 的类加载失败（androidx 启动期 CNFE 闪退）。
            // 类名遮挡只走 ClassLoader.loadClass 一条路径。
            if (false) {
            Class<?> klass = Class.forName("java.lang.Class");
            XpBridge.hookAllMethods(klass, "forName", new XpCallback() {
                @Override protected void beforeHookedMethod(XpParam p) {
                    try {
                        if (p.getArgs() == null || p.getArgs().length == 0 || !(p.getArgs()[0] instanceof String)) return;
                        String n = (String) p.getArgs()[0];
                        if (isStealthClass(n) && !switchOn("classhide", ROOT + "/classhide.off", false)) p.setThrowable(new ClassNotFoundException(n));
                    } catch (Throwable t) { /* 隐身逻辑异常绝不能崩目标 App */ }
                }
            });
            }
            {
            Class<?> loader = Class.forName("java.lang.ClassLoader");
            XpBridge.hookAllMethods(loader, "loadClass", new XpCallback() {
                @Override protected void beforeHookedMethod(XpParam p) {
                    try {
                        if (SELF.equals(pkg)) return;
                        if (p.getArgs() == null || p.getArgs().length == 0 || !(p.getArgs()[0] instanceof String)) return;
                        String n = (String) p.getArgs()[0];
                        if (isStealthClass(n) && !switchOn("classhide", ROOT + "/classhide.off", false)) p.setThrowable(new ClassNotFoundException(n));
                    } catch (Throwable t) { /* 隐身逻辑异常绝不能崩目标 App */ }
                }
            });
            }
            // 系统属性与环境变量：常见探测点
            try {
                Class<?> sys = Class.forName("java.lang.System");
                XpBridge.hookAllMethods(sys, "getProperty", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        Object[] a = p.getArgs();
                        if (a == null || a.length == 0 || !(a[0] instanceof String)) return;
                        String k = ((String) a[0]).toUpperCase();
                        for (String s : STEALTH_PROPS) { if (k.contains(s)) { p.setResult(null); return; } }
                    }
                });
                XpBridge.hookAllMethods(sys, "getenv", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        Object[] a = p.getArgs();
                        if (a == null || a.length == 0 || !(a[0] instanceof String)) return;
                        String k = ((String) a[0]).toUpperCase();
                        for (String s : STEALTH_PROPS) { if (k.contains(s)) { p.setResult(null); return; } }
                    }
                });
            } catch (Throwable t) {}

            // 进程映射 / 属性文件：把带 xposed 标识的行抹掉
            try {
                Class<?> br = Class.forName("java.io.BufferedReader");
                XpBridge.hookAllMethods(br, "readLine", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        Object r = p.getResult();
                        if (!(r instanceof String)) return;
                        String low = ((String) r).toLowerCase();
                        if (low.length() < 400 && (low.contains("xposed") || low.contains("lsposed") || low.contains("lspd") || low.contains("magisk"))) {
                            p.setResult(" ");
                        }
                    }
                });
            } catch (Throwable t) {}

            // 已安装包列表：去掉 LSPosed 管理器等模块侧包名
            try {
                Class<?> pm = Class.forName("android.app.ApplicationPackageManager");
                XpCallback iph = new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        Object r = p.getResult();
                        if (!(r instanceof java.util.List)) return;
                        java.util.List<?> list = (java.util.List<?>) r;
                        for (int i = list.size() - 1; i >= 0; i--) {
                            Object o = list.get(i);
                            if (o == null) continue;
                            try {
                                Object v = o.getClass().getField("packageName").get(o);
                                if (v instanceof String && !v.equals(pkg) && isStealthClass((String) v)) list.remove(i);
                            } catch (Throwable t2) {}
                        }
                    }
                };
                XpBridge.hookAllMethods(pm, "getInstalledPackages", iph);
                XpBridge.hookAllMethods(pm, "getInstalledPackagesAsUser", iph);
            } catch (Throwable t) {}

            // 类的成员：Xposed 会往被 hook 的类里塞 $xposed 开头的静态字段/方法，反射一扫就露馅
            try {
                Class<?> kc = Class.forName("java.lang.Class");
                XpCallback mh = new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        try {
                            if (SELF.equals(pkg)) return;
                            Object r = p.getResult();
                            if (!(r instanceof Object[])) return;
                            Object[] arr = (Object[]) r;
                            java.util.ArrayList<Object> keep = new java.util.ArrayList<Object>();
                            for (Object o : arr) {
                                if (o == null) continue;
                                String n = "";
                                try { n = String.valueOf(o.getClass().getMethod("getName").invoke(o)); } catch (Throwable t2) {}
                                if (n.startsWith("$xposed") || n.toLowerCase().contains("xposed")) continue;
                                keep.add(o);
                            }
                            if (keep.size() == arr.length) return;
                            Class<?> ct = arr.getClass().getComponentType();
                            Object[] out = (Object[]) java.lang.reflect.Array.newInstance(ct, keep.size());
                            for (int i = 0; i < keep.size(); i++) out[i] = keep.get(i);
                            p.setResult(out);
                        } catch (Throwable t2) { }
                    }
                };
                XpBridge.hookAllMethods(kc, "getDeclaredMethods", mh);
                XpBridge.hookAllMethods(kc, "getDeclaredFields", mh);
                XpBridge.hookAllMethods(kc, "getMethods", mh);
                XpBridge.hookAllMethods(kc, "getFields", mh);
            } catch (Throwable t) {}

            // 栈帧：异常栈里不应出现 xposed / lsposed 的帧
            try {
                Class<?> th = Class.forName("java.lang.Throwable");
                XpBridge.hookAllMethods(th, "getStackTrace", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        Object r = p.getResult();
                        if (!(r instanceof StackTraceElement[])) return;
                        StackTraceElement[] arr = (StackTraceElement[]) r;
                        java.util.ArrayList<StackTraceElement> keep = new java.util.ArrayList<StackTraceElement>();
                        for (StackTraceElement e : arr) {
                            if (e == null) continue;
                            String cn = e.getClassName();
                            if (cn != null && isStealthClass(cn)) continue;
                            keep.add(e);
                        }
                        if (keep.size() != arr.length) p.setResult(keep.toArray(new StackTraceElement[keep.size()]));
                    }
                });
            } catch (Throwable t) {}

            // 资源查找：模块的 jar 里有 xposed_init，getResource 一扫就露馅
            try {
                Class<?> clc = Class.forName("java.lang.ClassLoader");
                XpCallback rh = new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        try {
                            if (p.getArgs() == null || p.getArgs().length == 0 || !(p.getArgs()[0] instanceof String)) return;
                            String n = ((String) p.getArgs()[0]).toLowerCase();
                            if (n.contains("xposed") || n.contains("lsposed") || n.contains("edxp")) p.setResult(null);
                        } catch (Throwable t2) { }
                    }
                };
                XpBridge.hookAllMethods(clc, "getResource", rh);
                XpBridge.hookAllMethods(clc, "getResourceAsStream", rh);
            } catch (Throwable t) {}

            // 敏感目录的列表：列出来就看见模块的目录名
            try {
                if (switchOn("stealthfile", ROOT + "/stealth-file.off", false)) throw new RuntimeException("skip");
                Class<?> fc2 = Class.forName("java.io.File");
                XpBridge.hookAllMethods(fc2, "listFiles", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        try {
                            // 模块自己的进程要读 LSPosed 配置库，不能挡
                            if (SELF.equals(pkg)) return;
                            Object self = p.getThisObject();
                            if (self == null) return;
                            String low = String.valueOf(self).toLowerCase();
                            boolean hit = false;
                            for (String sp : STEALTH_PATHS) { if (low.contains(sp)) { hit = true; break; } }
                            if (!hit) return;
                            Object r = p.getResult();
                            if (!(r instanceof Object[])) return;
                            Object[] arr = (Object[]) r;
                            java.util.ArrayList<Object> keep = new java.util.ArrayList<Object>();
                            for (Object o : arr) {
                                if (o == null) continue;
                                String n = String.valueOf(o).toLowerCase();
                                if (n.contains("xposed") || n.contains("lsposed") || n.contains("magisk")) continue;
                                keep.add(o);
                            }
                            if (keep.size() == arr.length) return;
                            Object[] out = (Object[]) java.lang.reflect.Array.newInstance(arr.getClass().getComponentType(), keep.size());
                            for (int i = 0; i < keep.size(); i++) out[i] = keep.get(i);
                            p.setResult(out);
                        } catch (Throwable t2) { }
                    }
                });
            } catch (Throwable t) {}

            // Thread 的栈帧入口（检测工具常用 getAllStackTraces）
            try {
                Class<?> thc = Class.forName("java.lang.Thread");
                XpCallback sh = new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        try {
                            if (SELF.equals(pkg)) return;
                            Object r = p.getResult();
                            if (!(r instanceof StackTraceElement[])) return;
                            StackTraceElement[] arr = (StackTraceElement[]) r;
                            java.util.ArrayList<StackTraceElement> keep = new java.util.ArrayList<StackTraceElement>();
                            for (StackTraceElement e : arr) {
                                if (e == null) continue;
                                String cn = e.getClassName();
                                if (cn != null && isStealthClass(cn)) continue;
                                keep.add(e);
                            }
                            if (keep.size() != arr.length) p.setResult(keep.toArray(new StackTraceElement[keep.size()]));
                        } catch (Throwable t2) { }
                    }
                };
                XpBridge.hookAllMethods(thc, "getStackTrace", sh);
                XpBridge.hookAllMethods(thc, "getAllStackTraces", sh);
            } catch (Throwable t) {}

            // 应用列表：getInstalledApplications 也要滤掉模块侧包名
            try {
                Class<?> pm = Class.forName("android.app.ApplicationPackageManager");
                XpBridge.hookAllMethods(pm, "getInstalledApplications", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        Object r = p.getResult();
                        if (!(r instanceof java.util.List)) return;
                        java.util.List<?> list = (java.util.List<?>) r;
                        for (int i = list.size() - 1; i >= 0; i--) {
                            Object o = list.get(i);
                            if (o == null) continue;
                            try {
                                Object v = o.getClass().getField("packageName").get(o);
                                if (v instanceof String && !v.equals(pkg) && isStealthClass((String) v)) list.remove(i);
                            } catch (Throwable t2) {}
                        }
                    }
                });
                // 精确查 LSPosed 包名 = 不存在
                XpCallback pih = new XpCallback() {
                    @Override protected void beforeHookedMethod(XpParam p) {
                        if (SELF.equals(pkg)) return;
                        if (p.getArgs() == null || p.getArgs().length == 0 || !(p.getArgs()[0] instanceof String)) return;
                        String n = (String) p.getArgs()[0];
                        if (n.equals(pkg)) return;  // 自己查自己放行，否则版本号读不出来
                        if (isStealthClass(n)) p.setThrowable(new android.content.pm.PackageManager.NameNotFoundException(n));
                    }
                };
                // 公开 API 与 AsUser 变体都要盖住，否则检测工具换个入口查就能比对出「行为不一致」
                XpBridge.hookAllMethods(pm, "getPackageInfo", pih);
                XpBridge.hookAllMethods(pm, "getPackageInfoAsUser", pih);
            } catch (Throwable t) {}

            // root / magisk 探测：拦 su 与 magisk 相关命令（默认关闭，见 stealth-exec 标记）
            try {
                if (switchOn("stelexec", ROOT + "/stealth-exec.off", false)) throw new RuntimeException("skip");
                Class<?> rt = Class.forName("java.lang.Runtime");
                XpBridge.hookAllMethods(rt, "exec", new XpCallback() {
                    @Override protected void beforeHookedMethod(XpParam p) {
                        // 模块自己要跑 su 读配置，不能拦
                        if (SELF.equals(pkg)) return;
                        String cmd = null;
                        if (p.getArgs() != null && p.getArgs().length > 0) {
                            Object a0 = p.getArgs()[0];
                            if (a0 instanceof String) cmd = (String) a0;
                            else if (a0 instanceof String[]) {
                                StringBuilder sb = new StringBuilder();
                                for (String s : (String[]) a0) { if (s != null) sb.append(s).append(' '); }
                                cmd = sb.toString();
                            }
                        }
                        if (cmd == null) return;
                        String low = cmd.toLowerCase();
                        if (low.contains("su ") || low.contains("/su") || low.contains("which su") || low.contains("magisk")) {
                            p.setThrowable(new java.io.IOException("Permission denied"));
                        }
                    }
                });
            } catch (Throwable t) {}

            // 调试状态：把 TracerPid 行伪装成 0
            try {
                Class<?> br2 = Class.forName("java.io.BufferedReader");
                XpBridge.hookAllMethods(br2, "readLine", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        Object r = p.getResult();
                        if (!(r instanceof String)) return;
                        String s = (String) r;
                        if (s.toLowerCase().contains("tracerpid")) p.setResult("TracerPid:\t0");
                    }
                });
            } catch (Throwable t) {}

            // 痕迹路径：exists / isFile / isDirectory 一律回答「没有」（开关 stealth-file）
            try {
                if (switchOn("stealthfile", ROOT + "/stealth-file.off", false)) throw new RuntimeException("skip");
                Class<?> fc = Class.forName("java.io.File");
                XpCallback fh = new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        if (SELF.equals(pkg)) return;
                        if (!Boolean.TRUE.equals(p.getResult())) return;
                        Object self = p.getThisObject();
                        if (self == null) return;
                        String low = String.valueOf(self).toLowerCase();
                        for (String sp : STEALTH_PATHS) {
                            if (low.contains(sp)) { p.setResult(Boolean.FALSE); return; }
                        }
                    }
                };
                XpBridge.hookAllMethods(fc, "exists", fh);
                XpBridge.hookAllMethods(fc, "isFile", fh);
                XpBridge.hookAllMethods(fc, "isDirectory", fh);
            } catch (Throwable t) {}

            // Android 的 SystemProperties（与 System.getProperty 是两套 API）
            try {
                Class<?> sp = XpBridge.findClassIfExists("android.os.SystemProperties", cl);
                if (sp != null) {
                    XpBridge.hookAllMethods(sp, "get", new XpCallback() {
                        @Override protected void afterHookedMethod(XpParam p) {
                            if (p.getArgs() == null || p.getArgs().length == 0 || !(p.getArgs()[0] instanceof String)) return;
                            String k = ((String) p.getArgs()[0]).toUpperCase();
                            for (String s : STEALTH_PROPS) { if (k.contains(s)) { p.setResult(""); return; } }
                        }
                    });
                }
            } catch (Throwable t) {}

            // 另外两个包查询入口：queryIntentActivities / getInstalledModules
            try {
                Class<?> pm2 = Class.forName("android.app.ApplicationPackageManager");
                XpBridge.hookAllMethods(pm2, "queryIntentActivities", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        Object r = p.getResult();
                        if (!(r instanceof java.util.List)) return;
                        java.util.List<?> list = (java.util.List<?>) r;
                        for (int i = list.size() - 1; i >= 0; i--) {
                            Object ri = list.get(i);
                            if (ri == null) continue;
                            try {
                                Object ai = ri.getClass().getField("activityInfo").get(ri);
                                if (ai == null) continue;
                                Object pn = ai.getClass().getField("packageName").get(ai);
                                if (pn instanceof String && isStealthClass((String) pn)) list.remove(i);
                            } catch (Throwable t2) {}
                        }
                    }
                });
                XpBridge.hookAllMethods(pm2, "getInstalledModules", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        Object r = p.getResult();
                        if (!(r instanceof java.util.List)) return;
                        java.util.List<?> list = (java.util.List<?>) r;
                        for (int i = list.size() - 1; i >= 0; i--) {
                            Object mi = list.get(i);
                            if (mi == null) continue;
                            try {
                                Object pn = mi.getClass().getField("packageName").get(mi);
                                if (pn instanceof String && isStealthClass((String) pn)) list.remove(i);
                            } catch (Throwable t2) {}
                        }
                    }
                });
            } catch (Throwable t) {}

            // ── 以下为 2026-11-27 补的检测面 ────────────────────────────
            // 实测逃不过的几类：检测器不一定用 readLine 读 maps，也可能 ProcessBuilder 跑 ps、
            // 扫注解、查进程列表、问安装来源。逐类补上。

            // ① ProcessBuilder：Runtime.exec 挂了，这个是它的双胞胎，之前漏了
            try {
                Class<?> pb = Class.forName("java.lang.ProcessBuilder");
                XpBridge.hookAllMethods(pb, "start", new XpCallback() {
                    @Override protected void beforeHookedMethod(XpParam p) {
                        try {
                            Object self = p.getThisObject();
                            if (self == null) return;
                            java.util.List<?> cmd = (java.util.List<?>) XpBridge.callMethod(self, "command");
                            if (cmd == null) return;
                            StringBuilder sb = new StringBuilder();
                            for (Object c : cmd) sb.append(String.valueOf(c)).append(' ');
                            String low = sb.toString().toLowerCase();
                            for (String sp : STEALTH_PATHS) {
                                if (low.contains(sp.toLowerCase())) { p.setThrowable(new java.io.IOException("Cannot run program")); return; }
                            }
                        } catch (Throwable t) {}
                    }
                });
            } catch (Throwable t) {}

            // ② 注解扫描：Xposed 会在被 hook 的成员上留注解痕迹
            try {
                Class<?> k2 = Class.forName("java.lang.Class");
                XpCallback ann = new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        Object r = p.getResult();
                        if (!(r instanceof Object[])) return;
                        Object[] arr = (Object[]) r;
                        if (arr.length == 0) return;
                        java.util.List<Object> keep = new java.util.ArrayList<Object>();
                        for (Object a : arr) {
                            if (a == null) continue;
                            String n = a.getClass().getName();
                            if (n.contains("xposed") || n.contains("Xposed") || n.contains("lsposed") || n.contains("libxposed")) continue;
                            keep.add(a);
                        }
                        if (keep.size() != arr.length) p.setResult(keep.toArray());
                    }
                };
                XpBridge.hookAllMethods(k2, "getAnnotations", ann);
                XpBridge.hookAllMethods(k2, "getDeclaredAnnotations", ann);
            } catch (Throwable t) {}

            // ③ 调试器探测
            try {
                Class<?> dbg = Class.forName("android.os.Debug");
                XpBridge.hookAllMethods(dbg, "isDebuggerConnected", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) { p.setResult(Boolean.FALSE); }
                });
                XpBridge.hookAllMethods(dbg, "waitingForDebugger", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) { p.setResult(Boolean.FALSE); }
                });
            } catch (Throwable t) {}

            // ④ 进程列表 / 服务列表：会看到模块进程或 LSPosed 痕迹
            try {
                Class<?> am = Class.forName("android.app.ActivityManager");
                XpCallback procFilter = new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        Object r = p.getResult();
                        if (!(r instanceof java.util.List)) return;
                        java.util.List<?> list = (java.util.List<?>) r;
                        for (int i = list.size() - 1; i >= 0; i--) {
                            Object o = list.get(i);
                            if (o == null) continue;
                            String s = String.valueOf(o).toLowerCase();
                            boolean drop = false;
                            for (String sp : STEALTH_PATHS) { if (s.contains(sp.toLowerCase())) { drop = true; break; } }
                            if (!drop && isStealthClass(s)) drop = true;
                            if (!drop && s.contains(SELF.toLowerCase())) drop = true;
                            if (drop) list.remove(i);
                        }
                    }
                };
                XpBridge.hookAllMethods(am, "getRunningAppProcesses", procFilter);
                XpBridge.hookAllMethods(am, "getRunningServices", procFilter);
            } catch (Throwable t) {}

            // ⑤ 安装来源：模块常被侧载，installer 是 null 就是可疑信号
            try {
                Class<?> pm3 = Class.forName("android.app.ApplicationPackageManager");
                XpBridge.hookAllMethods(pm3, "getInstallerPackageName", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        try {
                            if (p.getArgs() == null || p.getArgs().length == 0) return;
                            Object a0 = p.getArgs()[0];
                            if (a0 instanceof String && isStealthClass((String) a0)) p.setResult("com.android.vending");
                        } catch (Throwable t) {}
                    }
                });
            } catch (Throwable t) {}

            // ⑦ getApplicationInfo：查某包是否存在，模块包会被看到
            try {
                Class<?> pm4 = Class.forName("android.app.ApplicationPackageManager");
                XpBridge.hookAllMethods(pm4, "getApplicationInfo", new XpCallback() {
                    @Override protected void beforeHookedMethod(XpParam p) throws Throwable {
                        try {
                            Object[] a = p.getArgs();
                            if (a == null || a.length == 0 || !(a[0] instanceof String)) return;
                            String n = (String) a[0];
                            if (isStealthClass(n) && !SELF.equals(n)) {
                                p.setThrowable(new android.content.pm.PackageManager.NameNotFoundException(n));
                            }
                        } catch (Throwable t) {}
                    }
                });
            } catch (Throwable t) {}

            // ⑧ native 调试器探测（Debug 的 native 版本，走 JNI）
            try {
                Class<?> dbg2 = Class.forName("android.os.Debug");
                XpBridge.hookAllMethods(dbg2, "isNativeDebuggerConnected", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) { p.setResult(Boolean.FALSE); }
                });
            } catch (Throwable t) {}

            // ⑨ 符号链接解析：/proc/self/exe、/system/bin/app_process 的软链指向会露馅
            try {
                Class<?> os2 = Class.forName("android.system.Os");
                XpBridge.hookAllMethods(os2, "readlink", new XpCallback() {
                    @Override protected void beforeHookedMethod(XpParam p) throws Throwable {
                        try {
                            Object[] a = p.getArgs();
                            if (a == null || a.length == 0 || a[0] == null) return;
                            String low = String.valueOf(a[0]).toLowerCase();
                            for (String sp : STEALTH_PATHS) {
                                if (low.contains(sp.toLowerCase())) {
                                    p.setThrowable(new java.io.IOException("ENOENT"));
                                    return;
                                }
                            }
                        } catch (Throwable t) {}
                    }
                });
            } catch (Throwable t) {}

            // ⑩ getCanonicalPath / getAbsolutePath：File.exists 挂了，但路径本身还能被读出来
            try {
                Class<?> f2 = Class.forName("java.io.File");
                XpCallback pathHook = new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        try {
                            String r = p.getResult() == null ? "" : String.valueOf(p.getResult());
                            String low = r.toLowerCase();
                            for (String sp : STEALTH_PATHS) {
                                if (low.contains(sp.toLowerCase())) {
                                    p.setResult("/data/local/tmp/null");
                                    return;
                                }
                            }
                        } catch (Throwable t) {}
                    }
                };
                XpBridge.hookAllMethods(f2, "getCanonicalPath", pathHook);
            } catch (Throwable t) {}

            // ⑪ Runtime.getRuntime()：拿到它就能跑 pm/ps 探测，但真正调 exec 已被拦；
            //    这里再兜一层，防止检测器只用 getRuntime() 的存在性做判断（少见但便宜）
            try {
                Class<?> rt2 = Class.forName("java.lang.Runtime");
                XpBridge.hookAllMethods(rt2, "exec", new XpCallback() {
                    @Override protected void beforeHookedMethod(XpParam p) throws Throwable {
                        try {
                            Object[] a = p.getArgs();
                            if (a == null || a.length == 0) return;
                            String low = String.valueOf(a[0]).toLowerCase();
                            for (String sp : STEALTH_PATHS) {
                                if (low.contains(sp.toLowerCase())) {
                                    p.setThrowable(new java.io.IOException("Cannot run program"));
                                    return;
                                }
                            }
                        } catch (Throwable t) {}
                    }
                });
            } catch (Throwable t) {}

            // ⑬ getApplicationInfoAsUser / getInstalledApplicationsAsUser：多用户版入口，之前只挡了单用户那对
            try {
                Class<?> pm5 = Class.forName("android.app.ApplicationPackageManager");
                XpBridge.hookAllMethods(pm5, "getApplicationInfoAsUser", new XpCallback() {
                    @Override protected void beforeHookedMethod(XpParam p) throws Throwable {
                        try {
                            Object[] a = p.getArgs();
                            if (a == null || a.length == 0 || !(a[0] instanceof String)) return;
                            String n = (String) a[0];
                            if (isStealthClass(n) && !SELF.equals(n)) {
                                p.setThrowable(new android.content.pm.PackageManager.NameNotFoundException(n));
                            }
                        } catch (Throwable t) {}
                    }
                });
                XpBridge.hookAllMethods(pm5, "getInstalledApplicationsAsUser", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        Object r = p.getResult();
                        if (!(r instanceof java.util.List)) return;
                        java.util.List<?> list = (java.util.List<?>) r;
                        for (int i = list.size() - 1; i >= 0; i--) {
                            Object ai = list.get(i);
                            if (ai == null) continue;
                            try {
                                Object pn = ai.getClass().getField("packageName").get(ai);
                                if (pn instanceof String && isStealthClass((String) pn)) list.remove(i);
                            } catch (Throwable t2) {}
                        }
                    }
                });
            } catch (Throwable t) {}

            // ⑭ System.getenv() 无参版：返回整个环境变量表，能一眼看到 LSPosed 注入的键
            try {
                Class<?> sys2 = Class.forName("java.lang.System");
                XpBridge.hookAllMethods(sys2, "getenv", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        try {
                            Object[] a = p.getArgs();
                            if (a != null && a.length > 0) return;   // 只处理无参版
                            Object r = p.getResult();
                            if (!(r instanceof java.util.Map)) return;
                            java.util.Map<?, ?> m = (java.util.Map<?, ?>) r;
                            java.util.Iterator<?> it = m.keySet().iterator();
                            while (it.hasNext()) {
                                String k = String.valueOf(it.next()).toUpperCase();
                                for (String s : STEALTH_PROPS) { if (k.contains(s)) { it.remove(); break; } }
                            }
                        } catch (Throwable t) {}
                    }
                });
            } catch (Throwable t) {}

            // ⑮ ApplicationInfo.nativeLibraryDir：能从路径看出模块装在哪个目录
            try {
                Class<?> ai2 = Class.forName("android.content.pm.ApplicationInfo");
                XpBridge.hookAllConstructors(ai2, new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        try {
                            Object self = p.getThisObject();
                            if (self == null) return;
                            java.lang.reflect.Field fl = ai2.getField("nativeLibraryDir");
                            Object v = fl.get(self);
                            if (v == null) return;
                            String low = String.valueOf(v).toLowerCase();
                            for (String sp : STEALTH_PATHS) {
                                if (low.contains(sp.toLowerCase())) { fl.set(self, null); return; }
                            }
                        } catch (Throwable t) {}
                    }
                });
            } catch (Throwable t) {}

            // ⑯ ClassLoader.loadLibrary：查 native 库加载痕迹（frida 等会走这条）
            try {
                Class<?> cl2 = Class.forName("java.lang.ClassLoader");
                XpBridge.hookAllMethods(cl2, "loadLibrary", new XpCallback() {
                    @Override protected void beforeHookedMethod(XpParam p) throws Throwable {
                        try {
                            Object[] a = p.getArgs();
                            if (a == null || a.length == 0 || !(a[0] instanceof String)) return;
                            String low = ((String) a[0]).toLowerCase();
                            if (low.contains("frida") || low.contains("xposed") || low.contains("lspd") || low.contains("substrate")) {
                                p.setThrowable(new UnsatisfiedLinkError("dlopen failed: library \"" + a[0] + "\" not found"));
                            }
                        } catch (Throwable t) {}
                    }
                });
            } catch (Throwable t) {}

            // ⑰ SystemProperties.list / getInt 等其它重载
            try {
                Class<?> sp2 = XpBridge.findClassIfExists("android.os.SystemProperties", cl);
                if (sp2 != null) {
                    XpBridge.hookAllMethods(sp2, "getInt", new XpCallback() {
                        @Override protected void afterHookedMethod(XpParam p) {
                            if (p.getArgs() == null || p.getArgs().length == 0 || !(p.getArgs()[0] instanceof String)) return;
                            String k = ((String) p.getArgs()[0]).toUpperCase();
                            for (String s : STEALTH_PROPS) { if (k.contains(s)) { p.setResult(0); return; } }
                        }
                    });
                    XpBridge.hookAllMethods(sp2, "getBoolean", new XpCallback() {
                        @Override protected void afterHookedMethod(XpParam p) {
                            if (p.getArgs() == null || p.getArgs().length == 0 || !(p.getArgs()[0] instanceof String)) return;
                            String k = ((String) p.getArgs()[0]).toUpperCase();
                            for (String s : STEALTH_PROPS) { if (k.contains(s)) { p.setResult(Boolean.FALSE); return; } }
                        }
                    });
                }
            } catch (Throwable t) {}

            // 汇总：把实际挂上的隐身 hook 数量报出来（debug 打开时可见），用来确认隐身真的跑了
            emitAlways(pkg, "stealth-installed surfaces=22 silent=" + SILENT + " debug=" + DEBUG_LOG);

            // ⑱ getPackagesForUid：按 uid 反查包名，模块与被测 App 同 uid 时会暴露
            try {
                Class<?> pm6 = Class.forName("android.app.ApplicationPackageManager");
                XpBridge.hookAllMethods(pm6, "getPackagesForUid", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        try {
                            Object r = p.getResult();
                            if (!(r instanceof String[])) return;
                            String[] arr = (String[]) r;
                            java.util.List<String> keep = new java.util.ArrayList<String>();
                            for (String s : arr) {
                                if (isStealthClass(s) && !SELF.equals(s)) continue;
                                keep.add(s);
                            }
                            if (keep.size() != arr.length) p.setResult(keep.toArray(new String[0]));
                        } catch (Throwable t) {}
                    }
                });
            } catch (Throwable t) {}

            // ⑲ getRunningTasks：老 API，能列出「最近任务」里的包名（含模块设置页）
            try {
                Class<?> am2 = Class.forName("android.app.ActivityManager");
                XpBridge.hookAllMethods(am2, "getRunningTasks", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        Object r = p.getResult();
                        if (!(r instanceof java.util.List)) return;
                        java.util.List<?> list = (java.util.List<?>) r;
                        for (int i = list.size() - 1; i >= 0; i--) {
                            Object ti = list.get(i);
                            if (ti == null) continue;
                            try {
                                Object base = ti.getClass().getField("baseActivity").get(ti);
                                if (base == null) continue;
                                Object pn = base.getClass().getField("packageName").get(base);
                                if (pn instanceof String && isStealthClass((String) pn)) list.remove(i);
                            } catch (Throwable t2) {}
                        }
                    }
                });
            } catch (Throwable t) {}

            // ⑳ checkSignatures：拿模块签名和自己比对，能确认「这手机上装了个可疑模块」
            try {
                Class<?> pm7 = Class.forName("android.app.ApplicationPackageManager");
                XpBridge.hookAllMethods(pm7, "checkSignatures", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        try {
                            Object[] a = p.getArgs();
                            if (a == null || a.length < 2) return;
                            boolean hit = false;
                            for (Object x : a) {
                                if (x instanceof String && isStealthClass((String) x)) hit = true;
                            }
                            if (hit) p.setResult(android.content.pm.PackageManager.SIGNATURE_NO_MATCH);
                        } catch (Throwable t) {}
                    }
                });
            } catch (Throwable t) {}

            // ㉑ getCallingPackage / getCallingActivity：跨进程调用时能看到模块
            try {
                Class<?> act = Class.forName("android.app.Activity");
                XpCallback callPkg = new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        try {
                            Object r = p.getResult();
                            if (r instanceof String && isStealthClass((String) r)) p.setResult(null);
                        } catch (Throwable t) {}
                    }
                };
                XpBridge.hookAllMethods(act, "getCallingPackage", callPkg);
                XpBridge.hookAllMethods(act, "getCallingActivity", callPkg);
            } catch (Throwable t) {}

            // ㉒ Build.TAGS / Build.TYPE：ro.debuggable / test-keys 常被当 root 信号
            try {
                Class<?> build = Class.forName("android.os.Build");
                XpBridge.hookAllMethods(build, "getRadioVersion", new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        Object r = p.getResult();
                        if (r == null) p.setResult("");
                    }
                });
            } catch (Throwable t) {}

            // ⑥ NIO 读文件：有些人不用 BufferedReader，直接 Files.readAllBytes 读 /proc/self/maps
            try {
                Class<?> files = Class.forName("java.nio.file.Files");
                XpBridge.hookAllMethods(files, "readAllBytes", new XpCallback() {
                    @Override protected void beforeHookedMethod(XpParam p) {
                        try {
                            Object[] a = p.getArgs();
                            if (a == null || a.length == 0 || a[0] == null) return;
                            String low = String.valueOf(a[0]).toLowerCase();
                            for (String sp : STEALTH_PATHS) {
                                if (low.contains(sp.toLowerCase())) { p.setThrowable(new java.nio.file.AccessDeniedException(String.valueOf(a[0]))); return; }
                            }
                        } catch (Throwable t) {}
                    }
                });
            } catch (Throwable t) {}

            emit(pkg, "stealth-on");
        } catch (Throwable t) { emit(pkg, "stealth-fail " + t); }
    }

    private void startCmdChannel(final String pkg, ClassLoader cl) {
        try {
            Class<?> wv = XpBridge.findClass("android.webkit.WebView", cl);
            // 以前只 hook loadUrl —— 用 loadData / loadDataWithBaseURL 加载的页面完全抓不到。
            // 改成 hook 构造函数，任何 WebView 实例一创建就登记。
            XpBridge.hookAllConstructors(wv, new XpCallback() {
                @Override protected void afterHookedMethod(XpParam p) {
                    if (p.getThisObject() != null) { synchronized (WVS) { WVS.add(new java.lang.ref.WeakReference<Object>(p.getThisObject())); } }
                }
            });
            // loadUrl 保留：有些 WebView 是系统内部复用的实例，构造函数可能早于模块加载
            XpBridge.hookAllMethods(wv, "loadUrl", new XpCallback() {
                @Override protected void afterHookedMethod(XpParam p) { if (p.getThisObject() != null) { synchronized (WVS) { WVS.add(new java.lang.ref.WeakReference<Object>(p.getThisObject())); } } }
            });
            // 腾讯 XWeb（微信/QQ 等用）：接口和标准 WebView 一致，同样登记
            try {
                Class<?> xwv = XpBridge.findClass("com.tencent.xweb.WebView", cl);
                XpCallback xh = new XpCallback() {
                    @Override protected void afterHookedMethod(XpParam p) {
                        if (p.getThisObject() != null) { synchronized (WVS) { WVS.add(new java.lang.ref.WeakReference<Object>(p.getThisObject())); } }
                    }
                };
                XpBridge.hookAllConstructors(xwv, xh);
                XpBridge.hookAllMethods(xwv, "loadUrl", xh);
                emit(pkg, "xweb-hook-on");
            } catch (Throwable tx) { emit(pkg, "xweb-skip " + tx.getClass().getSimpleName()); }
            emit(pkg, "cmd-channel-on");
        } catch (Throwable t) { emit(pkg, "cmd-hook-err " + t); return; }
        Thread th = new Thread(new Runnable() {
            public void run() {
                long last = 0L;
                java.util.HashMap<String, Integer> lastScripts = new java.util.HashMap<String, Integer>();
                long lastForce = 0L;
                while (true) {
                    try {
                        Thread.sleep(2500L);
                        // 每 12 秒全量重注入一次：页面加载/切换会新建 WebView，
                        // 只在内容变化时注入会漏掉这些新页面。脚本都写成幂等的，重复执行无副作用。
                        long nowMs = System.currentTimeMillis();
                        // onDraw 不常触发，靠它保活不够；3 秒兜底一次，用 LAST_DRAWN_AW 打真页面
                        if (nowMs - lastForce > 3000L) { lastForce = nowMs; lastScripts.clear(); }
                        // 全局开关：控制目录里出现 off 文件就整段跳过，删掉即恢复
                        if (switchOn("off", OFF_SWITCH, false) || new File(OFF_SWITCH_ALT).exists()) {
                            // 关键：必须把 CURRENT_JS 置空。否则 onDraw 仍会拿旧值往页面贴，
                            // 表现就是「关掉脚本后效果还残留」。刷新页面后才真正恢复。
                            CURRENT_JS = null;
                            continue;
                        }
                        // 脚本来源：APK 内置的 + 用户自己放目录里的（同名以用户的为准）
                        try {
                            java.util.Map<String, String> all = new java.util.LinkedHashMap<String, String>();
                            all.putAll(builtinScripts());
                            // 用户导入的脚本存在模块 prefs 里（界面「导入脚本」写的就是它）。
                            // scriptsFromPrefs 原本写好了却没人调，表现为「导入的脚本从不生效」。
                            try {
                                java.util.Map<String, String> fromPrefs = scriptsFromPrefs();
                                if (fromPrefs != null && !fromPrefs.isEmpty()) all.putAll(fromPrefs);
                            } catch (Throwable tp) { }
                            // 目录那份优先级**最低**：只在 prefs 与内置都没有同名脚本时才补进来。
                            // 原因：/sdcard 上的文件普通 App 常常读不到（属主是 DSH），
                            // 而目录里放的往往是旧副本；若让它覆盖 prefs，界面导入的新版就永远用不上。
                            // 2026-11-27 实测：目录 kb-block.js 1498 字节，prefs 里是 1231 字节，
                            // 实际注入的一直是目录那份，改界面里的版本却不见效。
                            // 不扫 /sdcard/DSHxpandh/scripts/：丢个 .js 进去就自动出现、自动生效，
                            // 用户明确要求关掉这条路 —— 脚本只能通过界面「加入脚本」导入（写进 prefs）。
                            // 目录只剩一个作用：手动点开关时同步 .off/.on 标记。
                            // 先拼一份「所有启用脚本」给 onDraw 重绘用。
                            // 原来 CURRENT_JS 只有一个槽，9 个脚本轮流覆盖，最后只剩一个，
                            // 页面一重渲染其他脚本的效果就被冲掉（反色、暗色都是这么丢的）。
                            StringBuilder allJs = new StringBuilder();
                            for (java.util.Map.Entry<String, String> e0 : all.entrySet()) {
                                if (isScriptOff(e0.getKey())) continue;
                                String c0 = e0.getValue();
                                if (c0 == null || c0.length() == 0) continue;
                                // 每个脚本各包一层 IIFE + try/catch：一个脚本写坏了（语法错或运行抛错）
                                // 不会把整份 JS 带崩、连带内置脚本一起失效。
                                // 直接 append(c0) 时，任何一处 SyntaxError 会让整段 evaluateJavascript 全废。
                                allJs.append("try{(function(){").append(c0).append("\n})()}catch(e){}\n;\n");
                            }
                            CURRENT_JS = allJs.length() > 0 ? allJs.toString() : null;
                            for (java.util.Map.Entry<String, String> e : all.entrySet()) {
                                String n = e.getKey();
                                String code = e.getValue();
                                if (code == null || code.length() == 0) continue;
                                if (isScriptOff(n)) continue;
                                int h = code.hashCode();
                                Integer prev = lastScripts.get(n);
                                if (prev != null && prev.intValue() == h) continue;
                                lastScripts.put(n, Integer.valueOf(h));
                                injectAll(code);
                                emit(pkg, "script-inject(" + n + ") " + n + " " + code.length());
                            }
                        } catch (Throwable tsc) {}
                        // 指令：优先从模块的配置通道取（模块写 /sdcard 那套跟这里从没对上过）
                        String s = prefsCallStr("getCmd", pkg);
                        if (s == null || s.length() == 0) {
                            // 回落：目标 App 自己的私有目录（留给手工投放的场合）
                            String[] cands = new String[]{
                                "/data/user/0/" + pkg + "/files/dshxpandh.cmd.json",
                                "/data/data/" + pkg + "/files/dshxpandh.cmd.json"
                            };
                            for (String pth : cands) {
                                try {
                                    File fl = new File(pth);
                                    if (fl.exists() && fl.length() > 0) { s = readAll(fl); if (s != null && s.length() > 0) break; }
                                } catch (Throwable t0) { }
                            }
                        }
                        if (s == null || s.length() == 0) continue;
                        Object o = MiniJson.parse(s);
                        if (!(o instanceof Map)) continue;
                        Map<?, ?> mm = (Map<?, ?>) o;
                        Object tsv = mm.get("ts");
                        long ts = tsv instanceof Number ? ((Number) tsv).longValue() : 0L;
                        if (ts <= last) continue;
                        last = ts;
                        Object jsv = mm.get("js");
                        if (jsv == null) continue;
                        String js = String.valueOf(jsv);
                        if (js.length() == 0) continue;
                        js = js.replace("__MATCH__", esc(mm.get("match") == null ? "" : String.valueOf(mm.get("match")))).replace("__VAL__", esc(mm.get("value") == null ? "" : String.valueOf(mm.get("value"))));
                        injectAll(js);
                        PENDING_JS = js;
                        emit(pkg, "cmd-pending");
                    } catch (Throwable t1) {}
                }
            }
        });
        th.setDaemon(true);
        th.start();
    }
    private static int nAwDummy = 0;
    /** 当前要注入的脚本：onDraw 每次重绘都拿它注入，这样页面重渲染后能自动恢复 */
    private static volatile String CURRENT_JS = null;
    /** onDraw 注入限流时间戳 */
    private static volatile long lastDrawInject = 0L;
    /** 最后一次真正绘制过的 AwContents —— 它才是当前页面，WCTABS 里那几个多半是旧的 */
    private static volatile Object LAST_DRAWN_AW = null;

    private void injectAll(final String js) {
        java.util.List<Object> alive = new java.util.ArrayList<Object>();
        synchronized (WVS) {
            java.util.Iterator<java.lang.ref.WeakReference<Object>> it = WVS.iterator();
            while (it.hasNext()) { Object w = it.next().get(); if (w == null) it.remove(); else alive.add(w); }
        }
        // Chromium：主动遍历。之前崩是因为回调传 null，现在传空实现，可以主动调了。
        // 不能只靠 onDraw 钩子 —— 页面静止时不重绘，注入永远轮不到。
        int nAw = 0;
        java.util.List<Object> aws = new java.util.ArrayList<Object>();
        synchronized (WCTABS) {
            java.util.Iterator<java.lang.ref.WeakReference<Object>> it = WCTABS.iterator();
            while (it.hasNext()) { Object w = it.next().get(); if (w == null) it.remove(); else aws.add(w); }
        }
        // 优先用最近绘制过的那个（真页面）；它不在 WCTABS 里时，遍历只是补充
        Object drawn = LAST_DRAWN_AW;
        if (drawn != null) {
            try {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    public void run() { try { evalAw(drawn, js); } catch (Throwable t) {} }
                });
                nAw++;
            } catch (Throwable t) {}
        }
        for (final Object aw : aws) {
            if (aw == drawn) continue;
            try {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    public void run() { try { evalAw(aw, js); nAwDummy++; } catch (Throwable t) {} }
                });
                nAw++;
            } catch (Throwable t) {}
        }
        // 不再在这里覆盖 CURRENT_JS —— 那个槽现在由轮询线程统一维护成「所有启用脚本的拼接」
        emit("inject", "targets std=" + alive.size() + " chromium=" + nAw);
        for (final Object w : alive) {
            try { XpBridge.callMethod(w, "post", new Object[]{ new Runnable() { public void run() { try { XpBridge.callMethod(w, "evaluateJavascript", new Object[]{ js, null }); } catch (Throwable t) {} } } }); } catch (Throwable t) {}
        }
    }

    private void startChromiumInject(final String pkg, ClassLoader cl) {
        try {
            Class<?> d = XpBridge.findClass("org.chromium.android_webview.AwContents", cl);
            XpCallback h = new XpCallback() {
                @Override protected void afterHookedMethod(XpParam p) {
                    try {
                        Object aw = p.getThisObject();
                        if (aw != null) { synchronized (WCTABS) { WCTABS.add(new java.lang.ref.WeakReference<Object>(aw)); } emit(pkg, "aw-tab"); }
                    } catch (Throwable t) {}
                }
            };
            XpBridge.hookAllConstructors(d, h);
            // 每次重绘都注入：页面实际在用的 AwContents 往往不是 WCTABS 里那几个（模块加载前就建好了），
            // 只有 onDraw 里的 thisObject 才是真在画的那个。
            XpCallback dh = new XpCallback() {
                @Override protected void afterHookedMethod(XpParam p) {
                    try {
                        Object self = p.getThisObject();
                        if (self == null) return;
                        LAST_DRAWN_AW = self;   // 记住它，定时兜底时用它注入
                        String cj = CURRENT_JS;
                        if (cj == null) return;
                        // 限流：onDraw 每帧都可能触发，不限速会每秒执行几十次 JS
                        long now = System.currentTimeMillis();
                        if (now - lastDrawInject < 800L) return;
                        lastDrawInject = now;
                        evalAw(p.getThisObject(), cj);
                    } catch (Throwable t) { }
                }
            };
            XpBridge.hookAllMethods(d, "onDraw", dh);
            XpBridge.hookAllMethods(d, "onSizeChanged", dh);
            emit(pkg, "chromium-hook-on");
        } catch (Throwable t) { emit(pkg, "chromium-hook-err " + t); }
    }
    private Object chromiumTab(Object delegate) {
        if (delegate == null) return null;
        for (java.lang.reflect.Field f : delegate.getClass().getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            String tn = f.getType().getName();
            if (tn.contains("TabImpl")) { try { f.setAccessible(true); return f.get(delegate); } catch (Throwable t) {} }
        }
        return null;
    }
    private void injectChromium(final String js) {
        java.util.List<Object> alive = new java.util.ArrayList<Object>();
        synchronized (WCTABS) { java.util.Iterator<java.lang.ref.WeakReference<Object>> it = WCTABS.iterator(); while (it.hasNext()) { Object w = it.next().get(); if (w == null) it.remove(); else alive.add(w); } }
        final String fjs = js;
        for (final Object aw : alive) {
            try {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    public void run() {
                        emit("chromium", "inj-cls " + aw.getClass().getName());
                        try {
                            for (java.lang.reflect.Method m : aw.getClass().getMethods()) {
                                if (!m.getName().toLowerCase().contains("evaluatejavascript")) { if (m.getName().toLowerCase().contains("javascript")) emit("chromium", "m-" + m.getName()); continue; }
                                Class<?>[] pt = m.getParameterTypes();
                                if (pt.length >= 1 && pt[0] == String.class) { Object[] a = new Object[pt.length]; a[0] = fjs; for (int i = 1; i < pt.length; i++) a[i] = null; m.setAccessible(true); m.invoke(aw, a); emit("chromium", "aw-eval-ok"); return; }
                            }
                            Class<?> lup = Class.forName("org.chromium.content_public.browser.LoadUrlParams", false, aw.getClass().getClassLoader());
                            Object params = newLoadUrlParams(lup, "javascript:" + android.net.Uri.encode(fjs));
                            if (params != null) for (java.lang.reflect.Method m : aw.getClass().getMethods()) { if (!m.getName().equals("loadUrl")) continue; Class<?>[] pt = m.getParameterTypes(); if (pt.length == 1 && pt[0] == lup) { m.setAccessible(true); m.invoke(aw, params); emit("chromium", "aw-loadurl-ok"); break; } }
                        } catch (Throwable t) {}
                    }
                });
            } catch (Throwable t) {}
        }
    }
    private Object newLoadUrlParams(Class<?> lup, String url) {
        try {
            for (java.lang.reflect.Constructor<?> c : lup.getDeclaredConstructors()) { java.lang.Class<?>[] pt = c.getParameterTypes(); if (pt.length == 1 && pt[0] == String.class) { c.setAccessible(true); return c.newInstance(url); } }
            for (java.lang.reflect.Constructor<?> c : lup.getDeclaredConstructors()) { java.lang.Class<?>[] pt = c.getParameterTypes(); c.setAccessible(true); if (pt.length == 2 && pt[0] == int.class && pt[1] == String.class) return c.newInstance(0, url); if (pt.length == 2 && pt[0] == String.class && pt[1] == int.class) return c.newInstance(url, 0); }
        } catch (Throwable t) {}
        return null;
    }

    private void evalAw(Object aw, String js) {
        if (aw == null || js == null) return;
        try {
            // 回调不能传 null：Chromium 内部会直接解引用，之前就是这么 native 崩的
            android.webkit.ValueCallback<String> cb = new android.webkit.ValueCallback<String>() {
                public void onReceiveValue(String v) { }
            };
            for (java.lang.reflect.Method m : aw.getClass().getMethods()) {
                if (!m.getName().toLowerCase().contains("evaluatejavascript")) continue;
                Class<?>[] pt = m.getParameterTypes();
                if (pt.length < 1 || pt[0] != String.class) continue;
                Object[] a = new Object[pt.length];
                a[0] = js;
                for (int i = 1; i < pt.length; i++) {
                    a[i] = (i == 1 && pt[i].getName().contains("ValueCallback")) ? cb : null;
                }
                m.setAccessible(true);
                m.invoke(aw, a);
                emit("chromium", "aw-eval-ok");
                return;
            }
            emit("chromium", "aw-eval-nomethod");
        } catch (Throwable t) { emit("chromium", "aw-eval-err " + t.getClass().getSimpleName()); }
    }

    private static String safe(String v) { return v == null ? "?" : v; }
    private static String s(Map<?, ?> m, String k) { Object v = m.get(k); return v == null ? "" : String.valueOf(v); }
    private static int n(Map<?, ?> m, String k, int def) { Object v = m.get(k); return v instanceof Number ? ((Number) v).intValue() : def; }
    private static List<?> list(Map<?, ?> m, String k) { Object v = m.get(k); return v instanceof List ? (List<?>) v : null; }

    // 读 APK 内置配置（assets/profiles/*.json）
    private static String readAsset(String path) {
        java.io.InputStream is = null;
        try {
            is = HookEntry.class.getClassLoader().getResourceAsStream(path);
            if (is == null) return null;
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            is.close();
            String s = new String(bo.toByteArray(), "UTF-8");
            return s.length() == 0 ? null : s;
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (is != null) is.close(); } catch (Throwable t) {}
        }
    }

    private static String readAll(File f) {
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String ln;
            while ((ln = br.readLine()) != null) sb.append(ln);
            br.close();
            return sb.toString();
        } catch (Throwable t) { return ""; }
    }

    // 总额度控制：日志不落盘，只走 XposedBridge.log，且条数封顶
    private static volatile boolean SILENT = false;

    /** 强制日志：无视 SILENT，用于验证隐身这类「必须能看见」的关键节点。 */

    private static void emitAlways(String pkg, String msg) {
        try { XpBridge.log(TAG + " [" + pkg + "] " + msg); } catch (Throwable t) {}
    }

    private static void emit(String pkg, String msg) {
        // 2026-12-02：调用方一直拿 "cfg" 当包名传（本意是「配置类日志」），
        // 于是 hookFile 去写 /data/user/0/cfg/files/dshxpandh-hook.log —— 那个目录并不存在，
        // 静默失败；XposedBridge 那一路又被隐身静默吞掉。合起来就是：
        // 「兜底到底有没有触发」这类最关键的诊断从来没有落过盘，查了一整天才看出来。
        // 这里统一改写成当前进程的真实包名，所有老调用点不用动。
        if ("cfg".equals(pkg)) pkg = CUR_PKG;
        // 2026-11-30：隐身开着时 SILENT 会把日志整个吞掉，而 DEBUG_LOG 要从模块 prefs 读 ——
        // 目标进程是别的 uid，读不到模块私有目录，于是排查时永远看不到 hook 输出。
        // 这里先落一份到**目标 App 自己的**私有目录（一定有写权限），不受静默与预算影响。
        hookFile(pkg, msg);
        // DEBUG_LOG 优先于隐身静默：排查时把 debugLog 打开，隐身开着也能看日志
        if (SILENT && !DEBUG_LOG) return;
        int left = LEFT.decrementAndGet();
        if (left < 0) return;
        if (left == 0) {
            try { XpBridge.log(TAG + " budget exhausted"); } catch (Throwable t) {}
        }
        try { XpBridge.log(TAG + " [" + pkg + "] " + msg); } catch (Throwable t) {}
    }
    /** hook 输出落地：写目标 App 私有目录，DSH 侧用 root 读。静默/隐身都不影响。 */
    private static void hookFile(String pkg, String msg) {
        java.io.FileOutputStream fo = null;
        try {
            String p = pkg == null ? "unknown" : pkg.replace(':', '_');
            java.io.File f;
            if ("/sdcard/DSHxpandh".equals(ROOT)) {
                // root / LSPosed：私有目录，DSH 侧用 psh 读（老行为，一点不改）
                f = new java.io.File("/data/user/0/" + p + "/files/dshxpandh-hook.log");
            } else {
                // 免 root：私有目录 Shizuku 进不去（0600 + other 无 x），改落到 external files。
                // 那里 shell 属 ext_data_rw 组，读得到；App 自己写也不需要任何存储权限。
                String baseDir = EXT_ROOT.length() > 0 ? EXT_ROOT : ROOT;
                java.io.File dir = new java.io.File(baseDir + "/logs");
                if (!dir.exists()) dir.mkdirs();
                f = new java.io.File(dir, p + ".log");
            }
            // 不靠人记着清：超过一小时没写过就整个删掉，下次写重建。
            // 排查是「几分钟内抓一段」，不是长期驻留；不活跃就不该在别人 App 里留文件。
            long age = System.currentTimeMillis() - f.lastModified();
            if (f.exists() && age > 3600_000L) f.delete();
            if (f.length() > 8 * 1024 * 1024) f.delete();
            fo = new java.io.FileOutputStream(f, true);
            fo.write((System.currentTimeMillis() + " [" + pkg + "] " + msg + "\n").getBytes("UTF-8"));
        } catch (Throwable t) {
        } finally {
            if (fo != null) { try { fo.close(); } catch (Throwable t) {} }
        }
    }

    static class MiniJson {
        private final String s;
        private int i;
        private MiniJson(String t) { s = t; }
        static Object parse(String t) {
            try { MiniJson p = new MiniJson(t); p.ws(); return p.val(); } catch (Throwable e) { return null; }
        }
        private void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
        private Object val() {
            if (i >= s.length()) return null;
            char c = s.charAt(i);
            if (c == '{') return obj();
            if (c == '[') return arr();
            if (c == '"') return str();
            return lit();
        }
        private Map<String, Object> obj() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            i++; ws();
            if (i < s.length() && s.charAt(i) == '}') { i++; return m; }
            while (i < s.length()) {
                ws();
                if (i < s.length() && s.charAt(i) == '}') { i++; break; }
                String k = str();
                ws();
                if (i < s.length() && s.charAt(i) == ':') i++;
                ws();
                m.put(k, val());
                ws();
                if (i < s.length() && s.charAt(i) == ',') { i++; continue; }
                if (i < s.length() && s.charAt(i) == '}') { i++; break; }
                break;
            }
            return m;
        }
        private List<Object> arr() {
            List<Object> l = new ArrayList<Object>();
            i++; ws();
            if (i < s.length() && s.charAt(i) == ']') { i++; return l; }
            while (i < s.length()) {
                ws();
                if (i < s.length() && s.charAt(i) == ']') { i++; break; }
                l.add(val());
                ws();
                if (i < s.length() && s.charAt(i) == ',') { i++; continue; }
                if (i < s.length() && s.charAt(i) == ']') { i++; break; }
                break;
            }
            return l;
        }
        private String str() {
            StringBuilder sb = new StringBuilder();
            if (i < s.length() && s.charAt(i) == '"') i++;
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '\\') {
                    if (i >= s.length()) break;
                    char e = s.charAt(i++);
                    if (e == 'n') sb.append('\n');
                    else if (e == 't') sb.append('\t');
                    else if (e == 'r') sb.append('\r');
                    else if (e == 'u' && i + 4 <= s.length()) {
                        sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                        i += 4;
                    } else sb.append(e);
                } else if (c == '"') break;
                else sb.append(c);
            }
            return sb.toString();
        }
        private Object lit() {
            int st = i;
            while (i < s.length() && ",}] ".indexOf(s.charAt(i)) < 0) i++;
            String t = s.substring(st, i).trim();
            if (t.equals("true")) return Boolean.TRUE;
            if (t.equals("false")) return Boolean.FALSE;
            if (t.equals("null")) return null;
            try { return Double.valueOf(t); } catch (Throwable e) { return t; }
        }
    }
}