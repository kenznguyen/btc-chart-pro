// Kiểm tra chart WebView sau khi sửa app.js.
// Trước khi chạy:
//   adb forward tcp:9222 localabstract:webview_devtools_remote_<pid>
//   node tools/check-webview.js
const port = process.env.CDP_PORT || '9222';

(async () => {
const expr = `JSON.stringify({
  innerWidth: window.innerWidth,
  innerHeight: window.innerHeight,
  chartClientHeight: document.getElementById('chart')?.clientHeight,
  chartStyle: document.getElementById('chart')?.style.cssText,
  canvases: Array.from(document.querySelectorAll('canvas')).map(c => ({
    width: c.width, height: c.height,
    rectWidth: Math.round(c.getBoundingClientRect().width),
    rectHeight: Math.round(c.getBoundingClientRect().height)
  }))
})`;

const targets = await (await fetch(`http://127.0.0.1:${port}/json`)).json();
const pages = targets.filter(t => t.type === 'page' && t.url.includes('lwc/index.html'));
if (pages.length === 0) throw new Error('No chart WebView target found');

let ok = true;
for (const target of pages) {
  const ws = new WebSocket(target.webSocketDebuggerUrl);
  await new Promise((resolve, reject) => { ws.onopen = resolve; ws.onerror = reject; });
  const message = await new Promise(resolve => {
    ws.onmessage = ev => {
      const msg = JSON.parse(ev.data);
      if (msg.id === 1) resolve(msg);
    };
    ws.send(JSON.stringify({
      id: 1,
      method: 'Runtime.evaluate',
      params: { expression: expr, returnByValue: true },
    }));
  });
  ws.close();
  const value = JSON.parse(message.result?.result?.value || '{}');
  const fits = value.chartClientHeight <= value.innerHeight && value.canvases?.length > 0;
  console.log(`${fits ? 'PASS' : 'FAIL'} innerHeight=${value.innerHeight} chartHeight=${value.chartClientHeight} canvases=${value.canvases?.length}`);
  if (!fits) ok = false;
}
if (!ok) process.exit(1);
})().catch(error => {
  console.error(error);
  process.exit(1);
});
