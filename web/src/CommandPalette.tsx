// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { CornerDownLeft, Loader2, Search } from 'lucide-react'
import { api, shortName, thumbUrl } from './api'
import { Kbd } from './ui'
import { TexIcon } from './TexIcon'
import { tr } from './i18n'
import { ModuleIcon, moduleLabel } from './nav/modules'
import { useNav } from './nav/nav'
import type { OpenMode, Place } from './nav/model'

export interface NavCommand {
  id: string
  label: string
  hint: string
  mod: Place['mod']
  run: () => void
}

interface Row {
  key: string
  group: string
  label: string
  sub?: string
  hint?: string
  pic: ReactNode
  run: (mode: OpenMode) => void
}

const PER = 6

/** Ctrl+K: one field for sections, open tabs, NPC, items, skills, quests, pages, settings files and textures. */
export function CommandPalette(props: { open: boolean; onClose: () => void; commands: NavCommand[] }) {
  const { open, onClose, commands } = props
  const nav = useNav()
  const [q, setQ] = useState('')
  const [found, setFound] = useState<Record<string, Row[]>>({})
  const [busy, setBusy] = useState(false)
  /** Enter came before the answers: the better matches may still be on their way, so it waits for them. */
  const [waiting, setWaiting] = useState<OpenMode | null>(null)
  const [sel, setSel] = useState(0)
  const input = useRef<HTMLInputElement>(null)
  const list = useRef<HTMLDivElement>(null)
  const go = nav.open

  useEffect(() => {
    if (open) {
      setQ('')
      setFound({})
      setSel(0)
      window.setTimeout(() => input.current?.focus(), 0)
    }
  }, [open])

  useEffect(() => {
    const t = q.trim()
    setSel(0)
    if (!open || t.length < 2) {
      setFound({})
      setWaiting(null)
      setBusy(false)
      return
    }
    let alive = true
    setWaiting(null)
    setBusy(true)
    const h = window.setTimeout(() => {
      const icon = (mod: Place['mod']) => (
        <span className="text-gold-300">
          <ModuleIcon id={mod} size={16} />
        </span>
      )
      const part = (group: string, p: Promise<Row[]>) =>
        p
          .catch(() => [])
          .then((rows) => {
            // the first answer of a new text also throws the old rows away, group by group
            if (alive) setFound((f) => ({ ...f, [group]: rows }))
          })
      void Promise.all([
        part(
          'NPC',
          api.npcs({ q: t, offset: 0, limit: PER }).then((r) =>
            r.rows.map((x) => ({ key: `n${x.id}`, group: 'NPC', label: x.name || `NPC ${x.id}`, sub: [x.id, x.level && tr('ур. {0}', x.level), x.title, x.typeName].filter(Boolean).join(' · '), pic: icon('npc'), run: (m: OpenMode) => go({ mod: 'npc', id: x.id }, m) })),
          ),
        ),
        part(
          tr('Предметы'),
          api.items({ q: t, offset: 0, limit: PER }).then((r) =>
            r.rows.map((x) => ({ key: `i${x.id}`, group: tr('Предметы'), label: x.name || String(x.id), sub: [x.id, x.add].filter(Boolean).join(' · '), pic: <TexIcon refName={x.icon} size={22} />, run: (m: OpenMode) => go({ mod: 'items', id: x.id }, m) })),
          ),
        ),
        part(
          tr('Скиллы'),
          api.skills({ q: t, offset: 0, limit: PER }).then((r) =>
            r.rows.map((x) => ({ key: `s${x.id}`, group: tr('Скиллы'), label: x.name || String(x.id), sub: [x.id, tr('ур. {0}', x.levels)].join(' · '), pic: <TexIcon refName={x.icon} size={22} />, run: (m: OpenMode) => go({ mod: 'skills', id: x.id }, m) })),
          ),
        ),
        part(
          tr('Квесты'),
          api.questList(t, 0, PER).then((r) => r.rows.map((x) => ({ key: `q${x.file}`, group: tr('Квесты'), label: x.name, sub: x.minLevel > 0 ? tr('с {0} ур.', x.minLevel) : undefined, pic: icon('quests'), run: (m: OpenMode) => go({ mod: 'quests', path: x.file }, m) }))),
        ),
        part(
          tr('Настройки сервера'),
          api.cfgFiles().then((r) =>
            r.files
              .filter((x) => x.path.toLowerCase().includes(t.toLowerCase()))
              .slice(0, PER)
              .map((x) => ({ key: `c${x.path}`, group: tr('Настройки сервера'), label: x.path, pic: icon('cfg'), run: (m: OpenMode) => go({ mod: 'cfg', path: x.path }, m) })),
          ),
        ),
        part(
          'HTML',
          api.htmlFiles({ q: t, offset: 0, limit: PER }).then((r) => r.rows.map((x) => ({ key: `h${x.path}`, group: 'HTML', label: x.path.slice(x.path.lastIndexOf('/') + 1), sub: x.path, pic: icon('html'), run: (m: OpenMode) => go({ mod: 'html', path: x.path }, m) }))),
        ),
        part(
          tr('Текстуры'),
          api.search(t, 12).then((r) =>
            r.items.map((x) => ({
              key: `t${x.pkg}${x.name}`,
              group: tr('Текстуры'),
              label: shortName(x.name),
              sub: `${x.name} · ${x.w}×${x.h} · ${x.format}`,
              pic: (
                <span className="checker grid size-6 shrink-0 place-items-center overflow-hidden rounded">
                  <img src={thumbUrl(x.pkg, x.name, x.version)} alt="" className="max-h-6 max-w-6" />
                </span>
              ),
              run: (m: OpenMode) => go({ mod: 'textures', path: x.pkg, name: x.name }, m),
            })),
          ),
        ),
      ]).then(() => alive && setBusy(false))
    }, 140)
    return () => {
      alive = false
      window.clearTimeout(h)
    }
  }, [q, open, go])

  const ql = q.toLowerCase().trim()
  const rows = useMemo(() => {
    const out: Row[] = []
    for (const t of [...nav.state.tabs].sort((a, b) => b.used - a.used))
      if (!ql || t.title.toLowerCase().includes(ql))
        out.push({ key: `tab${t.id}`, group: tr('Открытые вкладки'), label: t.title, sub: moduleLabel(t.place.mod), pic: <span className="text-gold-300"><ModuleIcon id={t.place.mod} size={16} /></span>, run: () => nav.dispatch({ type: 'focus', id: t.id }) })
    const cmds = commands.filter((c) => !ql || c.label.toLowerCase().includes(ql))
    for (const c of ql ? cmds.slice(0, 12) : cmds)
      out.push({ key: `cmd${c.id}`, group: tr('Разделы и файлы'), label: c.label, hint: c.hint, pic: <span className="text-ink-300"><ModuleIcon id={c.mod} size={16} /></span>, run: () => c.run() })
    for (const g of ['NPC', tr('Предметы'), tr('Скиллы'), tr('Квесты'), tr('Настройки сервера'), 'HTML', tr('Текстуры')]) out.push(...(found[g] ?? []))
    return out
  }, [nav, commands, found, ql])

  useEffect(() => {
    list.current?.querySelector(`[data-row="${sel}"]`)?.scrollIntoView({ block: 'nearest' })
  }, [sel])

  useEffect(() => {
    if (busy || !waiting) return
    setWaiting(null)
    const r = rows[0]
    if (!r) return
    if (waiting !== 'bg') onClose()
    r.run(waiting)
  }, [busy, waiting, rows, onClose])

  if (!open) return null

  const run = (r: Row | undefined, mode: OpenMode) => {
    if (!r) return
    if (mode !== 'bg') onClose()
    r.run(mode)
  }
  const modeOf = (e: { ctrlKey: boolean; metaKey: boolean; altKey: boolean }): OpenMode => (e.ctrlKey || e.metaKey ? 'bg' : e.altKey ? 'side' : 'here')

  return (
    <div className="fixed inset-0 z-40 flex items-start justify-center bg-black/50 pt-[10vh]" onMouseDown={onClose}>
      <div className="anim-in w-[680px] overflow-hidden rounded-xl bg-ink-800 shadow-2xl ring-1 ring-ink-500" onMouseDown={(e) => e.stopPropagation()}>
        <div className="flex items-center gap-2 border-b border-ink-600 px-4">
          {busy ? <Loader2 size={16} className="animate-spin text-ink-300" /> : <Search size={16} className="text-ink-300" />}
          <input
            ref={input}
            value={q}
            onChange={(e) => setQ(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Escape') onClose()
              else if (e.key === 'ArrowDown') {
                e.preventDefault()
                setSel((s) => Math.min(rows.length - 1, s + 1))
              } else if (e.key === 'ArrowUp') {
                e.preventDefault()
                setSel((s) => Math.max(0, s - 1))
              } else if (e.key === 'Enter') {
                e.preventDefault()
                const early = busy && sel === 0 && !/^(tab|cmd)/.test(rows[0]?.key ?? '')
                if (early) setWaiting(modeOf(e))
                else run(rows[sel], modeOf(e))
              }
            }}
            placeholder={tr('NPC, предмет, скилл, квест, файл, раздел — имя или id')}
            className="h-12 flex-1 bg-transparent text-[14px] text-ink-100 outline-none placeholder:text-ink-300"
          />
          <Kbd>Esc</Kbd>
        </div>
        <div ref={list} className="max-h-[60vh] overflow-y-auto pb-1">
          {rows.map((r, i) => (
            <div key={r.key}>
              {rows[i - 1]?.group !== r.group && <div className="px-4 pt-2.5 pb-1 text-[11px] font-semibold text-ink-300">{r.group}</div>}
              <button
                data-row={i}
                onMouseMove={() => sel !== i && setSel(i)}
                onClick={(e) => run(r, modeOf(e))}
                className={`flex w-full items-center gap-3 px-4 py-1.5 text-left ${i === sel ? 'bg-ink-600' : ''}`}
              >
                <span className="grid w-6 shrink-0 place-items-center">{r.pic}</span>
                <span className="truncate text-[13px] text-ink-100">{r.label}</span>
                {r.sub && <span className="min-w-0 flex-1 truncate text-[11.5px] text-ink-300">{r.sub}</span>}
                {!r.sub && <span className="flex-1" />}
                {r.hint && <span className="text-[11.5px] text-ink-300">{r.hint}</span>}
                {i === sel && <CornerDownLeft size={13} className="shrink-0 text-ink-300" />}
              </button>
            </div>
          ))}
          {rows.length === 0 && !busy && <div className="px-4 py-6 text-center text-xs text-ink-300">{tr('Ничего не найдено')}</div>}
        </div>
        <div className="border-t border-ink-600 px-4 py-1.5 text-[11px] text-ink-300">{tr('Enter — открыть · Ctrl+Enter — в фоне · Alt+Enter — рядом')}</div>
      </div>
    </div>
  )
}
