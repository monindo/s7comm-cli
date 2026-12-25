'use strict';

// The page of s7 ui. Text from CPUs is data: it goes into the page as text nodes only.

// A CPU: { cpu, port, slot, byName, addresses: [{ name, address, variable, array }], values: Map }. An entry has an address or
// a variable. Its name is null when the site profile does not name it. byName: the profile says how to trust the CPU over
// S7comm-plus.
const state = { info: null, cpu: null, selected: null, busy: 0, plan: null };
const $ = (id) => document.getElementById(id);

// The most values of one request, and the most variables that the list shows.
const MAX_VALUES = 100;
const MAX_LISTED = 500;

function el(tag, attrs, ...children) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (k === 'class') {
      e.className = v;
    } else if (k.startsWith('on')) {
      e.addEventListener(k.slice(2), v);
    } else if (v !== null && v !== undefined && v !== false) {
      e.setAttribute(k, v === true ? '' : String(v));
    }
  }
  for (const c of children) {
    if (c !== null && c !== undefined) {
      e.append(c instanceof Node ? c : String(c));
    }
  }
  return e;
}

function status(text, error) {
  $('status').textContent = text || '';
  $('status').className = error ? 'error' : '';
}

async function post(path, body) {
  state.busy++;
  try {
    const r = await fetch(path, {
      method: 'POST', credentials: 'same-origin', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body)
    });
    let data;
    try {
      data = await r.json();
    } catch (e) {
      data = { error: 'the server answered HTTP ' + r.status };
    }
    return data;
  } catch (e) {
    return { error: 'no answer from s7 ui: is it still running?' };
  } finally {
    state.busy--;
  }
}

async function call(tool, args) {
  const data = await post('/api/call', { tool: tool, arguments: args });
  if (data.error && data.code !== 0) {
    status(data.error, true);
  }
  return data;
}

function plain(v) {
  if (v === null || v === undefined) {
    return '';
  }
  const text = typeof v === 'object' ? JSON.stringify(v) : String(v);
  return text.length > 200 ? text.slice(0, 200) + '…' : text;
}

// CPUs.

function target(cpu) {
  const t = { cpu: cpu.cpu };
  if (cpu.port !== undefined) {
    t.port = cpu.port;
    t.slot = cpu.slot;
  }
  return t;
}

function addCpu(cpu, note) {
  const li = el('li', {
    tabindex: 0, onclick: () => selectCpu(cpu),
    onkeydown: (e) => { if (e.key === 'Enter') { selectCpu(cpu); } }
  }, cpu.cpu, el('span', { class: 'sub' }, note));
  cpu.item = li;
  $('cpu-list').append(li);
}

function add(e) {
  e.preventDefault();
  const cpu = { cpu: $('add-host').value.trim(), port: Number($('add-port').value), slot: Number($('add-slot').value),
    addresses: [], values: new Map() };
  addCpu(cpu, 'port ' + cpu.port + ', slot ' + cpu.slot);
  selectCpu(cpu);
}

async function selectCpu(cpu) {
  state.cpu = cpu;
  state.selected = null;
  for (const li of $('cpu-list').children) {
    li.setAttribute('aria-selected', String(li === cpu.item));
  }
  $('refresh').disabled = false;
  $('address-add').disabled = false;
  $('kind').hidden = !cpu.byName;
  $('browse').hidden = !cpu.byName;
  $('kind').value = cpu.byName ? 'variable' : 'address';
  hint();
  showValues();
  $('detail-body').replaceChildren();
  status('Reading ' + cpu.cpu + '…');
  const info = await call(cpu.byName ? 'session_info' : 'info', target(cpu));
  if (state.cpu !== cpu) {
    return;
  }
  // Code 6: the CPU gives a part, as an S7-1200 does.
  if (info.result && !state.selected) {
    showInfo(info.result);
  }
  if (info.code === 0 || info.code === 6) {
    status('');
  }
  await readValues();
}

function rows(pairs) {
  return el('table', {}, el('tbody', {}, ...pairs.map(([k, v]) => el('tr', {}, el('th', {}, k), el('td', {}, v)))));
}

