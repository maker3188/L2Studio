# L2 Studio: features

The numbers in the examples are for the standard L2J Mobius CT 2.6 High Five
build and its client. Another build will have different numbers.

How to read this page:
- **Reads**: where the data comes from.
- **Writes**: which files a change affects. Every write has a backup and undo,
  see [05-data-safety.md](05-data-safety.md).
- **In game**: how a change reaches a running server.

---

## 1. Common to all sections

- **One window.** The studio opens in its own window without an address bar (the
  app mode of Chrome or Edge). Sections are on the left, the status bar is at the
  bottom.
- **Tabs.** Every section and every card opens in its own tab. A link does not
  close the place you were at: scrolling, search and unsaved edits stay. “Back”
  returns you to where you came from. Two tabs can stand side by side. The studio
  asks before closing a tab with unsaved edits.
- **Ctrl+K search.** NPCs, items, skills, quests, configs, HTML, textures, DAT files
  and sections in one field, by name or id.
- **Links everywhere.** From an item to the NPC that drops it; from an NPC to its
  dialog, shop or skill; from a skill to the item that grants it. An icon opens in
  “Textures”, a client row in “Data (DAT)”.
- **Journal and undo.** Every change is listed in “Journal” and is undone with one
  button. After saving, a notification with an “Undo” button appears.
- **“Apply in game”.** Reloads data inside the running game server, like the GM
  command `//reload`. No game client or GM rights are needed. Supported:
  - HTML (one file or all);
  - configs;
  - items, NPCs, skills;
  - multisells and shops;
  - teleports;
  - skill trees, class list;
  - armor sets.
- **Hints.** Point at a link to see a short card, at a button or a field to see an
  explanation. The help (F1) tells what can be done in the section; hints are
  switched off there too. On empty screens and after saving, the studio says what to do next,
  for example that a change still needs “Apply in game”, or that a new skill has no
  row in the client.
- **Three languages:** English, Brazilian Portuguese, Russian. The list is at the
  bottom of the window, in the status bar. Everything is translated: interface,
  messages, check results. After a language change the studio restarts itself.
  Names of items, NPCs and skills stay as they are in your files.
- **Dark theme in the style of Lineage II.**

## 2. Textures

**Reads:** texture packages of the client (`*.utx` and others), 548 packages,
45,277 textures.

- A grid of thumbnails that stays fast with thousands of textures. The package list
  is grouped (SysTextures / Textures) and shows the number of textures in each.
- Search in one package or in all of them.
- Filters by format, size and group.
- **Texture inspector:**
  - zoom 1–8×, checkered, dark or light background;
  - RGBA / RGB / alpha only;
  - choice of mip level;
  - “as in the game, 1:1” mode;
  - download as PNG, copy the name.
- **Replacing a texture with your PNG:**
  - drag a file or choose it;
  - “before / after” is shown before writing;
  - DXT1, DXT3, DXT5 and RGBA8 are supported, which is 98% of client textures;
  - if the proportions of the picture do not match the texture, the studio refuses.
- **Writes:** the texture package in the client. Not possible while `l2.exe` is
  running.

## 3. Client data (DAT)

**Reads:** 52 encrypted `system\*.dat` files of the High Five client (itemname,
weapongrp, armorgrp, etcitemgrp, skillname, skillgrp, npcname, npcgrp, systemmsg,
zonename and others).

- List of files by group.
- **Table editor:** fast even with 65 thousand rows (skillgrp). Sorting, and search
  with queries such as:
  - `field=value`;
  - `field:text`;
  - `field>N`.
- Editing in the cell or in the card of the entry.
- “Copy of the row”: a new entry based on the selected one.
- Icon previews from client textures right in the table.
- **Safe writing:**
  1. Changes are collected in a draft.
  2. The studio builds the file and reads it back at once.
  3. Untouched entries are compared with the original. If anything differs, the
     file is not written.
  4. If the game is running or the file changed on disk, nothing is written.
- Tested on all 52 files: 46 match the original byte for byte. In 5 files the text
  is the same but some strings are encoded differently; the client reads both
  forms.
