// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useRef, useState, type ReactNode } from 'react'
import { Loader2 } from 'lucide-react'
import { ApiError } from './api'
import { LOCALE, tr } from './i18n'

const ROW_H = 44
const PAGE = 200

/**
 * Virtual list over a paged API: loads pages of 200 around the viewport.
 * `query` is a stable string of the filters: when it changes, the list restarts from the top.
 */
export function VList<T extends { id: number }>(props: {
  query: string
  fetch: (offset: number, limit: number) => Promise<{ total: number; rows: T[] }>
  render: (it: T) => ReactNode
  sel: number | null
  onSel: (id: number, it: T) => void
  /** changes when the rows must be read again (the scroll position stays) */
  token?: number
  /** makes the rows links: hover card, middle button */
  link?: (it: T) => { 'data-ref'?: string }
  onError: (e: string | null) => void
  loading: string
  unit: string
}) {
  const { query, onError } = props
  const fetchRef = useRef(props.fetch)
  fetchRef.current = props.fetch
  const scroller = useRef<HTMLDivElement>(null)
  const [scrollTop, setScrollTop] = useState(0)
  const [height, setHeight] = useState(600)
  const [total, setTotal] = useState<number | null>(null)
  const [pages, setPages] = useState<Map<number, T[]>>(new Map())
  const inflight = useRef(new Set<number>())
  const gen = useRef(0)

  useEffect(() => {
    gen.current++
    inflight.current.clear()
    setPages(new Map())
    setTotal(null)
    if (scroller.current) scroller.current.scrollTop = 0
    setScrollTop(0)
  }, [query])

  const { token = 0 } = props
  useEffect(() => {
    if (token === 0) return
    gen.current++
    inflight.current.clear()
    setPages(new Map())
  }, [token])

  useEffect(() => {
    const el = scroller.current
    if (!el) return
    const ro = new ResizeObserver(() => el.clientHeight > 0 && setHeight(el.clientHeight))
    ro.observe(el)
    setHeight(el.clientHeight)
    return () => ro.disconnect()
  }, [])

  const first = Math.max(0, Math.floor(scrollTop / ROW_H) - 4)
  const last = Math.floor((scrollTop + height) / ROW_H) + 4

  useEffect(() => {
    for (const p of new Set([Math.floor(first / PAGE), Math.floor(last / PAGE)])) {
      if (pages.has(p) || inflight.current.has(p)) continue
      if (p > 0 && total !== null && p * PAGE >= total) continue
      inflight.current.add(p)
      const g = gen.current
      fetchRef
        .current(p * PAGE, PAGE)
        .then((r) => {
          if (g !== gen.current) return
          onError(null)
          setTotal(r.total)
          setPages((m) => new Map(m).set(p, r.rows))
        })
        .catch((e: unknown) => g === gen.current && onError(e instanceof ApiError ? e.message : String(e)))
        .finally(() => inflight.current.delete(p))
    }
  }, [first, last, pages, total, query, onError])

  const rows: ReactNode[] = []
  if (total !== null)
    for (let pos = first; pos <= Math.min(last, total - 1); pos++) {
      const it = pages.get(Math.floor(pos / PAGE))?.[pos % PAGE]
      rows.push(
        <button
          key={pos}
          {...(it && props.link?.(it))}
          onClick={() => it && props.onSel(it.id, it)}
          className={`absolute inset-x-0 flex items-center gap-2.5 border-b border-ink-800 px-2.5 text-left ${
            it && it.id === props.sel ? 'bg-gold-900/60' : 'hover:bg-ink-800'
          }`}
          style={{ top: pos * ROW_H, height: ROW_H }}
        >
          {it ? props.render(it) : <span className="text-ink-500">…</span>}
        </button>,
      )
    }

  return (
    <>
      <div ref={scroller} onScroll={(e) => setScrollTop(e.currentTarget.scrollTop)} className="relative min-h-0 flex-1 overflow-y-auto">
        {total === null ? (
          <div className="flex items-center justify-center gap-2 p-6 text-xs text-ink-400">
            <Loader2 size={14} className="animate-spin" /> {props.loading}
          </div>
        ) : total === 0 ? (
          <div className="p-6 text-center text-xs text-ink-400">{tr('Ничего не найдено')}</div>
        ) : (
          <div style={{ height: total * ROW_H }} className="relative">
            {rows}
          </div>
        )}
      </div>
      <div className="border-t border-ink-700 px-3 py-1.5 text-[11px] text-ink-400">{total !== null && `${total.toLocaleString(LOCALE)} ${props.unit}`}</div>
    </>
  )
}
