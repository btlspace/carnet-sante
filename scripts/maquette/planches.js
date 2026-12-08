// Dessine une image PNG par page de la maquette (docs/design/pages/) à partir de docs/design/source.
// Usage : python3 scripts/maquette/statique.py docs/design/source /tmp/maquette app/src/main/res/font/figtree.ttf
//         cp docs/design/source/canvas.json /tmp/maquette/ && node scripts/maquette/planches.js /tmp/maquette
// Demande Playwright (Chromium).
const { chromium } = require('playwright');
const fs = require('fs'), path = require('path');
const [,, outDir] = process.argv;
const d = JSON.parse(fs.readFileSync(path.join(outDir, 'canvas.json'), 'utf8'));
const esc = s => s.replace(/&/g,'&amp;').replace(/</g,'&lt;');
const font = path.resolve(__dirname, '../../app/src/main/res/font/figtree.ttf');
(async () => {
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ deviceScaleFactor: 1 });
  for (const p of d.pages) {
    const boards = Object.entries(d.boards).filter(([,b]) => b.page === p.id);
    const notes = Object.values(d.notes).filter(n => n.page === p.id);
    let W = 0, H = 0;
    for (const [,b] of boards) { W = Math.max(W, b.x + b.w); H = Math.max(H, b.y + b.h); }
    for (const n of notes) { W = Math.max(W, n.x + (n.w||300)); H = Math.max(H, n.y + 200); }
    const pad = 60, off = 60;
    let h = `<!doctype html><html><head><meta charset="utf-8"><style>@font-face{font-family:Figtree;src:url('file://${font}')}
body{margin:0;background:#E9ECEA;font-family:Figtree,sans-serif}
.b{position:absolute;border-radius:28px;overflow:hidden;box-shadow:0 2px 12px rgba(0,0,0,.12);background:#fff;border:0}
.bt{position:absolute;font-size:15px;font-weight:600;color:#3d4a45}
.n{position:absolute;background:#D6EEE7;border-radius:10px;padding:14px 16px;font-size:15px;line-height:21px;color:#14211D;box-sizing:border-box}
.n.blue{background:#DCE8F8}
.t1{position:absolute;font-size:34px;font-weight:700;color:#14211D;line-height:40px}
</style></head><body><div style="position:relative;width:${W+2*pad}px;height:${H+off+pad}px">`;
    for (const [f,b] of boards) {
      const src = 'file://' + path.join(outDir, 'static', f.replace('.dc.html', '.html'));
      h += `<div class="bt" style="left:${b.x+pad}px;top:${b.y+off-26}px">${esc(b.title||f)}</div>`;
      h += `<iframe class="b" style="left:${b.x+pad}px;top:${b.y+off}px;width:${b.w}px;height:${b.h}px;border-radius:${b.radius??0}px" src="${src}" scrolling="no"></iframe>`;
    }
    for (const n of notes) {
      if (n.kind === 'title1') h += `<div class="t1" style="left:${n.x+pad}px;top:${n.y+off-50}px;width:${n.w||1200}px">${esc(n.text)}</div>`;
      else h += `<div class="n ${n.fill==='blue'?'blue':''}" style="left:${n.x+pad}px;top:${n.y+off}px;width:${n.w||300}px">${esc(n.text)}</div>`;
    }
    h += '</div></body></html>';
    const hp = path.join(outDir, `page-${p.id}.html`);
    fs.writeFileSync(hp, h);
    const page = await ctx.newPage();
    await page.setViewportSize({ width: W + 2*pad, height: H + off + pad });
    await page.goto('file://' + hp, { waitUntil: 'load' });
    await page.waitForTimeout(800);
    await page.screenshot({ path: path.join(outDir, `${p.id}.png`), fullPage: true });
    console.log(p.id, W, H, boards.length, notes.length);
    await page.close();
  }
  await browser.close();
})();
