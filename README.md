# L2 Studio

English · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru.md)

![L2 Studio](docs/images/cover.png)

**[Download](../../releases/latest)** · [Documentation](docs/en/01-overview.md) · [What was tested](docs/en/07-limitations.md) · [Report an error](../../issues)

Your Lineage II server and client in one window. L2 Studio shows how the data is
linked, edits it, finds errors and calculates drop and leveling before your
players do. Made for **L2J Mobius** builds: High Five, Interlude and other
chronicles.

Windows 10/11. The interface is in English, Brazilian Portuguese and Russian.
Free and open source (GPL-3.0-or-later).

## What it does

- **Everything is linked.** Item → who drops it → which shop sells it → which
  icon it has. Every link opens in its own tab.
- **Editing.** Items, NPCs, drop, skills, armor sets, recipes, shops, spawns,
  zones, quests, NPC dialogs, the Alt+B window, client textures and `.dat`
  tables, server settings.
- **Client study.** The studio works out changed and non-standard `.dat` files by
  itself: it recognises the chronicle, finds new fields, shows what an add-on
  brought and lets you edit it at once.
- **Mobius updates.** New fixes of the L2J Mobius team are installed on your
  server while your own edits stay. One button undoes it. The studio can also
  download and build a clean server of any chronicle.
- **Error checks.** Dead dialogs, items without icons, sets that cannot be
  completed, empty shops, quests that cannot be started.
- **Simulators.** Drop, farming, leveling, enchanting and crafting by the server
  formulas with your rates.
- **Server control.** Start and stop the database, login and game servers, read
  logs, apply edits without a restart.
- **AI assistant (optional).** Answers questions about your server and suggests
  edits. It runs on your PC through Ollama; nothing is sent to the internet.
- **Safe.** A backup before every file write, and undo in the Journal.

## Screens

| | |
|---|---|
| ![](docs/images/03-split.jpg)<br>An NPC and its quest side by side | ![](docs/images/01-map.jpg)<br>World map: spawns, zones, raid bosses |
| ![](docs/images/06-where.jpg)<br>Where to farm an item, by your rates | ![](docs/images/17-learn.jpg)<br>Client study: changed `.dat` files |
| ![](docs/images/18-updates.jpg)<br>Mobius updates with your edits kept | ![](docs/images/04-item.jpg)<br>Item card: drop, shops, sets, icon |

## Installation

1. Unpack `L2Studio-<version>.zip` into any folder.
2. Run `Install.bat`. Java is inside; administrator rights are not needed.
3. In Settings press “Find automatically”, check the server and client folders,
   press “Save”.

Without installing: run `L2Studio.bat` from the unpacked folder. The server, the
game client and MariaDB are not included. Details:
[docs/en/02-install.md](docs/en/02-install.md).

Work with High Five has been tested in the game. Make a copy before the first edit
of a live server. What was tested on other chronicles and what the studio cannot
do: [docs/en/07-limitations.md](docs/en/07-limitations.md).

## Documentation

Everything on one page: `docs/L2Studio-docs-en.html`.

| File | What |
|---|---|
| [docs/en/01-overview.md](docs/en/01-overview.md) | Overview and list of sections |
| [docs/en/02-install.md](docs/en/02-install.md) | Install, update, uninstall, troubleshooting |
| [docs/en/03-quickstart.md](docs/en/03-quickstart.md) | Common tasks step by step |
| [docs/en/04-features.md](docs/en/04-features.md) | Every section in detail |
| [docs/en/05-data-safety.md](docs/en/05-data-safety.md) | Backups, undo, passwords |
| [docs/en/06-requirements.md](docs/en/06-requirements.md) | Requirements, ports, how it is built |
| [docs/en/07-limitations.md](docs/en/07-limitations.md) | What was tested, and limitations |
| [docs/en/08-third-party.md](docs/en/08-third-party.md) | Third-party components |
| [CHANGELOG.md](CHANGELOG.md) | What's new |
| [BUILDING.md](BUILDING.md) | Building from source |
| [CONTRIBUTING.md](CONTRIBUTING.md) | Reporting errors and sending changes |

## Need something custom?

The studio is free. Paid work for your own server is welcome too: a client with
unusual files, moving your server to a new Mobius version with your edits kept, a
server build, a feature that only your project needs. Name the chronicle and say
what you want; the price is agreed before the work starts.

Contact: Telegram [@makerklaus](https://t.me/makerklaus), MakerKlausDev@proton.me
or a private message on the forum.

## Author and license

Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>

L2 Studio is free software under the GNU General Public License, version 3 or
later: see [LICENSE](LICENSE). You may use, change and share it; if you share a
changed version, share its source code under the same license. There is no
warranty. The source code is in `L2Studio-<version>-src.zip`. Third-party parts
keep their own authors and licenses: see [NOTICE.txt](NOTICE.txt).

Lineage II is a trademark of its owner. L2 Studio is an independent tool, is not
connected with the owner and contains no game files.
