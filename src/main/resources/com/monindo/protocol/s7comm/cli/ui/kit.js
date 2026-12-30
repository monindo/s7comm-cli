// Small helpers for the render functions: the parts that every view is made of.

import { cancel, run, save, upload } from './api.js';
import { TERMS, advice, topic } from './help.js';
import { icons } from './icons.js';
import { go, store, say } from './store.js';

const { h } = Vue;
const V = Vuetify.components || Vuetify;

/** A component of Vuetify, with its children in the default slot, or with an object of slots. */
export function c(name, props, children) {
  const slots = children === undefined || typeof children === 'function' || (children && children.constructor === Object && !children.__v_isVNode)
    ? children : () => children;
  return h(V[name], props, slots);
}

export const icon = (name, props) => c('VIcon', { icon: icons[name], ...props });

/** A text of a device: alone in its direction, cut by the style, whole in the title. */
export const device = (text, props) => h('span', { class: 'device', title: String(text), ...props }, String(text));

export function plain(v) {
  if (v === null || v === undefined || v === '') {
    return '';
  }
  return Array.isArray(v) ? v.map(plain).join(' ') : typeof v === 'object' ? JSON.stringify(v) : String(v);
}

/** A term of the protocol: a small button that opens its note on a click and on focus. */
export function term(key) {
  return noted(TERMS[key], (props) => c('VBtn', { ...props, icon: icons.info, size: 'x-small', variant: 'text', density: 'comfortable', class: 'term',
    'aria-label': 'About: ' + TERMS[key][0] }));
}

/** The text of a note: [title, text, example]. */
export const note = ([title, text, example]) => h('div', { class: 'note', role: 'note' }, [h('h3', {}, title), h('p', {}, text),
  example ? h('p', { class: 'example' }, 'Example: ' + example) : null]);

/** A control that opens a note on a click and on focus. */
export const noted = (about, control_) => c('VMenu', { openOnClick: true, openOnFocus: true, closeOnContentClick: false, location: 'bottom', maxWidth: 340, offset: 4 }, {
  activator: ({ props }) => control_(props), default: () => note(about) });

/** A text with the note of its term after it. */
export const termed = (text, key) => h('span', { class: 'd-inline-flex align-center' }, [text, term(key)]);

/** Fields of a form. The model keeps the value under its key. A field can have a hint with an example, and a term. */
const model = (m, key) => ({ modelValue: m[key], 'onUpdate:modelValue': (v) => { m[key] = v === null ? '' : v; } });
function control(name, label, m, key, more) {
  const { term: about, hint, ...props } = more || {};
  return c(name, { label: label, variant: 'outlined', hideDetails: 'auto', ...(hint ? { hint: hint, persistentHint: true } : {}),
    ...model(m, key), ...props }, about ? { 'append-inner': () => term(about) } : undefined);
}
export const field = (label, m, key, props) => control('VTextField', label, m, key, { maxlength: 1000, ...props });
export const area = (label, m, key, props) => control('VTextarea', label, m, key, { rows: 3, class: 'mono-field', ...props });
export const select = (label, m, key, items, props) => control('VSelect', label, m, key, { items: items, ...props });
export const tick = (label, m, key, props) => {
  const { term: about, ...more } = props || {};
  return h('div', { class: ['d-flex align-center', more.class || ''] }, [c('VCheckbox', { label: label, hideDetails: true, color: 'primary',
    ...model(m, key), ...more, class: 'flex-grow-0' }), about ? term(about) : null]);
};
/** A button that reads, or that works in the page. */
export const button = (text, action, props) => c('VBtn', { variant: 'outlined', onClick: action, ...props }, text);
/** A button for the main thing of a view. */
export const primary = (text, action, props) => c('VBtn', { variant: 'flat', color: 'primary', onClick: action, ...props }, text);
/** A button that can change a CPU: its text ends with "…", and a confirmation with the plan follows. */
export const change = (text, action, props) => c('VBtn', { variant: 'outlined', color: 'primary', onClick: action, ...props }, text);
/** Whether the person already works in a field of this dialog: then the focus stays there, or their keys are lost. */
const taken = (e) => { const at = document.activeElement; const dialog = e.closest('.v-overlay__content'); return Boolean(dialog && dialog.contains(at) && at.matches('input, textarea')); };
/** For the field that a dialog starts with. The focus comes one time: the autofocus of the library comes again, also while the person types elsewhere. */
export const begin = { onVnodeMounted: (v) => { const e = v.el; setTimeout(() => { if (e && e.isConnected && !taken(e)) { e.querySelector('input').focus({ preventScroll: true }); } }, 60); } };
/** For "Cancel" of a question: it has the focus when the dialog comes, so Enter sends nothing. */
export const first = { onVnodeMounted: (v) => { const e = v.el; setTimeout(() => { if (e && e.isConnected && !taken(e)) { e.focus({ preventScroll: true }); } }, 60); } };
/** What a change gave, under its control: a state and one sentence with the result and the way back. */
export const did = (text) => (text ? h('p', { class: 'did wrap', role: 'status' }, state('ok', text)) : null);

