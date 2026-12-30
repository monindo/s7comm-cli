// The values of a CPU, by address and by name in one list: a read, live values with their trends, and a write.

import { begin, age, button, c, caution, change, detailHead, device, did, empty, facts, field, first, hint, icon, items, locked, more, plain, press,
  problem, progress, select, split, state, term, termed, tick } from './kit.js';
import { cancel, run, saveText, send, stream } from './api.js';
import { Trust, classic, named as plus, opened } from './link.js';
import { icons } from './icons.js';
import { pick, say, store } from './store.js';

const { h, reactive, ref, computed, markRaw, onUnmounted, watch } = Vue;

// The most values of one request, the values that a trend keeps, and the watches that leave room for the other work.
const MAX_VALUES = 100;
const MOST = 3600;
const MAX_LIVE = 5;
const ROW = 30;
// After this time, a value that nobody follows is old.
const OLD = 30000;

export const label = (e) => e.name || e.address || e.variable;
export const where = (e) => e.address || e.variable;
export const byName = (e) => Boolean(e.variable);

/** A value of the list. Its points are the readings, for the trend. */
export const entry = (more_) => ({ name: null, type: '', text: null, boolean: null, array: false, error: null, hints: [], at: null, changes: 0,
  count: 0, points: markRaw([]), written: null, ...more_ });

function set(e, v, at) {
  const text = v.error ? null : plain(v.value);
  if (e.at && e.text !== text) {
    e.changes += 1;
  }
  e.text = text;
  e.boolean = typeof v.value === 'boolean' ? v.value : null;
  e.array = Array.isArray(v.value);
  e.error = v.error || null;
  e.hints = v.hints || [];
  e.type = v.type || e.type;
  e.at = at || Date.now();
  e.points.push([e.at, v.error ? null : v.value]);
  if (e.points.length > MOST) {
    e.points.shift();
  }
  e.count += 1;
}

const request = (cpu, named, keys) => (named ? ['plus-read', { ...plus(cpu), names: keys }] : ['read', { ...classic(cpu), addresses: keys }]);
const parts = (all) => Array.from({ length: Math.ceil(all.length / MAX_VALUES) }, (_, n) => all.slice(n * MAX_VALUES, (n + 1) * MAX_VALUES));

/** Reads the whole list one time, over both ways. */
export async function readValues(cpu) {
  let failed = null;
  for (const named of [false, true]) {
    for (const part of parts(cpu.entries.filter((e) => byName(e) === named))) {
      const r = await run(...request(cpu, named, part.map(label)));
      if (!r.result) {
        failed = { error: r.error || 'no result', code: r.code, hints: r.hints };
        break;
      }
      part.forEach((e, n) => { set(e, r.result.values[n]); });
    }
  }
  cpu.valueProblem = failed;
  cpu.readAt = Date.now();
}

/**
 * Adds a value after one read, so that a wrong one stays out. A text is an address first: the program tells at once when it is
 * none, and the page then takes it as a name.
 */
export async function add(cpu, text, way) {
  if (cpu.entries.some((e) => label(e) === text || where(e) === text)) {
    return null;
  }
  let failure = null;
  for (const named of way === 'name' ? [true] : opened(cpu) ? [false, true] : [false]) {
    const r = await run(...request(cpu, named, [text]));
    const v = r.result && r.result.values && r.result.values[0];
    if (v && !v.error) {
      const e = entry(named ? { name: v.name === v.variable ? null : v.name, variable: v.variable } : { name: v.name || null, address: v.address });
      set(e, v);
      cpu.entries.push(e);
      restart(cpu);
      return null;
    }
    failure = { error: v ? text + ': ' + v.error : r.error || 'no result', code: v ? 4 : r.code, hints: (v && v.hints) || r.hints || [] };
    if (r.code !== 2) {
      break; // The text is an address, and the CPU refuses it.
    }
  }
  return failure;
}

export function remove(cpu, e) {
  cpu.entries.splice(cpu.entries.indexOf(e), 1);
  restart(cpu);
}

// Live values: one operation for each way and each hundred values, until the person switches it off.

let lives = 0;
const watches = () => Object.values(store.jobs).filter((j) => j.operation.endsWith('watch') && (j.state === 'running' || j.state === 'waiting')).length;

