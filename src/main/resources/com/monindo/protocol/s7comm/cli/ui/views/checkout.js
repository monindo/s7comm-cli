// The checks of the site and of several CPUs: the setup of this computer, and a plan with test writes that go back.

import { after, button, caution, change, commandLine, copy, device, hint, locked, mark, more, pane, plain, primary, problem, progress, state, table, tabs, task,
  tick, view } from '../kit.js';
import { advice } from '../help.js';
import { icons } from '../icons.js';
import { fileButton, fileField } from '../pickers.js';
import { TABS, store, tab } from '../store.js';

const { h, reactive } = Vue;
const f = reactive({ plan: null, uncheckedProgram: false });
const checkout = task();
const RESULT = { pass: ['ok', 'passed'], fail: ['error', 'failed'], error: ['warning', 'error'] };

const EXAMPLE = JSON.stringify({ schema: 's7comm-checkout/1', title: 'Press 1', steps: [
  { name: 'idle', cpu: 'press', read: 'DB1.DBX0.0', equals: false },
  { name: 'start command', cpu: 'press', write: 'DB1.DBX0.1', value: true, read: 'DB1.DBX0.0', equals: true, within: '5s' },
  { name: 'level', cpu: 'tank', byName: true, read: 'Tank.level', min: 10, max: 20 }] }, null, 2);

const doctor = task();

const Setup = () => {
  const d = doctor;
  const checks = d.result ? d.result.checks.filter((x) => x.check !== 'changes') : [];
  const good = checks.filter((x) => x.ok).length;
  return pane('Check the setup', 'Checks the program, its directories, the site profile and the way to each CPU of the profile. Reads only.', [
    h('div', { class: 'row' }, primary('Check the setup', () => d.go('doctor', {}), { prependIcon: icons.run, loading: d.busy })),
    d.busy ? progress('Opening one connection to each CPU…') : null,
    d.error && !d.result ? problem(d) : null,
    d.result ? [h('p', { class: 'my-3' }, state(good === checks.length ? 'ok' : 'warning', good + ' of ' + checks.length + ' checks passed.')),
      table(['Check', 'Result', 'Detail'], checks.map((x) => [device(x.check), state(x.ok ? 'ok' : 'error', x.ok ? 'passed' : 'failed'),
        h('div', {}, [h('span', { class: 'wrap device' }, x.detail), x.ok ? null : advice({ hints: x.hints, error: x.detail, code: x.class === 'TIMEOUT' ? 3 : 4 }, 'checks/setup')
          .map((a, i) => h('p', { key: i, class: 'hint' }, a))])]))] : null,
    after(d)], mark(d, 'doctor'));
};

const Plan = () => {
  const r = checkout.result;
  const job = store.jobs[checkout.job];
  return [
    h('p', { class: 'lead mb-3' }, 'Runs a plan of checks over your CPUs, with test writes that go back, and makes a report. It changes the CPUs.'),
      pane('The plan', 'A plan is a file that you write: each step reads a value, or writes a test value and compares. The page asks one time for all the writes.', [
        store.info.readOnly ? locked() : [
          caution('A test write moves real equipment. Make sure that nobody is near it, and that the process permits the write.'),
          h('div', { class: 'row top mt-3' }, [fileField('Plan', f, 'plan', /\.json$/, { class: 'field', noDataText: 'No file yet: upload a plan' }), fileButton(f, 'plan', '.json')]),
          more(tick('Write by name also when the CPU cannot check its program', f, 'uncheckedProgram', { term: 'uncheckedProgram' })),
          h('div', { class: 'row mt-3' }, [change('Run…', () => checkout.go('checkout', { plan: f.plan, uncheckedProgram: f.uncheckedProgram }), { disabled: !f.plan,
            loading: checkout.busy, prependIcon: icons.run }),
          checkout.busy ? button('Stop, and put the value back', checkout.stop, { prependIcon: icons.stop }) : null])],
        checkout.busy ? progress(job && job.asking ? 'Waits for your answer.' : 'The plan runs…') : null,
        checkout.error && !r ? problem(checkout) : null,
        r ? [h('p', { class: 'my-3' }, state(r.failed ? 'error' : 'ok', [device(r.title), ': ' + r.passed + ' of ' + (r.passed + r.failed) + ' steps passed.'])),
          table(['Step', 'Result', 'Detail', 'Seconds '], r.steps.map((s) => [device(s.step), state(...RESULT[s.result]),
            h('span', { class: 'wrap device' }, s.detail), plain(s.seconds)])),
          r.failed ? hint('After a run that was stopped, Undo in Changes takes back each value that the plan left changed.', { class: 'hint mt-2' }) : null] : null,
        after(checkout, { 'checkout.md': 'Save report', 'checkout.xml': 'Save JUnit' })], mark(checkout, 'checkout')),
      pane('Write a plan', 'The names of the CPUs are those of the site profile. By name, the profile needs the certificate of the CPU.', [
        h('pre', { class: 'log' }, EXAMPLE),
        h('div', { class: 'row mt-2' }, button('Copy the example', () => copy(EXAMPLE), { prependIcon: icons.copy })),
        hint('A step has read, write, or both. A read needs equals, min or max. A step puts its value back, unless it says "restore": false.', { class: 'hint mt-2' }),
        commandLine('s7 checkout plan.json --site NAME --dry-run')])];
};

export const SiteChecks = {
  setup: () => () => {
    const at = store.route.tab;
    return view('Checks', 'Checks of the site and of several CPUs. The checks of one CPU are in its tab Checks.', null, [
      tabs(at, TABS.checks, tab), h('div', { role: 'tabpanel', key: at }, at === 'setup' ? Setup() : Plan())]);
  }
};
