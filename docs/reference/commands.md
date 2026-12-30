# Commands

Reference. `s7 --version` shows the version. Each command has `--help`.

## Options of every command

| Option | Meaning |
|---|---|
| `--help` | Show the options |
| `--output` | `table` or `json`. Default: table on a terminal, else JSON |

## Options of the commands that talk to a CPU

These commands take a `HOST` first: the IP address or the name of the CPU, or its name in the site profile. `diff` takes the
options with `--live`. An option replaces the setting of the site profile.

| Option | Default | Meaning |
|---|---|---|
| `--site` | `S7_SITE` in the environment, then the default site | Site profile: its name, or the path of a JSON file |
| `--port` | 102 | TCP port |
| `--rack` | 0 | Rack of the CPU |
| `--slot` | 1 | Slot of the CPU |
| `--type` | pg | Kind of connection: pg, op or basic |
| `--tsaps` | From the three options above | Local and remote TSAP, for example `03.00,02.00` |
| `--timeout` | 3s | Time to wait for an answer, 50ms to 1m |
| `--anomaly-reports` | Off | Print a report when the CPU answers against the protocol. It has no values and no addresses of hosts |

## Options of the commands that can change a CPU

For `write`, `clock`, `cpu`, `undo`, `checkout`, `probe-write`, `plus write` and `plus cpu`:

| Option | Meaning |
|---|---|
| `--yes` | Send the change without a question |
| `--dry-run` | Show the change, and do not send it |
| `--read-only` | Refuse every change. `S7_READ_ONLY=true` and `readOnly` in the site profile do the same |
| `--audit-file` | The audit trail. `S7_AUDIT_FILE` does the same. Default: `audit.jsonl` in the state directory |

