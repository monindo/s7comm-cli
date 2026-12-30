// The API of the server: operations run as jobs, and one request at a time follows all of them.

import { store } from './store.js';

// These can change a CPU while they run. The person hears it before the page closes.
export const CHANGES = ['probe-write', 'checkout', 'undo', 'cpu', 'plus-cpu', 'clock-set'];
const waiting = new Map();
const early = new Map();
const mine = new Set();
let last = 0;

/** Asks the server. It never fails: the answer then has an error. */
export const ask = (path, body) => request(path, body).catch(() => ({ error: 'no answer from the program: is it still running?' }));

const pause = (ms) => new Promise((done) => { setTimeout(done, ms); });
const ended = (job) => job.state === 'done' || job.state === 'cancelled';

async function request(path, body) {
  const options = { credentials: 'same-origin' };
  if (body) {
    options.method = 'POST';
    options.headers = { 'Content-Type': 'application/json' };
    options.body = JSON.stringify(body);
  }
  const r = await fetch(path, options);
  let data;
  try {
    data = await r.json();
  } catch (e) {
    data = { error: 'the server answered HTTP ' + r.status };
  }
  if (!r.ok && !data.error) {
    data.error = 'the server answered HTTP ' + r.status;
  }
  return data;
}

async function finish(id) {
  const job = store.jobs[id];
  const w = waiting.get(id);
  if (!w || (job && !ended(job))) {
    return;
  }
  waiting.delete(id);
  mine.delete(id);
  if (!job) {
    w.done({ code: 1, error: 'the program does not know the task any more', result: null });
    return;
  }
  let result = null;
  // The command starts its errors with its name: the page needs no such mark.
  let error = job.error && job.error.replace(/^s7: /gm, '');
  if (job.result) {
    try {
      result = await request('/api/jobs/' + id + '/result');
      if (!result.schema) {
        error = result.error || error;
        result = null;
      }
    } catch (e) {
      error = 'no answer from the program: is it still running?';
    }
  }
  // The notes of a command that ended well are no error.
  w.done({ job: id, code: job.code, error: job.code === 0 ? null : error, notes: error, result: result, files: job.files || [],
    plan: job.plan, question: job.question, cancelled: job.state === 'cancelled', declined: declined.has(id) && job.code !== 0,
    hints: job.hints || [], command: job.command });
}

async function reload() {
  // A job that starts during the request can be missing in the list: its events come later.
  const known = [...waiting.keys()];
  const list = await request('/api/jobs');
  if (!list.jobs) {
    throw new Error(list.error);
  }
  store.jobs = Object.fromEntries(list.jobs.map((j) => [j.job, j]));
  last = list.last;
  const info = await request('/api/info');
  if (info.epoch) {
    const { memory, ...open } = info;
    onSite(open);
  }
  for (const id of known) {
    finish(id);
  }
}

// Who takes a change of the open site: the page sets it.
let onSite = () => {};
export const followSite = (f) => { onSite = f; };

/** Keeps a choice of the person from one start to the next. */
export function remember(key, value) {
  store.info.memory[key] = value;
  ask('/api/memory', { [key]: value });
}

function take(e) {
  if (e.kind === 'site') {
    onSite(e.data);
  } else if (e.kind === 'state') {
    store.jobs[e.job] = e.data;
    finish(e.job);
  } else if (e.kind === 'line') {
    const w = waiting.get(e.job);
    if (w) {
      w.line(e.data);
    } else {
      const lines = early.get(e.job) || [];
      early.set(e.job, lines);
      lines.push(e.data);
    }
  }
}

/** Follows the jobs for the life of the page. */
export async function follow() {
  let known = false;
  for (; !store.ended;) {
    try {
      if (!known) {
        await reload();
        known = true;
      }
      const data = await request('/api/events?after=' + last);
      if (!data.events) {
        throw new Error(data.error);
      }
      store.connected = true;
      if (data.lost) {
        await reload();
        continue;
      }
      last = data.last;
      data.events.forEach(take);
      // A few old jobs stay in the list of the server only.
      const all = Object.values(store.jobs).filter(ended);
      all.slice(0, Math.max(0, all.length - 64)).forEach((j) => { delete store.jobs[j.job]; });
      if (early.size > 100) {
        early.clear();
      }
    } catch (e) {
      store.connected = false;
      known = false;
      await pause(2000);
    }
  }
}