- A file changed by an add-on, or a client of another chronicle? The studio finds the
  structure itself, see “Client study”.
- **Writes:** the chosen client `.dat`.

## 4. Items

**Reads:** `stats/items` of the server (custom overrides the base), itemname,
weapongrp, armorgrp and etcitemgrp of the client, icons. 19,200 items in total.

- List with icons, filters and search.
- **Item card:**
  - client data: name, description, graphics;
  - server data: type, slot, stats, parameters;
  - **“Where it is found”**: NPC drop and spoil, multisells, shops, recipes,
    item skills. Each line leads to its source.
- **“Edit”:** name, additional name and description in the client, plus parameters
  and stats on the server. Only the needed lines of the XML change; comments and
  indentation stay.
- **“Create based on…”:** a new item in one operation. An XML copy, an itemname row
  and a graphics row are created. If any step fails, everything is rolled back.
- **Writes:** `stats/items/...` (new items go to
  `stats/items/custom/l2studio.xml`), `itemname-e.dat`, `*grp.dat`.
- **In game:** “In game” (= `//reload item`). Client changes are visible after the
  client restarts.

## 5. Armor sets

**Reads:** `stats/armorsets/*.xml`. The logic follows the server code: a set is
found by its chest piece, and the other parts may list equivalent variants.

- List of all sets (the server has 204), search by name, item id or file, filter
  “With problems”.
- **Checks** for traps that the server silently ignores:
  - the set has no chest piece, so it never activates;
  - several chest pieces in one set (only the last one counts);
  - **one chest piece in two sets**: the second set silently replaces the first;
  - **full armor and leggings in one set**: the set can never be completed;
  - an item does not exist, is not armor or is in the wrong slot;
  - a skill does not exist or its level is above the maximum;
  - a shield bonus without shields;
  - the set gives nothing;
  - an unusually large stat bonus.
- **Set editor:**
  - parts by slot with icons;
  - three kinds of bonuses: full set, shield, +6;
  - bonuses to STR/DEX/CON/INT/WIT/MEN.

  There is a safeguard: if the file changed in the meantime, saving is refused.
- **New set** and **deleting a set**.
- **Writes:** the file of the set (new ones go to `stats/armorsets/studio.xml`).
- **In game:** “Apply in game” → Armor sets (= `//reload sets`).

## 6. Recipes

**Reads:** `Recipes.xml` of the server, its schema `xsd/Recipes.xsd`, recipe scrolls
among the items and the client recipe book `Recipe-c.dat`. The logic follows
`RecipeData` and `RecipeManager` of the server.

- List of all recipes (the server has 1,000): search by name, result, id of the
  recipe, scroll or ingredient; filters “Dwarf / Common” and “With problems”.
- **Checks:**
  - a scroll, ingredient, result or masterwork item does not exist;
  - the scroll has no `handler="Recipes"`, so using it does nothing;
  - **one scroll for two recipes**: the server picks at random which one is
    learned;
  - repeated id (only the last one works);
  - no ingredients, zero chance, wrong `type` or `statUse`;
  - the level is higher than Create Item / Create Common Item has;
  - masterwork while `CraftMasterwork = False` in Player.ini;
  - **errors against the server schema** (chance not in 10/25/60/70/95/100, wrong
    tag order): the server logs them but loads the recipe, so the studio shows a
    warning;
  - **the client recipe book differs from the server** or has no such recipe;
  - **scrolls without a recipe** (handler “Recipes”, but no recipe).
- **Editor:** name, type, level (with the skill maximum as a hint), chance (schema
  values as hints), MP/HP, scroll, ingredients, result, masterwork (rarity and the
  final chance including `CraftMasterworkChanceRate`), altStatChange. Below the form
  is a calculation of what one attempt takes and gives.
- **New recipe** (id = the next free one) and **deletion**.
- **Comparison with the client:** server and `Recipe-c.dat` side by side with the
  differences highlighted. “Write to client” updates the row in the book (or adds
  one) with a backup and undo.
- **Writes:** `Recipes.xml`, only the block of one recipe, in schema order;
  `Recipe-c.dat`, by button.
- **In game:** “Apply in game” → Recipes (= `//reload recipe`).

