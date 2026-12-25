# Run a checkout plan

How-to guide. Check the values of a new installation, with test writes that go back, and a report.

**Danger:** a test write moves real equipment. Make sure that nobody is near it, and that the process permits the write.

## Write the plan

Save this text as `plan.json`. The [reference](../reference/checkout-plan.md) gives all keys.

```json
{
  "schema": "s7comm-checkout/1",
  "title": "Press 1",
  "steps": [
    { "name": "idle", "cpu": "press", "read": "DB1.DBX0.0", "equals": false },
    { "name": "start command", "cpu": "press", "write": "DB1.DBX0.1", "value": true,
      "read": "DB1.DBX0.0", "equals": true, "within": "5s" },
    { "name": "level", "cpu": "tank", "byName": true, "read": "Tank.level", "min": 10, "max": 20 }
  ]
}
```

`press` and `tank` are names of the [site profile](use-a-site-profile.md).

## Run it

1. Look at the writes: `s7 checkout plan.json --site plant --dry-run`.
2. Run the plan, and answer the question:

```bash
s7 checkout plan.json --site plant --report report.md --junit report.xml
```

The exit code is 6 when a step does not pass.

## Look at the way back

A step writes the value before back, unless it says `"restore": false`. If this fails, the report says `NOT BACK` with the value.
Then write the value yourself.

If the command stops in the middle, for example after Ctrl+C, run `s7 undo --site plant`. It takes back each value that the plan left
changed.
