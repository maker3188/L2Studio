// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useMemo, useRef, useState, type KeyboardEvent as RKeyboardEvent, type ReactNode } from 'react'
import {
  ArrowDown,
  ArrowUp,
  CopyPlus,
  FileWarning,
  Loader2,
  RotateCcw,
  Save,
  Search,
  Table2,
  Trash2,
  TriangleAlert,
} from 'lucide-react'
import { api, ApiError, fmtBytes, thumbUrl, type DatFile, type DatInfo, type DatOp, type DatQuery, type DatRow, type DatRowFull, type TexHit } from '../api'
import { Badge, Button, Empty, Kbd, useToast } from '../ui'
import { LOCALE, tr, trx } from '../i18n'
import { useTab, useTabPlace, useSaveKey } from '../nav/nav'
import type { Place } from '../nav/model'

const PAGE = 200
const ROW_H = 28
const IDX_W = 64

/** A link into a client table from a card. */
export interface DatJump {
  file: string
  token?: number
  q?: string
}

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))

/** "[text]" -> text; other values unchanged. */
const isStr = (v: string) => v.length >= 2 && v.startsWith('[') && v.endsWith(']')
const isList = (v: string) => v.length >= 2 && v.startsWith('{') && v.endsWith('}')
const inner = (v: string) => (isStr(v) ? v.slice(1, -1) : v)

