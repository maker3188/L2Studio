// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState, type ReactNode } from 'react'
import { CopyPlus, Loader2, Plus, Save, X } from 'lucide-react'
import { api, ApiError, type HistoryEntry, type ItemCard, type ItemSaved, type ItemUpdate } from '../api'
import { Button } from '../ui'
import { tr, trx } from '../i18n'
import { useDirty, useSaveKey } from '../nav/nav'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))

/** Undo the entries of one operation, newest first. */
export async function undoAll(history: HistoryEntry[]) {
  for (const h of [...history].reverse()) await api.undo(h.id)
}

/** Dat text fields cannot hold tabs or line breaks. */
const oneLine = (s: string) => s.replace(/[\t\r\n]+/g, ' ')

interface Pair {
  key: number
  k: string
  v: string
  orig: string | null
  removed: boolean
}

let pairSeq = 0
const toPairs = (list: [string, string][]): Pair[] => list.map(([k, v]) => ({ key: ++pairSeq, k, v, orig: v, removed: false }))

function diff(pairs: Pair[]): Record<string, string | null> | undefined {
  const out: Record<string, string | null> = {}
  for (const p of pairs) {
    const k = p.k.trim()
    if (!k) continue
    if (p.removed) {
      if (p.orig !== null) out[k] = null
    } else if (p.v.trim() !== p.orig) out[k] = p.v.trim()
  }
  return Object.keys(out).length ? out : undefined
}

// ------------------------------------------------------------------ edit

export function ItemEditPanel(props: { card: ItemCard; onSaved: (r: ItemSaved) => void; onCancel: () => void }) {
  const { card } = props
  const cli = card.cli
  const srv = card.srv
  const [cName, setCName] = useState(cli?.name ?? '')
  const [cAdd, setCAdd] = useState(cli?.add ?? '')
  const [cDesc, setCDesc] = useState(cli?.desc ?? '')
  const [sName, setSName] = useState(srv?.name ?? '')
  const [sets, setSets] = useState<Pair[]>(() => toPairs(srv?.sets ?? []))
  const [stats, setStats] = useState<Pair[]>(() => toPairs(srv?.stats ?? []))
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)

  const body: ItemUpdate = {}
  if (cli && cli.nameRow >= 0) {
    const c: NonNullable<ItemUpdate['client']> = {}
    if (cName !== (cli.name ?? '')) c.name = cName
    if (cAdd !== (cli.add ?? '')) c.add = cAdd
    if (cDesc !== (cli.desc ?? '')) c.desc = cDesc
    if (Object.keys(c).length) body.client = c
  }
  if (srv) {
    const s: NonNullable<ItemUpdate['server']> = {}
    if (sName.trim() && sName.trim() !== srv.name) s.name = sName.trim()
    const ds = diff(sets)
    const dt = diff(stats)
    if (ds) s.sets = ds
    if (dt) s.stats = dt
    if (Object.keys(s).length) body.server = s
  }
  const dirty = !!(body.client || body.server)
  useDirty(dirty)
  const badStat = stats.some((p) => !p.removed && p.k.trim() && !/^-?\d+(\.\d+)?$/.test(p.v.trim()))

  const save = async () => {
    setBusy(true)
    setErr(null)
    try {
      props.onSaved(await api.itemUpdate(card.id, body))
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }
  useSaveKey(() => {
    if (dirty && !busy && !badStat) void save()
  })

  return (
    <div className="space-y-4 p-5">
      <div className="rounded-lg bg-sky-500/10 px-3 py-2 text-[12px] leading-relaxed text-sky-200 ring-1 ring-sky-500/20">
        {trx('Клиентская часть пишется в itemname-e.dat (игра должна быть закрыта), серверная — в {0} с резервной копией. Остальной текст XML-файла не меняется. Всё отменяется из «Журнала».', srv?.file ?? 'XML')}
      </div>
      <div className="grid gap-4 @5xl:grid-cols-2">
        <Box title={tr('Клиент · itemname-e.dat')}>
          {cli && cli.nameRow >= 0 ? (
            <>
              <Field label={tr('Название')}>
                <Input value={cName} onChange={setCName} />
              </Field>
              <Field label={tr('Доп. название')} hint={tr('например, заточка SA: «Focus»')}>
                <Input value={cAdd} onChange={setCAdd} />
              </Field>
              <Field label={tr('Описание')} hint={tr('одной строкой — переносы в dat недопустимы')}>
                <textarea
                  value={cDesc}
                  onChange={(e) => setCDesc(oneLine(e.target.value))}
                  onKeyDown={(e) => e.key === 'Enter' && e.preventDefault()}
                  rows={4}
                  className="w-full resize-y rounded-md bg-ink-800 px-2 py-1.5 text-[12.5px] leading-relaxed ring-1 ring-ink-600 outline-none focus:ring-gold-600"
                />
              </Field>
            </>
          ) : (
            <div className="text-xs text-ink-400">{tr('В itemname-e.dat этого предмета нет — правка клиента недоступна. Создайте его «на основе» другого.')}</div>
          )}
        </Box>
        <Box title={tr('Сервер · {0}', srv?.file ?? '—')}>
          {srv ? (
            <>
              <Field label={tr('name (атрибут item)')}>
                <Input value={sName} onChange={setSName} />
              </Field>
              <PairEditor title="set" pairs={sets} onChange={setSets} />
              <PairEditor title="stats" pairs={stats} onChange={setStats} numeric />
            </>
          ) : (
            <div className="text-xs text-ink-400">{tr('На сервере этого предмета нет.')}</div>
          )}
        </Box>
      </div>
      {err && <div className="rounded-md bg-red-500/10 px-3 py-2 text-[12.5px] text-red-300">{err}</div>}
      <div className="flex items-center gap-2">
        <Button title={tr('Записать в файл (Ctrl+S). Отменить можно в «Журнале»')} variant="primary" disabled={!dirty || busy || badStat} onClick={save}>
          {busy ? <Loader2 size={14} className="animate-spin" /> : <Save size={14} />}{' '}{tr('Сохранить')}
        </Button>
        <Button title={tr('Закрыть, ничего не записывая')} variant="ghost" onClick={props.onCancel} disabled={busy}>
          {tr('Отмена')}
        </Button>
        <span className="text-[11.5px] text-ink-400">
          {badStat ? tr('stat: нужно число') : dirty ? tr('Изменится: {0}', [body.client && tr('клиент'), body.server && tr('сервер')].filter(Boolean).join(' + ')) : tr('Изменений нет')}
        </span>
      </div>
    </div>
  )
}

