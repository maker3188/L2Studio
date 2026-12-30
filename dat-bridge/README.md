# dat-bridge (GPL-3.0-or-later)

Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>

A separate process that reads and writes the client's `system\*.dat` with the
[L2ClientDat](https://github.com/MobiusDevelopment/L2ClientDat) engine (GPL-3.0).
L2 Studio calls it only through the command line, files and one JSON line on
stdout. It never links the engine.

## Engine

- Source: upstream commit `fa94655` with the patch [l2clientdat-fixes.patch](l2clientdat-fixes.patch) applied.
- The patched source is in `third-party\L2ClientDat` of the source archive and in
  `engine\L2ClientDat-src` of the ready program. Building: `BUILDING.md`.
- The bridge runs with cwd = `dist`, because the engine reads `./config` and `./data`.

### Patches (bugs in the upstream writer)

| File | Bug | Effect without the fix |
|---|---|---|
| `xml/DescriptorWriter.java` (`<if>`) | On write, `<if param="#x" val="2">` compared against the whole `{…}` text instead of the counter | weapongrp: weapons with two models lose effB, junk1B, rangeB and junk2B, and the written file can no longer be read |
| `xml/DescriptorWriter.java` (records) | The record boundary was found with `\bskill_end\b` | mobskillanimgrp: the value `seq_name=[skill_end]` cuts a record in half, so the save fails |

## Round-trip on all 52 HF client dats (copies)

- 46 files: byte for byte.
- 5 files: same text, different bytes. gametip, itemname, questname, skillname and
  systemmsg encode some strings differently (1-byte vs UTF-16). The client reads both
  forms and no data is lost.
- RideData: no ready description. The HF link points to the Epilogue version, which
  ridedata.xml does not describe. `learn` works a structure out; the user confirms it.

## Commands

```
decode    <chronicle> <file.dat> <out.txt>
build     <chronicle> <in.txt> <file.dat> <outDir>   # outDir/<file>.dat + check.txt (+ L2GameDataName.dat if names changed)
encode    <chronicle> <in.txt> <file.dat> <out.dat> [encryptor]
roundtrip <chronicle> <file.dat>
roundtrip-all <chronicle> <dir>
chronicles
learn     <chronicle> <file.dat|dir> <outDir> [referenceDir]   # works out structures, see below
```

## Learning unknown files

`Learner` finds the structure of a `.dat` that no ready description fits:

1. `Schema` loads the structures of all chronicles for this file name.
2. `Fit` measures how far a structure reads the file and where it breaks.
3. `Learner` changes the best candidates step by step (adds, removes, moves and retypes
   fields) and keeps those that read further.
4. A structure is accepted only when the file is read to the last byte and rebuilt from
   the text without losses. The rest is marked with a low confidence for the user.

`LearnRun` does it for a whole client folder in one process and prints the progress.
