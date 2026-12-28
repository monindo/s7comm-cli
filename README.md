# s7comm-cli

[![Maven](https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fmaven.monindo.com%2Fcom%2Fmonindo%2Fprotocol%2Fs7comm-cli%2Fmaven-metadata.xml&label=maven.monindo.com)](https://maven.monindo.com/com/monindo/protocol/s7comm-cli/maven-metadata.xml)
[![Licence](https://img.shields.io/github/license/monindo/s7comm-cli)](LICENSE)
[![Java 21](https://img.shields.io/badge/Java-21%2B-orange)](https://openjdk.org/projects/jdk/21/)
[![SBOM](https://img.shields.io/badge/SBOM-CycloneDX-blue)](#sbom-and-signatures)

`s7` is one command for the people who install, commission, maintain and integrate SIMATIC S7 CPUs, and for the AI agents that
help them. It is built on the [s7comm-java-client](https://github.com/monindo/s7comm-java-client) and
[s7comm-java-server](https://github.com/monindo/s7comm-java-server) libraries. It is part of the
[Monindo protocol libraries](#monindo-protocol-libraries).

`com.monindo.protocol:s7comm-cli` · Java 21 or later · AGPL-3.0-only

**Status: in development.** Version 0.x: the commands, their options and their outputs can change before 1.0.

## Help us: check it with your devices

We test `s7` against third-party software in a lab. We now need results from real CPUs. If you have a CPU on a test bench, run:

```bash
s7 probe 192.0.2.10
```

The command changes no value and no configuration. It opens subscriptions for a few seconds and ends them; `--no-subscribe` leaves
them out. It writes a report on your computer and sends it to nobody. The report holds the address, the names and the values of the
CPU.

Send the report to **dev@monindo.com**, also when every check passes. If you can, compare ten values with a tool that you trust, and
tell us the result. [Check a real CPU](docs/how-to/check-a-device.md) gives the details.

## What it does

- **Read and write** by address with `read`, `watch` and `write`, or by name over TLS with `plus`.
- **Look at a CPU**: `slots`, `info`, `blocks`, `clock` and `upload`.
- **Change values safely**: a dry run, a confirmation, an audit trail and a read-only lock. `undo` takes a change back.
- **Check a CPU on a test bench**: `probe` tries everything that reads, and `probe-write` the writes. Both write a report.
- **Document a site**: `survey`, `snapshot` and `diff` show what is there and what changed.
- **Check a new installation**: `checkout` runs a plan, and writes Markdown and JUnit reports.
- **Simulate a CPU**: `sim` starts from options or from a snapshot. `serve` takes live values from files, web servers or a script, and gives them by address
  or by name.
- **Show values in a browser**: `ui` opens a page on this computer, with every feature of the command.
- **Work with AI agents**: `mcp` gives an agent tools, read-only by default. `skills install` teaches an agent to use the command.
  `describe` gives every command in JSON.

## Get it

### Windows

There is no Windows package yet. Use the jar, with a Java runtime from `winget`. You need Windows 10 or 11.

1. In PowerShell, install Java 21:

```powershell
winget install --id EclipseAdoptium.Temurin.21.JRE --exact
```

2. Close PowerShell and open it again, so that it finds Java.
3. Download the latest version, and make the command `s7`:

```powershell
$dir = "$env:LOCALAPPDATA\Programs\s7"
$url = "https://maven.monindo.com/com/monindo/protocol/s7comm-cli"
$version = ([xml](curl.exe -fsSL "$url/maven-metadata.xml")).metadata.versioning.release
New-Item -ItemType Directory -Force $dir | Out-Null
curl.exe -fsSLo "$dir\s7.jar" "$url/$version/s7comm-cli-$version-all.jar"
Set-Content "$dir\s7.cmd" '@java -jar "%~dp0s7.jar" %*'
```

4. Add the folder to your `PATH`, one time only:

```powershell
$path = [Environment]::GetEnvironmentVariable('Path', 'User')
[Environment]::SetEnvironmentVariable('Path', "$path;$dir", 'User')
```

5. Open a new terminal. The command works in PowerShell and in the Command Prompt:

```powershell
s7 version
```

To upgrade, do step 3 again. Your site profiles do not change.

Windows Firewall can ask about Java when you start `s7 sim` or `s7 serve`. Allow it on the private network only if other
computers must connect.

### Other systems, or the jar

You need Java 21 or later. Download the self-contained jar from the Maven repository of Monindo,
`https://maven.monindo.com`, or run it with [JBang](https://www.jbang.dev/):

```bash
# the latest released version; or set VERSION to the one that you want
VERSION=$(curl -fsSL https://maven.monindo.com/com/monindo/protocol/s7comm-cli/maven-metadata.xml \
    | sed -n 's:.*<release>\(.*\)</release>.*:\1:p')
curl -fsSLo s7.jar \
    https://maven.monindo.com/com/monindo/protocol/s7comm-cli/$VERSION/s7comm-cli-$VERSION-all.jar
java -jar s7.jar version

jbang --repos mavencentral,monindo=https://maven.monindo.com com.monindo.protocol:s7comm-cli:$VERSION version
```

To build it from the sources, see [CONTRIBUTING.md](CONTRIBUTING.md). Then run
`java -jar target/s7comm-cli-*-all.jar`.

## Quick start

In these examples, `s7` is the command that you made on Windows, or `java -jar s7.jar`: for the jar, make it a shell alias.

Start a simulated CPU, then read from it in another terminal:

```bash
s7 sim --port 1102 --set DB1.DBD4:REAL=12.5 --allow-writes
s7 read 127.0.0.1 --port 1102 DB1.DBD4:REAL M10.2
s7 write 127.0.0.1 --port 1102 DB1.DBW8:INT 1500
```

Read from a real S7-300:

```bash
s7 slots 192.0.2.10
s7 read 192.0.2.10 --slot 2 DB1.DBD4:REAL
```

## Good to know

- A change asks for a confirmation. Without a terminal, it needs `--yes`.
- `--dry-run` shows a change and does not send it. `--read-only`, or `S7_READ_ONLY=true`, refuses every change.
- A [site profile](docs/how-to/use-a-site-profile.md) gives names to your CPUs and addresses.
- `s7 plus` reads and writes [variables by name](docs/how-to/read-by-name.md) over TLS, in optimized data blocks too. Older firmware
  without TLS works after an explicit option.
- On a terminal the output is a table. In a pipe it is JSON, with a schema name.
- The exit codes are stable: see [Commands](docs/reference/commands.md).
- Not yet tried on a physical CPU.

## Documentation

| You want to | Read |
|---|---|
| Try the command on one computer | [Read your first value](docs/tutorials/read-your-first-value.md) |
| Publish a value as a CPU | [Publish a value](docs/tutorials/publish-a-value.md) |
| Read an S7-1200 or S7-1500 by name | [Read by name](docs/how-to/read-by-name.md) |
| Work on a real site | [Use a site profile](docs/how-to/use-a-site-profile.md) |
| Check a CPU on a test bench, and send a report | [Check a real CPU](docs/how-to/check-a-device.md) |
| Connect an AI agent | [Connect an AI agent](docs/how-to/connect-an-ai-agent.md) |
| Understand the safety rules | [Safety rules](docs/explanation/safety.md) |
| See every command and option | [Commands](docs/reference/commands.md) |
| See every page | [Documentation](docs/README.md) |
| See what changed in each version | [Changelog](CHANGELOG.md) |

## Security

Classic S7 has no real authentication and no encryption. Use the command only on a network that you are allowed to use and
that only trusted devices can reach, and test changes on a test network first. The project does not claim IEC 62443
compliance or certification.

To report a vulnerability, read [SECURITY.md](SECURITY.md). To report a bug or ask for a feature, read
[CONTRIBUTING.md](CONTRIBUTING.md).

## SBOM and signatures

Each release in the Maven repository has an SBOM, in the CycloneDX format. It lists the libraries that the CLI runs
with, with their versions and licences.

Monindo signs each file of a release with its release key. The signature of a file is the file with `.asc` added to
its name, in the same folder. The release key:

- User ID: `Monindo <dev@monindo.com>`
- Fingerprint: `9B89 50E0 AE27 1249 B236  D753 7F60 8781 D422 5E28`

To verify the jar that you downloaded in [Get it](#get-it), download its signature and the SBOM, get the key from a
key server, then verify the signature:

```bash
curl -fsSLo s7.jar.asc \
    https://maven.monindo.com/com/monindo/protocol/s7comm-cli/$VERSION/s7comm-cli-$VERSION-all.jar.asc
curl -fsSLO https://maven.monindo.com/com/monindo/protocol/s7comm-cli/$VERSION/s7comm-cli-$VERSION-cyclonedx.json
gpg --keyserver hkps://keys.openpgp.org --recv-keys 9B8950E0AE271249B236D7537F608781D4225E28
gpg --verify s7.jar.asc s7.jar
```

gpg must print `Good signature from "Monindo <dev@monindo.com>"`. If it warns that the key is not certified, make
sure that the fingerprint that it prints is the fingerprint above.

## Monindo protocol libraries

Monindo publishes open-source Java libraries and command-line tools for building and industrial automation protocols.
They share one design: Java 21 or later, no third-party runtime dependency in the core libraries, network writes
refused by a server until the application allows them, and tests against independent third-party implementations.

| Protocol | Shared layer | Client | Server | Command line | Other |
|---|---|---|---|---|---|
| BACnet | [bacnet-java-common](https://github.com/monindo/bacnet-java-common) | [bacnet-java-client](https://github.com/monindo/bacnet-java-client) | [bacnet-java-server](https://github.com/monindo/bacnet-java-server) | [bacnet-cli](https://github.com/monindo/bacnet-cli) (`bacnet`) | |
| EtherNet/IP and CIP | [ethip-java-common](https://github.com/monindo/ethip-java-common) | [ethip-java-client](https://github.com/monindo/ethip-java-client) | [ethip-java-server](https://github.com/monindo/ethip-java-server) | [ethip-cli](https://github.com/monindo/ethip-cli) (`ethip`) | |
| Modbus | [modbus-java-common](https://github.com/monindo/modbus-java-common) | [modbus-java-client](https://github.com/monindo/modbus-java-client) | [modbus-java-server](https://github.com/monindo/modbus-java-server) | [modbus-cli](https://github.com/monindo/modbus-cli) (`modbus`) | [modbus-java-serial](https://github.com/monindo/modbus-java-serial) (serial ports) |
| S7comm | [s7comm-java-common](https://github.com/monindo/s7comm-java-common) | [s7comm-java-client](https://github.com/monindo/s7comm-java-client) | [s7comm-java-server](https://github.com/monindo/s7comm-java-server) | [s7comm-cli](https://github.com/monindo/s7comm-cli) (`s7`) | |

## Licence

The code is under AGPL-3.0-only. The agent skills are under MIT-0. See [LICENSE](LICENSE) and [NOTICE](NOTICE).

SIMATIC, S7, STEP 7, LOGO! and TIA Portal are trademarks of Siemens AG. This project is not affiliated with or endorsed
by Siemens AG and claims no conformance.
