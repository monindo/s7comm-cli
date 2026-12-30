// The page of the program: the frame, the themes, the navigation, the help, the search and the questions.

import { begin, age, c, brand, button, commandLine, device, downloads, first, hint, icon, items, note, noted, plain, problem, stamp, state, tick } from './kit.js';
import { CHANGES, actionOf, ask, cancel, decline, follow, followSite, remember, wasDeclined } from './api.js';
import { KEYS, TERMS, advice, seen, topic } from './help.js';
import { icons } from './icons.js';
import { LinkDialog, chips, connect, openAt, target, where as place } from './link.js';
import { Choose, Ending, SiteButton, SiteDialog, arrived, askQuit, found as foundSites, loadSites, readProfile, saveSite, trustKnown } from './sites.js';
import { TABS, arrive, go, keyOf, kept, newCpu, open, say, store } from './store.js';
import { WriteDialog, label, where } from './values.js';
import { Changes } from './views/changes.js';
import { SiteChecks } from './views/checkout.js';
import { Compare } from './views/compare.js';
import { Cpu } from './views/cpu.js';
import { Settings } from './views/settings.js';
import { Simulate } from './views/simulate.js';
import { Site } from './views/site.js';
import { Watch } from './views/watch.js';

const { createApp, h, computed, reactive, ref, watch, nextTick, onUnmounted } = Vue;
// Under these widths the rail folds, and the help opens over the content.
const NARROW = 960;
const ROOMY = 1280;
const MAC = /Mac|iPhone|iPad/.test(navigator.platform || '');

// The rail: what the person works on, not the commands of the program.
const RAIL = [
  ['Operate', [{ id: 'site', title: 'Site', icon: 'site' }, { id: 'device', title: 'CPU', icon: 'cpus' }, { id: 'watch', title: 'Watch', icon: 'watch' }]],
  ['Engineer', [{ id: 'checks', title: 'Checks', icon: 'checks' }, { id: 'compare', title: 'Compare', icon: 'compare' }]],
  ['This computer', [{ id: 'simulate', title: 'Simulate', icon: 'simulate' }, { id: 'changes', title: 'Changes', icon: 'changes' },
    { id: 'settings', title: 'Settings', icon: 'settings' }]]];
const SHOWS = { site: Site, device: Cpu, watch: Watch, checks: SiteChecks, compare: Compare, simulate: Simulate, changes: Changes, settings: Settings };

// Activity: what the page asked the program to do, in the words of the person.

/** Each task: its words, then the view and the tab that show its result. */
const TASKS = { site: ['Read the site profiles', 'settings', 'profiles'], version: ['Read the version', 'settings', 'about'], describe: ['Read the commands', 'settings', 'terminal'],
  completion: ['Make the completion script', 'settings', 'terminal'], doctor: ['Check the setup', 'checks', 'setup'], survey: ['Make the site report', 'site', 'report'],
  info: ['Read the CPU by address', 'device', 'overview'], 'plus-info': ['Read the CPU by name', 'device', 'overview'], slots: ['Find the slot', 'device', 'overview'],
  clock: ['Read the clock', 'device', 'overview'], 'clock-set': ['Set the clock', 'device', 'overview'], cpu: ['Stop or start the CPU', 'device', 'overview'],
  'plus-cpu': ['Stop or start the CPU', 'device', 'overview'], 'plus-certificate': ['Read the certificate', 'device', 'values'], read: ['Read values', 'device', 'values'],
  'plus-read': ['Read values by name', 'device', 'values'], watch: ['Live values', 'device', 'values'], 'plus-watch': ['Live values by name', 'device', 'values'],
  write: ['Write a value', 'device', 'values'], 'plus-write': ['Write a value by name', 'device', 'values'], 'plus-browse': ['Browse the names', 'device', 'values'],
  'plus-symbols': ['Read the names', 'device', 'values'], blocks: ['List the blocks', 'device', 'program'], upload: ['Save a block', 'device', 'program'],
  probe: ['Check everything that reads', 'device', 'checks'], 'probe-write': ['Check the writes', 'device', 'checks'], checkout: ['Run a checkout plan', 'checks', 'plan'],
  snapshot: ['Take a snapshot', 'compare', 'snapshots'], 'plus-snapshot': ['Take a snapshot by name', 'compare', 'snapshots'], diff: ['Compare two snapshots', 'compare', 'snapshots'],
  'diff-live': ['Compare with the CPU now', 'compare', 'snapshots'], 'plus-diff': ['Compare with the CPU now', 'compare', 'snapshots'], audit: ['Read the changes', 'changes', ''],
  undo: ['Undo changes', 'changes', ''], sim: ['Simulated CPU by address', 'simulate', 'address'], 'plus-sim': ['Simulated CPU by name', 'simulate', 'name'],
  serve: ['Serve a configuration', 'simulate', 'config'], 'serve-check': ['Check a configuration', 'simulate', 'config'], 'skills-list': ['Read the skills', 'settings', 'agent'],
  'skills-show': ['Read a skill', 'settings', 'agent'], 'skills-install': ['Install skills', 'settings', 'agent'], 'skills-update': ['Update skills', 'settings', 'agent'],
  'skills-remove': ['Remove skills', 'settings', 'agent'], 'site-add': ['Make a site profile', 'settings', 'profiles'], 'site-set': ['Change a site profile', 'settings', 'profiles'],
  'site-use': ['Set the site of each start', 'settings', 'session'], 'site-remove': ['Delete a site profile', 'settings', 'profiles'] };
