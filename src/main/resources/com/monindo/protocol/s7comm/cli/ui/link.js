// How the page reaches a CPU: the settings of its connection, what each way gives, and the certificate that the person compared.

import { button, c, caution, facts, field, hint, more, number, primary, problem, progress, select, table, task, term, termed, tick } from './kit.js';
import { ask, run } from './api.js';
import { icons } from './icons.js';
import { facts as known, forget, keep, newCpu, open, say, store } from './store.js';

const { h, reactive, ref } = Vue;

const pick = (link, keys) => Object.fromEntries(keys.filter((k) => link[k] !== undefined).map((k) => [k, link[k]]));
const ROUTE = ['port', 'rack', 'slot', 'type', 'tsaps', 'timeout', 'anomalyReports'];
const SESSION = ['certificate', 'user', 'weakestSecurity', 'publicKey'];

/** The arguments of a command by address, by name, and over both ways. */
export const classic = (cpu) => ({ cpu: cpu.name, ...pick(cpu.link, ROUTE) });
export const named = (cpu) => ({ cpu: cpu.name, ...pick(cpu.link, ['port', 'timeout', 'authority', ...SESSION]) });
export const both = (cpu) => ({ cpu: cpu.name, ...pick(cpu.link, [...ROUTE, ...SESSION]) });

export const weak = (cpu) => Boolean(cpu.link.weakestSecurity && cpu.link.weakestSecurity !== 'tls');
/** Whether the page can open a session by name. */
export const opened = (cpu) => Boolean(cpu.byName || cpu.link.certificate || cpu.link.authority || cpu.trusted || weak(cpu));
/** Whether a way gave an answer, or was not tried yet. */
export const works = (way) => way.state === 'ok';

export const where = (cpu) => [cpu.name === cpu.host ? null : cpu.host, cpu.link.port ? 'port ' + cpu.link.port : null,
  cpu.link.slot !== undefined ? 'slot ' + cpu.link.slot : null].filter(Boolean).join(' · ');

// Reading: the identity and the state, over each way that the page can open.

async function over(way, operation, args) {
  way.state = 'busy';
  const r = await run(operation, args);
  // Code 6: the CPU gives a part, as an S7-1200 does by address.
  Object.assign(way, r.result ? { state: 'ok', facts: r.result, error: null, hints: [], code: r.code }
    : { state: 'failed', facts: null, error: r.error || 'no result', hints: r.hints || [], code: r.code });
}

export function readFacts(cpu) {
  const all = [over(cpu.classic, 'info', classic(cpu))];
  if (opened(cpu)) {
    all.push(over(cpu.plus, 'plus-info', named(cpu)));
  }
  return Promise.all(all);
}

export const reading = (cpu) => cpu.classic.state === 'busy' || cpu.plus.state === 'busy';

/** The state of a CPU, as a kind of chip and a word. */
export function health(cpu) {
  const f = known(cpu);
  if (f) {
    const word = f.state || 'Unknown';
    return [word === 'RUN' ? 'ok' : 'warning', word];
  }
  if (reading(cpu)) {
    return ['busy', 'Reading'];
  }
  const failed = [cpu.classic, cpu.plus].filter((w) => w.state === 'failed');
  return failed.length ? ['error', failed.some((w) => w.code === 3) ? 'No answer' : 'Refused'] : ['quiet', 'Not read'];
}

// The dialog of the connection.

const KEYS = [...ROUTE, ...SESSION, 'authority'];
const form = reactive({ open: false, cpu: null, host: '', error: null });
const search = reactive({ maxSlot: 4 });
let slots = null;

export function connect(cpu) {
  slots = task();
  KEYS.forEach((k) => { form[k] = cpu && cpu.link[k] !== undefined ? cpu.link[k] : ''; });
  Object.assign(form, { open: true, cpu: cpu, host: cpu ? cpu.name : '', error: null });
}

