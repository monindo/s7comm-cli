# Connect an AI agent

How-to guide. `s7 mcp` gives an AI agent tools to read CPUs, with the Model Context Protocol.

## Give access to read

1. Make a [site profile](use-a-site-profile.md). The agent then reaches only the CPUs of the profile.
2. Add the server to the configuration of your agent. Many agents use this form:

```json
{
  "mcpServers": {
    "s7": { "command": "s7", "args": ["mcp", "--site", "plant"] }
  }
}
```

Without a site profile, the agent can read from each CPU that this computer reaches.

The tools are `list_cpus`, `probe`, `info`, `read`, `watch`, `blocks`, `clock` and `snapshot`.
For variables by name, they are `session_info`, `list_variables`, `read_variables`, `watch_variables` and `snapshot_variables`. The
site profile then needs the `certificate` of the CPU. None of these tools changes a CPU. A result over
256 KiB goes to a file of the state directory, and the agent gets its path.

## Give access to write

**Danger:** a write acts on the real equipment at once. An agent can make mistakes, and a text in a CPU can mislead it.

1. List each address that the agent may write in `mcp.writable` of the site profile. Variables by name go in
   `mcp.writableVariables`.
2. Add `--allow-write` to the arguments.
3. Add `--validate-each-write`: your application then asks you before each write. An application that cannot ask cannot write.

The agent can write only these addresses and variables, with their types. It can never set the clock, stop a CPU or start one. Each write goes to the
audit trail: `s7 audit` shows it, and `s7 undo --session` takes it back.
