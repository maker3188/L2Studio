// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { AlertTriangle, Info, Loader2, Plus, Shield, Trash2, X, XCircle } from 'lucide-react'
import {
  api,
  ApiError,
  type ArmorIssue,
  type ArmorPart,
  type ArmorSetBody,
  type ArmorSetFull,
  type ArmorSetRow,
  type ArmorSkillKind,
  type ArmorStat,
} from '../api'
import { Badge, Button, Empty, Seg, useToast } from '../ui'
import { TexIcon } from '../TexIcon'
import { ApplyLive } from '../server/ApplyLive'
import { tr, trx } from '../i18n'
import { useDirty, useTab, useTabPlace, useReload } from '../nav/nav'
import type { Place } from '../nav/model'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const PARTS: { k: ArmorPart; ru: string }[] = [
  { k: 'chest', ru: tr('Кираса (ровно одна)') },
  { k: 'legs', ru: tr('Штаны') },
  { k: 'head', ru: tr('Шлем') },
  { k: 'gloves', ru: tr('Перчатки') },
  { k: 'feet', ru: tr('Сапоги') },
  { k: 'shield', ru: tr('Щит') },
]
const SKILLS: { k: ArmorSkillKind; ru: string; hint: string }[] = [
  { k: 'skill', ru: tr('Бонус за полный сет'), hint: tr('включается, когда надеты все части') },
  { k: 'shield_skill', ru: tr('Бонус за щит'), hint: tr('полный сет + щит из списка') },
  { k: 'enchant6skill', ru: tr('Бонус за +6'), hint: tr('все части сета заточены на +6 и выше') },
]
const STATS: ArmorStat[] = ['str', 'dex', 'con', 'int', 'wit', 'men']
const inp = 'h-8 rounded-md bg-ink-900 px-2 text-[13px] text-ink-100 ring-1 ring-ink-700 focus:outline-none focus:ring-gold-500'

type Item = { id: number; name: string | null; icon: string | null }
type Sk = { id: number; level: number; name: string | null }
interface Draft {
  idAttr: string
  parts: Record<ArmorPart, Item[]>
  skills: Record<ArmorSkillKind, Sk[]>
  stats: Record<ArmorStat, string>
}

const emptyDraft = (): Draft => ({
  idAttr: '',
  parts: { chest: [], legs: [], head: [], gloves: [], feet: [], shield: [] },
  skills: { skill: [], shield_skill: [], enchant6skill: [] },
  stats: { str: '0', dex: '0', con: '0', int: '0', wit: '0', men: '0' },
})

function IssueLine({ i }: { i: ArmorIssue }) {
  const cls = i.sev === 'error' ? 'text-red-300' : i.sev === 'warn' ? 'text-amber-300' : 'text-ink-400'
  return (
    <div className={`flex items-start gap-1.5 text-[12px] ${cls}`}>
      {i.sev === 'error' ? <XCircle size={13} className="mt-0.5 shrink-0" /> : i.sev === 'warn' ? <AlertTriangle size={13} className="mt-0.5 shrink-0" /> : <Info size={13} className="mt-0.5 shrink-0" />}
      {i.text}
    </div>
  )
}

const setAt = (j: Place) => (j.path !== undefined ? { file: j.path, ord: Number(j.name ?? 0) } : null)