/** The views that work on CPUs: before the choice of a site, the chooser takes their place. */
const ON_SITE = ['site', 'device', 'watch', 'checks', 'compare'];
const choosing = () => !store.info.chosen && ON_SITE.includes(store.route.view);
/** Where the person is, for the help. */
const here = () => (choosing() ? { view: 'site', tab: 'choose' } : store.route);
const says = (j) => (TASKS[j.operation] || [j.operation])[0];
const active = (j) => j.state === 'running' || j.state === 'waiting';
const asks = (j) => Boolean(j.asking) || j.planned === 'asks';
/** Whether a person can stop it: a change that is on its way goes on. */
const stops = (j) => active(j) && !j.stops && !(j.state === 'running' && j.sends);

function outcome(j) {
  return asks(j) ? ['warning', 'asks you'] : j.state === 'waiting' ? ['quiet', 'waits'] : j.state === 'running' ? ['busy', j.stops ? 'stops' : 'runs'] : j.state === 'cancelled' ? ['quiet', 'stopped']
    : j.planned === 'dropped' || wasDeclined(j.job) ? ['quiet', 'not sent'] : j.planned || j.code === 0 ? ['ok', 'ended'] : j.code === 6 ? ['warning', 'in part'] : ['error', 'failed'];
}

/** Goes to the place of the result of a task. */
function show(j) {
  const [, view, tab] = TASKS[j.operation];
  const cpu = j.cpu && (store.cpus.find((x) => x.name === j.cpu && String(x.link.port || '') === (j.port || '')) || store.cpus.find((x) => x.name === j.cpu));
  store.showJobs = false;
  go(view === 'device' && !cpu && !store.route.cpu ? 'site' : view, view === 'device' && !cpu && !store.route.cpu ? '' : tab, cpu);
}

const Log = {
  props: { job: Object },
  setup(props) {
    const lines = ref(null);
    const load = async (e) => { if (e.target.open) { lines.value = (await ask('/api/jobs/' + props.job.job + '/log')).lines || []; } };
    return () => h('details', { class: 'more', onToggle: load }, [h('summary', {}, 'Log'),
      h('pre', { class: 'log device' }, lines.value && lines.value.length ? lines.value.join('\n') : 'No line.')]);
  }
};

const Activity = {
  setup() {
    const f = reactive({ all: false });
    const now = ref(Date.now());
    const clock = setInterval(() => { now.value = Date.now(); }, 1000);
    onUnmounted(() => clearInterval(clock));
    return () => {
      const jobs = Object.values(store.jobs).reverse();
      // The plan of a write is a row while it asks. After that, its send is the row.
      const shown = f.all ? jobs : jobs.filter((j) => active(j) || asks(j) || (!j.planned && (j.code || j.sends || CHANGES.includes(j.operation) || (j.files || []).length)));
      const some = jobs.filter(stops);
      return h('div', { class: 'drawer', 'data-activity': '' }, [
        h('div', { class: 'd-flex align-center mb-1' }, [h('h2', { class: 'grow' }, 'Activity'),
          some.length > 1 ? button('Stop all', () => some.forEach((j) => cancel({ job: j.job })), { size: 'small', prependIcon: icons.stop }) : null,
          c('VBtn', { icon: icons.close, size: 'small', variant: 'text', 'aria-label': 'Close the activity', onClick: () => { store.showJobs = false; } })]),
        tick('Show the short reads too', f, 'all'),
        shown.length ? null : h('p', { class: 'hint mt-2' }, 'No task yet. A task that takes time, and each change, shows here.'),
        shown.map((j) => h('div', { key: j.job, class: 'job', 'data-operation': j.operation, 'data-state': j.state, 'data-code': j.code === null ? undefined : String(j.code) }, [
          h('div', { class: 'd-flex align-center ga-2' }, [h('span', { class: 'strong cut grow' }, [says(j), j.cpu ? [' · ', device(j.cpu)] : null]), state(...outcome(j))]),
          h('div', { class: 'row' }, [h('span', { class: 'hint grow' }, j.ended ? 'ended ' + age(Date.parse(j.ended), now.value) : j.started ? 'started ' + age(Date.parse(j.started), now.value) : '', j.site ? ' · site ' + j.site : ''),
            stops(j) ? c('VBtn', { size: 'small', variant: 'text', 'aria-label': 'Stop: ' + says(j), onClick: () => cancel({ job: j.job }) }, 'Stop') : null,
            TASKS[j.operation] && (j.site || null) === (store.info.site || null) ? c('VBtn', { size: 'small', variant: 'text', 'aria-label': 'Show: ' + says(j), onClick: () => show(j) }, 'Show') : null]),
          j.error && !wasDeclined(j.job) ? h('p', { class: 'hint wrap device' }, j.error) : null,
          downloads(j.files || [], null, j.job), h('div', { class: 'folds' }, [commandLine(j.command), h(Log, { job: j })])]))]);
    };
  }
};