export function DatView(props: {
  clientRunning: boolean
  jump: Place & { token: number }
  onUndo: (id: number) => void
  onOpenTexture: (hit: TexHit) => void
  onFilesChanged: (files: DatFile[]) => void
  refreshToken: number
}) {
  const toast = useToast()
  const [files, setFiles] = useState<DatFile[]>([])
  const [problem, setProblem] = useState<string | null>(null)
  const [fileFilter, setFileFilter] = useState('')
  const [file, setFile] = useState<string | null>(null)
  const [info, setInfo] = useState<DatInfo | null>(null)
  const [opening, setOpening] = useState(false)
  const [openError, setOpenError] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)
  const [queryText, setQueryText] = useState('')
  const [query, setQuery] = useState<DatQuery>({})
  const [sel, setSel] = useState<number | null>(null)
  const [version, setVersion] = useState(0)
  const { onFilesChanged } = props

  const loadFiles = useCallback(() => {
    api
      .datFiles()
      .then((r) => {
        setFiles(r.files)
        setProblem(r.problem)
        onFilesChanged(r.files)
      })
      .catch((e: unknown) => setProblem(errText(e)))
  }, [onFilesChanged])

  useEffect(loadFiles, [loadFiles])

  const open = useCallback(
    (name: string) => {
      setFile(name)
      setInfo(null)
      setOpenError(null)
      setSel(null)
      setQueryText('')
      setQuery({})
      setOpening(true)
      api
        .datOpen(name)
        .then((i) => {
          setInfo(i)
          setVersion((v) => v + 1)
        })
        .catch((e: unknown) => setOpenError(errText(e)))
        .finally(() => setOpening(false))
    },
    [],
  )

  const fileRef = useRef(file)
  fileRef.current = file
  const tab = useTab()
  useTabPlace(file ? { mod: 'dat', path: file } : null, file)
  useEffect(() => {
    if (!props.jump.path) return
    if (fileRef.current !== props.jump.path || props.jump.q) open(props.jump.path)
    if (props.jump.q) {
      setQueryText(props.jump.q)
      setQuery({ q: props.jump.q })
    }
  }, [props.jump, open])

  // undo from the journal: re-read the open file and the list
  useEffect(() => {
    if (props.refreshToken === 0) return
    loadFiles()
    const f = fileRef.current
    if (f)
      api
        .datOpen(f)
        .then((i) => {
          setInfo(i)
          setVersion((v) => v + 1)
        })
        .catch(() => {})
  }, [props.refreshToken, loadFiles])

  // debounce search
  useEffect(() => {
    const h = window.setTimeout(() => setQuery((q) => (q.q === queryText ? q : { ...q, q: queryText })), 250)
    return () => window.clearTimeout(h)
  }, [queryText])

  const applyOps = useCallback(
    async (ops: DatOp[], okText?: string) => {
      if (!file) return null
      try {
        const i = await api.datEdit(file, ops)
        setInfo(i)
        setVersion((v) => v + 1)
        if (okText) toast('info', okText)
        if (!files.find((f) => f.name === file)?.dirty) loadFiles()
        return i
      } catch (e) {
        toast('err', errText(e))
        return null
      }
    },
    [file, files, loadFiles, toast],
  )

  const save = useCallback(async () => {
    if (!file || !info?.dirty || saving) return
    setSaving(true)
    try {
      const r = await api.datSave(file)
      const last = r.history[r.history.length - 1]
      toast('ok', tr('Записано в клиент: {0} — {1}. Бэкап в журнале.', file, r.summary), last ? { label: tr('Отменить'), run: () => props.onUndo(last.id) } : undefined)
      if (r.normalized.length > 0) toast('info', tr('Движок привёл значения к своему формату в записях {0} (например 12 → 12.0)', r.normalized.join(', ')))
      if (r.namesChanged) toast('info', tr('Обновлён L2GameDataName.dat (новые имена)'))
      const i = await api.datOpen(file)
      setInfo(i)
      setVersion((v) => v + 1)
      loadFiles()
    } catch (e) {
      toast('err', errText(e))
    } finally {
      setSaving(false)
    }
  }, [file, info, saving, toast, props, loadFiles])

  const discard = useCallback(async () => {
    if (!file) return
    try {
      const i = await api.datDiscard(file)
      setInfo(i)
      setSel(null)
      setVersion((v) => v + 1)
      loadFiles()
      toast('info', tr('Правки сброшены'))
    } catch (e) {
      toast('err', errText(e))
    }
  }, [file, loadFiles, toast])

  const dup = useCallback(async () => {
    if (sel === null) return
    const i = await applyOps([{ op: 'dup', row: sel }], tr('Копия добавлена под выбранной строкой (черновик)'))
    if (i?.lastRow != null) setSel(i.lastRow)
  }, [sel, applyOps])

  const del = useCallback(async () => {
    if (sel === null || !info) return
    const i = await applyOps([{ op: 'del', row: sel }], tr('Строка удалена (черновик)'))
    if (i) setSel(i.total === 0 ? null : Math.min(sel, i.total - 1))
  }, [sel, info, applyOps])

  useSaveKey(() => void save())

  const groups = useMemo(() => {
    const f = fileFilter.trim().toLowerCase()
    const list = files.filter((x) => !f || x.name.toLowerCase().includes(f) || (x.title ?? '').toLowerCase().includes(f))
    const order = [tr('Предметы'), 'NPC', tr('Скиллы'), tr('Тексты'), tr('Мир'), tr('Интерфейс'), tr('Прочее')]
    const m = new Map<string, DatFile[]>()
    for (const x of list) m.set(x.group, [...(m.get(x.group) ?? []), x])
    return [...m.entries()].sort((a, b) => order.indexOf(a[0]) - order.indexOf(b[0]))
  }, [files, fileFilter])

  return (
    <div className="flex h-full min-h-0">
      {/* files */}
      <aside className="side-list flex w-[250px] shrink-0 flex-col border-r border-ink-700 bg-ink-900/60">
        <div className="p-2">
          <input
            value={fileFilter}
            onChange={(e) => setFileFilter(e.target.value)}
            placeholder={tr('Файл или раздел…')}
            className="h-8 w-full rounded-md bg-ink-800 px-2.5 text-[13px] text-ink-100 ring-1 ring-ink-600 outline-none placeholder:text-ink-500 focus:ring-gold-600"
          />
        </div>
        {problem && <div className="mx-2 mb-2 rounded-md bg-red-500/10 p-2 text-xs text-red-300">{problem}</div>}
        <div className="flex-1 overflow-y-auto px-1.5 pb-3">
          {groups.map(([g, list]) => (
            <div key={g} className="mb-2">
              <div className="px-2 pt-2 pb-1 text-[10px] font-semibold tracking-wider text-ink-400 uppercase">{g}</div>
              {list.map((f) => (
                <button
                  key={f.name}
                  disabled={!!f.unsupported}
                  title={f.unsupported ?? `${f.name} · ${fmtBytes(f.size)}`}
                  onClick={() => tab.leave({ mod: 'dat', path: f.name }, () => open(f.name))}
                  className={`flex w-full items-center gap-2 rounded-md px-2 py-1.5 text-left transition-colors ${
                    file === f.name ? 'bg-gold-900/60 text-gold-200' : f.unsupported ? 'cursor-not-allowed text-ink-500' : 'text-ink-200 hover:bg-ink-800'
                  }`}
                >
                  <div className="min-w-0 flex-1">
                    <div className="truncate text-[12.5px]">{f.title ?? f.name}</div>
                    <div className="truncate font-mono text-[10.5px] text-ink-400">{f.name}</div>
                  </div>
                  {f.dirty && <span className="size-2 shrink-0 rounded-full bg-gold-400" title={tr('Есть несохранённые правки')} />}
                  {f.unsupported && <FileWarning size={13} className="shrink-0" />}
                </button>
              ))}
            </div>
          ))}
        </div>
      </aside>

      {/* table */}
      <section className="flex min-w-0 flex-1 flex-col">
        {!file ? (
          <Empty icon={<Table2 size={40} />} title={tr('Данные клиента (system/*.dat)')}>
            {trx('Выберите файл слева. Правки копятся в черновике, в клиент попадают только по кнопке «Записать» — с проверкой и бэкапом, отменяется из журнала. Поиск: {0}, {1}, {2}.', <code>id=57</code>, <code>name:arrow</code>, <code>patt&gt;100</code>)}
          </Empty>
        ) : opening ? (
          <Empty icon={<Loader2 size={32} className="animate-spin" />} title={tr('Расшифровка {0}…', file)}>
            {tr('Первое открытие большого файла занимает до 10–20 секунд, дальше — из кэша.')}
          </Empty>
        ) : openError ? (
          <Empty icon={<TriangleAlert size={36} className="text-red-400" />} title={tr('Не удалось открыть {0}', file)}>
            {openError}
          </Empty>
        ) : info ? (
          <>
            <header className="flex flex-wrap items-center gap-2 border-b border-ink-700 px-3 py-2">
              <div className="mr-2 max-w-[280px] min-w-0">
                <div className="truncate text-[14px] font-semibold text-ink-100">{info.title ?? info.file}</div>
                <div className="font-mono text-[11px] text-ink-400">
                  {trx('{0} · {1} записей · {2} полей', info.file, info.total.toLocaleString(LOCALE), info.columns.length)}
                </div>
              </div>
              <div className="relative min-w-[180px] flex-1">
                <Search size={14} className="pointer-events-none absolute top-2 left-2.5 text-ink-400" />
                <input
                  value={queryText}
                  onChange={(e) => setQueryText(e.target.value)}
                  placeholder={tr('Поиск: текст · поле=значение · поле:текст · поле>число')}
                  className="h-8 w-full rounded-md bg-ink-800 pr-2 pl-8 text-[13px] ring-1 ring-ink-600 outline-none placeholder:text-ink-500 focus:ring-gold-600"
                />
              </div>
              <label className="flex cursor-pointer items-center gap-1.5 text-xs text-ink-300">
                <input
                  type="checkbox"
                  checked={!!query.changed}
                  onChange={(e) => setQuery((q) => ({ ...q, changed: e.target.checked }))}
                  className="accent-gold-500"
                />
                {tr('только изменённые')}
              </label>
              <Button variant="ghost" disabled={sel === null} onClick={() => void dup()} title={tr('Дублировать строку (Ctrl+D) — новый предмет/скилл на основе выбранного')}>
                <CopyPlus size={14} />{' '}{tr('Копия')}
              </Button>
              <Button variant="ghost" disabled={sel === null} onClick={() => void del()} title={tr('Удалить строку (Delete)')}>
                <Trash2 size={14} />{' '}{tr('Удалить')}
              </Button>
              {info.dirty && (
                <Button variant="ghost" onClick={() => void discard()} title={tr('Выбросить все несохранённые правки этого файла')}>
                  <RotateCcw size={14} />{' '}{tr('Сбросить')}
                </Button>
              )}
              <Button
                variant="primary"
                disabled={!info.dirty || saving || props.clientRunning || info.stale}
                onClick={() => void save()}
                title={props.clientRunning ? tr('Клиент L2 запущен — закройте его') : tr('Собрать dat, проверить чтением и записать в клиент (Ctrl+S)')}
              >
                {saving ? <Loader2 size={14} className="animate-spin" /> : <Save size={14} />}{' '}{tr('Записать в клиент')}
              </Button>
            </header>
            {(info.dirty || info.stale) && (
              <div className={`flex items-center gap-3 px-3 py-1.5 text-xs ${info.stale ? 'bg-red-500/10 text-red-300' : 'bg-gold-900/40 text-gold-200'}`}>
                {info.stale ? (
                  <>
                    <TriangleAlert size={13} />{' '}{tr('Файл на диске изменился после открытия (отмена из журнала или другая программа). Сбросьте черновик.')}
                  </>
                ) : (
                  <>
                    {trx('Черновик: изменено {0} · добавлено {1} · удалено {2}', info.modified, info.added, info.deleted)}
                    <span className="text-gold-300/70">{tr('— в клиент ещё не записано')}</span>
                  </>
                )}
              </div>
            )}
            <div className="flex min-h-0 flex-1">
              <DatTable
                key={info.file}
                file={info.file}
                columns={info.columns}
                query={query}
                version={version}
                sel={sel}
                onSel={setSel}
                onSort={(col) =>
                  setQuery((q) => (q.sort !== col ? { ...q, sort: col, desc: false } : q.desc ? { ...q, sort: undefined, desc: false } : { ...q, desc: true }))
                }
                onSet={(row, field, value) => void applyOps([{ op: 'set', row, field, value }])}
                onDup={() => void dup()}
                onDel={() => void del()}
              />
              {sel !== null && (
                <RowInspector
                  file={info.file}
                  columns={info.columns}
                  i={sel}
                  version={version}
                  onSet={(field, value) => void applyOps([{ op: 'set', row: sel, field, value }])}
                  onOpenTexture={props.onOpenTexture}
                />
              )}
            </div>
          </>
        ) : null}
      </section>
    </div>
  )
}

