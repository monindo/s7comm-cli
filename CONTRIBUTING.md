# Build s7comm-cli and report issues

## Build from source

You need JDK 21 or later and Maven 3.9 or later.

1. Clone `s7comm-java-common`, `s7comm-java-client`, `s7comm-java-server` and `s7comm-cli` into the same parent directory.
2. Run `mvn -B install` in the three libraries, in this order.
3. Run `mvn -B verify` in `s7comm-cli`.

The file `target/s7comm-cli-*-all.jar` holds the command with its libraries. Run it with `java -jar`.

## Report a bug or ask for a feature

Open an issue in the GitHub repository. For a bug, give the version, the command line, the output and the kind of
CPU. Remove site data, such as addresses and process values. For a vulnerability, read [SECURITY.md](SECURITY.md)
instead.

## Code contributions

The project does not accept code contributions. Describe the problem or the feature in an issue instead.
