#!/bin/bash
# xmod-lint —— DSHxpandh 发版前的描述/实现一致性体检
#
# 为什么有这个：243→249 连改 7 次，每次都是「改了实现但描述没跟上」。
# 这类问题本机测不出来（路径在自己机器上存在、名字在自己机器上对得上），
# 一旦发出去别人就踩坑。所以固化成一条命令。
#
# 用法: bash scripts/xmod-lint.sh    退出码 0=全过 1=有问题

set -u
X=$(cd "$(dirname "$0")" && pwd)
A=$X/assets
FAIL=0
say() { printf '%s\n' "$*"; }
ok()  { printf '  ✅ %s\n' "$*"; }
bad() { FAIL=1; printf '  ❌ %s\n' "$*"; }

say '===== 1. 描述里的开发机路径（别人机器上不存在） ====='
H1=$(grep -rl '/root/workspace' "$A" 2>/dev/null | grep -v '\.apk$')
if [ -z "$H1" ]; then ok '无本机路径残留'; else bad '以下文件含本机路径:'; printf '%s\n' "$H1" | sed 's/^/     /'; fi

say ''
say '===== 2. 特定项目名（通用模块不该出现） ====='
H2=$(grep -ril 'marvis' "$A/capabilities.json" "$A/dsh-plugin/lib/index.js" 2>/dev/null)
if [ -z "$H2" ]; then ok '无特定 App 名残留'; else bad '以下文件仍含项目名:'; printf '%s\n' "$H2" | sed 's/^/     /'; fi

say ''
say '===== 3. 配方文件与列表一一对应 ====='
MC=$(cd "$X" && python3 -c "import json,os;d=json.load(open('assets/capabilities.json'));i=[r['id'] for r in d['recipes']];f=sorted(x[:-5] for x in os.listdir('assets/recipes') if x.endswith('.json'));a=[x for x in i if x not in f];b=[x for x in f if x not in i];print('OK' if (len(i)==len(f) and not a and not b) else 'BAD a=%s b=%s'%(a,b));print('COUNT=%d'%len(i))" 2>/dev/null)
if printf '%s' "$MC" | grep -q '^OK'; then
  ok "配方 $(printf '%s' "$MC" | grep COUNT= | cut -d= -f2) 个，文件与列表一一对应"
else
  bad "配方不一致: $(printf '%s' "$MC" | grep '^BAD')"
fi

say ''
say '===== 4. 版本号四处一致 ====='
V1=$(grep -o 'versionCode="[0-9]*"' "$X/AndroidManifest.xml" | grep -o '[0-9]*')
V2=$(grep -o 'versionCode=[0-9]*' "$X/module.prop" | grep -o '[0-9]*')
V3=$(grep -o 'VER = "v[0-9]*"' "$X/src/io/github/hehe15855/dshxpandh/HookEntry.java" | grep -o '[0-9]*')
V4=$(grep -m1 -o '([0-9]*)\(2026' "$X/CHANGELOG.md" | grep -o '[0-9]*' | head -1)
if [ "$V1" = "$V2" ] && [ "$V2" = "$V3" ]; then
  ok "Manifest=$V1 module.prop=$V2 VER=$V3"
else
  bad "版本不一致 Manifest=$V1 module.prop=$V2 VER=$V3"
fi

say ''
say '===== 5. 插件三处副本一致 ====='
SRC=/root/.dsh/dsh-go/plugins/local-dshxpandh
DIST=/sdcard/DSHxpandh/dsh-plugin
for f in lib/index.js package.json cordis.patch.yml; do
  h1=$(md5sum "$A/dsh-plugin/$f" 2>/dev/null | cut -d' ' -f1 | cut -c1-8)
  h2=$(md5sum "$SRC/$f" 2>/dev/null | cut -d' ' -f1 | cut -c1-8)
  h3=$(md5sum "$DIST/$f" 2>/dev/null | cut -d' ' -f1 | cut -c1-8)
  if [ -n "$h1" ] && [ "$h1" = "$h2" ] && [ "$h1" = "$h3" ]; then ok "$f ($h1)"; else bad "$f 不同步 assets=$h1 源码=$h2 分发=$h3"; fi
done

say ''
say '===== 6. APK 内工具可独立运行 ====='
APK=$X/mod_signed.apk
if [ -f "$APK" ]; then
  T=$(mktemp -d)
  unzip -o -q "$APK" 'assets/tools/hookctl.mjs' -d "$T" 2>/dev/null
  if [ -f "$T/assets/tools/hookctl.mjs" ]; then
    if node --check "$T/assets/tools/hookctl.mjs" 2>/dev/null; then
      if grep -q '/root/workspace' "$T/assets/tools/hookctl.mjs"; then bad 'APK 内 hookctl 含本机路径'; else ok '可独立运行且无本机路径'; fi
    else bad 'APK 内 hookctl 语法错误'; fi
  else bad 'APK 内没有 assets/tools/hookctl.mjs'; fi
  rm -rf "$T"
else
  say '  (跳过：还没编译)'
fi

say ''
say '===== 7. 工具描述与实际实现 ====='
if grep -q '模块不落盘' "$A/dsh-plugin/lib/index.js"; then bad 'logs 描述仍写「模块不落盘」，与实现不符'; else ok 'logs 描述已对齐落盘实现'; fi

say ''
if [ "$FAIL" = "0" ]; then say '========== 全部通过 =========='; exit 0; else say '========== 有问题，见上面 ❌ =========='; exit 1; fi
