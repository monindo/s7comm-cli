# Use a site profile

How-to guide. Give names to your CPUs and addresses, then save, compare and restore values.

## Make the profile

1. Find the directory: `s7 site --list`.
2. Make the file `plant.json` there. [Site profiles](../reference/site-profiles.md) has an example.
3. Check it: `s7 site plant`.
4. Set `S7_SITE=plant`, or give `--site plant` to each command.

```bash
s7 read press speed
s7 write press setpoint 12.5
```

## Name variables of S7comm-plus

1. Give the `certificate` of the CPU in the profile. [Read by name](read-by-name.md) shows how to find it.
2. Give your names in `variables`.

```bash
s7 plus read tank level
```

## Compare a CPU with an earlier state

```bash
s7 snapshot press --file before.json
s7 diff before.json press --live
```

Add `--data-blocks` to the first command to save each data block in full. The CPU must be able to list its blocks.

## Try values without the CPU

```bash
s7 sim --port 1102 --from before.json
```

## Take a write back

See [Undo a change](undo-a-change.md).
