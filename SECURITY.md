# Security policy

## Report a vulnerability

Send an e-mail to [dev@monindo.com](mailto:dev@monindo.com). Do not open a public issue for a vulnerability
that has no fix yet.

Include in your report:

1. The repository and the version (`s7 version`).
2. What an attacker can do, and what access the attacker needs.
3. The steps, a packet capture or a test that shows the problem.
4. The name to credit, if you want one.

Do not test on equipment or an installation that you do not own. Remove site data, such as addresses and process values,
from captures.

One report is enough for s7comm-cli and the S7comm libraries: the same team maintains them.

## What happens next

The maintainers reproduce the problem and find the affected versions. They publish a new version with the fix, and
describe the vulnerability in its release notes. Please keep the details private until then.

## What is a vulnerability

- The command changes a CPU without a confirmation, or in spite of `--read-only` or `--dry-run`.
- An AI agent changes a CPU without `--allow-write`, or at an address that `mcp.writable` does not list.
- An AI agent reaches a CPU that is not in the site profile of `s7 mcp`.
- `s7 serve` stores a write that its file does not permit, or starts a program.
- `s7 skills` writes or deletes a file outside the skills directory.
- Another computer, another web site or a request without the key of the session gets an answer of `s7 ui`.
- Text of a CPU controls the terminal, or adds a line to the output.
- A message of a CPU stops the command in another way than with an error and an exit code.

The S7 protocol has no encryption and no real authentication. That a host on the network can read or forge the traffic is a limit of
the protocol. `s7 sim` and `s7 serve` open a socket: by default only your computer reaches it. A text in a CPU that
misleads an AI agent is a limit of the agent: the rules above bound what it can do.

## Supported versions

The latest release receives security fixes.
