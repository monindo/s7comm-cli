// Settings of this computer: the AI agents and their skills, the command line, and about the program.

import { after, brand, button, c, change, commandLine, copy, detailHead, device, empty, facts, field, hint, more, pane, plain, press, problem, progress, select, split, state, table,
  tabs, task, termed, tick, view } from '../kit.js';
import { ask, saveText } from '../api.js';
import { icons } from '../icons.js';
import { arrived, canSave, defaultSite, loadSites, openSite, profileOf, saveSite, sites } from '../sites.js';
import { TABS, say, store, tab } from '../store.js';

const { h, reactive, ref, onMounted } = Vue;
const f = reactive({ skill: null, file: '', agent: 'auto', scope: 'project', force: false, chosen: [], find: '', profile: null });
const t = Object.fromEntries(['version', 'skills', 'act', 'text', 'completion', 'describe', 'site', 'edit'].map((k) => [k, task()]));

const list = () => t.skills.go('skills-list', {});
const alter = async (operation) => {
  const r = await t.act.go(operation, { skills: f.chosen, agent: f.agent, scope: f.scope, force: f.force });
  if (r.result) {
    list();
  }
};
const show = () => t.text.go('skills-show', { skill: f.skill, file: f.file });
const DONE = { 'skills-install': 'installed', 'skills-update': 'updated', 'skills-remove': 'removed' };

const Agent = () => {
  const d = t.skills.result;
  const names = d ? d.skills.map((s) => s.name) : [];
  const one = d && d.skills.find((s) => s.name === f.skill);
  const site = store.info.site ? ['--site', store.info.site] : [];
  const config = JSON.stringify({ mcpServers: { s7: { command: 's7', args: ['mcp', ...site] } } }, null, 2);
  const files = t.act.result ? t.act.result.targets.flatMap((x) => x.files) : [];
  return [
    pane('Connect an agent', 'The agent starts the program itself, and speaks with it. This page does not run it. Without a choice of yours, an agent only reads.', [
      h('pre', { class: 'log' }, config), h('div', { class: 'row mt-2' }, button('Copy the configuration', () => copy(config), { prependIcon: icons.copy })),
      more(table(['Added to the arguments', 'Meaning'], [[h('code', { class: 'mono' }, '--site NAME'), 'The agent reaches only the CPUs of the profile.'],
        [h('code', { class: 'mono' }, '--allow-write'), 'It may write what the profile lists for agents.'],
        [h('code', { class: 'mono' }, '--validate-each-write'), 'A person confirms each write in the application of the agent.']]), 'What an agent may do')]),
    pane('Skills', 'A skill is a text that teaches an agent to use the program safely.', [
      t.skills.error ? problem(t.skills, list) : null,
      d ? [table(['Skill', 'What it is for'], d.skills.map((s) => [h('b', {}, s.name), s.description])),
        h('h3', { class: 'mt-4 mb-2' }, 'Installed on this computer'),
        d.installed.length ? table(['Agent', 'For', 'Directory', 'Version'], d.installed.map((i) => [i.agent, i.scope === 'user' ? 'This user' : 'This project',
          h('span', { class: 'mono wrap' }, device(i.directory)), i.error || i.version])) : hint('None yet.')] : progress('Reading the skills…'),
      h('h3', { class: 'mt-4 mb-2' }, 'Install, update or remove'),
      h('div', { class: 'fields' }, [select('Skills', f, 'chosen', names, { multiple: true, clearable: true, hint: 'Empty: all of them' }),
        select('Agent', f, 'agent', [{ title: 'Each agent of the project', value: 'auto' }, { title: 'Claude', value: 'claude' }, { title: 'Other agents', value: 'generic' }]),
        select('For', f, 'scope', [{ title: 'This project', value: 'project' }, { title: 'This user', value: 'user' }], { term: 'scope' })]),
      more(tick('Also replace files that you changed', f, 'force', { term: 'force' })),
      h('div', { class: 'row mt-3' }, [change('Install…', () => alter('skills-install'), { disabled: t.act.busy }), change('Update…', () => alter('skills-update'), { disabled: t.act.busy }),
        change('Remove…', () => alter('skills-remove'), { disabled: t.act.busy })]),
      hint('The page shows each file, and asks, before anything changes on this computer.', { class: 'hint mt-2' }),
      t.act.busy ? progress('Waits for your answer.') : null,
      t.act.error && !t.act.result ? problem(t.act) : null,
      t.act.result ? [h('p', { class: 'my-3' }, state('ok', files.length + (files.length === 1 ? ' file ' : ' files ') + (DONE[(store.jobs[t.act.job] || {}).operation] || 'handled') + '.')),
        table(['Result', 'File'], files.map((y) => [y.result, h('span', { class: 'mono wrap' }, device(y.path))]))] : null,
      after(t.act)]),
    pane('Read a skill', 'See what a skill tells an agent, before you install it.', [
      h('div', { class: 'fields' }, [select('Skill', f, 'skill', names, { 'onUpdate:modelValue': (v) => { f.skill = v; f.file = ''; show(); } }),
        select('File', f, 'file', [{ title: 'SKILL.md', value: '' }, ...(one ? one.files.map((x) => x.slice(f.skill.length + 1)).filter((x) => x !== 'SKILL.md') : [])],
          { disabled: !one, 'onUpdate:modelValue': (v) => { f.file = v; show(); } })]),
      t.text.error ? problem(t.text) : null,
      t.text.result ? h('pre', { class: 'log text mt-3' }, t.text.result.text) : null])];
};

