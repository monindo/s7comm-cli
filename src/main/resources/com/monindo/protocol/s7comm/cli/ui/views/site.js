// The site: the CPUs that the person named, and the report of all of them. The page never looks for a CPU.

import { after, button, c, commandLine, device, empty, hint, icon, mark, pane, plain, press, primary, problem, progress, state, table, tabs, task, tick,
  view } from '../kit.js';
import { saveText } from '../api.js';
import { chips, connect, readFacts, where, works } from '../link.js';
import { icons } from '../icons.js';
import { LastCpus, loose, saveSite } from '../sites.js';
import { TABS, facts as known, go, keep, open, store, tab } from '../store.js';
import { demo } from './simulate.js';

const { h, reactive } = Vue;

const all = reactive({ survey: task(), snapshots: false, demo: false, writes: false });

const own = (cpu) => Object.keys(cpu.link).length > 0;
const failed = (text) => ({ state: 'failed', facts: null, error: text, hints: [], code: /no answer|timed out|timeout/i.test(text) ? 3 : 4 });

async function survey(snapshots) {
  // The survey takes one connection for all: a CPU with its own settings is read alone.
  store.cpus.filter(own).forEach(readFacts);
  const names = store.cpus.filter((x) => !own(x)).map((x) => x.name);
  if (!names.length) {
    return;
  }
  const r = await all.survey.go('survey', { cpus: names, snapshots: snapshots });
  for (const row of (r.result && r.result.cpus) || []) {
    const cpu = store.cpus.find((x) => x.name === row.cpu && !own(x));
    if (cpu) {
      const { cpu: name, byName, errors, refused, ...rest } = row;
      const wrong = errors || {};
      Object.assign(cpu.classic, rest.pduLength ? { state: 'ok', facts: { ...rest, errors: refused || {} }, error: null } : wrong.byAddress ? failed(wrong.byAddress) : {});
      Object.assign(cpu.plus, byName ? { state: 'ok', facts: byName, error: null } : wrong.byName ? failed(wrong.byName) : {});
    }
  }
}

const ways = (cpu) => (works(cpu.classic) && works(cpu.plus) ? 'By address and by name' : works(cpu.plus) ? 'By name' : works(cpu.classic) ? 'By address' : '');

async function tryIt() {
  all.demo = true;
  await demo(all.writes);
  all.demo = false;
}

/** The first steps, when the page has no CPU yet. */
const Start = () => h('div', { class: 'columns three' }, [
  pane('Connect to a CPU', 'Give its address. The page then shows what it is, and reads its values.',
    h('div', { class: 'row' }, primary('Add a CPU', () => connect(null), { prependIcon: icons.add }))),
  pane('Try it without a CPU', 'Starts a simulated CPU on this computer, with a few values. Only this computer reaches it.', [
    tick('Let it accept writes, to try a change', all, 'writes', { term: 'allowWrites' }),
    h('div', { class: 'row mt-2' }, button('Start a simulated CPU', tryIt, { prependIcon: icons.run, loading: all.demo }))]),
  pane('Use a site', 'A site names your CPUs, addresses and variables. The page finds them again at the next start.', [
    h('div', { class: 'row' }, [button('Add a site', saveSite, { prependIcon: icons.add }), button('See the sites', () => go('settings', 'profiles'), { prependIcon: icons.file })])])]);

const Cpus = () => {
  if (store.loading) {
    return progress('Reading the site profile…');
  }
  if (!store.cpus.length) {
    return [h('div', { class: 'pane' }, empty('No CPU yet', 'The page reaches only the CPUs that you name. Choose how to start.')), Start(), LastCpus()];
  }
  const s = all.survey;
  const unread = store.cpus.every((x) => x.classic.state === 'none' && x.plus.state === 'none');
  return [
    s.error && !s.result ? problem(s, () => survey(false)) : null,
    unread && !s.busy ? hint('Nothing was read yet. Read all asks each CPU for its identity and its state.', { class: 'hint mb-2' }) : null,
    c('VTable', { class: 'pane flush', hover: true, 'data-list': '' }, () => [
      h('thead', {}, h('tr', {}, ['Name', 'Address', 'Product', 'Firmware', 'State', 'Answers', ''].map((t) => h('th', { scope: 'col' },
        t || h('span', { class: 'sr' }, 'Open'))))),
      h('tbody', {}, store.cpus.map((cpu, i) => {
        const f = known(cpu) || {};
        return h('tr', { key: i, class: 'pick', ...press(() => open(cpu)) }, [
          h('td', { class: 'strong' }, device(cpu.name)),
          h('td', { class: 'quiet' }, where(cpu)),
          h('td', {}, device(f.orderNumber || f.moduleName || '')),
          h('td', {}, device(f.firmware || '')),
          h('td', {}, h('span', { class: 'chips' }, chips(cpu))),
          h('td', { class: 'quiet' }, ways(cpu)),
          h('td', { class: 'text-right' }, cpu.added ? c('VBtn', { icon: icons.remove, size: 'small', variant: 'text',
            'aria-label': 'Remove ' + cpu.name + ' from the page', title: 'Remove from the page',
            onClick: (e) => { e.stopPropagation(); store.cpus.splice(i, 1); keep(); if (store.route.cpu === cpu) { store.route.cpu = null; } } }) : icon('right'))]);
      }))]),
    commandLine(s.command)];
};

