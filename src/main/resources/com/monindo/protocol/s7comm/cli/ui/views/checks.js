// Checks of one CPU, with a report: everything that reads, and the writes of a test bench.

import { after, area, button, c, caution, change, device, hint, locked, more, pane, plain, primary, problem, progress, state, table, task, tick,
  words } from '../kit.js';
import { icons } from '../icons.js';
import { both } from '../link.js';
import { store } from '../store.js';
import { byName, label, where } from '../values.js';

const { h, reactive, toRaw } = Vue;

// What the person chose and what the runs gave, for each CPU: it stays while the person looks at another tab.
const kept = new WeakMap();
function of(cpu) {
  const raw = toRaw(cpu);
  if (!kept.has(raw)) {
    kept.set(raw, { read: task(), write: task(), f: reactive({ list: true, chosen: [], addresses: '', names: '', noSubscribe: false, classicPassword: false,
      splitWrites: false, setClock: false, stop: false, warmRestart: false, coldRestart: false }) });
  }
  return kept.get(raw);
}

const OUTCOMES = { pass: ['ok', 'Passed'], variant: ['ok', 'Variant'], fail: ['error', 'Failed'], 'no-answer': ['error', 'No answer'],
  'not-applicable': ['quiet', 'Not applicable'] };
const outcome = (o) => state(...(OUTCOMES[o] || ['quiet', o]));

const way = (x) => (x.protocol === 's7comm' ? 'By address' : x.protocol === 's7comm-plus' ? 'By name' : x.protocol);

/** One sentence with the result of a run. */
function sentence(r) {
  const n = (o) => r.checks.filter((x) => x.outcome === o).length;
  const parts = [(n('pass') + n('variant')) + ' of ' + r.checks.length + ' checks passed', n('variant') ? n('variant') + ' with a known variant' : null,
    n('fail') ? n('fail') + ' failed' : null, n('no-answer') ? n('no-answer') + ' without an answer' : null,
    n('not-applicable') ? n('not-applicable') + ' not applicable' : null, r.notRun.length ? r.notRun.length + ' not run' : null];
  return state(n('fail') || n('no-answer') ? 'error' : 'ok', parts.filter(Boolean).join(', ') + '.');
}

const Report = (r) => (r ? [
  h('p', { class: 'my-3' }, sentence(r)),
  r.notRestored && r.notRestored.length ? problem('Not restored: ' + r.notRestored.map((n) => n.target + ', value before ' + plain(n.before) + ': ' + n.reason).join('; '),
    null, 'Read each of these values, and write the value before back if the CPU still holds the test value. Undo, in the tab Changes, does it.') : null,
  (r.alarms || []).map((a) => problem(a, null, 'Keep the machine safe, and look at the state of the CPU in the tab Overview.')),
  r.targets && r.targets.length ? h('div', { class: 'mb-4' }, table(['What', 'Value before ', 'Value after '], r.targets.map((t) => [h('span', { class: 'mono' }, device(t.target)),
    device(plain(t.before)), device(plain(t.after))]))) : null,
  table(['Way', 'Check', 'Result', 'Detail'], r.checks.map((x) => [way(x), device(x.name), outcome(x.outcome), h('span', { class: 'wrap device' }, x.detail || x.expected)])),
  r.notRun.length ? h('div', { class: 'mt-4' }, [h('h3', { class: 'mb-2' }, 'Not run'), table(['Way', 'Check', 'Reason'],
    r.notRun.map((x) => [way(x), device(x.name), h('span', { class: 'wrap device' }, x.reason)]))]) : null] : null);

const waits = (t) => { const job = store.jobs[t.job]; return t.busy ? progress(job && job.asking ? 'Waits for your answer.' : 'The checks run. This takes up to a minute…') : null; };

/** The addresses and the names of a run: those of the list, and those that the person adds. */
function targets(cpu, f, most) {
  const mine = f.list ? cpu.entries : [];
  return { addresses: [...new Set([...mine.filter((e) => !byName(e)).map(where), ...words(f.addresses)])].slice(0, most),
    names: [...new Set([...mine.filter(byName).map(where), ...words(f.names)])].slice(0, most) };
}

