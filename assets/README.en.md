# DSHxpandh

[![LSPosed](https://img.shields.io/badge/LSPosed-API%2093%2B-blue)](https://github.com/LSPosed/LSPosed)
[![Android](https://img.shields.io/badge/Android-8.0%20~%2016-green)](https://developer.android.com)
[![License](https://img.shields.io/badge/License-MIT-yellow)](LICENSE)
[![Release](https://img.shields.io/github/v/release/hehe15855/DSHGoXpandh)](https://github.com/hehe15855/DSHGoXpandh/releases/latest)

[简体中文](README.md) | **English**

> **A window into other apps.** See what happens inside, and change it — no repacking, no re-signing. Install once, stays active.

The usual way to change an app's behaviour on Android is to unpack it, edit smali, re-sign. Slow, and what you install back is a different package.

This module takes another route: hook through LSPosed and act **while the app runs**. Log plaintext before encryption, change method arguments, change return values, inject JS into a page, read browser cookies, call internal methods — configure once, applies on every launch.

**It can plug into DSH to turn hand-editing into conversation.** DSH is optional: recipes and scripts are plain text and work on their own; connect it and the assistant reads the capability list, writes recipes, and pushes scripts for you.

---

## What it does

Six modes, all runtime:

| Mode | What it does | Typical use |
|---|---|---|
| **log** | Record arguments and return value | Plaintext before encryption, API responses |
| **args** | Replace received values | Try inputs, observe reactions |
| **return** | Force a return value | Make a check always pass or fail |
| **js** | Inject a script into a WebView | Restyle, kill popups, autofill, read DOM |
| **cookie** | Read cookies (incl. HttpOnly) | Reuse sessions |
| **call** | Invoke an internal method | Pull data without a trigger |

Ships with **13 recipes** and **9 web scripts**, each toggleable. All scripts default to off.


### Conditional argument rewriting

`args` rewrites **every** call by default. Add `when` to narrow it:

```json
{ "class": "com.x.Api", "method": "build", "mode": "args",
  "when":  { "i": 0, "equals": "5219" },
  "when2": { "i": 1, "contains": "0003" },
  "set":   [ { "i": 1, "v": "\u0000\u0004..." } ] }
```

- `i` is the argument index (0-based); `contains` is a substring test, `equals` is exact
- **byte[] arguments are compared as hex** (previously you only got `[B@7f8a9c`, which is useless), so writing `0003` actually matches
- Both `when` and `when2` must pass, which lets you gate on one argument (a cmd id) and rewrite another (the body)

---
## Three WebView engines

This is where it differs from most similar modules — many only support the standard WebView, so they stop working in a vendor's own browser.

| Engine | Typical case | Status |
|---|---|---|
| Standard `android.webkit.WebView` | Most in-app webviews | ✅ |
| Tencent XWeb | WeChat, QQ | ✅ |
| Chromium `AwContents` | OPPO / Chrome / Quark / UC browsers | ✅ |
| Vendor-proprietary engines | A few custom browsers | ❌ no common hook point |

Injection happens on page load, with a 12-second fallback reinjection, so a re-rendered page keeps your changes.

### Where scripts live

Scripts are plain text. Drop one in the control directory and it reinjects within 3 seconds — **no app restart, no module rebuild**:

```
scripts/<name>.js          ← applies to every app
```

For a single app, or when you need parameters, use `dshxpandh_inject` and put `__MATCH__` / `__VAL__` placeholders in the script.

### Two rules for writing scripts

**Be idempotent.** A repaint re-runs the script, so it must be harmless when run many times. The bundled examples just `append` a `<style>` element — inserting it ten times changes nothing. If you need run-once logic, guard it yourself.

**You are injecting into a page, not patching native UI.** The module only reaches DOM/JS inside a WebView. Native views and native dialogs are out of reach — those need a Java method hook, not an injected script.

### Verifying it actually landed

```bash
psh 'grep js-attach /data/adb/lspd/log/modules*.log | tail -3'
```

You can also `console.log` in your script and watch it through WebView debugging (`chrome://inspect`).
## In the field: pulling an app's crypto apart

> Not a demo. This is what actually came out of one night's work on an app whose request bodies are AES-GCM encrypted and JCE-serialised.

### One recipe

Every request went through `Codec.build(int cmdId, byte[] body, String funId, int flags)` — the packet builder. Hook it:

```json
{
  "process": "main",
  "sample": 5,
  "head": 400,
  "tail": 200,
  "max_logs": 500,
  "hooks": [
    { "class": "com.sample.app.net.Codec", "method": "build", "mode": "log" }
  ]
}
```

Drop it at `/data/user/0/<pkg>/files/dshxpandh.json`, restart the app once, then read the log.

### What came out

```
IN  Codec.build(200, \0d\00\00\01\00\1c&\00<l, null, 12)      ← auth request, cmdId=200
IN  Codec.build(5019, \00\03, , 4)
OUT Codec.build -> Packet(requestId=2, compressType=0, body=[89,89,66,0,0,0,0, 10,0,3,26,…])
```

- **Arguments are the plaintext** (before encryption); **the return value is the finished packet**
- The ticket is right there in the body: `xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx`
- So is the device id: `<device-id>`

40 IN/OUT pairs were enough to reconstruct the whole request/response model — **without decompiling a single line**.

### Why not frida

Tried frida's Java layer first. It failed twice:

| Version | Result |
|---|---|
| 17.27 | `Java is not defined` (bridge is external since 17, needs `frida-compile`) |
| 16.1.4 | `android.js:1591 not a function` (too old for Android 14+) |

After bundling with `frida-compile`, `Java.available` was true — but the first `Java.use` call killed the app:

```
signal 6 (SIGABRT)
Abort message: Check failed: !ReadFlag(ThreadFlag::kSuspensionImmune, …)
```

The module never crashed the app once, and config changes don't need a restart.

### The boundary, stated plainly

The module only sees the Java layer. That app's actual crypto lives in `libcodec.so` —
keys, IV derivation, everything — and this module does not touch native code. That part needs frida.

**Java layer → module. Native layer → frida.** Get that wrong and you waste a day.

---
## Where the boundary is

**Java layer only.** If the logic lives in a `.so`, no recipe will fire.

| Layer | How to tell | Tool |
|---|---|---|
| **Java** | jadx yields names; traces show `com.xxx.Yyy.method(` | **This module** |
| **native** | only a `native` declaration | rizin / Ghidra |
| **WebView** | DOM, fetch, localStorage | **This module** (.js) |
| **On disk** | SQLite, mmkv, prefs | root |

> Can this logic be found by `class.method`? Yes → this module. Only inside `.so` → patch the binary. Already in a file → read with root.

**Out of scope:** native self-checks, APK modification, native UI / Flutter / Canvas, apps not scoped in LSPosed.

## Install

1. Download from [Releases](https://github.com/hehe15855/DSHGoXpandh/releases/latest)
2. Enable in **LSPosed Manager**
3. Scope the target app
4. **Restart that app**
5. Pick a recipe or write your own

## Compatibility

| Item | Requirement |
|---|---|
| Android | 8.0 (API 24) – 16 (API 36) |
| LSPosed | API 93+; built on libxposed API 102 |
| Root | KernelSU / Magisk / APatch |
| Arch | Any — pure Java, no native libs |

## Build

```bash
export ANDROID_JAR=/path/to/platforms/android-36/android.jar
export XAPI_JAR=/path/to/xapi.jar   # optional; not needed for the libxposed path
bash build.sh
```

Ships `api-libxposed/` (source + jar) and `meta-xposed/`, so a fresh clone builds without extra setup.

## Disclaimer

For learning, research, and debugging your own devices.

## License

[MIT](LICENSE)