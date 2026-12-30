// One CPU: what it is and how it is, then its values, its program and its checks.

import { after, age, button, c, change, device, did, empty, facts, field, hint, locked, more, pane, plain, problem, progress, select, state, tabs,
  task, term, termed, time, view } from '../kit.js';
import { save } from '../api.js';
import { Trust, chips, classic, connect, mode, named, opened, readFacts, reading, weak, where, works } from '../link.js';
import { icons } from '../icons.js';
import { addToSite, canSave, saveSite } from '../sites.js';
import { TABS, close, facts as known, go, keep, say, store, tab } from '../store.js';
import { Pace, Values, readValues, still, toggle } from '../values.js';
import { changesOf } from './changes.js';
import { Checks } from './checks.js';

const { h, reactive, computed, ref, watch, onUnmounted } = Vue;

// The state and the clock. Each change asks for the name of the CPU.

const act = task();
const clock = reactive({ time: '' });
// What the last change of the state or of the clock gave, and for which CPU. It shows under its control, in Overview.
const done = reactive({ cpu: null, state: null, clock: null });
const DONE = { stop: 'Stopped', start: 'Started', warm: 'Restarted', cold: 'Restarted, the retentive data is deleted' };
/** Whether the panes State and Clock of this CPU are on the screen. Else the control was in a menu, and it is gone. */
const inSight = (cpu) => store.route.view === 'device' && store.route.cpu === cpu && store.route.tab === 'overview';

/** A stop and a start go by address when that way works: it also has the restarts. */
const byName = (cpu) => !works(cpu.classic) && works(cpu.plus);

async function control(cpu, action) {
  Object.assign(done, { cpu: cpu, state: null, clock: null });
  const r = await act.go(byName(cpu) ? 'plus-cpu' : 'cpu', { ...(byName(cpu) ? named(cpu) : classic(cpu)), action: action });
  await readFacts(cpu);
  if (r.code === 0) {
    const text = DONE[action] + ': ' + cpu.name + ' is in ' + ((known(cpu) || {}).state || 'an unknown state') + ' now. '
      + (action === 'stop' ? (byName(cpu) ? 'Start the CPU' : 'A warm restart') + ' starts it again.' : 'No way back.');
    done.state = text;
    if (!inSight(cpu)) {
      say(text);
    }
  }
}

async function setClock(cpu, to) {
  Object.assign(done, { cpu: cpu, state: null, clock: null });
  const r = await act.go('clock-set', { ...classic(cpu), set: to || 'now' });
  if (r.code === 0) {
    const now = await task().go('clock', classic(cpu));
    const text = 'Set: the clock of ' + cpu.name + ' is ' + (now.result ? String(now.result.clock).replace('T', ' ').replace(/\.\d+$/, '') : 'set') + ' now. No way back: set it again.';
    done.clock = text;
    if (!inSight(cpu)) {
      say(text);
    }
    readFacts(cpu);
  }
}

/** The changes of the whole CPU that this way permits: [text, action, term, danger]. */
function controls(cpu) {
  if (store.info.readOnly || !(works(cpu.classic) || works(cpu.plus))) {
    return [];
  }
  const all = byName(cpu) ? [['Stop the CPU…', () => control(cpu, 'stop'), 'stop', true], ['Start the CPU…', () => control(cpu, 'start'), 'state', false]]
    : [['Stop the CPU…', () => control(cpu, 'stop'), 'stop', true], ['Warm restart…', () => control(cpu, 'warm'), 'warm', false],
      ['Cold restart…', () => control(cpu, 'cold'), 'cold', true]];
  // A CPU that runs can stop, and a CPU that is stopped can start. With another state, the person chooses.
  const now = (known(cpu) || {}).state;
  return now === 'RUN' ? all.slice(0, 1) : now === 'STOP' ? all.slice(1) : all;
}

function leave(cpu) {
  still(cpu);
  store.cpus.splice(store.cpus.indexOf(cpu), 1);
  keep();
  close();
}

const More = (cpu) => c('VMenu', { location: 'bottom end' }, {
  activator: ({ props }) => c('VBtn', { ...props, variant: 'outlined', appendIcon: icons.down }, 'More'),
  default: () => c('VList', { density: 'compact', class: 'menu' }, () => [
    c('VListItem', { prependIcon: icons.link, title: 'Connection', onClick: () => connect(cpu) }),
    c('VListItem', { prependIcon: icons.camera, title: 'Take a snapshot', onClick: () => go('compare') }),
    c('VListItem', { prependIcon: icons.compare, title: 'Compare with a snapshot', onClick: () => go('compare') }),
    c('VListItem', { prependIcon: icons.changes, title: 'Changes sent to this CPU', onClick: () => changesOf(cpu) }),
    store.info.readOnly || !works(cpu.classic) ? null : c('VListItem', { prependIcon: icons.clock, title: 'Set the clock to the time of this computer…',
      onClick: () => setClock(cpu, 'now') }),
    controls(cpu).map(([text, action, , danger]) => c('VListItem', { key: text, prependIcon: danger ? icons.power : icons.restart, title: text, onClick: action })),
    cpu.saved ? null : store.info.site ? canSave() ? c('VListItem', { prependIcon: icons.site, title: 'Add to the site…', onClick: () => addToSite(cpu) }) : null
      : c('VListItem', { prependIcon: icons.site, title: 'Save as a site…', onClick: saveSite }),
    cpu.added ? c('VListItem', { prependIcon: icons.remove, title: 'Remove from the page', onClick: () => leave(cpu) }) : null])
});

