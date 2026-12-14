/* webview-dump-auto.js —— 自动版：注入即抓，不用手动调
 *
 * 打开/刷新页面 → 等渲染 → 自动把当前页 POST 给本机 127.0.0.1:8971
 * 页面上有悬浮窗告诉你进度，不用翻 console。
 *
 * 手动补抓：dumpPage()（同一次页面加载里防重复，要再抓就 dumpPage(null, null, true)）
 *
 * 本机接收：recv_html.py（常驻不收工）或 webview_dump.py --name 短名
 */
(function () {
  var PORT = 8971;
  var AUTO_WAIT = 1800;      // 注入后等多久再抓（等 SPA 渲染）
  var AUTO_NAME = 'app';     // 落盘前缀；想按域名分就用 '' 走默认
  var MAX_TRIES = 3;         // 页面还没内容时重试几次
  var RETRY_GAP = 2000;

  var TOAST_ID = '__dsh_dump_toast__';

  function toast(text, tone) {
    var root = document.body || document.documentElement;
    if (!root) return;
    var el = document.getElementById(TOAST_ID);
    if (!el) {
      el = document.createElement('div');
      el.id = TOAST_ID;
      el.style.cssText = [
        'position:fixed', 'z-index:2147483647', 'left:50%', 'bottom:88px',
        'transform:translateX(-50%)', 'max-width:82vw',
        'padding:10px 16px', 'border-radius:12px',
        'font:14px/1.45 -apple-system,system-ui,sans-serif',
        'color:#fff', 'text-align:center', 'white-space:pre-wrap',
        'word-break:break-all', 'box-shadow:0 6px 24px rgba(0,0,0,.35)',
        'transition:opacity .25s', 'opacity:0'
      ].map(function (s) { return s + ' !important'; }).join(';');
      el.addEventListener('click', function () { el.remove(); });
      root.appendChild(el);
    }
    var colors = { info: '#444', ok: '#1a7f37', err: '#c62828', busy: '#1565c0' };
    el.style.setProperty('background', colors[tone] || colors.info, 'important');
    el.textContent = text;
    el.style.setProperty('opacity', '1', 'important');
    if (toast._t) clearTimeout(toast._t);
    if (tone !== 'busy') {
      toast._t = setTimeout(function () {
        el.style.setProperty('opacity', '0', 'important');
      }, tone === 'ok' ? 3500 : 6000);
    }
  }

  function bodyLen() {
    var b = document.body;
    return b ? (b.innerText || '').trim().length : 0;
  }


  // 页面关闭/离开时跟本机说一声：接收端收到 /bye 立刻退，不留进程。
  // 用 sendBeacon —— 页面卸载时 fetch 会被打断，只有它能发出去。
  function sayBye() {
    try {
      var u = 'http://127.0.0.1:' + PORT + '/bye';
      if (navigator.sendBeacon) navigator.sendBeacon(u, 'bye');
      else fetch(u, { method: 'GET', keepalive: true }).catch(function () {});
    } catch (e) {}
  }

  window.dumpPage = function (name, selector, force) {
    if (window.__DSH_SENDING__ && !force) return Promise.resolve(null);
    try {
      var node = selector && document.querySelector(selector);
      var html = node ? node.outerHTML : document.documentElement.outerHTML;
      var kb = Math.round(html.length / 1024);
      var nm = (name === undefined ? AUTO_NAME : name) || (location.hostname || 'page');
      window.__DSH_SENDING__ = 1;
      toast('发送中… ' + kb + ' KB', 'busy');

      return fetch('http://127.0.0.1:' + PORT + '/dump?name=' + encodeURIComponent(nm), {
        method: 'POST',
        headers: { 'Content-Type': 'text/html; charset=utf-8' },
        body: html
      }).then(function (r) {
        if (!r.ok) throw new Error('HTTP ' + r.status);
        return r.json();
      }).then(function (j) {
        window.__DSH_SENDING__ = 0;
        toast('✓ 已抓 ' + Math.round(j.bytes / 1024) + ' KB', 'ok');
        console.log('[dump] ok ' + j.bytes + ' → ' + j.path);
        return j;
      }).catch(function (e) {
        window.__DSH_SENDING__ = 0;
        toast('✗ 发送失败\n接收端没开？跑 recv_html.py', 'err');
        console.log('[dump] fail ' + String(e));
        throw e;
      });
    } catch (e) {
      window.__DSH_SENDING__ = 0;
      toast('✗ 出错 ' + String(e), 'err');
      console.log('[dump] error ' + String(e));
    }
  };

  // 每次页面加载只自动抓一次（刷新会重来，这正是「打开就抓」的意思）
  if (window.__DSH_AUTO_STARTED__) return;
  window.addEventListener('pagehide', sayBye);
  window.addEventListener('beforeunload', sayBye);
  window.__DSH_AUTO_STARTED__ = 1;

  function tryAuto(tries) {
    // 页面还没渲染出东西，等一等再试
    if (bodyLen() < 200 && tries > 0) {
      setTimeout(function () { tryAuto(tries - 1); }, RETRY_GAP);
      return;
    }
    toast('自动抓取中…', 'busy');
    window.dumpPage(undefined, null, true);
  }

  var start = function () { setTimeout(function () { tryAuto(MAX_TRIES); }, AUTO_WAIT); };
  if (document.readyState === 'complete') start();
  else window.addEventListener('load', start, { once: true });

  console.log('[dump] auto ready — 页面加载 ' + AUTO_WAIT + 'ms 后自动抓取；手动补抓 dumpPage(null,null,true)');
})();