const flat = (x) => [x, ...x.commands.flatMap(flat)];

const Terminal = () => {
  const d = t.describe.result;
  const text = f.find.trim().toLowerCase();
  const all = d ? flat(d).filter((x) => !text || (x.command + ' ' + x.description + ' ' + x.options.map((o) => o.names.join(' ')).join(' ')).toLowerCase().includes(text)) : [];
  const script = t.completion.result;
  return [
    pane('Commands', 'Everything that the page does, the program also does from a terminal. Each result of the page has the line Command line.', [
      field('Find a command or an option', f, 'find', { class: 'field mb-3 filter', prependInnerIcon: icons.search, hint: 'For example snapshot, or --timeout' }),
      t.describe.error ? problem(t.describe) : !d ? progress('Reading the commands…')
        : c('VExpansionPanels', { variant: 'accordion' }, () => all.map((x) => c('VExpansionPanel', { key: x.command }, () => [
          c('VExpansionPanelTitle', { expandIcon: icons.down, collapseIcon: icons.up }, () => [h('code', { class: 'mono mr-4 text-no-wrap' }, x.command), h('span', { class: 'quiet cut' }, x.description)]),
          c('VExpansionPanelText', {}, () => [h('p', { class: 'mb-3' }, x.description),
            table(['Argument', 'Default', 'Meaning'], [...x.parameters.map((p) => [h('code', { class: 'mono' }, p.label), '', p.description]), ...x.options.map((o) => [
              h('code', { class: 'mono' }, o.names.join(', ') + (o.label ? ' ' + o.label : '')), plain(o.default), o.description])])])])))]),
    pane('Completion for a shell', 'Bash and Zsh complete the commands and the options with this script.', [
      t.completion.error ? problem(t.completion) : null,
      script ? [h('div', { class: 'row' }, [button('Save the script', () => saveText(script.text, 's7_completion.sh', 'text/plain'), { prependIcon: icons.download }),
        button('Copy', () => copy(script.text), { prependIcon: icons.copy })]),
      hint('Load it in the start file of your shell, or try it now:', { class: 'hint mt-3' }), commandLine('source <(s7 completion)'),
      more(h('pre', { class: 'log' }, script.text), 'The script')]
        : h('div', { class: 'row' }, button('Make the script', () => t.completion.go('completion', {}), { loading: t.completion.busy }))])];
};

