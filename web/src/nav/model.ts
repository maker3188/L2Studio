// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
/** Tabs, panes and the back / forward history of the studio. Pure functions: no React here, so scripts/nav-test.mjs can run them. */

export type ModuleId =
  | 'textures' | 'dat' | 'items' | 'sets' | 'recipes' | 'classes' | 'map' | 'skills' | 'npc' | 'html' | 'check' | 'shops' | 'lab' | 'cfg'
  | 'server' | 'db' | 'packs' | 'spawns' | 'raid' | 'zones' | 'quests' | 'altb' | 'ai' | 'learn' | 'updates' | 'history' | 'settings'

/** Where a tab stands: a section and, when something is open in it, what exactly. */
export interface Place {
  mod: ModuleId
  /** item, NPC, skill, class, recipe number */
  id?: number
  level?: number
  /** file: html page, dat, config, quest script, shop, armor set, texture package */
  path?: string
  /** texture name, armor set number in the file, panel of the lab */
  name?: string
  /** text put into the search field of the section */
  q?: string
  line?: number
  /** multisell / buylist */
  kind?: string
}

export interface Tab {
  id: number
  place: Place
  title: string
  /** changes when the navigation (not the user inside the view) moves the tab: the view then goes to `place` */
  token: number
  pinned: boolean
  used: number
  dirty: boolean
  /** the list on the left is folded; null = as the width of the pane allows */
  fold: boolean | null
}

export interface Step {
  tab: number
  place: Place
  title: string
}

export interface NavState {
  tabs: Tab[]
  /** tab in the left (or only) pane; 0 = the start page */
  main: number
  /** tab in the right pane, 0 = no split */
  side: number
  focus: 'main' | 'side'
  hist: Step[]
  at: number
  closed: Tab[]
  seq: number
}

/** here = a tab in the focused pane, bg = a tab that waits in the background, side = the other pane, new = never reuse an open tab. */
export type OpenMode = 'here' | 'bg' | 'side' | 'new'

export type NavAction =
  | { type: 'open'; place: Place; title: string; mode: OpenMode }
  | { type: 'section'; mod: ModuleId; title: string }
  | { type: 'focus'; id: number }
  | { type: 'pane'; pane: 'main' | 'side' }
  | { type: 'report'; id: number; place?: Place; title?: string }
  | { type: 'title'; id: number; key: string; title: string }
  | { type: 'dirty'; id: number; dirty: boolean }
  | { type: 'fold'; id: number; on: boolean }
  | { type: 'pin'; id: number }
  | { type: 'move'; id: number; before: number }
  | { type: 'close'; ids: number[] }
  | { type: 'reopen' }
  | { type: 'go'; to: number }
  | { type: 'split' }
  | { type: 'unsplit' }
  | { type: 'start' }

/** Sections that exist once: another link into them moves the same tab. */
export const SINGLE: ReadonlySet<ModuleId> = new Set<ModuleId>(['textures', 'map', 'raid', 'spawns', 'zones', 'check', 'altb', 'server', 'db', 'packs', 'ai', 'learn', 'updates', 'history', 'settings'])

export const MAX_TABS = 30
const MAX_HIST = 100
const MAX_CLOSED = 20

export const EMPTY: NavState = { tabs: [], main: 0, side: 0, focus: 'main', hist: [], at: -1, closed: [], seq: 0 }

/** Two places with the same key are one tab. */
export function placeKey(p: Place): string {
  if (SINGLE.has(p.mod)) return p.mod
  return [p.mod, p.kind ?? '', p.id ?? '', p.path ?? '', p.name ?? ''].join('|')
}
const same = (a: Place, b: Place) => JSON.stringify(sorted(a)) === JSON.stringify(sorted(b))
const sorted = (p: Place) => Object.entries(p).filter(([, v]) => v !== undefined).sort(([a], [b]) => (a < b ? -1 : 1))
/** Only the section, nothing opened in it. */
export const isHome = (p: Place) => p.id === undefined && p.path === undefined && p.name === undefined && p.q === undefined

export const focused = (s: NavState) => (s.focus === 'side' && s.side ? s.side : s.main)
export const tabOf = (s: NavState, id: number) => s.tabs.find((t) => t.id === id)

/** Writes the focused tab into the history. replace: the user walks inside the same section that exists once, one step is enough. */
function step(s: NavState, replace = false): NavState {
  const t = tabOf(s, focused(s))
  if (!t) return s
  const cur = s.hist[s.at]
  if (cur && cur.tab === t.id && placeKey(cur.place) === placeKey(t.place) && (replace || !SINGLE.has(t.place.mod) || same(cur.place, t.place))) {
    const hist = [...s.hist]
    hist[s.at] = { tab: t.id, place: t.place, title: t.title }
    return { ...s, hist }
  }
  const hist = [...s.hist.slice(0, s.at + 1), { tab: t.id, place: t.place, title: t.title }].slice(-MAX_HIST)
  return { ...s, hist, at: hist.length - 1 }
}

