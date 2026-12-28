// The page of the program: the frame, the themes, the navigation, the help, the search and the questions.

import { c, brand, button, commandLine, device, downloads, first, icon, items, plain, problem, state } from './kit.js';
import { actionOf, ask, cancel, decline, follow, run, wasDeclined } from './api.js';
import { KEYS, TERMS, advice, topic } from './help.js';
import { icons } from './icons.js';
import { LinkDialog, connect, health, where as place } from './link.js';
import { arrive, go, kept, newCpu, open, remember, say, store } from './store.js';
import { WriteDialog, entry, label, where } from './values.js';
import { Changes } from './views/changes.js';
import { Checkout } from './views/checkout.js';
import { Cpu } from './views/cpu.js';
import { Settings } from './views/settings.js';
import { Simulate } from './views/simulate.js';
import { Site } from './views/site.js';
import { Watch } from './views/watch.js';

const { createApp, h, computed, reactive, ref, watch, nextTick } = Vue;
const THEME = 'theme';
const HELP = 's7-ui-help';
const MAC = /Mac|iPhone|iPad/.test(navigator.platform || '');

// The rail: what the person works on, not the commands of the program.
const RAIL = [
  ['Operate', [{ id: 'site', title: 'Site', icon: 'site' }, { id: 'cpu', title: 'CPU', icon: 'cpus' }, { id: 'watch', title: 'Watch', icon: 'watch' }]],
  ['Engineer', [{ id: 'checkout', title: 'Checkout', icon: 'checkout' }]],
  ['This computer', [{ id: 'simulate', title: 'Simulate', icon: 'simulate' }, { id: 'changes', title: 'Changes', icon: 'changes' },
    { id: 'settings', title: 'Settings', icon: 'settings' }]]];
const SHOWS = { site: Site, cpu: Cpu, watch: Watch, checkout: Checkout, simulate: Simulate, changes: Changes, settings: Settings };
const TABS = { site: [['cpus', 'CPUs'], ['checkup', 'Check-up'], ['profile', 'Site profiles']],
  cpu: [['overview', 'Overview'], ['values', 'Values'], ['program', 'Program'], ['checks', 'Checks'], ['compare', 'Compare'], ['changes', 'Changes']],
  simulate: [['address', 'By address'], ['name', 'By name'], ['config', 'Configuration']],
  settings: [['agent', 'AI agents'], ['terminal', 'Command line'], ['about', 'About']] };

// Activity: what the page asked the program to do, in the words of the person.

const WHAT = { site: 'Read the site profile', version: 'Read the version', describe: 'Read the commands', completion: 'Make the completion script',
  doctor: 'Check-up of this computer', survey: 'Read all the CPUs', info: 'Read the CPU by address', read: 'Read values', blocks: 'List the blocks',
  slots: 'Find the slot', watch: 'Live values', upload: 'Save a block', snapshot: 'Take a snapshot', diff: 'Compare two snapshots',
  'diff-live': 'Compare with the CPU now', write: 'Write a value', clock: 'Read the clock', 'clock-set': 'Set the clock', cpu: 'Stop or start the CPU',
  audit: 'Read the changes', undo: 'Undo changes', checkout: 'Run a checkout plan', probe: 'Check everything that reads', 'probe-write': 'Check the writes',
  'plus-info': 'Read the CPU by name', 'plus-certificate': 'Read the certificate', 'plus-browse': 'Browse the names', 'plus-symbols': 'Read the names',
  'plus-read': 'Read values by name', 'plus-watch': 'Live values by name', 'plus-snapshot': 'Take a snapshot by name', 'plus-diff': 'Compare with the CPU now',
  'plus-write': 'Write a value by name', 'plus-cpu': 'Stop or start the CPU', sim: 'Simulated CPU by address', 'plus-sim': 'Simulated CPU by name',
  serve: 'Simulated CPU of a configuration', 'serve-check': 'Check a configuration', 'skills-list': 'Read the skills', 'skills-show': 'Read a skill',
  'skills-install': 'Install skills', 'skills-update': 'Update skills', 'skills-remove': 'Remove skills' };
