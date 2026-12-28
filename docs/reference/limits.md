# Limits

Reference. `s7 describe` gives the same list in JSON.

| Item | Value | Range |
|---|---|---|
| --timeout | 3s, or 5s with plus | 50ms to 1m |
| size of a site profile, a checkout plan or a serve configuration | 1 MiB | Fixed |
| size of a snapshot file | 64 MiB | Fixed |
| size of the audit trail before a new file | 10 MiB, and 5 old files | Fixed |
| CPUs of one survey | 256 | Fixed |
| steps of one checkout plan | 500 | Fixed |
| addresses of one probe, and its names | 50 each | Fixed |
| addresses and names of one probe-write | 20 | Fixed |
| within, in a checkout step | 0s | 0s to 1m |
| values of one serve configuration | 1000 | Fixed |
| every, in a serve source | 10s | 1s or more |
| timeout, in a serve source | 5s | 1ms to 50s |
| output of a serve source | 64 KiB | Fixed |
| entries of allowFrom, and of --metrics-allow-from | 32 | Fixed |
| mcp: result before it goes to a file | 256 KiB | Fixed |
| ui: operations that run at one time | 8, and 3 for one CPU | Fixed |
| ui: changes that are sent at one time | 1 | Fixed |
| ui: operations that wait, and that ended | 64 each | Fixed |
| ui: simulated CPUs and servers that run at one time | 4 | Fixed |
| ui: time to answer a question, and to send a plan | 5 minutes | Fixed |
| ui: size of one file from the browser | 64 MiB | Fixed |
| ui: files of one run, for a download | 512, and 512 MiB | Fixed |
| ui: events for a page that loads again | 10000, and 16 MiB | Fixed |
