# Use the command

How-to guide.

## Find the connection settings

```bash
s7 probe 192.0.2.10
```

The table shows the slots that accept a connection. Several slots can accept: take 1 for an S7-1200 or S7-1500, and 2 for an
S7-300. Give it to the other commands with `--slot`.

## Read and watch

```bash
s7 read 192.0.2.10 DB1.DBD4:REAL DB1.DBX12.0 "DB1.DBB20:STRING[20]"
s7 watch 192.0.2.10 DB1.DBD4:REAL --interval 500ms
```

Put quotes around an address with brackets, because a shell can change it.

## Write

1. Look at the change first: `s7 write 192.0.2.10 DB1.DBW8:INT 1500 --dry-run`.
2. Run the command without `--dry-run`, and answer the question.
3. Compare the value after the write with the value that you sent.

Put a negative value after `--`: `s7 write 192.0.2.10 -- DB1.DBW8:INT -5`.

## Use it in a script

```bash
s7 read 192.0.2.10 DB1.DBD4:REAL | jq '.values[0].value'
```

Test the exit code. A script that must never change a CPU sets `S7_READ_ONLY=true`.

## Simulate a CPU

```bash
s7 sim --port 1102 --db 1=512 --db 2=64 --set DB2.DBW0:INT=7 --allow-writes
```

Only your computer reaches it, unless you give another address with `--bind`. Do that only on a network that you trust: the
protocol has no authentication.