/** One line under a control: what to enter, with an example. */
export const hint = (text, props) => h('p', { class: 'hint', ...props }, text);

/** The words of a field with several lines or spaces. */
export const words = (text) => String(text || '').split(/[\n;]+/).map((x) => x.trim()).filter(Boolean);
export const number = (text) => (text === '' || text === null || text === undefined ? null : Number(text));

/** A view: its title, one sentence about it, and its main action at the right. */
export const view = (title, lead, actions, children) => h('div', { class: 'view' }, [
  h('header', { class: 'view-head' }, [h('div', { class: 'grow' }, [h('h1', {}, title), lead ? h('p', { class: 'lead' }, lead) : null]),
    h('div', { class: 'actions' }, actions)]),
  children]);

/** The tabs under the title of a view. An entry is [id, text] or [id, text, count]. */
export const tabs = (current, list, pick) => c('VTabs', { modelValue: current, 'onUpdate:modelValue': pick, color: 'primary', class: 'tabs',
  height: 40 }, () => list.map(([id, text, count]) => c('VTab', { value: id, key: id }, () => [text,
  count ? h('span', { class: 'count' }, String(count)) : null])));

/** A pane is one task: its title, one sentence, its controls, its result. */
export const pane = (title, lead, children, props) => h('section', { class: 'pane', ...props }, [
  title ? h('h2', {}, title) : null, lead ? h('p', { class: 'lead' }, lead) : null, children]);

/** Options that few people need. */
export const more = (children, text) => h('details', { class: 'more' }, [h('summary', {}, text || 'More options'), h('div', { class: 'more-body' }, children)]);

/** A small table. Each row is a list of children. A head that ends with a space is one of figures. */
export const table = (heads, rows, props) => c('VTable', { class: 'pane flush', ...props }, () => [
  h('thead', {}, h('tr', {}, heads.map((t) => h('th', { scope: 'col', class: t.endsWith(' ') ? 'num' : '' }, t === '' ? h('span', { class: 'sr' }, 'Actions') : t.trim())))),
  h('tbody', {}, rows.map((r, i) => h('tr', { key: i }, r.map((x, n) => h('td', { class: heads[n] && heads[n].endsWith(' ') ? 'num' : '' }, x)))))]);

export const progress = (text) => h('div', { class: 'busy', role: 'status' }, [c('VProgressCircular', { indeterminate: true, size: 16, width: 2,
  color: 'primary' }), text || 'Working…']);

/** One operation of a view: whether it runs, and what it gave. */
export function task() {
  const t = Vue.reactive({ operation: null, busy: false, error: null, code: null, hints: [], notes: null, result: null, files: [], job: null, command: null });
  t.go = async (operation, args) => {
    Object.assign(t, { operation: operation, busy: true, error: null, code: null, hints: [], notes: null, result: null, files: [], job: null, command: null });
    const r = await run(operation, args, (id) => { t.job = id; });
    // A no of the person to the question is no failure: the page says "Not sent." once.
    Object.assign(t, { busy: false, error: r.declined ? null : r.cancelled && !r.error ? 'Stopped.' : r.error, code: r.code, hints: r.hints || [], notes: r.declined ? null : r.notes,
      result: r.result, files: r.files || [], command: r.command || null });
    return r;
  };
  t.stop = () => cancel({ job: t.job });
  return t;
}

/** The marks of the block of a task: a check of the page finds the task and its state by them. */
export const mark = (t, operation) => ({ 'data-operation': t.operation || operation, 'data-state': t.busy ? 'running' : t.result || t.error || t.code !== null ? 'ended' : 'idle',
  'data-code': t.code === null ? undefined : String(t.code) });

const SAVE = { json: 'Save JSON', csv: 'Save CSV', md: 'Save report', xml: 'Save JUnit', jsonl: 'Save the log', bin: 'Save the block' };

