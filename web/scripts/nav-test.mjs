// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
// Checks the tab and history model (src/nav/model.ts) without a browser: node scripts/nav-test.mjs
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { transformWithOxc } from 'vite'

const file = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', 'src', 'nav', 'model.ts')
const { code } = await transformWithOxc(fs.readFileSync(file, 'utf8'), file, { sourcemap: false })
const m = await import('data:text/javascript;base64,' + Buffer.from(code).toString('base64'))

let passed = 0
const failed = []
const check = (name, ok) => (ok ? passed++ : failed.push(name))
const run = (s, ...actions) => actions.reduce((x, a) => m.reduce(x, a), s)
const open = (place, mode = 'here', title = place.mod + (place.id ?? place.path ?? '')) => ({ type: 'open', place, title, mode })
const cur = (s) => m.tabOf(s, m.focused(s))
const titles = (s) => s.tabs.map((t) => t.title).join(' ')
const npc = { mod: 'npc', id: 20120 }
const quest = { mod: 'quests', path: 'Q1/Q1.java' }
const item = { mod: 'items', id: 57 }

let s = run(m.EMPTY, open(npc), open(quest))
check('a link opens beside, the first tab stays', titles(s) === 'npc20120 questsQ1/Q1.java' && cur(s).place.mod === 'quests')
let b = run(s, { type: 'go', to: s.at - 1 })
check('back returns to the very same tab', cur(b).id === s.tabs[0].id && cur(b).token === s.tabs[0].token)
check('forward goes on again', cur(run(b, { type: 'go', to: b.at + 1 })).place.mod === 'quests')
check('a second link to the same thing reuses its tab', run(s, open(npc)).tabs.length === 2)
check('a new place after back drops the forward steps', (() => { const x = run(b, open(item)); return x.at === x.hist.length - 1 && x.hist.map((h) => h.place.mod).join() === 'npc,items' })())
let bg = run(s, open(item, 'bg'))
check('background: the tab waits, the focus stays', bg.tabs.length === 3 && cur(bg).place.mod === 'quests' && bg.hist.length === s.hist.length)
let c = run(s, { type: 'close', ids: [m.focused(s)] })
check('closing goes to the tab used before', cur(c).place.mod === 'npc' && c.closed.length === 1)
check('reopen brings the closed tab back', cur(run(c, { type: 'reopen' })).place.path === quest.path)
check('back into a closed tab opens it again', (() => { const x = run(c, { type: 'go', to: c.hist.findIndex((h) => h.place.mod === 'quests') }); return cur(x).place.mod === 'quests' && x.tabs.length === 2 })())
// walking inside a view
let w = run(m.EMPTY, open(npc), { type: 'report', id: 1, place: { mod: 'npc', id: 29068 }, title: 'Antharas' })
check('a click in the list is a step too', w.hist.length === 2 && w.tabs.length === 1 && w.tabs[0].title === 'Antharas')
let wb = run(w, { type: 'go', to: 0 })
check('back inside one tab moves the view', cur(wb).place.id === 20120 && cur(wb).token !== w.tabs[0].token)
check('unsaved edits are not thrown away by back', (() => { const x = run(w, { type: 'dirty', id: 1, dirty: true }, { type: 'go', to: 0 }); return x.tabs.length === 2 && x.tabs.some((t) => t.dirty && t.place.id === 29068) && cur(x).place.id === 20120 })())
// sections that exist once
let one = run(m.EMPTY, open({ mod: 'spawns', q: '1' }), open(npc), open({ mod: 'spawns', q: '2' }))
check('one tab for a single section, the new search is applied', one.tabs.length === 2 && cur(one).place.q === '2')
check('the same search again is applied again', (() => { const x = run(one, open({ mod: 'spawns', q: '2' })); return cur(x).token !== cur(one).token })())
check('opening the section plainly keeps its search', cur(run(one, open(npc), { type: 'section', mod: 'spawns', title: '' })).token === cur(one).token)
check('back between searches', cur(run(one, { type: 'go', to: 0 })).place.q === '1')
check('walking inside a single section is one step', run(m.EMPTY, open({ mod: 'textures' }), { type: 'report', id: 1, place: { mod: 'textures', path: 'a', name: 'x' } }, { type: 'report', id: 1, place: { mod: 'textures', path: 'a', name: 'y' } }).hist.length === 1)
// panes
let sp = run(s, open(item, 'side'))
check('side: both are on screen', sp.main === s.main && m.tabOf(sp, sp.side).place.mod === 'items' && sp.focus === 'side')
check('the list folds by the width until the user decides', m.tabOf(sp, sp.side).fold === null && m.tabOf(m.reduce(sp, { type: 'fold', id: sp.side, on: true }), sp.side).fold === true)
check('a click on a tab changes the focused pane', run(sp, { type: 'focus', id: s.tabs[0].id }).side === s.tabs[0].id)
check('closing the side tab leaves one pane', run(sp, { type: 'close', ids: [sp.side] }).side === 0)
check('closing the main tab keeps the other one', (() => { const x = run(sp, { type: 'close', ids: s.tabs.map((t) => t.id) }); return x.side === 0 && cur(x).place.mod === 'items' })())
check('split on and off', (() => { const x = run(s, { type: 'split' }); return x.side === s.tabs[0].id && run(x, { type: 'split' }).side === 0 })())
// order, pins, limits
let p = run(bg, { type: 'pin', id: bg.tabs[2].id })
check('a pinned tab goes first', p.tabs[0].pinned)
check('nothing moves before the pinned ones', run(p, { type: 'move', id: p.tabs[2].id, before: p.tabs[0].id }).tabs[0].pinned)
check('moving reorders', run(bg, { type: 'move', id: bg.tabs[2].id, before: bg.tabs[0].id }).tabs[0].id === bg.tabs[2].id)
let many = run(m.EMPTY, open(npc), { type: 'dirty', id: 1, dirty: true })
for (let i = 1; i < 60; i++) many = run(many, open({ mod: 'items', id: i }))
check('no more than the limit, the edited tab survives', many.tabs.length === m.MAX_TABS && many.tabs.some((t) => t.dirty))
check('the history has a limit', run(many, ...Array.from({ length: 150 }, (_, i) => open({ mod: 'npc', id: 1000 + i }))).hist.length <= 100)
// memory between runs
const known = new Set(['npc', 'items', 'quests'])
let back = m.unpack(m.pack(sp), known)
check('tabs come back after a restart', titles(back) === titles(sp) && cur(back).place.mod === 'quests' && back.side !== 0)
check('a tab opened after the restart gets a free number', new Set(run(back, open({ mod: 'npc', id: 5 })).tabs.map((t) => t.id)).size === 4)
check('unknown sections are dropped', m.unpack(m.pack(sp), new Set(['npc'])).tabs.length === 1)
check('broken memory is an empty start', m.unpack('{oops', known).tabs.length === 0 && m.unpack(null, known).tabs.length === 0)
check('all tabs closed: the start page', (() => { const x = run(s, { type: 'close', ids: s.tabs.map((t) => t.id) }); return x.main === 0 && x.tabs.length === 0 })())
check('the start page: back returns to the tab', cur(run(s, { type: 'start' }, { type: 'go', to: s.at })).place.mod === 'quests')

for (const f of failed) console.error('  FAIL ' + f)
console.log(`navigation: ${passed} passed, ${failed.length} failed`)
process.exit(failed.length ? 1 : 0)
