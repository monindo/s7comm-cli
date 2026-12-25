# Install the agent skills

How-to guide. A skill is a text that teaches an AI agent to use `s7` safely. The skills are under the licence MIT-0.

## Install

1. Go to your project.
2. Look at the skills: `s7 skills list`.
3. Install them for your agent:

```bash
s7 skills install --agent claude
s7 skills install --agent generic
```

`claude` writes in `.claude/skills`. `generic` writes in `.agents/skills`, which several other agents read. Without `--agent`, the
command asks for each agent that it finds in the project.

Add `--scope user` to install in your home directory, for all your projects. Add `--dry-run` to see the files first.

## Read a skill first

```bash
s7 skills show s7-cli
```

## Update

After an upgrade of `s7`, run `s7 skills update` in each project that has the skills. The command keeps a file that you changed.
`--force` replaces it.

## Remove

Run `s7 skills remove`. It removes only the files that it installed.

## Tools instead of a terminal

An agent that has no terminal can use the tools of [`s7 mcp`](connect-an-ai-agent.md).
