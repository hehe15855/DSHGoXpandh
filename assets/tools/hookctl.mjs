#!/usr/bin/env node
/**
 * hookctl —— DSHxpandh 的运行时配置工具（命令行，等价于配方页）
 *
 * 配置优先级（HookEntry）：
 *   #ext  <app>/files/dshxpandh.json     最高
 *   #usr  /sdcard/DSHxpandh/<pkg>.json
 *   #own  APK assets/profiles/<pkg>.json
 *   #glo  /sdcard/DSHxpandh/config.json
 *   #def  APK assets/profiles/default.json   兜底
 *
 * 重要：写 config.json（全局）时，只要目标 App 还有 #ext / #usr，就会被静默覆盖，
 * 日志里一个字都不报。所以带 --pkg 时本工具直接写 #ext（并 chown 给 App 的 uid）。
 *
 * 用法：
 *   hookctl status [--pkg <pkg>]        看配置；带 pkg 则显示五级生效链与实际生效的那份
 *   hookctl recipes                     列出内置配方
 *   hookctl recipe <name> [--pkg <pkg>] 套配方（带 pkg 写 #ext）
 *   hookctl hook --class C --method M [--mode log|args|return|js] [--pkg <pkg>]
 *   hookctl action call --class C --method M [--pkg <pkg>]
 *   hookctl action cookie --url U [--pkg <pkg>]
 *   hookctl tune --sample N --window_ms N --head N --tail N --max_logs N [--pkg <pkg>]
 *   hookctl on <pkg...> / off <pkg...>  config.json 的 enable_for
 *   hookctl ext <pkg> [--from <file>]   把当前配置写进 App 私有目录
 *   hookctl clear-ext <pkg>             删掉 App 私有配置（恢复下一级）
 *   hookctl log <pkg> [--grep kw] [--tail N]
 *   hookctl clear <pkg> / restart <pkg>
 *   hookctl restore                     回滚 config.json
 *   hookctl off-all                     删除 config.json
 */
import fs from 'node:fs'
import path from 'node:path'
import { execFileSync } from 'node:child_process'

const ROOT = '/sdcard/DSHxpandh'
const CFG = path.join(ROOT, 'config.json')
const CAP = path.join(ROOT, 'capabilities.json')
const BAK = path.join(ROOT, 'config.json.bak')

