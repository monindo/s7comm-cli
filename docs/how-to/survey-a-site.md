# Survey a site

How-to guide. Collect the identity, the state and the values of all your CPUs, and see later what changed. All these commands only read.

## Prepare

1. List your CPUs in a [site profile](use-a-site-profile.md). `s7` does not search a network.
2. Check the way to each CPU: `s7 doctor --site plant`.

## Collect

```bash
s7 survey --site plant --snapshots 2026-12
```

The table has one line for each CPU. The directory `2026-12` gets one file for each CPU, with the addresses that the profile names. A
second file, with a name that ends with `-names.json`, has the variables by name.

An S7-1200 or S7-1500 can refuse its identity by address. Give its `certificate` in the profile: `survey` then also reads it by name.

## Compare

Run the survey again later, with another directory. Then compare two files:

```bash
s7 diff 2026-12/1-press.json 2027-01/1-press.json
```

## Keep a copy of the data blocks

```bash
s7 snapshot press --site plant --data-blocks --file press-full.json
```

## Try it without the CPU

```bash
s7 sim --port 1102 --from press-full.json
s7 plus sim --port 1102 --from 2026-12/2-tank-names.json
```