export async function live(cpu) {
  still(cpu);
  const groups = [false, true].flatMap((named) => parts(cpu.entries.filter((e) => byName(e) === named)).map((p) => [named, p]));
  if (!groups.length) {
    return;
  }
  if (watches() + groups.length > MAX_LIVE) {
    say('Live runs for other CPUs already. Switch one off first.', true);
    return;
  }
  const id = ++lives;
  cpu.live = { id: id, jobs: [] };
  const on = () => cpu.live && cpu.live.id === id;
  const l = store.live;
  const pace = { interval: l.interval, duration: l.duration, count: l.count === '' ? null : Number(l.count) };
  for (const [named, part] of groups) {
    const byKey = new Map(part.flatMap((e) => [[label(e), e], [where(e), e]]));
    const args = named ? { ...plus(cpu), names: part.map(label), ...pace } : { ...classic(cpu), addresses: part.map(label), ...pace, subscribe: l.subscribe };
    const job = await stream(named ? 'plus-watch' : 'watch', args, (line) => {
      const e = byKey.get(line.name) || byKey.get(line.address) || byKey.get(line.variable);
      if (e) {
        set(e, line, Date.parse(line.time) || Date.now());
      }
    });
    if (!on()) {
      cancel({ job: job.id });
      return;
    }
    cpu.live.jobs.push(job.id);
    job.done.then((r) => {
      if (!on()) {
        return;
      }
      cpu.live.jobs = cpu.live.jobs.filter((x) => x !== job.id);
      if (r.code !== 0 && !r.cancelled) {
        cpu.valueProblem = { error: 'Live stopped: ' + (r.error || 'no result'), code: r.code, hints: r.hints };
        still(cpu);
      } else if (!cpu.live.jobs.length) {
        cpu.live = null;
        say('Live of ' + cpu.name + ' ended: ' + (l.count === '' ? 'the longest time is over.' : 'it saw the changes that you asked for.'));
      }
    });
  }
}

export function still(cpu) {
  if (cpu.live) {
    const jobs = cpu.live.jobs;
    cpu.live = null;
    jobs.forEach((id) => cancel({ job: id }));
  }
}

/** Starts Live again after a change of the list or of its pace. */
export function restart(cpu) {
  if (cpu.live) {
    live(cpu);
  }
}

export const toggle = (cpu, on) => (on ? live(cpu) : still(cpu));

const again = () => store.cpus.filter((x) => x.live).forEach(restart);
const PACES = [['500ms', '500 ms'], ['1s', '1 s'], ['2s', '2 s'], ['5s', '5 s'], ['10s', '10 s'], ['30s', '30 s'], ['1m', '1 min']];

/** The choice of the interval, after a switch of Live. It is the same for every CPU, and a change applies at once. */
export const Pace = () => select('', store.live, 'interval', PACES.map(([value, title]) => ({ value: value, title: 'every ' + title })), { class: 'pace', 'aria-label': 'Interval of Live',
  title: 'The time between two reads', 'onUpdate:modelValue': (v) => { store.live.interval = v; again(); } });

/** The other options of Live, for every CPU. A change applies at once. */
export const LiveOptions = () => {
  const l = store.live;
  return more(h('div', { class: 'fields' }, [
    field('Longest time', l, 'duration', { hint: 'For example 10m or 1h', onChange: again }),
    field('Stop after this number of changes', l, 'count', { type: 'number', min: 1, hint: 'Empty: no such limit', onChange: again }),
    tick('Let the CPU send the changes', l, 'subscribe', { term: 'subscribe', 'onUpdate:modelValue': (v) => { l.subscribe = v; again(); } })]),
  'More options of Live');
};

// A change: the value, then the plan of the program, then the send of that plan only.

const edit = reactive({ open: false, step: 'value', busy: false, cpu: null, entry: null, value: '', question: null, plan: null, error: null, unchecked: false });
// The value of the last write: its detail shows what the write gave.
const last = reactive({ entry: null, count: 0 });

export function write(cpu, e) {
  e.written = null;
  Object.assign(edit, { open: true, step: 'value', busy: false, cpu: cpu, entry: e, value: e.text || '', plan: null, error: null, unchecked: false });
}

