// The site of the page: the person chooses it, changes it, and keeps what they made in its profile. A profile is a file of this computer.

import { begin, age, button, c, caution, device, empty, field, first, hint, icon, pane, press, primary, problem, task, tick, view } from './kit.js';
import { ask, given, run } from './api.js';
import { icons } from './icons.js';
import { openAt } from './link.js';
import { close, go, keep, newCpu, open, say, store } from './store.js';
import { entry } from './values.js';

const { h, reactive, watch } = Vue;

const NAME = /^[A-Za-z][A-Za-z0-9_.-]{0,63}$/;
/** The profiles of this computer, with the default one. */
export const sites = task();
export const loadSites = () => sites.go('site', { list: true });
const profiles = () => (sites.result && sites.result.profiles) || [];
export const profileOf = (name) => profiles().find((p) => p.name === name) || null;
export const defaultSite = () => (sites.result && sites.result.default) || null;
const recent = () => (store.info.memory && store.info.memory.recent) || [];
/** Whether the page can change the profile of the open site. */
export const canSave = () => Boolean(store.info.saved && !(profileOf(store.info.site) || {}).readOnly);

/** The profiles: the last ones first, then the others by their names. */
const ordered = () => {
  const at = Object.fromEntries(recent().filter((r) => r.site).map((r) => [r.site, r.at]));
  return profiles().map((p) => ({ ...p, at: at[p.name] || '' })).sort((a, b) => (a.at === b.at ? a.name.localeCompare(b.name) : a.at < b.at ? 1 : -1));
};
const matching = (text) => { const t = text.trim().toLowerCase(); return ordered().filter((p) => !t || (p.name + ' ' + (p.description || '')).toLowerCase().includes(t)); };

// The CPUs of the open site.

/** Reads the CPUs of the profile. One that did not change keeps what the page read from it. */
export async function readProfile() {
  if (!store.info.site) {
    return;
  }
  const r = await run('site', {});
  if (!r.result) {
    say(r.error || 'the site profile cannot be read', true);
    return;
  }
  const port = (p) => String(p.port || 102);
  const same = (x, p) => p.host === x.host && port(p) === port(x.link);
  const named = r.result.cpus.map((p) => {
    const old = store.cpus.find((x) => x.saved && JSON.stringify(x.saved) === JSON.stringify(p));
    if (old) {
      return old;
    }
    // A CPU that the person just saved keeps its values, and takes the name of the profile. The certificate is asked again, for this name.
    const own = store.cpus.find((x) => !x.saved && same(x, p));
    if (own) {
      const { weakestSecurity, publicKey } = own.link;
      return Object.assign(own, { name: p.name, saved: p, added: false, byName: p.byName, trusted: null, link: given({ weakestSecurity, publicKey }) });
    }
    return newCpu(p.name, {}, { added: false, saved: p, host: p.host, byName: p.byName,
      entries: p.addresses.map((a) => entry({ name: a.name, address: a.address }))
        .concat(p.byName ? p.variables.map((v) => entry({ name: v.name, variable: v.variable })) : []) });
  });
  store.cpus = [...named, ...store.cpus.filter((x) => !x.saved && !named.some((n) => same(x, n.saved)))];
  keep();
  // The open CPU can have another name now, or no place in the site.
  const { cpu, view, tab: shown } = store.route;
  if (cpu && !store.loading) {
    const now = store.cpus.find((x) => x === cpu || x.name === cpu.name);
    if (!now) {
      close(cpu);
    } else if (view === 'device') {
      open(now, shown);
    } else {
      store.route.cpu = now;
    }
  }
}

/** The certificates that the person trusts in this run: the program knows them, the browser does not keep them. */
export function trustKnown() {
  for (const t of store.info.trusted || []) {
    store.cpus.filter((x) => x.name === t.cpu && String(x.link.port || '') === t.port).forEach((x) => { x.trusted = t.sha256; });
  }
}

// The change of the site.

const change = reactive({ busy: false, always: false, filter: '', menu: false });
/** What stops when the person goes on: { kind, name, tasks }. */
export const ending = reactive({ kind: null, name: null, tasks: [], busy: false, error: null });

/** Takes what the program says about the open site. Another site loads the page again, as after a start. */
export async function arrived(data) {
  const before = { epoch: store.info.epoch, site: store.info.site };
  if (data.epoch < before.epoch) {
    return;
  }
  Object.assign(store.info, data);
  if (data.epoch === before.epoch) {
    return;
  }
  if (data.site !== before.site) {
    history.replaceState(null, '', '/');
    location.reload();
  } else {
    await readProfile();
    loadSites();
  }
}

