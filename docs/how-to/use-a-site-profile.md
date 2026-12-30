# Use a site profile

How-to guide. Give names to your CPUs and addresses, then save, compare and restore values.

## Make the profile

1. Make a profile with your CPUs: `s7 site add plant --cpu "press=192.0.2.10 slot=2"`.
2. Open its file, and give names to your addresses. `s7 site list` shows the directory. [Site profiles](../reference/site-profiles.md) has an
   example.
3. Check it: `s7 site plant`.
4. Set it as your default site: `s7 site use plant`. Or give `--site plant` to each command.

You can also make the profile in the page: see [Use the page](use-the-page.md#keep-your-cpus-in-a-site).

```bash
s7 read press speed
s7 write press setpoint 12.5
```

## Change the profile

```bash
s7 site set plant --cpu "press=192.0.2.20" --cpu tank=192.0.2.11
s7 site set plant --timeout 5s
```

The rest of the file stays as it is. To work with several customers, make one profile for each of them. Without a default site, the page
asks for the site at each start.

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
