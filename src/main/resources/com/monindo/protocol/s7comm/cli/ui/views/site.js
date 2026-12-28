// The site: the CPUs that the person named, the check-up of this computer, and the site profiles. The page never looks for a CPU.

import { after, button, c, commandLine, device, empty, facts, hint, icon, pane, plain, press, primary, problem, progress, select, state, table, tabs,
  task, tick, view } from '../kit.js';
import { advice } from '../help.js';
import { connect, health, readFacts, where, works } from '../link.js';
import { icons } from '../icons.js';
import { facts as known, keep, open, store, tab } from '../store.js';
import { demo } from './simulate.js';

const { h, reactive } = Vue;

const all = reactive({ survey: task(), doctor: task(), sites: task(), site: task(), profile: null, demo: false, writes: false });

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
  pane('Use a site profile', 'A profile gives names to your CPUs, addresses and variables. Start the program with its name.', [
    commandLine('s7 ui --site NAME'), h('div', { class: 'row mt-2' }, button('See the profiles', () => tab('profile'), { prependIcon: icons.file }))])]);

const Cpus = () => {
  if (store.loading) {
    return progress('Reading the site profile…');
  }
  if (!store.cpus.length) {
    return [h('div', { class: 'pane' }, empty('No CPU yet', 'The page reaches only the CPUs that you name. Choose how to start.')), Start()];
  }
  const s = all.survey;
  const unread = store.cpus.every((x) => x.classic.state === 'none' && x.plus.state === 'none');
  return [
    s.error && !s.result ? problem(s, () => survey(false)) : null,
    unread && !s.busy ? hint('Nothing was read yet. Read all asks each CPU for its identity and its state.', { class: 'hint mb-2' }) : null,
    c('VTable', { class: 'pane flush', hover: true }, () => [
      h('thead', {}, h('tr', {}, ['Name', 'Address', 'Product', 'Firmware', 'State', 'Answers', ''].map((t) => h('th', { scope: 'col' },
        t || h('span', { class: 'sr' }, 'Open'))))),
      h('tbody', {}, store.cpus.map((cpu, i) => {
        const f = known(cpu) || {};
        return h('tr', { key: i, class: 'pick', ...press(() => open(cpu)) }, [
          h('td', { class: 'strong' }, device(cpu.name)),
          h('td', { class: 'quiet' }, where(cpu)),
          h('td', {}, device(f.orderNumber || f.moduleName || '')),
          h('td', {}, device(f.firmware || '')),
          h('td', {}, state(...health(cpu))),
          h('td', { class: 'quiet' }, ways(cpu)),
          h('td', { class: 'text-right' }, cpu.added ? c('VBtn', { icon: icons.remove, size: 'small', variant: 'text',
            'aria-label': 'Remove ' + cpu.name + ' from the page', title: 'Remove from the page',
            onClick: (e) => { e.stopPropagation(); store.cpus.splice(i, 1); keep(); if (store.route.cpu === cpu) { store.route.cpu = null; } } }) : icon('right'))]);
      }))]),
    s.files.length ? hint('One snapshot for each CPU, with the values that the profile names.', { class: 'hint mt-3' }) : null,
    after(s)];
};

const Checkup = () => {
  const d = all.doctor;
  const checks = d.result ? d.result.checks.filter((x) => x.check !== 'changes') : [];
  const good = checks.filter((x) => x.ok).length;
  return pane('Check-up of this computer', 'Checks the program, its directories, the site profile and the way to each CPU of the profile. Reads only.', [
    h('div', { class: 'row' }, primary('Run', () => d.go('doctor', {}), { prependIcon: icons.run, loading: d.busy })),
    d.busy ? progress('Opening one connection to each CPU…') : null,
    d.error && !d.result ? problem(d) : null,
    d.result ? [h('p', { class: 'my-3' }, state(good === checks.length ? 'ok' : 'warning', good + ' of ' + checks.length + ' checks passed.')),
      table(['Check', 'Result', 'Detail'], checks.map((x) => [device(x.check), state(x.ok ? 'ok' : 'error', x.ok ? 'Passed' : 'Failed'),
        h('div', {}, [h('span', { class: 'wrap device' }, x.detail), x.ok ? null : advice({ hints: x.hints, error: x.detail, code: x.class === 'TIMEOUT' ? 3 : 4 }, 'site/checkup')
          .map((a, i) => h('p', { key: i, class: 'hint' }, a))])]))] : null,
    after(d)]);
};

const Profile = () => {
  const s = all.sites;
  const one = all.site;
  if (!s.job && !s.busy) {
    s.go('site', { list: true });
  }
  return [
    pane('Site profiles', 'A profile names CPUs, addresses and variables. The page works with the profile of its start: ' + (store.info.site || 'none') + '.', [
      s.error ? problem(s) : null,
      s.result ? [facts([['Directory of the profiles', h('span', { class: 'mono wrap' }, s.result.directory)]]),
        s.result.sites.length ? h('div', { class: 'row mt-3' }, select('Check a profile', all, 'profile', s.result.sites, { class: 'field',
          'onUpdate:modelValue': (v) => { all.profile = v; one.go('site', { profile: v }); } }))
          : hint('No profile yet. Make a JSON file in this directory.', { class: 'hint mt-2' })] : progress('Reading the list…'),
      one.error && !one.result ? problem(one) : null,
      one.result ? [h('p', { class: 'my-3' }, state('ok', 'The profile is valid: ' + one.result.cpus.length + (one.result.cpus.length === 1 ? ' CPU' : ' CPUs')
        + (one.result.readOnly ? ', and it refuses every change.' : '.'))),
      table(['CPU', 'Address', 'Names'], one.result.cpus.map((x) => [device(x.name), device(x.host),
        x.addresses.length + ' by address, ' + x.variables.length + ' by name'])),
      one.result.agentWrites.length ? h('p', { class: 'mt-3' }, 'An AI agent may write: ' + one.result.agentWrites.map(plain).join(', ')) : null] : null,
      after(one.job ? one : s)]),
    pane('Work with another profile', 'The page keeps the profile of its start. Stop the program, and start it with the name of the other profile.',
      commandLine('s7 ui --site NAME'))];
};

export const Site = {
  setup: () => () => {
    const at = ['cpus', 'checkup', 'profile'].includes(store.route.tab) ? store.route.tab : 'cpus';
    const s = all.survey;
    const named = store.cpus.some((x) => !x.added);
    return view(store.info.site ? ['Site ', device(store.info.site)] : 'Site', 'The CPUs that you named, and whether this computer reaches them. Reads only.', at === 'cpus' && store.cpus.length ? [
      named ? c('VMenu', { location: 'bottom end' }, { activator: ({ props }) => c('VBtn', { ...props, variant: 'text', icon: icons.more, size: 'small',
        'aria-label': 'More ways to read all' }), default: () => c('VList', { density: 'compact', class: 'menu' }, () => c('VListItem', { prependIcon: icons.camera,
        title: 'Read all and save the values', onClick: () => survey(true) })) }) : null,
      button('Read all', () => survey(false), { prependIcon: icons.refresh, loading: s.busy }),
      primary('Add a CPU', () => connect(null), { prependIcon: icons.add })] : null, [
      tabs(at, [['cpus', 'CPUs', store.cpus.length], ['checkup', 'Check-up'], ['profile', 'Site profiles']], tab),
      h('div', { role: 'tabpanel', key: at }, at === 'cpus' ? Cpus() : at === 'checkup' ? Checkup() : Profile())]);
  }
};
