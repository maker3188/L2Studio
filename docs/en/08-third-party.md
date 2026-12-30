# L2 Studio: third-party components and licenses

## 1. Inside the studio

| Component | Version | License | Where it is used |
|---|---|---|---|
| l2io (acmi) | 2.2.5 | MIT | Reading and writing client texture packages |
| l2tool (acmi), image classes and texconv | — | MIT | Decoding and encoding textures |
| jsquish (port of libsquish) | 1.0 | MIT (stated in the POM; the original libsquish is MIT) | DXT compression when replacing textures |
| React, React DOM | 18 | MIT | Interface |
| lucide-react | 1.x | ISC | Interface icons |
| Tailwind CSS | 4 | MIT | Interface styles |

For building only (not part of the program): TypeScript (Apache-2.0), Vite (MIT),
@vitejs/plugin-react (MIT).

## 2. Separate programs

| Component | License | How it is connected to the studio |
|---|---|---|
| **dat-bridge** (folder `dat-bridge\`) | **GPL-3.0-or-later** | A separate process. The studio calls it through the command line and files |
| **L2ClientDat** (MobiusDevelopment) with fixes | GPL-3.0 | The engine dat-bridge works on. The fixes are in `dat-bridge\l2clientdat-fixes.patch` |
| Java 27 (OpenJDK, built by Eclipse Adoptium) | GPL-2.0 with Classpath Exception | The runtime, included in the release archive (`runtime\`). Licenses are in `runtime\legal`; source code: https://github.com/adoptium/jdk (and https://openjdk.org) |
| MariaDB 11.8 | GPL-2.0 | Used as an external program (console tools) |
| Google Chrome / Microsoft Edge | licenses of their vendors | The studio window; installed by the user |

## 3. Game data

- The studio **contains no** game files. The Lineage II client and its resources (textures, dat)
  belong to the owner of the game, and the server build belongs to its authors (L2J Mobius). The
  studio only opens files that the user already has.
- Lineage II is a trademark of its owner. L2 Studio is an independent tool that is not connected
  with the owner.

## 4. License of the studio and open source

Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>.

The code of the studio (`backend`, `web`, `installer`, build scripts, documentation) is licensed
under **GPL-3.0-or-later**; the full text is in `LICENSE`. The studio is free and its source code is
fully open. The terms of the third-party licenses (MIT, ISC, Apache-2.0, all compatible with GPL-3.0)
are met.

- License texts are in the `LICENSES\` folder of the archive, Java licenses in `runtime\legal`.
- The MIT license of the jsquish port is stated by its distributor; the author of the port has not
  confirmed it personally. The original libsquish is MIT.
- The source of dat-bridge (`dat-bridge\src`), the changed source of the L2ClientDat engine
  (`engine\L2ClientDat-src`) and the patch (`dat-bridge\l2clientdat-fixes.patch`) are in the archive.
- The source code of the studio is in `L2Studio-<version>-src.zip`; building is described in
  `BUILDING.md`.