// The help of the place where the person is.

const part = (title, children) => h('section', { class: 'help-part' }, [h('h3', {}, title), children]);
const list = (texts) => h('ul', {}, texts.map((t, i) => h('li', { key: i }, t)));

const Help = {
  setup: () => () => {
    const [key, t] = topic(here());
    // The head tells where the person is: the view, then its tab.
    const { view, tab } = here();
    const head = [RAIL.flatMap(([, views]) => views).find((v) => v.id === view), (TABS[view] || []).find(([id]) => id === tab)];
    return h('div', { class: 'drawer help', 'data-help': key }, [
      h('div', { class: 'd-flex align-start ga-2' }, [h('div', { class: 'grow' }, [h('p', { class: 'hint' }, 'Help'),
        h('h2', {}, [tab === 'choose' || !head[0] ? t.title : head[0].title, head[1] ? ' · ' + head[1][1] : ''])]),
        c('VBtn', { icon: icons.close, size: 'small', variant: 'text', 'aria-label': 'Close the help', onClick: () => help(false) })]),
      store.term ? h('div', { class: 'help-term mt-3' }, note(TERMS[store.term])) : null,
      part('What you see', list(t.see)),
      part('What you can do', h('dl', { class: 'help-actions' }, t.can.flatMap(([what, effect, note], i) => [
        h('dt', { key: 'a' + i }, [h('b', {}, what), h('span', { class: ['effect', effect.startsWith('changes') ? 'effect-change' : ''] }, effect)]),
        h('dd', { key: 'b' + i }, note)]))),
      store.info.readOnly ? h('p', { class: 'hint' }, 'No change from this page: ' + store.info.readOnly + '.') : null,
      part('Good to know', list(t.know)),
      t.fails.length ? part('When it fails', h('ul', {}, t.fails.map((x, i) => h('li', { key: i }, [h('b', {}, seen(x) + '. '), advice(x, key).join(' ')])))) : null,
      part('Keys', h('dl', { class: 'keys' }, KEYS.flatMap(([k, text]) => [h('dt', { key: k }, h('kbd', {}, MAC ? k.replace('Ctrl+', '⌘') : k)), h('dd', { key: k + 't' }, text)]))),
      h('p', { class: 'hint mt-4' }, 'An (i) beside a word explains it.')]);
  }
};

function help(on, term) {
  store.term = term || null;
  store.showHelp = on;
  remember('help', on);
}

// The search: a CPU, a value, a place of the page, an action or a term.

function everything(theme) {
  const all = [...store.cpus].map((cpu) => ({ kind: 'CPU', icon: 'cpus', title: cpu.name, note: place(cpu), go: () => open(cpu) }));
  const at = store.route.cpu;
  for (const [, views] of RAIL) {
    for (const v of views) {
      if (v.id === 'device' && !at) {
        continue;
      }
      const name = v.id === 'device' ? at.name : v.title;
      all.push({ kind: 'View', icon: v.icon, title: name, note: '', go: () => go(v.id) });
      TABS[v.id].forEach(([id, text]) => all.push({ kind: 'View', icon: v.icon, title: name + ' › ' + text, note: '', go: () => go(v.id, id) }));
    }
  }
  all.push(...foundSites());
  // Two ways of one task are one row: they have one place.
  const seenTasks = new Set();
  Object.values(TASKS).filter(([, view]) => view !== 'device' || at).forEach(([title, view, tab]) => {
    if (!seenTasks.has(title)) {
      seenTasks.add(title);
      all.push({ kind: 'Task', icon: 'run', title: title, note: '', go: () => go(view, tab) });
    }
  });
  all.push({ kind: 'Action', icon: 'add', title: 'Add a CPU', note: '', go: () => connect(null) },
    { kind: 'Action', icon: 'site', title: 'Save as a site…', note: '', go: saveSite },
    { kind: 'Action', icon: 'power', title: 'Quit…', note: 'Stops the program', go: askQuit },
    { kind: 'Action', icon: 'jobs', title: 'Activity', note: '', go: () => { store.showJobs = true; } },
    { kind: 'Action', icon: 'help', title: 'Help for this view', note: '', go: () => help(true) },
    { kind: 'Action', icon: 'theme', title: 'Change between light and dark', note: '', go: theme });
  // The values of the open CPU come first.
  [...store.cpus].sort((a, b) => Number(b === at) - Number(a === at)).forEach((cpu) => cpu.entries.forEach((e) => all.push({ kind: 'Value of ' + cpu.name, icon: 'pulse', title: label(e),
    note: where(e) === label(e) ? '' : where(e), go: () => open(cpu, 'values', label(e)) })));
  Object.entries(TERMS).forEach(([key, [title, text]]) => all.push({ kind: 'Term', icon: 'info', title: title, note: text, go: () => help(true, key) }));
  return all;
}

