# Configuration of serve

Reference. `s7 serve FILE` reads one JSON file. An unknown key is a mistake, and stops the command. A relative path starts at the
directory of the file. The values have an address (S7comm) or a name
(S7comm-plus). One file has one form only.

```json
{
  "schema": "s7comm-serve/1",
  "network": { "bind": "127.0.0.1", "port": 1102 },
  "writes": { "allowFrom": ["192.0.2.10"] },
  "stateDir": "state",
  "values": [
    { "name": "inlet", "address": "DB1.DBD0:REAL", "statusBit": "DB1.DBX8.0",
      "source": { "http": "http://127.0.0.1:8080/inlet", "pointer": "/celsius", "every": "10s" } },
    { "name": "setpoint", "address": "DB2.DBD0:REAL", "writable": true, "source": { "fixed": 12.5 } }
  ]
}
```

A file with names:

```json
{
  "schema": "s7comm-serve/1",
  "network": { "bind": "127.0.0.1", "port": 1102 },
  "writes": { "allowFrom": ["192.0.2.10"] },
  "stateDir": "state",
  "values": [
    { "name": "inlet", "variable": "Tank.inlet", "type": "REAL", "statusBit": "Tank.inletOk",
      "source": { "http": "http://127.0.0.1:8080/inlet", "pointer": "/celsius", "every": "10s" } },
    { "name": "counts", "variable": "Tank.counts", "type": "INT[3]", "writable": true }
  ]
}
```

## Keys of the file

| Key | Default | Meaning |
|---|---|---|
| `schema` | None, necessary | Always `s7comm-serve/1` |
| `network.bind` | `127.0.0.1` | An IP address of this computer. A host name is a mistake |
| `network.port` | 102 | TCP port; 0 takes a free one |
| `network.allowFrom` | All | The clients that may connect: addresses, or networks such as `192.0.2.0/24`. 32 at most |
| `network.weakestSecurity` | `tls` | With names only: `tls`, `session-key` or `none`. The last two also accept clients without TLS |
| `writes.allowFrom` | None | The clients that may write. Without it, the server refuses every write |
| `stateDir` | None | A directory for the written values, and for the certificate with names. They come back at the next start |
| `identity` | None | What the CPU says about itself: `orderNumber`, `firmware`, `stationName`, `moduleName`, `moduleType`, `serialNumber`. With names, the default is an S7-1500 |
| `dataBlocks` | From the values | With addresses only: the smallest sizes of data blocks in octets, for example `{"1": 256}` |
| `values` | None, necessary | 1 to 1000 values |

The server has only the data blocks and areas that the values and `dataBlocks` need. Clients can read all of this memory.

## Keys of a value

| Key | Default | Meaning |
|---|---|---|
| `name` | None, necessary | The name in the output, the metrics and the standard input |
| `address` | None | The address with its type |
| `variable` | None | The name of the variable, in place of `address` |
| `type` | None | The type of the variable. Necessary with `variable` |
| `writable` | `false` | `true`: the clients of `writes.allowFrom` can write it |
| `source` | None | Where the value comes from. Without a source, the value is 0 |
| `statusBit` | None | A bit, or the name of a `BOOL` variable. It is 0 while the source fails, else 1 |

- Two values never share an octet, a bit or a variable.
- A writable value takes a `fixed` source, or none.
- The server refuses a write that touches one octet or one bit outside the writable values.

## Names and types

- The first part of a name is the data block: `Tank.level`. More parts are structures: `Tank.pump.speed`.
- A name of one part is a tag: `Start`.
- A name with a point or another special character needs quotes: `\"Line 1\".speed`.
- `INT[3]` is an array with the indexes 0 to 2. It is one value.
- `STRING[20]` is a text of 20 characters at most, and `STRING[20][3]` is an array of three. Without a length, the limit is 80.
- `serve` has no array of structures.

`serve` prints the SHA-256 of its certificate: clients need it. With `stateDir`, the certificate stays the same. It is then in the
file `certificate.json`, with its private key. Without `stateDir`, each start makes a new certificate.

With `S7_PASSWORD` in the environment, clients need this password to read or write names. S7comm with addresses has no password here.

## Sources

A source has one of these keys.

| Key | More keys | The value |
|---|---|---|
| `fixed` | None | A number, a boolean, a text, or a list for an array |
| `file` | `pointer`, `every` | The text of a file, or one value of a JSON file |
| `http` | `pointer`, `every`, `timeout` | The body of an HTTP GET, or one value of a JSON body |
| `stdin` | None | Always `true`. The value comes from the standard input |
| `generator` | `min`, `max`, `steps`, `every` | `sine`, `ramp`, `random` or `toggle`, for numbers and `BOOL` |

| Key | Default | Meaning |
|---|---|---|
| `pointer` | None | A JSON pointer, for example `/data/0/value` |
| `every` | `10s` | The time between two values, `1s` or more |
| `timeout` | `5s` | The longest time of a request, `50s` at most |
| `min`, `max` | 0, 1 | The range of a generator |
| `steps` | 60 | The number of values in one period of `sine` and `ramp` |

- Without a pointer, the text of an array has a space, a comma or a semicolon between two elements.
- A text has 64 KiB at most.
- HTTP follows no redirect. The URL has no user name.
- After a failure, the value stays. The server reports the failure one time, then the return of the source.
- One line of the standard input is `{"name": "level", "value": 12.5}`.

## Output

Each accepted write gives one JSON line on the standard output, for each value that it touches:

```json
{"schema":"s7comm-cli/serve-write/1","time":"2026-12-24T10:00:00Z","client":"192.0.2.10","name":"setpoint","address":"DB2.DBD0:REAL","value":13.5}
```

With names, `variable` replaces `address`. A client writes an array element by element: each one gives a line, such as
`"variable":"Tank.counts[2]"`.

`value` is `null` when the octets are not a value of the type.

The file `serve.jsonl` in the state directory of `s7`, or the file of `--audit-file`, also gets a line before the server accepts a write.
Without this line, the server refuses the write. The file has the limits of the [audit trail](output.md#audit-trail).

## Metrics

| Metric | Meaning |
|---|---|
| `s7_serve_writes_total` | Writes with the result `accepted` or `refused`. A write to a data block without a writable value is only in the events |
| `s7_serve_source_up` | 1 while the source works, by name |
| `s7_serve_source_failures_total` | Failures, by name |
| `s7_serve_events_total` | Events of the server, by type |
