# Use the page

How-to guide. Read and write values in a browser.

1. Run `s7 ui --site plant`. Without a site profile, you add the CPUs in the page.
2. Open the address that the command prints, on the same computer.
3. Select a CPU. The page shows its identity and its named addresses.
4. Add another address with its type, for example `DB1.DBD4:REAL`.

A CPU with a certificate in the site profile also has variables by name:

1. Press Variables.
2. Enter a part of the name.
3. Select a variable to add it.

To write a value:

1. Select the address or the variable.
2. Enter the value, and press Write.
3. Read the question, and press Send.

The page sends nothing when the value in the CPU changed after the question. Each write goes to the audit trail, and `s7 undo` takes it
back. `s7 ui --read-only` refuses every write.

The page listens on 127.0.0.1 only. Its address holds the key of the session: do not share it.
