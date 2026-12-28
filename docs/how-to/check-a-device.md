# Check a real CPU

How-to guide. `s7 probe` and `s7 probe-write` check how the command works with your CPU. Each one writes a report on your computer. Use a
CPU on a test bench, not an installation in production.

## Check the reads

1. Run the check:

```bash
s7 probe 192.0.2.10
```

It changes no value and no configuration. It tries S7comm by address and S7comm-plus by name.

2. If the CPU shows a certificate, compare its SHA-256 with the project. Then answer the question. A yes counts for this run only.
3. For more checks by address, add addresses of data blocks: `s7 probe 192.0.2.10 DB1.DBW0:INT DB1.DBD4:REAL`.
4. To choose the variables, add `--name`. Without it, the command takes at most 20.

For an S7-200 or a LOGO!, give `--tsaps`. If the CPU has a password, put it in `S7_PASSWORD`. The report never holds it.

Older firmware has no TLS. The report then names the option `--weakest-security`. Everybody on the network can read such a session.

`probe` opens subscriptions for a few seconds. To leave them out, add `--no-subscribe`.

## Compare ten values

A check that passes does not prove that a value is correct. Read ten values with `s7 read` or `s7 plus read`, and with a tool that you
trust. Compare them. Include a text, a decimal number, a date and a negative number.

## Send the report

Send the file to `dev@monindo.com`, also when every check passes. The command does not send it.

The report holds the address, the names and the values of the CPU. Do not attach it to a public issue. In the e-mail, write:

- The order number and the firmware of the CPU.
- The result of the comparison of the ten values.
- Whether the project permits PUT/GET communication.
- What the CPU does wrong with `s7`, if you know it.

If the end of the run speaks of a possible security issue, follow the [security policy](../../SECURITY.md).

## Check the writes

**Warning:** `probe-write` changes the values that you name for a moment. Name only data that moves no equipment and that no program
writes. The best target is a data block that you made for the test.

**Danger:** never name the data of a safety program. The command cannot recognize it, and it warns you before the question. Over
S7comm, it leaves out a data block that the CPU does not call an ordinary one. Many CPUs do not tell this. With `--name` only, there is no
such check.

1. List the variables that you can name. This run writes nothing:

```bash
s7 probe-write 192.0.2.10
```

A CPU without S7comm-plus gives no list. Take an address from the project.

2. See the changes. This run sends none:

```bash
s7 probe-write 192.0.2.10 --address DB1.DBW0:INT --dry-run
```

3. Run the check, and confirm:

```bash
s7 probe-write 192.0.2.10 --address DB1.DBW0:INT
```

4. Read the end of the output. A line that starts with `NOT RESTORED` gives a value to check, and to put back.
5. A line that starts with `CHECK AGAIN` gives a value that can still change: a write had no answer. Read it again after a minute. If it is
   the test value, run `s7 undo`.
6. Send the report, as above.

For a variable, use `--name Tank.count`. A value that needs several messages also needs `--split-writes`.

If the computer stops during the run, open the report. `targets` has each value before the run. When the CPU answers again, run
`s7 undo`: it puts back each value that still is a test value.

## Check the clock, a stop and a restart

**Danger:** a stop halts the machine, and a restart can start it. Do these checks only on a bench where nothing can move.

| Option | Effect |
|---|---|
| `--set-clock` | Sets the clock to the time that it has |
| `--stop` | Stops the program, then starts it again |
| `--warm-restart` | Restarts the program, over S7comm only |
| `--cold-restart` | Restarts the program with its initial data, over S7comm only. **It deletes the retentive data for good** |

```bash
s7 probe-write 192.0.2.10 --stop
```

The command asks one more question for each option. They run last, and only when every value is back. If the CPU does not start again, the
end of the run says it first. It also says when a stop or a restart had no answer: the CPU can then do it later.
Keep the machine safe, and look at the state with `s7 info`. After such a line, the run does no other of these checks.

The [report reference](../reference/output.md#reports-of-probe-and-probe-write) gives the keys and the outcomes. The
[safety rules](../explanation/safety.md#probe-write) explain how `probe-write` puts the values back.