/** Opens a site, or none. The page connects to nothing of the new site before the program changed. */
export async function openSite(name, stop) {
  change.menu = false;
  if (store.info.chosen && (name || null) === store.info.site) {
    go('site');
    return true;
  }
  change.busy = true;
  if (name && change.always && !store.info.chosen) {
    await run('site-use', { profile: name });
  }
  const r = await ask('/api/site', { name: name || null, stop: Boolean(stop) });
  change.busy = false;
  if (r.tasks) {
    Object.assign(ending, { kind: 'site', name: name || null, tasks: r.tasks, busy: false, error: stop ? 'A task did not end yet. A change that is on its way is never cut. Try again.' : null });
    return false;
  }
  if (r.error) {
    say(r.error, true);
    loadSites();
    return false;
  }
  ending.kind = null;
  await arrived(r);
  return true;
}

/** Before the page reaches a CPU that the person named: without a choice, the person works without a site. */
export const ready = async () => store.info.chosen || openSite(null);

/** Keeps the address of a CPU that the person opened without a site. */
export function opened(cpu) {
  if (!store.info.site) {
    const link = Object.fromEntries(['port', 'rack', 'slot', 'type', 'tsaps'].filter((k) => cpu.link[k] !== undefined && cpu.link[k] !== '').map((k) => [k, cpu.link[k]]));
    ask('/api/memory', { device: { host: cpu.host, ...link } });
  }
}

export async function quit(stop) {
  const r = await ask('/api/quit', { stop: Boolean(stop) });
  if (r.tasks) {
    Object.assign(ending, { kind: 'quit', tasks: r.tasks, busy: false, error: null });
  } else if (r.error) {
    Object.assign(ending, { busy: false, error: r.error });
  } else {
    store.ended = true;
  }
}
export const askQuit = () => Object.assign(ending, { kind: 'quit', tasks: Object.values(store.jobs).filter((j) => j.state === 'running' || j.state === 'waiting').map((j) => j.job), busy: false, error: null });

/** The question before tasks stop: for a change of the site, and for the end of the program. */
export const Ending = {
  props: { says: Function },
  setup: (props) => () => {
    const isQuit = ending.kind === 'quit';
    const title = isQuit ? 'Quit the program?' : 'Stop these tasks and change the site?';
    const rows = ending.tasks.map((id) => store.jobs[id]).filter(Boolean);
    const yes = () => { ending.busy = true; return isQuit ? quit(true) : openSite(ending.name, true); };
    return c('VDialog', { modelValue: Boolean(ending.kind), 'onUpdate:modelValue': (v) => { if (!v) { ending.kind = null; } }, maxWidth: 560, 'aria-label': title },
      () => c('VCard', { 'data-confirm': isQuit ? 'quit' : 'change-site' }, () => [
        h('h2', { class: 'dialog-title' }, title),
        h('div', { class: 'dialog-body' }, [
          ending.error ? problem(ending.error) : null,
          rows.length ? [h('p', { class: 'mb-2' }, isQuit ? 'These tasks stop too:' : 'These tasks work on a CPU of the open site:'),
            h('ul', { class: 'plain-list' }, rows.map((j) => h('li', { key: j.job }, [props.says(j), j.cpu ? [' · ', device(j.cpu)] : null])))] : null,
          hint(rows.length ? 'A task that changes values puts them back first. A change that is on its way is never cut.' : 'No task runs. The page ends with the program.', { class: 'hint mt-3' })]),
        h('div', { class: 'dialog-actions' }, [c('VBtn', { id: 'cancel', variant: 'text', onClick: () => { ending.kind = null; }, ...first }, 'Cancel'),
          c('VBtn', { id: 'send', color: 'primary', variant: 'flat', loading: ending.busy, onClick: yes }, isQuit ? 'Quit' : 'Stop them and change')])]));
  }
};

// The dialog that keeps a site, or one CPU in the open site.

const form = reactive({ open: false, mode: 'new', name: '', description: '', timeout: '', reports: false, always: false, each: [], error: null });
/** The CPUs that no profile names. */
export const loose = () => store.cpus.filter((x) => !x.saved);
const suggest = (cpu) => (NAME.test(cpu.name) ? cpu.name : '');

export function saveSite() {
  Object.assign(form, { open: true, mode: 'new', name: '', description: '', timeout: store.info.timeout.value || '', reports: Boolean(store.info.anomalyReports.value), always: false,
    each: loose().map((cpu) => ({ cpu: cpu, name: suggest(cpu), on: true })), error: null });
  loadSites();
}
export const addToSite = (cpu) => Object.assign(form, { open: true, mode: 'cpu', each: [{ cpu: cpu, name: suggest(cpu), on: true }], error: null });