function link() {
  const l = {};
  for (const k of KEYS) {
    const v = ['port', 'rack', 'slot'].includes(k) ? number(form[k]) : form[k];
    if (v !== '' && v !== null && v !== false) {
      l[k] = v;
    }
  }
  return l;
}

const within = (v, low, high) => v === undefined || (Number.isInteger(v) && v >= low && v <= high);

function submit(e) {
  e.preventDefault();
  const l = link();
  const host = form.host.trim();
  form.error = !host ? 'Give an address or a name.' : !within(l.port, 1, 65535) ? 'The port is 1 to 65535.'
    : !within(l.rack, 0, 7) || !within(l.slot, 0, 31) ? 'The rack is 0 to 7, and the slot 0 to 31.'
      : l.certificate && l.authority ? 'Use a certificate or the certificate authority, not both.' : null;
  if (form.error) {
    return;
  }
  let cpu = form.cpu;
  if (cpu) {
    cpu.link = l;
    cpu.trusted = null;
    forget(cpu);
  } else {
    cpu = store.cpus.find((x) => x.name === host && JSON.stringify(x.link) === JSON.stringify(l));
    if (!cpu) {
      store.cpus.push(newCpu(host, l));
      cpu = store.cpus[store.cpus.length - 1];
    }
  }
  keep();
  form.open = false;
  open(cpu);
  readFacts(cpu);
}

const find = () => slots.go('slots', { ...classic({ name: form.host.trim(), link: { ...link(), slot: undefined } }), slot: null,
  maxSlot: number(search.maxSlot) });

/** The dialog for a new CPU, or for the connection of one. */
export const LinkDialog = {
  setup: () => () => c('VDialog', { modelValue: form.open, 'onUpdate:modelValue': (v) => { form.open = v; }, maxWidth: 760, scrollable: true },
    () => c('VCard', {}, () => [
      h('h2', { class: 'dialog-title' }, form.cpu ? 'Connection' : 'Add a CPU'),
      h('div', { class: 'dialog-body' }, [
        form.error ? problem(form.error) : null,
        h('p', { class: 'lead mb-4' }, form.cpu && !form.cpu.added ? 'An empty field takes its value from the site profile.'
          : 'The page reaches only the CPUs that you name. It never searches a network.'),
        h('form', { id: 'link-form', class: 'fields', onSubmit: submit }, [
          field('IP address or host name', form, 'host', { autofocus: !form.cpu, readonly: Boolean(form.cpu), maxlength: 200,
            hint: 'For example 192.0.2.10', term: 'host' }),
          field('Port', form, 'port', { type: 'number', placeholder: '102', persistentPlaceholder: true, term: 'port' }),
          field('Rack', form, 'rack', { type: 'number', placeholder: '0', persistentPlaceholder: true, term: 'rack' }),
          field('Slot', form, 'slot', { type: 'number', placeholder: '1', persistentPlaceholder: true, term: 'slot',
            hint: '1 for most S7-1200 and S7-1500, 2 for an S7-300' }),
          h('div', { class: 'wide' }, [
            h('div', { class: 'row' }, [
              button('Find the slot', find, { prependIcon: icons.search, loading: slots.busy, disabled: !form.host.trim() }),
              h('span', { class: 'hint' }, 'Tries the slots 0 to'), field('', search, 'maxSlot', { type: 'number', min: 0, max: 31,
                'aria-label': 'Last slot to try', class: 'narrow' })]),
            slots.error ? problem(slots) : null,
            slots.result ? table(['Slot ', 'Result', ''], slots.result.slots.map((s) => [s.slot, s.accepted ? 'The CPU accepts it' : s.error,
              s.accepted ? button('Use', () => { form.slot = s.slot; }, { size: 'small' }) : '']), { class: 'pane flush mt-2' }) : null]),
          h('h3', { class: 'wide mt-2' }, termed('By name, for an S7-1200 or S7-1500', 'byName')),
          field('SHA-256 of the certificate', form, 'certificate', { class: 'wide', term: 'certificate',
            hint: 'Leave it empty: the page shows the certificate, and you compare it.' }),
          store.info.authority ? tick('Trust the certificate authority of the start of the program', form, 'authority', { class: 'wide', term: 'authority' }) : null,
          h('p', { class: 'hint wide d-flex align-center' }, [store.info.password ? 'The program has a password for the CPUs that ask for one.'
            : 'The program has no password. A CPU that asks for one refuses the session.', term('password')]),
          h('div', { class: 'wide' }, more(h('div', { class: 'fields' }, [
            select('Kind of connection', form, 'type', [{ title: 'Programming device (default)', value: '' }, { title: 'Programming device', value: 'pg' },
              { title: 'Operator panel', value: 'op' }, { title: 'Basic', value: 'basic' }], { term: 'type' }),
            field('TSAPs, local and remote', form, 'tsaps', { hint: 'For example 03.00,02.00', term: 'tsaps' }),
            field('Time to wait', form, 'timeout', { placeholder: store.info.timeout || '3s', persistentPlaceholder: true,
              hint: 'For example 500ms or 10s', term: 'timeout' }),
            field('User', form, 'user', { term: 'user' }),
            select('Weakest protection of the session', form, 'weakestSecurity', [{ title: 'TLS (default)', value: '' },
              { title: 'Session key, without TLS', value: 'session-key' }, { title: 'None', value: 'none' }], { term: 'weakestSecurity' }),
            field('Public key, for a CPU without TLS', form, 'publicKey', { term: 'publicKey' }),
            form.weakestSecurity && form.weakestSecurity !== 'tls' ? caution('Everybody on the network can read a session without TLS.',
              { class: 'caution wide' }) : null,
            tick('Report answers against the protocol', form, 'anomalyReports', { class: 'wide', term: 'anomalyReports' })])))])]),
      h('div', { class: 'dialog-actions' }, [
        c('VBtn', { variant: 'text', onClick: () => { form.open = false; } }, 'Cancel'),
        c('VBtn', { type: 'submit', form: 'link-form', color: 'primary', variant: 'flat' }, form.cpu ? 'Connect' : 'Add')])]))
};

