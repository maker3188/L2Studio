# L2 Studio: what was tested, and limitations

Read this before working with a live server.

## 1. Installation and environment

- Windows 10/11 x64 only. The installer was tested on Windows 11.
- L2J Mobius builds only; L2OFF is not supported.
- The automatic search looks in typical places and a few levels below the drive root. Anything
  deeper is chosen with the folder button.
- After changing the server folder, restart the studio.
- The studio does not update itself: run `Install.bat` of the new version with the same folder; the data
  is kept.
- The studio is made for one user on one PC.
- The English and Portuguese translations have not been proofread by a native speaker. If a phrase
  sounds odd, let us know and we will fix it.

## 2. What was tested

| Chronicle | Server | Client |
|---|---|---|
| **High Five** | tested, in the game too | tested, in the game too |
| **Interlude** | reading, editing and undo tested; a server built by the studio starts | tested with tables in the Interlude format, not with an original client; not tested in the game |
| the other 40 L2J Mobius builds | recognised, not tested | the studio studies the files itself, not tested |

- **Client study** was tested on a High Five client and on changed files made for the test.
  Ready add-ons of other authors were not tested.
- **Mobius updates** were tested on an Interlude server: bringing in the new version, keeping
  edits, own code in the jar, undo. Check yourself how the updated server works with your
  database.

Make a copy of a live server before the first edit.

## 3. What the studio does not do

| Missing | Comment |
|---|---|
| Quest logic | Only numbers are edited. “Lab” checks quest references (NPCs, items, pages) |
| Respawn points and races in zones | The zone card shows how many there are; edit them in the file by hand |
| A repeated zone parameter | If one parameter occurs several times (for example `affectedRace`), edit it in the file |
| Other Alt+B pages in the builder | The shop, teleport and buffer pages are in “HTML” |
| Client rows for a new skill | The studio warns you; add the rows in “Data (DAT)” |
| A new character class | The class list is fixed in the server code |
| NPC models and animations | There is no preview |
| Number of skill levels in builds since 12 December 2026 | The values per level are edited; change the number of levels in the file by hand |
| `RideData.dat` | There is no ready description. The studio offers its own structure; accept it in “Client study” |
| Experience curve (`experience.xml`) | Edited by hand |

## 4. Accuracy

- **HTML and Alt+B preview:** fonts and colors are approximate; the layout, links and textures are
  real.
- **Simulators** follow the formulas of the High Five server but calculate from the files. Where a
  chronicle has another drop code, the studio says that the result is approximate. Scripts and mods that change
  drop or experience on the fly are not taken into account.
- **The farm calculator** uses the average amount per drop when you need several items, so it is an
  estimate.
- **Quests and the click-through player:** links that a script builds dynamically cannot be checked; they
  are marked as information.
- **Map:** lakes and coastal water look like terrain; dungeons are drawn over the surface; NPCs placed by
  scripts are not shown. The height of a new point is taken from the nearest one: check it in the game.

- **AI assistant:** a model with 8 billion parameters makes mistakes: it may translate a name wrongly, mix up
  lines or give inexact advice. Check the data in the lines above the answer and the changes in the
  “before → after” card.

## 5. Editing details

- NPC drop and skill list, armor sets and shop rows are rewritten as a block: your comments inside such
  blocks are lost.
- An NPC written as a single tag `<npc … />` cannot get drop or skills.
- Comments that describe levels in skill files are not updated after editing tables. They do not affect the
  game.
- Automatic database copies are made only while the studio is open.
- If the server has been running for a long time, “Apply in game” for newer kinds of data may not work until
  the game server restarts.
- “Spawns” edits the files in `spawns/`; spawns from scripts and instances are not affected.
- Change packs can hold entries of nine `.dat` files (names, weapons, armor, other items, recipes, NPCs,
  skills). Textures are compressed again when applied, so small color differences are possible.
