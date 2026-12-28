// Snapshots of one CPU, and what changed between two of them, or since one of them.

import { after, button, c, chooser, device, empty, hint, pane, plain, primary, problem, progress, state, table, task, term, time } from '../kit.js';
import { save } from '../api.js';
import { icons } from '../icons.js';
import { classic, named, opened } from '../link.js';
import { store } from '../store.js';
import { byName, where } from '../values.js';

const { h, reactive, toRaw } = Vue;

const kept = new WeakMap();
function of(cpu) {
  const raw = toRaw(cpu);
  if (!kept.has(raw)) {
    kept.set(raw, { shot: task(), diff: task(), f: reactive({ what: cpu.entries.length ? 'list' : cpu.added ? (opened(cpu) ? 'all' : 'list') : 'profile',
      shots: [], first: null, said: null }) });
  }
  return kept.get(raw);
}

/** What a snapshot can read: [id, text, term]. A choice that this CPU cannot have is absent. */
function choices(cpu) {
  const n = cpu.entries.length;
  return [['list', 'The ' + n + (n === 1 ? ' value' : ' values') + ' of my list', null],
    cpu.added ? null : ['profile', 'Everything that the site profile names for this CPU', null],
    ['blocks', 'Each data block in full, by address', 'dataBlocks'],
    opened(cpu) ? ['all', 'Every variable of the CPU, by name', null] : null].filter(Boolean);
}

async function take(cpu) {
  const { shot, f } = of(cpu);
  const mine = f.what === 'list' ? cpu.entries : [];
  const runs = [];
  if (f.what === 'blocks' || f.what === 'profile' || mine.some((e) => !byName(e))) {
    runs.push(['snapshot', { ...classic(cpu), addresses: mine.filter((e) => !byName(e)).map(where), dataBlocks: f.what === 'blocks' }, false]);
  }
  if (f.what === 'all' || (f.what === 'profile' && cpu.byName) || mine.some(byName)) {
    runs.push(['plus-snapshot', { ...named(cpu), names: mine.filter(byName).map(where), all: f.what === 'all' }, true]);
  }
  for (const [operation, args, way] of runs) {
    const r = await shot.go(operation, args);
    if (r.files && r.files.length) {
      f.shots.unshift({ file: r.files[0].file, name: r.files[0].name, at: Date.now(), byName: way, values: r.result ? r.result.values : null,
        failed: r.result ? r.result.failed : 0 });
      f.first = f.first || r.files[0].file;
    } else {
      break;
    }
  }
}

/** Compares a snapshot with the CPU now. A file of the person is by address or by name: the program tells which. */
async function now(cpu, s) {
  const { diff, f } = of(cpu);
  f.said = { first: s, second: null };
  let r = await diff.go(s.byName ? 'plus-diff' : 'diff-live', { ...(s.byName ? named(cpu) : classic(cpu)), snapshot: s.file });
  if (s.byName === null && r.code === 2 && opened(cpu)) {
    r = await diff.go('plus-diff', { ...named(cpu), snapshot: s.file });
  }
  return r;
}

function two(cpu, a, b) {
  const { diff, f } = of(cpu);
  f.said = { first: a, second: b };
  return diff.go('diff', { snapshot: a.file, other: b.file });
}

const WORDS = { identity: 'Identity', added: 'Only in the second', removed: 'Only in the first', changed: 'Changed', value: 'Changed' };