/** One CPU as the command takes it. A certificate and the protection of a session stay a choice of each run. */
const line = (cpu, name) => [name + '=' + cpu.host, ...['port', 'rack', 'slot', 'type', 'tsaps', 'timeout', 'user']
  .filter((k) => cpu.link[k] !== undefined && cpu.link[k] !== '' && !/\s/.test(String(cpu.link[k]))).map((k) => k + '=' + cpu.link[k])].join(' ');

async function save(replace) {
  const chosen = form.each.filter((x) => x.on);
  const names = chosen.map((x) => x.name.trim());
  const fresh = form.mode === 'new';
  form.error = fresh && !NAME.test(form.name.trim()) ? 'Give the site a name: a letter first, then letters, digits, "_", "." and "-".'
    : names.some((n) => !NAME.test(n)) ? 'Give each CPU a name: a letter first, then letters, digits, "_", "." and "-". An IP address is not a name.'
      : new Set(names).size < names.length ? 'Two CPUs have the same name.' : null;
  if (form.error) {
    return;
  }
  form.open = false;
  const lines = chosen.map((x) => line(x.cpu, x.name.trim()));
  const site = fresh ? form.name.trim() : store.info.site;
  const r = fresh ? await run('site-add', { profile: site, description: form.description.trim(), siteTimeout: form.timeout.trim(), reports: form.reports, cpuLines: lines, replace: replace })
    : await run('site-set', { profile: site, cpuLines: lines });
  if (r.declined) {
    return;
  }
  if (r.code !== 0) {
    Object.assign(form, { open: true, error: r.error });
    return;
  }
  if (form.always && fresh) {
    await run('site-use', { profile: site });
  }
  await loadSites();
  if (fresh && !store.info.site) {
    await openSite(site);
  } else {
    say(fresh ? 'Saved: the site ' + site + '.' : 'Added to the site ' + site + '.');
  }
}

export const SiteDialog = {
  setup: () => () => {
    const fresh = form.mode === 'new';
    const there = fresh && profileOf(form.name.trim());
    const submit = (e) => { e.preventDefault(); save(Boolean(there)); };
    return c('VDialog', { modelValue: form.open, 'onUpdate:modelValue': (v) => { form.open = v; }, maxWidth: 640, scrollable: true, 'aria-label': fresh ? 'Save as a site' : 'Add to the site' },
      () => c('VCard', {}, () => [
        h('h2', { class: 'dialog-title' }, fresh ? (form.each.length ? 'Save as a site' : 'Add a site') : 'Add to the site ' + store.info.site),
        h('div', { class: 'dialog-body' }, [
          form.error ? problem(form.error) : null,
          h('p', { class: 'lead mb-4' }, fresh ? 'A site profile is a file of this computer. It names the CPUs of a site, and holds the settings for them.' : 'The profile then names this CPU, for this page and for the command line.'),
          h('form', { id: 'site-form', onSubmit: submit }, [
            fresh ? h('div', { class: 'fields' }, [field('Name of the site', form, 'name', { ...begin, maxlength: 64, hint: 'For example plant-3', term: 'site' }),
              field('Description', form, 'description', { maxlength: 200, hint: 'One line, for example the customer and the hall' }),
              field('Time to wait', form, 'timeout', { placeholder: 'the default', persistentPlaceholder: true, hint: 'For each CPU without its own, for example 5s', term: 'timeout' }),
              tick('Report answers against the protocol', form, 'reports', { class: 'wide', term: 'anomalyReports' }),
              tick('Open this site at each start', form, 'always', { class: 'wide', term: 'defaultSite' })]) : null,
            form.each.length ? [fresh ? h('h3', { class: 'mt-4 mb-2' }, 'The CPUs that you added') : null,
              form.each.map((x, i) => h('div', { key: i, class: 'row mb-2' }, [fresh ? c('VCheckbox', { modelValue: x.on, 'onUpdate:modelValue': (v) => { x.on = v; }, hideDetails: true, color: 'primary', 'aria-label': 'Save ' + x.cpu.name }) : null,
                field('Name of the CPU', x, 'name', { class: 'field', maxlength: 64, ...(!fresh && i === 0 ? begin : {}), disabled: !x.on }), h('span', { class: 'quiet' }, [device(x.cpu.host), x.cpu.link.port ? ' · port ' + x.cpu.link.port : ''])])),
              hint('It keeps the address, the port, the slot and the kind of connection. Your answer about a certificate counts for this run only.', { class: 'hint mt-2' })] : null,
            there ? caution('The site ' + there.name + ' exists. A save replaces everything in it.', { class: 'caution mt-3' }) : null])]),
        h('div', { class: 'dialog-actions' }, [c('VBtn', { variant: 'text', onClick: () => { form.open = false; } }, 'Cancel'),
          c('VBtn', { type: 'submit', form: 'site-form', color: 'primary', variant: 'flat' }, there ? 'Replace…' : fresh ? 'Save…' : 'Add…')])]));
  }
};

