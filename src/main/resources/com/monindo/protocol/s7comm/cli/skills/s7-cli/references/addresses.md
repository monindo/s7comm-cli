# Addresses, values and exit codes

## Addresses

| Form | Example | Meaning |
|---|---|---|
| Data block, bit | `DB1.DBX12.0` | Bit 0 of the octet 12 of the data block 1 |
| Data block, octet, word, double word | `DB1.DBB0`, `DB1.DBW2`, `DB1.DBD4` | 1, 2 or 4 octets |
| Markers, inputs, outputs | `M10.2`, `MW20`, `I0.0`, `Q0.1` | The same letters after the area |
| Timer, counter | `T1`, `C2` | A number, not an octet |
| With a type | `DB1.DBD4:REAL`, `DB1.DBB20:STRING[20]` | Without a type, the value has no sign |
| Array | `DB1.DBW0:INT[8]` | 8 elements, one after the other |

Put quotes around an address with brackets, because a shell can change it.

## Names

`s7 plus` takes the names of the project: `Tank.level`, or `"Tank 1".level` with quotes around a part that has a dot or a
space. `s7 plus symbols HOST` lists them.

## Values

- Booleans: `true`, `false`, `1`, `0`.
- Integers: decimal, or `0x` for hexadecimal.
- Durations have a unit: `250ms`, `2s`.
- Dates and times: `2026-12-23`, `10:11:12`, `2026-12-23T10:11:12`.
- An array needs one value for each element.
- Put a negative value after `--`: `s7 write HOST -- DB1.DBW8:INT -5`.

## Exit codes

| Code | Meaning |
|---|---|
| 0 | Success |
| 1 | Internal error |
| 2 | Wrong use of the command |
| 3 | No answer from the CPU |
| 4 | The CPU refused, or its answer does not decode |
| 5 | Refused by the command: read-only, or not confirmed. Nothing was sent |
| 6 | Partial result |