const parts = ref([]);
const About = () => pane(null, null, [
  brand(true),
  h('p', { class: 'lead mb-4' }, store.brand.purpose),
  facts([['Version', store.info.version], ...(t.version.result ? [...Object.entries(t.version.result.libraries), ['Runs on', t.version.result.runtime]] : []),
    ['Licence', store.brand.licence], ['Copyright', store.brand.copyright], ['Web address', h('span', { class: 'mono' }, store.brand.web)],
    ['Site profile', store.info.site || 'None'], ['Changes', store.info.readOnly ? 'Refused: ' + store.info.readOnly : 'Asked one by one']]),
  h('h2', { class: 'mt-6 mb-2' }, 'Third-party software of this page'),
  table(['Name', 'Version', 'Licence'], parts.value.map((p) => [p.name, p.version, p.licence])),
  h('p', { class: 'hint mt-4' }, store.brand.notice)]);

const FROM = { start: 'The start of the program', profile: 'The site profile', session: 'This session', default: 'The default of the program' };
const s = reactive({ timeout: '', error: null });

/** Changes a setting for this session: no file changes. */
async function use(timeout, reports) {
  const r = await ask('/api/session', { timeout: timeout || null, anomalyReports: Boolean(reports) });
  s.error = r.error || null;
  if (!r.error) {
    await arrived(r);
    s.timeout = r.timeout.value || '';
  }
}
const own = (x) => x.from === 'session' || x.from === 'start';

/** Changes a profile. The program shows what it writes, and asks. */
async function edit(operation, args, text) {
  const r = await t.edit.go(operation, args);
  if (r.code === 0) {
    say(text);
    await loadSites();
  }
  return r;
}

async function saveSettings() {
  const { site, timeout, anomalyReports: reports } = store.info;
  const r = await edit('site-set', { profile: site, siteTimeout: own(timeout) ? timeout.value : null, reports: own(reports) && reports.value }, 'Saved to the site ' + site + '.');
  if (r.code === 0) {
    use(null, false);
  }
}

const Always = (name) => (defaultSite() === name ? button('Ask at each start', () => edit('site-use', { none: true }, 'The page asks for the site at each start.'))
  : button('Open ' + name + ' at each start', () => edit('site-use', { profile: name }, 'The page opens ' + name + ' at each start.')));