function showInfo(info) {
  $('detail-body').replaceChildren(el('h3', {}, 'CPU'), rows(Object.entries(info)
    .filter(([k]) => k !== 'schema' && k !== 'errors').map(([k, v]) => [k, plain(v)])));
  if (info.errors) {
    $('detail-body').append(el('h3', {}, 'Refused by the CPU'), rows(Object.entries(info.errors)
      .map(([k, v]) => [k, plain(v)])));
  }
}

// Values.

const key = (a) => a.name || a.address || a.variable;

function read(cpu, variable, names) {
  return variable ? call('read_variables', { ...target(cpu), names: names })
    : call('read', { ...target(cpu), addresses: names });
}

async function readValues() {
  const cpu = state.cpu;
  for (const variable of [false, true]) {
    const all = cpu.addresses.filter((a) => Boolean(a.variable) === variable);
    for (let i = 0; i < all.length; i += MAX_VALUES) {
      const part = all.slice(i, i + MAX_VALUES);
      const data = await read(cpu, variable, part.map(key));
      const values = (data.result && data.result.values) || [];
      part.forEach((a, n) => {
        const v = values[n];
        if (v && !variable) {
          a.address = v.address;
        }
        a.array = variable ? Boolean(v && Array.isArray(v.value)) : isArray(a.address);
        cpu.values.set(a, !v ? '' : v.error ? 'error: ' + v.error : plain(v.value));
      });
      if (!data.result) {
        break;
      }
    }
  }
  if (state.cpu === cpu) {
    showValues();
  }
}

function showValues() {
  const body = document.querySelector('#value-table tbody');
  body.replaceChildren(...state.cpu.addresses.map((a) => el('tr', {
    class: 'pick', tabindex: 0, 'aria-selected': String(state.selected === a), onclick: () => selectAddress(a),
    onkeydown: (e) => { if (e.key === 'Enter') { selectAddress(a); } }
  }, el('td', {}, a.name || ''), el('td', {}, a.address || a.variable),
    el('td', { class: 'num' }, state.cpu.values.get(a) || ''))));
}

// An array has a count at its end: its values have a space between them.
function isArray(address) {
  return /\]\[\d+\]$/.test(address) || (/\[\d+\]$/.test(address) && !/STRING\[\d+\]$/.test(address));
}

function hint() {
  $('address').placeholder = $('kind').value === 'variable' ? 'Tank.level' : 'DB1.DBD4:REAL';
}

async function addAddress(e) {
  e.preventDefault();
  const text = $('address').value.trim();
  if (text && state.cpu && await addValue(state.cpu, $('kind').value === 'variable', text)) {
    $('address').value = '';
  }
}

async function addValue(cpu, variable, text) {
  if (cpu.addresses.some((a) => Boolean(a.variable) === variable && (key(a) === text || a.variable === text))) {
    return true;
  }
  const data = await read(cpu, variable, [text]);
  const v = data.result && data.result.values && data.result.values[0];
  if (!v) {
    return false;
  }
  cpu.addresses.push(variable ? { name: v.name === v.variable ? null : v.name, variable: v.variable }
    : { name: v.name || null, address: v.address });
  status('');
  if (state.cpu === cpu) {
    await readValues();
  }
  return true;
}

// The variables of the CPU, with a filter. A click adds one to the values.
async function browse() {
  const cpu = state.cpu;
  status('Reading the names of ' + cpu.cpu + '…');
  const data = await call('list_variables', target(cpu));
  if (state.cpu !== cpu || !data.result) {
    return;
  }
  status('');
  state.selected = null;
  showValues();
  const all = data.result.symbols || [];
  const list = el('ul', { class: 'list' });
  const count = el('p', { class: 'muted' });
  const show = (text) => {
    const found = all.filter((s) => s.name.toLowerCase().includes(text.toLowerCase()));
    count.textContent = found.length + ' variables' + (found.length > MAX_LISTED ? ', the first ' + MAX_LISTED + ' shown' : '');
    list.replaceChildren(...found.slice(0, MAX_LISTED).map((s) => el('li', {
      tabindex: 0, onclick: () => addValue(cpu, true, s.name),
      onkeydown: (e) => { if (e.key === 'Enter') { addValue(cpu, true, s.name); } }
    }, s.name, el('span', { class: 'sub' }, s.type))));
  };
  show('');
  $('detail-body').replaceChildren(el('h3', {}, 'Variables'), el('input', {
    placeholder: 'Filter', 'aria-label': 'Filter the variables', oninput: (e) => show(e.target.value)
  }), count, list);
}