// The list of the sites: in the chooser of the start, and under the button of the bar.

const about = (p) => (p.error ? 'The profile is not valid' : [p.description ? [device(p.description), ' · '] : null, p.cpus + (p.cpus === 1 ? ' CPU' : ' CPUs') + (p.readOnly ? ' · read-only' : '')]);
const last = (p) => (p.at ? 'open ' + age(Date.parse(p.at), Date.now()) : '');

/** The CPUs that the person opened without a site. */
export const LastCpus = () => {
  const all = recent().filter((r) => r.host);
  return all.length ? pane('Opened last without a site', null, h('div', { class: 'row' }, all.map((r) => { const { host, at, ...link } = r; return button(host + (link.port ? ':' + link.port : ''),
    () => openAt({ host: host, link: link }), { key: host + link.port, title: 'open ' + age(Date.parse(at), Date.now()) }); }))) : null;
};

/** Before the choice, the page connects to nothing. */
export const Choose = {
  setup: () => () => {
    const all = matching(change.filter);
    const many = profiles().length;
    return view('Choose a site', 'The page connects to nothing before you choose.', [
      button('Work without a site', () => openSite(null), { disabled: change.busy }), many ? button('Add a site', saveSite, { prependIcon: icons.add }) : primary('Add a site', saveSite, { prependIcon: icons.add })], [
      sites.error && !sites.result ? problem(sites, loadSites) : null,
      many > 8 ? h('div', { class: 'mb-3 filter' }, field('Filter the sites', change, 'filter', { prependInnerIcon: icons.search, class: 'field', clearable: true })) : null,
      many ? [h('div', { class: 'pane flush site-list', 'data-list': '' }, all.map((p) => h('div', { key: p.name, class: 'site-row pick', role: 'button', 'data-name': p.name, ...press(() => openSite(p.name)) }, [
        icon('site', { size: 'small' }), h('div', { class: 'grow' }, [h('div', { class: 'strong cut' }, device(p.name)), h('div', { class: 'hint cut' }, about(p))]), h('span', { class: 'hint text-no-wrap' }, last(p)), icon('right')]))),
      all.length ? null : h('p', { class: 'lead mb-3' }, 'No site has this text.'),
      tick('Open this site at each start', change, 'always', { term: 'defaultSite' })]
        : sites.busy ? null : h('div', { class: 'pane' }, empty('No site yet', 'A site names the CPUs of one place, for example of one customer. You can also work without one, and save what you made later.')),
      h('div', { class: 'mt-4' }, LastCpus())]);
  }
};

/** The site button of the bar, with its list. */
export const SiteButton = {
  setup() {
    watch(() => change.menu, (on) => { change.filter = ''; if (on) { loadSites(); } });
    const act = (what) => () => { change.menu = false; what(); };
    return () => c('VMenu', { modelValue: change.menu, 'onUpdate:modelValue': (v) => { change.menu = v; }, location: 'bottom start', closeOnContentClick: false, width: 360 }, {
      activator: ({ props }) => c('VBtn', { ...props, variant: 'text', class: 'target', id: 'site', 'data-site': store.info.site || '', appendIcon: icons.down, 'aria-label': store.info.site ? 'Site ' + store.info.site : 'No site', loading: change.busy },
        () => h('span', { class: 'cut' }, store.info.site ? device(store.info.site) : 'No site')),
      default: () => c('VCard', { class: 'site-menu' }, () => [
        profiles().length > 8 ? h('div', { class: 'pa-3 pb-0' }, field('Filter the sites', change, 'filter', { ...begin })) : null,
        c('VList', { density: 'compact', class: 'menu', maxHeight: 360, 'aria-label': 'Sites' }, () => matching(change.filter).map((p) => c('VListItem', { key: p.name, 'data-name': p.name, active: p.name === store.info.site, color: 'primary',
          onClick: () => openSite(p.name) }, { title: () => device(p.name), subtitle: () => about(p) }))),
        c('VDivider'),
        c('VList', { density: 'compact', class: 'menu' }, () => [
          c('VListItem', { prependIcon: icons.add, title: 'Add a site', onClick: act(saveSite) }),
          store.info.site || !store.info.chosen ? c('VListItem', { prependIcon: icons.close, title: 'Work without a site', onClick: () => openSite(null) }) : null,
          c('VListItem', { prependIcon: icons.settings, title: 'Manage the sites', onClick: act(() => go('settings', 'profiles')) })])]) });
  }
};

/** The profiles for the search. */
export const found = () => ordered().map((p) => ({ kind: 'Site', icon: 'site', title: p.name, note: p.description || '', go: () => openSite(p.name) }));
