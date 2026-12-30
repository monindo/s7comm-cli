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

## The site of the page

The page of `ui` can change its site. These rules keep a request away from the wrong plant:

- Before you choose a site, the program itself refuses each request to a CPU.
- A change of the site stops the live values, and drops each plan that waits for an answer. A write that is being sent is never cut.
- Each request of the page names the site that it was made for. The program refuses a request for another one.
- A certificate that you trust counts for one CPU of one site, until the program ends.
- A lock of the start stays for each site. The lock of a profile counts too. The page can set this lock, and never removes it.

The page and `s7 site` write a profile only after you see what they write, or on your command. They never add to what an agent may write.
`s7 site add --replace` replaces the whole profile, so it also removes that list.

## probe-write

`probe` sends no change. `probe-write` changes the values that you name, then puts them back. Only a person can run it, in a
terminal or in the page of `ui`: `mcp` refuses it. It passes the same steps, with one confirmation for its plan, and it adds these rules:

- It writes to data blocks and markers only. An output moves equipment.
- It leaves out a value that moves by itself, and a variable whose program the CPU cannot check.
- It leaves out a date or a duration whose octets a write would change, for example one with a wrong day of the week.
- It puts the value before back also after a refusal, a lost answer or Ctrl+C.
- It writes this value only if the CPU still holds the test value. Another value belongs to a program or a person: it stays, and the report
  names it.
- After a write without an answer, it writes no more to this target. It waits some seconds, reads again, and puts the value back if the CPU
  took the write late.
- It puts a value back also when the audit trail cannot be written. A test value that stays is worse than a missing line. The run
  then stops.
- A clock, a stop or a restart needs its own option and its own confirmation. `--yes` is not enough.

The command cannot recognize a safety program, and it cannot know what a value does. Over S7comm, it leaves out a data block that the CPU
does not call an ordinary one. With `--name` only, it has no such information. It always warns before the question. Only you can choose data that moves nothing.

A killed process, or a lost network, puts nothing back. The report, written before the first change, has the values. `s7 undo` finds each
write of the run in the audit trail, also one without an answer, and puts the value back if the CPU still holds the test value.

A CPU can take a write, a stop or a restart after the end of the run. No command can prevent it. The end of the run then says
`CHECK AGAIN`, or that the stop or the restart had no answer. The exit code is 6.

The value goes back, but not always each octet of the data block. After an empty text, one octet that is not a part of the text can stay
changed.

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