/** The files of a result, to save. */
export const downloads = (files, names, job) => (files && files.length ? h('div', { class: 'row mt-3' }, [files.map((f) => button(
  (names && names[f.name]) || SAVE[f.name.split('.').pop()] || 'Save ' + f.name, () => save('/api/files/' + f.file, f.name),
  { key: f.file, prependIcon: icons.download, title: f.name })),
files.length > 1 && job ? button('Save all ' + files.length + ' as one archive', () => save('/api/jobs/' + job + '/archive', 'files.zip'),
  { key: 'all', prependIcon: icons.download }) : null]) : null);

/** A button that takes a file of the person. */
export const chooser = (text, accept, taken) => h('label', { class: 'chooser' }, [icon('upload', { size: 'small' }), text,
  h('input', { type: 'file', accept: accept, class: 'hidden-input', onChange: async (e) => {
    const file = e.target.files[0];
    e.target.value = '';
    if (file) {
      const r = await upload(file);
      if (r.file) {
        store.uploads.push({ ...r, at: Date.now() });
        taken(r);
      } else {
        say(r.error, true);
      }
    }
  } })]);

/** A value before and the one after it. */
export const fromTo = (before, after) => h('span', { class: 'from-to' }, [before === null || before === undefined
  ? h('span', { class: 'quiet' }, 'not read') : device(plain(before)), icon('arrow', { size: 'x-small', class: 'mx-1', 'aria-label': 'becomes' }),
h('b', {}, device(plain(after)))]);

/** Everything that a question asks: the person confirms exactly this list. */
export const items = (question) => {
  const values = question.items.some((i) => i.target && question.kind === 'change');
  const several = new Set(question.items.map((i) => i.cpu)).size > 1;
  return values ? c('VTable', { class: 'pane flush plan', fixedHeader: true }, () => [
    h('thead', {}, h('tr', {}, [...(several ? ['CPU'] : []), 'What', 'Value now', 'New value'].map((t) => h('th', { scope: 'col', class: t.includes('alue') ? 'num' : '' }, t)))),
    h('tbody', {}, question.items.map((i, n) => h('tr', { key: n }, [several ? h('td', {}, device(i.cpu)) : null,
      ...(i.target ? [h('td', { class: 'mono' }, device(i.target)), h('td', { class: 'num' }, i.before === null || i.before === undefined ? h('span', { class: 'quiet' }, 'not read')
        : device(plain(i.before))),
        h('td', { class: 'num strong' }, device(plain(i.value)))] : [h('td', { colspan: 3 }, device(i.text))])])))])
    : question.kind === 'files' && question.items.length > 1 && new Set(question.items.map((i) => i.target)).size === 1
      ? [h('p', { class: 'mono wrap mb-2' }, device(question.items[0].target)), h('ul', { class: 'plain-list' }, question.items.map((i, n) => h('li', { key: n, class: 'wrap' }, device(i.text))))]
    : h('ul', { class: 'plain-list' }, question.items.map((i, n) => h('li', { key: n, class: 'wrap' }, [
      question.kind === 'files' ? [h('b', {}, i.text), ' ', h('span', { class: 'mono' }, device(i.target))]
        : question.kind === 'certificate' ? ['SHA-256 ', h('span', { class: 'mono' }, device(i.target))] : device(i.text)])));
};

const STATES = { ok: ['good', 'success'], warning: ['warning', 'warning'], error: ['bad', 'error'], quiet: ['unknown', 'secondary'] };

/** A state: always an icon and a word. */
export function state(kind, word, props) {
  const mark = kind === 'busy' ? c('VProgressCircular', { indeterminate: true, size: 12, width: 2, color: 'primary' })
    : icon(STATES[kind][0], { color: STATES[kind][1], size: 'small' });
  return h('span', { class: 'chip chip-' + kind, ...props }, [mark, h('span', {}, word)]);
}

export function brand(large) {
  return h('span', { class: large ? 'brand large' : 'brand' }, [store.brand.vendor, h('span', { class: 'tool' }, store.brand.tool)]);
}

/** An empty view: what this is, and the next action. */
export function empty(title, text, action, props) {
  return h('div', { class: 'empty', ...props }, [h('p', { class: 'empty-title' }, title), h('p', { class: 'lead' }, text),
    action ? h('div', { class: 'row center' }, action) : null]);
}

/**
 * What went wrong, then what to do. The failure is a text, or what an operation gave: its error, its code and its likely causes.
 */
