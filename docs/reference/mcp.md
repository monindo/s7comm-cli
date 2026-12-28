# Tools for AI agents

Reference. `s7 mcp` serves the Model Context Protocol. To set it up, see [Connect an AI agent](../how-to/connect-an-ai-agent.md).

## Protocol

| Item | Value |
|---|---|
| Transport | Standard input and output: JSON-RPC 2.0, one message on each line, 1 MiB at most |
| Versions | `2026-07-28` and `2025-11-25` |
| End | The server stops when the standard input closes |
| Messages for you | On the standard error |

## Tools that read

Each tool except `list_cpus` takes `cpu`, the name or the address of the CPU. Without a site profile, the tools that use addresses also take
`port`, `rack` and `slot`.

| Tool | Command | More arguments |
|---|---|---|
| `list_cpus` | `site` | None. It needs a site profile |
| `slots` | `slots` | None |
| `info` | `info` | None |
| `read` | `read` | `addresses` |
| `watch` | `watch` | `addresses`, `duration`, `count`, `interval` |
| `blocks` | `blocks` | None |
| `clock` | `clock` | None |
| `snapshot` | `snapshot` | `addresses`, `data_blocks` |
| `session_info` | `plus info` | None |
| `list_variables` | `plus symbols` | `block`, `blocks` |
| `read_variables` | `plus read` | `names` |
| `watch_variables` | `plus watch` | `names`, `duration`, `count` |
| `snapshot_variables` | `plus snapshot` | `names`, `all` |

`watch` and `watch_variables` need `duration`, 5 minutes at most, and `count`, 1000 at most.

With a site profile, the agent reaches only the CPUs of the profile, with their settings.

## Tools that write

| Tool | Command | Arguments |
|---|---|---|
| `write` | `write` | `cpu`, `address`, `values` |
| `write_variable` | `plus write` | `cpu`, `name`, `values` |

The server has these tools only with `--allow-write` and a list in the site profile. `write` needs `mcp.writable`. `write_variable` needs
`mcp.writableVariables`. The server refuses every other address and variable, and sends nothing.

With `--validate-each-write`, a person confirms each write in the application of the agent. The answer must come in 5 minutes, or 10 with the
version `2026-07-28`.

No tool runs `checkout`, `undo`, `survey`, `serve`, `probe` or `probe-write`. No tool sets the clock, stops a CPU or starts one.

## Results

| Case | Result |
|---|---|
| Exit code 0 | The document of the command |
| Exit code 6 | The document, and the messages |
| Another exit code | An error with the messages |
| More than 256 KiB | A document `s7comm-cli/mcp-file/1` with the path of a file. 20 files stay |
| `watch`, `watch_variables` | A document `s7comm-cli/mcp-watch/1` with the values |

One tool runs at a time. 16 calls at most run or wait.