async function plan() {
  const { cpu, entry: e } = edit;
  const values = e.array ? edit.value.trim().split(/\s+/) : [edit.value];
  edit.busy = true;
  edit.error = null;
  const r = await run(byName(e) ? 'plus-write' : 'write', byName(e) ? { ...plus(cpu), name: label(e), values: values, uncheckedProgram: edit.unchecked }
    : { ...classic(cpu), address: label(e), values: values });
  edit.busy = false;
  if (!edit.open) {
    if (r.plan) {
      cancel({ plan: r.plan });
    }
    return;
  }
  if (r.plan) {
    Object.assign(edit, { step: 'confirm', plan: r.plan, question: r.question });
  } else {
    edit.error = { error: r.error || 'the change has no plan', code: r.code, hints: r.hints };
  }
}

async function confirm() {
  const { cpu, entry: e, plan: id, value } = edit;
  edit.plan = null;
  edit.busy = true;
  const r = await send(id);
  edit.busy = false;
  if (r.code === 0) {
    edit.open = false;
    // The result shows where the write was asked: in the detail of the value.
    e.written = 'Written: ' + value + '. Undo, in Changes, writes the value before back.';
    Object.assign(last, { entry: e, count: last.count + 1 });
  } else {
    Object.assign(edit, { step: 'value', error: { error: r.error || 'not sent', code: r.code, hints: r.hints } });
  }
  readValues(cpu);
}

function leave() {
  if (edit.busy && edit.step === 'confirm') {
    return; // The change is on its way: its result must be seen.
  }
  if (edit.plan) {
    cancel({ plan: edit.plan });
    say('Not sent.');
  }
  edit.plan = null;
  edit.open = false;
}

/** How to enter a value of a type. */
function example(type, array) {
  const t = String(type || '').toUpperCase();
  const one = t.startsWith('BOOL') ? 'true or false' : /REAL/.test(t) ? 'A number, for example 12.5'
    : /^(DATE_AND_TIME|DT|DTL|LDT)/.test(t) ? 'For example 2026-12-23T10:11:12' : /^(TIME_OF_DAY|TOD|LTOD)/.test(t) ? 'For example 10:11:12'
      : /^DATE/.test(t) ? 'For example 2026-12-23' : /TIME/.test(t) ? 'A duration, for example 250ms or 2s'
        : /CHAR|STRING/.test(t) ? 'The text' : /INT|BYTE|WORD/.test(t) ? 'A whole number, for example 1500, -5 or 0xFF' : '';
  return array ? 'Put a space between the values. ' + one : one;
}

