# Read by name

How-to guide. Read and write an S7-1200 or S7-1500 by the names of the project. Optimized data blocks work too.

## Try it with a simulated CPU

```bash
s7 plus sim --port 1102 --allow-writes
```

It prints the SHA-256 of its certificate. In another terminal, with this value in `SHA`:

```bash
s7 plus symbols 127.0.0.1 --port 1102 --certificate "$SHA"
s7 plus read 127.0.0.1 --port 1102 --certificate "$SHA" Tank.level
s7 plus write 127.0.0.1 --port 1102 --certificate "$SHA" Tank.count 5
```

## Trust the certificate of a CPU

1. Run `s7 plus certificate 192.0.2.10`. The command shows the SHA-256 of the certificate, and trusts nothing.
2. Compare it with the certificate in the project.
3. Give it with `--certificate`, or put it in the site profile as `certificate`.

If the project has a certificate authority, export it as a PEM file. Give the file with `--ca`.

## Give the password

```bash
read -rs S7_PASSWORD && export S7_PASSWORD
s7 plus info 192.0.2.10 --certificate "$SHA"
```

The password has no option, because other users of the computer can see the command line. For a CPU with user names, add `--user`.
An S7-1500 from firmware V3.1 and an S7-1200 from V4.7 need Java 25 for a password. Without a password, Java 21 is enough.

## Names with a dot or a space

Put quotes around the part, and protect them from the shell:

```bash
s7 plus read 192.0.2.10 --certificate "$SHA" '"Tank 1".level'
```

## Look for a name

```bash
s7 plus browse 192.0.2.10 --certificate "$SHA"
s7 plus browse 192.0.2.10 --certificate "$SHA" Tank
```

The first command lists the data blocks and the tags. The second one lists what is in `Tank`.

## Write a member of a structure, an array or a tag

The CPU can check that a variable is still the same one after a change of the program. This works only for a member that stands directly in
a data block, such as `Tank.count`. The command refuses the others.

1. Make sure that nobody loads a program now.
2. Add `--unchecked-program`.

```bash
s7 plus write 192.0.2.10 --certificate "$SHA" 'Line.motor[2].speed' 900 --unchecked-program
```

**Danger:** if somebody loads another program at this moment, the value can go to another variable.

## Read a CPU with older firmware

An S7-1200 before firmware V4.3 and an S7-1500 before V2.9 have no TLS. The command refuses them by default.

**Danger:** without TLS, everybody on the network can read the values. An attacker can take the place of the CPU. Do this only on a
separate network.

1. Run `s7 plus info 192.0.2.12 --weakest-security session-key`.
2. If the command does not know the public key of the CPU, give the key with `--public-key`.
3. For firmware before the session key, use `--weakest-security none`.

The command always tries TLS first.

## Save, compare and take back

```bash
s7 plus snapshot 192.0.2.10 --certificate "$SHA" --all --file before.json
s7 plus diff 192.0.2.10 --certificate "$SHA" before.json
s7 undo
```

`s7 undo` takes the last write back, by address or by name.

## Use the names in the page and with an agent

1. Put the certificate of the CPU in a [site profile](use-a-site-profile.md).
2. Name the variables that you use often in `variables`.
3. Run `s7 ui --site plant`, or `s7 mcp --site plant`.