function PairEditor({ title, pairs, onChange, numeric }: { title: string; pairs: Pair[]; onChange: (p: Pair[]) => void; numeric?: boolean }) {
  const upd = (key: number, patch: Partial<Pair>) => onChange(pairs.map((p) => (p.key === key ? { ...p, ...patch } : p)))
  return (
    <div className="mt-3">
      <div className="mb-1 flex items-center justify-between">
        <span className="text-[11px] font-semibold tracking-wider text-ink-400 uppercase">{title}</span>
        <button
          onClick={() => onChange([...pairs, { key: ++pairSeq, k: '', v: '', orig: null, removed: false }])}
          className="inline-flex items-center gap-1 text-[11.5px] text-gold-300 hover:text-gold-200"
        >
          <Plus size={12} />{' '}{tr('добавить')}
        </button>
      </div>
      <div className="space-y-1">
        {pairs.map((p) => {
          const changed = p.removed || p.orig === null || p.v.trim() !== p.orig
          const bad = numeric && !p.removed && p.k.trim() !== '' && !/^-?\d+(\.\d+)?$/.test(p.v.trim())
          return (
            <div key={p.key} className={`flex items-center gap-1.5 ${p.removed ? 'opacity-40' : ''}`}>
              {p.orig === null ? (
                <input
                  value={p.k}
                  onChange={(e) => upd(p.key, { k: e.target.value.replace(/[^\w]/g, '') })}
                  placeholder={tr('имя')}
                  className="h-7 w-36 rounded bg-ink-800 px-2 font-mono text-[11.5px] ring-1 ring-gold-700 outline-none"
                />
              ) : (
                <span className={`w-36 shrink-0 truncate font-mono text-[11.5px] ${changed ? 'text-gold-300' : 'text-ink-400'}`} title={p.k}>
                  {p.k}
                </span>
              )}
              <input title={tr('Значение параметра. Пустое поле не удаляет строку: для этого есть корзина справа')}
                value={p.v}
                disabled={p.removed}
                onChange={(e) => upd(p.key, { v: e.target.value })}
                className={`h-7 min-w-0 flex-1 rounded bg-ink-800 px-2 font-mono text-[11.5px] ring-1 outline-none focus:ring-gold-600 ${
                  bad ? 'ring-red-500' : changed ? 'ring-gold-700' : 'ring-ink-700'
                } ${p.removed ? 'line-through' : ''}`}
              />
              <button
                title={p.removed ? tr('Вернуть') : p.orig === null ? tr('Убрать') : tr('Удалить из XML')}
                onClick={() => (p.orig === null ? onChange(pairs.filter((x) => x.key !== p.key)) : upd(p.key, { removed: !p.removed }))}
                className="grid size-7 shrink-0 place-items-center rounded text-ink-400 hover:bg-ink-700 hover:text-red-300"
              >
                <X size={13} />
              </button>
            </div>
          )
        })}
      </div>
    </div>
  )
}

// ------------------------------------------------------------------ create