const Search = {
  props: { theme: Function },
  setup(props) {
    const f = reactive({ text: '', at: 0 });
    const found = computed(() => {
      const parts = f.text.toLowerCase().split(/\s+/).filter(Boolean);
      const all = store.showSearch ? everything(props.theme) : [];
      const rows = (parts.length ? all.filter((r) => parts.every((p) => (r.title + ' ' + r.kind + ' ' + r.note).toLowerCase().includes(p)))
        : all.filter((r) => r.kind !== 'Term' && r.kind !== 'Task')).slice(0, 12);
      const to = rows.length ? null : target(f.text);
      return to ? [{ kind: 'CPU', icon: 'add', title: 'Open ' + f.text.trim(), note: 'Reads its identity and its state', go: () => openAt(to) }] : rows;
    });
    watch(() => store.showSearch, () => Object.assign(f, { text: '', at: 0 }));
    const take = (r) => {
      if (r) {
        store.showSearch = false;
        r.go();
      }
    };
    const key = (e) => {
      if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
        e.preventDefault();
        f.at = Math.max(0, Math.min(found.value.length - 1, f.at + (e.key === 'ArrowDown' ? 1 : -1)));
        nextTick(() => { const row = document.getElementById('found-' + f.at); if (row) { row.scrollIntoView({ block: 'nearest' }); } });
      } else if (e.key === 'Enter') {
        e.preventDefault();
        take(found.value[f.at]);
      }
    };
    return () => c('VDialog', { modelValue: store.showSearch, 'onUpdate:modelValue': (v) => { store.showSearch = v; }, maxWidth: 600, contentClass: 'search' },
      () => c('VCard', {}, () => [
        c('VTextField', { ...begin, label: 'Search', placeholder: 'A site, a CPU, a value, a view or a word of the help', persistentPlaceholder: true, variant: 'outlined',
          hideDetails: true, prependInnerIcon: icons.search, autocomplete: 'off', class: 'ma-3', modelValue: f.text, role: 'combobox', 'aria-expanded': 'true',
          'aria-controls': 'found', 'aria-activedescendant': found.value.length ? 'found-' + f.at : undefined,
          'onUpdate:modelValue': (v) => { f.text = v || ''; f.at = 0; }, onKeydown: key }),
        h('ul', { id: 'found', role: 'listbox', 'aria-label': 'Results', class: 'found' }, found.value.map((r, i) => h('li', { key: i, id: 'found-' + i, role: 'option',
          'aria-selected': i === f.at ? 'true' : 'false', class: ['found-row', i === f.at ? 'picked' : ''], onClick: () => take(r),
          onMousemove: () => { f.at = i; } }, [icon(r.icon, { size: 'small' }), h('span', { class: 'found-text' }, [h('span', { class: 'device' }, r.title),
          r.note ? h('span', { class: 'hint device' }, r.note) : null]), h('span', { class: 'hint text-no-wrap' }, r.kind)]))),
        found.value.length ? null : h('p', { class: 'lead px-4 pb-4' }, 'Nothing has this text.')]));
  }
};

const TITLES = { change: 'Write these values?', action: 'Do this to the CPU?', certificate: 'Do you trust this certificate?', files: 'Change these files?' };
const CONTROL = { stop: 'Stop this CPU?', start: 'Start this CPU?', warm: 'Restart this CPU?', cold: 'Restart this CPU, and delete its retentive data?' };

/** The title of a question: it names the action. */
function titleOf(j, q) {
  const many = q.items.length > 1;
  switch (j.operation) {
    case 'write': case 'plus-write': return many ? 'Write these values?' : 'Write this value?';
    case 'undo': return many ? 'Write these values back?' : 'Write this value back?';
    case 'clock-set': return 'Set the clock of this CPU?';
    case 'cpu': case 'plus-cpu': return CONTROL[actionOf(j.job)] || 'Change the state of this CPU?';
    case 'site-add': case 'site-set': case 'site-remove': return q.text;
    case 'probe-write': return q.kind === 'change' ? 'Write these test values?' : TITLES[q.kind];
    case 'checkout': return 'Run this plan?';
    default: return q.kind === 'change' && !many ? 'Write this value?' : TITLES[q.kind];
  }
}
const FILES = { 'site-add': 'Save', 'site-set': 'Save', 'site-use': 'Save', 'site-remove': 'Delete it' };
const YES = { change: 'Send', action: 'Send', certificate: 'Trust it for this run', files: 'Change them' };

