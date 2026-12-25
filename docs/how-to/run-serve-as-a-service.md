# Run serve as a service

How-to guide. Publish values at the addresses or the names of a simulated CPU, for a client such as an HMI. The
[configuration reference](../reference/serve-configuration.md) gives all keys of the file.

## Check the file

```bash
s7 serve serve.json --check
```

The command reads the file and asks each source one time. It opens no port. A source that fails gives the exit code 6.

## Start it

```bash
s7 serve serve.json
```

Press Ctrl+C to stop it. The port 102 is the one of a real CPU. On many systems, only an administrator can open it. Use another port
if your client permits it.

## Publish names

Clients of an S7-1200 or S7-1500 often use names of variables.

1. In each value, replace `address` with `variable` and `type`: `"variable": "Tank.level", "type": "REAL"`.
2. Add `stateDir`, to keep one certificate for all starts.
3. Start `serve`. It prints the SHA-256 of its certificate.
4. Give this SHA-256 to the clients by a way that you trust.

To read a value with `s7`:

```bash
s7 plus read 127.0.0.1 --port 1102 --certificate SHA256 Tank.level
```

To ask clients for a password, set `S7_PASSWORD` before you start `serve`. To serve addresses and names, run two commands with two files
and two ports.

## Accept writes

1. Add `"writable": true` to the value.
2. Add the address of each client to `writes.allowFrom`.

The option `--read-only` refuses every write in spite of the file.

## Use the written values

`serve` prints each accepted write as a JSON line on the standard output. Messages go to the standard error. Read the lines with your
script:

```bash
s7 serve serve.json | while read -r line; do
  echo "$line" | jq -r 'select(.name == "setpoint") | .value' >> setpoints.txt
done
```

A write comes from the network. Check the value and its range before you use it. A client gets its answer before your script reads
the line.

If your script reads too slowly, the server refuses the next writes or leaves out lines. Use `stdin` as a source when the script must
also give values.

## Change the file while it runs

```bash
s7 serve serve.json --watch-config
```

The signal SIGHUP also loads the file again. The server starts again, so clients must connect again. When the new file is wrong,
the old configuration stays.

## Read the metrics

```bash
s7 serve serve.json --metrics 127.0.0.1:9464
```

`http://127.0.0.1:9464/metrics` gives Prometheus metrics. They have the names of your values, no authentication and no encryption.

An address that is not loopback needs a list of clients:

```bash
s7 serve serve.json --metrics 192.0.2.20:9464 --metrics-allow-from 192.0.2.30
```

## Run it in a container

The image has the `s7` command and a Java runtime. It runs `serve /etc/s7/serve.json` as the user 10001.

### Make the image

You need Docker, JDK 21 and Maven.

1. Build the command with `mvn -B verify`.
2. Run `container/build.sh`. It makes the image `s7-serve` for the platform of this computer.
3. Test it with `container/smoke.sh s7-serve`.

### Write the configuration

Save this text as `serve.json` in an empty directory, for example `/srv/s7`:

```json
{
  "schema": "s7comm-serve/1",
  "network": { "bind": "0.0.0.0" },
  "stateDir": "/var/lib/s7",
  "values": [
    { "name": "setpoint", "address": "DB1.DBD0:REAL", "writable": true, "source": { "fixed": 21.5 } }
  ]
}
```

In a container, `network.bind` is `0.0.0.0`. The published port selects the network that reaches the server. The user 10001 must be
able to read the file:

```bash
chmod 755 /srv/s7
chmod 644 /srv/s7/serve.json
```

### Start the container

Replace `192.0.2.20` with the address of this computer on a trusted network:

```bash
docker run -d --name s7-serve \
  --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges \
  -v /srv/s7:/etc/s7:ro \
  -v s7-state:/var/lib/s7 \
  -p 192.0.2.20:102:102/tcp \
  s7-serve
```

- Always give an address in `-p`. Without it, Docker publishes the port on every network of the computer.
- Keep the volume `s7-state`. It has the written values and the file `serve.jsonl`.

Read the messages with `docker logs s7-serve`.

### Accept writes in a container

**Warning:** Docker can replace the address of each client with the address of its own gateway, for example `172.17.0.1`. If you
allow that address, every client that reaches the port can write. The same is true for `--metrics-allow-from`.

1. Send a write from the client before you allow an address. The server refuses it.
2. Read the address in `docker logs s7-serve`.
3. If it is the address of the client, add it to `writes.allowFrom`.
4. If it is the address of the gateway, do not add it. Run `serve` without a container.

### Load the file again, and stop

```bash
docker kill -s HUP s7-serve
docker stop s7-serve
```

After the second command, the exit code is 143.