export function CreateItemDialog(props: { source: ItemCard; onCreated: (r: ItemSaved) => void; onClose: () => void }) {
  const src = props.source
  const [id, setId] = useState('')
  const [name, setName] = useState(src.name ? tr('{0} (копия)', src.name) : '')
  const [add, setAdd] = useState(src.cli?.add ?? '')
  const [desc, setDesc] = useState(src.cli?.desc ?? '')
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)

  useEffect(() => {
    api
      .itemFreeId()
      .then((r) => setId((v) => v || String(r.id)))
      .catch((e: unknown) => setErr(errText(e)))
  }, [])

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && !busy && props.onClose()
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [busy, props])

  const idNum = /^\d+$/.test(id) ? Number(id) : -1
  const ok = idNum > 0 && name.trim() !== '' && !busy

  const create = async () => {
    setBusy(true)
    setErr(null)
    try {
      props.onCreated(await api.itemCreate({ source: src.id, id: idNum, name: name.trim(), add, desc }))
    } catch (e) {
      setErr(errText(e))
      setBusy(false)
    }
  }

  return (
    <div className="fixed inset-0 z-40 grid place-items-center bg-black/60 p-4" onMouseDown={(e) => e.target === e.currentTarget && !busy && props.onClose()}>
      <div className="anim-in w-[560px] max-w-full rounded-xl bg-ink-900 p-5 shadow-2xl ring-1 ring-ink-600">
        <div className="mb-1 flex items-center gap-2 text-[15px] font-semibold text-ink-100">
          <CopyPlus size={17} className="text-gold-400" />{' '}{trx('Новый предмет на основе «{0}» ({1})', src.name, src.id)}
        </div>
        <p className="mb-4 text-[12px] leading-relaxed text-ink-400">
          {trx('Одной операцией: XML-копия в {0} (статы, тип, иконка как у образца), строка в itemname-e.dat и строка графики в {1}. Если что-то не запишется — откатится всё. Игра должна быть закрыта.', <span className="font-mono text-ink-300">stats/items/custom/l2studio.xml</span>, src.cli?.grpFile ?? 'grp')}
        </p>
        <div className="space-y-3">
          <Field label={tr('Новый id')} hint={tr('предложен первый свободный после максимального')}>
            <Input value={id} onChange={(v) => setId(v.replace(/\D/g, ''))} mono />
          </Field>
          <Field label={tr('Название')}>
            <Input value={name} onChange={setName} autoFocus />
          </Field>
          <Field label={tr('Доп. название')}>
            <Input value={add} onChange={setAdd} />
          </Field>
          <Field label={tr('Описание')}>
            <textarea
              value={desc}
              onChange={(e) => setDesc(oneLine(e.target.value))}
              onKeyDown={(e) => e.key === 'Enter' && e.preventDefault()}
              rows={3}
              className="w-full resize-y rounded-md bg-ink-800 px-2 py-1.5 text-[12.5px] ring-1 ring-ink-600 outline-none focus:ring-gold-600"
            />
          </Field>
        </div>
        {err && <div className="mt-3 rounded-md bg-red-500/10 px-3 py-2 text-[12.5px] text-red-300">{err}</div>}
        <div className="mt-4 flex justify-end gap-2">
          <Button title={tr('Закрыть, ничего не записывая')} variant="ghost" onClick={props.onClose} disabled={busy}>
            {tr('Отмена')}
          </Button>
          <Button title={tr('Записать новый предмет на сервер и в клиент. Отменить можно в «Журнале»')} variant="primary" onClick={create} disabled={!ok}>
            {busy ? <Loader2 size={14} className="animate-spin" /> : <CopyPlus size={14} />}{' '}{tr('Создать')}
          </Button>
        </div>
      </div>
    </div>
  )
}

// ------------------------------------------------------------------ bits

function Box({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div className="rounded-lg bg-ink-900/60 p-4 ring-1 ring-ink-700">
      <div className="mb-3 truncate text-[12px] font-semibold tracking-wider text-ink-300 uppercase">{title}</div>
      <div className="space-y-2.5">{children}</div>
    </div>
  )
}

function Field({ label, hint, children }: { label: string; hint?: string; children: ReactNode }) {
  return (
    <label className="block">
      <div className="mb-1 flex items-baseline gap-2 text-[12px] text-ink-300">
        {label}
        {hint && <span className="text-[11px] text-ink-500">{hint}</span>}
      </div>
      {children}
    </label>
  )
}

function Input({ value, onChange, mono, autoFocus }: { value: string; onChange: (v: string) => void; mono?: boolean; autoFocus?: boolean }) {
  return (
    <input
      value={value}
      autoFocus={autoFocus}
      onChange={(e) => onChange(oneLine(e.target.value))}
      className={`h-8 w-full rounded-md bg-ink-800 px-2 text-[13px] ring-1 ring-ink-600 outline-none focus:ring-gold-600 ${mono ? 'font-mono' : ''}`}
    />
  )
}