function show(s: NavState, id: number): NavState {
  const seq = s.seq + 1
  const tabs = s.tabs.map((t) => (t.id === id ? { ...t, used: seq } : t))
  if (s.side === id) return { ...s, tabs, seq, focus: 'side' }
  if (s.main === id) return { ...s, tabs, seq, focus: 'main' }
  return s.focus === 'side' && s.side ? { ...s, tabs, seq, side: id } : { ...s, tabs, seq, main: id, focus: 'main' }
}

const patch = (s: NavState, id: number, p: Partial<Tab>): NavState => ({ ...s, tabs: s.tabs.map((t) => (t.id === id ? { ...t, ...p } : t)) })

/** The tab goes to another place by navigation. */
function send(s: NavState, t: Tab, place: Place, title?: string, force = false): NavState {
  if (!force && same(t.place, place)) return s
  const seq = s.seq + 1
  return patch({ ...s, seq }, t.id, { place, token: seq, ...(title ? { title } : {}) })
}

function add(s: NavState, place: Place, title: string): [NavState, number] {
  const id = s.seq + 1
  const tab: Tab = { id, place, title, token: id, pinned: false, used: id, dirty: false, fold: null }
  const cur = s.tabs.findIndex((t) => t.id === focused(s))
  const pins = s.tabs.filter((t) => t.pinned).length
  const at = cur < 0 ? s.tabs.length : Math.max(pins, cur + 1)
  let next: NavState = { ...s, seq: id, tabs: [...s.tabs.slice(0, at), tab, ...s.tabs.slice(at)] }
  if (next.tabs.length > MAX_TABS) {
    const old = next.tabs.filter((t) => !t.pinned && !t.dirty && t.id !== id && t.id !== s.main && t.id !== s.side).sort((a, b) => a.used - b.used)[0]
    if (old) next = close(next, [old.id])
  }
  return [next, id]
}

function close(s: NavState, ids: number[]): NavState {
  const gone = s.tabs.filter((t) => ids.includes(t.id))
  if (gone.length === 0) return s
  const tabs = s.tabs.filter((t) => !ids.includes(t.id))
  let { main, side, focus } = s
  if (ids.includes(side)) {
    side = 0
    focus = 'main'
  }
  if (ids.includes(main)) {
    // the tab used before the closed one takes its place
    main = tabs.filter((t) => t.id !== side).sort((a, b) => b.used - a.used)[0]?.id ?? 0
    if (!main && side) {
      main = side
      side = 0
      focus = 'main'
    }
  }
  const next: NavState = { ...s, tabs, main, side, focus, closed: [...s.closed, ...gone.map((t) => ({ ...t, dirty: false }))].slice(-MAX_CLOSED) }
  return focused(next) !== focused(s) ? step(next) : next
}

function open(s: NavState, place: Place, title: string, mode: OpenMode): NavState {
  const found = mode === 'new' && !SINGLE.has(place.mod) ? undefined : s.tabs.find((t) => placeKey(t.place) === placeKey(place))
  let next = s
  let id: number
  if (found) {
    id = found.id
    // a plain link to what is already open only brings the tab up; a link that says more (level, search text, line) is applied each time
    const plain = SINGLE.has(place.mod) ? isHome(place) && place.kind === undefined : place.level === undefined && place.q === undefined && place.line === undefined
    if (!plain) next = send(s, found, place, title, true)
  } else [next, id] = add(s, place, title)
  if (mode === 'bg') return next
  if (mode === 'side') {
    if (id === next.main || id === next.side) return step(show(next, id))
    if (!next.main) return step(show(next, id))
    return step(show({ ...next, side: id, focus: 'side' }, id))
  }
  return step(show(next, id))
}

