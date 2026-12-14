# 更新日志

## v13.4.0 (284)（2026-12-14）

### 内置 DSH 插件跟到最新版

- 引擎一起动就把 webview dump 接收端拉起来（`scripts/dump-port.sh ensure`），打开目标 App 的脚本页时端口已经在了，不用先手动起；容器里的进程活不过引擎重启，挂进插件才跟得上启动时机。
- 对上 DSH 0.3.0 的接口逐个核对：`ctx.tools.register(def)` 仍是单参数，`systemPrompt.section({name, order, text})` 三个字段都在，`ctx.effect` 未变。插件侧的 `engines.dsh` 上界同步放宽，不再锁死 0.2.x。

## v13.4.0 (278)（2026-12-03）

### 把「进程是否在运行」的判定规则写进界面

列表上方加一行说明，不再让人猜：

> 怎么判定：有 Root 时直接查进程表（每 8 秒刷新一次，进程一退就变「进程未运行」）；
> 没有 Root 时退回进程心跳 —— 目标 App 里每 60 秒写一次，3 分钟内写过就算在运行
> （也就是最多可能晚 3 分钟才发现它已经退出）。
## v13.4.0 (277)（2026-12-03）

### 「进程正在运行」在进程已死之后还亮着：15 分钟的心跳容忍 + 用时间当真相

实测（11:38:52）：`ps` 里 heytap / UC / 夸克 / Chrome 一个进程都没有，但界面两个都显示「进程正在运行」。
心跳文件还在：`alive-com.heytap.browser` mtime 11:23:57 —— 距查询 14 分 55 秒，正好卡在 15 分钟窗口内。

修法两条：
1. 心跳窗口 15 分钟 → **3 分钟**（心跳 60 秒一次，三次没刷就判死）；
2. 有 root 时改用 **`ps -A -o NAME` 真值**：每 8 秒刷新一次进程名集合，
   `isRunning(pkg)` 用「进程名等于包名或以 `包名:` 开头」判定，能覆盖 `:sandboxed_process0` 这类子进程；
   只有拿不到真实进程表（免 root）时才退回心跳。

界面上看到的就是真话：进程一退，最多 8 秒变回「进程未运行」。
## v13.4.0 (276)（2026-12-03）

### 作用域列表：没读到别伪装成「空」，并补一次自愈读数

列表本身一直是动态的 —— 它读 `lastScopes`（LSPosed 现读作用域），没有任何硬编码包名；
`bannerTick` 每 8 秒重画一次，所以任何被 LSPosed 勾选的 App（不管是什么包）都会出现。

这次修的是空态误导：以前 `lastScopes == null`（还没读）和「真的一条都没勾」显示同一句话，
看着像作用域丢了。现在分开：
- 未读到 → 「正在读取 LSPosed 作用域…」并**自己补读一次**（`inj-scope-init`，只跑一次）；
- 真为空 → 「作用域是空的。去 LSPosed 里勾选目标 App」。
## v13.4.0 (275)（2026-12-03）

### 状态文字改成「进程正在运行 / 进程未运行」

274 用的是「运行中 / 未启动」，说法不够直白。现在一行一个：

```
● com.heytap.browser   进程正在运行
○ com.UCOMobile        进程未运行
```

● / ○ 仍由心跳决定（60 秒一次），列表本身仍来自 LSPosed 作用域。
## v13.4.0 (274)（2026-12-03）

### 「已注入的进程 App」改成按 LSPosed 作用域列，心跳只标运行态

以前这张表整张来自 `aliveList()`（60 秒心跳），所以只有正在跑的进程才出现 ——
作用域里勾了 4 个、只开了 1 个，界面上就只看到 1 个，像作用域没生效。

现在：
- 列表按 **LSPosed 作用域** 列（勾谁列谁，与作用域卡片同源）；
- 心跳只用来标状态：`● 包名   运行中` / `○ 包名   未启动`；
- 标题补口径：已注入的进程 App（按 LSPosed 作用域列出，● 在运行）。
## v13.4.0 (273)（2026-12-03）

### 「可注入的 App」那句统计不跟开关变：已关数永远停在 0

现象：关掉某个 App 的开关，Toast 说「已生效」，但上面「作用域里 4 个，已关 0 个」纹丝不动。

原因：那句统计只在 `renderInjectable()` 渲染列表时算一次（局部变量 `offN`），
`onCheckedChanged` 里只写 prefs + 弹 toast，没有重算。

修法：抽出 `refreshInjHint(hint, pkgs)`，渲染时调用一次，**开关回调里也调用**，
统计与开关永远同步。
## v13.4.0 (272)（2026-12-03）

### 补「从已装 App 里加一个」作用域入口；per-app 开关按方案 A 定死语义

- 作用域卡片新增按钮 **从已装 App 里加一个**：复用 `AppPickerDialog` 选包，
  后台 `rootEditScope(pkg, true)` 写三张表，成功即刷新列表。
  以前空态提示写着「下面加一个包名进去」，但下面并没有入口 —— 现在补上了。
- per-app 注入开关明确为**方案 A**：只写模块 prefs（`inj_<pkg>`），**不动 LSPosed 配置库**。
  界面上补一句说明：关掉后 LSPosed 里仍保持勾选属正常，它只让模块跳过那个 App。
- 作用域为空时只提示「去 LSPosed 勾一个」，绝不自动填（定死）。
## v13.4.0 (271)（2026-12-03）

### 在 LSPosed 里改勾选，切回模块页「密钥」的目标列表也跟着变

270 之前，「作用域」卡片会在 onResume 重读 LSPosed 库，但「离线解密」那排目标列表是用
构建页面时的快照画的，切回来不刷新 —— 改完勾选得手动重新扫一次才更新。
现在 onResume 的后台读库完成后，一并调用 `refreshCkScopeRow()`，两份显示同一份作用域。

同步时机（写清楚，避免误会）：
- 作用域卡片 / 目标列表：**切回模块页面**即按 LSPosed 实况重画；
- 已注入列表：靠进程 60 秒心跳，勾选变化后要**重启那个 App** 才真正注入或停注。
## v13.4.0 (270)（2026-12-03）

### 「已注入的进程」多出一条 com.google.android.webview：WebView 沙箱进程没归回宿主

现象：状态页「已注入的进程 App」出现 `com.google.android.webview`，而作用域里根本没它，看着像没同步。

原因：WebView 沙箱进程（`com.google.android.webview:sandboxed_process0`）与宿主同 uid，
但 LSPosed 传进模块的 pkg 是 provider 名；写 `alive-<pkg>` 时直接用了它，于是同一个宿主进程被记成两条。
实测两个文件内容完全相同（同一时间戳、同一 PID 26100），宿主都是 `com.heytap.browser`。

修法：
1. 写入前用 `getPackagesForUid(myUid)` 反查真实宿主，把 WebView 进程归回宿主包名；
2. 读取 alive 时跳过 WebView provider 名（`com.google.android.webview` / `com.android.webview` 及 beta/dev/canary），
   历史残留文件也不会再露出来。
## v13.4.0 (269)（2026-12-03）

### 「把已装的浏览器加进来」改成「按 LSPosed 勾选补齐登记」

以前这个按钮遍历候选表，把**所有已安装**的浏览器包都写进 LSPosed 作用域 ——
等于绕过用户在 LSPosed 里的勾选，用户没选的包也被加了进来。

现在以「现读作用域」为唯一输入：读 `rootScopes()`，对它里面的每个包做一次
`modules` / `modules_state` / `scope` 三表 upsert（幂等），**一个都不多写**。
作用域为空时直接提示「先去 LSPosed 里勾一个」，不会自作主张加包。按钮文案同步改为
「按 LSPosed 勾选补齐登记」。
## v13.4.0 (268)（2026-12-03）

### 推荐作用域扩到 26 个浏览器：换任何系统都能看到「推荐应用」

`META-INF/xposed/scope.list` 从 7 个包扩到 26 个（与 `CookieVault.BROWSERS` 同步）：
Chrome / Canary / Beta / Dev / Chromium、三星 `com.sec.android.app.sbrowser`、华为、荣耀、小米、vivo、
OPPO（新旧两套）、Phoenix、Brave、Opera、Opera Mini、Firefox、Via、360、2345、百度 App、Edge、夸克、UC、QQ、AOSP。

LSPosed 里这些包只要装了就会带「推荐应用」标记 —— 别人在别的厂商系统上装本模块，
他自己的浏览器也在推荐名单里，不用手动找包名。
## v13.4.0 (267)（2026-12-03）

### 离线解密的目标改成「作用域里的浏览器」列表；默认推荐覆盖各厂商

- 「离线解密」卡片里，目标下面新增一排 **作用域中的浏览器**，与上面的「作用域」卡片同源（读 LSPosed 作用域）：
  有库的点一下直接切过去，没扫到库的标灰并提示先打开一次。以前只能在 127 个库里靠「换一个库」一个个翻。
