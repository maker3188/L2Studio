# L2 Studio: data safety

The main rule of the studio: **no change may be irreversible**.

## 1. How every write to a file works

```
checks ──► backup of the current file ──► write ──► journal entry ──► “Undo” button
```

1. **Checks before writing.** Values are within limits. Edited XML still parses as
   XML. The game is closed, if it is a client file. The file has not changed since
   it was opened; otherwise the edit is refused so that other changes are not lost.
2. **Backup.** A copy of the file before the change goes to `data\backups\`.
3. **Write.** If writing fails, the file is restored from the backup at once.
4. **Journal.** An entry in `data\history.jsonl`: what, when, which file.
5. **Undo.** “Journal” → “Undo” returns the file to its state before the change. If
   the change created a new file, undo deletes it.

Undo returns the whole file. If the same file was changed again later, those later
changes are undone too. The studio marks them in the journal.

## 2. Precise edits instead of rewriting

Where possible, the studio changes only the needed part of a file: an attribute value,
one line, one block. Comments, indentation, order and line endings stay as they were.

Exceptions, about which the studio warns you:
- **NPC drop, NPC skill list, armor set, shop rows.** These blocks are rewritten as a
  whole and neatly formatted, with the names of items and skills as comments. Your own
  comments inside such blocks are not kept.
- **DAT files.** They are rebuilt completely, but only after a comparison: untouched
  entries must match the original, otherwise the write is cancelled.

## 3. Database

| Action | Protection |
|---|---|
| Reading, viewing | No restrictions, up to 1,000 rows per query |
| Writing in the SQL console | Only in write mode + confirmation + an automatic database copy if there is no fresh one (less than 10 minutes old). Changing the structure and several queries at once are forbidden |
| Granting and removing GM | Only for a character that is not in the game |
| Restoring from a copy | Only with the game and login servers stopped, after a “before restore” copy |
| Automatic copies | On a schedule; only old automatic copies (`*-auto.sql`) are deleted, manual copies are not touched |

All database actions are logged in `data\db-actions.jsonl`.

## 4. Server

- **A normal stop** of the game and login servers works like a regular shutdown: the
  characters are saved. A process is killed only by the separate “Force kill” button.
- The studio does not stop the database while the game server is running and does not
  start the game server without the database and login server.
- **The sandbox** is a separate copy of the server and database on other ports:
  - the studio can delete only the sandbox folder from Settings, and only if it has the
    studio mark (`.l2studio-sandbox` or `sandbox.json`); a drive root and the folders of
    the server, client and studio cannot be chosen;
  - it does not start if its settings point to the live database.

## 5. Passwords

- The studio reads the database password from the server's `Database.ini`, and the root
  password from a separate file.
- Passwords are passed to the database programs only through an environment variable of
  the process. They **never** appear in the interface, logs, journal or service answers.
- `Database.ini` is hidden in the config editor.

## 6. What to keep when moving or reinstalling

| Keep | Why |
|---|---|
| `data\config.json`, `data\language.txt` | Path settings and language |
| `data\history.jsonl` + `data\backups\` | Being able to undo earlier changes |
| `data\db-backups\` | Database copies |

Everything else (`cache\`, window profiles, logs) is created again.

## 7. Recommendations

- Turn on **automatic database copies** (Database → Backups), for example every 6 hours,
  keeping 20.
- Before large changes make a manual database copy and save the server folder, for example
  as an archive. The studio journal undoes changes one by one; an external copy also
  protects from what was done outside the studio.
- Test risky ideas in the **sandbox** first.