// Overview.

const short = (sha) => (sha && sha.length > 20 ? sha.slice(0, 8) + '…' + sha.slice(-8) : sha);
const REFUSED = { orderNumber: 'the order number', firmware: 'the firmware', stationName: 'the name of the station', moduleName: 'the name of the module',
  moduleType: 'the type', serialNumber: 'the serial number', state: 'the state', protectionLevel: 'the protection level', clock: 'the clock' };

/** What the person should look at first: [kind, text, button]. */
function attention(cpu) {
  const f = known(cpu) || {};
  const list = [];
  if (f.state && f.state !== 'RUN') {
    list.push(['warning', 'The CPU is in ' + f.state + ': its program does not run.', null]);
  }
  if (cpu.classic.state === 'failed' && cpu.plus.state === 'failed') {
    list.push(['error', 'No way to this CPU works.', button('Connection', () => connect(cpu), { size: 'small' })]);
  }
  if (cpu.classic.state === 'failed' && !opened(cpu)) {
    list.push(['quiet', 'An S7-1200 or S7-1500 can refuse the way by address. Try by name.', button('Compare the certificate', () => tab('values'), { size: 'small' })]);
  }
  if (weak(cpu)) {
    list.push(['warning', 'A session without TLS is allowed for this CPU: everybody on the network can read it.', button('Connection', () => connect(cpu), { size: 'small' })]);
  }
  if (cpu.valueProblem) {
    list.push(['error', 'The last read of the values failed.', button('Values', () => tab('values'), { size: 'small' })]);
  }
  return list;
}

function byAddress(cpu) {
  const w = cpu.classic;
  const refused = Object.keys((w.facts && w.facts.errors) || {});
  // A CPU that answers by name often refuses the other way: this is no failure of the page.
  const usual = w.state === 'failed' && works(cpu.plus);
  return h('div', { class: 'way' }, [
    h('div', { class: 'way-head' }, [h('h3', {}, termed('By address', 'byAddress')), w.state === 'busy' ? state('busy', 'reading')
      : w.state === 'ok' ? state(refused.length ? 'warning' : 'ok', refused.length ? 'answers in part' : 'answers')
        : w.state === 'failed' ? state(usual ? 'quiet' : 'error', w.code === 3 ? 'no answer' : 'refused') : state('quiet', 'not read')]),
    w.state === 'ok' ? h('p', { class: 'lead d-flex align-center' }, ['Messages of ' + w.facts.pduLength + ' octets at most', term('pdu')]) : null,
    refused.length ? hint('The CPU refuses ' + refused.map((k) => REFUSED[k] || k).join(', ') + '. An S7-1200 or S7-1500 gives little by address.') : null,
    usual ? [hint('Usual for an S7-1200 or S7-1500: the page reads this CPU by name. The blocks and the set of the clock need the way by address.'),
      more(problem(w, () => readFacts(cpu)), 'What the CPU answered')] : w.state === 'failed' ? problem(w, () => readFacts(cpu)) : null]);
}

function byNameWay(cpu) {
  const w = cpu.plus;
  const f = w.facts || {};
  return h('div', { class: 'way' }, [
    h('div', { class: 'way-head' }, [h('h3', {}, termed('By name', 'byName')), w.state === 'busy' ? state('busy', 'reading')
      : w.state === 'ok' ? state(f.security === 'tls' ? 'ok' : 'warning', f.security === 'tls' ? 'answers over ' + (f.tls || 'TLS') : 'answers without TLS')
        : w.state === 'failed' ? state('error', w.code === 3 ? 'no answer' : 'refused') : state('quiet', opened(cpu) ? 'not read' : 'not set up')]),
    w.state === 'ok' ? facts([['Certificate', h('span', { class: 'mono', title: f.certificateSha256 }, short(f.certificateSha256))],
      ['Valid until', f.certificateEnds ? time(f.certificateEnds) : ''], ['Access', f.access], ['Project', f.hasProject === undefined ? '' : f.hasProject ? 'Loaded' : 'None'],
      ['Trusted', cpu.trusted ? 'By you, until the program ends' : cpu.link.authority ? 'By the certificate authority' : 'By the site profile or the connection']]) : null,
    w.state === 'failed' ? problem(w, () => readFacts(cpu)) : null,
    !opened(cpu) ? [hint('For an S7-1200 or S7-1500. The page needs the certificate of the CPU first.'),
      h('div', { class: 'row mt-2' }, button('Compare the certificate', () => tab('values'), { prependIcon: icons.key }))] : null]);
}