const cell = (v) => '"' + plain(v).replace(/"/g, '""').replace(/^([=+@\t]|-(?![0-9.]))/, "'$1") + '"';

/** The report as a file for a spreadsheet. */
function saveReport() {
  const heads = ['Name', 'Address', 'Product', 'Firmware', 'Serial number', 'State', 'Protection level', 'Answers', 'Problem'];
  const rows = store.cpus.map((cpu) => { const f = known(cpu) || {}; return [cpu.name, cpu.host, f.orderNumber || f.moduleName, f.firmware, f.serialNumber, f.state, f.protectionLevel,
    ways(cpu), known(cpu) ? '' : cpu.classic.error || cpu.plus.error]; });
  saveText([heads, ...rows].map((r) => r.map(cell).join(',')).join('\r\n') + '\r\n', 'site-report.csv', 'text/csv');
}

const Report = () => {
  const s = all.survey;
  const read = store.cpus.some((x) => x.classic.state !== 'none' || x.plus.state !== 'none');
  return pane('Site report', 'What each CPU of the site is, and whether it answers. It reaches only the CPUs that you named. Reads only.', [
    store.cpus.length ? null : hint('No CPU yet: add one in the tab CPUs.'),
    tick('Also save the values that the site profile names, one snapshot for each CPU', all, 'snapshots', { term: 'snapshot' }),
    h('div', { class: 'row mt-2' }, [primary('Make the site report', () => survey(all.snapshots), { prependIcon: icons.run, loading: s.busy, disabled: !store.cpus.length }),
      read && !s.busy ? button('Save the report', saveReport, { prependIcon: icons.download }) : null]),
    s.busy ? progress('Reading each CPU…') : null,
    s.error && !s.result ? problem(s) : null,
    read ? h('div', { class: 'mt-3' }, table(['Name', 'Product', 'Firmware', 'Serial number', 'State', 'Protection ', 'Answers'], store.cpus.map((cpu) => {
      const f = known(cpu) || {};
      return [device(cpu.name), device(f.orderNumber || f.moduleName || ''), device(f.firmware || ''), device(f.serialNumber || ''), h('span', { class: 'chips' }, chips(cpu)),
        plain(f.protectionLevel), known(cpu) ? ways(cpu) : h('span', { class: 'wrap device quiet' }, cpu.classic.error || cpu.plus.error || '')];
    }))) : null,
    after(s)], mark(s, 'survey'));
};

export const Site = {
  setup: () => () => {
    const at = store.route.tab;
    const s = all.survey;
    return view(store.info.site ? ['Site ', device(store.info.site)] : 'Site', store.info.description ? device(store.info.description) : 'The CPUs that you named, and whether this computer reaches them. Reads only.', at === 'cpus' && store.cpus.length ? [
      !store.info.site && loose().length ? button('Save as a site…', saveSite, { prependIcon: icons.site }) : null,
      button('Read all', () => survey(false), { prependIcon: icons.refresh, loading: s.busy }),
      primary('Add a CPU', () => connect(null), { prependIcon: icons.add })] : null, [
      store.route.lost ? h('p', { class: 'mb-3', role: 'status' }, state('warning', ['This site does not have the CPU ', device(store.route.lost), '.'])) : null,
      tabs(at, TABS.site.map(([id, text]) => [id, text, id === 'cpus' ? store.cpus.length : 0]), tab),
      h('div', { role: 'tabpanel', key: at }, at === 'cpus' ? Cpus() : Report())]);
  }
};
