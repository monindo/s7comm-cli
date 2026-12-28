# Output

Reference. The formats, the documents and the audit trail.

## Streams

| Stream | Content |
|---|---|
| Standard output | The result only |
| Standard error | Notes, questions and errors. An error starts with `s7: ` |

## Formats

`--output table` gives columns for a person. `--output json` gives one document. The default is a table on a terminal, else JSON. `watch`
gives one document on each line. `describe` gives JSON only. `skills show` and `completion` give text only.

Control characters of a text from a CPU are escaped in both formats.

## Documents

Each document has the key `schema`, `s7comm-cli/NAME/1`. A later version can add keys. It changes the number when it changes or removes one.

| Command | Name in the schema |
|---|---|
| `slots`, `info`, `read`, `write`, `blocks`, `upload`, `clock`, `cpu` | The name of the command |
| `probe` | `probe`, with the number 2: the number 1 was the search of the slot, now `slots` |
| `probe-write` | `probe-write` |
| `watch` | `read` |
| `plus info`, `plus certificate`, `plus browse`, `plus symbols`, `plus read`, `plus write`, `plus cpu` | `plus-info` and so on |
| `snapshot`, `plus snapshot` | `snapshot`; with `--file`, `snapshot-file` |
| `diff`, `plus diff` | `diff` |
| `undo`, `survey`, `checkout`, `doctor`, `version`, `describe` | The name of the command |
| `audit` | `audit-log` |
| `site` | `site`; the list is `sites` |
| `skills list`, other `skills` commands | `skills-list`, `skills` |
| `serve` | `serve-write`; with `--check`, `serve-check` |

## Reports of probe and probe-write

`probe` writes a file with the schema `s7comm-probe/1`, and `probe-write` one with `s7comm-probe-write/1`. The document on the standard
output has the same content in `report`, and the path in `file`, or `null` if there is no file. Only you can read the file, on Linux and macOS.

| Key | Meaning |
|---|---|
| `id`, `time` | The run |
| `tool`, `java`, `os` | The versions of the command and of its libraries, and the computer |
| `cpu`, `identity` | The address, and the identity with the serial number |
| `settings` | The options of the run. For a password, only whether there is one. `complete` is `false` in the file of a run that did not end |
| `checks` | Each check: `protocol`, `name`, `outcome`, `expected`, `detail`, `requests`, `facts` |
| `notRun` | What the run did not try, with the `reason` |
| `events` | What the libraries noticed, 100 lines at most |
| `anomalies` | The anomaly reports, 8 at most. They have no values |
| `targets` | `probe-write` only: each target, with its value `before` and `after` the run |
| `notRestored` | `probe-write` only: what does not hold its value before, or can still change, with the `reason` |
| `alarms` | `probe-write` only: a CPU that did not start again, or that can still stop or restart |

| Outcome | Meaning |
|---|---|
| `pass` | The answer is correct |
| `variant` | The CPU needs a known variant, and the command works with it |
| `fail` | A difference to investigate, in the CPU or in the command |
| `not-applicable` | The CPU does not have the function, or refuses it |
| `no-answer` | No answer in time, or a closed connection |

## Values

| Type | JSON |
|---|---|
| BOOL | `true` or `false` |
| Integers | A number |
| REAL, LREAL | A number. `NaN` and infinite values are texts |
| Durations | A text such as `PT0.25S` |
| Dates, times and texts | A text |
| Array | A list |

## Audit trail

The file has one JSON object on each line, with the schema `s7comm-cli/audit/1`. A change has a line before it, and one with its result.

| Key | Meaning |
|---|---|
| `time` | When, in UTC |
| `session` | The run of the command. `undo --session` takes it |
| `via` | `cli`, `ui` or `mcp` |
| `command` | The command |
| `site`, `host`, `connection` | The site profile, the CPU and how to reach it. No password |
| `change` | The change as the question shows it |
| `address`, or `variable` and `type` | What the change writes |
| `before`, `value` | The value before, and the one that the command sends |
| `result` | `asked`, `done`, or `failed: ` with the reason |
| `unknown` | `true` when the CPU can hold the new value, or a part of it, although the change failed. Else the key is missing |

At 10 MiB, `audit.jsonl` becomes `audit.1.jsonl`, and a new file starts. Five old files stay. `audit` and `undo` read the current file and
the newest old one. Two runs of `s7` at this moment can put a line in the old file.

The file `serve.jsonl` of `serve` has the same schema and the same limits. Its keys are `time`, `session`, `via`, `client`, `names`, and
`address` with `octets`, or `variable` with `value`.