## 7. Classes

**Reads:** `stats/players/classList.xml`, class templates `stats/players/templates`,
skill trees `stats/players/skillTrees`, starting items `initialEquipment.xml`, and
the server settings that change how a character starts. The logic follows
`SkillTreeData` and the server's character creation.

- **Profession tree** (103 classes): the nesting is the one by which the server
  inherits skills, `parentClassId` in the skill tree. The server does not use the
  parent in `classList.xml` for this; where they differ (in Mobius HF: Bladedancer
  and Elemental Master) the studio shows a note, not an error.
- **The full skill tree of a class** as the server builds it: the trees of the whole
  chain from the starting class; the same skill at the same level from a later
  profession replaces the earlier one (shown as a replacement). For each skill:
  level, character level, SP, how to get it (automatic / from an NPC / Forgotten
  Scroll), required items, prerequisite skills, where it comes from.
- **Checks:**
  - the skill or its level does not exist on the server;
  - **a gap in levels** (level 4 without level 3): the server teaches a level only
    after the previous one, so this level cannot be learned;
  - a skill with no way to get it (no autoGet, learnedByNpc or learnedByFS);
  - an item required for learning does not exist;
  - no template, no own tree, no `parentClassId` in the tree of a profession;
  - a starting class **has no spawn points**: creating a character fails;
  - starting items: an item that does not exist (the server skips it), “equip” on an
    item that cannot be worn, two items in one slot.
- **Settings that override the start:** `CustomStartingLocation`, factions,
  `StartingAdena / Level / SP`, forbidden races are shown above the card.
- **Starting items** of a starting class: list, amount, “equip”, order; the class
  block is created if there was none.
- **Spawn points** of a starting class: X / Y / Z, pasting the output of `/loc`.
- Base stats of the template are view only.
- **Writes:** `initialEquipment.xml` (only the class block) and the template file
  (only `<creationPoints>`). Protected against stale edits: if the file changed after
  the card was opened, the write is refused.
- **In game:** “Apply in game” → starting items / class templates. Affects only new
  characters.
- **Editing the skill tree of a class:** change or remove one of its own rows (id,
  skill level, character level 1–85, SP, way to get it, required items, prerequisite
  skills), add a new one. An inherited row can be **overridden**: a copy is placed in
  the tree of this class and works for it and for later professions; nothing changes
  for the parent. A new row is inserted in order of character level. Hints while
  typing: a gap in levels, no way to get the skill.
  Refused: a repeated row, a level above what the skill has, a skill or item that does
  not exist, deleting the last row of the block (the server schema needs at least one).
  Only this `<skill>` row is written; its other tags (race, socialClass…) and unknown
  attributes are kept.
- **In game** for the trees: “Apply in game” → Skill trees. Skills that characters have
  already learned are not taken away.

## 8. Skills

**Reads:** `stats/skills` (custom overrides), value tables per level, enchant routes,
class skill trees, pet skills, skillname and skillgrp of the client. 8,144 skills in
total.

- List with filters: active, passive, toggle, with problems.
- **Skill card:**
  - choice of level, including enchant levels by route;
  - server values at this level with the table they come from;
  - effects, client data;
  - **who learns it** (class, skill level, character level) and **who uses it** (items,
    NPCs, pets).
- **Server editing:**
  - **tables per level** (`#power`, `#mpConsume` and so on) with a “before / after”
    chart;
  - the **×, +, =** tool on a range of levels. Integer tables stay integer;
  - simple fields: range, cast time, reuse and so on;
  - **changing the number of levels**, continuing the step or repeating the last value.
    The studio does not save if some table does not reach the new number of levels;
  - if you raised the power of a skill but the enchant table stayed the same, the
    studio warns you.
- **Bulk:** the same table operation in many skills at once, by part of the name or a
  list of ids. Preview first, then write. Example: “×1.1 `#power` for all Slash” found
  15 skills.
- **Create a skill based on another:** a copy with a free id and a new name in
  `stats/skills/custom/studio-skills.xml`.
- **Writes:** the skill XML.
- **In game:** “Apply in game” → Skills (= `//reload skill`).

