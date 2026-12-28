// The values of all the CPUs in one place, with their trends.

import { button, c, device, empty, pane, primary, problem, state, view } from '../kit.js';
import { icons } from '../icons.js';
import { health } from '../link.js';
import { go, open, store } from '../store.js';
import { LiveOptions, Trend, ValueTable, collected, csv, label, readValues, shown, toggle, where } from '../values.js';

const { h, ref, onUnmounted } = Vue;
const MOST_TRENDS = 12;
const MOST_READ = 8;

export const Watch = {
  setup() {
    const now = ref(Date.now());
    const clock = setInterval(() => { now.value = Date.now(); }, 1000);
    onUnmounted(() => clearInterval(clock));
    // The values that nobody read yet are read once, for a few CPUs: more of them wait for Read again.
    store.cpus.filter((x) => x.entries.length && !x.live && x.entries.every((e) => !e.at)).slice(0, MOST_READ).forEach(readValues);
    return () => {
      const cpus = store.cpus.filter((x) => x.entries.length);
      const on = cpus.filter((x) => x.live);
      const all = (v) => cpus.forEach((x) => { if (Boolean(x.live) !== v) { toggle(x, v); } });
      return view('Watch', 'The values of all your CPUs in one place, with their trends. Reads only.', cpus.length ? [
        c('VSwitch', { label: 'Live for all', color: 'primary', hideDetails: true, density: 'compact', class: 'live', title: 'Reads every ' + store.live.interval,
          modelValue: on.length === cpus.length, 'onUpdate:modelValue': all }),
        button('Read again', () => cpus.forEach(readValues), { prependIcon: icons.refresh }),
        button('Save CSV', () => csv(cpus), { prependIcon: icons.download, disabled: !collected(cpus) })] : null, [
        !store.cpus.length ? h('div', { class: 'pane' }, empty('No CPU yet', 'Add a CPU first. Its values then come here.', primary('Go to the site', () => go('site'))))
          : !cpus.length ? h('div', { class: 'pane' }, empty('No values yet', 'Open a CPU, and add values in its tab Values. They come here, beside those of the other CPUs.',
            store.cpus.slice(0, 6).map((x) => button(x.name, () => open(x, 'values'), { key: x.name, prependIcon: icons.right })))) : null,
        cpus.map((cpu) => {
          const trends = cpu.entries.filter((e) => e.count > 1).slice(0, MOST_TRENDS);
          return pane(null, null, [
            h('div', { class: 'row mb-2' }, [h('h2', {}, device(cpu.name)), state(...health(cpu)), c('VSpacer'),
              c('VSwitch', { label: 'Live', color: 'primary', hideDetails: true, density: 'compact', class: 'live', 'aria-label': 'Live for ' + cpu.name,
                modelValue: Boolean(cpu.live), 'onUpdate:modelValue': (v) => toggle(cpu, v) }),
              button('Open the CPU', () => open(cpu, 'values'), { size: 'small', prependIcon: icons.right })]),
            cpu.valueProblem ? problem(cpu.valueProblem, () => readValues(cpu)) : null,
            trends.length ? h('div', { class: 'trends mb-3' }, trends.map((e) => h('div', { class: 'trend-card', key: where(e) }, [
              h('div', { class: 'd-flex align-center ga-2' }, [h('span', { class: 'cut grow strong' }, device(label(e))), h('span', { class: 'num' }, shown(e))]),
              h(Trend, { item: e, live: Boolean(cpu.live) })]))) : null,
            h(ValueTable, { cpu: cpu, now: now.value, onSelect: (e) => { if (e) { open(cpu, 'values'); } } })], { key: store.cpus.indexOf(cpu) });
        }),
        cpus.length ? LiveOptions() : null]);
    };
  }
};