const WORDS = { waiting: ['quiet', 'Waits'], running: ['busy', 'Runs'], cancelled: ['quiet', 'Stopped'] };
const active = (j) => j.state === 'running' || j.state === 'waiting';

function outcome(j) {
  return j.asking ? ['warning', 'Waits for your answer'] : j.state === 'done' ? j.plan ? ['quiet', 'Planned, not sent by itself'] : j.code === 0 ? ['ok', 'Ended well']
    : j.code === 6 ? ['warning', 'In part'] : wasDeclined(j.job) ? ['quiet', 'Not sent'] : ['error', 'Failed'] : WORDS[j.state];
}

const Activity = {
  setup() {
    const f = reactive({ all: false });
    return () => {
      const jobs = Object.values(store.jobs).reverse();
      const shown = f.all ? jobs : jobs.filter((j) => active(j) || j.code || j.sends || (j.files || []).length);
      return h('div', { class: 'drawer' }, [
        h('div', { class: 'd-flex align-center mb-1' }, [h('h2', { class: 'grow' }, 'Activity'),
          c('VBtn', { icon: icons.close, size: 'small', variant: 'text', 'aria-label': 'Close the activity', onClick: () => { store.showJobs = false; } })]),
        h('p', { class: 'lead mb-3' }, 'What the page asked the program to do. Each line has its command line.'),
        shown.length ? null : h('p', { class: 'hint' }, jobs.length ? 'Nothing runs, and nothing failed.' : 'Nothing ran yet.'),
        shown.map((j) => h('div', { key: j.job, class: 'job' }, [
          h('div', { class: 'd-flex align-center ga-2' }, [h('span', { class: 'strong cut grow' }, [WHAT[j.operation] || j.operation, j.cpu ? [' · ', device(j.cpu)] : null]),
            state(...outcome(j)),
            (j.state === 'running' && !j.sends) || j.state === 'waiting' ? c('VBtn', { icon: icons.stop, size: 'x-small', variant: 'text',
              'aria-label': 'Stop: ' + (WHAT[j.operation] || j.operation), onClick: () => cancel({ job: j.job }) }) : null]),
          j.error ? h('p', { class: 'hint wrap device' }, j.error) : null,
          downloads(j.files || []), commandLine(j.command)])),
        jobs.length > shown.length || f.all ? h('div', { class: 'row mt-3' }, button(f.all ? 'Show less' : 'Show all ' + jobs.length, () => { f.all = !f.all; },
          { size: 'small', variant: 'text' })) : null]);
    };
  }
};

// The help of the place where the person is.

const part = (title, children) => h('section', { class: 'help-part' }, [h('h3', {}, title), children]);
const list = (texts) => h('ul', {}, texts.map((t, i) => h('li', { key: i }, t)));

const Help = {
  setup: () => () => {
    const [key, t] = topic(store.route);
    const fails = [...new Set(t.fails.flatMap((f) => advice(f, key)))];
    // The head tells where the person is: the view, then its tab.
    const [view, tab] = key.split('/');
    const here = [RAIL.flatMap(([, views]) => views).find((v) => v.id === view), (TABS[view] || []).find(([id]) => id === tab)];
    return h('div', { class: 'drawer help' }, [
      h('div', { class: 'd-flex align-start ga-2' }, [h('div', { class: 'grow' }, [h('p', { class: 'hint' }, 'Help'),
        h('h2', {}, [here[0] ? here[0].title : t.title, here[1] ? ' · ' + here[1][1] : ''])]),
        c('VBtn', { icon: icons.close, size: 'small', variant: 'text', 'aria-label': 'Close the help', onClick: () => help(false) })]),
      part('What you see', list(t.see)),
      part('What you can do', h('dl', { class: 'help-actions' }, t.can.flatMap(([what, effect, note], i) => [
        h('dt', { key: 'a' + i }, [h('b', {}, what), h('span', { class: ['effect', effect.startsWith('changes') ? 'effect-change' : ''] }, effect)]),
        h('dd', { key: 'b' + i }, note)]))),
      store.info.readOnly ? h('p', { class: 'hint' }, 'No change from this page: ' + store.info.readOnly + '.') : null,
      part('Good to know', list(t.know)),
      fails.length ? part('When it fails', list(fails)) : null,
      part('Keys', h('dl', { class: 'keys' }, KEYS.flatMap(([k, text]) => [h('dt', { key: k }, h('kbd', {}, MAC ? k.replace('Ctrl ', '⌘') : k)), h('dd', { key: k + 't' }, text)]))),
      h('p', { class: 'hint mt-4' }, 'An (i) beside a word explains it.')]);
  }
};

