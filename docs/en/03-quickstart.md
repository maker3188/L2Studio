# L2 Studio: quick start

Common tasks step by step. The same rule applies everywhere: **save → “Apply in
game” → check in the game**. If something is wrong: “Journal” → “Undo”.

---

## 1. Check the server before launch

1. **Lab → Readiness.**
2. Wait 10–20 s until the traffic light is filled in.
3. Open the red sections: each line says what is wrong and where to fix it. The
   links lead to the right card.
4. A section marked “skipped” could not be checked, for example because the
   database is not running. Remove the cause and run the check again.

## 2. Change an item (name, stats, price)

1. **Items** → find the item by name or id.
2. **“Edit”** → change the fields → “Save”.
3. Press **“In game”** in the card. The server part is applied at once.
4. Client changes (name, description) are seen by the players to whom you give the
   changed `itemname-e.dat`. Your own client shows them after a restart.

## 3. Make a new item from an existing one

1. Open a similar item → **“Create based on…”**.
2. The studio suggests a free id. Enter a name → “Create”.
3. The new item appears on the server and in the client at once (name and graphics
   are copied).

## 4. Raise the drop chance for a group of mobs

1. **Lab → Bulk drop.**
2. “Who to change”: for example “drops item #1458”, level 40–60, type Monster,
   “only those in the world”.
3. “What to do”: “× chance”, multiplier 2.
4. **“Preview”** shows “before → after” for each mob. If the chance already hits
   its limit (100% or the group limit), the row is marked.
5. **“Write”** → “Apply in game” → NPC.
6. Check the result: **Lab → Mob drop** or the “Simulator” button in the mob card.

## 5. Make a skill weaker or stronger

1. **Skills** → open the skill → the **“Server editing”** block.
2. Choose the table (for example `#power`), the operation “×”, the value `1.1`,
   levels from and to → **“Apply to the table”**. The chart shows “before” in gray
   and “after” in gold.
3. “Save” → “Apply in game” → Skills.
4. To do the same with many skills, enter part of their name or a list of ids in
   the bulk block → “Preview” → “Write”.

## 6. Make a new merchant NPC

1. **NPC** → open a suitable merchant → **“Copy”**.
2. Enter a name and title. Leave “copy dialogs” and “allow in the same shops”
   checked.
3. **“Plan”** shows which files will be created and changed → **“Create”**.
4. “Apply in game” → NPC, then put the NPC into the world: on the **World map**
   (see 7) or in the game with `//spawn <id>`.

## 7. Place or move an NPC on the map

1. **World map** → find the NPC by name or id → **“Edit spawns”**.
2. Click a point and drag it (or type x/y/z). Check Z in the game with `/loc`: the
   server corrects monsters by geodata, other NPCs stand exactly at this Z.
3. A new point: **“New point”** → NPC id → click on the map. A territory is edited
   by its vertices: drag; the yellow circle on a side adds one; right click
   deletes one.
4. “Save”. Spawns are read at start: **restart the game server**. Undo is in the
   Journal.

## 8. Edit an NPC dialog

1. **HTML** → find the file (or in the NPC card → “Dialogs”).
2. Edit the text. On the right is a preview on client textures; errors are
   highlighted as you type.
3. “Save” → “Apply in game”.

## 9. Change rates and server settings

1. **Server settings** → a file (for example `Rates.ini`).
2. Parameters that differ from the build default are marked. The description of
   each parameter comes from the comments in the file.
3. “Save” → “Apply in game”. Some parameters work only after a game server
   restart.

## 10. Build your own Alt+B menu

1. Check that “Server settings” → `Custom/CommunityBoard.ini` has
   `CustomCommunityBoard = True`.
2. **Alt+B** → change the title, menu entries and cards. The result is visible on
   the right at once.
3. “From Rates.ini” fills in your rates.
4. **“Write to server”** → “Apply in game” → HTML.

## 11. Change the respawn of mobs or raid bosses

1. **Spawns** → filter (for example by region) → “Bulk”: “Respawn ×”, `0.5`.
2. **“See what will change”** → apply.
3. Raid bosses work the same way in **Raid bosses** (the database must be running).
4. Restart the game server.

## 12. Change a zone or a quest reward

1. **Zones** → find the zone → change its height, parameters or vertices.
2. **Quests** → find the quest → change the level, amount or reward; Enter writes
   it.
3. Restart the game server.

## 13. Find out how long to farm an item

1. **Lab → Where to farm** → choose the item.
2. Enter how many you need and how many mobs you kill per minute.
3. The table shows the number of kills for 50 / 90 / 99% and the time for each mob.

## 14. Back up and restore the database

1. **Database → Backups → “Make a copy”.**
2. To restore: stop the game and login servers (“Server”), choose a copy →
   “Restore”. The studio first makes a “before restore” copy itself.
3. Automatic copies are turned on in the same place: every N hours, keep the last
   K.

---

## Keyboard shortcuts

| Keys | Action |
|---|---|
| **Ctrl+K** | Find anything: NPC, item, skill, quest, file, section |
| **Alt+←, Alt+→** | Back and forward |
| **Ctrl+Tab** | Previous tab |
| **Ctrl+1…9** | Tab by number |
| **Ctrl+W, Ctrl+Shift+T** | Close the tab, reopen the closed one |
| **Ctrl+\** | Two tabs side by side |
| **Ctrl+B** | Fold the list on the left |
| **Ctrl+S** | Save what is open |
| **F1** | Help for the section |
| **Click on a link with Ctrl or Alt** | Open in the background or side by side |

## Good to know

- While the game (`l2.exe`) is running, client files cannot be changed: close the
  client.
- “Apply in game” picks up most server changes. Spawns, raid bosses, zones and
  quests need a game server restart.
- If you are not sure about a change, test it in the **sandbox** (Lab → Sandbox).
  It is a copy of the server and database and does not affect the live world.
