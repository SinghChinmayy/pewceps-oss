/**
 * The chart that apps supporting MCP Apps draw in the chat for get_daily_values and get_heart_rate. One page, no
 * framework and nothing fetched: it speaks the MCP Apps postMessage protocol (ui/initialize, then the host pushes
 * ui/notifications/tool-result) and draws the tool's structured content as SVG. Source colors are the web app's
 * (--chart-1..10, light and dark), so a source looks the same everywhere. The script avoids backticks so this file
 * can hold it in a template literal unchanged.
 */

export const CHART_URI = 'ui://pewceps/chart.html'
export const CHART_MIME = 'text/html;profile=mcp-app'
/** Widget-only data in a tool result's _meta: each source's color slot. */
export const CHART_META = 'pewceps/source-colors'

/** _meta on a tool whose result the chart draws. ChatGPT reads the openai key; the others are the MCP Apps keys. */
export const chartToolMeta = { ui: { resourceUri: CHART_URI }, 'ui/resourceUri': CHART_URI, 'openai/outputTemplate': CHART_URI }

export const CHART_HTML = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Pewceps chart</title>
<style>
:root {
  color-scheme: light;
  --surface: var(--color-background-primary, #ffffff);
  --ink: var(--color-text-primary, #191919);
  --ink-2: var(--color-text-secondary, #666666);
  --grid: var(--color-border-secondary, #e8e8e8);
  --s0: #2a78d6; --s1: #1baf7a; --s2: #eda100; --s3: #008300; --s4: #4a3aa7;
  --s5: #e34948; --s6: #e87ba4; --s7: #eb6834; --s8: #6b7280; --s9: #0e7490;
}
:root[data-theme="dark"] {
  color-scheme: dark;
  --surface: var(--color-background-primary, #191919);
  --ink: var(--color-text-primary, #efefef);
  --ink-2: var(--color-text-secondary, #9c9c9c);
  --grid: var(--color-border-secondary, #333333);
  --s0: #3987e5; --s1: #199e70; --s2: #c98500; --s3: #2fa32f; --s4: #9085e9;
  --s5: #e66767; --s6: #d55181; --s7: #d95926; --s8: #9ca3af; --s9: #22a5c3;
}
* { box-sizing: border-box; }
html, body { margin: 0; background: var(--surface); color: var(--ink); font: 13px/1.4 var(--font-sans, system-ui, -apple-system, sans-serif); }
main { padding: 12px 14px 10px; }
header { display: flex; align-items: baseline; gap: 8px; flex-wrap: wrap; }
h1 { font-size: 14px; font-weight: 600; margin: 0; }
.sub { color: var(--ink-2); }
.hero { font-size: 22px; font-weight: 600; font-variant-numeric: tabular-nums; margin: 2px 0 6px; }
.hero small { font-size: 13px; font-weight: 400; color: var(--ink-2); margin-left: 4px; }
button { margin-left: auto; font: inherit; color: var(--ink-2); background: none; border: 1px solid var(--grid); border-radius: 6px; padding: 2px 8px; cursor: pointer; }
.legend { display: flex; gap: 12px; flex-wrap: wrap; margin: 4px 0; color: var(--ink-2); }
.legend i { display: inline-block; width: 10px; height: 10px; border-radius: 3px; margin-right: 5px; vertical-align: -1px; }
.plot { position: relative; }
svg { display: block; width: 100%; overflow: visible; }
svg text { fill: var(--ink-2); font-size: 11px; font-variant-numeric: tabular-nums; }
.tip { position: absolute; pointer-events: none; background: var(--surface); color: var(--ink); border: 1px solid var(--grid); border-radius: 6px; padding: 6px 8px; box-shadow: 0 2px 8px rgba(0,0,0,.12); white-space: nowrap; display: none; font-variant-numeric: tabular-nums; }
.tip b { font-weight: 600; }
table { width: 100%; border-collapse: collapse; margin-top: 6px; font-variant-numeric: tabular-nums; }
th, td { text-align: left; padding: 3px 6px; border-bottom: 1px solid var(--grid); }
th { color: var(--ink-2); font-weight: 500; }
.empty { color: var(--ink-2); padding: 24px 0; }
</style>
</head>
<body>
<main id="root"><p class="empty">Waiting for data…</p></main>
<script>
(function () {
  var NS = 'http://www.w3.org/2000/svg';
  var root = document.getElementById('root');
  var data = null, colors = {}, showTable = false, nextId = 0, pending = {};

  function send(msg) { msg.jsonrpc = '2.0'; window.parent.postMessage(msg, '*'); }
  function request(method, params) {
    return new Promise(function (resolve) { var id = ++nextId; pending[id] = resolve; send({ id: id, method: method, params: params }); });
  }
  function applyHost(ctx) {
    if (!ctx) return;
    if (ctx.theme) document.documentElement.setAttribute('data-theme', ctx.theme);
    var vars = ctx.styles && ctx.styles.variables;
    if (vars) Object.keys(vars).forEach(function (k) { if (vars[k]) document.documentElement.style.setProperty(k, vars[k]); });
  }
  window.addEventListener('message', function (e) {
    if (e.source !== window.parent) return;
    var m = e.data;
    if (!m || m.jsonrpc !== '2.0') return;
    if (m.id != null && !m.method && pending[m.id]) { pending[m.id](m.result || {}); delete pending[m.id]; return; }
    if (m.method === 'ui/notifications/tool-result' && m.params) {
      data = m.params.structuredContent || null;
      colors = (m.params._meta && m.params._meta['${CHART_META}']) || {};
      render();
    } else if (m.method === 'ui/notifications/host-context-changed') { applyHost(m.params); render(); }
    else if (m.id != null && m.method) send({ id: m.id, result: {} });
  });
  request('ui/initialize', { appInfo: { name: 'pewceps-chart', version: '1' }, appCapabilities: {}, protocolVersion: '2026-01-26' })
    .then(function (r) { applyHost(r.hostContext); send({ method: 'ui/notifications/initialized', params: {} }); });

  var lastHeight = 0;
  function reportSize() {
    var h = Math.ceil(document.documentElement.scrollHeight);
    if (h !== lastHeight) { lastHeight = h; send({ method: 'ui/notifications/size-changed', params: { height: h } }); }
  }
  if (window.ResizeObserver) new ResizeObserver(reportSize).observe(document.body);
  var resizeTimer;
  window.addEventListener('resize', function () { clearTimeout(resizeTimer); resizeTimer = setTimeout(render, 100); });

  function el(name, attrs, parent) {
    var n = document.createElementNS(NS, name);
    for (var k in attrs) n.setAttribute(k, attrs[k]);
    if (parent) parent.appendChild(n);
    return n;
  }
  function html(tag, text, cls) { var n = document.createElement(tag); if (text != null) n.textContent = text; if (cls) n.className = cls; return n; }
  function color(source, i) { var slot = colors[source]; return 'var(--s' + (slot == null ? i % 10 : slot % 10) + ')'; }
  var MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
  function dayLabel(d) { return MONTHS[+d.slice(5, 7) - 1] + ' ' + (+d.slice(8, 10)); }
  function dayNum(d) { return Date.UTC(+d.slice(0, 4), +d.slice(5, 7) - 1, +d.slice(8, 10)) / 864e5; }
  function minutes(t) { return +t.slice(0, 2) * 60 + +t.slice(3, 5); }
  function fmt(v, unit) {
    if (v == null) return '–';
    var n = Math.abs(v) >= 1000 ? Math.round(v).toLocaleString() : String(Math.round(v * 10) / 10);
    return unit ? n + ' ' + unit : n;
  }
  function niceTicks(lo, hi, count) {
    if (lo === hi) { lo -= 1; hi += 1; }
    var raw = (hi - lo) / count, mag = Math.pow(10, Math.floor(Math.log10(raw))), step = mag;
    [1, 2, 2.5, 5, 10].some(function (m) { step = m * mag; return raw <= step; });
    var start = Math.floor(lo / step) * step, out = [];
    for (var v = start; v <= hi + step * 0.5; v += step) out.push(Math.round(v * 1e6) / 1e6);
    return out;
  }
  var TITLES = { weight: 'Weight', steps: 'Steps', sleep: 'Sleep', workouts: 'Workouts' };
  function metricTitle(m) { return m.replace(/_(kg|cm|percent)$/, '').replace(/_/g, ' ').replace(/^./, function (c) { return c.toUpperCase(); }); }

  /** Turns either tool's content into series of points with x, y and, for heart rate, a min/max band. */
  function model(d) {
    if (d.buckets) {
      return {
        title: 'Heart rate', unit: 'bpm', sub: dayLabel(d.day) + (d.buckets_from ? ' · ' + d.buckets_from : ''), bars: false, band: true, xKind: 'time',
        series: d.buckets.length ? [{ name: d.buckets_from || 'Heart rate', points: d.buckets.map(function (b) { return { x: minutes(b.time), y: b.avg_bpm, lo: b.min_bpm, hi: b.max_bpm, label: b.time }; }) }] : [],
        hero: d.sources && d.sources[0] ? { value: d.sources[0].avg_bpm, note: 'average, ' + d.sources[0].min_bpm + '–' + d.sources[0].max_bpm + ' bpm' } : null,
      };
    }
    var rows = d.rows || [], bySource = {}, order = [];
    // all_sources gives several rows a day: one line per source. Otherwise one line, each day from its best source.
    var seen = {}, perSource = rows.some(function (r) { if (seen[r.day]) return true; seen[r.day] = 1; return false; });
    rows.forEach(function (r) {
      var key = perSource ? r.source : 'all';
      if (!bySource[key]) { bySource[key] = []; order.push(key); }
      bySource[key].push({ x: dayNum(r.day), y: r.value, label: dayLabel(r.day), day: r.day, source: r.source });
    });
    var last = rows[rows.length - 1];
    return {
      title: d.type === 'measurements' ? metricTitle(d.metric || '') : (TITLES[d.type] || d.type), unit: d.unit === 'hours asleep' ? 'h' : d.unit,
      sub: dayLabel(d.from) + ' – ' + dayLabel(d.to), bars: !perSource && (d.type === 'steps' || d.type === 'workouts'), band: false, xKind: 'day',
      x0: dayNum(d.from), x1: dayNum(d.to), perSource: perSource,
      series: order.map(function (k) { return { name: k === 'all' ? null : k, points: bySource[k] }; }),
      hero: last ? { value: last.value, note: dayLabel(last.day) + ' · ' + last.source } : null,
    };
  }

  function render() {
    root.textContent = '';
    if (!data) { root.appendChild(html('p', 'Waiting for data…', 'empty')); return reportSize(); }
    var m = model(data);
    var head = html('header');
    head.appendChild(html('h1', m.title));
    head.appendChild(html('span', m.sub, 'sub'));
    var toggle = html('button', showTable ? 'Chart' : 'Table');
    toggle.onclick = function () { showTable = !showTable; render(); };
    head.appendChild(toggle);
    root.appendChild(head);
    if (m.hero) {
      var hero = html('div', fmt(m.hero.value, m.unit), 'hero');
      hero.appendChild(html('small', m.hero.note));
      root.appendChild(hero);
    }
    if (!m.series.length) { root.appendChild(html('p', 'No data in this range.', 'empty')); return reportSize(); }
    if (m.series.length > 1) {
      var legend = html('div', null, 'legend');
      m.series.forEach(function (s, i) { var item = html('span', s.name); var sw = html('i'); sw.style.background = color(s.name, i); item.prepend(sw); legend.appendChild(item); });
      root.appendChild(legend);
    }
    if (showTable) { root.appendChild(table(m)); return reportSize(); }
    root.appendChild(chart(m));
    reportSize();
  }

  function table(m) {
    var t = html('table'), tr = html('tr');
    [m.xKind === 'time' ? 'Time' : 'Day', m.band ? 'Low' : null, 'Value', m.band ? 'High' : null, m.xKind === 'day' ? 'Source' : null]
      .forEach(function (h) { if (h) tr.appendChild(html('th', h)); });
    t.appendChild(tr);
    var rows = [];
    m.series.forEach(function (s) { s.points.forEach(function (p) { rows.push(p); }); });
    rows.sort(function (a, b) { return b.x - a.x; }).forEach(function (p) {
      var r = html('tr');
      r.appendChild(html('td', p.day || p.label));
      if (m.band) r.appendChild(html('td', fmt(p.lo)));
      r.appendChild(html('td', fmt(p.y, m.unit)));
      if (m.band) r.appendChild(html('td', fmt(p.hi)));
      if (m.xKind === 'day') r.appendChild(html('td', p.source));
      t.appendChild(r);
    });
    return t;
  }

  function chart(m) {
    var wrap = html('div', null, 'plot');
    var width = Math.max(280, root.clientWidth - 28), height = 200;
    var labelRoom = m.series.length > 1 && m.series.length <= 4 ? 84 : 8;
    var pad = { l: 44, r: labelRoom, t: 8, b: 22 };
    var all = [];
    m.series.forEach(function (s) { s.points.forEach(function (p) { all.push(p); }); });
    var xs = all.map(function (p) { return p.x; });
    var x0 = m.xKind === 'time' ? 0 : Math.min(m.x0, Math.min.apply(null, xs)), x1 = m.xKind === 'time' ? 1440 : Math.max(m.x1, Math.max.apply(null, xs));
    var lo = Math.min.apply(null, all.map(function (p) { return p.lo != null ? p.lo : p.y; }));
    var hi = Math.max.apply(null, all.map(function (p) { return p.hi != null ? p.hi : p.y; }));
    if (m.bars) lo = 0;
    var ticks = niceTicks(lo, hi, 4), y0 = ticks[0], y1 = ticks[ticks.length - 1];
    var step = m.bars ? (width - pad.l - pad.r) / (x1 - x0 + 1) : 0;
    function X(v) { return m.bars ? pad.l + (v - x0 + 0.5) * step : pad.l + (x1 === x0 ? 0.5 : (v - x0) / (x1 - x0)) * (width - pad.l - pad.r); }
    function Y(v) { return pad.t + (1 - (v - y0) / (y1 - y0 || 1)) * (height - pad.t - pad.b); }
    var svg = el('svg', { viewBox: '0 0 ' + width + ' ' + height, height: height, role: 'img', 'aria-label': m.title + ' chart' });
    ticks.forEach(function (t) {
      el('line', { x1: pad.l, x2: width - pad.r, y1: Y(t), y2: Y(t), stroke: 'var(--grid)', 'stroke-width': 1 }, svg);
      el('text', { x: pad.l - 6, y: Y(t) + 4, 'text-anchor': 'end' }, svg).textContent = fmt(t);
    });
    var xticks = [];
    if (m.xKind === 'time') xticks = [0, 360, 720, 1080, 1440].map(function (v) { return { v: v, t: ('0' + v / 60).slice(-2) + ':00' }; });
    else for (var i = 0; i < 5; i++) { var v = Math.round(x0 + (x1 - x0) * i / 4); xticks.push({ v: v, t: dayLabel(new Date(v * 864e5).toISOString().slice(0, 10)) }); }
    xticks.forEach(function (t, i) { el('text', { x: X(t.v), y: height - 6, 'text-anchor': i === 0 ? 'start' : i === xticks.length - 1 ? 'end' : 'middle' }, svg).textContent = t.t; });

    m.series.forEach(function (s, si) {
      var c = color(s.name, si), pts = s.points;
      if (m.bars) {
        var bw = Math.max(2, Math.min(24, step - 2));
        pts.forEach(function (p) {
          var x = X(p.x) - bw / 2, top = Y(p.y), base = Y(0), r = Math.min(4, bw / 2, base - top);
          el('path', { d: 'M' + x + ',' + base + 'V' + (top + r) + 'Q' + x + ',' + top + ' ' + (x + r) + ',' + top + 'H' + (x + bw - r) + 'Q' + (x + bw) + ',' + top + ' ' + (x + bw) + ',' + (top + r) + 'V' + base + 'Z', fill: c }, svg);
        });
        return;
      }
      if (m.band) {
        var up = pts.map(function (p) { return X(p.x) + ',' + Y(p.hi); }).join(' L');
        var down = pts.slice().reverse().map(function (p) { return X(p.x) + ',' + Y(p.lo); }).join(' L');
        el('path', { d: 'M' + up + ' L' + down + 'Z', fill: c, 'fill-opacity': 0.16 }, svg);
      }
      el('path', { d: 'M' + pts.map(function (p) { return X(p.x) + ',' + Y(p.y); }).join(' L'), fill: 'none', stroke: c, 'stroke-width': 2, 'stroke-linejoin': 'round', 'stroke-linecap': 'round' }, svg);
      if (pts.length <= 20) pts.forEach(function (p) { el('circle', { cx: X(p.x), cy: Y(p.y), r: 4, fill: c, stroke: 'var(--surface)', 'stroke-width': 2 }, svg); });
      if (labelRoom > 8) {
        var end = pts[pts.length - 1];
        el('text', { x: X(end.x) + 8, y: Y(end.y) + 4, style: 'fill: var(--ink)' }, svg).textContent = s.name;
      }
    });

    // Hover: a crosshair on the nearest x, with every series' value there.
    var cross = el('line', { y1: pad.t, y2: height - pad.b, stroke: 'var(--ink-2)', 'stroke-width': 1, 'stroke-dasharray': '3 3', visibility: 'hidden' }, svg);
    var tip = html('div', null, 'tip');
    var hit = el('rect', { x: pad.l, y: 0, width: width - pad.l - pad.r, height: height, fill: 'transparent' }, svg);
    function show(evt) {
      var box = svg.getBoundingClientRect(), px = (evt.clientX - box.left) * width / box.width;
      var near = null;
      all.forEach(function (p) { if (!near || Math.abs(X(p.x) - px) < Math.abs(X(near.x) - px)) near = p; });
      if (!near) return;
      cross.setAttribute('x1', X(near.x)); cross.setAttribute('x2', X(near.x)); cross.setAttribute('visibility', 'visible');
      tip.textContent = '';
      tip.appendChild(html('div', near.day ? dayLabel(near.day) : near.label));
      m.series.forEach(function (s, si) {
        s.points.forEach(function (p) {
          if (p.x !== near.x) return;
          var line = html('div');
          if (m.series.length > 1) { var sw = html('span', '■ '); sw.style.color = color(s.name, si); line.appendChild(sw); }
          line.appendChild(html('b', fmt(p.y, m.unit)));
          var extra = m.band ? '  ' + p.lo + '–' + p.hi : (m.series.length > 1 ? '  ' + s.name : (p.source ? '  ' + p.source : ''));
          if (extra) line.appendChild(document.createTextNode(extra));
          tip.appendChild(line);
        });
      });
      tip.style.display = 'block';
      var left = X(near.x) / width * box.width;
      tip.style.left = Math.min(Math.max(0, left - tip.offsetWidth / 2), box.width - tip.offsetWidth) + 'px';
      tip.style.top = '0px';
    }
    hit.addEventListener('pointermove', show);
    hit.addEventListener('pointerleave', function () { tip.style.display = 'none'; cross.setAttribute('visibility', 'hidden'); });
    wrap.appendChild(svg);
    wrap.appendChild(tip);
    return wrap;
  }
})();
</script>
</body>
</html>
`
