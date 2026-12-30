// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { createContext, useCallback, useContext, useEffect, useMemo, useReducer, useRef, useState, type ReactNode } from 'react'
import { focused, EMPTY, pack, placeKey, reduce, SINGLE, unpack, type NavAction, type NavState, type OpenMode, type Place, type Tab } from './model'
import { MODULE_IDS, moduleLabel } from './modules'
import { describe } from './refs'

// ------------------------------------------------------------------ the click that is being handled

/** Ctrl / Alt of the click that is running now: every link of the studio obeys them without knowing about it. */
let click: { bg: boolean; side: boolean } | null = null
if (typeof window !== 'undefined')
  window.addEventListener(
    'click',
    (e) => {
      click = { bg: e.ctrlKey || e.metaKey, side: e.altKey }
      window.setTimeout(() => (click = null), 0)
    },
    true,
  )

let leaving = false
/** The studio reloads itself on purpose (another project, another language): the question about unsaved edits was already asked. */
export const allowLeave = () => (leaving = true)

// ------------------------------------------------------------------ navigation

interface Nav {
  state: NavState
  dispatch: (a: NavAction) => void
  open: (place: Place, mode?: OpenMode) => void
  /** Closes tabs, asks about unsaved edits first. */
  close: (ids: number[]) => void
}

const NAMED: ReadonlySet<string> = new Set(['npc', 'items', 'skills', 'quests'])
const firstTitle = (p: Place) =>
  SINGLE.has(p.mod) ? moduleLabel(p.mod) : p.path ? p.path.slice(p.path.lastIndexOf('/') + 1).replace(/\.java$/, '') : p.id ? `${moduleLabel(p.mod)} ${p.id}` : moduleLabel(p.mod)

const NavCtx = createContext<Nav | null>(null)

export function useNav(): Nav {
  const n = useContext(NavCtx)
  if (!n) throw new Error('useNav outside of NavProvider')
  return n
}

export function NavProvider({ project, confirmClose, children }: { project: string; confirmClose: (titles: string[]) => boolean; children: ReactNode }) {
  const key = `l2studio.tabs.${project}`
  const [state, dispatch] = useReducer(reduce, EMPTY, () => unpack(localStorage.getItem(key), MODULE_IDS))
  const ref = useRef(state)
  ref.current = state

  useEffect(() => {
    const h = window.setTimeout(() => localStorage.setItem(key, pack(state)), 200)
    return () => window.clearTimeout(h)
  }, [state, key])

  const open = useCallback((place: Place, mode?: OpenMode) => {
    const m = mode ?? (click?.bg ? 'bg' : click?.side ? 'side' : 'here')
    dispatch({ type: 'open', place, title: firstTitle(place), mode: m })
    // the name of the thing for the tab; a visible view reports it itself, a tab in the background has nobody else to ask
    if (NAMED.has(place.mod) && (place.id || place.path))
      void describe(place).then((d) => d && dispatch({ type: 'title', id: ref.current.tabs.find((t) => placeKey(t.place) === placeKey(place))?.id ?? 0, key: placeKey(place), title: d.title }))
  }, [])

  const close = useCallback(
    (ids: number[]) => {
      const lost = ref.current.tabs.filter((t) => ids.includes(t.id) && t.dirty)
      if (lost.length > 0 && !confirmClose(lost.map((t) => t.title))) return
      dispatch({ type: 'close', ids })
    },
    [confirmClose],
  )

  // closing the window with unsaved edits
  useEffect(() => {
    const onLeave = (e: BeforeUnloadEvent) => {
      localStorage.setItem(key, pack(ref.current))
      if (!leaving && ref.current.tabs.some((t) => t.dirty)) e.preventDefault()
    }
    window.addEventListener('beforeunload', onLeave)
    return () => window.removeEventListener('beforeunload', onLeave)
  }, [key])

  const nav = useMemo(() => ({ state, dispatch, open, close }), [state, open, close])
  return <NavCtx.Provider value={nav}>{children}</NavCtx.Provider>
}

// ------------------------------------------------------------------ inside a tab

interface TabApi {
  id: number
  visible: boolean
  focused: boolean
  dirty: boolean
  /** changes when files of the server or the client were changed anywhere in the studio */
  rev: string
  report: (p: { place?: Place; title?: string }) => void
  setDirty: (key: symbol, dirty: boolean) => void
  /** Runs `go`, or opens `place` in a new tab when this one holds unsaved edits. */
  leave: (place: Place, go: () => void) => void
}

const TabCtx = createContext<TabApi | null>(null)