/** The dialog of a write. It has no brand: the change is the only thing. */
export const WriteDialog = {
  setup: () => () => c('VDialog', { modelValue: edit.open, 'onUpdate:modelValue': (v) => { if (!v) { leave(); } }, maxWidth: 560,
    persistent: edit.busy, 'aria-label': edit.step === 'confirm' ? 'Write this value?' : 'Write a value' }, () => (edit.entry ? c('VCard', { 'data-confirm': edit.step === 'confirm' ? (byName(edit.entry) ? 'plus-write' : 'write') : undefined }, () => [
    h('h2', { class: 'dialog-title' }, edit.step === 'confirm' ? 'Write this value?' : ['Write ', device(label(edit.entry))]),
    h('div', { class: 'dialog-body' }, [
      edit.error ? problem(edit.error) : null,
      edit.step === 'confirm' ? [h('p', { class: 'mb-3' }, ['CPU ', h('b', {}, device(edit.cpu.name)), store.info.site ? [' · site ', h('b', {}, device(store.info.site))] : null]), items(edit.question),
        edit.unchecked ? caution('The CPU does not check that its program is still the same.', { class: 'caution mt-3' }) : null,
        hint('Nothing is sent if the value changed after this question. No answer in 5 minutes means no.', { class: 'hint mt-3' }),
        hint('Way back: Undo, in Changes.')]
        : h('form', { id: 'write-form', onSubmit: (e) => { e.preventDefault(); plan(); } }, [
          facts([['CPU', edit.cpu.name], [byName(edit.entry) ? 'Name' : 'Address', h('span', { class: 'mono' }, where(edit.entry))],
            ['Type', edit.entry.type], ['Value now', edit.entry.text]]),
          edit.entry.boolean !== null && !edit.entry.array
            ? c('VBtnToggle', { class: 'mt-4', modelValue: edit.value, 'onUpdate:modelValue': (v) => { edit.value = v; }, mandatory: true, color: 'primary',
              variant: 'outlined', divided: true, 'aria-label': 'New value' }, () => [c('VBtn', { value: 'true' }, 'true'), c('VBtn', { value: 'false' }, 'false')])
            : c('VTextField', { class: 'mt-4', label: 'New value', ...begin, maxlength: 1000, variant: 'outlined', modelValue: edit.value,
              hint: example(edit.entry.type, edit.entry.array), persistentHint: true, 'onUpdate:modelValue': (v) => { edit.value = v; } }),
          byName(edit.entry) ? more([tick('Write also when the CPU cannot check its program', edit, 'unchecked', { term: 'uncheckedProgram' }),
            edit.unchecked ? caution('If somebody loads another program at this moment, the value can go to another variable. This counts for this write only.') : null])
            : null])]),
    h('div', { class: 'dialog-actions' }, [
      // In the question, "Cancel" has the focus: Enter sends nothing.
      c('VBtn', { key: edit.step, variant: 'text', disabled: edit.busy && edit.step === 'confirm', onClick: leave, ...(edit.step === 'confirm' ? { id: 'cancel', ...first } : {}) }, 'Cancel'),
      edit.step === 'confirm' ? c('VBtn', { key: 'send', id: 'send', color: 'primary', variant: 'flat', loading: edit.busy, onClick: confirm }, 'Send')
        : c('VBtn', { key: 'review', type: 'submit', form: 'write-form', color: 'primary', variant: 'outlined', loading: edit.busy }, 'Review the change…')])]) : null))
};

// Trends. A value holds until the next one: the line has steps.

const figure = (v) => (typeof v === 'boolean' ? Number(v) : typeof v === 'number' ? v : null);
const short = (v) => Number(v.toPrecision(5));

function shape(e, width, height, until) {
  const p = e.points.filter(([, v]) => figure(v) !== null);
  if (p.length < 2) {
    return null;
  }
  const from = p[0][0];
  const to = Math.max(until || p[p.length - 1][0], from + 1000);
  const values = p.map(([, v]) => figure(v));
  const low = values.reduce((a, b) => Math.min(a, b));
  const high = values.reduce((a, b) => Math.max(a, b));
  const x = (t) => ((t - from) / (to - from)) * width;
  const y = (v) => (high === low ? height / 2 : height - 2 - ((v - low) / (high - low)) * (height - 4));
  let d = 'M0 ' + y(values[0]).toFixed(2);
  p.forEach(([t], n) => { d += 'H' + x(t).toFixed(2) + 'V' + y(values[n]).toFixed(2); });
  return { d: d + 'H' + width, p: p, from: from, to: to, low: low, high: high };
}

/** A small trend in a row. */
export const spark = (e) => {
  const s = e.count > 1 ? shape(e, 100, 20) : null;
  return s ? h('svg', { class: 'spark', viewBox: '0 0 100 20', preserveAspectRatio: 'none', role: 'img', key: e.count,
    'aria-label': 'Trend, from ' + short(s.low) + ' to ' + short(s.high) }, h('path', { class: 'line', d: s.d })) : null;
};

