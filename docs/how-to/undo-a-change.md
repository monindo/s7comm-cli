# Undo a change

How-to guide. Write back the values that a write or a checkout replaced.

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

## When it refuses

- The CPU holds another value now. Somebody or the program changed it. Read the value, and decide.
- The change was a stop, a start, or the clock. These have no value before.
- The write did not succeed. Read the value first: after a timeout, the CPU can have the new value.