The audit trail gets two JSON lines for each change: one before it, and one with its result. Without the first line, the command
sends nothing. See [Audit trail](output.md#audit-trail).

## probe

`s7 probe HOST [ADDRESS...]` checks everything that reads, over S7comm and S7comm-plus, and writes a report. It changes no value and no
configuration. See [Check a real CPU](../how-to/check-a-device.md).

| Option | Default | Meaning |
|---|---|---|
| `--address` | None | The same as an address after the host. Can be repeated |
| `--name` | At most 20 variables that the command chooses | A variable to read over S7comm-plus. Can be repeated |
| `--no-subscribe` | Off | Leave out the subscriptions |
| `--classic-password` | Off | Also check the password of S7comm. **Everybody on the network can read it** |
| `--file` | `probe-<date>-<id>.json` | The file of the report |

`--certificate`, `--user`, `--weakest-security` and `--public-key` are those of `plus`. Without `--slot`, `--tsaps` or a setting of the site
profile, the command searches the slot. The exit code is 6 when a check is `fail` or `no-answer`. It is 3 when the CPU cannot be reached,
and there is no file then. When the file cannot be written, the results are on the standard output only, and the exit code is 1.

## probe-write

`s7 probe-write HOST` checks the writes, and puts the values before back. **Danger:** use it on a test bench only. Without a target, it lists
variables and writes nothing. It has the options of the commands that change a CPU, and those of `plus` that `probe` has.

| Option | Default | Meaning |
|---|---|---|
| `--address` | None | An address of a data block or of the markers. Can be repeated |
| `--name` | None | A variable. Can be repeated |
| `--split-writes` | Off | Also write values that need several messages |
| `--file` | `probe-write-<date>-<id>.json` | The file of the report |
| `--set-clock` | Off | Set the clock to the time that it has |
| `--stop` | Off | Stop the program of the CPU, then start it again |
| `--warm-restart` | Off | Restart the program, over S7comm |
| `--cold-restart` | Off | Restart the program with its initial data. **This deletes the retentive data for good** |
| `--confirm-set-clock`, `--confirm-stop`, `--confirm-warm-restart`, `--confirm-cold-restart` | Off | Confirm the action without a question. `--yes` is not enough |

The exit code is 6 when a check is `fail` or `no-answer`, or when a value is not back or can still change. It is 1 when a line of the audit trail or the
file of the report cannot be written. Over S7comm, the command leaves out a data block that the CPU does not call an
ordinary one.

## slots

`s7 slots HOST` opens one connection for each slot, and shows what the CPU grants. `--max-slot` is the last slot to try, 4 by
default.

## info

`s7 info HOST` shows the identity, the state, the protection level and the clock. What a CPU refuses is in `errors`.

## read

`s7 read HOST ADDRESS...` reads one address or more. An array gives a list.

In JSON, a value that the CPU refuses has `error`. It also has `hints`, the likely causes, when the command knows some.
`watch` and `plus read` do the same.

## write

`s7 write HOST ADDRESS VALUE...` writes one address. It shows the value before and after. In JSON,
`before` or `after` is `null` when the octets in the CPU are not a value of the type.

`verified` is `true` in JSON if the CPU held the value right after the write. No other request of the command goes between them.

| Type | Value on the command line |
|---|---|
| BOOL | `true`, `false`, `1`, `0`, `on`, `off` |
| Integers | `1500`, `-5`, `0xFF` |
| REAL, LREAL | `12.5` |
| Durations | `250ms`, `2s`, `5m`, `1h` |
| Dates and times | `2026-12-23`, `10:11:12`, `2026-12-23T10:11:12` |
| Texts | The text |

## watch

`s7 watch HOST ADDRESS...` shows the values, then each change. `--interval` is the time between two reads, 1s by default.
`--for` is the longest time, 1h by default. `--count` stops after a number of changes. JSON output has one document on each line.

`--subscribe` asks the CPU to send the changes, instead of reading. Only some CPUs have this service, for example an S7-400, and only
for data blocks.

## clock

`s7 clock HOST` shows the clock. `--set` sets it, to `now` or to a time.

## blocks

`s7 blocks HOST` lists the blocks. `--block-type` takes one type only.

## upload

`s7 upload HOST BLOCK FILE` copies a block into a new file. It never replaces a file.

## cpu

`s7 cpu HOST ACTION` does `stop`, `warm` or `cold`. **Danger:** a stop ends the control of the process at once.

## snapshot

`s7 snapshot HOST [ADDRESS...]` saves the identity and the values of a CPU. Without an address, it reads every address of the CPU in
the site profile. `--data-blocks` also reads each data block in full. `--file` writes a new file, and never replaces one. The values
come from several messages: they are not of one instant.

## diff

`s7 diff SNAPSHOT OTHER` compares two snapshots. With `--live`, `OTHER` is a CPU: the command reads there the addresses of the first
snapshot. `#3` after a name is the element 3 of an array; the first one is `#0`. The exit code is 0 with and without differences, and
6 when a value was not read. For a snapshot of variables, use `plus diff` instead of `--live`.

## undo

`s7 undo` writes back the value that the last write replaced. It uses the audit trail. It refuses when the CPU holds another value
now. After a `checkout` or a `probe-write`, it takes back each value that the run left changed. It also takes a write without an answer, and
reads the CPU first. The exit code is 6 when it refuses some of them. `--session` takes another write, as `s7 audit` shows it. It is necessary for the write of an agent. Give the same `--site` as for the
write. It also takes a `plus write` back, with the certificate and the user of that write. A CPU with a password needs
`S7_PASSWORD`.

## audit

`s7 audit` shows the last lines of the audit trail, 50 by default. `--count` gives another number. It reads the current file and the
newest old one.

## survey

`s7 survey [HOST...]` reads the identity, the state and the protection of several CPUs. Without a host, it takes every CPU of the site
profile. It does not search a network. `--snapshots` also saves the named addresses and variables, in new files of a directory.

## checkout

`s7 checkout PLAN` runs a [checkout plan](checkout-plan.md). `--report` writes a Markdown file, and `--junit` a JUnit XML file. It takes the
options of the commands that talk to a CPU, for the CPUs that are not in the site profile.

## site

`s7 site PROFILE` checks a site profile, and shows its CPUs and addresses. Without a profile, or with `--list`, it lists the profiles.
See [Site profiles](site-profiles.md).

The commands below make and change the profiles of the configuration directory. They keep the parts of the file that you do not name.
They never write a certificate, a key, a password or what an AI agent may write: change the file for these.

## site list

`s7 site list` lists the profiles, and marks the default one.

## site show

`s7 site show PROFILE` does the same as `s7 site PROFILE`. Use it for a profile whose name is a word of this command, such as `list`.

## site add

`s7 site add PROFILE` makes a profile. It asks before it replaces one.

| Option | Default | Meaning |
|---|---|---|
| `--cpu` | None | A CPU: `NAME=HOST`, then a space before each `KEY=VALUE`. The keys are `port`, `rack`, `slot`, `type`, `tsaps`, `timeout` and `user`. Can be repeated |
| `--description` | None | One line about the site |
| `--timeout` | None | The time to wait for each CPU that has no time of its own |
| `--anomaly-reports` | Off | Print a report when a CPU of the site answers against the protocol. With `no-` before its name, the option switches the setting off |
| `--read-only` | Off | Refuse every change of the CPUs, and every change of the profile by this command. To remove this lock, change the file |
| `--replace` | Off | Replace the profile of the same name, with everything in it |
| `--yes` | Off | Replace without a question |

```bash
s7 site add plant --description "Hall 3" --cpu "press=192.0.2.10 slot=2" --cpu tank=192.0.2.11
```

## site set

`s7 site set PROFILE` changes a profile. It takes `--cpu`, `--description`, `--timeout`, `--anomaly-reports` and `--read-only` of
`site add`. An empty value removes a setting. For a CPU of the profile, `--cpu` changes only the keys that you give.

| Option | Default | Meaning |
|---|---|---|
| `--remove-cpu` | None | Remove a CPU with its addresses. Can be repeated |

## site use

`s7 site use PROFILE` sets the default site. A command without `--site` and without `S7_SITE` then takes this profile. `s7 mcp` never
takes it. `--none` removes the default site.

## site remove

`s7 site remove PROFILE` deletes a profile, after a question. `--yes` deletes it without one. The audit trail stays.

## sim

`s7 sim` simulates a CPU until Ctrl+C.

| Option | Default | Meaning |
|---|---|---|
| `--bind` | 127.0.0.1 | Local address |
| `--port` | 102 | TCP port; 0 takes a free one |
| `--db` | 1=256 | A data block and its size. Give it once for each block |
| `--set` | None | A value at the start, `ADDRESS=VALUE` |
| `--from` | None | Start with the values of a file of `s7 snapshot`. A snapshot of variables does not work |
| `--allow-writes` | Off | Clients can write everywhere |
| `--allow-control` | Off | Clients can set the clock, stop and start |
| `--for` | 24h | Longest time |

## serve

`s7 serve FILE` simulates a CPU whose values come from files, web servers, the standard input or generators. The
[configuration](serve-configuration.md) is a JSON file. The values have addresses, for S7comm, or names, for S7comm-plus.

| Option | Default | Meaning |
|---|---|---|
| `--check` | Off | Check the file, ask each source one time, and stop |
| `--watch-config` | Off | Load the file again when it changes. SIGHUP does it too |
| `--read-only` | Off | Refuse every write |
| `--audit-file` | `serve.jsonl` in the state directory | The file for the accepted writes |
| `--metrics` | None | Give metrics over HTTP on `ADDRESS:PORT` |
| `--metrics-allow-from` | None | A client or a network that may read the metrics. Give it once for each one, 32 times at most |
| `--for` | No limit | Longest time |

## ui

`s7 ui` opens a page for a browser of this computer, and prints its address. See [Use the page](../how-to/use-the-page.md).

| Option | Default | Meaning |
|---|---|---|
| `--site` | `S7_SITE`, then the default site | Site profile. Without one, the page asks for the site |
| `--port` | A free one | TCP port of the page, on 127.0.0.1 |
| `--listen` | None | The address and the TCP port of the page, in place of `--port`. Only an address of this computer: 127.0.0.1, [::1] or localhost |
| `--open` | Off | Also open the page in the default browser of this computer |
| `--read-only` | Off | Refuse every change |
| `--for`, `--duration` | 24h | Longest time |
| `--idle` | None | Also stop when no page is open for this time, 1m or more. It never stops while a task or a simulated CPU runs |
| `--cpu-port` | None | The TCP port of HOST. Default: 102 |
| `--rack` | None | The rack of HOST. Default: 0 |
| `--slot` | None | The slot of HOST. Default: 1 |
| `--type` | None | The kind of connection of HOST: pg, op or basic. Default: pg |
| `--tsaps` | None | The two TSAPs of HOST, for example 03.00,02.00 |
| `--certificate` | None | The SHA-256 of the certificate of HOST. Without it, the page shows the certificate and asks |
| `--user` | None | The user, if HOST has user names. The password is in S7_PASSWORD in the environment, never in the page |
| `--weakest-security` | None | The weakest protection to accept for HOST: tls, session-key or none. Default: tls. Everybody on the network can read a session without TLS |
| `--public-key` | None | The public key of HOST, if it has no TLS |
| `--ca` | None | A PEM file with the certificate authority of the project. The page can use it for each CPU, in place of a certificate |
| `--timeout` | None | The time to wait for an answer of any CPU. Default: 3s, or 5s by name |
| `--anomaly-reports` | None | Show a report, without values and addresses, when a CPU answers against the protocol |
| `--audit-file` | None | The audit trail. Also with S7_AUDIT_FILE in the environment. Default: audit.jsonl in the state directory |
| `--serve-config` | None | A configuration of s7 serve that the page may run. Can be repeated. The page runs no other one |

With a `HOST`, the page starts with this CPU. The options of a connection are for it.

## mcp

`s7 mcp` serves tools to an AI agent on standard input and output. See [Connect an AI agent](../how-to/connect-an-ai-agent.md).

| Option | Meaning |
|---|---|
| `--site` | Site profile. The agent then reaches only its CPUs |
| `--allow-write` | Also serve `write` and `write_variable`, for what `mcp.writable` and `mcp.writableVariables` list |
| `--validate-each-write` | A person confirms each write in the application of the agent |

## plus

`s7 plus` has the commands for S7comm-plus: names instead of addresses. An S7-1200 from firmware V4.3 and an S7-1500 from V2.9
have TLS. An older one needs `--weakest-security`. See [Read by name](../how-to/read-by-name.md).

All of them except `sim` take a `HOST` first, and these options:

| Option | Default | Meaning |
|---|---|---|
| `--site` | `S7_SITE` in the environment | Site profile, for the settings of the CPU and the names of its variables |
| `--port` | 102 | TCP port |
| `--timeout` | 5s | Time to wait for an answer |
| `--certificate` | None | SHA-256 of the certificate of the CPU |
| `--ca` | None | PEM file with the certificate authority. The certificate of the CPU must name the host |
| `--user` | None | User, for a CPU with user names |
| `--weakest-security` | tls | Weakest protection to accept: `tls`, `session-key` or `none`. **Everybody on the network can read a session without TLS** |
| `--public-key` | None | Public key of a CPU without TLS, if the command does not know it |

The password comes from `S7_PASSWORD` in the environment only. The command sends it if the CPU asks for it.

## plus info

`s7 plus info HOST` shows the protection of the session, the certificate, the access that the CPU gives, the identity, the state and the clock.

## plus certificate

`s7 plus certificate HOST` shows the SHA-256, the names and the validity of the certificate of a CPU. It needs no `--certificate`,
trusts nothing and sends no password. Compare the SHA-256 with the project before you use it.

## plus browse

`s7 plus browse HOST [NAME]` lists the names one level at a time. Without a name, it lists the data blocks and the tags. With the name of a
data block, a structure or an array of structures, it lists what is inside.

## plus symbols

`s7 plus symbols HOST [BLOCK]` lists the variables with their types. `--blocks` lists the data blocks only.

## plus read

`s7 plus read HOST NAME...` reads one variable or more. An array gives a list. A name that the CPU does not have fails alone: the exit
code is 6.

## plus write

`s7 plus write HOST NAME VALUE...` writes one variable. It has the options of the commands that change a CPU. `s7 undo` takes the
write back.

The command writes the value, then reads it before any other request. A CPU checks only a member that stands directly in a data block. For
a member of a structure, an array, an element of one or a tag, the command refuses the write with the exit code 5. `--unchecked-program`
permits it, also for `undo` and `checkout`. **Danger:** if somebody loads another program at this moment, the value can go to another
variable.

## plus watch

`s7 plus watch HOST NAME...` shows the values, then the changes that the CPU sends. `--interval`, `--for` and `--count` are those of
`watch`.

## plus snapshot

`s7 plus snapshot HOST [NAME...]` saves the identity and the values of variables. Without a name, it reads every variable of the CPU in
the site profile. `--all` reads every variable of the CPU. `--file` writes a new file, and never replaces one.

## plus diff

`s7 plus diff HOST SNAPSHOT` compares a snapshot of variables with the CPU. Its output and its exit codes are those of `diff`.

## plus cpu

`s7 plus cpu HOST ACTION` does `stop` or `start`. **Danger:** a stop ends the control of the process at once.

## plus sim

`s7 plus sim` simulates an S7-1500, and prints the SHA-256 of its certificate. With `S7_PASSWORD` in the environment, clients need this
password. `--from` starts with the variables of a file of `s7 plus snapshot`, without the elements of arrays of structures. `--bind`, `--port`, `--allow-writes`, `--allow-control` and `--for` are those of `sim`. `--var` adds a variable,
`NAME:TYPE=VALUE`:

| Example | Variable |
|---|---|
| `Tank.level:REAL=12.5` | `level` in the data block `Tank` |
| `Tank.name:STRING[20]=water` | A text of 20 characters at most |
| `'Tank.counts:INT[3]=1 2 3'` | An array with the indexes 0 to 2 |
| `Start:BOOL` | A tag |

`--weakest-security` also accepts clients without TLS, and the command then prints its public key. `--no-tls` refuses TLS, as old
firmware does.

## doctor

`s7 doctor` checks Java, the directories, the site profile, and the connection to each CPU of the profile. The exit code is 6 when a check
fails. In JSON, a CPU that does not answer has the `class` of the failure and `hints`, its likely causes. An S7-1200 or S7-1500 can refuse the check by address and pass the one by name.

## describe

`s7 describe` gives every command, option, exit code and limit in one JSON document.

## version

`s7 version` shows the versions of the command, of its libraries and of Java.

## skills

`s7 skills` has the commands for the agent skills. See [Install the agent skills](../how-to/install-agent-skills.md).

## skills list

`s7 skills list` lists the skills of this version, the agents, and the installed skills.

## skills show

`s7 skills show SKILL [FILE]` prints a file of a skill, `SKILL.md` by default.

## skills install

`s7 skills install [SKILL...]` installs the skills, all of them by default. It keeps a file that you changed, or that it did not install.
The exit code is then 6. `skills update` and `skills remove` have the same options:

| Option | Default | Meaning |
|---|---|---|
| `--agent` | auto | `claude`, `generic`, or `auto`: the agents of the project |
| `--scope` | project | `project` or `user` |
| `--dir` | None | A skills directory, in place of the two options above |
| `--force` | Off | Also replace or delete the files that you changed |
| `--dry-run` | Off | Show the files, and change none |
| `--yes` | Off | Take every agent without a question |

## skills update

`s7 skills update [SKILL...]` brings the installed skills to this version.

## skills remove

`s7 skills remove [SKILL...]` removes the skills that `s7` installed.

## completion

`s7 completion` prints a completion script for bash and zsh. Load it with `source <(s7 completion)`.

## Exit codes

| Code | Meaning |
|---|---|
| 0 | Success |
| 1 | Internal error |
| 2 | Wrong command line |
| 3 | No answer |
| 4 | The CPU refused, or its answer does not decode |
| 5 | A safety rule refused the change |
| 6 | Some values failed |

## Environment

See [Configuration](configuration.md).
