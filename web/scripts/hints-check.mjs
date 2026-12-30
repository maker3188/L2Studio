// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
// Every control of the studio explains itself: a button, a list or a field has a title, a caption, or leads to a card (refOf).
// node scripts/hints-check.mjs [--list]
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const src = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', 'src')
const files = fs.readdirSync(src, { recursive: true }).map(String).filter((f) => f.endsWith('.tsx'))
/** End of the opening tag that starts at i: '>' outside of braces and quotes. */
function tagEnd(s, i) {
  let depth = 0
  let q = ''
  for (let k = i; k < s.length; k++) {
    const c = s[k]
    if (q) {
      if (c === q && s[k - 1] !== '\\') q = ''
    } else if (c === '`' || c === '"' || (c === "'" && depth > 0)) q = c
    else if (c === '{') depth++
    else if (c === '}') depth--
    else if (c === '>' && depth === 0 && s[k - 1] !== '=') return k
  }
  return s.length
}
let total = 0
const bad = []
for (const f of files) {
  const s = fs.readFileSync(path.join(src, f), 'utf8')
  for (const m of s.matchAll(/<(button|Button|LinkBtn|select|input|textarea)\b/g)) {
    const end = tagEnd(s, m.index)
    const tag = s.slice(m.index, end + 1)
    const self = tag.endsWith('/>')
    const name = m[1]
    total++
    if (/\btitle=|\baria-label=|refOf\(|link=|props\.link/.test(tag)) continue
    const line = s.slice(0, m.index).split('\n').length
    if (name === 'input' || name === 'textarea' || name === 'select') {
      if (/placeholder=/.test(tag)) continue
      // a caption around it: <label>…</label> that is still open here
      const before = s.slice(0, m.index)
      if (before.lastIndexOf('<label') > before.lastIndexOf('</label>')) continue
      if (before.lastIndexOf('<Field ') > before.lastIndexOf('</Field>')) continue
      if (/className="hidden"/.test(tag)) continue // a file dialog: its button has the hint
      if (/function Input\(/.test(before.slice(-260))) continue // only ever used inside a captioned Field
      bad.push(`${f}:${line} ${name}`)
      continue
    }
    const body = self ? '' : s.slice(end + 1, s.indexOf(`</${name}>`, end))
    const text = /tr[x]?\(|moduleLabel\(|\{props\.|\{[a-z]\w*(\.\w+)*( \?\?[^}]*)?\}|>[^<>{}]*[A-Za-z]{2}[^<>{}]*</.test(body.replace(/<[A-Z]\w*[^>]*\/>/g, ''))
    if (!text) bad.push(`${f}:${line} ${name} ${body.replace(/\s+/g, ' ').slice(0, 60)}`)
    else if (process.argv.includes('--list')) console.log(`text only ${f}:${line} ${body.replace(/\s+/g, ' ').trim().slice(0, 110)}`)
  }
}
for (const b of bad) console.error('  no hint: ' + b)
console.log(`hints: ${total} controls, ${bad.length} without a hint`)
process.exit(bad.length ? 1 : 0)