export function useTab(): TabApi {
  const t = useContext(TabCtx)
  if (!t) throw new Error('useTab outside of a tab')
  return t
}

export function TabProvider({ tab, rev, children }: { tab: Tab; rev: string; children: ReactNode }) {
  const nav = useNav()
  const { dispatch, open } = nav
  const visible = nav.state.main === tab.id || nav.state.side === tab.id
  const isFocused = focused(nav.state) === tab.id
  const parts = useRef(new Set<symbol>())
  const dirty = tab.dirty
  const id = tab.id

  const report = useCallback((p: { place?: Place; title?: string }) => dispatch({ type: 'report', id, ...p }), [dispatch, id])
  const setDirty = useCallback(
    (key: symbol, d: boolean) => {
      if (d) parts.current.add(key)
      else parts.current.delete(key)
      dispatch({ type: 'dirty', id, dirty: parts.current.size > 0 })
    },
    [dispatch, id],
  )
  const leave = useCallback(
    (place: Place, go: () => void) => {
      if (click?.bg || click?.side) open(place)
      else if (parts.current.size > 0) open(place, 'new')
      else go()
    },
    [open],
  )
  const value = useMemo(() => ({ id, visible, focused: isFocused, dirty, rev, report, setDirty, leave }), [id, visible, isFocused, dirty, rev, report, setDirty, leave])
  return <TabCtx.Provider value={value}>{children}</TabCtx.Provider>
}

/** The view tells its tab what is open in it. null = nothing yet, the tab keeps what it knows. */
export function useTabPlace(place: Place | null, title?: string | null) {
  const { report } = useTab()
  const key = place ? JSON.stringify(place) : ''
  useEffect(() => {
    if (key) report({ place: JSON.parse(key) as Place, title: title || undefined })
  }, [key, title, report])
}

/** Unsaved edits: a dot on the tab, a question before it closes, and a list click opens a new tab instead of throwing the edits away. */
export function useDirty(dirty: boolean) {
  const { setDirty } = useTab()
  const key = useRef<symbol>()
  key.current ??= Symbol('edits')
  useEffect(() => {
    const k = key.current!
    setDirty(k, dirty)
    return () => setDirty(k, false)
  }, [dirty, setDirty])
}

/** The same for a form: unsaved as soon as the draft differs from how it was opened. */
export function useDraft(draft: unknown) {
  const now = JSON.stringify(draft)
  const first = useRef(now)
  useDirty(now !== first.current)
}

/** Repeats only while the tab is on screen; coming back to the tab runs it at once. */
export function useTabInterval(fn: () => void, ms: number) {
  const { visible } = useTab()
  const f = useRef(fn)
  f.current = fn
  useEffect(() => {
    if (!visible) return
    f.current()
    const h = window.setInterval(() => f.current(), ms)
    return () => window.clearInterval(h)
  }, [visible, ms])
}

/** Data changed elsewhere (another tab, the journal, the assistant): load it again when the tab is looked at, unless there are unsaved edits. */
export function useReload(load: () => void) {
  const { visible, dirty, rev } = useTab()
  const seen = useRef(rev)
  const f = useRef(load)
  f.current = load
  useEffect(() => {
    if (!visible || dirty || rev === seen.current) return
    const first = seen.current === ''
    seen.current = rev
    if (!first) f.current()
  }, [visible, dirty, rev])
}

/** Ctrl+S of the tab that has the focus. By key code: with a Russian layout the letter is not "s". */
export function useSaveKey(save: () => void) {
  const { focused: on } = useTab()
  const f = useRef(save)
  f.current = save
  useEffect(() => {
    if (!on) return
    const onKey = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && !e.shiftKey && !e.altKey && e.code === 'KeyS') {
        e.preventDefault()
        f.current()
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [on])
}

/** A value kept in the browser profile of the studio. */
export function useStored(key: string, initial: boolean): [boolean, (v: boolean) => void] {
  const [v, setV] = useState(() => {
    const s = localStorage.getItem(key)
    return s === null ? initial : s === '1'
  })
  const set = useCallback(
    (x: boolean) => {
      localStorage.setItem(key, x ? '1' : '0')
      setV(x)
      window.dispatchEvent(new CustomEvent('l2studio-stored', { detail: { key, v: x } }))
    },
    [key],
  )
  useEffect(() => {
    const on = (e: Event) => {
      const d = (e as CustomEvent<{ key: string; v: boolean }>).detail
      if (d.key === key) setV(d.v)
    }
    window.addEventListener('l2studio-stored', on)
    return () => window.removeEventListener('l2studio-stored', on)
  }, [key])
  return [v, set]
}
