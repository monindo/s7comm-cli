// What several views choose from: a file of the session, made by an operation or given by the person.

import { chooser, select } from './kit.js';
import { store } from './store.js';

/** The files of the session whose names match: those of the operations, and those of the person. */
export function filesOf(match) {
  const made = Object.values(store.jobs).flatMap((j) => (j.files || []).filter((f) => match.test(f.name)).map((f) => ({ ...f,
    title: f.name + ' of ' + (j.cpu || j.operation) + ', ' + new Date(j.ended).toLocaleTimeString() })));
  return made.concat(store.uploads.filter((f) => match.test(f.name)).map((f) => ({ ...f, title: f.name + ', a file of yours' })));
}

export const fileField = (label, m, key, match, props) => select(label, m, key, filesOf(match).map((f) => ({ title: f.title, value: f.file })),
  { noDataText: 'No file yet: take a snapshot of a CPU, or upload one', ...props });

export const fileButton = (m, key, accept) => chooser('Upload…', accept, (f) => { m[key] = f.file; });