// ------------------------------------------------------------------ table

function DatTable(props: {
  file: string
  columns: string[]
  query: DatQuery
  version: number
  sel: number | null
  onSel: (i: number) => void
  onSort: (col: string) => void
  onSet: (row: number, field: string, value: string) => void
  onDup: () => void
  onDel: () => void
}) {
  const { file, columns, query, version } = props
  const scroller = useRef<HTMLDivElement>(null)
  const [scrollTop, setScrollTop] = useState(0)
  const [height, setHeight] = useState(600)
  const [total, setTotal] = useState(0)
  const [pages, setPages] = useState<Map<number, DatRow[]>>(new Map())
  const [widths, setWidths] = useState<number[] | null>(null)
  const [editing, setEditing] = useState<{ row: number; col: number } | null>(null)
  const inflight = useRef(new Set<number>())
  const gen = useRef(0)
  const queryKey = JSON.stringify(query)

  // reset on query / data change
  useEffect(() => {
    gen.current++
    inflight.current.clear()
    setPages(new Map())
    setTotal(0)
  }, [file, queryKey, version])

  useEffect(() => {
    if (scroller.current) scroller.current.scrollTop = 0
    setScrollTop(0)
  }, [file, queryKey])

  useEffect(() => {
    const el = scroller.current
    if (!el) return
    const ro = new ResizeObserver(() => el.clientHeight > 0 && setHeight(el.clientHeight))
    ro.observe(el)
    setHeight(el.clientHeight)
    return () => ro.disconnect()
  }, [])

  const first = Math.max(0, Math.floor(scrollTop / ROW_H) - 5)
  const last = Math.floor((scrollTop + height) / ROW_H) + 5

  // fetch the pages the viewport needs
  useEffect(() => {
    const need = new Set<number>([Math.floor(first / PAGE), Math.floor(last / PAGE)])
    for (const p of need) {
      if (pages.has(p) || inflight.current.has(p)) continue
      if (p > 0 && total > 0 && p * PAGE >= total) continue
      inflight.current.add(p)
      const g = gen.current
      api
        .datRows(file, query, p * PAGE, PAGE)
        .then((r) => {
          if (g !== gen.current) return
          setTotal(r.total)
          setPages((m) => new Map(m).set(p, r.rows))
          if (p === 0 && !widths) setWidths(guessWidths(columns, r.rows))
        })
        .catch(() => {})
        .finally(() => inflight.current.delete(p))
    }
  }, [first, last, pages, total, file, query, columns, widths])

  const rowAt = (pos: number): DatRow | undefined => pages.get(Math.floor(pos / PAGE))?.[pos % PAGE]
  const w = widths ?? columns.map(() => 120)
  const fullW = IDX_W + w.reduce((a, b) => a + b, 0)

  // keyboard navigation inside the table
  const posOfSel = useMemo(() => {
    if (props.sel === null) return -1
    for (const [p, rows] of pages) {
      const k = rows.findIndex((r) => r.i === props.sel)
      if (k >= 0) return p * PAGE + k
    }
    return -1
  }, [pages, props.sel])

  const onKeyDown = (e: RKeyboardEvent) => {
    if (editing) return
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault()
      const next = Math.max(0, Math.min(total - 1, (posOfSel < 0 ? -1 : posOfSel) + (e.key === 'ArrowDown' ? 1 : -1)))
      const r = rowAt(next)
      if (r) {
        props.onSel(r.i)
        const el = scroller.current
        if (el) {
          const top = next * ROW_H
          if (top < el.scrollTop + ROW_H) el.scrollTop = top - ROW_H
          else if (top + ROW_H > el.scrollTop + el.clientHeight) el.scrollTop = top + 2 * ROW_H - el.clientHeight
        }
      }
    } else if (e.key === 'Delete') {
      e.preventDefault()
      props.onDel()
    } else if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'd') {
      e.preventDefault()
      props.onDup()
    }
  }

  const rows: ReactNode[] = []
  for (let pos = first; pos <= Math.min(last, total - 1); pos++) {
    const r = rowAt(pos)
    const selected = r && r.i === props.sel
    rows.push(
      <div
        key={pos}
        onClick={() => r && props.onSel(r.i)}
        className={`absolute left-0 flex border-b border-ink-800 text-[12.5px] ${selected ? 'bg-gold-900/70 shadow-[inset_3px_0_0_var(--color-gold-500)]' : pos % 2 ? 'bg-ink-900/40' : ''} ${
          r ? 'hover:bg-ink-800' : ''
        }`}
        style={{ top: pos * ROW_H + ROW_H, height: ROW_H, width: fullW }}
      >
        <div className="sticky left-0 z-[1] flex shrink-0 items-center justify-end gap-1 border-r border-ink-700 bg-ink-900 pr-2 font-mono text-[11px] text-ink-400" style={{ width: IDX_W }}>
          {r ? (r.orig < 0 ? <span className="text-emerald-300">{tr('нов')}</span> : r.orig + 1) : ''}
        </div>
        {r
          ? columns.map((c, ci) => {
              const v = r.vals[ci] ?? null
              const changed = r.changed.includes(ci)
              const isEd = editing && editing.row === r.i && editing.col === ci
              return (
                <div
                  key={c}
                  onDoubleClick={() => v !== null && setEditing({ row: r.i, col: ci })}
                  title={v ?? tr('нет этого поля в записи')}
                  className={`flex shrink-0 items-center overflow-hidden border-r border-ink-800 px-2 ${changed ? 'bg-gold-500/15 text-gold-200' : ''} ${
                    v === null ? 'bg-ink-950/60' : ''
                  }`}
                  style={{ width: w[ci] }}
                >
                  {isEd && v !== null ? (
                    <CellEditor
                      value={v}
                      onDone={(nv) => {
                        setEditing(null)
                        if (nv !== null && nv !== v) props.onSet(r.i, c, nv)
                      }}
                    />
                  ) : (
                    <Cell v={v} />
                  )}
                </div>
              )
            })
          : <div className="px-2 text-ink-500">…</div>}
      </div>,
    )
  }

  return (
    <div ref={scroller} tabIndex={0} onKeyDown={onKeyDown} onScroll={(e) => setScrollTop(e.currentTarget.scrollTop)} className="relative min-w-0 flex-1 overflow-auto outline-none">
      <div style={{ height: (total + 1) * ROW_H, width: fullW }} className="relative">
        {/* header */}
        <div className="sticky top-0 z-[2] flex border-b border-ink-600 bg-ink-850 text-[11.5px] font-medium text-ink-300" style={{ height: ROW_H, width: fullW }}>
          <div className="sticky left-0 z-[3] flex shrink-0 items-center justify-end border-r border-ink-700 bg-ink-850 pr-2 font-mono text-[10.5px] text-ink-500" style={{ width: IDX_W }}>
            {total.toLocaleString(LOCALE)}
          </div>
          {columns.map((c, ci) => (
            <button
              key={c}
              onClick={() => props.onSort(c)}
              className="flex shrink-0 items-center gap-1 overflow-hidden border-r border-ink-700 px-2 text-left hover:bg-ink-700 hover:text-ink-100"
              style={{ width: w[ci] }}
              title={tr('{0} — сортировать', c)}
            >
              <span className="truncate">{c}</span>
              {query.sort === c && (query.desc ? <ArrowDown size={11} className="text-gold-400" /> : <ArrowUp size={11} className="text-gold-400" />)}
            </button>
          ))}
        </div>
        {rows}
      </div>
      {total === 0 && pages.size > 0 && <div className="absolute inset-x-0 top-16 text-center text-sm text-ink-400">{tr('Ничего не найдено')}</div>}
    </div>
  )
}