/** The way back of the change of a question, in a few words. Undo, in Changes, writes values back: it starts no CPU and sets no clock. */
function wayBack(j) {
  const action = actionOf(j.job);
  switch (j.operation) {
    case 'cpu': case 'plus-cpu': return action === 'stop' ? 'Way back: start the CPU again.' : action ? 'No way back.'
      : 'After a stop, a start is the way back. A restart has none.';
    case 'clock-set': return 'No way back.';
    case 'undo': return 'A value that the CPU does not hold any more is not written. Way back: write the value again.';
    default: return 'Way back: Undo, in Changes.';
  }
}

/** The question of a command that runs: the person answers exactly this one. The dialog has no brand. */
const Ask = {
  setup() {
    const f = reactive({ name: '', error: null, busy: false });
    const job = computed(() => Object.values(store.jobs).find((j) => j.asking));
    watch(() => job.value && job.value.asking, () => { Object.assign(f, { name: '', error: null, busy: false }); });
    const answer = async (yes) => {
      f.busy = true;
      const id = job.value.job;
      const kind = job.value.question && job.value.question.kind;
      // A certificate that is not trusted stays a failure of the connection. Any other no is the choice of the person.
      const no = !yes && kind !== 'certificate';
      decline(id, no);
      const r = await ask('/api/answer', { job: id, question: job.value.asking, yes: yes, name: f.name.trim() });
      if (r.error) {
        decline(id, false);
        Object.assign(f, { error: r.error, busy: false });
      } else if (no) {
        say(kind === 'files' ? 'Nothing changed.' : 'Not sent.');
      }
    };
    return () => {
      const j = job.value;
      const q = j && j.question;
      const strong = q && q.name;
      return c('VDialog', { modelValue: Boolean(q), persistent: true, maxWidth: 720, scrollable: true, 'aria-label': q ? titleOf(j, q) : undefined },
        () => (q ? c('VCard', { 'data-confirm': j.operation }, () => [
        h('h2', { class: 'dialog-title' }, titleOf(j, q)),
        h('div', { class: 'dialog-body' }, [
          f.error ? problem(f.error) : null,
          // A plan or an undo has no CPU of its own: its changes have one.
          j.cpu || q.items.some((i) => i.cpu) ? h('p', { class: 'mb-3' }, ['CPU ', h('b', {}, device(j.cpu || [...new Set(q.items.map((i) => i.cpu).filter(Boolean))]
            .join(', '))), j.site ? [' · site ', h('b', {}, device(j.site))] : null]) : null,
          items(q),
          h('p', { class: 'hint mt-3' }, 'No answer in 5 minutes means no.'),
          ['change', 'action'].includes(q.kind) ? hint(wayBack(j)) : null,
          q.kind === 'certificate' ? h('p', { class: 'mt-3' }, 'Compare it with the project. The password goes to this CPU after a yes.') : null,
          j.command.includes('--unchecked-program') ? h('p', { class: 'caution mt-3', role: 'alert' }, [icon('warning', { color: 'warning', size: 'small' }),
            h('span', {}, 'The CPU does not check that its program is still the same.')]) : null,
          strong ? h('div', { class: 'mt-4' }, [h('p', { class: 'mb-2' }, ['Type ', h('b', {}, device(q.name)), ' to confirm.']),
            c('VTextField', { label: 'Name of the CPU', variant: 'outlined', hideDetails: true, autocomplete: 'off', class: 'field', modelValue: f.name,
              'onUpdate:modelValue': (v) => { f.name = v; } })]) : null]),
        h('div', { class: 'dialog-actions' }, [c('VBtn', { id: 'cancel', variant: 'text', disabled: f.busy, onClick: () => answer(false), ...first }, 'Cancel'),
          c('VBtn', { id: 'send', color: 'primary', variant: 'flat', loading: f.busy, disabled: Boolean(strong) && f.name.trim() !== q.name,
            onClick: () => answer(true) }, FILES[j.operation] || YES[q.kind])])]) : null));
    };
  }
};