function sh(cmd, t = 60000) {
  try { return execFileSync('sh', ['-c', cmd], { encoding: 'utf8', timeout: t }) }
  catch (e) { return String((e && e.stdout) || '') + String((e && e.stderr) || '') }
}
function psh(cmd) { return sh("psh '" + String(cmd).replace(/'/g, "'\\''") + "'") }
function readCfg() { try { return JSON.parse(fs.readFileSync(CFG, 'utf8')) } catch { return null } }
function writeCfg(o) {
  try { fs.mkdirSync(ROOT, { recursive: true }) } catch {}
  try { if (fs.existsSync(CFG)) fs.copyFileSync(CFG, BAK) } catch {}
  fs.writeFileSync(CFG, JSON.stringify(o, null, 2), 'utf8')
}
function recipesMeta() { try { const d = JSON.parse(fs.readFileSync(CAP, 'utf8')); return d.recipes || [] } catch { return [] } }
function logPath(p) { return '/data/user/0/' + p + '/files/dshxpandh-hook.log' }
function extPath(p) { return '/data/user/0/' + p + '/files/dshxpandh.json' }
function usrPath(p) { return ROOT + '/' + p + '.json' }

const A = process.argv.slice(2)
const cmd = A[0]
const val = (k, d) => { const i = A.indexOf('--' + k); return i >= 0 && A[i + 1] ? A[i + 1] : d }
const pos = () => { const o = []; for (let i = 0; i < A.length; i++) { if (A[i].startsWith('--')) { i++; continue } o.push(A[i]) } return o }
const pkgArg = () => val('pkg', '')

/** 把一份配置写到目标 App 私有目录（#ext），并 chown 给它自己的 uid */
function writeExt(pkg, body) {
  const b64 = Buffer.from(body, 'utf8').toString('base64')
  const owner = psh("stat -c '%U:%G' /data/user/0/" + pkg + "/files 2>/dev/null").trim()
  const own = owner && owner.indexOf(':') > 0 ? owner : (pkg + ': ' + pkg)
  const cmdline = [
    'mkdir -p /data/user/0/' + pkg + '/files',
    'echo ' + b64 + ' | base64 -d > ' + extPath(pkg),
    'chown ' + own + ' ' + extPath(pkg),
    'chmod 600 ' + extPath(pkg),
    'ls -la ' + extPath(pkg),
  ].join(' && ')
  return psh(cmdline)
}

/** 目标 App 现在到底会用哪一份 */
function effectiveSource(pkg) {
  const ext = psh("wc -c < " + extPath(pkg) + " 2>/dev/null").trim()
  if (ext && /^[0-9]+$/.test(ext) && parseInt(ext, 10) > 0) return { tag: '#ext', path: extPath(pkg), size: parseInt(ext, 10) }
  if (fs.existsSync(usrPath(pkg))) return { tag: '#usr', path: usrPath(pkg), size: fs.statSync(usrPath(pkg)).size }
  const own = sh("unzip -p /data/app/*/io.github.hehe15855.dshxpandh*/base.apk 'assets/profiles/" + pkg + ".json' 2>/dev/null | wc -c").trim()
  if (own && /^[0-9]+$/.test(own) && parseInt(own, 10) > 0) return { tag: '#own', path: 'APK assets/profiles/' + pkg + '.json', size: parseInt(own, 10) }
  if (fs.existsSync(CFG)) return { tag: '#glo', path: CFG, size: fs.statSync(CFG).size }
  return { tag: '#def', path: 'APK assets/profiles/default.json', size: null }
}

/** 写配置：有 pkg 走 #ext，没有就写全局并提示风险 */
function persist(cfg, pkg, label) {
  if (pkg) {
    console.log(writeExt(pkg, JSON.stringify(cfg, null, 1)))
    console.log('已写入 #ext（最高优先级）——' + label)
    console.log('重启生效: hookctl restart ' + pkg)
  } else {
    writeCfg(cfg)
    console.log('已写入 ' + CFG + '（第 4 优先级）——' + label)
    const warn = []
    for (const p of (cfg.enable_for || [])) {
      const eff = effectiveSource(p)
      if (eff.tag === '#ext' || eff.tag === '#usr') warn.push(p + ' 实际用 ' + eff.tag + '，全局配置会被它盖住')
    }
    if (warn.length) { console.log(''); for (const w of warn) console.log('⚠ ' + w); console.log('  改用: hookctl ... --pkg <包名>  直接写 #ext') }
  }
}

const HELP = [
  'hookctl —— DSHxpandh 运行时配置工具',
  '',
  '  status [--pkg P]            看配置；带 P 显示五级生效链',
  '  recipes                     列出内置配方',
  '  recipe <name> [--pkg P]     套配方',
  '  hook --class C --method M [--mode log|args|return|js] [--pkg P]',
  '  action call --class C --method M [--pkg P]',
  '  action cookie --url U [--pkg P]',
  '  tune --sample N --window_ms N --head N --tail N --max_logs N [--pkg P]',
  '  on <pkg...> / off <pkg...>  全局 config.json 的 enable_for',
  '  ext <pkg> [--from F]        把当前配置写进 App 私有目录',
  '  clear-ext <pkg>             删掉 App 私有配置，恢复下一级',
  '  log <pkg> [--grep kw] [--tail N]',
  '  clear <pkg> / restart <pkg>',
  '  restore / off-all',
  '',
  '提示：带 --pkg 的命令写 #ext（最高优先级，不会被覆盖）；',
  '      不带则写 config.json（第 4 优先级，可能被 #ext/#usr 盖掉）。',
].join('\n')

if (!cmd || cmd === 'help' || cmd === '--help') { console.log(HELP); process.exit(0) }

if (cmd === 'status') {
  const pkg = pkgArg()
  if (pkg) {
    const eff = effectiveSource(pkg)
    console.log('目标      :', pkg)
    console.log('实际生效  :', eff.tag, '(' + eff.path + ')' + (eff.size != null ? ' ' + eff.size + 'B' : ''))
    console.log('')
    console.log('五级链（前面盖住后面）：')
    const chain = [
      ['#ext', extPath(pkg)],
      ['#usr', usrPath(pkg)],
      ['#own', 'APK assets/profiles/' + pkg + '.json'],
      ['#glo', CFG],
      ['#def', 'APK assets/profiles/default.json'],
    ]
    for (const [tag, p] of chain) {
      let mark = '  '
      if (tag === eff.tag) mark = '→ '
      console.log('  ' + mark + tag.padEnd(5) + ' ' + p)
    }
    const extTxt = psh("cat " + extPath(pkg) + " 2>/dev/null").trim()
    if (extTxt) { console.log(''); console.log('#ext 内容:'); console.log(extTxt.slice(0, 600)) }
    process.exit(0)
  }
  const c = readCfg()
  if (!c) { console.log('无 config.json —— 使用 assets/profiles/default.json'); process.exit(0) }
  console.log('文件    :', CFG)
  console.log('recipe  :', c.recipe || '(无，用自定义 hooks)')
  console.log('enable  :', (c.enable_for || []).join(', ') || '(空 → 不启用)')
  if (c.hooks) for (const h of c.hooks) console.log('  hook  :', (h.class || (h.classes || []).join(',')), '#' + h.method, '[' + (h.mode || 'log') + ']')
  if (c.actions) for (const a of c.actions) console.log('  action:', a.type, a.class || a.url || '')
  const t = ['sample', 'window_ms', 'head', 'tail', 'max_logs'].filter(k => c[k] != null).map(k => k + '=' + c[k])
  if (t.length) console.log('调参    :', t.join(' '))
  process.exit(0)
}

if (cmd === 'recipes') {
  for (const r of recipesMeta()) {
    console.log((r.id || '').padEnd(18), r.name || '')
    if (r.when) console.log(''.padEnd(18), '— ' + r.when)
  }
  process.exit(0)
}

if (cmd === 'recipe') {
  const name = pos()[1]
  if (!name) { console.log('用法: hookctl recipe <name> [--pkg P]'); process.exit(1) }
  const pkg = pkgArg()
  const known = recipesMeta().map(r => r.id)
  if (known.length && !known.includes(name)) {
    console.log('未知配方: ' + name)
    console.log('可用: ' + known.join(', '))
    process.exit(1)
  }
  // 只写配方名：模块启动时会自己去 APK 的 assets/recipes/<name>.json 展开，
  // 所以工具不需要读配方正文，也就不依赖任何本机路径。
  const body = JSON.stringify({ recipe: name, process: 'main' }, null, 1)
  if (pkg) {
    console.log(writeExt(pkg, body))
    console.log('已套用配方 ' + name + ' → #ext（模块启动时自动展开）')
    console.log('重启生效: hookctl restart ' + pkg)
    process.exit(0)
  }
  const c = readCfg() || {}
  c.recipe = name; delete c.hooks
  persist(c, '', 'recipe=' + name)
  process.exit(0)
}

if (cmd === 'on' || cmd === 'off') {
  const pkgs = pos().slice(1)
  if (!pkgs.length) { console.log('用法: hookctl ' + cmd + ' <pkg> [...]'); process.exit(1) }
  const c = readCfg() || { process: 'main' }
  let l = Array.isArray(c.enable_for) ? c.enable_for.slice() : []
  if (cmd === 'on') { for (const p of pkgs) if (!l.includes(p)) l.push(p) }
  else l = l.filter(x => !pkgs.includes(x))
  c.enable_for = l
  persist(c, '', 'enable_for 更新')
  process.exit(0)
}

if (cmd === 'hook') {
  const hooks = []
  for (let i = 0; i < A.length; i++) {
    if (A[i] === '--class' && A[i + 1]) {
      const cls = A[i + 1]; let method = '', mode = 'log'
      for (let j = i + 1; j < A.length; j++) {
        if (A[j] === '--method' && A[j + 1]) method = A[j + 1]
        if (A[j] === '--mode' && A[j + 1]) mode = A[j + 1]
        if (A[j] === '--class') break
      }
      if (method) hooks.push({ class: cls, method, mode })
    }
  }
  if (!hooks.length) { console.log('用法: hookctl hook --class C --method M [--mode log]'); process.exit(1) }
  const pkg = pkgArg()
  const c = readCfg() || { process: 'main' }
  delete c.recipe; c.hooks = hooks
  if (c.sample == null) c.sample = 20
  if (c.window_ms == null) c.window_ms = 500
  if (c.max_logs == null) c.max_logs = 10000
  persist(c, pkg, hooks.length + ' 条 hook')
  process.exit(0)
}

if (cmd === 'action') {
  const kind = pos()[1]
  if (kind !== 'call' && kind !== 'cookie') { console.log('用法: hookctl action call|cookie ...'); process.exit(1) }
  const pkg = pkgArg()
  const c = readCfg() || { process: 'main' }
  c.actions = Array.isArray(c.actions) ? c.actions : []
  if (kind === 'call') {
    const cls = val('class'), mtd = val('method')
    if (!cls || !mtd) { console.log('需要 --class 与 --method'); process.exit(1) }
    c.actions.push({ type: 'call', class: cls, method: mtd })
  } else {
    c.actions.push({ type: 'cookie', url: val('url', 'https://www.google.com') })
  }
  if (!c.process) c.process = 'main'
  persist(c, pkg, 'action ' + kind)
  console.log('结果看: hookctl log <pkg> --grep ACT')
  process.exit(0)
}

if (cmd === 'tune') {
  const pkg = pkgArg()
  const c = readCfg() || { process: 'main' }
  let n = 0
  for (const k of ['sample', 'window_ms', 'head', 'tail', 'max_logs']) {
    const v = val(k, null)
    if (v != null && /^[0-9]+$/.test(v)) { c[k] = parseInt(v, 10); n++ }
  }
  persist(c, pkg, n + ' 项调参')
  process.exit(0)
}

if (cmd === 'ext') {
  const pkg = pos()[1]
  if (!pkg) { console.log('用法: hookctl ext <pkg> [--from F]'); process.exit(1) }
  const from = val('from', '')
  let body = null
  if (from && fs.existsSync(from)) body = fs.readFileSync(from, 'utf8')
  else { const c = readCfg(); if (c) body = JSON.stringify(c, null, 1) }
  if (!body) { console.log('没有可写的配置'); process.exit(1) }
  console.log(writeExt(pkg, body))
  console.log('已写入 #ext；重启: hookctl restart ' + pkg)
  process.exit(0)
}

if (cmd === 'clear-ext') {
  const pkg = pos()[1]
  if (!pkg) { console.log('用法: hookctl clear-ext <pkg>'); process.exit(1) }
  if (!pkg || !/^[a-zA-Z0-9._]+$/.test(pkg)) { console.log('包名不合法'); process.exit(1) }
  console.log(psh('rm -f ' + extPath(pkg) + '; echo REMOVED'))
  console.log('#ext 已删除，现在回落到下一级。重启生效: hookctl restart ' + pkg)
  process.exit(0)
}

if (cmd === 'log') {
  const pkg = pos()[1]
  if (!pkg) { console.log('用法: hookctl log <pkg> [--grep kw] [--tail N]'); process.exit(1) }
  let c = 'tail -n ' + val('tail', '60') + ' ' + logPath(pkg)
  const g = val('grep', '')
  if (g) c += " | grep -i '" + g.replace(/'/g, '') + "'"
  console.log(psh(c) || '(无输出——App 可能没重启，或配置没生效)')
  process.exit(0)
}

if (cmd === 'clear') { const p = pos()[1]; if (!p) { console.log('用法: hookctl clear <pkg>'); process.exit(1) } console.log(psh('rm -f ' + logPath(p) + '; echo CLEARED')); process.exit(0) }
if (cmd === 'restart') { const p = pos()[1]; if (!p) { console.log('用法: hookctl restart <pkg>'); process.exit(1) } console.log(psh('am force-stop ' + p + '; echo STOPPED')); process.exit(0) }

if (cmd === 'restore') {
  if (!fs.existsSync(BAK)) { console.log('没有备份'); process.exit(1) }
  fs.copyFileSync(BAK, CFG)
  console.log('已恢复 config.json.bak')
  process.exit(0)
}
if (cmd === 'off-all') { try { fs.unlinkSync(CFG) } catch {} console.log('已删除 config.json'); process.exit(0) }

console.log('未知命令:', cmd); console.log(HELP); process.exit(1)