/** One value over the time, on its own scale. The pointer reads a value of the past. */
export const Trend = {
  props: { item: Object, live: Boolean },
  setup(props) {
    const at = ref(null);
    return () => {
      const e = props.item;
      const s = e.count > 1 ? shape(e, 100, 64, props.live ? Date.now() : null) : null;
      if (!s) {
        return hint(e.count > 1 ? 'No trend: the value is no number.' : 'Switch Live on to see its trend.');
      }
      const seen = at.value === null ? null : s.p.filter(([t]) => t <= s.from + at.value * (s.to - s.from)).pop() || s.p[0];
      const move = (ev) => { const r = ev.currentTarget.getBoundingClientRect(); at.value = Math.min(1, Math.max(0, (ev.clientX - r.left) / r.width)); };
      return h('div', {}, [
        h('svg', { class: 'trend', viewBox: '0 0 100 64', preserveAspectRatio: 'none', role: 'img', 'aria-label': 'Trend, from ' + short(s.low) + ' to ' + short(s.high),
          onPointermove: move, onPointerleave: () => { at.value = null; } }, [
          h('line', { class: 'base', x1: 0, x2: 100, y1: 63, y2: 63 }), h('path', { class: 'line', d: s.d }),
          at.value === null ? null : h('line', { class: 'rule', x1: at.value * 100, x2: at.value * 100, y1: 0, y2: 63 })]),
        h('div', { class: 'd-flex hint text-no-wrap' }, [seen ? new Date(seen[0]).toLocaleTimeString() + ': ' + plain(seen[1]) : 'Low ' + short(s.low) + ' · high ' + short(s.high),
          c('VSpacer'), new Date(s.from).toLocaleTimeString() + ' to ' + new Date(s.to).toLocaleTimeString()])]);
    };
  }
};

const quoted = (v) => '"' + plain(v).replace(/"/g, '""').replace(/^([=+@\t]|-(?![0-9.]))/, "'$1") + '"';

/** Saves the readings of some CPUs as CSV. A text that a spreadsheet would run as a formula gets a mark before it. */
export function csv(cpus) {
  const rows = cpus.flatMap((cpu) => cpu.entries.flatMap((e) => e.points.map(([t, v]) => [t, cpu, e, v]))).sort((a, b) => a[0] - b[0]);
  saveText('time,cpu,name,value\r\n' + rows.map(([t, cpu, e, v]) => [new Date(t).toISOString(), quoted(cpu.name), quoted(label(e)), quoted(v)].join(','))
    .join('\r\n') + '\r\n', 'values.csv', 'text/csv');
}

export const collected = (cpus) => cpus.some((cpu) => cpu.entries.some((e) => e.count > 0));

/** A value as the list shows it. */
export function shown(e) {
  if (e.error) {
    return h('span', { class: 'd-inline-flex align-center ga-1 text-left' }, [icon('bad', { color: 'error', size: 'small' }), device(e.error)]);
  }
  if (e.boolean !== null && e.boolean !== undefined) {
    return h('span', { class: 'd-inline-flex align-center ga-1' }, [icon(e.boolean ? 'lampOn' : 'lampOff',
      { color: e.boolean ? 'primary' : 'secondary', size: 'x-small' }), String(e.boolean)]);
  }
  return e.at ? device(e.text === '' ? '(empty)' : e.text) : h('span', { class: 'quiet' }, 'not read');
}

/** The list of values of one CPU. A row opens its detail. */
export const ValueTable = {
  props: { cpu: Object, selected: Object, now: Number, actions: Boolean },
  emits: ['select'],
  setup: (props, { emit }) => () => {
    const cpu = props.cpu;
    const mixed = cpu.entries.some(byName) && cpu.entries.some((e) => !byName(e));
    return c('VTable', { class: 'pane flush values', fixedHeader: true, 'data-list': '' }, () => [
      h('thead', {}, h('tr', {}, [h('th', { scope: 'col' }, 'Name'), h('th', { scope: 'col' }, mixed ? 'Address or name' : cpu.entries.some(byName) ? 'Name in the CPU' : 'Address'),
        h('th', { scope: 'col' }, 'Type'), h('th', { scope: 'col', class: 'num' }, 'Value'), h('th', { scope: 'col', class: 'trend-cell' }, 'Trend'),
        h('th', { scope: 'col' }, 'Read'), props.actions ? h('th', { scope: 'col' }, h('span', { class: 'sr' }, 'Actions')) : null])),
      h('tbody', {}, cpu.entries.map((e) => h('tr', { key: where(e), class: ['pick', props.selected === e ? 'picked' : ''], 'aria-selected': props.selected === e,
        ...press(() => emit('select', e)) }, [
        h('td', { class: 'strong' }, e.name ? device(e.name) : ''),
        h('td', { class: 'mono' }, device(where(e))),
        h('td', { class: 'quiet' }, e.type || ''),
        h('td', { class: ['num', e.changes ? 'changed' : ''], key: 'v' + e.changes }, shown(e)),
        h('td', { class: 'trend-cell' }, spark(e)),
        h('td', { class: 'quiet text-no-wrap' }, cpu.live ? 'live' : e.at ? [age(e.at, props.now), props.now - e.at > OLD ? state('quiet', 'old', { class: 'chip chip-quiet ml-2' }) : null] : ''),
        props.actions ? h('td', { class: 'text-right text-no-wrap' }, [
          store.info.readOnly || e.error || !e.at ? null : c('VBtn', { icon: icons.edit, size: 'small', variant: 'text',
            'aria-label': 'Write ' + label(e) + '…', title: 'Write…', onClick: (ev) => { ev.stopPropagation(); write(cpu, e); } }),
          c('VBtn', { icon: icons.remove, size: 'small', variant: 'text', 'aria-label': 'Remove ' + label(e) + ' from the list', title: 'Remove from the list',
            onClick: (ev) => { ev.stopPropagation(); emit('select', null); remove(cpu, e); } })]) : null])))]);
  }
};

// The names of an S7-1200 or S7-1500: a tree. Only the rows that can be seen are in the page.

/** The parts of a name. A part in quotes can hold dots. */
export function nameParts(name) {
  return name.match(/"(?:[^"]|"")*"(?:\[[^\]]*\])?|[^."]+/g) || [name];
}