/** What a view shows in place of names, until the person compared the certificate. It asks where the names are needed. */
export const Trust = {
  props: { cpu: Object },
  setup(props) {
    const read = task();
    const error = ref(null);
    const get = () => read.go('plus-certificate', named(props.cpu));
    const accept = async () => {
      const r = await ask('/api/trust', { job: read.job, sha256: read.result.sha256 });
      error.value = r.error || null;
      if (r.trusted) {
        props.cpu.trusted = read.result.sha256;
        keep();
        say('Trusted until the program ends.');
        readFacts(props.cpu);
      }
    };
    return () => h('div', {}, [
      h('h2', {}, termed('Compare the certificate first', 'certificate')),
      h('p', { class: 'lead' }, 'An S7-1200 or S7-1500 gives its values by name over TLS. Reading the certificate trusts nothing, and sends no password.'),
      read.busy ? progress('Reading the certificate…') : null,
      read.error ? problem(read, get) : null,
      error.value ? problem(error.value) : null,
      read.result ? [facts([['SHA-256', h('span', { class: 'mono wrap' }, read.result.sha256)], ['Subject', read.result.subject],
        ['Issuer', read.result.issuer], ['Valid from', read.result.notBefore], ['Valid until', read.result.notAfter]]),
      h('p', { class: 'my-3' }, 'Compare the SHA-256 with the one in the project of the CPU. Trust it only if they are the same.'),
      h('div', { class: 'row' }, primary('Trust it until the program ends', accept, { prependIcon: icons.key }))]
        : read.busy ? null : h('div', { class: 'row' }, [primary('Read the certificate', get, { prependIcon: icons.key }),
          button('Connection', () => connect(props.cpu), { prependIcon: icons.link })]),
      hint('An older CPU has no TLS. Choose the weakest protection in Connection, under More options.', { class: 'hint mt-3' })]);
  }
};
