# Undo a change

How-to guide. Write back the values that a write, a checkout or a `probe-write` replaced.

1. Look at the last changes: `s7 audit`.
2. Look at what the command would send: `s7 undo --dry-run`.
3. Run `s7 undo`, and answer the question.

Give the same `--site` as for the write. For a CPU with a password, set `S7_PASSWORD` again.

## Take another change

Each run of `s7` has a session number in the audit trail. Give it:

```bash
s7 undo --session 5f2b7c0e
```

This is the only way for a write of an AI agent.

## After a run that was stopped

For `checkout` and `probe-write`, `s7 undo` also takes a write without an answer: the computer stopped, or the network was lost. It reads the
CPU first. It writes only if the CPU holds the value of the write. Without an answer, a part of a long value is enough.

A run that left no value changed does not count: `s7 undo` takes the change before it.

## When it refuses

- The CPU holds another value now. Somebody or the program changed it. Read the value, and decide.
- The change was a stop, a start, or the clock. These have no value before.
- A single write did not succeed. Read the value first: after a timeout, the CPU can have the new value.
