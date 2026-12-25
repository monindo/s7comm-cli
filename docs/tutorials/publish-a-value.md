# Publish a value

Tutorial. You make a small CPU whose value comes from a file, then you read it. All traffic stays on your computer. You need the `s7`
command and two terminals.

## 1. Write the value

```bash
echo 21.5 > temperature.txt
```

## 2. Write the configuration

Save this text as `serve.json` in the same directory:

```json
{
  "schema": "s7comm-serve/1",
  "network": { "bind": "127.0.0.1", "port": 1102 },
  "values": [
    { "name": "temperature", "address": "DB1.DBD0:REAL",
      "source": { "file": "temperature.txt", "every": "2s" } }
  ]
}
```

## 3. Check it

```bash
s7 serve serve.json --check
```

The table shows one value and no failed source.

## 4. Start the CPU

```bash
s7 serve serve.json
```

The command says that it serves one value on `127.0.0.1:1102`, and that every write is refused.

## 5. Read the value

In the second terminal, run:

```bash
s7 read 127.0.0.1 --port 1102 DB1.DBD0:REAL
```

The value is 21.5. Change the number in `temperature.txt`, wait two seconds, and read again.

Press Ctrl+C in the first terminal to stop. Next: [run serve as a service](../how-to/run-serve-as-a-service.md).