/** armor sets — list with checks, edit one set, create, delete. */
export function ArmorSetsView(props: { jump: Place & { token: number }; onOpenItem: (id: number) => void; onOpenSkill: (id: number) => void }) {
  const [text, setText] = useState(props.jump.q ?? '')
  const [q, setQ] = useState(props.jump.q ?? '')
  const [problems, setProblems] = useState(false)
  const [list, setList] = useState<{ total: number; withErrors: number; withWarnings: number; rows: ArmorSetRow[] } | null>(null)
  const [sel, setSel] = useState<{ file: string; ord: number } | 'new' | null>(setAt(props.jump))
  const [rev, setRev] = useState(0)
  const [err, setErr] = useState<string | null>(null)

  useEffect(() => {
    const h = window.setTimeout(() => setQ(text.trim()), 250)
    return () => window.clearTimeout(h)
  }, [text])
  useEffect(() => {
    setErr(null)
    api
      .armorSets(q, problems)
      .then(setList)
      .catch((e: unknown) => setErr(errText(e)))
  }, [q, problems, rev])

  useEffect(() => {
    if (props.jump.q !== undefined) setText(props.jump.q)
    if (props.jump.path !== undefined || props.jump.q === undefined) setSel(setAt(props.jump))
  }, [props.jump])
  const tab = useTab()
  useReload(() => setRev((r) => r + 1))

  const isSel = (r: ArmorSetRow) => sel !== null && sel !== 'new' && sel.file === r.file && sel.ord === r.ordinal

  return (
    <div className="flex h-full">
      <div className="side-list flex w-[340px] shrink-0 flex-col border-r border-ink-700">
        <div className="space-y-2 border-b border-ink-700 p-3">
          <input value={text} onChange={(e) => setText(e.target.value)} placeholder={tr('имя кирасы, id предмета или файл')} className={`${inp} w-full`} />
          <div className="flex items-center justify-between gap-2">
            <Seg<'all' | 'bad'>
              value={problems ? 'bad' : 'all'}
              onChange={(v) => setProblems(v === 'bad')}
              options={[{ value: 'all', label: tr('Все') }, { value: 'bad', label: tr('С проблемами') }]}
            />
            <Button onClick={() => tab.leave({ mod: 'sets' }, () => setSel('new'))} title={tr('Новый сет в stats/armorsets/studio.xml')}>
              <Plus size={13} />{' '}{tr('Новый')}
            </Button>
          </div>
          {list && (
            <div className="text-[11px] text-ink-400">
              {trx('сетов {0} · с ошибками {1} · с предупреждениями {2}', list.total, list.withErrors, list.withWarnings)}
            </div>
          )}
          {err && <div className="text-[11px] text-red-300">{err}</div>}
        </div>
        <div className="flex-1 overflow-y-auto">
          {!list && <div className="p-3 text-xs text-ink-400">{tr('Загрузка…')}</div>}
          {list?.rows.map((r) => {
            const e = r.issues.some((i) => i.sev === 'error')
            const w = r.issues.some((i) => i.sev === 'warn')
            return (
              <button
                key={r.file + r.ordinal}
                onClick={() => tab.leave({ mod: 'sets', path: r.file, name: String(r.ordinal) }, () => setSel({ file: r.file, ord: r.ordinal }))}
                className={`flex w-full items-center gap-2 border-b border-ink-800 px-3 py-1.5 text-left text-[12.5px] hover:bg-ink-800/60 ${isSel(r) ? 'bg-ink-800' : ''}`}
              >
                <TexIcon refName={r.icon} size={24} />
                <div className="min-w-0 flex-1">
                  <div className="truncate text-ink-100">{r.name ?? (r.chest ? tr('кираса {0}', r.chest) : tr('без кирасы'))}</div>
                  <div className="truncate font-mono text-[10.5px] text-ink-500">
                    {r.file.replace('stats/armorsets/', '')} #{r.ordinal + 1}
                  </div>
                </div>
                {e ? <span className="h-2 w-2 rounded-full bg-red-400" /> : w ? <span className="h-2 w-2 rounded-full bg-amber-400" /> : null}
              </button>
            )
          })}
        </div>
      </div>
      <div className="min-w-0 flex-1 overflow-y-auto">
        {sel === null ? (
          <Empty icon={<Shield size={36} className="text-ink-500" />} title={tr('Сеты брони')}>
            {tr('Слева — все сеты сервера с проверкой. Сервер ищет сет по кирасе: одна кираса в двух сетах, цельный доспех со штанами, несуществующие предметы и скиллы — помечаются.')}
          </Empty>
        ) : (
          <SetEditor
            key={sel === 'new' ? 'new' : `${sel.file}#${sel.ord}#${rev}`}
            sel={sel}
            onOpenItem={props.onOpenItem}
            onOpenSkill={props.onOpenSkill}
            onSaved={(file, ord) => {
              setRev((r) => r + 1)
              setSel(ord < 0 ? null : { file, ord })
            }}
          />
        )}
      </div>
    </div>
  )
}

