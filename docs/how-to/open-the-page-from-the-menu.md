# Open the page from the menu

How-to guide. Start `s7 ui` with one press, without a terminal.

Each system runs the same command:

```bash
s7 ui --open --idle 15m
```

`--idle 15m` stops the program when no page is open for 15 minutes. It never stops while a task or a simulated CPU runs. You can also
press Quit in the page.

Use the full path of the command. `command -v s7` shows it, and `where s7` on Windows. The menu does not read the settings of your
terminal: if the command needs `JAVA_HOME` or `S7_CONFIG_DIR`, set them in the file below.

## Linux

1. Make the file `~/.local/share/applications/s7-ui.desktop`:

   ```ini
   [Desktop Entry]
   Type=Application
   Name=s7
   Comment=Work with S7 CPUs in a browser
   Exec=/home/you/.local/bin/s7 ui --open --idle 15m
   Terminal=false
   Categories=Development;
   ```

2. Change the path in `Exec`.
3. Look for s7 in the menu of your applications.

## macOS

1. Open Shortcuts, and make a new shortcut.
2. Add the action Run Shell Script.
3. Enter this command with your path. The end lets the shortcut finish at once:

   ```bash
   /Users/you/.local/bin/s7 ui --open --idle 15m >/dev/null 2>&1 &
   ```

4. Add the shortcut to the Dock.

## Windows

1. Press the right button of the mouse on the desktop, then New, then Shortcut.
2. Enter the command with your path: `C:\Tools\s7\s7.cmd ui --open --idle 15m`.
3. Give it the name s7.
4. In the properties of the shortcut, choose Run: Minimized.

## Open one site

Add `--site plant` to the command. Make one entry of the menu for each site that you open often.