/** A result that can leave a value or a CPU as nobody wants it. It stays until the person read it. */
const Attention = {
  props: { job: Object },
  setup(props) {
    const d = ref({ lines: [], rows: [] });
    const load = async () => {
      const j = props.job;
      const r = j.result ? await ask('/api/jobs/' + j.job + '/result') : {};
      const report = r.report || {};
      const failed = (r.steps || []).filter((x) => x.result === 'error');
      const agreed = j.operation === 'undo' && j.agreed ? j.agreed.items : [];
      const back = failed.filter((x) => x.notBack).map((x) => x.notBack);
      d.value = { lines: [...(report.alarms || []), ...failed.filter((x) => !x.notBack).map((x) => x.step + ': ' + x.detail)],
        rows: [...(report.notRestored || []).map((n) => [n.target, n.before, n.reason]), ...back.map((n) => [n.target, n.before, n.reason]),
          ...agreed.map((i) => [i.target || i.text, i.value, 'The program does not know whether the CPU has it: ' + (j.error || 'no result')])],
        cpus: [...new Set([j.cpu, ...back.map((n) => n.cpu), ...agreed.map((i) => i.cpu)].filter(Boolean))] };
    };
    load();
    return () => {
      const { lines, rows, cpus } = d.value;
      const who = (cpus || []).length ? [' on ', device(cpus.join(', '))] : null;
      return c('VAlert', { type: 'error', icon: icons.bad, variant: 'tonal', class: 'attention-alert', role: 'alert', 'data-attention': props.job.job }, () => [
        h('p', { class: 'strong' }, rows.length ? ['A value is not back', who] : [says(props.job), who, ' did not end well. Look at the CPU.']),
        rows.length ? [h('p', { class: 'my-2' }, 'Write these values yourself now.'), h('table', { class: 'plain' }, [h('thead', {}, h('tr', {}, ['Target', 'Value to write back', 'Why'].map((t) => h('th', { scope: 'col' }, t)))),
          h('tbody', {}, rows.map((r, i) => h('tr', { key: i }, [h('td', { class: 'mono' }, device(plain(r[0]))), h('td', { class: 'mono strong' }, device(plain(r[1]))), h('td', { class: 'wrap' }, device(plain(r[2])))])))])] : null,
        lines.length ? h('ul', { class: 'plain-list' }, lines.map((l) => h('li', { class: 'wrap device' }, l))) : null,
        lines.length || rows.length ? null : h('p', { class: 'wrap device' }, props.job.error || 'It gave no result: read what was sent in Changes.'),
        downloads(props.job.files || [], null, props.job.job),
        button('I read it', () => ask('/api/read', { job: props.job.job }), { class: 'mt-2', size: 'small' })]);
    };
  }
};

const typing = (e) => /^(INPUT|TEXTAREA|SELECT)$/.test(e.target.tagName) || e.target.isContentEditable;