const Overview = {
  props: { cpu: Object },
  setup: (props) => () => {
    const cpu = props.cpu;
    const f = known(cpu);
    const todo = attention(cpu);
    const list = controls(cpu);
    const c0 = cpu.classic.facts || {};
    const p0 = cpu.plus.facts || {};
    return h('div', {}, [
      todo.length ? h('ul', { class: 'attention' }, todo.map(([kind, text, action], i) => h('li', { key: i }, [state(kind, text), action]))) : null,
      h('div', { class: 'columns' }, [
        h('div', {}, [
          pane('Identity', null, f ? facts([['Product', f.orderNumber], ['Firmware', f.firmware], ['Serial number', f.serialNumber],
            ['Station', f.stationName], ['Module', f.moduleName], ['Type', f.moduleType === f.moduleName ? '' : f.moduleType],
            ['Address', where(cpu) || cpu.host]])
            : reading(cpu) ? progress('Reading the CPU…') : hint('Nothing was read yet. Press Read again.')),
          pane('Ways to this CPU', 'A CPU can answer by address, by name, or both. Each value tells which way reads it.',
            [byAddress(cpu), byNameWay(cpu)])]),
        h('div', {}, [
          pane('State', null, [
            h('div', { class: 'row mb-2' }, [mode(cpu) ? state(...mode(cpu), { class: 'chip chip-large chip-' + mode(cpu)[0] }) : chips(cpu), term('state'),
              c0.protectionLevel !== undefined ? h('span', { class: 'd-inline-flex align-center ml-4' }, ['Protection level ' + c0.protectionLevel, term('protection')]) : null]),
            act.error ? problem(act) : null,
            list.length ? [h('div', { class: 'row' }, list.map(([text, action, , danger]) => change(text, action, { key: text, disabled: act.busy,
              color: danger ? 'error' : 'primary' }))),
            hint('A stop ends the control of the process at once. Each of these asks for the name of the CPU.', { class: 'hint mt-2' })] : null,
            did(done.cpu === cpu ? done.state : null),
            locked()]),
          pane('Clock', null, [
            f && (c0.clock || p0.clock) ? facts([['By address', c0.clock ? h('span', { class: 'mono' }, [c0.clock.replace('T', ' ').replace(/\.\d+$/, ''), ' ',
              h('span', { class: 'quiet' }, '(no time zone)')]) : ''], ['By name', p0.clock ? time(p0.clock) : ''], ['This computer', new Date().toLocaleString()]])
              : hint('The clock comes with the next read.'),
            store.info.readOnly || !works(cpu.classic) ? null : h('div', { class: 'row top mt-3' }, [
              field('New time', clock, 'time', { placeholder: 'now', persistentPlaceholder: true, hint: 'For example 2026-12-23T14:30:00. Empty: the time of this computer',
                class: 'field', term: 'clock' }),
              change('Set the clock…', () => setClock(cpu, clock.time), { disabled: act.busy })]),
            did(done.cpu === cpu ? done.clock : null),
            works(cpu.plus) && !works(cpu.classic) ? hint('The clock is set by address only, and this CPU does not answer by address.', { class: 'hint mt-3' }) : null])])]),
      after(act)]);
  }
};

// Program: the blocks.

const KINDS = [{ title: 'All kinds', value: '' }, { title: 'OB', value: 'ob' }, { title: 'DB', value: 'db' }, { title: 'FC', value: 'fc' }, { title: 'FB', value: 'fb' },
  { title: 'SFC', value: 'sfc' }, { title: 'SFB', value: 'sfb' }, { title: 'SDB', value: 'sdb' }];