## 9. NPC

**Reads:** `stats/npcs` (custom overrides), `spawns/`, npcname and npcgrp of the
client. 10,486 NPCs in total.

- List with filters: monsters, bosses, NPCs, with problems.
- **NPC card:**
  - stats, AI, skills;
  - drop and spoil with final chances;
  - minions, spawn points, client model;
  - dialogs (HTML pages of the NPC).
- **“Edit”:** any parameters, drop (groups, chances, spoil) and the skill list. A chance
  cannot exceed 100, min cannot exceed max, and a group shows the sum of its chances.
- **“Simulator”:** kill the mob 10,000 times by the server formula (section “Lab”).
- **“Copy”: a new NPC based on an existing one:**
  - the copy uses the model of the original (`displayId`) and shows its name and title
    from the server. **The client does not have to be changed**;
  - checkboxes copy the dialogs (`html/.../<id>*.htm`), give the new NPC access to the
    same shops and multisells, and copy the teleport table;
  - the studio warns about scripts tied to the id of the original, because the copy does
    not get their behavior;
  - a plan is shown before creation: which files will be created or changed.
- **Writes:** NPC XML (new ones go to `stats/npcs/custom/studio-npcs.xml`), HTML, shops,
  teleports.
- **In game:** “In game” (= `//reload npc`). NPCs already standing are updated after they
  respawn.

## 10. World map

**Reads:** height maps of client regions (`Textures/T_XX_YY`, texture `Height`),
`spawns/`, `teleporters/` and `zones/` of the server, and the database tables
`raidboss_spawnlist` and `grandboss_data`.

- **The background is the terrain of the world**, built from client height maps (203
  regions). Each region XX_YY matches the server coordinates exactly, so points are in
  the right place without manual alignment. Open sea is blue.
- **Layers:** monsters and NPCs (spawn points), spawn territories (with the list of NPCs
  and counts), banned territories, raids and epics from the database (with names),
  teleports (labelled when you zoom in), turned-off spawn lists (`enabled="false"`),
  zones from `zones/` with a choice of type (2,860 zones; water is filled blue, large
  water zones have a dashed outline: the water there is everything below `maxZ`).
- **NPC search** by name or id shows all its points, territories and its position from
  the database; “Show all” zooms to them.
- Clicking a point, territory, teleport or boss shows details on the right: coordinates
  (copy / zoom in), respawn, file, the “NPC card” button. Coordinates and region under
  the cursor are at the bottom.
- **Spawn remarks:** a territory that a block refers to but that is missing in `spawns/`;
  an NPC without coordinates and without a territory (it will not appear); an NPC in a
  spawn that does not exist on the server.
- **Editing spawns** (button “Edit spawns”):
  - drag a spawn point with the mouse or type x/y/z, or delete it. The studio gives a hint
    about Z: the server corrects a monster by geodata (if the error is at most 300), other
    NPCs are placed exactly at this Z;
  - in a territory you can drag vertices, add one (the yellow circle on a side) or delete
    one (right click). At least 3 vertices are needed; `minZ`/`maxZ` do not change;
  - “New point”: NPC id, click on the map; Z is taken from the nearest point (check it in
    the game with `/loc`). It is written to `spawns/l2studio/studio.xml`, block
    `<spawn name="l2studio">`;
  - if the file changed after the map was loaded, the edit is refused and you are asked to
    refresh the map;
  - backup and undo are in the Journal.
- **Writes:** only `data/spawns/`.
- **In game:** spawns are read when the game server starts, so a restart is needed. Zones
  are only shown on the map; edit them in “Zones”.

## 11. Spawns

A table of all `<npc>` entries in `data/spawns`.

- **Search and filters:** NPC id, name, zone/block, file; region (folder in `spawns`);
  kind: areas (mobs in a territory or zone), points (own coordinates), turned-off files.
- **Editing in the cell:** count, respawn (seconds), spread, chase range. Enter writes, Esc
  cancels. An empty spread or chase range removes the attribute.
- **Bulk** (for everything found): respawn ×, count ×, respawn =, count =. First a preview:
  how many entries and files change, how many are skipped (the entry has no `respawnDelay` of
  its own), examples “before → after”.
