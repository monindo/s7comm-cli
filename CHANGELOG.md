# Changelog

The most important changes of each version, the most recent first.

## 0.2.2 - 2026-12-30

- `ui` without a CPU on the command line, a site profile or a default site now asks for the site. It connects to no CPU before you choose.
- The name of the site in the bar changes the site. You can save the CPUs of the page to a site profile. Each such write asks first.
- `ui` keeps the theme, the help panel, the interval of Live, and the last sites and CPUs for the next start.
- `ui` has the new views Checks and Compare. A table names each value to write back when a check did not put it back.
- Watch and each CPU let you choose the interval. A value older than 30 seconds says so. A button saves all files of a task as one archive.
- New options of `ui`: `--open` opens the browser, `--listen` sets a local address and port, and `--idle` stops an unused program.
- `ui` also takes `--duration` as another name of `--for`, and has a Quit button. A new guide shows how to start it from the menu.
- New commands: `site list`, `site show`, `site add`, `site set`, `site use` and `site remove`.
- `site use` sets a default site. A command without `--site` and without `S7_SITE` then takes it. `mcp` never takes it.
- A profile named like a new `site` command, such as `list`, now needs `s7 site show`.
- A site profile can have `description`, `timeout` and `anomalyReports`. An older version refuses a profile with one of them.
- `checkout`: in JSON, a step whose value is not back has `notBack`, with the target and the value before.
- `ui` takes a file whose name has `(`, `)`, `!`, `~`, `*` or `'`, such as `plan (1).json`. Before, the page refused it.
- An I/O thread that ends on an error now gives a `HANDLER_ERROR` event. Before, its connections closed without an event.
- Security: a change of the site stops the live values and drops waiting plans. The program refuses a request made for another site.
- Security: `s7 site` and the page never write a certificate, a password or what an agent may write. They never remove `readOnly`.
- Security: `ui --open` does not put the key of the page in the arguments of a process.
- Security: in `plus sim`, an S7comm-plus subscription keeps one timer. Before, a client could make timers pile up without a bound.
- Security: the agent skill now tells an agent to give `--site` always, because the default site can be another plant.

## 0.2.1 - 2026-12-26

- `ui`: the page is now built around the site and its CPUs, not around the commands. A CPU has the tabs Overview, Values,
  Program, Checks, Compare and Changes, and no view asks again for the CPU that is open.
- `ui`: one list of values for each CPU, by address and by name together. The view Watch shows the lists of all CPUs.
- `ui`: help in the page. A panel explains each view, a term has a short note, and a failure comes with what to do.
- `ui`: a search with Ctrl+K, the keys `/` and `?`, and the buttons Back and Forward of the browser.
- `ui`: without a CPU, one button starts a simulated CPU on this computer and opens it.
- In JSON, a value of `read`, `watch` or `plus read` that the CPU refuses has `hints`, its likely causes, when the command
  knows some.
- `ui` now has every feature of the command: live values with trends, snapshots, the audit trail with `undo`, `checkout`, `probe`,
  `probe-write`, simulated CPUs, `serve` and the skills. A stop, a restart and `probe-write` ask for the name of the CPU.
- `ui` takes a `HOST` with the options of its connection, and `--serve-config` for the configurations that the page may run.
- After Ctrl+C, `checkout` puts the value of the running step back, and starts no other step.
- New page of `ui`, with a light and a dark theme. It shows the state of a CPU, live values, a tree of the variables, the blocks and the
  operations that run. A long operation no longer blocks the others.
- **Breaking change:** the search of the slot is now `s7 slots`. It has the options and the output of the old `s7 probe`, with the schema
  `s7comm-cli/slots/1`. The tool of `mcp` is `slots` too. Change the scripts that call `s7 probe`.
- New: `probe` checks everything that reads, over S7comm and S7comm-plus, and writes a report. It changes nothing. The report holds the
  address, the names and the values of the CPU: send it by e-mail, and do not attach it to a public issue.
- New: `probe-write` checks the writes on a test bench. It changes only what you name, then puts the values before back. The clock, a stop
  and the restarts have an option each. It cannot recognize a safety program: it warns before the question. Over S7comm, it leaves
  out a data block that the CPU does not call an ordinary one.
- `undo` after a `checkout` that was stopped, or that lost the network, also takes back a write without an answer. Before, it said that no
  value was left changed. The audit trail has the new key `unknown`.
- `undo` after a `checkout` whose write reached the CPU only in part no longer sends the value of the plan again.
- `undo` takes the last change that is still there: a `checkout` that put every value back no longer hides the change before it.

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