export function reduce(s: NavState, a: NavAction): NavState {
  switch (a.type) {
    case 'open':
      return open(s, a.place, a.title, a.mode)
    case 'section': {
      const last = s.tabs.filter((t) => t.place.mod === a.mod).sort((x, y) => y.used - x.used)[0]
      return last ? step(show(s, last.id)) : open(s, { mod: a.mod }, a.title, 'here')
    }
    case 'focus':
      return tabOf(s, a.id) ? step(show(s, a.id)) : s
    case 'pane':
      return s.focus === a.pane || (a.pane === 'side' && !s.side) ? s : step(show(s, a.pane === 'side' ? s.side : s.main))
    case 'report': {
      const t = tabOf(s, a.id)
      if (!t) return s
      const place = a.place ?? t.place
      const title = a.title ?? t.title
      if (same(place, t.place) && title === t.title) return s
      const next = patch(s, a.id, { place, title })
      return focused(next) === a.id ? step(next, true) : next
    }
    case 'title': {
      const t = tabOf(s, a.id)
      return t && placeKey(t.place) === a.key && t.title !== a.title ? reduce(s, { type: 'report', id: a.id, title: a.title }) : s
    }
    case 'dirty': {
      const t = tabOf(s, a.id)
      return !t || t.dirty === a.dirty ? s : patch(s, a.id, { dirty: a.dirty })
    }
    case 'fold': {
      const t = tabOf(s, a.id)
      return t ? patch(s, a.id, { fold: a.on }) : s
    }
    case 'pin': {
      const t = tabOf(s, a.id)
      if (!t) return s
      const rest = s.tabs.filter((x) => x.id !== a.id)
      const pins = rest.filter((x) => x.pinned).length
      return { ...s, tabs: [...rest.slice(0, pins), { ...t, pinned: !t.pinned }, ...rest.slice(pins)] }
    }
    case 'move': {
      const t = tabOf(s, a.id)
      if (!t || a.id === a.before) return s
      const rest = s.tabs.filter((x) => x.id !== a.id)
      let at = a.before ? rest.findIndex((x) => x.id === a.before) : rest.length
      if (at < 0) at = rest.length
      const pins = rest.filter((x) => x.pinned).length
      at = t.pinned ? Math.min(at, pins) : Math.max(at, pins)
      return { ...s, tabs: [...rest.slice(0, at), t, ...rest.slice(at)] }
    }
    case 'close':
      return close(s, a.ids)
    case 'reopen': {
      const t = s.closed[s.closed.length - 1]
      if (!t) return s
      return open({ ...s, closed: s.closed.slice(0, -1) }, t.place, t.title, 'here')
    }
    case 'go': {
      const to = s.hist[a.to]
      if (!to) return s
      const t = tabOf(s, to.tab)
      let next: NavState = { ...s, at: a.to }
      let id = to.tab
      const lossy = t && t.dirty && placeKey(t.place) !== placeKey(to.place)
      if (t && !lossy) next = send(next, t, to.place, to.title)
      else {
        // the tab is closed (or keeps unsaved edits of something else): the place comes back in a tab of its own
        const other = next.tabs.find((x) => placeKey(x.place) === placeKey(to.place))
        if (other) id = other.id
        else [next, id] = add(next, to.place, to.title)
        next = { ...next, hist: next.hist.map((h) => (h.tab === to.tab && placeKey(h.place) === placeKey(to.place) ? { ...h, tab: id } : h)) }
      }
      return { ...show(next, id), at: a.to, hist: next.hist }
    }
    case 'split': {
      if (s.side) return reduce(s, { type: 'unsplit' })
      const other = s.tabs.filter((t) => t.id !== s.main).sort((x, y) => y.used - x.used)[0]
      return other && s.main ? step(show({ ...s, side: other.id, focus: 'side' }, other.id)) : s
    }
    case 'unsplit':
      return s.side ? step({ ...s, main: focused(s), side: 0, focus: 'main' }) : s
    case 'start':
      return { ...s, main: 0, side: 0, focus: 'main' }
  }
}

/** What survives closing the studio window. */
export function pack(s: NavState): string {
  return JSON.stringify({ v: 1, tabs: s.tabs.map((t) => ({ place: t.place, title: t.title, pinned: t.pinned, fold: t.fold })), main: s.tabs.findIndex((t) => t.id === s.main), side: s.tabs.findIndex((t) => t.id === s.side) })
}

export function unpack(text: string | null, known: ReadonlySet<string>): NavState {
  try {
    const d = JSON.parse(text ?? '') as { v?: number; tabs?: { place?: Place; title?: string; pinned?: boolean; fold?: boolean | null }[]; main?: number; side?: number }
    if (d.v !== 1 || !Array.isArray(d.tabs)) return EMPTY
    const tabs: Tab[] = []
    const ids: number[] = []
    for (const t of d.tabs) {
      const ok = !!t.place && typeof t.title === 'string' && known.has(t.place.mod)
      ids.push(ok ? tabs.length + 1 : 0)
      if (ok && t.place) tabs.push({ id: tabs.length + 1, place: t.place, title: t.title ?? '', token: tabs.length + 1, pinned: !!t.pinned, used: 0, dirty: false, fold: t.fold ?? null })
    }
    const main = ids[d.main ?? -1] ?? 0
    const side = ids[d.side ?? -1] ?? 0
    const s: NavState = { ...EMPTY, tabs, seq: tabs.length, main, side: main && side !== main ? side : 0 }
    return main ? step(show(s, main)) : s
  } catch {
    return EMPTY
  }
}
