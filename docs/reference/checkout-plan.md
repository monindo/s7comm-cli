# Checkout plan

Reference. `s7 checkout PLAN` reads one JSON file. An unknown key is a mistake, and stops the command before it sends anything.

## Keys of the file

| Key | Meaning |
|---|---|
| `schema` | Always `s7comm-checkout/1`. Necessary |
| `title` | The title of the reports. Default: the name of the file |
| `steps` | 1 to 500 steps. They run in this order |

## Keys of a step

| Key | Default | Meaning |
|---|---|---|
| `name` | None, necessary | The name in the reports. Each step has another one |
| `cpu` | None, necessary | A CPU of the site profile, or a host |
| `byName` | `false` | `true` uses names of variables, over S7comm-plus. The CPU must be in the site profile with its `certificate` |
| `write` | None | The address or the name to write first |
| `value` | None | The value for `write`: a number, a boolean, a text, or a list for an array |
| `restore` | `true` | Write the value before back at the end of the step |
| `read` | As `write` | The address or the name to compare |
| `equals` | None | The expected value |
| `min`, `max` | None | The expected range of a number, limits included |
| `within` | `0s` | How long to wait for the expected value, 1m at most |

- A step has `read`, `write`, or both. `read` needs `equals`, `min` or `max`.
- A name of the site profile can take the place of an address or of a variable.
- Durations, dates and times are texts, as in [`write`](commands.md#write).

## Results

| Result | Meaning |
|---|---|
| `pass` | The value is the expected one. For a write without a comparison: the CPU accepted it |
| `fail` | The value is another one |
| `error` | No comparison took place, or the value before is not back |

The command reads all values before the first write, and asks one time for all writes. A step that gives no value then is an `error`, and
the command does not write it. The exit code is 0 when all steps pass, else 6.

## Reports

| Option | File |
|---|---|
| `--report` | Markdown, with one line for each step |
| `--junit` | JUnit XML, with one test case for each step. `fail` is a failure, and `error` is an error |

The command writes new files only.