function selectAddress(a) {
  state.selected = a;
  showValues();
  const cpu = state.cpu;
  const body = $('detail-body');
  body.replaceChildren(el('h3', {}, key(a)), rows([a.variable ? ['Variable', a.variable] : ['Address', a.address],
    ['Value', cpu.values.get(a) || '']]));
  if (!state.info.readOnly) {
    const input = el('input', { 'aria-label': 'New value', maxlength: 1000, required: true });
    const array = a.array;
    body.append(el('h3', {}, 'Write'), el('form', {
      class: 'row', onsubmit: (e) => {
        e.preventDefault();
        plan(cpu, a, array ? input.value.trim().split(/\s+/) : [input.value]);
      }
    }, input, el('button', { type: 'submit' }, 'Write…')));
    if (array) {
      body.append(el('p', { class: 'muted' }, 'Put a space between the values of the array.'));
    }
  }
}

// A change: first the plan, then the send of that plan only.

async function plan(cpu, a, values) {
  const data = await post('/api/plan', a.variable
    ? { tool: 'write_variable', arguments: { ...target(cpu), name: key(a), values: values } }
    : { tool: 'write', arguments: { ...target(cpu), address: key(a), values: values } });
  if (!data.plan) {
    status(data.error || 'the change was not planned', true);
    return;
  }
  state.plan = data.plan;
  $('question').textContent = data.question;
  $('confirm').showModal();
}

async function send() {
  const id = state.plan;
  state.plan = null;
  $('confirm').close();
  const data = await post('/api/send', { plan: id });
  if (data.code !== 0 || (data.error && !data.result)) {
    status(data.error || 'not sent', true);
    return;
  }
  await readValues();
  if (state.selected) {
    selectAddress(state.selected);
  }
  status('Sent. s7 undo writes the value before back.');
}

async function cancel() {
  const id = state.plan;
  state.plan = null;
  $('confirm').close();
  if (id) {
    await post('/api/cancel', { plan: id });
  }
  status('Cancelled: nothing was sent.');
}

async function start() {
  $('add-form').addEventListener('submit', add);
  $('address-form').addEventListener('submit', addAddress);
  $('kind').addEventListener('change', hint);
  $('browse').addEventListener('click', browse);
  $('refresh').addEventListener('click', () => { status(''); readValues(); });
  $('send').addEventListener('click', send);
  $('cancel').addEventListener('click', cancel);
  $('confirm').addEventListener('cancel', (e) => { e.preventDefault(); cancel(); });
  setInterval(() => {
    if ($('live').checked && state.cpu && !state.busy && !$('confirm').open) {
      readValues();
    }
  }, 2000);
  const r = await fetch('/api/info', { credentials: 'same-origin' });
  state.info = await r.json();
  $('version').textContent = state.info.version;
  $('site').textContent = state.info.site ? 'site ' + state.info.site : '';
  if (state.info.readOnly) {
    $('lock').textContent = 'read-only: ' + state.info.readOnly;
    $('lock').hidden = false;
  }
  if (state.info.site) {
    const site = await call('list_cpus', {});
    for (const c of (site.result && site.result.cpus) || []) {
      addCpu({ cpu: c.name, byName: c.byName, addresses: c.addresses.map((a) => ({ name: a.name, address: a.address }))
        .concat(c.byName ? c.variables.map((v) => ({ name: v.name, variable: v.variable })) : []), values: new Map() }, c.host);
    }
  }
}

start();