export const Compare = {
  props: { cpu: Object },
  setup: (props) => () => {
    const cpu = props.cpu;
    const { shot, diff, f } = of(cpu);
    const all = [...f.shots, ...store.uploads.filter((u) => /\.json$/.test(u.name)).map((u) => ({ file: u.file, name: u.name, at: u.at, byName: null, opened: true }))]
      .sort((a, b) => b.at - a.at);
    const list = choices(cpu);
    if (!list.some(([id]) => id === f.what)) {
      f.what = list[0][0];
    }
    const empty_ = f.what === 'list' && !cpu.entries.length;
    const d = diff.result;
    return h('div', {}, [
      pane('Take a snapshot', 'Saves the identity and the values of the CPU as they are now. Reads only.', [
        c('VRadioGroup', { modelValue: f.what, 'onUpdate:modelValue': (v) => { f.what = v; }, hideDetails: true, color: 'primary', 'aria-label': 'What the snapshot reads' },
          () => list.map(([id, text, about]) => c('VRadio', { key: id, value: id }, { label: () => h('span', { class: 'd-inline-flex align-center' }, [text, about ? term(about) : null]) }))),
        empty_ ? hint('Your list is empty: add values in the tab Values, or choose another line.') : null,
        h('div', { class: 'row mt-2' }, [primary('Take a snapshot', () => take(cpu), { loading: shot.busy, disabled: empty_, prependIcon: icons.camera }),
          shot.busy ? button('Stop', shot.stop, { prependIcon: icons.stop }) : null]),
        shot.busy ? progress('Reading the values…') : null,
        shot.error && !shot.result ? problem(shot) : null,
        shot.result ? h('p', { class: 'mt-3' }, state(shot.result.failed ? 'warning' : 'ok', shot.result.values + (shot.result.values === 1 ? ' value' : ' values') + ' saved'
          + (shot.result.failed ? ', ' + shot.result.failed + ' not read.' : '.'))) : null,
        hint('The values come from several messages: they are not of one instant.', { class: 'hint mt-2' }),
        after({ files: [], command: shot.command })]),
      pane('Snapshots', 'Those of this run, and the files that you opened. They end with the program: save what you need.', [
        all.length ? table(['Taken', 'Content', 'To compare two', ''], all.map((s) => [
          s.opened ? [device(s.name), h('span', { class: 'quiet' }, ' · opened ' + time(s.at))] : time(s.at),
          s.opened ? 'A file of yours' : (s.byName ? 'By name' : 'By address') + (s.values === null ? '' : ', ' + s.values + (s.values === 1 ? ' value' : ' values')),
          f.first === s.file ? state('ok', 'First') : button('Make it the first', () => { f.first = s.file; }, { size: 'small', variant: 'text' }),
          h('div', { class: 'row end' }, [
            f.first && f.first !== s.file ? button('Compare with the first', () => two(cpu, all.find((x) => x.file === f.first), s), { size: 'small', disabled: diff.busy }) : null,
            button('Compare with the CPU now', () => now(cpu, s), { size: 'small', disabled: diff.busy, prependIcon: icons.compare }),
            s.opened ? null : c('VBtn', { icon: icons.download, size: 'small', variant: 'text', 'aria-label': 'Save JSON', title: 'Save JSON',
              onClick: () => save('/api/files/' + s.file, cpu.name + '-' + s.name) })])]))
          : empty('No snapshot yet', 'Take one above, or open a file that you saved before.'),
        h('div', { class: 'row mt-3' }, chooser('Upload…', '.json', (r) => { f.first = f.first || r.file; }))]),
      diff.busy || d || diff.error ? pane('Differences', null, [
        diff.busy ? progress('Comparing…') : null,
        diff.error && !d ? problem(diff) : null,
        d ? [h('p', { class: 'mb-2' }, state(d.changes.length ? 'warning' : 'ok', (d.changes.length ? d.changes.length + (d.changes.length === 1 ? ' difference' : ' differences')
          : 'No difference') + ' between ' + time(d.before) + ' and ' + (f.said && !f.said.second ? 'the CPU now' : time(d.after)) + '.')),
        d.changes.length ? table(['What', 'Name', 'Before ', 'After '], d.changes.map((x) => [WORDS[x.change] || x.change, h('span', { class: 'mono' }, device(plain(x.name))),
          device(plain(x.before)), device(plain(x.after))])) : null] : null,
        after(diff)]) : null]);
  }
};