function help(on) {
  store.showHelp = on;
  remember(HELP, on ? '1' : '0');
}

// The search: a CPU, a value, a place of the page, an action or a term.

function everything(theme) {
  const all = store.cpus.map((cpu) => ({ kind: 'CPU', icon: 'cpus', title: cpu.name, note: place(cpu), go: () => open(cpu) }));
  const at = store.route.cpu;
  for (const [, views] of RAIL) {
    for (const v of views) {
      if (v.id === 'cpu' && !at) {
        continue;
      }
      const name = v.id === 'cpu' ? at.name : v.title;
      all.push({ kind: 'View', icon: v.icon, title: name, note: '', go: () => go(v.id) });
      (TABS[v.id] || []).forEach(([id, text]) => all.push({ kind: 'View', icon: v.icon, title: name + ' › ' + text, note: '', go: () => go(v.id, id) }));
    }
  }
  all.push({ kind: 'Action', icon: 'add', title: 'Add a CPU', note: '', go: () => connect(null) },
    { kind: 'Action', icon: 'jobs', title: 'Activity', note: 'What the page asked the program to do', go: () => { store.showJobs = true; } },
    { kind: 'Action', icon: 'help', title: 'Help for this view', note: '', go: () => help(true) },
    { kind: 'Action', icon: 'theme', title: 'Change between light and dark', note: '', go: theme });
  store.cpus.forEach((cpu) => cpu.entries.forEach((e) => all.push({ kind: 'Value of ' + cpu.name, icon: 'pulse', title: label(e),
    note: where(e) === label(e) ? '' : where(e), go: () => open(cpu, 'values') })));
  Object.values(TERMS).forEach(([title, text]) => all.push({ kind: 'Term', icon: 'info', title: title, note: text, go: null }));
  return all;
}

const Search = {
  props: { theme: Function },
  setup(props) {
    const f = reactive({ text: '', at: 0 });
    const found = computed(() => {
      const parts = f.text.toLowerCase().split(/\s+/).filter(Boolean);
      const all = store.showSearch ? everything(props.theme) : [];
      return (parts.length ? all.filter((r) => parts.every((p) => (r.title + ' ' + r.kind + ' ' + r.note).toLowerCase().includes(p))) : all.filter((r) => r.kind !== 'Term'))
        .slice(0, 12);
    });
    watch(() => store.showSearch, () => Object.assign(f, { text: '', at: 0 }));
    const take = (r) => {
      if (r && r.go) {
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
        c('VTextField', { autofocus: true, label: 'Search', placeholder: 'A CPU, a value, a view, an action or a term', persistentPlaceholder: true, variant: 'outlined',
          hideDetails: true, prependInnerIcon: icons.search, autocomplete: 'off', class: 'ma-3', modelValue: f.text, role: 'combobox', 'aria-expanded': 'true',
          'aria-controls': 'found', 'aria-activedescendant': found.value.length ? 'found-' + f.at : undefined,
          'onUpdate:modelValue': (v) => { f.text = v || ''; f.at = 0; }, onKeydown: key }),
        h('ul', { id: 'found', role: 'listbox', 'aria-label': 'Results', class: 'found' }, found.value.map((r, i) => h('li', { key: i, id: 'found-' + i, role: 'option',
          'aria-selected': i === f.at ? 'true' : 'false', class: ['found-row', i === f.at ? 'picked' : '', r.go ? '' : 'term-row'], onClick: () => take(r),
          onMousemove: () => { f.at = i; } }, [icon(r.icon, { size: 'small' }), h('span', { class: 'found-text' }, [h('span', { class: 'device' }, r.title),
          r.note ? h('span', { class: 'hint device' }, r.note) : null]), h('span', { class: 'hint text-no-wrap' }, r.kind)]))),
        found.value.length ? null : h('p', { class: 'lead px-4 pb-4' }, 'Nothing has this text.')]));
  }
};