const Session = () => {
  const { site, saved, timeout, anomalyReports: reports, memory } = store.info;
  const differs = own(timeout) || own(reports);
  return [
    pane('Settings of this session', 'They count for each CPU that has no setting of its own, until the program ends.', [
      table(['Setting', 'Value', 'Where it comes from'], [
        ['Site', site ? device(site) : 'None', site ? (saved ? 'A profile of this computer' : 'A file that the start named') : ''],
        [termed('Time to wait', 'timeout'), timeout.value || '3 s by address, 5 s by name', FROM[timeout.from]],
        [termed('Reports of answers against the protocol', 'anomalyReports'), reports.value ? 'On' : 'Off', FROM[reports.from]],
        ['Changes', store.info.readOnly ? 'Refused' : 'Asked one by one', store.info.readOnly ? 'Locked: ' + store.info.readOnly : FROM.default],
        ['Certificate authority', store.info.authority ? 'Yes' : 'None', FROM.start], ['Password for the CPUs', store.info.password ? 'Yes' : 'None', 'The environment of the program'],
        ['Configurations to serve', store.info.configs.length ? store.info.configs.join(', ') : 'None', FROM.start]]),
      h('form', { class: 'row mt-4', onSubmit: (e) => { e.preventDefault(); use(s.timeout.trim(), own(reports) && reports.value); } }, [
        field('Time to wait', s, 'timeout', { class: 'field', hint: 'For example 500ms or 10s' }), c('VBtn', { type: 'submit', variant: 'outlined' }, 'Use it now')]),
      c('VCheckbox', { label: 'Report answers against the protocol', hideDetails: true, color: 'primary', modelValue: Boolean(reports.value), disabled: reports.from === 'profile',
        'onUpdate:modelValue': (v) => use(own(timeout) ? timeout.value : null, v) }),
      s.error ? problem(s.error) : null,
      saved && differs ? h('div', { class: 'differs mt-3' }, [h('p', { class: 'mb-2' }, 'This session differs from the site profile.'),
        canSave() ? null : hint('The profile is read-only: the page does not change it.'),
        h('div', { class: 'row' }, [canSave() ? button('Save to ' + site + '…', saveSettings) : null, button('Use the profile again', () => use(null, false))])]) : null,
      t.edit.error ? problem(t.edit) : null]),
    pane('The next start', null, [
      h('p', { class: 'mb-3' }, defaultSite() ? ['The page opens the site ', h('b', {}, device(defaultSite())), '. The command line takes it too.'] : 'The page asks for the site, and connects to nothing before.'),
      h('div', { class: 'row' }, [saved ? Always(site) : null, defaultSite() && defaultSite() !== site ? button('Ask at each start', () => edit('site-use', { none: true }, 'The page asks for the site at each start.')) : null,
        !site ? button('Save as a site…', saveSite, { prependIcon: icons.site }) : null])]),
    pane('What the page keeps', 'The look, the interval of Live, and the names of the last sites and CPUs. No value, no password and no certificate. The program sends this file to nobody.', [
      facts([['File', h('span', { class: 'mono wrap' }, memory.file)], ['Last sites and CPUs', (memory.recent || []).map((r) => r.site || r.host).join(', ') || 'None']]),
      h('div', { class: 'row mt-3' }, button('Forget the last sites and devices', async () => { await ask('/api/memory', { forget: true }); Object.assign(store.info.memory, { recent: [], lastSite: null }); say('Forgotten.'); }))])];
};

const e = reactive({ name: null, description: '', timeout: '', reports: false, lock: false });

function choose(name) {
  const p = profileOf(name);
  f.profile = name;
  t.site.go('site', { profile: name }).then((r) => {
    Object.assign(e, { name: name, description: (p && p.description) || '', timeout: (r.result && r.result.timeout) || '', reports: Boolean(r.result && r.result.anomalyReports), lock: false });
  });
}

const Detail = (p) => {
  const one = t.site;
  const d = one.result;
  const after_ = async (operation, args, text) => { const r = await edit(operation, args, text); if (r.code === 0) { choose(p.name); } };
  const save = () => after_('site-set', { profile: p.name, description: e.description.trim() || null, siteTimeout: e.timeout.trim() || null, reports: e.reports, noReports: !e.reports && d.anomalyReports, lock: e.lock },
    'Saved: the site ' + p.name + '.');
  return [detailHead(device(p.name), () => { f.profile = null; }),
    one.busy ? progress('Reading the profile…') : null,
    one.error && !d ? problem(one) : null,
    d ? [h('p', { class: 'my-3' }, state('ok', 'The profile is valid: ' + d.cpus.length + (d.cpus.length === 1 ? ' CPU' : ' CPUs') + (d.readOnly ? ', and it refuses every change.' : '.'))),
      h('div', { class: 'row mb-3' }, [store.info.site === p.name ? state('ok', 'open') : button('Open', () => openSite(p.name)), Always(p.name)]),
      table(['CPU', 'Address', 'Names', ''], d.cpus.map((x) => [device(x.name), device(x.host), x.addresses.length + ' by address, ' + x.variables.length + ' by name',
        p.readOnly ? '' : c('VBtn', { icon: icons.remove, size: 'small', variant: 'text', 'aria-label': 'Remove ' + x.name + ' from the site…', title: 'Remove from the site…',
          onClick: () => after_('site-set', { profile: p.name, removeCpus: [x.name] }, 'Removed: ' + x.name + '.') })])),
      h('p', { class: 'mt-3' }, d.agentWrites.length ? 'An AI agent may write: ' + d.agentWrites.map(plain).join(', ') + '. Only the file changes this.' : 'An AI agent may write nothing. Only the file changes this.'),
      p.readOnly ? hint('This profile is read-only: the page does not change it. A person removes the lock in the file.', { class: 'hint mt-3' }) : [
        h('div', { class: 'stack mt-4' }, [field('Description', e, 'description', { maxlength: 200 }), field('Time to wait', e, 'timeout', { hint: 'For each CPU without its own', term: 'timeout' }),
          tick('Report answers against the protocol', e, 'reports', { term: 'anomalyReports' }), tick('Refuse every change of this site', e, 'lock', { term: 'siteLock' })]),
        h('div', { class: 'row mt-3' }, [button('Save…', save), store.info.site === p.name ? null
          : button('Delete…', async () => { const r = await edit('site-remove', { profile: p.name }, 'Deleted: the site ' + p.name + '.'); if (r.code === 0) { f.profile = null; } })])]] : null,
    t.edit.error ? problem(t.edit) : null, after(one)];
};