const Program = {
  props: { cpu: Object },
  setup(props) {
    const list = task();
    const names = task();
    const copyOf = task();
    const f = reactive({ blockType: '' });
    const load = async () => {
      const r = await list.go('blocks', { ...classic(props.cpu), blockType: f.blockType });
      props.cpu.blocks = r.result ? r.result.blocks : props.cpu.blocks;
      if (opened(props.cpu)) {
        names.go('plus-symbols', { ...named(props.cpu), blocks: true });
      }
    };
    if (!props.cpu.blocks) {
      load();
    }
    const get = async (block) => {
      const r = await copyOf.go('upload', { ...classic(props.cpu), block: block });
      if (r.files.length) {
        save('/api/files/' + r.files[0].file, block + '.bin');
        say(block + ' is saved as the CPU holds it.');
      }
    };
    const nameOf = (b) => {
      const n = b.type === 'DB' && names.result && names.result.blocks.find((x) => x.number === b.number);
      return n ? n.name : '';
    };
    return () => {
      const p = props.cpu;
      return h('div', {}, [
        h('div', { class: 'row mb-3' }, [select('Kind of blocks', f, 'blockType', KINDS, { class: 'narrow-select', term: 'blockType',
          'onUpdate:modelValue': (v) => { f.blockType = v; load(); } }),
        button('Read again', load, { prependIcon: icons.refresh, loading: list.busy }),
        p.blocks && !list.busy ? h('span', { class: 'lead' }, p.blocks.length + (p.blocks.length === 1 ? ' block' : ' blocks') + (f.blockType ? ' of this kind' : '')) : null]),
        list.error ? problem(list, load) : null, copyOf.error ? problem(copyOf) : null,
        !p.blocks ? list.busy ? progress('Reading the list of blocks…') : null
          : p.blocks.length === 0 ? h('div', { class: 'pane' }, empty('No blocks', 'The CPU gives an empty list.'))
            : c('VDataTableVirtual', { class: 'pane flush', height: p.blocks.length > 12 ? 480 : undefined, fixedHeader: true, items: p.blocks, headers: [
              { title: 'Kind', key: 'type' }, { title: 'Number', key: 'number', align: 'end' }, { title: 'Name', key: 'name', sortable: false },
              { title: 'Language', key: 'language' }, { title: '', key: 'copy', sortable: false, align: 'end' }] }, {
              'header.copy': () => h('span', { class: 'sr' }, 'Actions'),
              'item.name': ({ item }) => device(nameOf(item)),
              'item.copy': ({ item }) => c('VBtn', { icon: icons.download, size: 'small', variant: 'text', disabled: copyOf.busy,
                'aria-label': 'Save ' + item.type + item.number, title: 'Save the block as the CPU holds it',
                onClick: () => get(item.type + item.number) }) }),
        hint('A saved block is in the format of the CPU. The page loads no block into a CPU.', { class: 'hint mt-2' }),
        after(list)]);
    };
  }
};

export const Cpu = {
  setup() {
    const cpu = computed(() => store.route.cpu);
    const now = ref(Date.now());
    const clock = setInterval(() => { now.value = Date.now(); }, 1000);
    onUnmounted(() => clearInterval(clock));
    // A CPU that opens is read: the list of the site has less than this page shows.
    watch(cpu, (next) => {
      if (next && !reading(next)) {
        readFacts(next);
      }
    }, { immediate: true });
    return () => {
      const p = cpu.value;
      if (!p) {
        return null;
      }
      const f = known(p) || {};
      const at = store.route.tab;
      const lead = [f.orderNumber || f.moduleName, f.firmware ? 'firmware ' + f.firmware : null, f.serialNumber, where(p) || p.host].filter(Boolean);
      return view(device(p.name), lead.map((x, i) => [i ? ' · ' : '', device(plain(x))]), [
        chips(p),
        c('VSwitch', { label: 'Live', color: 'primary', hideDetails: true, density: 'compact', class: 'live', disabled: !p.entries.length,
          title: p.entries.length ? 'Reads the values of the list again and again' : 'Add values first, in the tab Values',
          modelValue: Boolean(p.live), 'onUpdate:modelValue': (v) => toggle(p, v) }),
        p.entries.length ? Pace() : h('span', { class: 'hint text-no-wrap' }, 'no value to follow'),
        p.live || !p.readAt ? null : h('span', { class: 'hint text-no-wrap' }, ['read ' + age(p.readAt, now.value), now.value - p.readAt > 30000 ? state('quiet', 'old', { class: 'chip chip-quiet ml-2' }) : null]),
        button('Read again', () => { readFacts(p); if (p.entries.length && !p.live) { readValues(p); } }, { prependIcon: icons.refresh, loading: reading(p),
          title: 'Reads the CPU and the values of the list' }),
        More(p)], [
        tabs(at, TABS.device.map(([id, text]) => [id, text, id === 'values' ? p.entries.length : 0]), tab),
        h('div', { key: store.cpus.indexOf(p) + at, role: 'tabpanel' }, at === 'overview' ? h(Overview, { cpu: p })
          : at === 'values' ? (!p.entries.length && !opened(p) && p.classic.state === 'failed' ? pane(null, null, h(Trust, { cpu: p })) : h(Values, { cpu: p }))
            : at === 'program' ? h(Program, { cpu: p }) : h(Checks, { cpu: p }))]);
    };
  }
};
