# What each result means

| Result | Probable cause | Next step |
|---|---|---|
| Exit 3 on every command | Wrong address, CPU off, or a firewall on TCP 102 | Check the address with the network tools of the system |
| `slots` shows no slot | The host answers, but it is no S7 CPU, or it has no free connection | Close other clients. Check the kind of connection with `--type` |
| `info` works, a data block does not read | The block is optimized, or it does not exist | Use `s7 plus`, or `s7 blocks HOST` on an S7-300 or S7-400 |
| Access refused on an S7-1200 or S7-1500 | PUT/GET communication is off in the project | The human permits it in the project, or uses `s7 plus` |
| The address is out of range | The block is shorter than the address | Compare with the size in `s7 blocks HOST` |
| `s7 plus` stops at the certificate | The certificate is new, or somebody is between | The human compares the SHA-256 with the project |
| `s7 plus` has no TLS | The firmware is older than V4.3 (S7-1200) or V2.9 (S7-1500) | The human decides about `--weakest-security` |
| The password needs Java 25 | The CPU has a new form of password | Run `s7` with Java 25 |
| `probe` ends with exit 6 | A check is `fail` or `no-answer` | Read `detail` of the check. The human sends the report by e-mail |
| Exit 5 | The command refused the change | Read the message. Ask the human |