function Cell({ v }: { v: string | null }) {
  if (v === null) return <span className="text-ink-600">·</span>
  if (isStr(v)) {
    const s = v.slice(1, -1)
    return s ? <span className="truncate">{s}</span> : <span className="text-ink-600">—</span>
  }
  if (isList(v)) return <span className="truncate font-mono text-[11.5px] text-ink-300">{v === '{}' ? '{ }' : v}</span>
  return <span className="truncate font-mono text-[12px] text-sky-200">{v}</span>
}

function CellEditor({ value, onDone }: { value: string; onDone: (v: string | null) => void }) {
  const str = isStr(value)
  const [t, setT] = useState(str ? value.slice(1, -1) : value)
  const done = useRef(false)
  const finish = (ok: boolean) => {
    if (done.current) return
    done.current = true
    onDone(ok ? (str ? `[${t}]` : t) : null)
  }
  return (
    <input title={tr('Enter — готово, Esc — вернуть как было')}
      autoFocus
      value={t}
      onChange={(e) => setT(e.target.value)}
      onFocus={(e) => e.currentTarget.select()}
      onBlur={() => finish(true)}
      onKeyDown={(e) => {
        e.stopPropagation()
        if (e.key === 'Enter') finish(true)
        if (e.key === 'Escape') finish(false)
      }}
      className="h-6 w-full rounded bg-ink-950 px-1 text-[12.5px] text-ink-100 ring-1 ring-gold-500 outline-none"
    />
  )
}