const TITLES = { change: 'Write these values?', action: 'Do this to the CPU?', certificate: 'Do you trust this certificate?', files: 'Change these files?' };
const CONTROL = { stop: 'Stop this CPU?', start: 'Start this CPU?', warm: 'Restart this CPU?', cold: 'Restart this CPU, and delete its retentive data?' };

/** The title of a question: it names the action. */
function asks(j, q) {
  const many = q.items.length > 1;
  switch (j.operation) {
    case 'write': case 'plus-write': return many ? 'Write these values?' : 'Write this value?';
    case 'undo': return many ? 'Write these values back?' : 'Write this value back?';
    case 'clock-set': return 'Set the clock of this CPU?';
    case 'cpu': case 'plus-cpu': return CONTROL[actionOf(j.job)] || 'Change the state of this CPU?';
    case 'probe-write': return q.kind === 'change' ? 'Write these test values?' : TITLES[q.kind];
    case 'checkout': return 'Run this plan?';
    default: return q.kind === 'change' && !many ? 'Write this value?' : TITLES[q.kind];
  }
}
const YES = { change: 'Send', action: 'I am sure', certificate: 'Trust it for this run', files: 'Change them' };

/** The way back of the change of a question, in a few words. Undo, in Changes, writes values back: it starts no CPU and sets no clock. */
function wayBack(j) {
  const action = actionOf(j.job);
  switch (j.operation) {
    case 'cpu': case 'plus-cpu': return action === 'stop' ? 'Way back: start the CPU again.' : action ? 'No way back.'
      : 'After a stop, a start is the way back. A restart has none.';
    case 'clock-set': return 'No way back: set the clock again.';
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
      return c('VDialog', { modelValue: Boolean(q), persistent: true, maxWidth: 720, scrollable: true, 'aria-label': q ? asks(j, q) : undefined },
        () => (q ? c('VCard', {}, () => [
        h('h2', { class: 'dialog-title' }, asks(j, q)),
        h('div', { class: 'dialog-body' }, [
          f.error ? problem(f.error) : null,
          // A plan or an undo has no CPU of its own: its changes have one.
          j.cpu || q.items.some((i) => i.cpu) ? h('p', { class: 'mb-3' }, ['CPU ', h('b', {}, device(j.cpu || [...new Set(q.items.map((i) => i.cpu).filter(Boolean))]
            .join(', ')))]) : null,
          items(q),
          q.kind === 'change' ? h('p', { class: 'hint mt-3' }, 'The page sends exactly this. ' + wayBack(j)) : null,
          q.kind === 'certificate' ? h('p', { class: 'mt-3' }, 'Compare it with the project. The password goes to this CPU after a yes.') : null,
          j.command.includes('--unchecked-program') ? h('p', { class: 'caution mt-3', role: 'alert' }, [icon('warning', { color: 'warning', size: 'small' }),
            h('span', {}, 'The CPU does not check that its program is still the same.')]) : null,
          strong ? h('div', { class: 'mt-4' }, [h('p', { class: 'mb-2' }, ['Type ', h('b', {}, device(q.name)), ' to confirm.']),
            c('VTextField', { label: 'Name of the CPU', variant: 'outlined', hideDetails: true, autocomplete: 'off', class: 'field', modelValue: f.name,
              'onUpdate:modelValue': (v) => { f.name = v; } })]) : null]),
        h('div', { class: 'dialog-actions' }, [c('VBtn', { variant: 'text', disabled: f.busy, onClick: () => answer(false), ...first }, 'Cancel'),
          c('VBtn', { color: strong || q.kind === 'action' ? 'error' : 'primary', variant: 'flat', loading: f.busy, disabled: Boolean(strong) && f.name.trim() !== q.name,
            onClick: () => answer(true) }, YES[q.kind])])]) : null));
    };
  }
};

