# Documentation of s7comm-cli

Start with [Read your first value](tutorials/read-your-first-value.md). `s7 COMMAND --help` shows the options on the terminal.

## Tutorials

- [Read your first value](tutorials/read-your-first-value.md): simulate a CPU, read a value, change it, and take the change back.
- [Publish a value](tutorials/publish-a-value.md): make a CPU whose value comes from a file.

## How-to guides

- [Use the command](how-to/use-the-command.md): daily tasks and scripts.
- [Read by name](how-to/read-by-name.md): S7-1200 and S7-1500 CPUs with S7comm-plus.
- [Use a site profile](how-to/use-a-site-profile.md): names for CPUs and addresses.
- [Survey a site](how-to/survey-a-site.md): collect, save and compare.
- [Run a checkout plan](how-to/run-a-checkout-plan.md): check a new installation, with a report.
- [Check a real CPU](how-to/check-a-device.md): a report for the project, from a test bench.
- [Undo a change](how-to/undo-a-change.md): the audit trail and the way back.
- [Run serve as a service](how-to/run-serve-as-a-service.md): publish values, accept writes, metrics and containers.
- [Use the page](how-to/use-the-page.md): read and write in a browser.
- [Open the page from the menu](how-to/open-the-page-from-the-menu.md): start it with one press.
- [Connect an AI agent](how-to/connect-an-ai-agent.md): the tools of `s7 mcp`.
- [Install the agent skills](how-to/install-agent-skills.md): teach an agent to use the command safely.
- [Report a protocol anomaly](how-to/report-a-protocol-anomaly.md): send a problem to the project.

## Reference

- [Commands](reference/commands.md): commands, options and exit codes.
- [Output](reference/output.md): formats, JSON documents and the audit trail.
- [Configuration](reference/configuration.md): environment, directories and files.
- [Site profiles](reference/site-profiles.md), [Checkout plan](reference/checkout-plan.md) and
  [Configuration of serve](reference/serve-configuration.md): the keys of each file.
- [Tools for AI agents](reference/mcp.md): the tools of `s7 mcp`, their arguments and results.
- [Limits](reference/limits.md): the limits and their defaults.

## Explanation

- [Safety rules](explanation/safety.md): the steps of each change, and why.

The pages of s7comm-java-client explain the protocol, the settings of the CPU and the error codes. Read these pages first if the
command cannot connect: they show how to permit PUT/GET communication, and how to switch off optimized access.