const Profile = () => {
  const list = sites.result ? sites.result.profiles : [];
  const p = f.profile && list.find((x) => x.name === f.profile);
  return [
    h('div', { class: 'row mb-3' }, [button('Add a site', saveSite, { prependIcon: icons.add }), c('VSpacer'), hint('Each profile is a file of this computer.')]),
    sites.error && !sites.result ? problem(sites, loadSites) : null,
    split(!sites.result ? progress('Reading the list…') : !list.length ? h('div', { class: 'pane' }, empty('No site yet', 'A site names the CPUs of one place, for example of one customer.'))
      : c('VTable', { class: 'pane flush', hover: true, fixedHeader: list.length > 12, height: list.length > 12 ? 520 : undefined }, () => [
        h('thead', {}, h('tr', {}, ['Name', 'Description', 'CPUs', 'Changes', 'At each start'].map((x) => h('th', { scope: 'col' }, x)))),
        h('tbody', {}, list.map((x) => h('tr', { key: x.name, class: ['pick', f.profile === x.name ? 'picked' : ''], 'data-name': x.name, ...press(() => choose(x.name)) }, [
          h('td', { class: 'strong' }, device(x.name)), h('td', {}, x.error ? state('error', 'not valid') : device(x.description || '')), h('td', {}, plain(x.cpus)),
          h('td', {}, x.error ? '' : x.readOnly ? 'read-only' : 'ask first'), h('td', {}, x.default ? state('ok', 'opens') : '')])))]),
    p ? Detail(p) : null, () => { f.profile = null; }),
    sites.result ? facts([['Directory of the profiles', h('span', { class: 'mono wrap' }, sites.result.directory)]]) : null];
};

const LOADS = { session: () => { s.timeout = store.info.timeout.value || ''; loadSites(); }, profiles: loadSites, agent: () => t.skills.result || list(), terminal: () => t.describe.result || t.describe.go('describe', {}), about: () => t.version.result || t.version.go('version', {}) };

export const Settings = {
  setup() {
    onMounted(async () => {
      parts.value = (await (await fetch('/vendor/manifest.json', { credentials: 'same-origin' })).json()).components;
    });
    let loaded = null;
    return () => {
      const at = store.route.tab;
      if (loaded !== at) {
        loaded = at;
        LOADS[at]();
      }
      return view('Settings', 'This session, the sites, and how other programs of this computer use this one. Nothing here reaches a CPU.', null, [
        tabs(at, TABS.settings, tab), h('div', { role: 'tabpanel', key: at }, at === 'session' ? Session() : at === 'profiles' ? Profile() : at === 'agent' ? Agent() : at === 'terminal' ? Terminal() : About())]);
    };
  }
};
