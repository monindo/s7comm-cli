# Use the page

How-to guide. Work with your CPUs in a browser.

1. Run `s7 ui --open`.
2. If no browser opens, open the address that the command prints, on the same computer.
3. Choose a site, or press Work without a site. The page connects to nothing before.
4. Press a CPU in the list. The page reads it, and shows its product, its state and its values.

The page reaches only the CPUs that you name. It does not look for others.

To start with one CPU, run `s7 ui --open 192.0.2.10`. To start from the menu of your computer, see
[Open the page from the menu](open-the-page-from-the-menu.md).

## Find your way

| Where | What you do there |
|---|---|
| Site | See all CPUs and their state, and make a report of the site |
| CPU | Work on the open CPU, in the tabs Overview, Values, Program and Checks |
| Watch | Follow the values of all CPUs in one place, with trends. Save them as CSV |
| Checks | Check this computer and the way to each CPU, and run a checkout plan |
| Compare | Take snapshots, and compare them with a CPU or with each other |
| Simulate | Start simulated CPUs, and the configurations of `serve` that you named |
| Changes | See what the command changed in every CPU, and take a change back |
| Settings | Change the settings of the session and the site profiles, connect an AI agent, and look up the commands |

- The bar shows the site and the CPU that are open. Press the site to change it. Press the CPU to go back to it.
- Press Search, or Ctrl+K, to find a site, a CPU, a value, a task or a term.
- The buttons Back and Forward of the browser move between the views.

## Get help in the page

- Press the question mark in the bar, or the key `?`. A panel explains the view, and follows you to the next one.
- Press the small (i) next to a term to read a short note about it.
- After a failure, read What to do under the message.

## Try the page without a CPU

1. Run `s7 ui --open`.
2. Press Start a simulated CPU.

The page starts a simulated CPU on this computer, and opens it. Only this computer reaches it. It ends with the command.

It refuses every write. To try a change, tick Let it accept writes before you start it.

## Connect to a CPU

1. Press Add a CPU, and enter its address.
2. If you do not know the slot, press Find the slot, then Use.
3. Press Add.

The tab Overview shows the two ways to the CPU: by address, over S7comm, and by name, over S7comm-plus. An S7-1200 or S7-1500
can refuse the way by address. Then read it by name.

## Keep your CPUs in a site

1. Add your CPUs, then press Save as a site… in the view Site.
2. Give the site a name, and each CPU too.
3. Read the question. It names the file and what goes in it. Press Save.

- For one more CPU, open it, press More, then Add to the site….
- To open the same site at each start, open Settings, This session, and press Open … at each start.
- Your answer about a certificate does not go in the file. See [Site profiles](../reference/site-profiles.md) to write it there.

## Change the site

1. Press the name of the site in the bar.
2. Press another site.

The live values stop, and a question that waits is dropped. If a task works on a CPU, the page names it. Press Stop them and change, or
Cancel. A lock of the start stays for each site.

The next start opens a site where you left it. The page also keeps the theme, the help panel and the interval of Live. To forget the
last sites, open Settings, This session.

## Read a CPU by name

A CPU with a certificate in the site profile needs no other step. For another one:

1. In the tab Overview, press Compare the certificate, then Read the certificate.
2. Compare the SHA-256 with the one in the project.
3. If they are the same, press Trust it until the program ends.

The page never stores this answer. If the CPU shows another certificate later, the page stops.

There is no field for a password. Set `S7_PASSWORD` in the environment before you start the command.

## Read values

1. Open the tab Values.
2. Enter an address with its type, for example `DB1.DBD4:REAL`, or a name. Press Add.
3. To pick names of an S7-1200 or S7-1500 from a tree, press Browse the names.
4. Switch Live on to follow the values. Press a value to see its trend.

- The page reads a value before it adds it. A wrong address stays out of the list, and the page tells why.
- Read again, at the top of the CPU, reads the CPU and the whole list one time.
- The view Watch shows the lists of all CPUs.

## Write a value

1. Press a value, then Write….
2. Enter the new value, and press Review the change….
3. Read the question, and press Send.

The page sends nothing when the value in the CPU changed after the question. Each write goes to the audit trail. The view
Changes takes it back.

A button whose text ends with … changes something, and the page always asks first. A stop, a start, a restart, a new time and
the check of the writes also need the name of the CPU. Type it as the question shows it.

`s7 ui --read-only` refuses every change. The page then has no button that changes a CPU. Nobody can switch it off in the page.

## Compare a CPU with a snapshot

1. Open the view Compare, and choose the CPU.
2. Choose what the snapshot reads, and press Take a snapshot.
3. Later, press Compare with the CPU now.

To compare two snapshots, press Make it the first on one of them. Then press Compare with the first on the other.

## Check a CPU

The tab Checks runs `probe`, and `probe-write` on a test bench. See [Check a device](check-a-device.md).

## Use files

- Open a snapshot or a checkout plan with Upload…. The page never asks for a path.
- Press a Save button under a result to save it.
- The files end with the command. Save what you need before.
- The reports of `probe-write` and the audit files of `serve` also stay in `reports`, in the state directory.

## Serve a configuration

1. Run `s7 ui --serve-config line.json`. Repeat the option for more files.
2. In the view Simulate, open the tab Serve a configuration, and press Check.
3. Press Start.

The page runs no other configuration.

## See what runs

Press Activity. The list shows what the page asked the command to do. You can stop a task there.

- A change that is on its way cannot be stopped.
- A checkout or `probe-write` that you stop puts its values back first.
- If a value is not back, a message stays on every view until you press I read it. It names each value to write back yourself.

Each result has the folded line Command line. It gives the same request for a terminal.

Some tasks run at the same time. The others wait: see [Limits](../reference/limits.md).

## Stop the program

Press Quit in the bar, or Ctrl+C in the terminal. The page names the tasks that run. A task that changes values puts them back first.

## Use the keyboard

| Key | What it does |
|---|---|
| `/` | Goes to the field that adds a value or filters a list |
| Ctrl+K, or Cmd+K on macOS | Opens the search |
| `?` | Opens and closes the help |
| Esc | Closes a pane or a dialog |
| Arrows and Enter | Move in a list, and open a row |

## Keep the page private

The page listens on 127.0.0.1 only. Its address holds the key of the session: do not share it. The page loads nothing from the Internet.