/** A result that can leave a value or a CPU as nobody wants it. It stays until the person read it. */
const Attention = {
  props: { job: Object },
  setup(props) {
    const lines = ref([]);
    const load = async () => {
      const d = props.job.result ? await ask('/api/jobs/' + props.job.job + '/result') : {};
      const r = d.report || {};
      lines.value = [...(r.alarms || []), ...(r.notRestored || []).map((n) => n.target + ', value before ' + plain(n.before) + ': ' + n.reason),
        ...(d.steps || []).filter((x) => x.result === 'error').map((x) => x.step + ': ' + x.detail)];
    };
    load();
    return () => c('VAlert', { type: 'error', icon: icons.bad, variant: 'tonal', class: 'attention-alert', role: 'alert' }, () => [
      h('p', { class: 'strong' }, [WHAT[props.job.operation] || props.job.operation, props.job.cpu ? [' · ', device(props.job.cpu)] : null, ' did not end well. Look at the CPU.']),
      h('ul', { class: 'plain-list' }, lines.value.map((l) => h('li', { class: 'wrap device' }, l))),
      lines.value.length ? null : h('p', { class: 'wrap device' }, props.job.error || 'It gave no result: read what was sent in Changes.'),
      downloads(props.job.files || []),
      button('I read it', () => ask('/api/read', { job: props.job.job }), { class: 'mt-2', size: 'small' })]);
  }
};

const typing = (e) => /^(INPUT|TEXTAREA|SELECT)$/.test(e.target.tagName) || e.target.isContentEditable;