- 「把已装的浏览器加进来」原本就遍历 `CookieVault.BROWSERS`，表扩充后自动覆盖：
  三星 / 华为 / 荣耀 / 小米 / vivo / OPPO旧版 / Phoenix / Brave / Opera / Opera Mini / Firefox / Via / 360 / 2345 / 百度 App / Chromium / Chrome Canary。
- 扫描加 `app_*browser*`（三星 `app_sbrowser` 这类不带 webview 字样的目录也能扫到）。
- 目标文案只显示名字，不再拼「名字 · 包名」。
- 默认目标优先级：系统默认浏览器 → 作用域第一个 → Chrome → 第一个。
## v13.4.0 (266)（2026-12-03）

### 离线解密：默认目标改成系统默认浏览器；候选表补各厂商

- 默认目标优先级改为：**系统默认浏览器**（`resolveActivity` 查能开 http:// 的那个）→ 作用域里第一个 → Chrome → 第一个。
  265 只按「作用域里第一个」，而 scope 表按包名排序，`com.UCMobile` 永远排最前，于是永远默认 UC —— 明明 OPPO 浏览器里才有登录态。
- 目标文案只显示浏览器名字，不再拼 `名字 · 包名`（未知包才显示包名）。
- 扫描加 `app_*browser*`，覆盖三星 `app_sbrowser` 这类不带 webview 字样的目录。
- 候选表补 12 个品牌：三星 / 华为 / 荣耀 / 小米 / vivo / OPPO(旧) / Phoenix / Brave / Opera / Opera Mini / Firefox / Via / 360 / 2345 / 百度 App / Chromium / Chrome Canary。
## v13.4.0 (265)（2026-12-03）

### 作用域显示与 LSPosed 勾选对不上：记忆写并集、空作用域自动回写、浏览器库只扫三种目录

三个问题串成一条链，表现是「我在 LSPosed 只勾了 4 个，模块里一直显示 5 个」。

1. `restoreScopesIfLost()` 在作用域非空时，把「记忆 ∪ 现读值」的并集写回记忆。
   用户在 LSPosed 里删掉的包会永远留在记忆里，重装时再按记忆恢复回来（marvis 就这么赖着不走）。
   现在以现读值为准：用户删了，记忆跟着删。

2. 作用域读到空时无条件按记忆恢复，等于把用户在 LSPosed 里主动取消的勾选又塞回去。
   现在先查 `modules` 表：模块还登记着 → 是用户自己取消，尊重，不恢复；
   只有模块从 LSPosed 掉线（重装 / 换 APK）才恢复。清记忆改成显式删键（`rememberScopes("")` 是空操作，原来清不掉）。

3. `CookieVault.discover()` 只扫 `app_chrome` / `app_webview` / `app_u4_webview` 三种写死目录，
   而 OPPO 浏览器的库在 `app_content_shell/`、UC 与夸克还有 `u46` / `u47` 内核目录 ——
   离线解密列表里根本看不到真正登录过的那个库，默认又硬选 Chrome。
   现在改成 `app_*webview*` 通配 + 补 `app_content_shell`；默认目标改为跟随作用域里勾的浏览器，
   作用域里没有才退回 Chrome。

实测（264）：旧扫描 5 个库，新扫描 124 个，其中含 `com.heytap.browser/app_content_shell`、
`com.UCMobile/app_u46_webview`、`com.quark.browser/app_u47_webview`。
## v13.4.0 (264)（2026-12-02）

### 263 漏接的地方：免 root 下隐身与 off 开关读不到 settings.json

263 给 `prefsStr()` 加了 `settings.json` 兜底，但真正决定「要不要隐身」「注入总开关关没关」的
`stealthOn()` 与 `switchOn()` 走的是另一条链（xsp → provider → 文件），一个都没用上它。

263 装好后 heytap 浏览器注入的实测日志：

    probe-ch[late] provider=FAIL IllegalArgumentException:Unknown authority
    probe-ch[late] xsp=null
    stealthOn=true        ← 这台是 root，靠 /sdcard/DSHxpandh/stealth 文件返回的

root 下文件那层先命中，所以看不出问题；免 root 下那个文件不存在，直接落到默认值 ——
隐身会恒为「开」、注入总开关永远关不掉。

264 把 settings.json 接进两条链：

- `switchOn`：放在 LAST_KNOWN 缓存**之前**（缓存是上一个状态，配置改了要用新的）
- `stealthOn`：放在文件那层**之后**（root 下文件优先的关系不变）

## v13.4.0 (263)（2026-12-02）

### 免 root：把配置、脚本、日志落到目标 App 自己的 external files

262 只补了「心跳」和「日志转发」，配置面在免 root 下仍然是断的。v259 在 NPatch 里的实测日志写着：

    probe-ch[late] provider=FAIL Unknown authority io.github.…dshxpandh.cfg
    probe-ch[late] xsp=null
    probe-ch[late] scriptIndex=null
    probe-ch[late] inj_com.ghostlock.app=null
    apk-fallback null        （每 2.5 秒一行，把日志刷满）

三条老通道（provider / 远程 prefs / /sdcard）在免 root 下全不通，只剩一条没人用的：
**目标 App 自己的 external files**。

- 它对 App 免权限（getExternalFilesDir 从 API 19 起就不需要任何声明），App 只申请了 INTERNET 也写得了；
- 它对 Shizuku 也通：`/sdcard/Android/data/<包>/files` 的属组是 ext_data_rw，shell 就在这个组里，读得到也写得进。

所以控制目录按可用性依次回落：`/sdcard/DSHxpandh` → `<external files>/dshxpandh` → 私有 `files/dshxpandh`。
root 环境第一档就命中，行为与 262 完全一致，一个字都不改。

配套四处：

1. `settings.json`：配置的最后一条活路。xsp / provider / xml 全读不到时，从控制目录的 json 里取键（`1`/`0` 字符串，和 prefs 同一套约定）。
2. 脚本来源多两处：控制目录的 `scripts/`（Shizuku 被放进去的），以及宿主 APK 里 `assets/lspatch/modules/*.apk` 的内嵌模块 APK（LSPatch embed 模式）。
3. 日志：免 root 时写 `<external files>/dshxpandh/logs/<包>.log`，Shizuku 读得到；root 时仍写目标 App 私有目录，psh 读得到。
4. `apk-fallback` 只在第一次打印 —— 它原来在网页 hook 里每 2.5 秒打一行，免 root 排查时把有用的行全冲掉了。

插件侧跟着改：新增提权通道探测（`psh` → `rish` → `/data/local/tmp/rish`），
`dshxpandh_status` 多一行「通道」，`dshxpandh_logs` 同时扫 external files，
新增 `dshxpandh_seed` 把配置与脚本写到目标 App 的 external files（写完 chmod 0644，靠 ext_data_rw 组让两边都读得到）。

边界：目录必须由目标 App 自己建。用 root/su 建的目录属主是 root，目标 App 反而进不去 —— 所以代码里是 App 启动时 mkdirs，seed 只写文件不建根目录。

## v13.4.0 (262)（2026-12-02）

### 修正：qimei 配方的 hook 目标

