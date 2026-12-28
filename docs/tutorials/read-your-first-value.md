# Read your first value

Tutorial. You start a simulated CPU on your computer, read a value and change it. You need no real CPU. You need the `s7`
command and two terminals. The [README](../../README.md#get-it) shows how to get the command on Windows and on other systems.

## 1. Start the simulator

In the first terminal, run:

```bash
s7 sim --port 1102 --set DB1.DBD4:REAL=12.5 --allow-writes
```

The command says that it serves on `127.0.0.1:1102`. It waits. Without `--allow-writes`, it refuses every write.

## 2. Find the slot

In the second terminal, run:

```bash
s7 slots 127.0.0.1 --port 1102
```

The table shows that the slot 1 accepts a connection. The other commands take the slot 1 by default.

## 3. Read a value

```bash
s7 read 127.0.0.1 --port 1102 DB1.DBD4:REAL
```

The value is 12.5. `DB1` is the data block, `DBD4` is the double word at the octet 4, and `REAL` is the type.

## 4. See a change before you send it

```bash
s7 write 127.0.0.1 --port 1102 DB1.DBD4:REAL 20 --dry-run
```

The command shows the value before and the value to send. It sends nothing.

## 5. Write the value

```bash
s7 write 127.0.0.1 --port 1102 DB1.DBD4:REAL 20
```

The command asks for a confirmation. Answer `y`. The table shows the value before and after.

## 6. Take the change back

```bash
s7 undo
```

Answer `y` again. The value is 12.5.

## 7. Stop the simulator

Press Ctrl+C in the first terminal.

Next: [use the command](../how-to/use-the-command.md) with a real CPU, or [publish a value](publish-a-value.md).
