// The state of the page. Text from CPUs is data: it goes into the page as text only.

const { reactive } = Vue;

export const store = reactive({
  brand: null,
  // What the program says: the open site with its number, its settings, the memory of the page.
  info: { epoch: 0, chosen: false, site: null, readOnly: null, version: '', configs: [], timeout: {}, anomalyReports: {}, memory: {} },
  // Whether the person ended the program.
  ended: false,
  connected: true,
  loading: true,
  // Where the person is: a view, its tab, and the CPU that is open.
  route: { view: 'site', tab: 'cpus', cpu: null, item: '', lost: null },
  // The jobs of the server, by identifier.
  jobs: {},
  showJobs: false,
  showHelp: false,
  showSearch: false,
  cpus: [],
  message: null,
  // The term whose note stands at the top of the help panel.
  term: null,
  // Files that the person gave: { file, name, size }
  uploads: [],
  // How the live values are read, for every CPU.
  live: { interval: '1s', duration: '1h', count: '', subscribe: false }
});

// The CPUs that the person added stay for this tab of the browser, apart for each site.
const kind = () => 'cpus/' + (store.info.site || '');

/** One way to a CPU: whether it was tried, what it gave, and why it failed. */
const way = () => ({ state: 'none', facts: null, error: null, hints: [], code: null });

/** A CPU of the page. The link has the settings of its connection, by the names of the arguments. */
export function newCpu(name, link, more) {
  return { name: name, host: name, byName: false, saved: null, link: link || {}, added: true, trusted: null, readAt: null, entries: [], symbols: null, blocks: null,
    classic: way(), plus: way(), valueProblem: null, live: null, ...more };
}

/** Forgets what the page read from a CPU, after a change of its connection. */
export function forget(cpu) {
  Object.assign(cpu, { classic: way(), plus: way(), symbols: null, blocks: null, valueProblem: null });
}

/** What both ways say about the CPU. A value by name wins: it is the one of the project. */
export function facts(cpu) {
  const a = cpu.classic.facts || {};
  const b = cpu.plus.facts || {};
  const all = { ...a };
  for (const [k, v] of Object.entries(b)) {
    if (v !== '' && v !== null && v !== undefined) {
      all[k] = v;
    }
  }
  return cpu.classic.facts || cpu.plus.facts ? all : null;
}

/** The CPUs that the person added stay for this tab of the browser. */
export function keep() {
  try {
    sessionStorage.setItem(kind(), JSON.stringify(store.cpus.filter((x) => x.added).map((x) => ({ name: x.name, link: x.link }))));
  } catch (e) {
    // The browser keeps nothing: a load of the page forgets them.
  }
}

export function kept() {
  try {
    return JSON.parse(sessionStorage.getItem(kind()) || '[]').map((x) => newCpu(x.name, x.link));
  } catch (e) {
    return [];
  }
}

export function say(text, bad) {
  store.message = { text: text, bad: Boolean(bad) };
}

// The place of the person is in the address, so that the browser goes back and forward, and a load of the page stays there.

/** The tabs of each view, the first one first. */
export const TABS = { site: [['cpus', 'CPUs'], ['report', 'Site report']], device: [['overview', 'Overview'], ['values', 'Values'], ['program', 'Program'], ['checks', 'Checks']],
  watch: [], checks: [['setup', 'Setup'], ['plan', 'Checkout plan']], compare: [['snapshots', 'Snapshots']],
  simulate: [['address', 'CPUs by address'], ['name', 'CPUs by name'], ['config', 'Serve a configuration']], changes: [],
  settings: [['session', 'This session'], ['profiles', 'Site profiles'], ['agent', 'AI agents'], ['terminal', 'Command line'], ['about', 'About']] };

const base = (cpu) => (cpu.added && cpu.link.port ? cpu.name + ':' + cpu.link.port : cpu.name);
/** The name of a CPU in the address. A CPU that the page added has its port too: this computer can have several. */
export function keyOf(cpu) {
  const before = store.cpus.slice(0, Math.max(0, store.cpus.indexOf(cpu))).filter((x) => base(x) === base(cpu)).length;
  return base(cpu) + (before ? '~' + (before + 1) : '');
}

const place = (view, tab, cpu, item) => '#/' + [view, ...(view === 'device' ? [keyOf(cpu)] : []), tab || (TABS[view][0] || [])[0], item].filter(Boolean).map(encodeURIComponent).join('/');

function parts() {
  try {
    return location.hash.replace(/^#\/?/, '').split('/').map(decodeURIComponent);
  } catch (e) {
    return [];
  }
}

/** Reads the address. An unknown one is the site. */
export function arrive() {
  const [view, ...rest] = parts();
  const key = view === 'device' ? rest.shift() : null;
  const cpu = key ? store.cpus.find((x) => keyOf(x) === key) : null;
  const known = Object.hasOwn(TABS, view || '') && (view !== 'device' || cpu);
  const at = known ? view : 'site';
  const tab = known && TABS[at].some(([id]) => id === rest[0]) ? rest[0] : (TABS[at][0] || [''])[0];
  // The CPU stays open while the person works in another view.
  store.route = { view: at, tab: tab, cpu: cpu || store.route.cpu, item: known && at === 'device' ? rest[1] || '' : '', lost: key && !cpu ? key : null };
}

/** Goes to a view. A CPU opens with its first tab. */
export function go(view, tab, cpu, item) {
  const hash = place(view, tab, cpu || store.route.cpu, item);
  if (location.hash === hash) {
    arrive();
  } else {
    location.hash = hash;
  }
}

/** Changes the tab of the view, without a new step in the history of the browser. */
export function tab(id) {
  if (store.route.view === 'device' && !store.route.cpu) {
    return; // The CPU is gone, and its view goes too.
  }
  history.replaceState(null, '', place(store.route.view, id, store.route.cpu));
  arrive();
}

/** Opens the detail of one row of the tab, or closes it. */
export function pick(item) {
  history.replaceState(null, '', place(store.route.view, store.route.tab, store.route.cpu, item));
  arrive();
}

export function open(cpu, to, item) {
  go('device', to || 'overview', cpu, item);
}

/** Closes the open CPU, and goes to the site. */
export function close() {
  store.route = { view: 'site', tab: 'cpus', cpu: null, item: '', lost: null };
  location.hash = '#/site/cpus';
}

window.addEventListener('hashchange', arrive);