function treeOf(symbols) {
  const root = { children: new Map(), path: '' };
  for (const s of symbols) {
    let node = root;
    for (const p of nameParts(s.name)) {
      if (!node.children.has(p)) {
        node.children.set(p, { text: p, path: node.path + '\n' + p, children: new Map(), symbol: null });
      }
      node = node.children.get(p);
    }
    node.symbol = s;
  }
  return root;
}

export async function readNames(cpu, block) {
  const r = await run('plus-symbols', { ...plus(cpu), block: block || '' });
  if (r.result) {
    cpu.symbols = markRaw(r.result.symbols);
  }
  return r;
}

/** The names one level at a time, for a CPU with too many of them. */
const Levels = {
  props: { cpu: Object },
  setup(props) {
    const step = reactive({ busy: false, failure: null, nodes: null });
    const at = ref([]);
    const go = async (name) => {
      step.busy = true;
      const r = await run('plus-browse', { ...plus(props.cpu), name: name });
      Object.assign(step, { busy: false, failure: r.result ? null : { error: r.error, code: r.code, hints: r.hints }, nodes: r.result ? r.result.nodes : null });
    };
    const up = () => { at.value.pop(); go(at.value[at.value.length - 1] || ''); };
    go('');
    return () => h('div', { class: 'pane flush mt-2' }, [
      at.value.length ? h('div', { class: 'tree-row pl-2', ...press(up) }, [icon('back', { size: 'small' }), device(at.value[at.value.length - 1])]) : null,
      step.busy ? progress('Reading this level…') : null, step.failure ? problem(step.failure) : null,
      step.nodes ? c('VVirtualScroll', { items: step.nodes, itemHeight: ROW, height: 200 }, { default: ({ item }) => h('div', { class: 'tree-row pl-2',
        ...press(async () => {
          if (item.hasEntries) {
            at.value.push(item.name);
            go(item.name);
          } else {
            const f = await add(props.cpu, item.name, 'name');
            if (f) {
              say(f.error, true);
            }
          }
        }) }, [icon(item.hasEntries ? 'right' : 'add', { size: 'small' }), h('span', { class: 'cut grow' }, device(item.name)),
        h('span', { class: 'hint' }, item.type || item.kind)]) }) : null]);
  }
};