- **Add an NPC** to an existing block with a territory, **delete** an entry, **turn off** or
  on a whole file (`<list enabled>`, only in builds before 12 December 2026: the newer server does not
  read it).
- Both file formats: the old one (`respawnDelay`) and the new one (`respawnTime="45sec"`). The table always
  shows seconds; the unit of the file is kept.
- Only the needed tag is edited: comments, order, indentation and line endings of the rest of
  the file are kept. Stale tables are detected: if the file changed after loading, the edit is
  refused.
- Everything goes through the Journal (one backup per file, undo). The server reads spawns at
  start, so restart the game server after changes.
- Points and territory shapes are moved on the “World map”.

## 12. Raid bosses

The server's NPCs of type RaidBoss and the places where they stand. In builds since 12 December 2026 these
are the files in `data/spawns` (entries with `dbSave="true"`), in older ones the database table
`raidboss_spawnlist`. The studio detects which one you have. For epic bosses see “Lab → Epics and bosses”.

- For each boss: count, x/y/z, respawn and spread (seconds and hours), state. Edit in the cell
  (Enter writes).
- **Respawn for all:** × a number (0.5 is twice as fast) or “=” one value, with a
  “before → after” preview.
- **Spawn:** add it for a boss without a row (coordinates from `/loc` or from the map), or
  delete it. Bosses that have a row in the table but are not of type RaidBoss are listed and not
  lost.
- **Reset timers:** all bosses are up at start. Only with the game server
  stopped.
- **New builds:** changes go through the Journal and can be undone. The database is needed only for timers and
  HP (table `npc_respawns`).
- **Old builds:** MariaDB must be running. A database copy is made before writing (as in “Database”).
- The server reads bosses at start, so restart it after changes.

## 13. Zones

**Reads:** `data/zones/*.xml`, about 3,000 zones: peace, PvP, water, damage, effects, towns,
respawns, fishing, restrictions and sieges.

- **Search and filters:** name, id, file, zone type, turned-off files.
- **Zone card:** height (`minZ` / `maxZ`), radius of a cylinder, parameters (`<stat>`: damage per
  second, period, chance, restrictions and so on), vertices. A parameter can be changed, added or
  removed.
- **Vertices** are entered as lines “X, Y”; the studio checks their number for the shape: Cuboid
  exactly 2, NPoly 3 or more, Cylinder 1 and a radius. The “World map” is a handy source of
  coordinates.
- **Bulk** for everything found: parameter ×, parameter =, height =. First a “before → after”
  preview. Example: damage in all DamageZone × 0.5.
- **New zone** (type from those the server has), **deletion**, turning off a whole file.
- The name, type and shape of an existing zone do not change: scripts refer to them.
- **Writes:** `data/zones/`, only the affected tags. **In game:** after a game server restart.

## 14. Quests

**Reads:** the scripts in `data/scripts/quests`.

A quest in L2J is a Java script, so the studio does not change the logic (who says what and in
which order). It edits the **numbers**:

- named values: minimum level, how many items to bring, chance, limits;
- rewards in the code: adena, experience, SP, item amounts, with the name and icon of the item;
- other constants (ids of NPCs, mobs, items) are view only.

Only digits change; the rest of the script stays as it was. If the file changed in the meantime, the
edit is refused. The rates from `Rates.ini` apply on top of these numbers. The quest names and
descriptions that players see are in `questname-e` (section “Data (DAT)”). **In game:** after a game
server restart; scripts are compiled at start.

References of all quests (NPCs, items, pages) are checked in “Lab → Quests”.

## 15. HTML (dialogs)

**Reads:** `data/html`, 4,073 files.

- An editor that highlights errors as you type.
- **A preview on real client textures:** buttons, icons, Community Board. Colors and fonts are
  approximate.
- Follow Chat, Link, multisell and Buy links right in the preview.
- Check of all files:
  - a page longer than the client limit (17,200);
  - a link to a page that does not exist;
  - a texture that is not found;
  - unclosed tags and so on.
- Saving does not overwrite changes made by others; line endings stay as they were.
- **In game:** “Apply in game” for the current file.

