# Reporting errors and sending changes

English · [Português (Brasil)](CONTRIBUTING.pt-BR.md) · [Русский](CONTRIBUTING.ru.md)

Write to MakerKlaus: MakerKlausDev@proton.me, or answer in the forum topic where you
downloaded the studio.

## An error

Please tell:

- the version of the studio (`VERSION.txt` in its folder) and of Windows;
- the server build and the date of its revision;
- what you did, what you expected and what happened;
- the end of `data\studio.log` and a screenshot, if there is one.

**Look through the log before sending it.** It can contain paths and names from
your PC. Never send passwords, `Database.ini` or copies of the database.

If the error lets someone reach the server, the database or files from outside,
write by email first, not in the forum.

## A change

1. Build the studio: [BUILDING.md](BUILDING.md).
2. Keep the header of the file with the author and the license. Add your own
   copyright line if the change is large.
3. New texts of the interface need all three languages: the build stops if a
   translation or a hint is missing.
4. Run `build.ps1 -Test`. The tests work on copies of files.
5. Send a patch and say what you checked, best of all inside the game.

By sending a change you agree that it is distributed under GPL-3.0-or-later.