/** The names of the CPU, to pick from. Until the certificate is compared, it asks for that here. */
export const Names = {
  props: { cpu: Object },
  emits: ['close'],
  setup(props, { emit }) {
    const filter = ref('');
    const open = ref(new Set());
    const failure = ref(null);
    const loading = ref(false);
    const f = reactive({ block: '', levels: false });
    const load = async () => {
      loading.value = true;
      const r = await readNames(props.cpu, f.block);
      loading.value = false;
      failure.value = r.result ? null : { error: r.error || 'no result', code: r.code, hints: r.hints };
    };
    const tree = computed(() => treeOf(props.cpu.symbols || []));
    const rows = computed(() => {
      const text = filter.value.trim().toLowerCase();
      if (text) {
        return (props.cpu.symbols || []).filter((s) => s.name.toLowerCase().includes(text))
          .map((s) => ({ key: s.name, text: s.name, depth: 0, symbol: s, kids: false }));
      }
      const list = [];
      const walk = (node, depth) => {
        for (const n of node.children.values()) {
          const isOpen = open.value.has(n.path);
          list.push({ key: n.path, text: n.text, depth: depth, symbol: n.symbol, kids: n.children.size > 0, open: isOpen });
          if (isOpen) {
            walk(n, depth + 1);
          }
        }
      };
      walk(tree.value, 0);
      return list;
    });
    const act = async (row) => {
      if (row.kids) {
        const next = new Set(open.value);
        if (!next.delete(row.key)) {
          next.add(row.key);
        }
        open.value = next;
      } else {
        const failed = await add(props.cpu, row.symbol.name, 'name');
        if (failed) {
          say(failed.error, true);
        }
      }
    };
    return () => {
      const cpu = props.cpu;
      if (!opened(cpu)) {
        return [detailHead('Names of the CPU', () => emit('close')), h(Trust, { cpu: cpu })];
      }
      if (!cpu.symbols && !loading.value && !failure.value) {
        load();
      }
      const total = (cpu.symbols || []).length;
      return [detailHead(termed('Names of the CPU', 'byName'), () => emit('close')),
        h('p', { class: 'lead' }, 'Press a name to add it to your list.'),
        c('VTextField', { class: 'my-2 filter', label: 'Filter the names', variant: 'outlined', hideDetails: true, clearable: true,
          clearIcon: icons.close, prependInnerIcon: icons.search, modelValue: filter.value, 'onUpdate:modelValue': (v) => { filter.value = v || ''; } }),
        failure.value ? problem(failure.value, load) : loading.value ? progress('Reading the names from the CPU…') : [
          c('VVirtualScroll', { class: 'pane flush', role: 'tree', 'aria-label': 'Names', items: rows.value, itemHeight: ROW, height: 420 }, {
            default: ({ item }) => h('div', { class: 'tree-row', role: 'treeitem', 'aria-level': item.depth + 1,
              'aria-expanded': item.kids ? item.open : undefined, style: { paddingLeft: 8 + item.depth * 18 + 'px' }, ...press(() => act(item)) }, [
              item.kids ? icon(item.open ? 'down' : 'right', { size: 'small' }) : icon('add', { size: 'x-small', color: 'secondary', class: 'mx-1' }),
              h('span', { class: 'cut grow' }, device(item.text)),
              item.symbol ? h('span', { class: 'hint text-no-wrap' }, item.symbol.type) : null]) }),
          hint(filter.value ? rows.value.length + ' of ' + total + ' names' : total + ' names')],
        more([h('form', { class: 'row', onSubmit: (e) => { e.preventDefault(); load(); } }, [
          field('Only this data block', f, 'block', { maxlength: 200, hint: 'For example Tank', class: 'grow' }),
          button('Read again', undefined, { type: 'submit', loading: loading.value, prependIcon: icons.refresh })]),
        tick('Read one level at a time, for a CPU with very many names', f, 'levels'),
        f.levels ? h(Levels, { cpu: cpu }) : null])];
    };
  }
};

/** The detail of one value: how it is read, its trend, and what to do with it. */
const Detail = {
  props: { cpu: Object, item: Object, now: Number },
  emits: ['close'],
  setup: (props, { emit }) => () => {
    const { cpu, item: e } = props;
    return [detailHead(device(label(e)), () => emit('close')),
      h('p', { class: 'big-value' }, shown(e)),
      e.error ? problem({ error: e.error, hints: e.hints, code: 4 }) : null,
      h(Trend, { item: e, live: Boolean(cpu.live), key: where(e) }),
      facts([[byName(e) ? 'Name in the CPU' : 'Address', h('span', { class: 'mono wrap' }, where(e))], ['Type', e.type],
        ['Read', termed(byName(e) ? 'By name' : 'By address', byName(e) ? 'byName' : 'byAddress')],
        ['Last read', e.at ? (cpu.live ? 'live, ' : '') + age(e.at, props.now) : 'not read'], ['Changes seen', e.changes ? String(e.changes) : '']]),
      h('div', { class: 'row mt-4' }, [
        store.info.readOnly || e.error || !e.at ? null : change('Write…', () => write(cpu, e), { prependIcon: icons.edit }),
        button('Remove from the list', () => { emit('close'); remove(cpu, e); }, { prependIcon: icons.remove })]),
      did(e.written),
      locked()];
  }
};

