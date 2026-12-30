// Simulated CPUs on this computer, and the servers of the configurations that the start of the program named.

import { area, button, c, caution, commandLine, empty, field, hint, more, number, pane, primary, problem, select, state, tabs, task, tick,
  view, words } from '../kit.js';
import { ask, cancel, run } from '../api.js';
import { icons } from '../icons.js';
import { readFacts } from '../link.js';
import { fileButton, fileField } from '../pickers.js';
import { ready } from '../sites.js';
import { TABS, newCpu, open, say, store, tab } from '../store.js';
import { entry } from '../values.js';

const { h, reactive, onMounted, onUnmounted } = Vue;
const f = reactive({
  sim: { bind: '127.0.0.1', port: 1102, blocks: '1=256', values: 'DB1.DBW0:INT=7\nDB1.DBD4:REAL=0.5', from: null, allowWrites: false, allowControl: false, duration: '24h' },
  plus: { bind: '127.0.0.1', port: 1103, variables: 'Tank.level:REAL=12.5\nTank.count:INT=0', from: null, allowWrites: false, allowControl: false, weakestSecurity: '',
    noTls: false, duration: '24h' },
  serve: { config: 0, watchConfig: false, metrics: '', metricsAllowFrom: '', duration: '' }
});
const logs = reactive({});
const SERVERS = ['sim', 'plus-sim', 'serve'];
const KINDS = { sim: 'CPU by address', 'plus-sim': 'CPU by name', serve: 'Configuration' };
const local = (a) => a === 'localhost' || a === '::1' || a.startsWith('127.');
const check = task();
const failure = reactive({ sim: null, 'plus-sim': null, serve: null });

export const servers = () => Object.values(store.jobs).filter((j) => SERVERS.includes(j.operation)).reverse();
const running = (j) => j.state === 'running';

async function start(operation, args) {
  failure[operation] = null;
  // The operation lasts: only a start that fails comes back here.
  const r = await run(operation, args);
  if (r.code !== 0 && !r.cancelled) {
    failure[operation] = { error: r.error || 'the simulated CPU stopped', code: r.code, hints: r.hints };
  }
}

/** A line of a simulated CPU, without the advice for a terminal. */
const said = (line) => line.replace(/[;,]? ?Ctrl\+C stops\.?/, '');
const readLog = async (j) => { logs[j.job] = (await ask('/api/jobs/' + j.job + '/log')).lines || []; return logs[j.job].join('\n'); };

/** Where a simulated CPU listens, and its certificate, from what it prints. */
function place(text) {
  const at = text.match(/serving (?:[0-9]+ value\(s\) )?on \/?(\S*?):([0-9]+)/);
  const certificate = text.match(/certificate ([0-9a-f]{64})/);
  return at ? { host: at[1], port: Number(at[2]), certificate: certificate ? certificate[1] : null } : null;
}

/** Adds the simulated CPU to the CPUs of the page, and opens it. */
async function show(j, entries) {
  const p = place((logs[j.job] || []).join('\n'));
  if (!p) {
    say('The simulated CPU did not say where it listens yet.', true);
    return;
  }
  if (!await ready()) {
    return;
  }
  const link = { port: p.port, ...(p.certificate ? { certificate: p.certificate } : { slot: 1 }) };
  let cpu = store.cpus.find((x) => x.name === '127.0.0.1' && x.link.port === p.port);
  if (!cpu) {
    store.cpus.push(newCpu('127.0.0.1', link, { entries: entries || [] }));
    cpu = store.cpus[store.cpus.length - 1];
  }
  open(cpu, entries ? 'values' : 'overview');
  readFacts(cpu);
}

/**
 * One press for a first try: a simulated CPU with a few values, on a free port of this computer. It refuses every write, unless the
 * person chose otherwise.
 */
