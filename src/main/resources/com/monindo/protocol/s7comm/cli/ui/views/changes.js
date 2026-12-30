// What this program changed in the CPUs, and the way back.

import { after, button, c, change, device, empty, fromTo, hint, locked, mark, more, problem, progress, select, state, task, tick, time, view } from '../kit.js';
import { icons } from '../icons.js';
import { go, store } from '../store.js';
import { readValues } from '../values.js';

const { h, reactive } = Vue;
const f = reactive({ count: 200, uncheckedProgram: false, loaded: false, host: '' });

/** Opens the view with the changes of one CPU. */
export const changesOf = (cpu) => { f.host = cpu.name; go('changes'); };
const audit = task();
const undo = task();

const load = () => { f.loaded = true; return audit.go('audit', { count: f.count }); };

async function back(session) {
  const r = await undo.go('undo', { session: session, uncheckedProgram: f.uncheckedProgram });
  load();
  if (r.code === 0 && store.route.cpu) {
    readValues(store.route.cpu);
  }
}

/** One row for each change: the line before it, and the line with its result. */
function changes(lines) {
  const waiting = new Map();
  const rows = [];
  for (const l of lines) {
    const key = l.session + '\n' + l.host + '\n' + l.change;
    if (l.result === 'asked') {
      const row = { ...l, result: null };
      waiting.set(key, row);
      rows.push(row);
    } else if (waiting.has(key)) {
      Object.assign(waiting.get(key), { result: l.result, unknown: l.unknown, time: l.time });
      waiting.delete(key);
    } else {
      rows.push({ ...l });
    }
  }
  return rows.reverse();
}

const VIA = { ui: 'This page', cli: 'Command line', mcp: 'AI agent' };

function result(row) {
  return row.result === 'done' ? state('ok', 'accepted') : row.unknown ? state('warning', 'no answer', { title: row.result || '' })
    : row.result ? h('span', { class: 'd-inline-flex flex-column' }, [state('error', 'failed'), h('span', { class: 'hint wrap device' }, String(row.result).replace(/^failed: /, ''))])
      : state('quiet', 'no result');
}

const what = (row) => (row.address || row.variable ? h('span', {}, [h('span', { class: 'mono mr-2' }, device(row.address || row.variable)),
  row.value === undefined ? null : fromTo(row.before, row.value)]) : h('span', { class: 'wrap device' }, row.change));

/** The changes of every CPU, or of one. */
export const Changes = {
  setup() {
    if (!f.loaded || !audit.busy) {
      load();
    }
    return () => {
      const every = changes(audit.result ? audit.result.lines : []);
      const hosts = [...new Set([...store.cpus.map((x) => x.name), ...every.map((r) => r.host), f.host])].filter(Boolean).sort();
      const rows = every.filter((r) => !f.host || r.host === f.host);
      // One way back for each session, on its newest row.
      const seen = new Set();
      const newest = new Set(rows.filter((r) => !seen.has(r.session) && seen.add(r.session)));
      const here = (r) => (r.site || null) === (store.info.site || null);
      const can = (r) => !store.info.readOnly && here(r) && r.before !== undefined && r.before !== null && r.command !== 'undo' && newest.has(r);
      const body = [
        h('div', { class: 'row mb-3' }, [
          select('Changes of', f, 'host', [{ title: 'All CPUs', value: '' }, ...hosts.map((x) => ({ title: x, value: x }))], { class: 'narrow-select' }),
          select('Show', f, 'count', [50, 200, 1000, 10000].map((n) => ({ title: 'The last ' + n + ' lines', value: n })), { class: 'narrow-select', 'onUpdate:modelValue': (v) => { f.count = v; load(); } }),
          button('Read again', load, { prependIcon: icons.refresh, loading: audit.busy }), c('VSpacer'),
          store.info.readOnly || f.host || !every.length || !here(every[0]) ? null : change('Undo the last change…', () => back(null), { prependIcon: icons.undo, loading: undo.busy })]),
        locked(),
        audit.error ? problem(audit, load) : null,
        undo.busy ? progress(store.jobs[undo.job] && store.jobs[undo.job].asking ? 'Waits for your answer.' : 'Reading the CPU, then writing the values before back…') : null,
        undo.error ? problem(undo) : undo.notes ? h('p', { class: 'wrap mb-3', role: 'status' }, state('ok', undo.notes)) : null,
        audit.result && !rows.length ? h('div', { class: 'pane' }, empty('No change yet', f.host ? 'Each change that this program sends to this CPU comes here, with its result.'
          : 'Each change that this program sends to a CPU comes here, with its result: from this page, the command line or an AI agent.')) : null,
        rows.length ? c('VDataTableVirtual', { class: 'pane flush', height: rows.length > 12 ? 480 : undefined, fixedHeader: true, items: rows, headers: [
          { title: 'Time', key: 'time' }, { title: 'Site', key: 'site' }, { title: 'CPU', key: 'host' }, { title: 'Change', key: 'change', sortable: false },
          { title: 'Result', key: 'result', sortable: false }, { title: 'From', key: 'via' }, { title: 'Session', key: 'session' },
          { title: '', key: 'undo', sortable: false, align: 'end' }] }, {
          'header.undo': () => h('span', { class: 'sr' }, 'Actions'),
          'item.time': ({ item }) => h('span', { class: 'text-no-wrap' }, time(item.time)), 'item.host': ({ item }) => device(item.host), 'item.site': ({ item }) => (item.site ? device(item.site) : h('span', { class: 'quiet' }, 'none')),
          'item.change': ({ item }) => what(item), 'item.result': ({ item }) => result(item),
          'item.via': ({ item }) => VIA[item.via] || item.via, 'item.session': ({ item }) => h('span', { class: 'mono quiet' }, item.session),
          'item.undo': ({ item }) => (can(item) ? change('Undo…', () => back(item.session), { size: 'small', disabled: undo.busy, prependIcon: icons.undo,
            'aria-label': 'Undo the session ' + item.session + '…', title: 'Write the values before this session back' }) : null) }) : null,
        rows.length ? hint('Undo takes all the writes of one session, and asks first. It refuses when the CPU holds another value now. It is there for the open site only.', { class: 'hint mt-2' }) : null,
        store.info.readOnly ? null : more(tick('Undo a write by name also when the CPU cannot check its program', f, 'uncheckedProgram', { term: 'uncheckedProgram' })),
        after(undo.job ? undo : audit)];
      return view('Changes', 'What this program changed in the CPUs, and the way back. An undo changes the CPU.', null, h('div', mark(undo, 'undo'), body));
    };
  }
};