function guessWidths(columns: string[], rows: DatRow[]): number[] {
  return columns.map((c, ci) => {
    let len = c.length
    for (const r of rows.slice(0, 120)) {
      const v = r.vals[ci]
      if (v) len = Math.max(len, inner(v).length)
    }
    return Math.max(56, Math.min(340, Math.round(len * 7.2 + 18)))
  })
}

// ------------------------------------------------------------------ inspector

const REF = /\[([A-Za-z0-9_]+\.[A-Za-z0-9_.]+)\]/g

function RowInspector(props: {
  file: string
  columns: string[]
  i: number
  version: number
  onSet: (field: string, value: string) => void
  onOpenTexture: (hit: TexHit) => void
}) {
  const [row, setRow] = useState<DatRowFull | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [filter, setFilter] = useState('')

  useEffect(() => {
    let alive = true
    api
      .datRow(props.file, props.i)
      .then((r) => {
        if (!alive) return
        setRow(r)
        setErr(null)
      })
      .catch((e: unknown) => alive && setErr(errText(e)))
    return () => {
      alive = false
    }
  }, [props.file, props.i, props.version])

  const refs = useMemo(() => {
    if (!row) return []
    const out: { field: string; ref: string }[] = []
    for (const c of row.order) {
      const name = props.columns[c] ?? ''
      const v = row.vals[c]
      if (!v || !/icon|tex/i.test(name)) continue
      for (const m of v.matchAll(REF)) if (m[1]) out.push({ field: name, ref: m[1] })
    }
    return out.slice(0, 12)
  }, [row, props.columns])

  if (err) return <aside className="w-[360px] shrink-0 border-l border-ink-700 p-3 text-xs text-red-300">{err}</aside>
  if (!row) return <aside className="w-[360px] shrink-0 border-l border-ink-700" />

  const f = filter.trim().toLowerCase()
  return (
    <aside className="flex w-[360px] shrink-0 flex-col border-l border-ink-700 bg-ink-900/50">
      <div className="flex items-center gap-2 border-b border-ink-700 px-3 py-2">
        <div className="text-[13px] font-semibold text-ink-100">{trx('Запись {0}', row.orig < 0 ? tr('(новая)') : `#${row.orig + 1}`)}</div>
        {row.orig < 0 && <Badge tone="green">{tr('новая')}</Badge>}
        {row.changed.length > 0 && <Badge tone="gold">{trx('изменено полей: {0}', row.changed.length)}</Badge>}
      </div>
      {refs.length > 0 && (
        <div className="flex flex-wrap gap-2 border-b border-ink-700 p-3">
          {refs.map((r, k) => (
            <TexRef key={`${r.ref}-${k}`} refName={r.ref} field={r.field} onOpen={props.onOpenTexture} />
          ))}
        </div>
      )}
      <div className="p-2">
        <input
          value={filter}
          onChange={(e) => setFilter(e.target.value)}
          placeholder={tr('Найти поле…')}
          className="h-7 w-full rounded-md bg-ink-800 px-2 text-xs ring-1 ring-ink-600 outline-none placeholder:text-ink-500 focus:ring-gold-600"
        />
      </div>
      <div className="flex-1 space-y-1.5 overflow-y-auto px-3 pb-4">
        {row.order.map((c) => {
          const name = props.columns[c] ?? `#${c}`
          if (f && !name.toLowerCase().includes(f)) return null
          const v = row.vals[c] ?? ''
          return <FieldEditor key={`${props.i}-${c}-${v}`} name={name} value={v} changed={row.changed.includes(c)} onSet={(nv) => props.onSet(name, nv)} />
        })}
      </div>
      <div className="border-t border-ink-700 px-3 py-2 text-[11px] leading-relaxed text-ink-400">
        <Kbd>Enter</Kbd>{' '}{trx('применить · {0} отменить · строки без {1}, списки — как есть', <Kbd>Esc</Kbd>, <code>[ ]</code>)}{' '}<code>{'{a;b}'}</code>
      </div>
    </aside>
  )
}