/** The tab Values of a CPU. */
export const Values = {
  props: { cpu: Object },
  setup(props) {
    const text = ref('');
    const failure = ref(null);
    const busy = ref(false);
    const now = ref(Date.now());
    // The value whose detail is open is in the address.
    const selected = computed(() => props.cpu.entries.find((e) => label(e) === store.route.item) || null);
    const select_ = (e) => pick(e ? label(e) : '');
    const names = ref(false);
    const clock = setInterval(() => { now.value = Date.now(); }, 1000);
    onUnmounted(() => clearInterval(clock));
    const refresh = async () => { busy.value = true; await readValues(props.cpu); busy.value = false; };
    if (props.cpu.entries.some((e) => !e.at)) {
      refresh();
    }
    // After a write, the detail of its value opens: the result is there.
    watch(() => last.count, () => { if (props.cpu.entries.includes(last.entry)) { names.value = false; select_(last.entry); } });
    const submit = async (e) => {
      e.preventDefault();
      const wanted = String(text.value || '').trim();
      if (!wanted || busy.value) {
        return;
      }
      busy.value = true;
      failure.value = null;
      failure.value = await add(props.cpu, wanted);
      busy.value = false;
      if (!failure.value) {
        text.value = '';
      }
    };
    const suggestions = computed(() => {
      const t = String(text.value || '').trim().toLowerCase();
      return t.length < 2 || !props.cpu.symbols ? [] : props.cpu.symbols.filter((s) => s.name.toLowerCase().includes(t)).slice(0, 30).map((s) => s.name);
    });
    return () => {
      const cpu = props.cpu;
      const one = selected.value;
      const detail = one ? h(Detail, { cpu: cpu, item: one, now: now.value, onClose: () => select_(null) })
        : names.value ? h(Names, { cpu: cpu, onClose: () => { names.value = false; } }) : null;
      return h('div', {}, [
        h('form', { class: 'row mb-1', onSubmit: submit }, [
          // A plain field with the list of the browser: free text always, and the names of the CPU as suggestions.
          c('VTextField', { class: 'add-value', label: 'Add a value', variant: 'outlined', hideDetails: true, maxlength: 1000, autocomplete: 'off',
            list: 'names-of-the-cpu', modelValue: text.value, 'onUpdate:modelValue': (v) => { text.value = v || ''; failure.value = null; } }),
          h('datalist', { id: 'names-of-the-cpu' }, suggestions.value.map((s) => h('option', { key: s, value: s }))),
          button('Add', undefined, { type: 'submit', prependIcon: icons.add, loading: busy.value }),
          button('Browse the names', () => { select_(null); names.value = !names.value || Boolean(one); }, { prependIcon: icons.tree, active: names.value && !one }),
          c('VSpacer'),
          button('Save CSV', () => csv([cpu]), { prependIcon: icons.download, disabled: !collected([cpu]), title: 'The values that Live collected' })]),
        h('p', { class: 'hint d-flex align-center mb-3' }, ['An address with its type, for example DB1.DBD4:REAL or M10.2', term('typed'),
          opened(cpu) ? h('span', { class: 'ml-2' }, 'or a name, for example Tank.level') : null]),
        failure.value ? problem(failure.value) : null,
        cpu.valueProblem ? problem(cpu.valueProblem, refresh) : null,
        split(cpu.entries.length === 0 ? h('div', { class: 'pane' }, empty('No values yet', opened(cpu)
          ? 'Add an address or a name above, or pick names from the CPU.' : 'Add an address of a data block, of the markers, of the inputs or of the outputs.',
        button('Browse the names', () => { names.value = true; }, { prependIcon: icons.tree })))
          : [h(ValueTable, { cpu: cpu, selected: one, now: now.value, actions: true, onSelect: (e) => { names.value = false; select_(e); } }), locked(), LiveOptions()],
        detail, () => { select_(null); names.value = false; })]);
    };
  }
};