export async function demo(writes) {
  const before = new Set(servers().map((j) => j.job));
  start('sim', { bind: '127.0.0.1', port: 0, duration: '24h', blocks: ['1=256'], values: ['DB1.DBW0:INT=7', 'DB1.DBD4:REAL=12.5', 'DB1.DBX8.0=true'],
    allowWrites: Boolean(writes) });
  for (let i = 0; i < 50; i++) {
    await new Promise((done) => { setTimeout(done, 200); });
    const j = servers().find((x) => !before.has(x.job));
    if (j && running(j) && place(await readLog(j))) {
      // No name here: a name of a value is one of the site profile, and this CPU is in none.
      show(j, ['DB1.DBW0:INT', 'DB1.DBD4:REAL', 'DB1.DBX8.0'].map((a) => entry({ address: a })));
      return;
    }
    if (failure.sim) {
      break;
    }
  }
  say((failure.sim && failure.sim.error) || 'The simulated CPU did not start. Look at Simulate.', true);
}

const net = (m) => more([h('div', { class: 'fields' }, [field('Address of this computer', m, 'bind', { term: 'bind' }),
  field('Longest time', m, 'duration', { hint: 'For example 8h. It stops by itself after it' })]),
!local(m.bind) ? caution('Other computers of the network can connect to this address.') : null,
tick('Clients may set the clock, stop and start', m, 'allowControl')]);
const rights = (m) => tick('Clients may write', m, 'allowWrites', { term: 'allowWrites' });
const args = (m, extra) => ({ bind: m.bind, port: number(m.port), duration: m.duration, from: m.from, allowWrites: m.allowWrites, allowControl: m.allowControl, ...extra });
const port = (m) => field('Port', m, 'port', { type: 'number', min: 0, max: 65535, hint: '0 takes a free one', class: 'field' });
const from = (m, text) => h('div', { class: 'row top' }, [fileField(text, m, 'from', /\.json$/, { clearable: true, class: 'field', hint: 'Of a CPU of this page, or a file of yours' }),
  fileButton(m, 'from', '.json')]);

const Running = () => {
  const list = servers();
  return list.length ? pane('On this computer now', null, list.map((j) => {
    const p = place((logs[j.job] || []).join('\n'));
    return h('div', { key: j.job, class: 'server' }, [
      h('div', { class: 'row' }, [h('h3', {}, [KINDS[j.operation], p ? [' on ', h('span', { class: 'mono' }, p.host + ':' + p.port)] : null]),
        running(j) ? state('ok', 'runs') : j.code && j.state === 'done' ? state('error', 'failed') : state('quiet', j.state === 'waiting' ? 'waits' : 'stopped'), c('VSpacer'),
        // The button comes when the simulated CPU said where it listens: before that, nothing can open it.
        running(j) && p && j.operation !== 'serve' ? button('Open as a CPU', () => show(j), { size: 'small', prependIcon: icons.right }) : null,
        running(j) ? button('Stop', () => cancel({ job: j.job }), { size: 'small', prependIcon: icons.stop }) : null]),
      h('details', { class: 'more' }, [h('summary', {}, 'What it prints'), h('pre', { class: 'log device' }, (logs[j.job] || []).slice(-50).map(said).join('\n') || ' ')]),
      commandLine(j.command)]);
  })) : null;
};

const ByAddress = () => pane('A CPU by address', 'Data blocks, markers, inputs, outputs, timers and counters, as an S7-300 has them. This computer only.', [
  h('div', { class: 'stack' }, [port(f.sim),
    area('Data blocks', f.sim, 'blocks', { class: 'field-wide mono-field', hint: 'NUMBER=SIZE in octets, one on each line. For example 1=256', disabled: Boolean(f.sim.from) }),
    area('Values at the start', f.sim, 'values', { class: 'field-wide mono-field', hint: 'ADDRESS=VALUE, one on each line. For example DB1.DBD4:REAL=0.5' }),
    from(f.sim, 'Or start with the values of a snapshot'), rights(f.sim)]),
  net(f.sim),
  failure.sim ? problem(failure.sim) : null,
  h('div', { class: 'row mt-3' }, primary('Start', () => start('sim', args(f.sim, { blocks: f.sim.from ? [] : words(f.sim.blocks), values: words(f.sim.values) })),
    { prependIcon: icons.run }))]);

