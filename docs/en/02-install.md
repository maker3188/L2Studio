# L2 Studio: installation and first start

The studio can be installed in any folder on any Windows PC. Java is inside the
archive, you do not need to install it. On the first start the studio looks for
the server, the client and MariaDB itself; anything it does not find you choose
with the mouse in Settings.

---

## 1. What the PC needs

- [ ] Windows 10 or 11, 64-bit; 4 GB of memory, 8+ GB if the game server runs on
      the same PC (details: [06-requirements.md](06-requirements.md)).
- [ ] **Google Chrome or Microsoft Edge**: the studio window opens in it.
- [ ] **An L2J Mobius server** (High Five, Interlude or another chronicle) in any
      folder (with `game\`, `login\`, `libs\` inside). No server yet? The studio
      downloads and builds one in “Mobius updates”.
- [ ] **A Lineage II client of the same chronicle** in any folder.
- [ ] **MariaDB** (optional) for “Server”, “Database”, database backups and the
      sandbox.

Each item is needed only for its own sections:

| Without | Does not work |
|---|---|
| Client | Textures, DAT, the server ↔ client link in the cards |
| MariaDB | Starting the database, “Database”, backups, sandbox |
| File with the root password | Creating the sandbox database, if the account in `Database.ini` has no `CREATE DATABASE` right |
| Mobius source (dist) | “Differs from the default” marks in the server settings |

## 2. Installation

1. Download `L2Studio-<version>.zip` and unpack it into any temporary folder.
2. Run **`Install.bat`**. It asks for the installation folder (by default
   `%LOCALAPPDATA%\L2Studio`, no administrator rights needed) and then:
   - copies the studio with its Java and the engine for client `.dat` files;
   - checks that Java, the engine and a browser are there, and does a test start;
   - creates an “L2 Studio” shortcut on the desktop and in the Start menu, and an
     “Uninstall L2 Studio” shortcut;
   - adds the studio to Windows “Apps”;
   - opens the studio.
3. The temporary folder can be deleted.

The installer changes nothing in the server, the client or the database. They are
not part of the installation: they are your files, and the studio finds them or
you show it where they are. If the desktop already has an “L2 Studio” shortcut
that leads elsewhere, the installer asks whether to replace it.

The installer **refuses** to install into the folder with the studio source code
or into a non-empty folder that belongs to something else. If the chosen folder
already has the studio, it is updated and the data (`data\`) is kept.

Options for scripts: `Install.bat -Target D:\L2Studio -Silent
[-NoShortcuts] [-NoSmoke] [-NoLaunch] [-Lang ru|en|pt-BR]`.

**Language.** The installer and the studio use the language of Windows: Russian,
Portuguese, or English for all others. You can change it in the studio, at the
bottom of the window.

**Without installing:** `L2Studio.bat` runs the studio from the unpacked folder;
`CreateShortcut.bat` makes a desktop shortcut.

What is in the installation folder:

| Folder / file | What it is |
|---|---|
| `L2Studio.bat` | Starts the studio |
| `Uninstall.bat` | Uninstalls it |
| `runtime\` | Java (OpenJDK 27), only for the studio and the server; the system is not touched |
| `backend\`, `web\` | The studio itself |
| `dat-bridge\`, `engine\L2ClientDat\` | Reading and writing client `.dat` files (GPL-3.0, a separate process) |
| `docs\` | Documentation; open `docs\L2Studio-docs-en.html` in a browser |
| `LICENSES\` | Licenses of the components |
| `.l2studio-install` | Installation mark: the uninstaller recognises its own folder by it |

The studio creates `data\` (settings, journal, backups, projects) and `cache\`
(texture index) itself on the first start.

## 3. First start: setup

On the first start (or when a required folder is missing) the studio opens
**Settings** with the hint “First start: setup in three steps”:

1. **“Find automatically”.** The studio looks on the drives for the server folder
   (`game\data` + `libs` + `login`), the client (`system` + `SysTextures`),
   MariaDB (by the running process, `Program Files`, `PATH`), its `my.ini` and
   the Mobius source. The L2ClientDat engine is taken from `engine\`. The search
   only reads folders and changes nothing.
2. **Not found? Use the folder button** to the right of the field to choose a
   folder or file. The magnifier button shows all candidates for one field.
3. **“Save”.** Each field shows “found” or explains what is wrong.

The **“What was recognised”** block shows the server build, the client and the
ports:

- the build is recognised by `GameServer.jar` and the protocol list in
  `game\config\Server.ini`;
- the ports of the database, login and game servers are read from the server
  configs (`Database.ini`, `Server.ini`); you do not set them separately;
- “Tested” is shown for High Five (server and client) and Interlude (server). The
  studio recognises the other L2J Mobius builds but was not tested on them: make a
  copy before the first write.
- a client of another chronicle or with add-ons is studied by the studio as soon as
  you choose its folder, see “Client study”.

Then:

- the first texture indexing takes a few minutes; progress is in the status bar;
- **Lab → Readiness** is the best check of the setup: anything that could not run
  is marked “skipped”, with the reason.

### All settings

| Field | Required | What it is |
|---|---|---|
| Server folder | yes | Where `game`, `login`, `libs` are |
| Client folder | yes | Where `system`, `SysTextures`, `Textures` are |
| MariaDB (bin folder) | no | Where `mariadbd.exe` and `mariadb.exe` are |
| Database my.ini | no | Which file MariaDB starts with; empty: its own |
| L2ClientDat engine | no | In the archive: `engine\L2ClientDat` |
| Sandbox folder | no | An empty or new folder. The studio deletes and recreates **only this folder**, and only if its mark is inside. Not allowed: a drive root, a folder inside the server or client, a folder with other files |
| File with the root password | no | A text file with the line `root password: …`. Empty: the studio uses the account from the server's `Database.ini`. The password is never shown or logged |
| Mobius source (dist) | no | The reference for “differs from the default” |
| java.exe for the server | no | Empty: the server runs on the studio's Java from `runtime\` |

Everything is stored in `data\config.json` in the studio folder.

## 4. Checking that everything works

| What to check | How | Expected |
|---|---|---|
| The window opens | `L2Studio.bat` | A window without an address bar, dark theme |
| Paths are found | “Settings” | Green “found” next to the server and client |
| The client is visible | “Textures” | List of packages, thumbnails |
| DAT works | “Data (DAT)” → itemname-e | Table of rows |
| The server is visible | “Items” → any item | A card with “Client” and “Server” blocks |
| Server control | “Server” | Database / Login / Game cards with ports from the configs |
| Database | “Database” → “Tables” | List of tables (with the database running) |
| Reload in game | “Server” → “Apply in game” → HTML | Done in N ms (with the game server running) |

## 5. Update

Unpack the new archive and run its `Install.bat` with the same installation
folder. The installer closes the running studio, replaces the program
(`backend\`, `web\`, `runtime\`, `dat-bridge\`, `engine\`, `docs\`) and **does not
touch `data\`**: your settings, journal, file backups, database backups and
projects. Settings that did not exist in the old version are found by the studio
on start. The `cache\` folder can be deleted; it is created again.

## 6. Uninstall

Run **`Uninstall.bat`** from the installation folder, “Uninstall L2 Studio” in
the Start menu, or use Windows “Apps”. The uninstaller shows what will be removed
and asks for confirmation.

**Removed:** the studio program (with its Java and `.dat` engine), the shortcuts
on the desktop and in the Start menu, the entry in “Apps”. A running studio and
its window are closed automatically.

**The studio data** (journal, file backups, database backups, list of projects) is
a separate question:
- **keep** (default): `data\` stays, and a new installation in the same folder
  picks up the journal, backups and projects;
- **delete everything**: the whole folder is deleted, plus the studio's sandboxes
  outside it (only those with its mark). Earlier changes can no longer be undone.

**Never deleted:** the server, the game client, MariaDB and the game database, any
of your files. The sandbox database `l2sandbox` stays in MariaDB: delete it in
“Database” before uninstalling the studio.

Protection from mistakes:
- it refuses if the server, the client or MariaDB is inside the studio folder
  (Settings shows this as a red warning): move them first;
- it refuses if a server or database process is running from the studio folder
  (they use the studio's Java): stop them, otherwise the server would be killed
  without saving;
- it does not delete the folder with the studio source code or a folder without
  the installation mark, such as an unpacked archive;
- a shortcut is removed only if it leads to this installation.

Options for scripts: `Uninstall.bat -Silent -Data keep|delete [-Lang ru|en|pt-BR]`.

## 7. Troubleshooting

| Symptom | Cause and solution |
|---|---|
| `L2Studio.bat` opens nothing | See `data\studio.log` in the studio folder. Check that the archive was unpacked completely (`runtime\bin\javaw.exe` exists) |
| No window, but the service is running | Open `http://127.0.0.1:7788` in Chrome. On some PCs Edge crashes at once in app mode; then the studio tries Chrome |
| The window opened at another address (7789…7798) | Port 7788 is used by another program, so the studio took the next free one. For a fixed address set a free `port` in `data\config.json` |
| “Find automatically” found nothing | The server or client is too deep below the drive root: choose it with the folder button |
| The client is running and writing is blocked | Close the game (`l2.exe`). Client files cannot be changed while the game is open |
| “Database” says the database is not running | Start the database in “Server” |
| The MariaDB folder is not set in Settings | Enter the MariaDB `bin` folder in Settings |
| The sandbox folder is not empty and not a sandbox | Choose an empty or new folder: the studio does not delete other people's files |
| DAT does not open | Check “L2ClientDat engine” in Settings (in the archive: `engine\L2ClientDat`) |
| “Apply in game” does not work | The game server must run on this PC under the same Windows account |
| Something broke after a change | “Journal” → “Undo” on that entry |