const App = {
  setup() {
    const theme = Vuetify.useTheme();
    const display = Vuetify.useDisplay();
    const rail = ref(false);
    // The time on paper.
    const now = ref(stamp(new Date()));
    setInterval(() => { now.value = stamp(new Date()); }, 10000);
    const toggle = () => {
      const next = theme.global.name.value === 'light' ? 'dark' : 'light';
      theme.change(next);
      remember('theme', next);
    };
    // On paper the page is light, whatever the theme of the screen is.
    let screen = null;
    window.addEventListener('beforeprint', () => { screen = theme.global.name.value; theme.change('light'); });
    window.addEventListener('afterprint', () => { if (screen) { theme.change(screen); screen = null; } });
    // A window that gets narrow folds the rail: it opens again with its button only.
    watch(() => display.width.value >= NARROW, () => { rail.value = false; });
    const running = computed(() => Object.values(store.jobs).filter(active).length);
    const at = computed(() => (choosing() || (store.route.view === 'device' && !store.route.cpu) ? 'site' : store.route.view));
    watch([at, () => store.route.cpu], () => {
      const title = at.value === 'device' ? store.route.cpu.name : RAIL.flatMap(([, v]) => v).find((v) => v.id === at.value).title;
      document.title = title + ' · ' + store.brand.tool + ' · ' + store.brand.vendor;
    }, { immediate: true });
    watch(() => store.route.view + '/' + store.route.tab, () => { store.term = null; });
    watch(() => store.live.interval, (v) => remember('live', v));
    // The last place in a site: the person finds it at the next start.
    let later = null;
    watch(() => store.route, () => {
      clearTimeout(later);
      later = setTimeout(() => { if (store.info.saved && !store.loading && location.hash) { ask('/api/memory', { place: location.hash }); } }, 800);
    });
    window.addEventListener('keydown', (e) => {
      if ((e.ctrlKey || e.metaKey) && !e.altKey && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        store.showSearch = !store.showSearch;
      } else if (e.key === 'Escape' && !document.querySelector('.v-overlay--active') && (store.showJobs || (store.showHelp && display.width.value < ROOMY))) {
        // Where the focus is does not count: these panes lie over the content.
        if (store.showJobs) {
          store.showJobs = false;
        } else {
          help(false);
        }
      } else if (typing(e) || e.ctrlKey || e.metaKey || e.altKey || document.querySelector('.v-overlay--active.v-dialog')) {
        return;
      } else if (e.key === '?') {
        e.preventDefault();
        help(!store.showHelp);
      } else if (e.key === '/') {
        const filter = document.querySelector('main .filter input[type=text], main .add-value input[type=text]');
        e.preventDefault();
        if (filter) {
          filter.focus();
        } else {
          store.showSearch = true;
        }
      }
    });
    const item = (v) => {
      const cpu = v.id === 'device' ? store.route.cpu : null;
      return c('VListItem', { key: v.id, 'data-nav': v.id, active: v.id === at.value, color: 'primary', prependIcon: icons[v.icon], 'aria-current': v.id === at.value ? 'page' : undefined,
        onClick: () => { rail.value = false; go(v.id); } },
      { title: () => v.title, subtitle: cpu ? () => h('span', { class: 'cut d-block' }, device(cpu.name)) : undefined,
        append: v.id === 'watch' && store.cpus.some((x) => x.live) ? () => h('span', { class: 'live-dot', title: 'Live is on' }) : undefined });
    };
    return () => {
      if (store.ended) {
        return h('div', { class: 'stopped', role: 'status' }, [h('p', {}, brand(true)), h('p', {}, 's7 ui is stopped. You can close this tab.')]);
      }
      const wide = display.width.value >= NARROW;
      const roomy = display.width.value >= ROOMY;
      const cpu = store.route.cpu;
      return c('VApp', {}, () => [
        c('VAppBar', { flat: true, border: 'b', height: 48, density: 'default' }, () => [
          wide ? null : c('VBtn', { icon: icons.menu, size: 'small', 'aria-label': 'Show the views', onClick: () => { rail.value = !rail.value; } }),
          h('div', { class: 'wordmark' }, brand()),
          h(SiteButton),
          cpu ? c('VBtn', { variant: 'text', class: 'target', id: 'current', 'data-device': keyOf(cpu), onClick: () => open(cpu, at.value === 'device' ? store.route.tab : ''), title: 'Open this CPU' },
            () => [h('span', { class: 'cut' }, device(cpu.name)), chips(cpu)])
            : null,
          c('VSpacer'),
          // A narrow bar keeps only the lock that says no.
          wide || store.info.readOnly ? noted(store.info.readOnly ? ['read-only', 'No change from this page: ' + store.info.readOnly + '. Nothing in the page takes the lock away.']
            : ['changes ask first', 'Before each change, the page shows what it sends, and asks. Nothing goes to a CPU without your yes.'],
          (props) => h('button', { ...props, type: 'button', id: 'lock', class: 'chip chip-quiet lock', 'data-lock': store.info.readOnly ? 'read-only' : 'asks' }, [
            store.info.readOnly ? icon('lock', { size: 'x-small', color: 'warning' }) : icon('edit', { size: 'x-small' }),
            h('span', {}, store.info.readOnly ? 'read-only' : 'changes ask first')])) : null,
          c('VBtn', { variant: 'text', prependIcon: icons.jobs, id: 'activity', class: 'bar-button', 'aria-label': wide ? undefined : 'Activity', onClick: () => { store.showJobs = !store.showJobs; } },
            () => [h('span', { class: 'bar-word' }, 'Activity'), running.value ? h('span', { class: 'count badge', 'aria-label': running.value + ' running' }, String(running.value)) : null]),
          c('VBtn', { variant: 'text', prependIcon: icons.search, id: 'search', class: 'bar-button', title: 'Search', 'aria-label': wide ? undefined : 'Search', onClick: () => { store.showSearch = true; } },
            () => [h('span', { class: 'bar-word' }, 'Search'), h('kbd', { class: 'ml-2' }, MAC ? '⌘K' : 'Ctrl+K')]),
          c('VBtn', { icon: icons.help, id: 'help', size: 'small', 'aria-label': 'Help', 'aria-pressed': store.showHelp ? 'true' : 'false', active: store.showHelp, title: 'Help for this view (?)',
            onClick: () => help(!store.showHelp) }),
          c('VBtn', { icon: icons.theme, id: 'theme', size: 'small', 'aria-label': 'Change between light and dark', onClick: toggle }),
          c('VBtn', { icon: icons.power, id: 'quit', size: 'small', 'aria-label': 'Quit', title: 'Quit: stop the program', class: 'mr-2', onClick: askQuit })]),
        c('VNavigationDrawer', { width: 208, permanent: wide, temporary: !wide, modelValue: wide || rail.value,
          'onUpdate:modelValue': (v) => { rail.value = !wide && v; },
          tag: 'nav', 'aria-label': 'Views' }, {
          default: () => c('VList', { nav: true, density: 'compact', class: 'rail' }, () => RAIL.map(([title, views]) => [title,
            views.filter((v) => (v.id !== 'device' || cpu) && (store.info.chosen || v.id === 'site' || !ON_SITE.includes(v.id)))])
            .filter(([, views]) => views.length).map(([title, views]) => [c('VListSubheader', { key: title }, () => title), views.map(item)])),
          append: () => h('div', { class: 'rail-foot' }, [h('div', {}, [store.brand.vendor, ' ', store.brand.tool, ' ', store.info.version]),
            h('div', {}, store.brand.licence)]) }),
        c('VNavigationDrawer', { location: 'right', temporary: true, width: 420, modelValue: store.showJobs,
          'onUpdate:modelValue': (v) => { store.showJobs = v; }, tag: 'aside', 'aria-label': 'Activity' }, () => (store.showJobs ? h(Activity) : null)),
        c('VNavigationDrawer', { location: 'right', width: 340, permanent: roomy, temporary: !roomy, modelValue: store.showHelp,
          'onUpdate:modelValue': (v) => { if (!v) { help(false); } }, tag: 'aside', 'aria-label': 'Help' }, () => (store.showHelp ? h(Help) : null)),
        c('VMain', {}, () => h('div', { class: 'page', 'data-view': at.value, 'data-tab': here().tab || undefined }, [
          h('header', { class: 'print-head' }, [brand(), store.info.site ? h('span', {}, ['Site ', device(store.info.site)]) : null, cpu ? h('span', {}, ['CPU ', device(cpu.name)]) : null]),
          store.connected ? null : h('p', { class: 'offline', role: 'alert' }, state('error', 'No connection to the program. The values on this page are old. Look at its terminal: '
            + 'if it stopped, start it again and open the new address.')),
          Object.values(store.jobs).filter((j) => j.attention).map((j) => h(Attention, { job: j, key: j.job })),
          store.info.memory.invalid ? h('p', { class: 'offline', role: 'status' }, state('warning', ['The page could not read what it kept, ', h('span', { class: 'mono' }, store.info.memory.file), '. It starts without it.'])) : null,
          choosing() ? h(Choose) : h(SHOWS[at.value], { key: at.value }),
          // On paper the rail is not there: the foot of the sheet tells what printed it, and when.
          h('footer', { class: 'print-foot' }, [store.brand.vendor, ' ', store.brand.tool, ' ', store.info.version, ' · ', store.brand.licence, ' · ', now.value])])),
        h(LinkDialog), h(SiteDialog), h(Ending, { says: says }), h(Ask), h(WriteDialog), h(Search, { theme: toggle }),
        c('VSnackbar', { modelValue: Boolean(store.message), 'onUpdate:modelValue': () => { store.message = null; }, timeout: 6000,
          role: 'status' }, () => (store.message ? h('span', { class: 'd-flex align-center ga-2 wrap' }, [
          icon(store.message.bad ? 'bad' : 'good', { size: 'small' }), store.message.text]) : ''))
      ]);
    };
  }
};

