# The configuration of `s7 serve`

`s7 serve FILE` reads one JSON file. An unknown key is an error. A relative path starts at the directory of the file.

## Example

```json
{
  "schema": "s7comm-serve/1",
  "network": { "bind": "127.0.0.1", "port": 1102 },
  "writes": { "allowFrom": ["127.0.0.1"] },
  "stateDir": "state",
  "values": [
    { "name": "inlet", "address": "DB1.DBD0:REAL", "statusBit": "DB1.DBX8.0",
      "source": { "file": "inlet.json", "pointer": "/celsius", "every": "10s" } },
    { "name": "level", "address": "DB1.DBD4:REAL",
      "source": { "generator": "sine", "min": 10, "max": 20, "steps": 60, "every": "1s" } },
    { "name": "setpoint", "address": "DB2.DBD0:REAL", "writable": true, "source": { "fixed": 12.5 } }
  ]
}
```

With names, over S7comm-plus, a value has `variable` and `type` in place of `address`:

```json
{ "name": "level", "variable": "Tank.level", "type": "REAL", "statusBit": "Tank.levelOk",
  "source": { "file": "level.txt" } }
```

## Keys of the file

| Key | Default | Value |
|---|---|---|
| `schema` | None, necessary | `s7comm-serve/1` |
| `network.bind` | `127.0.0.1` | An IP address of this computer. A name is not accepted |
| `network.port` | 102 | The TCP port. 0 takes a free one |
| `network.allowFrom` | All | The clients that may connect: addresses, or networks such as `192.0.2.0/24` |
| `network.weakestSecurity` | `tls` | With names only: `tls`, `session-key` or `none` |
| `writes.allowFrom` | None | The clients that may write. Without it, `serve` refuses every write |
| `stateDir` | None | A directory. `serve` keeps the written values and its certificate there for the next start |
| `identity` | None | `orderNumber`, `firmware`, `stationName`, `moduleName`, `moduleType`, `serialNumber` |
| `dataBlocks` | From the values | With addresses only: the smallest size of a data block, for example `{"1": 256}` |
| `values` | None, necessary | 1 to 1000 values |

## Keys of a value

| Key | Value |
|---|---|
| `name` | A name. It starts with a letter. Necessary |
| `address` | An address with its type, such as `DB1.DBD4:REAL` |
| `variable` | A name in place of the address: `Tank.level`, `Tank.pump.speed`, or `Start` for a tag |
| `type` | The type of the variable: `REAL`, `INT[3]` for an array, `STRING[20]` for a text |
| `writable` | `true`: a client of `writes.allowFrom` can write it. Default: `false` |
| `source` | Where the value comes from. Without a source, the value is 0 |
| `statusBit` | One bit, or the name of a `BOOL` variable. It is 0 while the source fails |

Every value has an address, or every value has a variable. Two values never share an octet or a variable. A writable value takes a `fixed` source, or none.

## Sources

| Source | More keys | The value |
|---|---|---|
| `fixed` | | A value, or a list for an array |
| `file` | `pointer`, `every` | The text of a file, or one value of a JSON file. 64 KiB at most |
| `http` | `pointer`, `every`, `timeout` | The body of an HTTP GET, or one value of a JSON body |
| `stdin` | | `true`. JSON lines on the standard input |
| `generator` | `min`, `max`, `steps`, `every` | `sine`, `ramp`, `random` or `toggle`, for numbers and `BOOL` |

- `every` is 1s or more. Default: 10s.
- `timeout` is 50s or less. Default: 5s.
- A line of the standard input is `{"name": "level", "value": 12.5}`.
- After a failure, the value stays. `serve` reports the failure one time.
- `serve` follows no HTTP redirect.

## Accepted writes

`serve` starts no program. It prints each accepted write on the standard output, as one JSON line:

```json
{"schema":"s7comm-cli/serve-write/1","time":"2026-12-24T10:00:00Z","client":"127.0.0.1","name":"setpoint","address":"DB2.DBD0:REAL","value":13.5}
```

With names, the line has `variable` in place of `address`, and each element of an array gives its own line.

With `S7_PASSWORD` in the environment, clients need this password to read names. Never write it in the file.

A script can read these lines through a pipe. The value comes from the network. Check it before you use it.