## 16. Alt+B: Community Board builder

Builds the menu and the start page of the Community Board from blocks, without writing HTML.

- **Menu on the left:** entries with an icon, label and action; change the order with arrows.
- **Quick buttons** under the menu: up to three in a row.
- **Page:** title, rate tiles, cards with an icon and a button, a tip, a footer. Colors from the
  palette or by code.
- **Icons** are found by the name of an item or skill. **Actions** are chosen from a list (pages,
  healing, buffs, auto farm) or are your own `bypass …` command.
- **“From Rates.ini”** fills the tiles with the rates of your server. They do not update by
  themselves: press the button again after changing the rates.
- **Preview** on client textures and warnings: the page does not fit in the window, a label is
  longer than its button, non-Latin letters.
- If the server has another design, the studio warns you: writing replaces both pages completely.
  The previous ones can be brought back from the Journal.
- **Writes:** `CommunityBoard/Custom/navigation.html` and `home.html`. The shop, teleport and buffer
  pages are edited in “HTML”.
- Needs `CustomCommunityBoard = True` in `Custom/CommunityBoard.ini`; healing, buffs and teleports are
  turned on in the same file. The auto farm buttons work with `EnableAutoPlay = True` in
  `Custom/AutoPlay.ini`.
- **In game:** “Apply in game” → HTML or `//reload html`.

## 17. Shops

**Reads:** `multisell/**` and `buylists/**`, 1,133 files.

- Search by file number, by item (`item:57`: where the item is used) and by NPC (`npc:30001`).
- **Editing:**
  - which NPCs open the shop;
  - the flags for taxes and for keeping the enchant;
  - exchange rows (what to give, what to get);
  - shop rows (price, stock, restock).

  Names of items and NPCs are written as comments.
- **In game:** “Apply in game” → Multisells / Shops.

## 18. Integrity check

A combined report with the tabs “Items”, “NPC”, “Skills”, “HTML”. Every finding leads to the card of
its object.

What it looks for:
- items and skills without a name, graphics or icon in the client;
- multisells, shops and drops that refer to items that do not exist;
- references to skills and levels that do not exist;
- skill levels that the client does not have;
- duplicate ids;
- dead links in dialogs.

Example: 18 items refer to a skill level that does not exist and therefore do not work.

## 19. Lab: simulators and dossiers

The calculations follow the formulas in the L2J Mobius source code.

| Tab | What it does |
|---|---|
| **Readiness** | A traffic light “can the server be opened” for 11 areas: database backups, game logs, NPCs, items, skills, HTML, click-through, quests, epics, sieges, craft. An area that could not be checked is marked “skipped” and is never green |
| **Mob drop** | “Kill N times” with the rates of Rates.ini (including by item id), level difference, raids, champions, premium. A table: what dropped, how much, chance per kill. Compares an unsaved drop edit with the file |
| **Where to farm** | For an item: all mobs that drop or spoil it, the real chance with your rates, the number of spawns in the world. **Farm calculator:** how many mobs to kill to get the number you need with a probability of 50 / 90 / 99%, and how long it takes at your kill speed |
| **Leveling** | The best mob for each level 1→85, kills and time per level, adena per kill. Example: at x55 the way 1→85 is about 860 kills |
| **Enchant** | The chance to reach +N, the exact average number of scrolls and broken items, 50/90/99th percentiles; normal, blessed and crystal scrolls. Example: a +16 weapon takes about 1,315 scrolls |
| **Craft** | 1,000 recipes: cost, availability of the scroll and ingredients, NPC arbitrage (cheaper to craft than the NPC pays). Example: 48 recipes with arbitrage were found |
| **Calendar** | 7/30/60 days: sieges, respawns of epics and raids, the olympiad, resets, sieges that overlap with the olympiad |
| **Click-through player** | Walks through the dialogs of all NPCs by the server rules: empty pages, dead buttons, empty shops, teleports to nowhere. Finds 3 problems in the standard build |
| **Quests** | A dossier of 509 quest scripts: starting NPCs, mobs, items and pages are compared with the server data; turned-off quests |
| **Bulk drop** | Change the drop of many mobs at once (by item, level, type, name): ×K chance, set the chance, add or remove an item, set the amount. Preview → write, up to 1,000 NPCs at a time |
| **Sandbox** | A full copy of the server and database on other ports, running next to the live server with no risk to it. It can be recreated with one button |
| **Epics and bosses** | A boss dossier: parameters, respawn (script formula), entry conditions from the script, instances, doors, kill time calculator, drop. Checks of script references |
| **Castles and sieges** | All 9 castles: schedule against the database, towers inside the battlefield, trap zones, doors, castle NPCs, tax, mercenaries, registrations, siege calendar for 5 weeks |

