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
| within, in a checkout step | 0s | 0s to 1m |
| values of one serve configuration | 1000 | Fixed |
| every, in a serve source | 10s | 1s or more |
| timeout, in a serve source | 5s | 1ms to 50s |
| output of a serve source | 64 KiB | Fixed |
| entries of allowFrom, and of --metrics-allow-from | 32 | Fixed |
| mcp: result before it goes to a file | 256 KiB | Fixed |
