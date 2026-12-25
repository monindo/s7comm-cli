# Changelog

The most important changes of each version, the most recent first.

## 0.2.0 - 2026-12-25

First version.

- Commands `probe`, `info`, `read`, `write`, `watch`, `clock`, `blocks`, `upload`, `cpu` and `sim`.
- `write` tells in `verified` if the CPU holds the value. `doctor` gives the likely causes of a failed connection.
- A write of a text is refused if the CPU holds a text of another length.
- A confirmation, a dry run and a read-only lock for every change.
- Site profiles with named CPUs and addresses.
- `snapshot`, `diff` and `undo`, and `sim --from` a snapshot.
- `ui`, a page for a browser, and `mcp`, the tools for an AI agent.
- `watch --subscribe`, and `--anomaly-reports`.
- `plus`: S7comm-plus over TLS, with `info`, `certificate`, `browse`, `symbols`, `read`, `write`, `watch`, `snapshot`,
  `diff`, `cpu` and `sim`. `undo`, `ui`, `mcp` and the site profiles know variables by name too.
- A write by name is refused if the CPU cannot check that its program is still the same. `--unchecked-program` permits it.
- `plus` for older firmware without TLS, only with `--weakest-security`.
- `serve`: a simulated CPU with values from files, HTTP, the standard input or generators, with metrics. The values have addresses,
  or names over S7comm-plus.
- `survey` for several CPUs, and `checkout` for a plan of checks with reports.
- `doctor`, `describe` and `version`.
- `skills`: six skills for AI agents, under MIT-0.
- A recipe for a container image.
- An audit trail of the changes, with old files, and a completion script for bash and zsh.
- Tables and JSON, and stable exit codes.
