# L2 Studio: technical requirements

## 1. What is supported

| Component | Version | Note |
|---|---|---|
| Server | **L2J Mobius CT 2.6 High Five** and **CT 0 Interlude**; the other 40 L2J Mobius builds are recognised but not tested | The formulas come from the High Five source; the different raid boss drop of Interlude, C1, C4 and C5 is taken into account. L2OFF is not supported |
| Client | **Lineage II High Five**, dat files Ver413. Clients of other chronicles are studied by the studio itself | A full client folder with `system\` and `Textures\` / `SysTextures\` is needed |
| Database | **MariaDB 11.8** (the tested version) | Accessed through the console programs `mariadb.exe` and `mariadb-dump.exe`, without JDBC |
| OS | **Windows 10 / 11, 64-bit** | Tested on Windows 11 Pro. Linux and macOS are not supported: server control uses Windows features |

## 2. PC requirements

| Resource | Minimum | Recommended | Where the number comes from |
|---|---|---|---|
| Processor | 4 cores x64 | 6+ cores | Indexes and simulators use several threads |
| Memory | 8 GB, without the sandbox | **16 GB** | The studio with loaded indexes ≈ 1.7 GB; the game server up to 4 GB by `java.cfg`; database ≈ 0.5 GB; game client 1–2 GB; sandbox another ≈ 2 GB |
| Disk for the studio | 1 GB | 5 GB | Thumbnail cache ≈ 140 MB; file backups and database copies grow over time |
| Free disk space for automatic database copies | 1 GB | — | A copy is skipped if there is less than 1 GB or less than three times the size of the last copy |
| Screen | 1600 × 900 | 1920 × 1080 | The window opens at 1600 × 960 |

The first full “Readiness” run on a PC with Windows 11 and 16 GB takes about 20 s.
Opening cards again is instant.

## 3. Software

| What | Why | Where from |
|---|---|---|
| **Java 27** | Runs the studio and (by default) the server | **Included** (`runtime\`, OpenJDK 27.0.1 made with `jlink`). No separate installation; the system Java is not used |
| **Google Chrome or Microsoft Edge** | The studio window (app mode) | A normal installation. Chrome is tried first, then Edge |
| **MariaDB** (`mariadbd.exe`, `mariadb.exe`, `mariadb-dump.exe`, `mariadb-admin.exe`; tested with 11.8) | “Database”, “Server”, automatic copies, sandbox | Any folder; found automatically (by the running process, `Program Files`, `PATH`) or chosen in Settings |
| **L2ClientDat engine** with fixes (GPL-3.0) | Reading and writing client `.dat` files | **Included** (`engine\L2ClientDat`) |
| **Ollama** and a model that supports tools (optional; tested with 0.35.0 and `llama3.1:8b`) | “AI assistant” | [ollama.com](https://ollama.com), the model takes ≈ 5 GB on disk. About 6 GB of free memory more; a graphics card makes answers faster |
| **Source / dist of the L2J Mobius build** (optional) | Reference config values (“differs from the default”) | Any folder, set in Settings |

> All paths are set in the studio's Settings and stored in `data\config.json`; there are
> no paths in the code. Details: [02-install.md](02-install.md), section 3.

## 4. Network and ports

| Port | Who | Access |
|---|---|---|
| **7788** | L2 Studio (set in `data\config.json`) | Only `127.0.0.1`. Not reachable from other computers |
| from the server configs | The live server (login / game / login↔game link / database). The studio reads them from `login\config\Server.ini`, `game\config\Server.ini` and the URL in `game\config\Database.ini` | The studio only checks whether they are open and controls the processes |
| 11434 | Ollama (“AI assistant”) | The studio connects only to `127.0.0.1` |
| 12108 / 17779 / 19014 | Sandbox (login / game / link) | Only while the sandbox is running |

Only “Mobius updates” needs the internet: it connects to gitlab.com when you press the
button or switch on the daily check. Nothing about your server is sent. There are no
analytics.

## 5. Architecture

```
Shortcut / .bat ──► javaw (JDK 27) studio.jar ──► http://127.0.0.1:7788
                         │                            ▲
                         │ opens the window           │ /api/* (JSON)
                         ▼                            │
               Chrome/Edge --app ── window ── interface (React, web\dist)
                         │
   studio.jar ──► dat-bridge.jar (separate process, GPL) ──► client *.dat
              ──► mariadb.exe / mariadb-dump.exe ──────────► database
              ──► Attach API ──► live GameServer (data reload, normal stop)
              ──► files of the server (XML, ini, html) and client (utx, dat)
```

| Part | Technology |
|---|---|
| Backend | Java (JDK 27), built-in HTTP server, no frameworks and no third-party dependencies except file formats |
| Client formats | l2io 2.2.5, l2tool, jsquish (MIT) for textures; L2ClientDat (GPL-3.0, separate process) for dat |
| Interface | React 18 + TypeScript (strict) + Tailwind 4 + Vite |
| Link to the live server | Java Attach API: a small agent is loaded into the game process and calls the same methods as `//reload` and a normal shutdown |

## 6. Security

- **Local only.** The service listens on `127.0.0.1`. The `Host` header is checked, which
  protects from DNS rebinding.
- **Protection from other sites.** Every request to `/api/*` needs a special header. A
  browser does not let another site send it without permission, and the studio does not give
  that permission.
- **Paths are controlled.** Files are given as “package + name” or as a relative path inside the
  configured folders. Leaving the folders of the client, server and studio data is forbidden.
- **Database passwords:**
  - are read from the server's `Database.ini` and the file with the root password;
  - are passed to the MariaDB programs only through an environment variable;
  - do not appear in the interface, logs or journal;
  - `Database.ini` is hidden in the config editor.
- **Dangerous actions** need confirmation and make a copy first: writing to the database, restoring
  it, bulk changes.
- **The sandbox** can delete only its own folder and refuses to start if its `Database.ini` does not
  point to the test database.

## 7. Where the studio keeps its data

| Path (inside the studio folder) | What | Can it be deleted? |
|---|---|---|
| `data\config.json` | Paths to the client and server, port | No, these are the settings |
| `data\language.txt` | Language of the studio | Yes, the language of Windows is used then |
| `data\history.jsonl` | Journal of changes | No, undo would be lost |
| `data\backups\` | Files before the changes | Yes, but older changes can no longer be undone |
| `data\db-backups\` | Database copies `.sql` (manual and `*-auto.sql`) | Manual ones as you like; automatic ones rotate by themselves |
| `data\db-actions.jsonl` | Log of database actions | Not recommended |
| `data\structures\`, `data\learn\` | Learned structures of client files and original copies for comparison | Yes, the studio studies the client again |
| `data\mobius\` | Mobius archives and the files before an update (`backup-*.zip`) | Yes, but the update can no longer be undone |
| `data\logs\`, `data\studio.log` | Logs of the studio and of the servers it started | Yes |
| `data\chrome-profile\`, `edge-profile\` | Profile of the studio window | Yes |
| `cache\` | Indexes and thumbnails | Yes, created again at start |
