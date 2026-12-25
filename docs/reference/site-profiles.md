# Site profiles

Reference. A site profile gives names to CPUs and to addresses. It is a JSON file in the directory `sites` of the
[configuration directory](configuration.md#directories). The name of the file without `.json` is the name of the profile. `--site` also
takes the path of a file.

```json
{
  "schema": "s7comm-site/1",
  "readOnly": false,
  "cpus": {
    "press": {
      "host": "192.0.2.10",
      "slot": 2,
      "addresses": {
        "speed": "DB1.DBD4:REAL",
        "setpoint": "DB1.DBD8:REAL"
      }
    },
    "tank": {
      "host": "192.0.2.11",
      "certificate": "5f2b7c0e9d1a4b3c8e7f6a5d4c3b2a190817263544536271a0b1c2d3e4f50617",
      "variables": {
        "level": "Tank.level",
        "limit": "\"Tank 1\".limits.high"
      }
    }
  },
  "mcp": { "writable": ["press setpoint"], "writableVariables": ["tank limit"] }
}
```

| Key | Meaning |
|---|---|
| `schema` | Always `s7comm-site/1`. Necessary |
| `readOnly` | `true` refuses every change. Default: `false` |
| `cpus` | The CPUs, by name |
| `mcp.writable` | What an AI agent may write: the name of a CPU, a space, then an address or its name. Default: nothing |
| `mcp.writableVariables` | The same for variables by name: the name of a CPU, a space, then the name in `variables` or the name in the CPU, as `s7 plus symbols` shows it. Default: nothing |

| Key of a CPU | Meaning |
|---|---|
| `host` | IP address or host name. Necessary |
| `port`, `rack`, `slot`, `type`, `tsaps`, `timeout` | As the options of the same name |
| `addresses` | The addresses with their types, by name |
| `certificate`, `weakestSecurity`, `publicKey`, `user` | As the options of `s7 plus` |
| `variables` | The names of variables in the CPU, by name. For `s7 plus` |

A name starts with a letter. Then it has letters, digits, `_`, `.` and `-`, 64 characters at most. The name of an address must not be
an address itself. The name of the profile comes before a tag of the same name in the CPU: put quotes around the tag to reach it. An unknown key is a mistake, and stops the command.
