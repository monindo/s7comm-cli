# Safety rules

Explanation. Classic S7 has no real authentication and no encryption. Each computer on the network can change a CPU. The guards of `s7`
protect you from your own mistakes, and from an agent that goes too far. They do not protect the CPU.

## The steps of a change

Each change passes these steps in order:

1. The read-only lock. `--read-only`, `S7_READ_ONLY=true` or `readOnly` in the site profile refuses the change.
2. For an AI agent, the lists of the site profile. The agent writes only what they name.
3. `--dry-run`. It shows the change and sends nothing.
4. The confirmation. Without a terminal, the command needs `--yes`.
5. A line in the audit trail. Without this line, the command sends nothing.
6. The request, then a second line with its result.

`checkout` asks one time for all the writes of its plan. Each write then has its own lines.

## Why undo can refuse

A CPU runs a program, and other people use it too. When the CPU holds another value than the one of the write, somebody or something
changed it. `undo` then refuses, because the value before can be wrong now.

## A simulated CPU is also a target

`sim` and `serve` listen on your computer only, unless you give another address. They refuse every write by default. `serve` opens
only the values that its file marks, and only to the clients that the file lists. An address can be forged. Keep a simulated CPU
on a network that only trusted devices can reach.

## Why serve starts no program

A write comes from the network. S7comm does not tell who sent it, and S7comm-plus knows a password at most. `serve` therefore prints the write instead of starting a
program for it. You decide what reads this output, with which rights, and how it checks the value.

## S7comm-plus

`s7 plus` uses TLS. The certificate tells you that you talk to the same CPU as before. A session without TLS needs an explicit
option, because everybody on the network can then read it.
