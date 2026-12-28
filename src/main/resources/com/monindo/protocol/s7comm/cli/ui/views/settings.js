// Settings of this computer: the AI agents and their skills, the command line, and about the program.

import { after, brand, button, c, change, commandLine, copy, device, facts, field, hint, more, pane, plain, problem, progress, select, state, table, tabs,
  task, tick, view } from '../kit.js';
import { saveText } from '../api.js';
import { icons } from '../icons.js';
import { store, tab } from '../store.js';

const { h, reactive, ref, onMounted } = Vue;
const f = reactive({ skill: null, file: '', agent: 'auto', scope: 'project', force: false, chosen: [], find: '' });
const t = Object.fromEntries(['version', 'skills', 'act', 'text', 'completion', 'describe'].map((k) => [k, task()]));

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

const TABS = [['agent', 'AI agents'], ['terminal', 'Command line'], ['about', 'About']];
const LOADS = { agent: () => t.skills.result || list(), terminal: () => t.describe.result || t.describe.go('describe', {}), about: () => t.version.result || t.version.go('version', {}) };

export const Settings = {
  setup() {
    onMounted(async () => {
      parts.value = (await (await fetch('/vendor/manifest.json', { credentials: 'same-origin' })).json()).components;
    });
    let loaded = null;
    return () => {
      const at = TABS.some(([id]) => id === store.route.tab) ? store.route.tab : 'agent';
      if (loaded !== at) {
        loaded = at;
        LOADS[at]();
      }
      return view('Settings', 'How other programs of this computer use this one, and about the program. Nothing here reaches a CPU.', null, [
        tabs(at, TABS, tab), h('div', { role: 'tabpanel', key: at }, at === 'agent' ? Agent() : at === 'terminal' ? Terminal() : About())]);
    };
  }
};