Examples of findings in the standard build:
- Aden has no trap zones that Siege.ini refers to;
- Frintezza has no status row in the database;
- Baylor lacks 4 doors used by its script.

## 20. Server settings

**Reads:** all `config/**/*.ini` of the game and login servers, 70 files. `Database.ini` is hidden
because it contains passwords.

- A description of each parameter from the comments in the file.
- **Differences from the build default are marked**, with a button to reset to the default.
- Only the values of existing keys change; the rest of the file stays as it was.
- **In game:** “Apply in game” (= `//reload config`).

## 21. Server

- Start, stop and restart **MariaDB, LoginServer, GameServer** without console windows. “Start all” and
  “Stop all” use the right order.
- **A normal stop that saves the characters**, as in a regular server shutdown. “Force kill” is a
  separate button.
- Protection from a wrong order: you cannot stop the database while the game server is running, or start
  the game server without the database and login server.
- Also sees servers started by your own `.bat` files.
- Logs with a filter and automatic refresh.
- **“Problems in the log”:** WARNING and SEVERE are grouped, with the stack and a link to the right file in
  the studio.
- The “Apply in game” panel for all kinds of data.

## 22. Database

- 116 tables: viewing, search in all columns, pages.
- **SQL console:**
  - reading: up to 1,000 rows;
  - writing (UPDATE / INSERT / DELETE): only in write mode, with confirmation and an automatic database
    copy if there is no fresh one. Changing the structure and running several queries at once are
    forbidden.
- **Characters:** list, granting and removing GM (only for a character that is not in the game).
- **Backups:** create an `.sql`, restore from a copy. Restoring is possible only with the server stopped,
  and the studio first makes a “before restore” copy itself.
- **Automatic copies:** every N hours (1–168), keep the last K (1–200). A copy is skipped if there is
  little disk space. They work while the studio is open.
- A log of database actions.

## 23. Change packs

A pack is an `.l2pack` file with your changes that can be applied on another server.

- **Build.** The list shows changes from the journal: elements of items, NPCs and skills by id
  (`game/data/stats`), text files in `game/data` (HTML, spawns and so on), `.dat` entries (itemname-e,
  weapongrp, armorgrp, etcitemgrp, recipe-c, npcname-e, npcgrp, skillname-e, skillgrp, by the key of the
  entry), client textures. Other `.dat` files are marked as not possible yet. Check the ones you need, enter
  a title, author and description, and the file is downloaded.
- **Apply.** Choose or drag an `.l2pack`: the studio compares each change with your files and shows its
  status (can be applied, new, already there, conflict, forbidden, you do not have it), and warns you if the
  chronicle of the pack differs from yours. Nothing changes until you press the apply button. Conflicts are
  written only if you check “overwrite”. The result is in the journal and is undone like any other change.
- **Protection from other people's packs.** Only text files in `game/data` (xml, htm, html, txt) without the
  `scripts` folder are written; paths with `..`, absolute paths, other file types and wrong checksums are
  blocked; textures must exist in your client. If you do not know the author of a pack, do not apply it.

## 24. Projects

The studio is not tied to one server and client. A **project** is a pair “server + client” with its own
settings, journal, backups, database copies and cache. The project switcher is at the top of the side panel.
- **Add project:** the studio looks for servers and clients on the drives, says what they are (build,
  chronicle, “Tested” / “Not tested”, `l2.exe`) and which are already used by other projects. Choose a pair
  or pick the folders by hand. A folder that is not a server or a client, or that is inside the studio, is
  refused with the reason.
