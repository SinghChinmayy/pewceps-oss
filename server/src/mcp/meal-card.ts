/**
 * The meal card that apps supporting MCP Apps draw in the chat for prepare_meal, revise_meal_review, prepare_meal_change and
 * prepare_meal_delete. Same approach as the chart: one page, no framework, nothing fetched; it speaks the MCP Apps postMessage
 * protocol (ui/initialize, then the host pushes ui/notifications/tool-result) and draws the tool's structured content. The person
 * confirms, edits, cancels, deletes or undoes there by having the page call the same tools through the host (tools/call), so the
 * text flow stays whole for apps that ignore the card. Every name and text goes in through textContent. The script avoids
 * backticks, dollar-brace and backslashes so this file can hold it in a template literal unchanged.
 */

export const MEAL_CARD_URI = 'ui://pewceps/meal-card.html'

/** _meta on a tool whose result the card draws. ChatGPT reads the openai keys; the others are the MCP Apps keys. */
export const mealCardMeta = {
  ui: { resourceUri: MEAL_CARD_URI },
  'ui/resourceUri': MEAL_CARD_URI,
  'openai/outputTemplate': MEAL_CARD_URI,
  'openai/widgetAccessible': true,
}

/** Said in every tool the card draws, so an assistant neither repeats the card in text nor saves twice. */
export const CARD_GUIDE =
  'If the app shows this tool\'s result as a card, the person may confirm, edit or cancel right there: then do not repeat the full review in text, ' +
  'and do not call confirm_save (or confirm_delete) a second time after the card saved it. Without a card, show the review as text. '

