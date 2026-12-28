# Report a protocol anomaly

How-to guide. Send the project what it needs to repair a problem with a CPU, without your values.

For a CPU on a test bench, `s7 probe` gives a more complete report. It holds your values, and goes by e-mail only: see
[Check a real CPU](check-a-device.md).

1. Run the command that fails again with `--anomaly-reports`. Keep the line that starts with `S7comm anomaly report`.
2. Run `s7 version`, and `s7 info HOST` for the order number and the firmware.
3. Read the texts. Remove the serial number, the names of your plant and the addresses of your hosts.
4. Open an issue in the project `s7comm-java-client`, and paste the texts.

The report line has no value and no password. Numbers of data blocks and addresses stay in it.

A line that says `possible security issue` must not go to a public issue. Send it by e-mail, as the security policy tells.
