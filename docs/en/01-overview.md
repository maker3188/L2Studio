# L2 Studio: overview

**L2 Studio** is a free desktop tool for the administrator of a Lineage II
server based on L2J Mobius: High Five, Interlude and other chronicles. It opens the
server, the client and the database in one window, shows how the data is linked, edits it, applies the
changes to a running server and checks the server before launch.

## What problem it solves

A Lineage II server is thousands of XML files, dozens of encrypted client `.dat`
files, hundreds of texture packages and a database. Usually they are edited by
hand and with several different tools, and the errors are found by players: an
item without an icon, an NPC with an empty shop, a quest that cannot be started,
a set that never completes.

| Before | Now |
|---|---|
| Five tools and Notepad | One window: client + server + database |
| Editing blind | A card for each object: server, client, icon, who uses it |
| A restart after every change | “Apply in game” (like `//reload`) for most data |
| Players find the errors | Integrity checks and the “Readiness” traffic light |
| “How much will drop?” by guesswork | Simulators using the server formulas |
| Fear of breaking a file | Every change has a backup and one-click undo |

The studio understands **links**: item → its client row → icon; NPC → its dialogs
→ shops → drop; skill → who learns and uses it. That is why it finds errors that
a separate editor does not show.

## Sections

| Section | In short |
|---|---|
| Textures | view and search all client packages, replace with PNG |
| Data (DAT) | client files: table editor with safe writing |
| Client study | works out changed and non-standard files, shows what an add-on brought |
| Items | server + client + icon, editing, “create based on” |
| Armor sets | check against the server logic, editing, creation |
| Recipes | check, editing, creation, writing the client recipe book |
| Classes | skill tree with checks and editing, starting items, spawn points |
| World map | terrain, spawns, territories, zones, raids, teleports; moving points by mouse |
| Spawns | all spawns in a table: count, respawn, bulk operations |
| Raid bosses | locations and respawn of raid bosses from the database |
| Zones | height, parameters and vertices of zones, bulk operations, new zones |
| Quests | levels, amounts, chances and rewards of quests |
| Skills | values per level, editing with a chart, “create based on” |
| NPC | stats, drop, skills, dialogs, spawn, editing, “copy” |
| HTML | dialog editor with a preview on client textures and checks |
| Alt+B | Community Board builder: menu, buttons, cards, rates |
| Shops | multisells and shops: search, editing |
| Check | integrity report for items, NPCs, skills, HTML |
| Lab | simulators and dossiers: readiness, drop, farming, leveling, enchant, craft, bosses, sieges, sandbox |
| Server settings | all `.ini` files with descriptions and differences from the default |
| Server | start and stop the database, login and game servers, logs |
| Database | tables, characters, GM, SQL console, backups |
| Mobius updates | new fixes of the Mobius team with your edits kept, a clean build |
| Change packs | your changes in one file, for another server |
| Journal | all changes, with undo |

## Documents

| File | What is inside |
|---|---|
| [02-install.md](02-install.md) | Installation, first start, update, uninstall, troubleshooting |
| [03-quickstart.md](03-quickstart.md) | Common tasks step by step |
| [04-features.md](04-features.md) | Every section in detail |
| [05-data-safety.md](05-data-safety.md) | Backups, undo, what is written where, passwords |
| [06-requirements.md](06-requirements.md) | PC requirements, ports, design, security |
| [07-limitations.md](07-limitations.md) | Limitations and what is untested |
| [08-third-party.md](08-third-party.md) | Third-party components and licenses |
| [CHANGELOG.md](../../CHANGELOG.md) | What's new |
