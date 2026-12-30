# What's new

## 0.10.0

- **Different chronicles.** Besides High Five the studio works with an Interlude server
  and recognises the other 40 L2J Mobius builds. What was tested and what was not:
  [docs/en/07-limitations.md](docs/en/07-limitations.md).
- **Client study.** A new section. The studio works out changed and non-standard `.dat`
  files by itself: it finds the structure, checks it by rebuilding the file and opens it
  for editing at once. It shows which items, NPCs and skills an add-on added or changed.
  New files are noticed while the studio is open.
- **Mobius updates.** A new section. Fresh fixes of the L2J Mobius team are brought to your
  server and your edits stay. You see a plan before anything is written; there is a copy and
  a one-button undo. Your own Java code is merged with the new one.
- **Clean build.** The studio downloads and builds a server of any chronicle in a new folder.
- **Raid boss drop** in the simulator follows the rules of Interlude, C1, C4 and C5.
- **`.dat` files** are written more exactly: 46 of the 52 High Five files are rebuilt byte
  for byte (42 before).
- **Fixed:** when the studio did not understand the client files, the server sections did not
  open either.
- **Fixed:** an update no longer stops when another program, a virus scanner for example,
  holds a file for a moment.

## 0.9.2

- **AI assistant:** a prepared change now comes with a clear text of the studio, and
  web addresses made up by the model are removed from answers.
- **License files:** `NOTICE.txt`, `AUTHORS.txt`, `CONTRIBUTING.md` and the license of
  the l2io library. Every source file names its author and license.

## 0.9.1

- **AI assistant: step-by-step connection.** The studio shows what to download,
  which model suits your PC and which command to run. The “Models” button opens
  the same page.
- **Fixed:** the Alt+B preview did not fit the window, so the right half of the
  page was cut off. Previews now have dark scrollbars.

## 0.9.0

- **Tabs.** Every link opens in its own tab. The one you came from stays as it
  was: scrolling, search and unsaved edits included.
- **Back and forward** (Alt+← and Alt+→, side buttons of the mouse). The arrow
  shows where it leads. The tabs open again after a restart of the studio.
- **Two tabs side by side.** Alt+click on a link, or Ctrl+\.
- **New links.** An NPC leads to its quests, the map, spawns and shops. A quest
  leads to its NPCs, mobs and items. An item leads to shops, recipes, sets and
  quests.
- **Ctrl+K search** finds NPCs, items, skills, quests, configs, HTML and
  textures.
- **Hints.** A short card when you point at a link, an explanation on every
  button and field, help for each section (F1).
- **Fixed:** Ctrl+S and Ctrl+K did not work with a Russian keyboard layout; the
  studio filled the MariaDB log with “Aborted connection” lines.

## 0.8.0

- **AI assistant.** A new section: questions about the server in plain words. It
  runs on your PC through Ollama, without internet. It only suggests changes;
  the “Apply” button writes them.
- **New L2J Mobius format** (builds since 12 December 2026): spawns, raid bosses,
  doors and skills. Older builds are supported as before.
- **Fixed:** the studio did not notice a client started as administrator and
  allowed writing to its files.
- **Raid bosses** in new builds are edited in files, and every change can be
  undone.

## 0.7.0

- **English and Brazilian Portuguese.** The interface, messages, checks,
  installer and documentation are in three languages. Choose the language at
  the bottom of the window.

## 0.6.0

- **Alt+B builder.** The Community Board menu and start page are built from
  blocks: entries with icons, quick buttons, rate tiles, cards. With a preview
  and a warning when the page does not fit.
- **Zones.** A table of all server zones: height, parameters, vertices, bulk
  changes with a preview, new zones, turning files off.
- **Quests.** Editing numbers in quest scripts: minimum level, item amounts,
  chances, rewards.
- **Farm calculator** in “Lab → Where to farm”: how many mobs to kill and how
  long it takes to collect the number of items you need.

## 0.5.0

- **Change packs** (`.l2pack`): your changes in one file that can be applied on
  another server, with a preview and undo.
- **Spawns:** all spawns of the server in one table, bulk changes of respawn
  and count.
- **Raid bosses:** location, count and respawn of raid bosses, timer reset.

## 0.4.1

- Fixed the automatic search for the server, client and MariaDB in an installed
  studio.

## 0.4.0

- **Projects:** several servers and clients, each with its own settings,
  journal and backups.
- **Installer and uninstaller** with shortcuts and an entry in Windows “Apps”.
- A warning when the server or the client is inside the studio folder.

## 0.3.0

- **Recipes**, **Classes**, **World map** with spawn editing by mouse.

## 0.2.0

- An archive with Java inside, automatic folder search, ports taken from the
  server configs, build recognition.

## 0.1.0

- Textures, DAT, items, NPCs, skills, armor sets, HTML, shops, integrity check,
  lab, server settings, server and database control, journal with undo.
