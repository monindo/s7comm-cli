# Configuration

Reference. Where `s7` takes its settings from.

## Order

1. An option of the command line.
2. The site profile.
3. The default.

For the site profile and the audit file, an environment variable comes after the option. A read-only lock from any place always wins.

## Environment

| Variable | Meaning |
|---|---|
| `S7_SITE` | As `--site` |
| `S7_PASSWORD` | The password for `s7 plus`, and of the CPU of `s7 serve` with names. No option gives it |
| `S7_READ_ONLY` | As `--read-only`, unless it is `false`, `0` or `no` |
| `S7_AUDIT_FILE` | As `--audit-file`, except for `serve` |
| `S7_CONFIG_DIR` | Configuration directory: the profiles are in `sites` |
| `S7_STATE_DIR` | State directory: the audit trail, the accepted writes of `serve`, and the large results of `s7 mcp` |

## Directories

| System | Configuration directory | State directory |
|---|---|---|
| Linux | `~/.config/s7` | `~/.local/state/s7` |
| macOS | `~/Library/Application Support/s7` | `state` in the configuration directory |
| Windows | `%APPDATA%\s7` | `%LOCALAPPDATA%\s7\state` |

On Linux, `XDG_CONFIG_HOME` and `XDG_STATE_HOME` replace the first part of the path. On Linux and macOS, only you can read the files
that `s7` writes there.

## Files

| File | Schema | Page |
|---|---|---|
| Site profile | `s7comm-site/1` | [Site profiles](site-profiles.md) |
| Checkout plan | `s7comm-checkout/1` | [Checkout plan](checkout-plan.md) |
| Configuration of `serve` | `s7comm-serve/1` | [Configuration of serve](serve-configuration.md) |

All of them are JSON, in UTF-8. An unknown key is a mistake.