export const Checks = {
  props: { cpu: Object },
  setup: (props) => () => {
    const cpu = props.cpu;
    const { read, write, f } = of(cpu);
    const args = () => ({ ...both(cpu), ...targets(cpu, f, 50) });
    const picked = cpu.entries.filter((e) => f.chosen.includes(where(e)));
    const chosen = () => ({ ...both(cpu), addresses: [...picked.filter((e) => !byName(e)).map(where), ...words(f.addresses)].slice(0, 20),
      names: [...picked.filter(byName).map(where), ...words(f.names)].slice(0, 20) });
    const self = f.setClock || f.stop || f.warmRestart || f.coldRestart;
    const some = chosen().addresses.length + chosen().names.length > 0;
    const others = more(h('div', { class: 'pair' }, [area('Other addresses, one on each line', f, 'addresses', { hint: 'For example DB1.DBW0:INT' }),
      area('Other names, one on each line', f, 'names', { hint: 'For example Tank.count' })]), 'Other addresses and names');
    return h('div', {}, [
      pane('Check everything that reads', 'Tries each function that reads, by address and by name, and makes a report. Reads only: it changes no value and no configuration.', [
        cpu.entries.length ? tick('Include the ' + cpu.entries.length + (cpu.entries.length === 1 ? ' value' : ' values') + ' of my list', f, 'list') : null,
        hint('Without a name, the run chooses 20 names of the CPU at most.'),
        others,
        more([tick('Leave out the subscriptions', f, 'noSubscribe'),
          store.info.password ? tick('Also check the password by address', f, 'classicPassword', { term: 'classicPassword' }) : null,
          f.classicPassword ? caution('S7comm does not protect the password: everybody on the network can read it.') : null]),
        h('div', { class: 'row mt-3' }, [primary('Run', () => read.go('probe', { ...args(), noSubscribe: f.noSubscribe, classicPassword: f.classicPassword }),
          { loading: read.busy, prependIcon: icons.run }), read.busy ? button('Stop', read.stop, { prependIcon: icons.stop }) : null]),
        waits(read), read.error && !read.result ? problem(read) : null,
        Report(read.result && read.result.report),
        read.files.length ? hint('The report has the address, the names and the values of the CPU. The page sends it to nobody.', { class: 'hint mt-3' }) : null,
        after(read, { 'probe.json': 'Save report' })]),
      pane('Check the writes', 'For a test bench only: it changes the CPU. Each value that you choose changes for a moment, then the page puts the value before back.',
        store.info.readOnly ? locked() : [
          caution('Choose only data that moves no equipment and that no program writes. The page cannot recognize a safety program: never choose its data.'),
          c('VSelect', { label: 'Values of my list to write', class: 'field-wide mt-3', variant: 'outlined', multiple: true, chips: true, closableChips: true,
            hideDetails: 'auto', hint: 'Data blocks and markers only. 20 values at most', persistentHint: true, noDataText: 'Your list is empty: add values in the tab Values',
            items: cpu.entries.map((e) => ({ title: label(e), value: where(e) })), modelValue: f.chosen,
            'onUpdate:modelValue': (v) => { f.chosen = v; } }),
          others,
          h('div', { class: 'row mt-2' }, button('List the names that can be written', () => write.go('probe-write', both(cpu)), { disabled: write.busy,
            prependIcon: icons.search, title: 'Reads only: it writes nothing' })),
          write.result && write.result.candidates ? write.result.candidates.length ? h('div', { class: 'mt-2' }, table(['Name', 'Type', 'Value ', ''],
            write.result.candidates.map((x) => [device(x.name), x.type, device(plain(x.value)),
              button('Choose', () => { f.names = (f.names ? f.names + '\n' : '') + x.name; }, { size: 'small' })])))
            : h('p', { class: 'lead mt-2' }, write.notes || 'The CPU gives no list. Take an address from the project.') : null,
          h('h3', { class: 'mt-4' }, 'Changes of the CPU itself'), hint('Each one asks once more, and runs last, when every value is back.'),
          tick('Set the clock to the time that it has', f, 'setClock'), tick('Stop the program, then start it again. This halts the machine', f, 'stop', { term: 'stop' }),
          tick('Warm restart. The machine can start', f, 'warmRestart', { term: 'warm' }),
          tick('Cold restart. This deletes the retentive data, and nothing puts it back', f, 'coldRestart', { term: 'cold' }),
          more(tick('Also write values that need several messages', f, 'splitWrites', { term: 'splitWrites' })),
          h('div', { class: 'row mt-3' }, [change('Review the writes…', () => write.go('probe-write', { ...chosen(), splitWrites: f.splitWrites, setClock: f.setClock,
            stop: f.stop, warmRestart: f.warmRestart, coldRestart: f.coldRestart }), { loading: write.busy, prependIcon: icons.run, disabled: !(some || self) }),
          write.busy ? button('Stop, and put the values back', write.stop, { prependIcon: icons.stop }) : null]),
          waits(write), write.error && !(write.result && write.result.candidates) ? problem(write) : null,
          Report(write.result && write.result.report),
          write.files.length ? hint('The program also keeps this report on the computer, in the directory reports of its state.', { class: 'hint mt-3' }) : null,
          after(write, { 'probe-write.json': 'Save report' })])]);
  }
};