261 里把目标挂成 `QimeiSDK.getQimei36`（腾讯官方 SDK 的 Java 出口），实测没被调用到。
从 `/data/user/0/com.tencent.android.marvis/files/dshxpandh-hook.log` 翻到真正生效的那条：

    IN  com.tencent.qimei.uin.U.d(0AND06Y3ZQ1G2QP2)
    CLIP ok b[88] d{"1":"501ea0792a79863acd95fdee10001621a…

改为 hook `com.tencent.qimei.uin.U.d`，QimeiSDK 那条作备选保留（类/方法不存在时 hookOne 自动跳过）。

顺带确认解析器两种写法都认：`classes` 数组优先，没有时回落 `class` 单数。

## v13.4.0 (261)（2026-12-02）

### 内置 marvis 的 qimei 取值配方（返回值直接进剪贴板）

marvis 里自带腾讯官方 SDK：`com.tencent.qimei.sdk.QimeiSDK`，取值方法
`getQimei36` / `getQimei` / `getQimei16`（dex 字符串表实测）。

新增 `assets/profiles/com.tencent.android.marvis.json`，把这三个方法挂上 `mode: clip` ——
模块的 clip 动作本来就会把捕获到的返回值写进剪贴板（HookEntry 里那段已实现），
所以这里只是把目标指对，不需要任何新代码。

意义在免 root：`assets/profiles/` 是随 APK 打包的内置配置，模块启动时直接读 assets，
不碰 /sdcard、不碰 provider、也不需要 root。逆向包里写的「真机没有免 root 的路」
针对的是从**外部**取（读 MMKV、外部 app_process）；模块跑在 marvis 自己的进程里，
前提已经不同。

## v13.4.0 (260)（2026-12-02）

### dshxpandh_status 增加「模块可调」探测

免 root 下配置全靠 provider，而 provider 会随模块进程状态变化。实测清楚了两件事：

- 进程被系统回收**不影响**：ContentProvider 会冷启动把模块拉回来（kill -9 后调 getStr，照样回 v=1，进程随即被拉起）。
- 只有 force-stop 状态才会 Unknown authority —— 刚装完新版正好会触发（PM 替换 APK 时停掉旧进程）。

所以不加常驻保活，改成让 status 如实报一句「模块可调: 是 / 否 —— 打开一次模块 App 就恢复」，
省得人对着一个空值猜。

## v13.4.0 (259)（2026-12-02）

### 修正两个真 bug

**① cfg 类日志全部丢失。** 调用方一直拿 "cfg" 当包名传（本意是「配置类日志」），
hookFile 于是去写 /data/user/0/cfg/files/dshxpandh-hook.log —— 那个目录不存在，静默失败；
XposedBridge 那一路又被隐身静默吞掉。合起来就是「兜底到底有没有触发」这类最关键的诊断
从来没有落过盘。现在 emit 里把 "cfg" 统一改写成当前进程的真实包名，老调用点不用动。

**② setStr 按第一个冒号切 key/value。** "scriptOff:某脚本" 会被切成 key="scriptOff"，
真正的键永远写不进去 —— dshxpandh_script 的 off/on 一直是「提示成功、实际没生效」。
provider 加 setKV / setScript（base64，键值里允许冒号），插件侧改走这两条。
实测：写 scriptOff:probe.js=1 读回 v=1，清理后 prefs 无残留。

**③ 顺手补上 script add 的断点。** 模块读的是 prefs 的 script:<名字>，不扫 scripts/ 目录；
以前 add 只写文件，所以「add 成功、页面毫无反应」。现在写文件的同时调 setScript，
remove 也一并从模块移除。

## v13.4.0 (258)（2026-12-02）

### 新增：ctx 就绪后的配置对账（lateSync）

启动那一刻 currentApplication() 还是 null（实测 early ctx=false，3 秒后才 true），
所以隐身开关、这个 App 的注入开关在启动期只能落到默认值，已经装上的 hook 也撤不回来。
能做的是把不一致挑明，别再让「界面显示关、实际在隐」无声发生：

- steady 3 秒后回读 stealth / scriptIndex / inj_<包名>，与启动时的判断逐条对账；
- 不一致时打 `probe-ch[late] MISMATCH`，并写明「重启这个 App 才生效」；
- 脚本与命令这些运行期还会重读的通道，交给它们自己自愈。

## v13.4.0 (257)（2026-12-02）

### 修正：probe-ch 探针本身的两处假阴性

- **provider 在 ctx=null 时被报成 false**，其实是「没试」。模块入口常早于 Application attach，
  那一刻 currentApplication() 还是 null。现在单独记 SKIP(no ctx)。
- **xsp 原先拿 scriptIndex 当探针**，而没装脚本时那个键根本不存在，于是「远程 prefs 不通」是假的。
  改用一定存在的 stealth 键。
- **改为探两轮**：启动即探一次（early），3 秒后再探一次（late），把「还没准备好」和「真的不通」分开。

## v13.4.0 (256)（2026-12-02）

### 免 root（NPatch / LSPatch）走通第一步

- **控制目录会回落**：/sdcard/DSHxpandh 写不进去时（目标 App 没有存储权限，实测
  com.ghostlock.app 只申请了 INTERNET，run-as 读它是 Permission denied），改用目标 App 自己的
  files/dshxpandh。root 环境下行为不变。
- **心跳多了一条通道**：文件写不出去就经 provider 报给模块（beat|<包名>），模块界面把
  alive-* 与 prefs 里的心跳合起来看 —— 否则那个 App 永远显示「没连上」。
- **新增启动探测 probe-ch**：分别报 provider / xsp（远程 prefs）/ 自身控制目录三条通道的可用性。
  以前只看到 stealthOn=true，分不清是真读到还是内部兜底，改代码只能靠猜。

### 修正

- **provider 的 setStr 按第一个冒号切 key/value**，于是 scriptOff:某脚本、script:某脚本
  这类带冒号的键永远写不进去 —— dshxpandh_script 的 off/on 一直是「提示成功、实际没生效」。
  另加 base64 版本的 setKV 与 setScript（写完自动重建 scriptIndex）。


## v13.4.0 (249)（2026-12-01）

### 修正（描述与实现不一致）

- **dshxpandh_logs 之前读不到真正的 hook 输出**。模块把 emit 结果写进目标 App 自己的
  files/dshxpandh-hook.log，而这个工具只读 /data/adb/lspd/log/modules*.log（XposedBridge 的输出），
  两者的内容不是一回事。现在改为优先遍历各 App 的落盘日志，lspd 日志降为兜底。
  实测能一次读回 chrome / heytap.browser / marvis 等多个进程的 IN/OUT 记录。
- **系统提示词里的开发机路径已移除**：原来写 hookctl 在 /root/workspace/scripts/hookctl.mjs，
  别人的手机上不存在。改为指向 APK 内的 assets/tools/hookctl.mjs。
  同时把「写 config.json」改准为「带 --pkg 写目标 App 私有的 #ext，优先级最高」。


## v13.4.0 (248)（2026-12-01）

### 修正（分发包可用性）

- **hookctl 里写死的开发机路径已移除**。原来 recipe <name> --pkg X 会去读
  /root/workspace/xmod/assets/recipes/<name>.json —— 那是开发机路径，别人的手机上不存在，
  于是会静默退化成只写配方名、不展开。
  现在**根本不读配方正文**：只写配方名到 recipe 字段，
  由模块启动时自己从 APK 的 assets/recipes/<name>.json 展开（日志会打 recipe <name> +N）。
  工具因此不依赖任何本机路径，拷到哪台机器都能用。

### 已验证（真机实测）

- 写只有配方名的配置 → 重启 → 日志 recipe http-headers +2，两个 hook 正常挂上，ready v247 #ext hooks=2。
- APK 内 assets/tools/hookctl.mjs 可解压后直接 node 运行，md5 与工程一致。
- 签名 META-INF/K.RSA、LSPosed 三件套（java_init.list / module.prop / scope.list）齐全。


## v13.4.0 (247)（2026-12-01）

### 修正

- **`hookctl` 带 `--pkg` 时直接写 `#ext`（最高优先级）**。此前一律写 `config.json`，
  而那是第 4 优先级——目标 App 只要还有 `#ext` 或 `#usr`，命令返回成功却根本不生效，
  日志里也没有任何提示。现在：
  `hookctl recipe <name> --pkg <pkg>` / `hook --pkg` / `action --pkg` / `tune --pkg` 全部写 `#ext`，
  并自动 `chown` 给目标 App 自己的 uid（属主是 root 时它读不到，会静默回落 default.json）。
  不带 `--pkg` 仍写全局，但会列出哪些包会被更高优先级盖住并提示改法。
- **`hookctl status --pkg` 显示五级生效链**：逐级标出 `#ext/#usr/#own/#glo/#def`，
  箭头指出真正生效的那份，并打印 `#ext` 内容。
- 新增 **`clear-ext <pkg>`**：删除 App 私有配置、回落到下一级。
- 能力描述 `limits` 增加「配置优先级」一条，并把 `max_logs` 的默认值说准
  （原文写死「默认 1000 条」，实际配方自定、代码兜底 2000）。


## v13.4.0 (246)（2026-12-01）

### 通用化

- **移除两个 App 专属配方**：`抓 Marvis 请求头` / `替换 Marvis 票（csTicket）`。
  模块是通用的，配方列表里挂着一个 App 的名字，别人会以为只能用于那个 App。
  改为通用配方 **`抓 HTTP 请求头`**（`okhttp3.Request$Builder.header/addHeader`），
  任何用 OkHttp 的 App 都适用。特定 App 的特殊 hook 用 `hookctl hook --class ... --method ...` 自己加。
- 现在整套 assets 里没有任何具体 App 的名字。


## v13.4.0 (245)（2026-12-01）

### 修正

- **配方页把「生效顺序」直接写在界面上**。此前只写「写入 /sdcard/DSHxpandh/<包名>.json」，
  但那是第 2 优先级——App 私有目录的 `files/dshxpandh.json` 会盖住它。
  实测踩过：文件明明在，日志 `ready` 却是 `#ext`，hook 一直不生效，界面上没有任何提示。
  现在页面直接列出五级顺序，并说明怎么用 `ready` 行的来源标记自查。


## v13.4.0 (244)（2026-12-01）

### 新增

- **`assets/tools/hookctl.mjs` 随包分发**：装机后直接从 APK 里取出即可用，
  不必再单独拷工具。新增 `ext` 子命令——把配置写进目标 App 私有目录的
  `dshxpandh.json`，那是优先级最高的来源（`#ext`），能盖过
  `/sdcard/DSHxpandh/<包名>.json`、`assets/profiles/`、`config.json`、`default.json`。
  写之前会自动读出目标目录的 uid:gid 并 `chown` 过去——**留成 root:root 的话 App 读不到，
  会静默回落到 default.json**（本轮实测踩到过）。

### 说明

- 配置优先级（`HookEntry`）：
  `#ext` App 私有 `files/dshxpandh.json` → `#usr` `/sdcard/DSHxpandh/<包名>.json`
  → `#own` `assets/profiles/<包名>.json` → `#glo` `config.json` → `#def` `default.json`。
  `ready` 行会打印实际来源标记，排查「改了没生效」先看这一行。


## v13.4.0 (243)（2026-12-01）

### 新增

- **`tools/hookctl.mjs` —— 命令行配置工具，等价于配方页**。
  模块的 hook 配置一直只能进 App 点配方页，脚本和批量场景没法用。
  这个工具直接写 `/sdcard/DSHxpandh/config.json`（`HookEntry` 的第二优先级来源），
  把它变成可编程的：
  `status` / `recipes` / `recipe <name>` / `on|off <pkg>` / `hook --class --method [--mode]` /
  `action call|cookie` / `tune` / `log <pkg> --grep` / `clear` / `restart` / `restore` / `off-all`。
- 支持 v242 的全部配置字段：`recipe`、`hooks`（mode: log/args/return/js）、
  `actions`（`call` 调静态无参方法并打印返回值、`cookie` 读 CookieManager）、
  `enable_for`、`process`、`sample` / `window_ms` / `head` / `tail` / `max_logs`。
- 写配置前自动备份到 `config.json.bak`，`hookctl restore` 可回滚。

### 修正

- **文档与能力描述对齐现状**：此前 `dsh-plugin/lib/index.js` 的系统提示写「改 Java 方法要在模块 UI 配方页，
  不在这套工具里」，`capabilities.json` 的 `action` 还写着错的路径 `/sdcard/DSHxpandh/recipes/`。
  现在改成两种等价写法（配方页 / hookctl + `config.json`），并修正路径。


## v13.4.0 (242)（2026-12-01）

### 改动

- **隐身模式下脚本不再落 `/sdcard`**：脚本正文本来就存在模块私有 prefs 里（`script:<名字>`），
  `/sdcard/DSHxpandh/scripts/` 只是给人看的副本。以前隐身开着也照写，等于把脚本摊在公共目录。
  现在隐身开着时只写 prefs；清理时连 `scripts/`、`abilities/` 里的文件一起清掉。
- **目标进程改走远程 prefs 取脚本**：`scriptsFromPrefs()` 先读 `XpBridge` 的远程 prefs，
  模块侧为此维护了一个 `scriptIndex` 键当目录（远程 prefs 只能按键读、没法枚举）。
  这条路不经过 ContentProvider，不受 Android 11 包可见性影响 —— 目标进程不再需要 `/sdcard` 那份副本。

### 附（240/241 补记）

- (240) 开关读取加路径诊断：两条活路都不通时记一条 `fallback-cache`，排查时看它。
- (241) provider 判定为不可达后不再反复重试：目标进程第一次撞上 `Unknown authority` 就置标记，
  省掉每秒一次的 Binder 调用和刷屏日志；`stealthOn()` 也改成远程 prefs 优先。

## v13.4.0 (239)（2026-12-01）

### 改进

- **开关读取多了一条不靠 provider 的路**：`switchOn()` 现在先问框架的远程 prefs（`XpBridge`），再问 ContentProvider。
  这一层的数据源就是模块私有目录那份 `dshxpandh.xml`，由框架直接映射给目标进程，
  既不依赖模块 App 活着，也不走那条常年报 `Unknown authority` 的 `.cfg` provider，盘上不多任何副本。

## v13.4.0 (238)（2026-12-01）

### 改动

- **注入开关只写模块私有目录**：以前除了 prefs，还在 `/sdcard/DSHxpandh/inj-off/<包名>` 放了个标记文件做兜底。
  那个目录是公共的，谁都能 ls 一眼看出你关掉了哪些 App。现在只写 prefs（`inj_<包名> = 1/0`），
  目标进程经 provider 用 Binder 问得到，盘上不留副本。`HookEntry` 那边也去掉了文件兜底。

## v13.4.0 (237)（2026-12-01）

### 改进

- **「可注入的 App」开关拨完就生效**：开关是目标进程启动时读一次的东西，以前拨完还得自己想起来去重启那个 App。
  现在拨动后直接 `am force-stop` 掉它（有 Root 时），下次打开就是新设置；没有 Root 就明说要手动重启，不假装已经生效。

## v13.4.0 (236)（2026-12-01）

### 修复

- **自动恢复作用域会把新勾的 App 弄丢**：`restoreScopesIfLost()` 读到非空作用域时直接拿它覆盖 `lastScopes` 记忆。
  于是你在 LSPosed 里新勾、但模块还没读到过的 App，一旦碰上重装（LSPosed 会清空作用域）就再也回不来 ——
  实测就是 Marvis：重装七次之后它从作用域里消失，记忆里只剩四个浏览器。
  现在记的是「现在 ∪ 记忆」的并集，只会累积不会缩水；你亲手点「移除」时仍写精确值，免得下次恢复又把刚删的塞回去。
- **作用域读取并发崩溃**：`rootScopes()` 既拷库又删副本，界面启动时有两处同时调它，后一个会撞上「文件刚被删」，
  抛 `SQLiteCantOpenDatabaseException`，界面直接渲染成「作用域是空的」。加 `synchronized` 串行化，并把失败原因写进 `rootread.txt`。
- **作用域列表少列 / 副本残留**：`rootScopes()` 只拷主库、不拷 `-wal`，读到的是旧快照；现在三件套一起拷、一起换属主，读完清掉副本。

## v13.4.0 (232)（2026-12-01）

### 修复

- **作用域列表少列**：LSPosed 里明明勾了 6 个，模块这边只认 4 个。rootScopes() 跟当年的 rootEnabled() 犯的是同一个错 ——
  只拷贝主库、没拷 -wal/-shm。LSPosed 的作用域增删先落 WAL，只拷主库读到的是旧快照。现在三个文件一起拷、
  一起换属主，读完同样清掉副本（那里面是别的作用域信息，不该在私有目录留着）。

## v13.4.0 (231)（2026-12-01）

### 新增

- **「可注入的 App」开关列表**：注入通道卡里再往下，把 LSPosed 作用域里的 App 逐个列出来（应用名 + 包名），
  每个配一个开关。关掉某个 App，`HookEntry` 进那个进程时看一眼就直接 return ——
  一行 hook 都不装、隐身和心跳也不做，等于这个 App 完全不受模块影响。
  开关走两条路：prefs（目标进程经 provider 问得到）＋ `inj-off/<包名>` 标记文件（provider 不通时兜底）。
  不用去 LSPosed 改作用域，也不影响同一作用域里别的 App。改完重启目标 App 生效。

## v13.4.0 (230)（2026-12-01）

### 新增

- **「注入通道」卡里加了「已注入的进程 App」**：以前要知道谁被 hook 了，得回头看状态条那一长串字；现在直接列在这一卡下面，
  一行一个包名（等宽字体，对齐好认）。没有进程被注入时写一句「现在没有 App 被注入」，不留空白。
  数据来自目标进程自己刷的 `alive-<包名>` 心跳，跟着状态条一起刷新，不用手动点。

## v13.4.0 (229)（2026-12-01）

### 修复

- **状态条一直显示「模块状态未知」**：`updateBanner()` 判断「有没有注入证据」时只认 libxposed service、
  本进程 hook 标记、探针三样，偏偏漏掉了 `alive-<pkg>` 心跳 —— 那是模块自己写在目标进程里的文件，
  目标 App 正在被 hook 时它就在那儿。读不到配置库的机型上三样全空，于是 hook 明明在跑，界面还在问「激活没有」。
- **心跳窗宽 3 分钟太短**：Android 冻结后台 App 时线程停了、心跳也跟着停，刚跑过的进程几分钟内就被判「已经不在了」。
  改成 15 分钟，跟探针的新鲜度对齐。

### 诊断

- `rootEnabled()` 现在两套表名都试（`modules_state` / `modules`）。此前只认 `modules_state`，
  撞上老 schema 整条 root 判据就断，界面只剩「读不到」；两套都对不上时把库里真实的表名捞出来记下。
- 读库失败的原因（su 超时 / 拷库失败 / 表名不匹配）写进 `/sdcard/DSHxpandh/rootread.txt`，出问题时人在外面也能看见。

## v13.4.0 (228)（2026-11-30）

### 修复

- **隐身开关打不开 / 显示与实际不符**：`stealthOn()` 用 `getBoolean("stealth")` 读，而写入统一是字符串 `"1"/"0"`
  （`setStealth` 的注释里早写明「同一个 key 只能有一种类型」）。SharedPreferences 里写 String 再用 getBoolean 读，
  会落到默认值 `false` —— 于是界面永远显示「隐身关」，点开也立刻弹回去，看起来就是开关坏了。
  新增 `readStealth()` 按实际类型兼容读取（Boolean / String / 整数都认），三处调用点
  （`ensureStealthDefault` / `stealthOn` / `scrubIfStealth`）统一改走它。

  > 影响面仅限设置界面。目标进程侧（`HookEntry.stealthOn`）本来就是「标记文件优先 + prefs 兜底」，不受影响。

## v13.4.0 (227)（2026-11-30）

### 文档（无代码行为变化）

- **新增「和 frida 怎么配合」整章**：分工表（Java 层用模块、native 层用 frida）、三种配合方式
  （先 frida 定位再模块固化 / 各管一层同时开 / 能省就省）、frida 单独用的七条边界、模块自己的边界。
- **DSH 对接段补全**：列出控制目录里给助手看的文件，写明「助手能替你做什么 / 做不到什么」。
- **内部说明同步**：`DSH-GUIDE.md` 的五步判断与对照表加入 frida 分支，并新增「和 frida 怎么配合」一节；
  `capabilities.json` 的边界表、判据与决策步骤同步；`README.en.md` 新增 *Working with frida* 章节；
  `HELP.md` 新增第 9 节「配方套上了没反应：逻辑可能在 native」，按排查顺序给出三条原因与换 frida 的判据。

### 修正

- 配方数量校准：13 → 15（此前漏记 `marvis-log` 与 `marvis-ticket`）。

## v13.3.1 (226)（2026-11-30）

### 新增

- **`<init>` 构造器 hook**：`method` 写 `<init>` 时改走 `XpBridge.hookAllConstructors`，于是能改构造参数（如 `Ticket(byte type, byte[] value)`）。此前 `hookOne` 只遍历 `getDeclaredMethods()`，构造器一律钩不到。
- **`set.v` 支持 `hex:` 前缀**：byte[] 参数可以写 `hex:0d00010080...` 直接指定任意二进制。此前走 `v.getBytes("UTF-8")`，含 `0x00` 的值会被截断或损坏。

### 用例

- `assets/recipes/marvis-ticket.json`：当 `Ticket` 构造时 type=5，把 value 换成指定票（YYB 协议 csTicket）。

## v13.3.1 (225)（2026-11-30）

### 新增

- **`args` 支持条件匹配**：新增 `when2` 第二条件；`when` 支持 `equals` 精确相等；byte[] 参数自动转 hex 比较（以前 `String.valueOf` 只给 `[B@7a3f1c`，按内容匹配永远失败）。于是可以「按 cmdId 判断、只改某一次调用的 body」。

### 修复

- **`args` 模式完全无视 `when`**：分支里 `applyArgs(...); return;` 排在条件判断之前，条件从来没生效过——`args` 实际上只有全量替换一种行为。现在条件先生效。

## v13.3.1 (224)（2026-11-30）

### 修复

- **`head` / `tail` 的硬上限是 512 字节，抓大包时中间段永远看不到**：
  `clamp(head, 0, 512, 200)` 把配置里写的 12000 悄悄压成 512，
  于是一个 1500 字节的 JSON 只能看到开头和结尾，中间 1105 字节被 `(+ N B)` 吃掉 —— 逆协议时等于瞎了一半。
  现在 `head` 放到 16KB、`tail` 放到 4KB（hexish 一字节最多 4 字符，够看一整个 4KB 的包）。
## v13.3.1 (223)（2026-11-30）

### 新增

- **不注入时自动清空残留**：关掉注入开关，就把配置过的每个目标 App 私有目录里的
  `dshxpandh.json` / `dshxpandh-hook.log` 一并删掉（`su` 批量 rm），toast 会报清掉了几个。
  另外每次刷新设置页都会巡检一遍：**已经卸载的 App** 名下的残留也顺手清掉 —— 卸载这种场景没人会回来收。
- **hook 日志加自动过期**：超过 1 小时没写入就整个删掉，下次写重建；超过 8MB 也删。
  排查是几分钟内抓一段，不该在别人 App 里长期驻留文件。
## v13.3.1 (222)（2026-11-30）

### 修复

- **「一键套用配方」从来没生效过**：`writeUser` 只写 `/sdcard/DSHxpandh/user/<包名>.json`，
  而注入到目标 App 的 `HookEntry` 只读 `/data/user/0/<包名>/files/dshxpandh.json` —— 两份文件之间没有任何同步，
  于是 UI 上提示「已写入，重启生效」，实际上 App 那边压根没读到配置。
  现在写完立刻 `su` 同步进目标 App 私有目录（按 App 自身 uid 改属主，`chmod 660`），
  套用配方、手写单条 hook、粘贴 JSON 三条路都走同一处，不用再手拷。
## v13.3.1 (221)（2026-11-30）

### 修复

- **隐身开着时，hook 的日志一条都看不到**：`emit` 第一行就 `if (SILENT && !DEBUG_LOG) return`，
  而 `DEBUG_LOG` 是从模块自己的 prefs 读的 —— 目标 App 是另一个 uid，根本读不到模块私有目录，
  于是 `debug=1` 明明开着，进程里仍然是 `debug=false`、静默全开。查 503 这种问题等于瞎着眼排查。
  现在 `emit` 先把每条输出落一份到**目标 App 自己的**私有目录
  （`/data/user/0/<pkg>/files/dshxpandh-hook.log`，单文件 8MB 上限），不受静默和日志预算影响。
## v13.3.1 (220)（2026-11-30）

### 新增

- **配方页多了一个「粘贴配方 JSON（可写多条 hook）」入口**：原来手写 hook 一次只能写一条、而且是覆盖写，
  三条就要来回三次，写完还会把前一条冲掉。现在直接粘一段 JSON —— 完整配置、`{"hooks":[...]}`、单条 hook 对象、
  纯数组四种写法都认 —— 与目标 App **现有配置合并**后再落盘，并自动补齐 process/sample/window_ms 等缺省字段。
- **内置配方 `marvis-log`（抓 Marvis 请求头）**：hook `okhttp3.Request$Builder.header` / `addHeader`
  和 `com.tencent.assistant.beacon.xb.getUsKey`，用来对照官方客户端到底发了哪些头、出票入参是什么。
  查 Marvis 503 / 4100404 风控时用。
## v13.3.1 (205)（2026-11-28）

### 修复

- **出票桥原来只绑在 IPv6 映射地址上，proot 里的 IPv4 连不进来**：直接 bind `127.0.0.1`
  在 Android 上会落成 `::ffff:127.0.0.1:4618` 的 IPv6-only socket（`/proc/net/tcp6` 里 LISTEN，
  `tcp` 表里没有），表现为「端口在听、curl 一律超时」。改成绑通配地址，
  并在收到连接时先校验来源，只放行回环地址，票不外泄。

### 承接 204

- 204 的包名、应用名、签名、模块元数据都与原版 203 逐项对齐，本轮只动这一处监听逻辑。

## v13.3.1 (204)（2026-11-28）

### 新增

- **Marvis 出票桥 `MarvisUskeyBridge`**：在 Marvis 主进程内监听 `127.0.0.1:4618`，
  收到 businfo 后走 App 自己的 `TRAFT.get(IBeaconReportService.class)` → `getUsKey(a,b,c)`
  出 780 级真票。外部进程用 libqimei 签的短票上游一律 4100404，所以必须在 App 进程里出，
  这正是这一版要解决的问题（网关 marvis 503）。
- 桥里带 `/health` 和 `/probe` 两个自检口，出票过程写 `files/marvis-uskey.log`，
  App 更新后如果接口变动，看这个日志就能判断是「取不到实例」还是「票长度不对」。

### 承接

- `HookEntry.handlePackage` 只在 `com.tencent.android.marvis` 主进程起桥一次，
  异常全部吞在 try 里，不影响原有任何功能。

## v13.3.1 (175)（2026-11-27）

### 文本

- **公告页第 3 步补上脚本入口**：原来只说「选配方，或写自定义 hook」，
  要给网页加效果的人不知道从哪进。现在写明「自定义 → 注入脚本 → 加入脚本」。
- **公告页「能做六件事」卡补一句边界**：脚本来自 APK 内置或界面导入，两边都不用往
  `/sdcard` 丢文件。
- **帮助与排查卡加一条**：「脚本没生效 → 只能从加入脚本导入，往 scripts/ 丢 .js 不生效」。
  这张卡原来有五条，恰好漏了这个最容易踩的。

### 承接上一版（172/173）

- 自定义页两处过时文案：脚本区和指令区都写着「丢进去也会自动出现」，已改成实际行为
  （脚本只能界面导入；cmds/ 只是历史记录，不会自己执行）。
- 能力清单里给 AI 看的两处同样的说法也一并改了。

## v13.3.0 (172)（2026-11-27）

### 文本

- **修掉一个数字对不上的说法**：隐身说明写「遮挡 18 个面、22 处检测点」，但代码里
  `surfaces=22` 指的是已挂载的 hook 数，不是「检测点」；「18 个面」也无对应来源。
  改成「从下面这些面挡住探测」，后面逐条列出，不再报总数。
- README 中英文开头都补齐六种能力（原来只提了 4 种，漏掉改参数和调内部方法）。

### 行为（承接上一版）

- `setAllScripts()` 里还剩一段遍历 `/sdcard/DSHxpandh/scripts/` 并写进 prefs 的代码，
  这是上一版漏掉的第二处自动导入 —— 点「全部开启」时目录里的 .js 会被一起导进来。
  已删。现在两处都没有了，目录里的文件彻底不参与加载。

## v13.3.0 (170)（2026-11-27）

### 修复

- **脚本目录不再自动加载**。以前 `/sdcard/DSHxpandh/scripts/` 里的 `.js` 会被
  `syncScriptsToPrefs()` 自动同步进 prefs —— 丢个文件进目录就「自动出现、自动生效」，
  用户改界面里的版本反而不生效（目录旧副本优先级更高）。现在这个方法留成空实现，
  脚本只能通过界面「加入脚本」导入；那个目录只存 `.off` / `.on` 开关标记。
- 删掉无调用的 `releaseSampleScripts()`（4.6K 死代码）：它原本会把内置示例写进目录。

### 文档

- `DSH-GUIDE.md` 新增「脚本从哪来」一节：只有内置和界面导入两条路，写明目录不参与加载。
- `HELP.md` 与 `写脚本指南.md` 里「把 .js 丢进 scripts/ 就自动注入」的说法是错的，已改。

## v13.2.0 (168)（2026-11-27）

### 变更

- **模块描述重写，覆盖全部六种能力**：抓明文、改参数、改返回值、注网页脚本、
  读 Cookie、调内部方法。旧描述只提了四件事，漏掉「改参数」和「调内部方法」。
  同时写明「配方和脚本随包附带」「不需要 root」「只对勾选过的 App 生效」。
- **能力清单 summary 同步**，按六种模式逐条对应。
- **去掉四处写死的数量**（界面文案、DSH-GUIDE 两处、README）。数字本身没错，
  但以后增删配方/脚本就要追着改四处，改成不带数字的表述不会过期。

### 工具

- `publish.sh` 的 `DRY` 由硬赋值改成读环境变量：以前 `DRY=1 bash publish.sh`
  会被脚本里的 `DRY=0` 覆盖，说是预览、实际真建了 Release 并上传 APK。
## v13.2.0 (167)（2026-11-27）

### 变更

- **版本号显示改成带 build 号**：界面、诊断信息里统一显示 `13.2.0 (167)`，
  括号里是 versionCode。只看 `13.2.0` 分不清装的是哪一次构建，带上之后
  用户报障时念一遍就知道是不是最新。
- `module.prop` 的 `version` 同步成 `v13.2.0 (167)`。
- 内部两处**改用纯版本号**，避免括号混进去：
  - 检查更新的 `User-Agent`（远端按点分数字比对，带括号会认不出）；
  - 跟远端 latest 比对的当前版本。
## v13.1.9（2026-11-27）

### 修复

- **隐身开关关不掉**：provider 的 `getStr` 在 key 存的是布尔值时抛
  `ClassCastException`（Android 不允许跨类型读），异常被外层 catch 吞掉后
  Bundle 里什么都没写，调用方收到 `Bundle[{}]`，便一路退到「默认隐身开」的兜底。
  现在先查 `getAll()` 判断类型再取，字符串/布尔/数字都能正确返回。
- **兜底会覆盖用户设置**：读不到时无条件返回 `true`，等于你关掉也不生效。
  现在先尊重本进程上次读到的真实值，真的从没读到过才用默认值。

### 优化（开关统一）

- 6 个开关（`stealth` / `off` / `classhide` / `stealth-file` / `stealth-exec` /
  `scriptOff:<名>`）统一走同一个读取方法，优先级：
  **App 内部（prefs，经 provider）> 上次真实值 > 文件标记 > 调用方默认**。
  以前各处自己判断、文件优先，目标进程读不到 `/sdcard` 时会各说各话。

### 优化（其它）

- 读 LSPosed 配置库的临时副本，改成只留最新一份（原来每点一次「重新检测」就堆一个）。
- 「重新检测」的显示加上检测时刻，能区分「按钮有没有触发」和「心跳在不在跳」。
## v13.1.8（2026-11-27）

### 修复

- **界面导入的脚本被目录里同名旧副本盖掉**：三个来源合并进同一个 map 后，
  后写的覆盖先写的，而目录 `/sdcard/DSHxpandh/scripts/` 排最后，等于它优先级最高。
  实测 `kb-block.js` 在目录里是 1498 字节的旧版、prefs 里是 1231 字节的新版，
  注入的一直是目录那份，用户改界面里的版本却不见效。
  现在目录只补空缺（`all.containsKey(n)` 就跳过），优先级改为：
  **prefs（界面导入）> 内置 > 目录**。
## v13.1.7（2026-11-27）

### 修复

- **重装后误报「LSPosed 未激活」**：判断顺序里探针结果排在前面，
  而探针靠 `/sdcard` 上的 `probe-*` 文件；卸载重装清掉文件后，
  三元表达式短路掉 `lspActive()`（直接看进程里有没有 XposedBridge），
  于是模块明明在跑却显示未激活。现在 `lspActive()` 放最前面。

### 优化（路径）

- 控制目录统一为 `/sdcard/DSHxpandh`，去掉 `/sdcard/Download/DSHxpandh` 旧候选。
  两个目录并存时模块和 DSH 插件可能各写一边，表现为「刚写的文件对方读不到」。
  用户配置目录随之并到 `DSHxpandh/user/`。

### 优化（清理）

- 隐身开启时清理盘上残留，清三类：共享命令文件（`c-*.bin` / `cmd-*.json`）、
  说明文档（`*.md`）、旧目录 `/sdcard/Download/DSHxpandh`。
  用户自己导入的脚本不动。
- 触发点改为三个明确事件：模块启动、退出界面、检测到模块进程结束。
  原来的每分钟循环已去掉——空转要反复起线程并探一次 root，纯耗电。
- 进程被杀（force-stop / OOM 都是 SIGKILL）时 JVM 的 shutdown hook 不执行，
  这条由 DSH 插件的心跳兜住：每轮探一次模块进程，活转死就立刻强制清。
- 没有 root 时一律跳过：那时共享文件是唯一命令通道，清掉等于断了下发路径。
## v13.1.6（2026-11-27）

### 修复

- **界面导入的脚本不生效**：`scriptsFromPrefs()` 写好了却没有任何调用点，
  只有内置脚本能跑。现在接上，优先级为 目录 > prefs > 内置。
- **隐身开关显示与实际不一致**：目标进程里 XSharedPreferences 常返回 null，
  兜底逻辑恒判「开」，界面显示关、实际在隐身。
  现在开关会同步写 `stealth` / `nostealth` 两个标记文件，目标进程优先读文件。

### 工具

- `audit.mjs` 的 F4 检查窗口从 900 字放宽到 2400 字：
  函数里注释一多，末尾的 toast 会被挤出窗口、报出假警报。
## v13.1.5（2026-11-27）

### 增强（隐身）

- 隐身从 15 类补到 **18 个面 / 22 处检测点**，主进程与子进程都装：
  - `ProcessBuilder.start`、`getRunningTasks`、`getPackagesForUid`
  - `getAnnotations` / `getDeclaredAnnotations`（摘掉 xposed 注解）
  - `isDebuggerConnected` / `waitingForDebugger` / `isNativeDebuggerConnected`
  - `getInstalledPackagesAsUser` / `getInstalledApplicationsAsUser` / `getApplicationInfoAsUser`
  - `getRunningAppProcesses` / `getRunningServices` / `getInstallerPackageName`
  - `Files.readAllBytes` / `Os.readlink` / `File.getCanonicalPath`
  - `ClassLoader.loadLibrary`（拦 frida/xposed/lspd/substrate）
  - `SystemProperties.getInt` / `getBoolean`、无参 `System.getenv()`
  - `checkSignatures` / `getCallingPackage` / `getCallingActivity`
  - `ApplicationInfo.nativeLibraryDir`
- **子进程也装隐身**（原来 `process=main` 会在装隐身之前 return，检测器在 `:push` / `:sandbox` 里跑就等于裸奔）

### 修（关键 bug）

- `prefsStr` 只走 provider，而 hook 早期 `currentApplication()` 是 null → 所有配置读取静默失败。
  改成三级兜底：**直接解析 prefs xml → getRemotePreferences → provider**。
  这一条同时修好了「隐身开关读不到」「debug 永远关着」「脚本开关点了没反应」。
- root 判定统一看 `uid=0`，不再只看退出码（部分 KernelSU 会静默回落到 App 自己的 uid，退出码照样是 0）
- `emit` 在 `SILENT` 下吞日志，导致子进程隐身装了也看不到。新增 `emitAlways()` 给关键节点用

### 新增（调试日志）

- **导出日志**：一键抓 logcat（走 su）写成 `logcat-<时间>.txt`，含模块日志、注入日志、崩溃栈、状态快照
- **关闭即清痕迹**：删导出文件 + 清 logcat（`-b all -c`），并核对清前清后行数
- **立即清痕迹**按钮，结果如实回报（清干净了还是只删了文件）

### 修（脚本开关）

- 双信号判定：`.off` / `.on` 文件（DSH 侧操作）优先于 prefs（设置页操作）
- 「全部开启 / 关闭」同时处理内置脚本与用户脚本，并同步标记文件
- 恢复按钮恢复后开关默认全关（示例1 不再自动跑）

### 改（界面与文案）

- 公告页字号统一 13sp，精简为三张卡 + 底部「查看完整说明」入口
- 详细说明页字号 12→13sp、表格 10→12sp
- 帮助 / 说明页加 Markdown 渲染，不再显示 `#` `**` 这类源码符号
- 帮助对话框背景跟随主题（原来浅色系统下白底浅字看不见）
- 隐身旁白从 6 条扩到完整清单，并说清「子进程也装」「native 挡不住」

### 修正（文档）

- `DSH-GUIDE` 里「下发命令写 cmd.json」是错的（实际是 `c-<包名SHA1前8位>.bin` + XOR 混淆），改成用 `dshxpandh_inject`
- `dshxpandh_script` 描述里「先判 window.__done」不实，改成「重复执行无副作用」
- `capabilities.json` 补 `stealth` 字段（18 面 / 22 点 / 覆盖范围 / 挡不住的）；「300 字节」改成「各 200（上限 512）」
- `module.prop` 描述多行堆叠修复（`sync-texts` 每次叠加一段）

### 仓库

- 提交 `api-libxposed/`（源码 + jar）与 `meta-xposed/`，clone 下来即可编译

## v13.1.0（2026-11-27）

### 新增

- **能力分界写进 App**：说清「哪件事该谁做」——模块只管 Java 层，native 层的 .so 逻辑得交给 rizin/Ghidra 改二进制，落盘数据 root 直接读。
  - `capabilities.json` 新增 `boundary` 字段：术语定义、五步判断（decide）、七张分层卡（cards）、对照表（quickTable）、一句话判据（rule）、三条谁都做不到（notCovered）。
  - `DSH-GUIDE.md` 新增「能力分界：哪件事该谁做」一节，人读版，含五步判断、对照表、硬边界。
  - 别人装完模块、DSH 读指南，都能自己判断该用哪条路，不用猜。

### 修正

- **导出文档会冲掉用户手改的内容**：原来 `exportCapabilities()` 每次 `onResume` 都用 assets 覆盖控制目录，用户改了 `capabilities.json` 下次打开设置页就没了。
  - 改成版本戳机制：控制目录放 `.spec-rev`（内容 = APK versionName），只在「文件不存在」或「本地戳 ≠ APK 版本」时才写。
  - 用户手改后不升 APK 就保留；升了 APK 才拿新内容。

## v13.0.2（2026-11-26）

### 修正

- **帮助文档里「改完插件必须开新对话」是错的**：DSH 的工具集合是活的（`tools/change` 事件触发按 agent 重新 `restrict`），注册表一变，正在跑的会话下一轮就同步。**改完插件只要重启引擎**。之前那条结论是把「插件注册失败」误判成了「会话缓存」。
- 排查口径补实：`dsh-app/diagnostics.md` 的 appErrors 段出现 `cannot get property "tools" without inject`，就是插件没声明 `inject`（v13.0.1 已修）。

### 变更

- 帮助文档不再抄一份名称清单 —— 手写副本会成为第二个源头、跟着漂移。只留排查必需的工具名；命名定型的记录放在本文件。
## v13.0.1（2026-11-26）

### 修正（重要）

- **插件四个工具此前从未注册成功**：cordis 里没有 `inject` 声明就拿不到 `ctx.tools`，诊断日志中的「cannot get property "tools" without inject」即此。补上 `export const inject = ['tools', 'systemPrompt']` 后四个工具才会出现。
- 插件内「打开下载页」指向 `hehe15855/DSHxpandh`（实测 404），改回真仓库 `hehe15855/DSHGoXpandh`（实测 200）。
- `dshxpandh_inject` 描述原写「需要 root」，与代码不符：有 root 写 App 私有目录，没 root 写控制目录共享文件，只有「没 root + 开着隐身」才拒绝。`status` 输出里的同类表述一并改正。
- `dshxpandh_logs` 的关键词原用双引号拼进 shell，含空格会被拆成两个参数；改为取回日志后在 node 侧过滤。

### 变更

- 14 条工具描述 884 → 752 字，系统提示声明 510 → 455 字（只删冗余，事实逐条对照代码改准）
- **命名定型**：显示名、控制目录、插件、四个工具统一为 DSHxpandh 一族，本版起不再改名。名称的唯一源头是插件 `package.json`（name / dshGo.title）与模块常量（ROOT、PREFS、工具注册名），文档不再抄一份清单。
## v13.0.0（2026-11-26）

### 变更

- **命名统一**：显示名、控制目录、插件与工具全部收敛到一个名字（显示名 `DSHxpandh`）
  - 控制目录：`/sdcard/xhook` → `/sdcard/DSHxpandh`（不再多候选，只有 Download 兜底）
  - 插件：`local-xhook` → `local-dshxpandh`，标题/状态条/面板 id 同步
  - 工具：`xhook_status/script/inject/logs` → `dshxpandh_status/script/inject/logs`
- Provider 类改名 `XhookProvider` → `DshxpandhProvider`，prefs 名 `xhook` → `dshxpandh`，调用统一走常量
- 清理脚本改名 `dshxpandh-clean.sh`；`module.prop` 的 name 与描述同步

### 修正

- 审计脚本不再写死插件路径：按名字在 `dsh-go/plugins` 里自动发现，改名后不会静默失效
- 插件 `pickRoot()` 去掉重复候选与永假分支
## v12.9.10（2026-11-26）

### 修复：心跳只跳一次就停

- `ctx.effect` 收的是「返回清理函数的工厂」，我们直接把清理逻辑当参数传进去，结果它被**当场执行**——定时器刚设好就被自己清掉。表现：`apply` 走完、心跳跳一次、然后永远静止
- 改成 `ctx.effect(() => () => {...})`。同一个 effect 还负责注销工具和面板，所以这条也影响工具可用性

### 打开 DSH 立刻就连上

- 光靠 60 秒定时器，刚打开 DSH 那段时间模块侧看不到连接
- 现在 `apply` 一进来就写心跳，**任何一个工具被调用也顺手刷新**——用过一次工具，连接立刻变成新鲜的

### 配套：plugin-audit 的 P12 真正生效

- 原来读 `/opt/dsh/package.json` 的 version 字段，那文件里没有这个字段，一直空转
- 改成从 `dsh --version` 取（实测 `0.2.2-rc.1`），现在能真正比对插件的 `engines.dsh` 版本要求
## v12.9.9（2026-11-26）

### 修复：引擎重启后对接插件不再加载

- 根因是插件里一行 `export const inject = ['tools']`。加上它之后，引擎重启就不再加载这个插件：心跳停 27 分钟、DSH 里的四个工具全部消失，而插件代码本身没有任何问题
- 判定依据：三个能正常工作的 dsh-go 插件（local-fish-hud / local-magpie / local-output-dir）同样调用 `ctx.tools.register`，却都没有声明 inject
- 删掉声明后触发热重载立即恢复：`apply-hit` 写出 `apply-ok`、心跳恢复每分钟一跳

### 插件健壮性：加载失败不再无声无息

- **`apply-hit`**：apply 一进来就写一条（含时间戳与阶段）。有了它，「插件没加载」和「加载了但后面挂了」能一眼分开
- **`beat-err`**：心跳写失败不再被 try/catch 静默吞掉，留一条错误痕迹
- **隐身时不写**：stealth 开着的时候这些痕迹一个都不写

### 配套：跨插件审验脚本

仓库外新增 `scripts/plugin-audit.mjs`，17 项检查，其中三层判断「装没装」：文件层（目录/配置/软链）、加载层（心跳新鲜度）、功能层（真调 provider）。这次就是靠它定位到问题的
## v12.9.8（2026-11-26）

### 内置帮助：把踩过的坑写进 APK

- 新增 `assets/HELP.md`（约 2800 字），按「症状 → 原因 → 解决」写清八类问题：DSH 里看不到工具、显示未连接、点释放没反应、插件装不上、注入不生效、隐身开不下发、免 root 环境、共享命令文件长什么样
- 另附七条注意事项：别删控制目录、必须勾选并重启目标 App、隐身+无 root 的取舍、脚本同名用户优先、调试日志记得关、改版本要同步四处、DSH 重启后开新会话
- 设置页新增「帮助与排查」卡片：五条最高频问题直接列在卡片上，底部「看完整帮助」用可滚动对话框打开全文
- 同时把 `HELP.md` 导出到控制目录，方便复制给别人

## v12.9.7（2026-11-26）

### 手动入口：两边都能自己确认一次

- 心跳只由 DSH 引擎写，它被系统冻结或在后台被清时会停写，卡片就会一直显示「未连接」，看起来像插件坏了
- **模块侧**：DSH 连接卡新增「重新检测」——重读心跳，并按情况说清是「插件没装」「从没跑过」还是「心跳停在 N 分钟前（DSH 可能被冻结）」
- **DSH 侧**：面板的「重新检测」改成「检测并上报」——点一下立刻补写一次心跳，再查模块状态，等于手动喊一声「我还在」

### 适配免 root 环境（Shizuku / LSPatch 这类）

- 注入命令原来写目标 App 私有目录（`/data/user/0/<pkg>/files/`），那一步必须 root；现在改走共享文件 `/sdcard/DSHxpandh/cmd-<pkg>.json`
- `DshxpandhProvider` 新增 `getCmd`：目标进程通过 ContentProvider 取命令时，先看模块 prefs，没有再读控制目录里的共享文件（provider 跑在模块进程，有存储权限）
- 整条链变成：谁都能写 /sdcard 上的命令文件 → 模块通过 provider 交给目标进程 → **全程不需要 root**
- DSH 插件侧配套：`xhook_inject` 不再强制要求 psh/root，改为写共享文件

## v12.9.6（2026-11-26）

### 编译时同步文本，版本号不再脱节

- `module.prop` 一直停在 v12.9.0/147，实际 APK 已经 153——`build.sh` 只同步了 `HookEntry` 的 `VER` 常量，从没管过 `module.prop`。现在新增 `sync-texts.mjs`，编译前把 Manifest 的 `versionName`/`versionCode` 和 `texts/description.txt` 一起写进 `module.prop`
- 简介改为单一来源 `texts/description.txt`，改文本不用再翻两处

### 应用内公告更新

- 写明内置插件与四个工具，以及「不装 DSH，本模块全部功能照常手工可用」

## v12.9.5（2026-11-26）

### 修复：点「释放插件」没有任何反馈

- 释放其实成功了（文件确实落到控制目录），但只有一个几百毫秒的 toast，卡片文字不变，看起来像没反应
- 改成同时更新卡片状态文字：「已释放 N 项到 <路径>」

### 心跳不带可识别字串

- 对接插件写的心跳原来含 `local-xhook/1.0.0`，被扫到就是明确特征；现在只写时间戳

## v12.9.4（2026-11-26）

### 新增：DSH 对接做成一个包，装上即用

- 设置页新增「DSH 连接」三态卡片：未装 DSH / 未连接 / 已连接（心跳 5 分钟阈值），整卡可点直接跳转 DSH
- 「安装到 DSH」按钮把内置插件释放到控制目录 `dsh-plugin/`，只读不写 DSH 内部配置，出错不会弄坏引擎
- Manifest 增加 `io.github.ccch1mneyyy.dsh_app` 包可见性声明（否则 Android 11+ 查不到 DSH 装没装）
- **核心功能对 DSH 零依赖**：`HookEntry` 里 DSH 相关引用为 0，hook、注入、配方、脚本全部在模块内独立工作

## v12.9.3（2026-11-26）

### 修复：内置脚本一个都读不到

- `builtinScripts()` 在目标 App 进程里拿不到模块自己的 APK：`getCodeSource()` 返回的是宿主 APK，`/data/app` 又被 SELinux 挡住扫不到。两条路都断，内置脚本列表永远是空的，所以「开关是开的、页面没反应」
- 改成模块 App 启动时把自己的 APK 路径写进 prefs，目标进程通过 provider 读出来（这条通道一直是通的，注入指令就靠它）
- 实测：`builtin-scripts 9`、`script-inject 437 次`、`aw-eval-ok 822 次 / 0 失败`

### 修复：脚本开关

- `scriptOn` / `scriptOff` 两键不互斥，点「关闭」后旧键还在，界面永远读回「开」——改成置一个清另一个
- 「全部开启 / 全部关闭」原来只遍历 /sdcard 上的用户脚本目录（模块 uid 读不到），内置脚本和 prefs 里的用户脚本都不在循环里，但提示照样弹「已关闭」
- `syncScriptsToPrefs()` 每次刷新先清空所有 `script:` 键，再从读不到的目录往回填，用户导入的脚本当次就被吃光——目录读不到时直接返回
- 用户脚本开关只看 `.off` 文件，跟内置脚本的 prefs 逻辑不一致；统一走 prefs

### 修复：脚本注入被互相覆盖

- `CURRENT_JS` 只有一个槽，9 个脚本循环注入时互相覆盖，onDraw 重绘只能恢复最后一个，其余脚本的效果在页面重渲染后丢失。改成存「所有启用脚本的拼接」

### 修复：导入与预填

- 「加入脚本」只能写 /sdcard（模块 uid 写不进），改为主副本存 prefs 的 `script:<名字>`
- 导入的脚本名带着 `primary:` 和目录前缀，只取文件名
- `DshxpandhProvider` 加 `xposedsharedprefs` 声明前，目标进程读模块 prefs 一直失败（`has=false`）

### 修复：界面

- 开局权限引导只判断存储权限，且 `onCreate` 里 `return` 之后主界面根本没建 —— 从系统设置授权回来仍停在引导页。改成两项权限都齐才算通过，并在 `onResume` 重新判断后直接 `recreate()` 进主界面
- 调试日志开关有两套状态：界面看 `/sdcard` 上的标记文件、目标进程读 prefs，于是「界面显示开、实际是关，要点两次」。统一成只认 prefs
- 外观类脚本（网页反色 / 暗色模式）都在改整页样式，同时开必然互相覆盖；「全部开启」时只保留一个，列表里标「外观互斥」

### 调整

- 「示例3-去掉遮罩弹窗」加强：`MutationObserver` 持续清后出现的弹窗、`!important` 防被覆盖、解开 body 的滚动锁。同时去掉 `[class*="ad-"]` —— 它会误伤 `download-btn` / `head-top` 这类

## v12.9.2（2026-11-26）

### 修复

- 「全部开启 / 全部关闭」对内置脚本完全无效：原来只遍历 /sdcard 上的用户脚本目录，那个目录属主是 DSH，模块 uid 写不进去也读不到，内置脚本从来不在循环里，但提示照样弹「已关闭」
- 脚本开关状态改为写 prefs（`scriptOn:` / `scriptOff:` 两键互斥），不再依赖写 /sdcard。`builtinOn()` 先查 `scriptOn`，原来只置一个键不清另一个，点「关闭」之后旧键还在，界面永远读回「开」

## v12.9.1（2026-11-26）

### 修复

- v12.9.0 的 release 包是在「更新源改用 GitHub API」那次提交前 39 秒打的，dex 里没有这次修复，装 v12.9.0 的人检查更新会一直看到旧版本。本版重新编译并发布，补上这个缺口

## v12.9.0（2026-11-26）

### 新增

- 密钥页「作用域」卡：显示当前作用域，一键把已装的浏览器写进 LSPosed 配置
- 更新卡只保留「检查更新」和「打开 GitHub 仓库」两个按钮；检查结果可直接跳 Releases 页

### 修复

- `rootEditScope` 原来只写 `scope` 表，LSPosed 找不到 apk 路径，模块永远登记不上（界面报「缺少 LSPosed 授权」的根因）—— 现在 `modules` / `modules_state` / `scope` 三张表一起补
- 状态条误报未激活：登记表落后于实际注入时，改用注入探针的结果兜底
- 检查更新改用 GitHub API：`jsDelivr` 对 `@master` 有 12 小时缓存，发新版后仍报旧版本

## v12.8.6（2026-11-26）

### 新增：密钥页（Cookie 离线解密）

- 直接读浏览器的 Cookies 库并解密，不用插件、不用抓包
- 三种形态自动分：`v10` 密文解密 / `value` 列明文（WebView 内核）/ `v20` App-Bound 明确报错
- 扫描不写死浏览器名单：`/data/data/*/app_chrome|app_webview|app_u4_webview/…/Cookies` 全扫，一次扫描实测出 65 个库
- 按站点分组折叠，每组一个「复制头」，直接得到可用的 `Cookie:` 请求头
- 脱敏 / 明文一键切换；可导出 `/sdcard/DSHxpandh/cookies.json`

实测：Chrome 库 207 条 cookie 全部解出（0 失败），与参考实现逐字节一致。

### 修复

- 短值 cookie（`logged_in=yes`、`i18nextLng=en`）被判为解密失败 → 补短值判据
- `su -c` 落在本 App 的 mount namespace，扫不到别的 App 的 `/data/data` → 走 `nsenter -t 1 -m`
- 标签页显示顺序与点击目标错位（点「配方」跳到了密钥页）
- 未知包名在目标行重复显示

### 变更

- 新增第 6 个标签页「密钥」
- 推荐作用域扩到 7 个浏览器包（Chrome / 夸克 / UC / Edge / QQ 浏览器 / 系统浏览器 / 自带浏览器）

## v12.8.2（2026-11-25）

- 首个公开版本：抓明文 / 改参数 / 改返回值 / 注入网页 JS / 读 Cookie / 调内部方法六种能力
- 网页注入支持标准 WebView、腾讯 XWeb、Chromium 三种内核
- 隐身模式、调试日志开关