const ByName = () => pane('A CPU by name', 'Variables with their names, over TLS, as an S7-1500 has them. This computer only.', [
  h('div', { class: 'stack' }, [port(f.plus),
    area('Variables', f.plus, 'variables', { class: 'field-wide mono-field', disabled: Boolean(f.plus.from),
      hint: 'NAME:TYPE=VALUE, one on each line. For example Tank.level:REAL=12.5, or Tank.counts:INT[3]=1 2 3' }),
    from(f.plus, 'Or start with the variables of a snapshot'), rights(f.plus)]),
  net(f.plus),
  more([select('Weakest protection of a session', f.plus, 'weakestSecurity', [{ title: 'TLS (default)', value: '' }, { title: 'Session key, without TLS', value: 'session-key' },
    { title: 'None', value: 'none' }], { class: 'field', term: 'weakestSecurity' }),
  f.plus.weakestSecurity ? tick('Refuse TLS, as old firmware does', f.plus, 'noTls') : null], 'Old firmware'),
  failure['plus-sim'] ? problem(failure['plus-sim']) : null,
  h('div', { class: 'row mt-3' }, primary('Start', () => start('plus-sim', args(f.plus, { variables: f.plus.from ? [] : words(f.plus.variables),
    weakestSecurity: f.plus.weakestSecurity, noTls: Boolean(f.plus.weakestSecurity) && f.plus.noTls })), { prependIcon: icons.run }))]);

const Config = () => pane('A prepared configuration', 'A simulated CPU whose values come from files, from HTTP or from generators. This computer only.',
  store.info.configs.length ? [
    h('div', { class: 'stack' }, select('Configuration', f.serve, 'config', store.info.configs.map((n, i) => ({ title: n, value: i })), { class: 'field' })),
    more([h('div', { class: 'fields' }, [field('Longest time', f.serve, 'duration', { hint: 'Empty: until Stop' }),
      field('Metrics on', f.serve, 'metrics', { hint: 'ADDRESS:PORT, for example 127.0.0.1:9464', term: 'metrics' }),
      field('Who may read the metrics', f.serve, 'metricsAllowFrom', { hint: 'For example 192.0.2.0/24' })]),
    tick('Load the file again when it changes', f.serve, 'watchConfig', { term: 'watchConfig' })]),
    check.error && !check.result ? problem(check) : null, failure.serve ? problem(failure.serve) : null,
    check.result ? h('p', { class: 'mt-3', role: 'status' }, state(check.result.failedSources.length ? 'warning' : 'ok', check.result.values
      + (check.result.values === 1 ? ' value' : ' values') + ', writes ' + (check.result.writes ? 'allowed for some clients' : 'refused')
      + (check.result.failedSources.length ? '. Failed sources: ' + check.result.failedSources.join(', ') + '.' : '. Each source answers.'))) : null,
    h('div', { class: 'row mt-3' }, [primary('Start', () => start('serve', { ...f.serve, metricsAllowFrom: words(f.serve.metricsAllowFrom) }), { prependIcon: icons.run }),
      button('Check', () => check.go('serve-check', { config: f.serve.config }), { loading: check.busy })])]
    : [empty('No configuration', 'For your safety, the page runs only the configurations that the start of the program named. Stop the program, and start it with each file.'),
      commandLine('s7 ui --serve-config FILE')]);

export const Simulate = {
  setup() {
    const poll = () => servers().slice(0, 8).forEach(readLog);
    const timer = setInterval(poll, 1000);
    onMounted(poll);
    onUnmounted(() => clearInterval(timer));
    return () => {
      const at = store.route.tab;
      return view('Simulate', 'Simulated CPUs on this computer, to try the page and your own programs without an installation.', null, [
        Running(),
        tabs(at, TABS.simulate.map(([id, text]) => [id, text, id === 'config' ? store.info.configs.length : 0]), tab),
        h('div', { role: 'tabpanel', key: at }, [at === 'address' ? ByAddress() : at === 'name' ? ByName() : Config(),
          hint('A simulated CPU refuses every write and every stop until you permit them. It ends with the program.', { class: 'hint mt-2' })])]);
    };
  }
};