function FieldEditor({ name, value, changed, onSet }: { name: string; value: string; changed: boolean; onSet: (v: string) => void }) {
  const str = isStr(value)
  const shown = str ? value.slice(1, -1) : value
  const [t, setT] = useState(shown)
  const dirty = t !== shown
  const commit = () => {
    if (!dirty) return
    onSet(str ? `[${t}]` : t)
  }
  const long = shown.length > 48
  const cls = `w-full rounded bg-ink-800 px-2 py-1 text-[12.5px] ring-1 outline-none focus:ring-gold-600 ${
    changed ? 'text-gold-200 ring-gold-700' : dirty ? 'ring-sky-600' : 'ring-ink-600'
  } ${!str ? 'font-mono' : ''}`
  return (
    <label className="block">
      <div className="mb-0.5 flex items-center gap-1.5 text-[11px] text-ink-400">
        <span className="font-mono">{name}</span>
        {str && <span className="text-ink-500">{tr('строка')}</span>}
        {isList(value) && <span className="text-ink-500">{tr('список')}</span>}
        {changed && <span className="text-gold-400">{tr('изменено')}</span>}
      </div>
      {long ? (
        <textarea
          value={t}
          rows={Math.min(6, Math.ceil(shown.length / 44))}
          onChange={(e) => setT(e.target.value.replace(/[\t\r\n]/g, ' '))}
          onBlur={commit}
          onKeyDown={(e) => {
            if (e.key === 'Enter') {
              e.preventDefault()
              commit()
            }
            if (e.key === 'Escape') setT(shown)
          }}
          className={`${cls} resize-none`}
        />
      ) : (
        <input
          value={t}
          onChange={(e) => setT(e.target.value)}
          onBlur={commit}
          onKeyDown={(e) => {
            if (e.key === 'Enter') commit()
            if (e.key === 'Escape') setT(shown)
          }}
          className={cls}
        />
      )}
    </label>
  )
}

function TexRef({ refName, field, onOpen }: { refName: string; field: string; onOpen: (hit: TexHit) => void }) {
  const [hit, setHit] = useState<TexHit | null | undefined>(undefined)
  useEffect(() => {
    let alive = true
    api
      .resolveTex(refName)
      .then((h) => alive && setHit(h))
      .catch(() => alive && setHit(null))
    return () => {
      alive = false
    }
  }, [refName])
  return (
    <button
      onClick={() => hit && onOpen(hit)}
      disabled={!hit}
      title={`${field}: ${refName}${hit ? tr(' — {0}×{1} {2}, открыть в «Текстурах»', hit.w, hit.h, hit.format) : hit === null ? tr(' — не найдена в клиенте') : ''}`}
      className="checker grid size-12 place-items-center overflow-hidden rounded ring-1 ring-ink-600 hover:ring-gold-500"
    >
      {hit ? (
        <img src={thumbUrl(hit.pkg, hit.name, hit.version)} className="max-h-full max-w-full" alt="" />
      ) : hit === null ? (
        <span className="text-[9px] text-red-300">{tr('нет')}</span>
      ) : (
        <Loader2 size={12} className="animate-spin text-ink-400" />
      )}
    </button>
  )
}
