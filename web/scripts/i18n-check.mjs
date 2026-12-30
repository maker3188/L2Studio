// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
// Checks the dictionaries: every tr('…') / trx('…') text of the interface and the service has an English and a Portuguese
// translation with the same {0} placeholders, and no text in the sources is left unwrapped.
// node scripts/i18n-check.mjs [--prune]   (--prune removes translations that are no longer used)
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..')
const CYR = /[А-Яа-яЁё]/
const files = (dir, ext) =>
  fs.readdirSync(path.join(root, dir), { recursive: true }).map(String).filter((f) => ext.test(f) && !/i18n/i.test(f)).map((f) => path.join(root, dir, f))
const unescape = (s) =>
  s.replace(/\\(u[0-9a-fA-F]{4}|.)/g, (_, c) => (c.length > 1 ? String.fromCharCode(parseInt(c.slice(1), 16)) : ({ n: '\n', t: '\t', r: '\r' }[c] ?? c)))
const holes = (s) => (s.match(/\{\d+\}|%[sd]|%\.\df/g) ?? []).sort().join()

const PARTS = [
  { name: 'web', src: files('web/src', /\.tsx?$/), call: /\btrx?\(\s*'((?:[^'\\]|\\.)*)'/g, dir: 'web/src/i18n' },
  { name: 'service', src: files('backend/src', /\.java$/), call: /\btr\(\s*"((?:[^"\\]|\\.)*)"/g, dir: 'backend/src/l2studio/core' },
]
let bad = 0
const fail = (m) => (bad++ < 60 ? console.error('  ' + m) : 0)
for (const p of PARTS) {
  const keys = new Map()
  for (const f of p.src) {
    const s = fs.readFileSync(f, 'utf8')
    for (const m of s.matchAll(p.call)) keys.set(unescape(m[1]), path.relative(root, f))
    const rest = s.replace(p.call, '').replace(/\/\*[\s\S]*?\*\//g, '').replace(/(^|[^:"'])\/\/.*$/gm, '$1')
    rest.split('\n').forEach((l) => {
      if (CYR.test(l) && !/А-Я|ВНИМАНИЕ\|WARNING|книга\|book|с ур|\[\^A-Za/.test(l)) fail(`${path.relative(root, f)}: text without tr(): ${l.trim().slice(0, 100)}`)
    })
  }
  for (const lang of ['en', 'pt-BR']) {
    const file = path.join(root, p.dir, `${lang}.json`)
    let dict = JSON.parse(fs.readFileSync(file, 'utf8'))
    if (process.argv.includes('--prune')) {
      dict = Object.fromEntries(Object.entries(dict).filter(([k]) => keys.has(k)))
      fs.writeFileSync(file, JSON.stringify(dict, null, 1) + '\n')
    }
    for (const [k, f] of keys) {
      if (!CYR.test(k)) continue
      const v = dict[k]
      if (v === undefined) fail(`${lang}: no translation (${f}): ${k}`)
      else if (holes(v) !== holes(k)) fail(`${lang}: placeholders differ: ${k}`)
      else if (CYR.test(v)) fail(`${lang}: not translated: ${k}`)
    }
    for (const k of Object.keys(dict)) if (!keys.has(k)) fail(`${lang}: unused: ${k}`)
  }
  console.log(`i18n ${p.name}: ${keys.size} texts`)
}
if (bad) {
  console.error(`i18n: ${bad} problems`)
  process.exit(1)
}
