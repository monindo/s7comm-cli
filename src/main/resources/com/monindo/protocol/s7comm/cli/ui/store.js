// The state of the page. Text from CPUs is data: it goes into the page as text only.

const { reactive } = Vue;

export const store = reactive({
  brand: null,
  info: { site: null, readOnly: null, version: '', configs: [] },
  connected: true,
  loading: true,
  // Where the person is: a view, its tab, and the CPU that is open.
  route: { view: 'site', tab: '', cpu: null },
  // The jobs of the server, by identifier.
  jobs: {},
  showJobs: false,
  showHelp: false,
  showSearch: false,
  cpus: [],
  message: null,
  // Files that the person gave: { file, name, size }
  uploads: [],
  // How the live values are read, for every CPU.
  live: { interval: '1s', duration: '1h', count: '', subscribe: false }
});

const KEPT = 'cpus';

/** One way to a CPU: whether it was tried, what it gave, and why it failed. */
const way = () => ({ state: 'none', facts: null, error: null, hints: [], code: null });

/** A CPU of the page. The link has the settings of its connection, by the names of the arguments. */
export function newCpu(name, link, more) {
  return { name: name, host: name, byName: false, link: link || {}, added: true, trusted: null, entries: [], symbols: null, blocks: null,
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
    sessionStorage.setItem(KEPT, JSON.stringify(store.cpus.filter((x) => x.added).map((x) => ({ name: x.name, link: x.link,
      trusted: x.trusted }))));
  } catch (e) {
    // The browser keeps nothing: a load of the page forgets them.
  }
}

export function kept() {
  try {
    return JSON.parse(sessionStorage.getItem(KEPT) || '[]').map((x) => newCpu(x.name, x.link, { trusted: x.trusted }));
  } catch (e) {
    return [];
  }
}

export function say(text, bad) {
  store.message = { text: text, bad: Boolean(bad) };
}

/** A choice of the person that stays for this browser. */
export function remember(key, value) {
  try {
    if (value === undefined) {
      return localStorage.getItem(key);
    }
    localStorage.setItem(key, value);
  } catch (e) {
    // The browser keeps nothing: the choice counts for this page.
  }
  return null;
}

// The place of the person is in the address, so that the browser goes back and forward, and a load of the page stays there.

const VIEWS = ['site', 'cpu', 'watch', 'checkout', 'simulate', 'changes', 'settings'];

function place(view, tab, cpu) {
  return '#/' + (view === 'cpu' ? ['cpu', store.cpus.indexOf(cpu), tab || 'overview'] : [view, tab].filter(Boolean)).join('/');
}

/** Reads the address. An unknown one is the site. */
export function arrive() {
  const [view, first, second] = location.hash.replace(/^#\/?/, '').split('/');
  const cpu = view === 'cpu' ? store.cpus[Number(first)] : null;
  if (!VIEWS.includes(view) || (view === 'cpu' && !cpu)) {
    store.route = { view: 'site', tab: '', cpu: store.route.cpu };
  } else {
    // The CPU stays open while the person works in another view.
    store.route = { view: view, tab: (view === 'cpu' ? second : first) || '', cpu: cpu || store.route.cpu };
  }
}

/** Goes to a view. A CPU opens with its first tab. */
export function go(view, tab, cpu) {
  const hash = place(view, tab, cpu || store.route.cpu);
  if (location.hash === hash) {
    arrive();
  } else {
    location.hash = hash;
  }
}

/** Changes the tab of the view, without a new step in the history of the browser. */
export function tab(id) {
  history.replaceState(null, '', place(store.route.view, id, store.route.cpu));
  arrive();
}

export function open(cpu, to) {
  go('cpu', to || 'overview', cpu);
}

/** Closes the open CPU, and goes to the site. */
export function close() {
  store.route.cpu = null;
  go('site');
}

window.addEventListener('hashchange', arrive);