/** The CPUs that the person named: those of the site profile, the one of the start, and those of this tab of the browser. */
async function site() {
  loadSites();
  await readProfile();
  let first = null;
  if (store.info.cpu) {
    const { cpu: name, ...link } = store.info.cpu;
    first = store.cpus.find((x) => x.name === name);
    if (first) {
      first.link = link;
    } else {
      store.cpus.unshift(newCpu(name, link, { added: false }));
      first = store.cpus[0];
    }
  }
  const same = (x) => store.cpus.some((y) => y.name === x.name && y.link.port === x.link.port);
  store.cpus.push(...kept().filter((x) => !same(x)));
  trustKnown();
  store.loading = false;
  const last = store.info.saved && (store.info.memory.recent || []).find((r) => r.site === store.info.site && r.place);
  // The page was started for one CPU: it opens. A site opens where the person left it.
  if (first && !location.hash) {
    open(first);
  } else {
    if (!location.hash && last) {
      history.replaceState(null, '', last.place);
    }
    arrive();
  }
}

async function main() {
  const get = async (path) => (await fetch(path, { credentials: 'same-origin' })).json();
  [store.brand, store.info] = await Promise.all([get('/brand.json'), get('/api/info')]);
  const { theme: chosen, help: helped, live } = store.info.memory;
  store.live.interval = live || store.live.interval;
  const dark = chosen && chosen !== 'system' ? chosen === 'dark' : window.matchMedia('(prefers-color-scheme: dark)').matches;
  store.showHelp = Boolean(helped);
  const themes = Object.fromEntries(Object.entries(store.brand.themes).map(([name, b]) => [name, { dark: name === 'dark',
    colors: { background: b.background, surface: b.surface, raised: b.raised, line: b.line, muted: b.muted, 'on-background': b.text, 'on-surface': b.text, primary: b.accent,
      'on-primary': b['on-accent'], secondary: b.muted, 'on-secondary': b.background, success: b.ok, warning: b.warning, error: b.error, info: b.accent },
    variables: { 'medium-emphasis-opacity': 0.76, 'border-color': b.line, 'border-opacity': 1 } }]));
  const arrow = { expand: icons.down, collapse: icons.up, dropdown: icons.down, clear: icons.close, close: icons.close, sortAsc: icons.up,
    sortDesc: icons.down, prev: icons.back, next: icons.right, success: icons.good, warning: icons.warning, error: icons.bad,
    info: icons.unknown, checkboxOn: icons.boxOn, checkboxOff: icons.boxOff, checkboxIndeterminate: icons.boxSome, radioOn: icons.radioOn, radioOff: icons.radioOff };
  const vuetify = Vuetify.createVuetify({
    theme: { defaultTheme: dark ? 'dark' : 'light', cspNonce: document.querySelector('meta[name=style-nonce]').content, themes: themes },
    icons: { aliases: arrow },
    defaults: { global: { density: 'compact' } }
  });
  createApp(App).use(vuetify).mount('#app');
  followSite(arrived);
  follow();
  await site();
}

main();