const App = {
  setup() {
    const theme = Vuetify.useTheme();
    const display = Vuetify.useDisplay();
    const rail = ref(false);
    const toggle = () => {
      const next = theme.global.name.value === 'light' ? 'dark' : 'light';
      theme.change(next);
      remember(THEME, next);
    };
    // On paper the page is light, whatever the theme of the screen is.
    let screen = null;
    window.addEventListener('beforeprint', () => { screen = theme.global.name.value; theme.change('light'); });
    window.addEventListener('afterprint', () => { if (screen) { theme.change(screen); screen = null; } });
    // A window that gets narrow folds the rail: it opens again with its button only.
    watch(() => display.mdAndUp.value, () => { rail.value = false; });
    const running = computed(() => Object.values(store.jobs).filter(active).length);
    const at = computed(() => (store.route.view === 'cpu' && !store.route.cpu ? 'site' : store.route.view));
    watch([at, () => store.route.cpu], () => {
      const title = at.value === 'cpu' ? store.route.cpu.name : RAIL.flatMap(([, v]) => v).find((v) => v.id === at.value).title;
      document.title = title + ' · ' + store.brand.tool + ' · ' + store.brand.name;
    }, { immediate: true });
    window.addEventListener('keydown', (e) => {
      if ((e.ctrlKey || e.metaKey) && !e.altKey && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        store.showSearch = !store.showSearch;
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
      const cpu = v.id === 'cpu' ? store.route.cpu : null;
      return c('VListItem', { key: v.id, active: v.id === at.value, color: 'primary', prependIcon: icons[v.icon], 'aria-current': v.id === at.value ? 'page' : undefined,
        onClick: () => { rail.value = false; go(v.id, v.id === 'cpu' && at.value !== 'cpu' ? store.route.tab && TABS.cpu.some(([id]) => id === store.route.tab) ? store.route.tab : '' : ''); } },
      { title: () => v.title, subtitle: cpu ? () => h('span', { class: 'cut d-block' }, device(cpu.name)) : undefined,
        append: v.id === 'watch' && store.cpus.some((x) => x.live) ? () => h('span', { class: 'live-dot', title: 'Live is on' }) : undefined });
    };
    return () => {
      const wide = display.mdAndUp.value;
      const cpu = store.route.cpu;
      return c('VApp', {}, () => [
        c('VAppBar', { flat: true, border: 'b', height: 48, density: 'default' }, () => [
          wide ? null : c('VBtn', { icon: icons.menu, size: 'small', 'aria-label': 'Show the views', onClick: () => { rail.value = !rail.value; } }),
          h('div', { class: 'wordmark' }, brand()),
          cpu ? c('VBtn', { variant: 'text', class: 'target', onClick: () => open(cpu, at.value === 'cpu' ? store.route.tab : ''), title: 'Open this CPU' },
            () => [h('span', { class: 'cut' }, device(cpu.name)), state(...health(cpu))])
            : store.info.site ? c('VBtn', { variant: 'text', class: 'target', onClick: () => go('site') }, () => ['Site ', device(store.info.site)]) : null,
          c('VSpacer'),
          store.connected ? null : h('span', { class: 'mr-3', role: 'alert' }, state('error', 'No answer from the program')),
          h('span', { class: 'chip chip-quiet lock', title: store.info.readOnly ? 'No change from this page: ' + store.info.readOnly
            : 'Before each change, the page shows what it sends, and asks.' }, [
            store.info.readOnly ? icon('lock', { size: 'x-small', color: 'warning' }) : icon('edit', { size: 'x-small' }),
            h('span', {}, store.info.readOnly ? 'read-only' : 'changes ask first')]),
          c('VBtn', { variant: 'text', prependIcon: icons.jobs, class: 'bar-button', onClick: () => { store.showJobs = !store.showJobs; } },
            () => ['Activity', running.value ? h('span', { class: 'count badge', 'aria-label': running.value + ' running' }, String(running.value)) : null]),
          c('VBtn', { variant: 'text', prependIcon: icons.search, class: 'bar-button', title: 'Search', onClick: () => { store.showSearch = true; } },
            () => ['Search', h('kbd', { class: 'ml-2' }, MAC ? '⌘K' : 'Ctrl K')]),
          c('VBtn', { icon: icons.help, size: 'small', 'aria-label': 'Help', 'aria-pressed': store.showHelp ? 'true' : 'false', active: store.showHelp, title: 'Help for this view (?)',
            onClick: () => help(!store.showHelp) }),
          c('VBtn', { icon: icons.theme, size: 'small', 'aria-label': 'Change between light and dark', class: 'mr-2', onClick: toggle })]),
        c('VNavigationDrawer', { width: 208, permanent: wide, temporary: !wide, modelValue: wide || rail.value,
          'onUpdate:modelValue': (v) => { rail.value = !wide && v; },
          tag: 'nav', 'aria-label': 'Views' }, {
          default: () => c('VList', { nav: true, density: 'compact', class: 'rail' }, () => RAIL.map(([title, views]) => [
            c('VListSubheader', { key: title }, () => title),
            views.filter((v) => v.id !== 'cpu' || cpu).map(item)])),
          append: () => h('div', { class: 'rail-foot' }, [h('div', {}, [store.brand.name, ' ', store.brand.tool, ' ', store.info.version]),
            h('div', {}, store.brand.licence)]) }),
        c('VNavigationDrawer', { location: 'right', temporary: true, width: 420, modelValue: store.showJobs,
          'onUpdate:modelValue': (v) => { store.showJobs = v; }, tag: 'aside', 'aria-label': 'Activity' }, () => (store.showJobs ? h(Activity) : null)),
        c('VNavigationDrawer', { location: 'right', width: 340, permanent: display.lgAndUp.value, temporary: !display.lgAndUp.value, modelValue: store.showHelp,
          'onUpdate:modelValue': (v) => { if (!v) { help(false); } }, tag: 'aside', 'aria-label': 'Help' }, () => (store.showHelp ? h(Help) : null)),
        c('VMain', {}, () => h('div', { class: 'page' }, [
          Object.values(store.jobs).filter((j) => j.attention).map((j) => h(Attention, { job: j, key: j.job })),
          h(SHOWS[at.value], { key: at.value }),
          // On paper the rail is not there: the foot of the sheet tells what printed it, and when.
          h('footer', { class: 'print-foot' }, [store.brand.name, ' ', store.brand.tool, ' ', store.info.version, ' · ', store.brand.licence, ' · ',
            new Date().toLocaleDateString()])])),
        h(Ask), h(LinkDialog), h(WriteDialog), h(Search, { theme: toggle }),
        c('VSnackbar', { modelValue: Boolean(store.message), 'onUpdate:modelValue': () => { store.message = null; }, timeout: 6000,
          role: 'status' }, () => (store.message ? h('span', { class: 'd-flex align-center ga-2 wrap' }, [
          icon(store.message.bad ? 'bad' : 'good', { size: 'small' }), store.message.text]) : ''))
      ]);
    };
  }
};

/** The CPUs that the person named: those of the site profile, the one of the start, and those of this tab of the browser. */
async function site() {
  if (store.info.site) {
    const r = await run('site', {});
    if (r.result) {
      store.cpus = r.result.cpus.map((p) => newCpu(p.name, {}, { added: false, host: p.host, byName: p.byName,
        entries: p.addresses.map((a) => entry({ name: a.name, address: a.address }))
          .concat(p.byName ? p.variables.map((v) => entry({ name: v.name, variable: v.variable })) : []) }));
    } else {
      say(r.error || 'the site profile cannot be read', true);
    }
  }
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
  store.cpus.push(...kept());
  store.loading = false;
  // The page was started for one CPU: it opens.
  if (first && !location.hash) {
    open(first);
  } else {
    arrive();
  }
}

async function main() {
  const get = async (path) => (await fetch(path, { credentials: 'same-origin' })).json();
  [store.brand, store.info] = await Promise.all([get('/brand.json'), get('/api/info')]);
  const chosen = remember(THEME);
  const dark = chosen ? chosen === 'dark' : window.matchMedia('(prefers-color-scheme: dark)').matches;
  store.showHelp = remember(HELP) === '1';
  const themes = Object.fromEntries(Object.entries(store.brand.themes).map(([name, colors]) => [name, { dark: name === 'dark',
    colors: colors, variables: { 'medium-emphasis-opacity': 0.76 } }]));
  const arrow = { expand: icons.down, collapse: icons.up, dropdown: icons.down, clear: icons.close, close: icons.close, sortAsc: icons.up,
    sortDesc: icons.down, prev: icons.back, next: icons.right, success: icons.good, warning: icons.warning, error: icons.bad,
    info: icons.unknown, checkboxOn: icons.boxOn, checkboxOff: icons.boxOff, checkboxIndeterminate: icons.boxSome, radioOn: icons.radioOn, radioOff: icons.radioOff };
  const vuetify = Vuetify.createVuetify({
    theme: { defaultTheme: dark ? 'dark' : 'light', cspNonce: document.querySelector('meta[name=style-nonce]').content, themes: themes },
    icons: { aliases: arrow },
    defaults: { global: { density: 'compact' } }
  });
  createApp(App).use(vuetify).mount('#app');
  follow();
  await site();
}

main();