async function start(body, line) {
  let data;
  try {
    // The number of the open site: the program refuses a request of a page that shows another one.
    data = await request('/api/jobs', { ...body, site: store.info.epoch });
  } catch (e) {
    data = { error: 'no answer from the program: is it still running?' };
  }
  if (!data.job) {
    return { id: null, done: Promise.resolve({ code: 1, error: data.error, result: null }) };
  }
  mine.add(data.job);
  const done = new Promise((resolve) => { waiting.set(data.job, { done: resolve, line: line || (() => {}) }); });
  (early.get(data.job) || []).forEach((l) => waiting.get(data.job).line(l));
  early.delete(data.job);
  if (store.jobs[data.job]) {
    finish(data.job);
  }
  return { id: data.job, done: done };
}

/** Leaves out what the person did not give. */
export const given = (args) => Object.fromEntries(Object.entries(args).filter(([, v]) => v !== '' && v !== null && v !== undefined
  && v !== false && !(Array.isArray(v) && v.length === 0)));

/**
 * Runs an operation and gives { code, result, error, files, hints, command }. One that changes a value gives a plan and its question.
 * The hints are the likely causes of a failure, when the program knows them.
 */
export async function run(operation, args, started) {
  const job = await start({ operation: operation, arguments: given(args) });
  if (job.id && args && typeof args.action === 'string') {
    actions.set(job.id, args.action);
  }
  if (started) {
    started(job.id);
  }
  return job.done;
}

// The jobs whose question the person answered with no: that is no failure.
const declined = new Set();
/** Records the answer no of the person to the question of a job, or takes it back. */
export const decline = (job, no) => { if (no) { declined.add(job); } else { declined.delete(job); } };
/** Whether the person said no to the question of this job. */
export const wasDeclined = (job) => declined.has(job);

// The action that the page asked for with a job, to name it in the question. A page that loads again does not have it.
const actions = new Map();
/** The action of a job of this page, or nothing. */
export const actionOf = (job) => actions.get(job) || null;

/** Sends a file of the person to the session. */
export async function upload(file) {
  try {
    // The address takes 600 characters of the name. The cut is never inside an escape: the server refuses half of one.
    const name = encodeURIComponent(file.name).slice(0, 600).replace(/%[0-9A-F]?$/, '');
    const r = await fetch('/api/files?name=' + name, { method: 'POST', credentials: 'same-origin',
      headers: { 'Content-Type': 'application/octet-stream' }, body: file });
    return r.headers.get('Content-Type').startsWith('application/json') ? await r.json() : { error: await r.text() };
  } catch (e) {
    return { error: 'the file was not sent' };
  }
}

/** Saves a file: one of the session by its address, or data of this page. */
export function save(address, name) {
  const link = document.createElement('a');
  link.href = address;
  link.download = name;
  link.click();
}

export function saveText(text, name, type) {
  const address = URL.createObjectURL(new Blob([text], { type: type }));
  save(address, name);
  setTimeout(() => URL.revokeObjectURL(address), 10000);
}

/** Runs an operation that gives lines. The result has the identifier of the job, and a promise of its end. */
export function stream(operation, args, line) {
  return start({ operation: operation, arguments: given(args) }, line);
}

export async function send(plan) {
  return (await start({ plan: plan })).done;
}

export function cancel(what) {
  return request('/api/cancel', what).catch(() => ({}));
}

// The live values of this page end with it. Nobody would see them.
window.addEventListener('pagehide', () => {
  for (const id of mine) {
    if (store.jobs[id] && store.jobs[id].operation.endsWith('watch')) {
      fetch('/api/cancel', { method: 'POST', credentials: 'same-origin', keepalive: true,
        headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ job: id }) });
    }
  }
});
window.addEventListener('beforeunload', (e) => {
  if (Object.values(store.jobs).some((j) => mine.has(j.job) && (j.sends || CHANGES.includes(j.operation)) && !ended(j))) {
    e.preventDefault();
  }
});