export const MEAL_CARD_HTML = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Pewceps meal</title>
<style>
:root {
  color-scheme: light;
  --surface: var(--color-background-primary, #ffffff);
  --ink: var(--color-text-primary, #191919);
  --ink-2: var(--color-text-secondary, #666666);
  --grid: var(--color-border-secondary, #e8e8e8);
  --soft: var(--color-background-secondary, #f4f4f4);
  --danger: var(--color-text-danger, #c62828);
  --ring: var(--color-ring-primary, #2a78d6);
}
:root[data-theme="dark"] {
  color-scheme: dark;
  --surface: var(--color-background-primary, #191919);
  --ink: var(--color-text-primary, #efefef);
  --ink-2: var(--color-text-secondary, #9c9c9c);
  --grid: var(--color-border-secondary, #333333);
  --soft: var(--color-background-secondary, #262626);
  --danger: var(--color-text-danger, #ef7373);
  --ring: var(--color-ring-primary, #5b9cf0);
}
* { box-sizing: border-box; }
html, body { margin: 0; background: var(--surface); color: var(--ink); font: 13px/1.4 var(--font-sans, system-ui, -apple-system, sans-serif); }
main { padding: 12px 14px; max-width: 640px; }
h1 { font-size: 15px; font-weight: 600; margin: 0; }
h1:focus { outline: none; }
h2 { font-size: 11px; font-weight: 600; letter-spacing: .04em; text-transform: uppercase; color: var(--ink-2); margin: 12px 0 4px; }
p { margin: 6px 0; }
ul { list-style: none; margin: 0; padding: 0; }
.num { font-variant-numeric: tabular-nums; }
.sub { color: var(--ink-2); }
header { display: flex; align-items: baseline; gap: 4px 8px; flex-wrap: wrap; }
.mark { font-size: 11px; color: var(--ink-2); border: 1px solid var(--grid); border-radius: 999px; padding: 0 6px; white-space: nowrap; }
.hero { margin: 8px 0 2px; display: flex; align-items: baseline; gap: 6px; flex-wrap: wrap; font-variant-numeric: tabular-nums; }
.hero b { font-size: 28px; font-weight: 600; line-height: 1.1; }
.macros { display: grid; grid-template-columns: repeat(auto-fit, minmax(64px, 1fr)); gap: 4px 12px; margin: 4px 0 2px; font-variant-numeric: tabular-nums; }
.macros span { display: block; color: var(--ink-2); font-size: 11px; }
.macros b { font-weight: 600; }
.foods { margin-top: 10px; border-top: 1px solid var(--grid); }
.food { border-bottom: 1px solid var(--grid); }
.row { all: unset; box-sizing: border-box; display: block; width: 100%; min-height: 44px; padding: 8px 22px 8px 0; position: relative; cursor: pointer; }
.row::after { content: ""; position: absolute; right: 4px; top: 18px; width: 6px; height: 6px; border-right: 2px solid var(--ink-2); border-bottom: 2px solid var(--ink-2); transform: rotate(45deg); }
.row[aria-expanded="true"]::after { transform: rotate(-135deg); top: 21px; }
.r1 { display: flex; justify-content: space-between; gap: 8px; align-items: baseline; }
.name { font-weight: 600; overflow-wrap: anywhere; }
.kcal { white-space: nowrap; font-variant-numeric: tabular-nums; font-weight: 600; }
.r2 { color: var(--ink-2); font-variant-numeric: tabular-nums; }
.r3 { display: flex; flex-wrap: wrap; gap: 2px 6px; align-items: center; color: var(--ink-2); font-variant-numeric: tabular-nums; }
.tag { font-size: 11px; color: var(--ink-2); background: var(--soft); border-radius: 4px; padding: 0 5px; }
.foods li > .r2 { padding: 6px 0; color: var(--ink); }
.detail { padding: 0 0 10px; }
.detail dl { display: grid; grid-template-columns: 1fr auto; gap: 1px 12px; margin: 0; font-variant-numeric: tabular-nums; }
.detail dt { color: var(--ink-2); }
.detail dd { margin: 0; text-align: right; }
.detail h3 { font-size: 11px; font-weight: 600; color: var(--ink-2); margin: 8px 0 2px; }
.notice { margin: 12px 0 4px; padding: 8px 0 0; border-top: 1px solid var(--grid); }
.notice b { font-weight: 600; }
.notice li { margin: 2px 0; color: var(--ink-2); }
.err { color: var(--danger); margin: 8px 0 0; overflow-wrap: anywhere; }
.actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 12px; }
.btn { font: inherit; font-weight: 500; min-height: 36px; min-width: 36px; padding: 6px 14px; border-radius: 8px; border: 1px solid var(--grid); background: none; color: var(--ink); cursor: pointer; flex: 1 1 auto; }
.btn.primary { background: var(--ink); color: var(--surface); border-color: var(--ink); }
.btn.danger { background: var(--danger); color: #fff; border-color: var(--danger); }
.btn.small { flex: none; padding: 2px 10px; color: var(--ink-2); }
.btn:disabled { opacity: .5; cursor: default; }
.btn:focus-visible, .row:focus-visible, input:focus-visible, select:focus-visible { outline: 2px solid var(--ring); outline-offset: 2px; }
.fields { display: flex; flex-wrap: wrap; gap: 8px; margin: 6px 0 10px; }
.field { display: flex; flex-direction: column; gap: 2px; min-width: 0; flex: 1 1 96px; }
.field label { font-size: 11px; color: var(--ink-2); }
.field .unit { color: var(--ink-2); font-size: 12px; }
input, select { font: inherit; color: var(--ink); background: var(--soft); border: 1px solid var(--grid); border-radius: 8px; min-height: 36px; padding: 4px 8px; width: 100%; min-width: 0; font-variant-numeric: tabular-nums; }
.gone .name { text-decoration: line-through; color: var(--ink-2); }
.gone .fields { display: none; }
.edit-head { display: flex; flex-wrap: wrap; gap: 8px; margin: 10px 0 0; }
.change { display: grid; grid-template-columns: 1fr auto auto; gap: 2px 12px; margin: 6px 0; font-variant-numeric: tabular-nums; }
.change .lbl { color: var(--ink-2); }
.change .d { color: var(--ink-2); text-align: right; min-width: 40px; }
.empty { color: var(--ink-2); padding: 24px 0; }
</style>
</head>
<body>
<main id="root"><p class="empty">Waiting for data…</p></main>
<script>
(function () {
  var root = document.getElementById('root');
  var nextId = 0, pending = {};
  var host = { tools: false, context: false };
  var S = fresh(null);

  // Nutrient label, unit and group, for the detail of a food. kcal, protein, carbs and fat are in the row itself.
  var NUT = {
    fiber_g: ['Fibre', 'g', 0], sugar_g: ['Sugars', 'g', 0], added_sugar_g: ['Added sugars', 'g', 0], saturated_fat_g: ['Saturated fat', 'g', 0],
    trans_fat_g: ['Trans fat', 'g', 0], monounsaturated_fat_g: ['Monounsaturated fat', 'g', 0], polyunsaturated_fat_g: ['Polyunsaturated fat', 'g', 0],
    omega3_g: ['Omega-3', 'g', 0], cholesterol_mg: ['Cholesterol', 'mg', 0], alcohol_g: ['Alcohol', 'g', 0],
    sodium_mg: ['Sodium', 'mg', 1], potassium_mg: ['Potassium', 'mg', 1], calcium_mg: ['Calcium', 'mg', 1], iron_mg: ['Iron', 'mg', 1],
    magnesium_mg: ['Magnesium', 'mg', 1], phosphorus_mg: ['Phosphorus', 'mg', 1], zinc_mg: ['Zinc', 'mg', 1], copper_mg: ['Copper', 'mg', 1],
    manganese_mg: ['Manganese', 'mg', 1], selenium_ug: ['Selenium', 'µg', 1], iodine_ug: ['Iodine', 'µg', 1], chromium_ug: ['Chromium', 'µg', 1],
    molybdenum_ug: ['Molybdenum', 'µg', 1], chloride_mg: ['Chloride', 'mg', 1],
    vitamin_a_ug: ['Vitamin A', 'µg', 2], vitamin_c_mg: ['Vitamin C', 'mg', 2], vitamin_d_ug: ['Vitamin D', 'µg', 2], vitamin_e_mg: ['Vitamin E', 'mg', 2],
    vitamin_k_ug: ['Vitamin K', 'µg', 2], thiamin_mg: ['Thiamin (B1)', 'mg', 2], riboflavin_mg: ['Riboflavin (B2)', 'mg', 2], niacin_mg: ['Niacin (B3)', 'mg', 2],
    pantothenic_acid_mg: ['Pantothenic acid (B5)', 'mg', 2], vitamin_b6_mg: ['Vitamin B6', 'mg', 2], biotin_ug: ['Biotin (B7)', 'µg', 2],
    folate_ug: ['Folate (B9)', 'µg', 2], vitamin_b12_ug: ['Vitamin B12', 'µg', 2], choline_mg: ['Choline', 'mg', 2], caffeine_mg: ['Caffeine', 'mg', 3]
  };
  var GROUPS = ['Macros detail', 'Minerals', 'Vitamins', 'Other'];
  var MACRO4 = [['protein_g', 'Protein'], ['carbs_g', 'Carbs'], ['fat_g', 'Fat'], ['fiber_g', 'Fibre']];
  var DAYS = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
  var FULLDAYS = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];
  var MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
  var FULLMONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];
  var TYPES = ['breakfast', 'lunch', 'snack', 'dinner'];
  var NO_HOST = 'Reply "yes" in the chat to save, or say what to change.';
  var NO_HOST_DELETE = 'Reply "delete" in the chat to delete this meal, or "cancel".';

  function fresh(data) {
    return { data: data, kind: kindOf(data), view: 'main', busy: false, error: '', open: {}, edit: null, dupe: '', result: null, undo: null, errorText: '' };
  }
  function kindOf(d) {
    if (!d) return null;
    if (d.status === 'ask') return 'ask';
    var r = d.review;
    if (!r) return null;
    if (r.before && r.after) return 'change';
    if (r.items) return 'meal';
    if (r.foods) return 'delete';
    return null;
  }

  // --- protocol -------------------------------------------------------------------------------------------------
  function send(msg) { msg.jsonrpc = '2.0'; window.parent.postMessage(msg, '*'); }
  function request(method, params) {
    return new Promise(function (resolve, reject) {
      var id = ++nextId;
      var timer = setTimeout(function () { delete pending[id]; reject(new Error('Did not hear back in 30 seconds. You can try again.')); }, 30000);
      pending[id] = { resolve: resolve, reject: reject, timer: timer };
      send({ id: id, method: method, params: params });
    });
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
    if (m.id != null && !m.method) {
      var p = pending[m.id];
      if (!p) return;
      clearTimeout(p.timer);
      delete pending[m.id];
      if (m.error) p.reject(new Error((m.error && m.error.message) || 'The assistant refused that.'));
      else p.resolve(m.result || {});
      return;
    }
    if (m.method === 'ui/notifications/tool-result' && m.params) {
      var d = m.params.structuredContent || null;
      // The host may send the same result again when it redraws: a card that has moved on stays where it is.
      if (d && S.data && d.draft_id && d.draft_id === S.data.draft_id) return;
      S = fresh(d);
      if (!d) S.errorText = textOf(m.params) || (m.params.isError ? 'That did not work.' : '');
      else if (m.params.isError) S.errorText = textOf(m.params);
      render();
    } else if (m.method === 'ui/notifications/host-context-changed') { applyHost(m.params); render(); }
    else if (m.id != null && m.method) send({ id: m.id, result: {} });
  });
  function textOf(r) { return ((r && r.content) || []).map(function (c) { return c.text || ''; }).join(' ').trim(); }

  request('ui/initialize', { appInfo: { name: 'pewceps-meal-card', version: '1' }, appCapabilities: {}, protocolVersion: '2026-01-26' })
    .then(function (r) {
      var c = r.hostCapabilities || {};
      host.tools = !!c.serverTools;
      host.context = !!c.updateModelContext;
      applyHost(r.hostContext);
      send({ method: 'ui/notifications/initialized', params: {} });
      render();
    }, function () { render(); });

  function callTool(name, args) {
    return request('tools/call', { name: name, arguments: args }).then(function (r) {
      var text = textOf(r);
      if (r.isError) throw new Error(text || 'That did not work.');
      var sc = r.structuredContent;
      if (!sc && text) { try { sc = JSON.parse(text); } catch (err) { sc = null; } }
      return sc || {};
    });
  }
  /** One call at a time: buttons are locked while it runs, and a second click does nothing. */
  function act(name, args, done, failed) {
    if (S.busy) return;
    S.busy = true;
    S.error = '';
    render();
    callTool(name, args).then(function (r) { S.busy = false; done(r); render(S.focus || 'title'); }, function (err) {
      S.busy = false;
      S.error = err.message;
      if (failed) failed(err);
      render();
    });
  }
  function tell(text) {
    if (host.context) request('ui/update-model-context', { content: [{ type: 'text', text: 'Pewceps meal card: ' + text }] }).catch(function () {});
  }

  var lastHeight = 0;
  function reportSize() {
    // The body, not the document: a document is never shorter than its frame, so the card could only grow.
    var h = Math.ceil(document.body.getBoundingClientRect().height);
    if (h !== lastHeight) { lastHeight = h; send({ method: 'ui/notifications/size-changed', params: { height: h } }); }
  }
  if (window.ResizeObserver) new ResizeObserver(reportSize).observe(document.body);

  // --- small helpers --------------------------------------------------------------------------------------------
  function h(tag, cls, text) { var n = document.createElement(tag); if (cls) n.className = cls; if (text != null) n.textContent = text; return n; }
  function add(parent) { for (var i = 1; i < arguments.length; i++) if (arguments[i]) parent.appendChild(arguments[i]); return parent; }
  function num(v) { return v == null ? '–' : String(Math.round(v * 100) / 100); }
  function cap(t) { return t ? t.charAt(0).toUpperCase() + t.slice(1) : ''; }
  function parts(day) { return { y: +day.slice(0, 4), m: +day.slice(5, 7) - 1, d: +day.slice(8, 10) }; }
  function dayShort(day) { var p = parts(day), w = new Date(Date.UTC(p.y, p.m, p.d)).getUTCDay(); return DAYS[w] + ' ' + p.d + ' ' + MONTHS[p.m]; }
  function dayFull(day) { var p = parts(day), w = new Date(Date.UTC(p.y, p.m, p.d)).getUTCDay(); return FULLDAYS[w] + ' ' + p.d + ' ' + FULLMONTHS[p.m] + ' ' + p.y; }
  function atLeast(total, key) { return total && total.incomplete && total.incomplete.indexOf(key) >= 0 ? 'at least ' : ''; }
  function unitOf(key) { return key === 'energy_kcal' ? 'kcal' : 'g'; }
  function button(label, cls, key, onclick, off) {
    var b = h('button', 'btn' + (cls ? ' ' + cls : ''), label);
    b.type = 'button';
    b.setAttribute('data-key', key);
    b.disabled = !!S.busy || !!off;
    b.addEventListener('click', onclick);
    return b;
  }

  // --- pieces ---------------------------------------------------------------------------------------------------
  function totalsBlock(total) {
    var box = h('div');
    var kcal = total.nutrients.energy_kcal;
    var hero = h('div', 'hero');
    if (atLeast(total, 'energy_kcal')) add(hero, h('span', 'sub', 'at least'));
    add(hero, h('b', null, kcal == null ? '–' : num(kcal)), h('span', 'sub', 'kcal'));
    add(box, hero);
    var macros = h('div', 'macros');
    MACRO4.forEach(function (m) {
      var cell = h('div');
      add(cell, h('span', null, m[1]));
      var v = total.nutrients[m[0]];
      add(cell, h('b', null, (v == null ? '–' : atLeast(total, m[0]) + num(v) + ' g')));
      add(macros, cell);
    });
    add(box, macros);
    if (total.has_estimates) add(box, h('p', 'sub', 'Includes estimates.'));
    return box;
  }
  function dayLine(day) {
    var box = h('div');
    if (!day.meals) return add(box, h('h2', null, dayShort(day.day)), h('p', 'sub', 'No meals logged.'));
    add(box, h('h2', null, 'Day so far, ' + dayShort(day.day) + ' · ' + day.meals + (day.meals === 1 ? ' meal' : ' meals')));
    var n = day.nutrients || {};
    var line = [];
    line.push((n.energy_kcal == null ? '–' : atLeast(day, 'energy_kcal') + num(n.energy_kcal)) + ' kcal');
    MACRO4.slice(0, 3).forEach(function (m) { line.push(m[1].charAt(0) + ' ' + (n[m[0]] == null ? '–' : atLeast(day, m[0]) + num(n[m[0]])) + ' g'); });
    add(box, h('p', 'num', line.join(' · ')));
    if (day.has_estimates) add(box, h('p', 'sub', 'Includes estimates' + (day.estimated_items && day.estimated_items.length ? ': ' + day.estimated_items.join(', ') : '') + '.'));
    return box;
  }
  function header(title, sub, titleGuessed, subGuessed) {
    var head = h('header');
    var t = h('h1', null, title);
    t.tabIndex = -1;
    t.setAttribute('data-key', 'title');
    add(head, t, titleGuessed ? h('span', 'mark', 'guessed') : null);
    if (sub) add(head, h('span', 'sub num', sub), subGuessed ? h('span', 'mark', 'guessed') : null);
    return head;
  }
  function errorLine() { return S.error ? add(h('p', 'err'), document.createTextNode(S.error)) : null; }
  function alertLine() { var p = errorLine(); if (p) p.setAttribute('role', 'alert'); return p; }
  function status(text) { var p = h('p', 'sub', text); p.setAttribute('role', 'status'); return p; }

  function foodRow(it, i) {
    var li = h('li', 'food');
    var id = 'd' + i;
    var open = !!S.open[i];
    var row = h('button', 'row');
    row.type = 'button';
    row.setAttribute('data-key', 'row' + i);
    row.setAttribute('aria-expanded', open ? 'true' : 'false');
    row.setAttribute('aria-controls', id);
    var n = it.nutrients || {};
    add(row, add(h('span', 'r1'), h('span', 'name', it.name), h('span', 'kcal', (n.energy_kcal == null ? '–' : num(n.energy_kcal)) + ' kcal')));
    add(row, h('span', 'r2', it.portion));
    var macro = 'P ' + num(n.protein_g) + ' · C ' + num(n.carbs_g) + ' · F ' + num(n.fat_g) + ' g';
    var r3 = add(h('span', 'r3'), h('span', null, macro), h('span', 'tag', it.source));
    if (it.portion_estimated) add(r3, h('span', 'tag', 'estimated amount'));
    add(row, r3);
    var detail = h('div', 'detail');
    detail.id = id;
    detail.hidden = !open;
    add(detail, h('p', 'sub', 'Source record: ' + it.source_name));
    var byGroup = [[], [], [], []], missing = 0;
    Object.keys(NUT).forEach(function (k) { if (n[k] != null) byGroup[NUT[k][2]].push(k); else missing++; });
    byGroup.forEach(function (keys, g) {
      if (!keys.length) return;
      add(detail, h('h3', null, GROUPS[g]));
      var dl = h('dl');
      keys.forEach(function (k) { add(dl, h('dt', null, NUT[k][0]), h('dd', null, num(n[k]) + ' ' + NUT[k][1])); });
      add(detail, dl);
    });
    if (missing) add(detail, h('p', 'sub', 'Not listed: unknown'));
    row.addEventListener('click', function () {
      S.open[i] = !S.open[i];
      row.setAttribute('aria-expanded', S.open[i] ? 'true' : 'false');
      detail.hidden = !S.open[i];
      reportSize();
    });
    return add(li, row, detail);
  }

  // --- screens --------------------------------------------------------------------------------------------------
  function renderMeal(box) {
    var r = S.data.review;
    if (S.view === 'saved') return renderSaved(box, 'Saved', cap(r.type) + ' at ' + r.time + ' · ' + dayShort(r.day), S.result);
    if (S.view === 'used') return renderEnded(box, 'Nothing saved', 'Keeping the meal you already logged.');
    if (S.view === 'cancelled') return renderEnded(box, 'Cancelled', 'Nothing was saved.');
    if (S.edit) return renderEdit(box);
    add(box, header(cap(r.type), dayShort(r.day) + ', ' + r.time, r.type_inferred, r.time_inferred));
    add(box, totalsBlock(r.total));
    if (r.note) add(box, h('p', 'sub', 'Note: ' + r.note));
    var ul = h('ul', 'foods');
    r.items.forEach(function (it, i) { add(ul, foodRow(it, i)); });
    add(box, ul);
    var dupes = r.possible_duplicates || [];
    if (dupes.length || S.dupe) {
      var note = h('div', 'notice');
      add(note, h('b', null, S.dupe ? 'This looks like a meal that is already logged.' : 'A similar meal is already logged.'));
      if (S.dupe) add(note, h('p', 'sub', S.dupe));
      var dl = h('ul');
      dupes.forEach(function (d) { add(dl, h('li', null, cap(d.type) + ' at ' + d.time + (d.logged_by ? ' (' + d.logged_by + ')' : '') + ': ' + d.foods.join(', '))); });
      add(note, dl);
      add(box, note);
    }
    if (!host.tools) return add(box, status(NO_HOST));
    add(box, alertLine());
    var actions = h('div', 'actions');
    if (dupes.length || S.dupe) {
      add(actions,
        button('Use existing', 'primary', 'use', function () { S.view = 'used'; tell('the person kept the meal already logged; nothing was saved.'); render(); }),
        button('Log separately', '', 'sep', function () { save({ draft_id: S.data.draft_id, log_separately: true }); }),
        button('Cancel', '', 'cancel', cancelCard));
      if (!S.dupe) add(actions, button('Edit', '', 'edit', startEdit));
    } else {
      add(actions, button('Confirm and save', 'primary', 'save', function () { save({ draft_id: S.data.draft_id }); }), button('Edit', '', 'edit', startEdit));
    }
    add(box, actions);
  }
  function cancelCard() { S.view = 'cancelled'; tell('the person cancelled this; nothing was saved.'); render(); }
  function save(args) {
    var r = S.data.review;
    act('confirm_save', args, function (res) {
      S.view = 'saved';
      S.result = res;
      S.dupe = '';
      tell('the person saved the ' + (S.kind === 'change' ? 'change to the ' : '') + 'meal (' + r.type + ' on ' + (r.day) + '). It is saved; do not save it again.');
    }, function (err) {
      if (S.kind === 'meal' && err.message.indexOf('log_separately') >= 0) { S.dupe = err.message; S.error = ''; }
    });
  }

  function renderSaved(box, title, line, res) {
    add(box, header(title, null));
    add(box, h('p', 'num', line));
    var day = res && res.day;
    if (day) add(box, dayLine(day));
    if (res && res.previous_day) add(box, dayLine(res.previous_day));
    box.querySelector('h1').setAttribute('role', 'status');
  }
  function renderEnded(box, title, line) { add(box, header(title, null)); add(box, h('p', 'sub', line)); }

  function startEdit() {
    var r = S.data.review;
    S.edit = {
      type: r.type, date: r.day, time: r.time, ask: '',
      rows: r.items.map(function (it) {
        var wkey = it.unit === 'g' || it.unit === 'ml' ? null : it.grams ? 'grams' : it.ml ? 'ml' : null;
        return { q: String(it.quantity), g: wkey ? String(it[wkey]) : '', wkey: wkey, last: '', removed: false };
      }),
    };
    S.error = '';
    render('q0');
  }
  function liveCount() { return S.edit.rows.filter(function (x) { return !x.removed; }).length; }
  function renderEdit(box) {
    var r = S.data.review, e = S.edit;
    add(box, header('Edit ' + r.type, null));
    var meta = h('div', 'edit-head');
    var sel = h('select');
    sel.id = 'e-type';
    TYPES.forEach(function (t) { var o = h('option', null, cap(t)); o.value = t; sel.appendChild(o); });
    sel.value = e.type;
    sel.addEventListener('change', function () { e.type = sel.value; });
    function field(label, id, control) { var f = h('div', 'field'); var l = h('label', null, label); l.setAttribute('for', id); control.id = id; return add(f, l, control); }
    var date = h('input'); date.type = 'date'; date.value = e.date; date.addEventListener('input', function () { e.date = date.value; });
    var time = h('input'); time.type = 'time'; time.value = e.time; time.addEventListener('input', function () { e.time = time.value; });
    add(meta, field('Meal', 'e-type', sel), field('Date', 'e-date', date), field('Time', 'e-time', time));
    add(box, meta);
    var ul = h('ul', 'foods');
    r.items.forEach(function (it, i) {
      var row = e.rows[i];
      var li = h('li', 'food' + (row.removed ? ' gone' : ''));
      var top = h('div', 'r1');
      top.style.padding = '8px 0 0';
      var rm = button(row.removed ? 'Keep' : 'Remove', 'small', 'rm' + i, function () { row.removed = !row.removed; render('rm' + i); }, !row.removed && liveCount() === 1);
      rm.setAttribute('aria-label', (row.removed ? 'Keep ' : 'Remove ') + it.name);
      add(top, h('span', 'name', it.name), rm);
      add(li, top);
      var fields = h('div', 'fields');
      var q = h('input'); q.type = 'number'; q.min = '0'; q.step = 'any'; q.inputMode = 'decimal'; q.value = row.q; q.disabled = S.busy;
      q.setAttribute('data-key', 'q' + i);
      q.addEventListener('input', function () { row.q = q.value; row.last = 'quantity'; });
      add(fields, field('Quantity (' + it.unit + ')', 'q' + i, q));
      if (row.wkey) {
        var g = h('input'); g.type = 'number'; g.min = '0'; g.step = 'any'; g.inputMode = 'decimal'; g.value = row.g; g.disabled = S.busy;
        g.setAttribute('data-key', 'g' + i);
        g.addEventListener('input', function () { row.g = g.value; row.last = 'grams'; });
        add(fields, field(row.wkey === 'ml' ? 'Millilitres' : 'Grams', 'g' + i, g));
      }
      add(li, fields);
      add(ul, li);
    });
    add(box, ul);
    if (e.ask) {
      var ask = h('p', 'err', e.ask + ' Answer in the chat.');
      ask.setAttribute('role', 'alert');
      add(box, ask);
    }
    add(box, alertLine());
    add(box, add(h('div', 'actions'), button('Update', 'primary', 'update', update), button('Cancel edit', '', 'cancel-edit', function () { S.edit = null; S.error = ''; render('edit'); })));
  }
  function update() {
    var r = S.data.review, e = S.edit, args = { draft_id: S.data.draft_id }, change = [], remove = [], bad = '';
    e.rows.forEach(function (row, i) {
      var it = r.items[i], pos = it.position != null ? it.position : i;
      if (row.removed) { remove.push(pos); return; }
      var q = parseFloat(row.q);
      if (!(q > 0)) { bad = 'Enter an amount above 0 for ' + it.name + '.'; return; }
      var qChanged = Math.abs(q - it.quantity) > 1e-9;
      var gChanged = false, g = null;
      if (row.wkey) {
        g = parseFloat(row.g);
        if (!(g > 0)) { bad = 'Enter a weight above 0 for ' + it.name + '.'; return; }
        gChanged = Math.abs(g - it[row.wkey]) > 1e-9;
      }
      // The weight edited last wins: the unit and quantity stay as they are and the weight is sent. A new quantity rescales.
      if (gChanged && (!qChanged || row.last === 'grams')) {
        var c = { position: pos, quantity: it.quantity, unit: it.unit };
        c[row.wkey] = g;
        change.push(c);
      } else if (qChanged) change.push({ position: pos, quantity: q, unit: it.unit });
    });
    if (bad) { S.error = bad; render(); return; }
    if (remove.length) args.remove = remove;
    if (change.length) args.change = change;
    if (e.type !== r.type) args.type = e.type;
    if (e.date && e.date !== r.day) args.date = e.date;
    if (e.time && e.time !== r.time) args.time = e.time;
    if (Object.keys(args).length === 1) { S.error = 'Nothing changed yet.'; render(); return; }
    act('revise_meal_review', args, function (res) {
      if (res.status === 'review' && res.review) {
        var d = res.draft_id;
        S = fresh(res);
        if (!d) S.errorText = 'No review came back.';
        S.focus = 'title';
      } else if (res.status === 'ask') {
        S.edit.ask = (res.questions || []).join(' ');
      }
    });
  }

  function renderChange(box) {
    var r = S.data.review;
    if (S.view === 'saved') return renderSaved(box, 'Saved', 'Changed ' + r.after.type + ' at ' + r.after.time + ' · ' + dayShort(r.after.day), S.result);
    if (S.view === 'cancelled') return renderEnded(box, 'Cancelled', 'Nothing was changed.');
    add(box, header('Change to ' + r.before.type, dayShort(r.before.day) + ', ' + r.before.time));
    add(box, h('h2', null, 'Changes'));
    var ul = h('ul');
    r.changes.forEach(function (c) { add(ul, h('li', null, c)); });
    add(box, ul);
    add(box, h('h2', null, 'Before → after'));
    var grid = h('div', 'change');
    [['energy_kcal', 'Calories'], ['protein_g', 'Protein'], ['carbs_g', 'Carbs'], ['fat_g', 'Fat'], ['fiber_g', 'Fibre']].forEach(function (m) {
      var b = r.before.total.nutrients[m[0]], a = r.after.total.nutrients[m[0]];
      if (b == null && a == null) return;
      var dv = r.total_change && r.total_change[m[0]];
      add(grid, h('span', 'lbl', m[1]), h('span', null, num(b) + ' → ' + num(a) + ' ' + unitOf(m[0])), h('span', 'd', dv == null ? '' : (dv > 0 ? '+' : '') + num(dv)));
    });
    add(box, grid);
    if (r.after.total.has_estimates) add(box, h('p', 'sub', 'Includes estimates.'));
    if (!host.tools) return add(box, status(NO_HOST));
    add(box, alertLine());
    add(box, add(h('div', 'actions'),
      button('Confirm and save', 'primary', 'save', function () { save({ draft_id: S.data.draft_id }); }),
      button('Cancel', '', 'cancel', cancelCard)));
  }

  function renderDelete(box) {
    var r = S.data.review;
    if (S.view === 'deleted') {
      add(box, header('Deleted', null));
      add(box, h('p', 'num', cap(S.result.deleted.type) + ' at ' + S.result.deleted.time + ' · ' + dayShort(S.result.deleted.day)));
      add(box, h('p', 'sub', 'You can undo this for one hour.'));
      if (S.result.day) add(box, dayLine(S.result.day));
      add(box, alertLine());
      if (host.tools) add(box, add(h('div', 'actions'), button('Undo', '', 'undo', function () {
        act('undo_meal_delete', { meal_id: S.result.undo.meal_id }, function (res) {
          S.view = 'restored';
          S.result = res;
          tell('the person undid the deletion; the meal is back.');
        });
      })));
      box.querySelector('h1').setAttribute('role', 'status');
      return;
    }
    if (S.view === 'restored') return renderSaved(box, 'Restored', cap(S.result.meal.type) + ' at ' + S.result.meal.time + ' · ' + dayShort(S.result.meal.day), S.result);
    if (S.view === 'cancelled') return renderEnded(box, 'Cancelled', 'Nothing was deleted.');
    add(box, header('Delete this meal?', null));
    add(box, h('p', null, dayFull(r.day)));
    add(box, h('p', 'num', cap(r.type) + ' at ' + r.time));
    var ul = h('ul', 'foods');
    r.foods.forEach(function (f) { add(ul, add(h('li', 'food'), h('div', 'r2', f))); });
    add(box, ul);
    if (r.total && r.total.nutrients && r.total.nutrients.energy_kcal != null) add(box, h('p', 'num sub', atLeast(r.total, 'energy_kcal') + num(r.total.nutrients.energy_kcal) + ' kcal'));
    if (!host.tools) return add(box, status(NO_HOST_DELETE));
    add(box, alertLine());
    add(box, add(h('div', 'actions'),
      button('Cancel', '', 'cancel', cancelCard),
      button('Delete', 'danger', 'delete', function () {
        act('confirm_delete', { draft_id: S.data.draft_id }, function (res) {
          S.view = 'deleted';
          S.result = res;
          tell('the person deleted the meal (id ' + res.undo.meal_id + '). They can undo it for one hour.');
        });
      })));
  }

  function renderAsk(box) {
    var d = S.data;
    add(box, header('A question first', null));
    var ul = h('ul');
    (d.questions || []).forEach(function (q) { add(ul, h('li', null, q)); });
    add(box, ul);
    if (d.choices && d.choices.length) add(box, h('p', 'sub', 'For example: ' + d.choices.join('; ')));
    (d.meals || []).forEach(function (m) { add(box, h('p', 'sub', cap(m.type) + ' at ' + m.time + ' on ' + m.day + ': ' + m.foods.join(', '))); });
    add(box, h('p', null, 'Answer in the chat.'));
  }

  function render(focusKey) {
    var active = document.activeElement;
    var keep = focusKey || S.focus || (active && active.getAttribute && active.getAttribute('data-key')) || '';
    S.focus = '';
    root.textContent = '';
    root.setAttribute('aria-busy', S.busy ? 'true' : 'false');
    if (S.errorText) { var p = h('p', 'err', S.errorText); p.setAttribute('role', 'alert'); add(root, p); return reportSize(); }
    if (!S.kind) { add(root, h('p', 'empty', S.data ? 'Nothing to show.' : 'Waiting for data…')); return reportSize(); }
    if (S.kind === 'meal') renderMeal(root);
    else if (S.kind === 'change') renderChange(root);
    else if (S.kind === 'delete') renderDelete(root);
    else renderAsk(root);
    if (keep) {
      var all = root.querySelectorAll('[data-key]');
      for (var i = 0; i < all.length; i++) if (all[i].getAttribute('data-key') === keep && !all[i].disabled) { all[i].focus(); break; }
    }
    reportSize();
  }
})();
</script>
</body>
</html>
`
