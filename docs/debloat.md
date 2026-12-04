# Remove the bloat

The agent asks what to keep and does the removal. Use these commands to see the plan or to work without an agent.

## Look first

```bash
scripts/inventory.sh <serial>       # keep, stock home, bloat, unknown
scripts/debloat.sh <list> --dry-run # the exact packages
```

## Apply

```bash
TV=<serial> scripts/debloat.sh <list> --rollback rollback.txt
```

Every removal is written to `rollback.txt` as it happens.

## The list

`scripts/packages-to-remove.txt` covers the common brands: Xiaomi, TCL, Sony, Hisense, Philips, Sharp, Skyworth, XGIMI, Panasonic, Haier, NVIDIA and the shared Google extras.

Read it before you run it. Comment out the apps you use. `debloat.sh` refuses two groups even when the list names them:

- Core system packages. Removing them breaks the TV.
- The apps that always stay: Netflix, Prime Video, YouTube, YouTube Music, the Play Store and Foyer.

## Undo

```bash
scripts/restore.sh rollback.txt
```

`pm uninstall --user 0` leaves the system image alone. A factory reset also brings everything back.