function SetEditor(props: {
  sel: { file: string; ord: number } | 'new'
  onOpenItem: (id: number) => void
  onOpenSkill: (id: number) => void
  onSaved: (file: string, ord: number) => void
}) {
  const { sel } = props
  const toast = useToast()
  const [full, setFull] = useState<ArmorSetFull | null>(null)
  const [d, setD] = useState<Draft>(emptyDraft)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)
  const [addPart, setAddPart] = useState<Record<string, string>>({})
  const [addSk, setAddSk] = useState<Record<string, string>>({})
  const [addLv, setAddLv] = useState<Record<string, string>>({})

  useEffect(() => {
    if (sel === 'new') return
    api
      .armorSet(sel.file, sel.ord)
      .then((f) => {
        setFull(f)
        const next: Draft = {
          idAttr: f.idAttr ?? '',
          parts: f.parts,
          skills: f.skills,
          stats: Object.fromEntries(STATS.map((k) => [k, String(f.stats[k] ?? 0)])) as Record<ArmorStat, string>,
        }
        setD(next)
        setClean(JSON.stringify(next))
      })
      .catch((e: unknown) => setErr(errText(e)))
  }, [sel])

  // unsaved edits: the draft against what was loaded
  const [clean, setClean] = useState(() => JSON.stringify(emptyDraft))
  useDirty(JSON.stringify(d) !== clean)
  useTabPlace(sel === 'new' ? null : { mod: 'sets', path: sel.file, name: String(sel.ord) }, full ? (full.name ?? tr('кираса {0}', full.chest)) : null)

  if (sel !== 'new' && !full) return err ? <div className="p-5 text-xs text-red-300">{err}</div> : <Empty icon={<Loader2 size={28} className="animate-spin" />} title={tr('Загрузка…')} />

  const addItem = async (p: ArmorPart) => {
    const id = Number(addPart[p])
    if (!Number.isInteger(id) || id <= 0) return
    if (d.parts[p].some((x) => x.id === id)) return
    let name: string | null = null
    let icon: string | null = null
    try {
      const r = await api.npcNames([id], [])
      name = r.items[String(id)]?.name ?? null
      icon = r.items[String(id)]?.icon ?? null
    } catch {
      // name stays unknown
    }
    setD((s) => ({ ...s, parts: { ...s.parts, [p]: p === 'chest' ? [{ id, name, icon }] : [...s.parts[p], { id, name, icon }] } }))
    setAddPart((s) => ({ ...s, [p]: '' }))
  }
  const addSkill = async (k: ArmorSkillKind) => {
    const id = Number(addSk[k])
    const level = Number(addLv[k] || '1')
    if (!Number.isInteger(id) || id <= 0 || !Number.isInteger(level) || level <= 0) return
    let name: string | null = null
    try {
      name = (await api.npcNames([], [id])).skills[String(id)] ?? null
    } catch {
      // name stays unknown
    }
    setD((s) => ({ ...s, skills: { ...s.skills, [k]: [...s.skills[k], { id, level, name }] } }))
    setAddSk((s) => ({ ...s, [k]: '' }))
    setAddLv((s) => ({ ...s, [k]: '' }))
  }

  const body = (): ArmorSetBody => ({
    idAttr: d.idAttr.trim() || undefined,
    expectChest: full?.chest,
    parts: Object.fromEntries(PARTS.map(({ k }) => [k, d.parts[k].map((x) => x.id)])),
    skills: Object.fromEntries(SKILLS.map(({ k }) => [k, d.skills[k].map((x) => ({ id: x.id, level: x.level }))])),
    stats: Object.fromEntries(STATS.map((k) => [k, Number(d.stats[k] || '0')])),
  })

  const save = async () => {
    setBusy(true)
    setErr(null)
    try {
      const r = sel === 'new' ? await api.armorSetCreate(body()) : await api.armorSetUpdate(sel.file, sel.ord, body())
      toast('ok', [tr('Сет сохранён'), ...r.next].join(' · '))
      props.onSaved(r.file, r.ordinal)
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }
  const remove = async () => {
    if (sel === 'new' || !full) return
    if (!window.confirm(tr('Удалить сет «{0}» из {1}? Откат — через «Журнал».', full.name ?? full.chest, sel.file))) return
    setBusy(true)
    try {
      const r = await api.armorSetDelete(sel.file, sel.ord, full.chest)
      toast('ok', [tr('Сет удалён'), ...r.next].join(' · '))
      props.onSaved(r.file, -1)
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="space-y-4 p-5">
      <div className="flex flex-wrap items-center gap-2">
        <div className="text-[18px] font-semibold text-ink-100">{sel === 'new' ? tr('Новый сет') : (full?.name ?? tr('кираса {0}', full?.chest))}</div>
        {sel !== 'new' && <Badge>{sel.file}</Badge>}
        {sel === 'new' && <Badge tone="blue">stats/armorsets/studio.xml</Badge>}
        <label className="ml-2 flex items-center gap-1 text-[12px] text-ink-400" title={tr('Атрибут id у <set> — сервер его не использует, только для порядка')}>
          id <input value={d.idAttr} onChange={(e) => setD((s) => ({ ...s, idAttr: e.target.value }))} className={`${inp} w-20`} />
        </label>
        <div className="ml-auto flex gap-2">
          <ApplyLive kind="armorset" label={tr('В игре')} title={tr('Перезагрузить сеты в запущенном гейме (как //reload sets)')} />
        </div>
      </div>

      {full && full.issues.length > 0 && (
        <div className="space-y-1 rounded-md bg-ink-900/60 p-3 ring-1 ring-ink-700">
          {full.issues.map((i, k) => (
            <IssueLine key={k} i={i} />
          ))}
        </div>
      )}

      <div className="text-[11.5px] text-ink-500">
        {tr('Сет включается, когда надета кираса и по одной вещи из каждого непустого списка ниже. Несколько вещей в одном списке — равноценные варианты (например, Heavy и обычная версия шлема).')}
      </div>

      <div className="grid gap-3 @5xl:grid-cols-2">
        {PARTS.map(({ k, ru }) => (
          <div key={k} className="rounded-md bg-ink-900/50 p-2 ring-1 ring-ink-700">
            <div className="mb-1 text-[11px] font-semibold tracking-wider text-ink-400 uppercase">{ru}</div>
            <div className="space-y-1">
              {d.parts[k].map((x) => (
                <div key={x.id} className="flex items-center gap-2 text-[12.5px]">
                  <TexIcon refName={x.icon} size={22} />
                  <button {...refOf('item', x.id)} onClick={() => props.onOpenItem(x.id)} className="min-w-0 flex-1 truncate text-left text-ink-100 hover:text-gold-300">
                    {x.name ?? '?'} <span className="font-mono text-ink-500">#{x.id}</span>
                  </button>
                  <button onClick={() => setD((s) => ({ ...s, parts: { ...s.parts, [k]: s.parts[k].filter((y) => y.id !== x.id) } }))} className="text-ink-500 hover:text-red-300" title={tr('Убрать')}>
                    <X size={13} />
                  </button>
                </div>
              ))}
              {d.parts[k].length === 0 && <div className="text-[11.5px] text-ink-500">{k === 'chest' ? tr('нужна кираса') : tr('не требуется')}</div>}
            </div>
            <div className="mt-1.5 flex gap-1">
              <input
                value={addPart[k] ?? ''}
                onChange={(e) => setAddPart((s) => ({ ...s, [k]: e.target.value }))}
                onKeyDown={(e) => e.key === 'Enter' && addItem(k)}
                placeholder={k === 'chest' ? tr('id кирасы (заменит)') : tr('id предмета')}
                className={`${inp} h-7 w-36`}
              />
              <button title={tr('Добавить предмет с этим id')} onClick={() => addItem(k)} className="rounded-md bg-ink-700 px-2 text-[12px] text-ink-100 hover:bg-ink-600">
                <Plus size={12} />
              </button>
            </div>
          </div>
        ))}
      </div>

      <div className="grid gap-3 @5xl:grid-cols-3">
        {SKILLS.map(({ k, ru, hint }) => (
          <div key={k} className="rounded-md bg-ink-900/50 p-2 ring-1 ring-ink-700">
            <div className="text-[11px] font-semibold tracking-wider text-ink-400 uppercase">{ru}</div>
            <div className="mb-1 text-[10.5px] text-ink-500">{hint}</div>
            {d.skills[k].map((x, i) => (
              <div key={i} className="flex items-center gap-2 text-[12.5px]">
                <button {...refOf('skill', x.id)} onClick={() => props.onOpenSkill(x.id)} className="min-w-0 flex-1 truncate text-left text-ink-100 hover:text-gold-300">
                  {x.name ?? '?'} <span className="font-mono text-ink-500">
                    {trx('#{0} ур.{1}', x.id, x.level)}
                  </span>
                </button>
                <button title={tr('Убрать')} onClick={() => setD((s) => ({ ...s, skills: { ...s.skills, [k]: s.skills[k].filter((_, j) => j !== i) } }))} className="text-ink-500 hover:text-red-300">
                  <X size={13} />
                </button>
              </div>
            ))}
            <div className="mt-1.5 flex gap-1">
              <input value={addSk[k] ?? ''} onChange={(e) => setAddSk((s) => ({ ...s, [k]: e.target.value }))} placeholder={tr('id скилла')} className={`${inp} h-7 w-24`} />
              <input value={addLv[k] ?? ''} onChange={(e) => setAddLv((s) => ({ ...s, [k]: e.target.value }))} placeholder={tr('ур.')} className={`${inp} h-7 w-12`} />
              <button title={tr('Добавить скилл с этим id и уровнем')} onClick={() => addSkill(k)} className="rounded-md bg-ink-700 px-2 text-[12px] text-ink-100 hover:bg-ink-600">
                <Plus size={12} />
              </button>
            </div>
          </div>
        ))}
      </div>

      <div className="rounded-md bg-ink-900/50 p-2 ring-1 ring-ink-700">
        <div className="mb-1 text-[11px] font-semibold tracking-wider text-ink-400 uppercase">{tr('Бонус к статам за полный сет')}</div>
        <div className="flex flex-wrap gap-3">
          {STATS.map((k) => (
            <label key={k} className="flex items-center gap-1 text-[12px] text-ink-300">
              {k.toUpperCase()}
              <input value={d.stats[k]} onChange={(e) => setD((s) => ({ ...s, stats: { ...s.stats, [k]: e.target.value } }))} className={`${inp} h-7 w-14`} />
            </label>
          ))}
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-2">
        <Button title={tr('Записать в файлы. Отменить можно в «Журнале»')} variant="primary" onClick={save} disabled={busy || d.parts.chest.length !== 1}>
          {sel === 'new' ? tr('Создать сет') : tr('Сохранить')}
        </Button>
        {sel !== 'new' && (
          <Button title={tr('Удалить из файлов сервера. Отменить можно в «Журнале»')} onClick={remove} disabled={busy}>
            <Trash2 size={13} />{' '}{tr('Удалить сет')}
          </Button>
        )}
        {busy && <Loader2 size={14} className="animate-spin" />}
        <span className="text-[11px] text-ink-500">{tr('Блок <set> переписывается целиком (комментарии внутри него — заново, с именами предметов).')}</span>
      </div>
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
    </div>
  )
}