- **Switching** restarts the studio service and the window reloads itself. Unsaved drafts (for example DAT)
  are lost.
- **Rename, remove from the list.** Removing a project does not delete its files (journal, backups and
  database copies stay on disk).
- “Undo” in one project cannot affect the files of another: journals and backups are separate.
- A new project inherits the paths of the PC (MariaDB, DAT engine) but has its own sandbox.

## 25. Journal and Settings

- **Journal:** all file changes (what, when, which file). Each entry has an “Undo” button. Undoing the creation
  of a file deletes the file.
- **Settings:** all paths on this PC (server, client, MariaDB and its `my.ini`, DAT engine, sandbox, file with
  the root password, build source, Java for the server) with a check of each field. “Find automatically”,
  choosing a folder or file with the mouse, search candidates for one field. The first-start setup opens by
  itself if the paths are not found.
- **What was recognised:** the server build (by `GameServer.jar` and the protocols), the client, the ports of the
  database, login and game servers from the server configs. A build that was not tested is marked “Not tested”.

## 26. AI assistant

Answers questions about your server in plain words. It runs on your PC through the program Ollama;
no internet is needed.

- **What it can do:** find an item, NPC or skill and show its stats; tell where an item drops; find a server
  setting; look into server files and the errors in the log; explain how to do something in the studio.
- **Changes** are only suggested: a setting, the respawn of mobs or raid bosses, a text in XML and HTML.
  The card shows “before → after”; the “Apply” button writes it. The change goes to the Journal with undo.
- **Checking an answer:** above it you see what the assistant looked at. Click a line to see the exact data.
  Links to the cards are under the answer.
- Names on the server are English, so “Wolf” works best.
- **Unload from memory** frees memory and the graphics card before you play.
- Files with passwords (`Database.ini`, `hexid`) and everything outside the server folder are closed to the
  assistant.

**Preparation (once, with internet).** When Ollama or a model is missing, the section itself shows three
steps: download Ollama, start it, download a model. It also tells which model suits your PC. Later the
“Models” button opens this page. Tested with `llama3.1:8b`; another model that supports tools works too. The
studio does not show Ollama's cloud models.

## 27. Client study

The studio works out `.dat` files that have no ready description: from add-ons, mods and
clients of other chronicles.

- **It starts by itself** when you choose the client folder. A client with 52 files takes a few
  seconds.
- **How it works.** The studio compares the file with the structures of all chronicles, finds a
  similar one and works out the changes: extra, new and moved fields. A structure is accepted
  only if the file is read to the last byte and rebuilt without losses.
- **Confidence.** Reliable structures work at once. Doubtful ones wait for you: the studio shows
  the rows of the table, and you accept or refuse. Fields can be renamed.
- **Live.** The studio watches the client folder. Put in a new file, and in a few seconds you can
  open and edit it.
- **What changed.** Which entries an add-on added, removed and changed, with the names of items,
  NPCs and skills.
- Files protected with someone's own key are not broken open; they are marked “protected”.
- **Writes:** nothing to the client. The structures are in `data\structures\`.

## 28. Mobius updates

**Update my server.** The studio takes new fixes from the open L2J Mobius repository and brings
them to your server without losing your edits.

1. “Check for updates”: what the team has done since your version.
2. “Prepare the update”: the studio downloads the source, compares three versions (the old one,
   the new one and yours), builds new jars and shows the plan. Nothing is written to the server yet.
3. Files edited both by you and by the team are merged line by line. Conflicts are shown side by
   side; your version stays unless you choose otherwise.
4. “Update the server”: the server must be stopped. The old files are saved in one archive, and
   “Undo the update” brings everything back.

- **Your own Java core.** If your jars contain your own code, the studio warns you. Choose the
  folder with your source, and it merges your code with the new one and builds a common jar.
- **Database.** The studio shows which tables changed but does not touch the database.
- **Download a clean build.** A server of any of the 42 chronicles in a new folder. No JDK or Ant
  needed.
- GitLab limits the number of requests from one address. When the limit is reached, the studio
  tells you the time to try again.