export function problem(failure, again, extra) {
  const f = typeof failure === 'string' ? { error: failure } : failure;
  const todo = advice(f, topic(store.route)[0]);
  // What the command says has no full stop at its end.
  return h('div', { class: 'problem', role: 'alert' }, [icon('bad', { color: 'error', size: 'small', class: 'mt-1' }), h('div', { class: 'grow' }, [
    h('p', { class: 'wrap' }, String(f.error || 'It gave no result').replace(/[.\s]*$/, '.')),
    todo.length || extra ? h('div', { class: 'todo' }, [h('b', {}, 'What to do'), todo.length === 1 && !extra ? h('p', {}, todo[0])
      : h('ul', {}, [...todo, ...(extra ? [extra] : [])].map((x, i) => h('li', { key: i }, x)))]) : null]),
  f.code === 3 && store.info.chosen && !(store.route.view === 'checks' && store.route.tab === 'setup')
    ? c('VBtn', { variant: 'text', size: 'small', onClick: () => go('checks', 'setup') }, 'Check the setup') : null,
  again ? c('VBtn', { variant: 'text', size: 'small', onClick: again }, 'Try again') : null]);
}

/** A note that warns before a choice. */
export const caution = (text, props) => h('p', { class: 'caution', role: 'alert', ...props }, [icon('warning', { color: 'warning', size: 'small' }),
  h('span', {}, text)]);

export const facts = (pairs) => h('dl', { class: 'facts' }, pairs.filter(([, v]) => v && v.__v_isVNode ? true : plain(v) !== '')
  .flatMap(([k, v]) => [h('dt', {}, k), h('dd', { class: 'device' }, v && v.__v_isVNode ? [v] : plain(v))]));

export async function copy(text) {
  try {
    await navigator.clipboard.writeText(text);
    say('Copied.');
  } catch (e) {
    say('The browser refused to copy.', true);
  }
}

/** The same request for a terminal: one folded line, ready to copy. */
export const commandLine = (text) => (text ? h('details', { class: 'more cli' }, [h('summary', {}, 'Command line'), h('div', { class: 'd-flex align-center ga-1' }, [
  h('code', { class: 'mono wrap grow' }, text),
  c('VBtn', { icon: icons.copy, size: 'x-small', variant: 'text', 'aria-label': 'Copy the command line', onClick: () => copy(text) })])]) : null);

/** What follows the data of a result: the files to save, then the command line. */
export const after = (t, names) => [downloads(t.files, names, t.job), commandLine(t.command)];

/** Enter and space do what a click does. The arrows go to the row before and after. */
export const press = (action) => ({
  tabindex: 0, onClick: action,
  onKeydown: (e) => {
    if (e.target !== e.currentTarget) {
      return;
    }
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      action();
    } else if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      const next = e.key === 'ArrowDown' ? e.currentTarget.nextElementSibling : e.currentTarget.previousElementSibling;
      if (next && next.tabIndex >= 0) {
        e.preventDefault();
        next.focus();
      }
    }
  }
});

/** A list at the left, and the detail of one of its rows at the right. Esc closes the detail. */
export const split = (list, detail, close) => h('div', { class: ['split', detail ? 'with-detail' : ''], onKeydown: (e) => {
  if (e.key === 'Escape' && detail && close) {
    e.stopPropagation();
    close();
  }
} }, [h('div', { class: 'split-list', 'data-list': '' }, list), detail ? h('aside', { class: 'pane detail', 'data-detail': '', 'aria-label': 'Detail' }, detail) : null]);

/** The head of a detail pane: its title, and the button that closes it. */
export const detailHead = (title, close) => h('div', { class: 'd-flex align-start ga-2' }, [h('h2', { class: 'grow wrap' }, title),
  c('VBtn', { icon: icons.close, size: 'x-small', variant: 'text', 'aria-label': 'Close the detail', onClick: close })]);

/** One line that says why the controls of a change are absent. */
export const locked = () => (store.info.readOnly ? h('p', { class: 'hint d-flex align-center ga-1' }, [icon('lock', { size: 'x-small' }),
  'No change from this page: ' + store.info.readOnly + '.']) : null);

export function age(at, now) {
  const s = Math.max(0, Math.round((now - at) / 1000));
  return s < 2 ? 'now' : s < 60 ? s + ' s ago' : s < 3600 ? Math.floor(s / 60) + ' min ago' : Math.floor(s / 3600) + ' h ago';
}

const two = (n) => String(n).padStart(2, '0');
/** A date and a time of this computer, in the same form everywhere: 2026-12-28 14:05. */
export const stamp = (d) => d.getFullYear() + '-' + two(d.getMonth() + 1) + '-' + two(d.getDate()) + ' ' + two(d.getHours()) + ':' + two(d.getMinutes());

export const time = (text) => { const d = new Date(text); return Number.isNaN(d.getTime()) ? String(text || '') : d.toLocaleString(); };
