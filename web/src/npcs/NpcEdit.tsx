// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useMemo, useState } from 'react'
import { Loader2, Plus, Save, Trash2, X } from 'lucide-react'
import { api, ApiError, type NpcDropItem, type NpcXml } from '../api'
import { Badge, Button, Seg } from '../ui'
import { TexIcon } from '../TexIcon'
import { DropSimPanel } from '../sim/DropSimPanel'
import { tr, trx } from '../i18n'
import { useDirty, useSaveKey } from '../nav/nav'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
type Tab = 'attrs' | 'drops' | 'skills'

/** Friendly names for the usual paths; anything else is shown as its XML path. */
const LABELS: Record<string, string> = {
  '@level': tr('Уровень'),
  '@name': tr('Имя (сервер)'),
  '@title': tr('Титул (сервер)'),
  '@type': tr('Тип'),
  '@displayId': tr('Вид (id модели)'),
  'race#text': tr('Раса'),
  'sex#text': tr('Пол'),
  'acquire@exp': tr('Опыт за убийство'),
  'acquire@sp': tr('SP за убийство'),
  'stats/vitals@hp': 'HP',
  'stats/vitals@mp': 'MP',
  'stats/vitals@hpRegen': tr('Реген HP'),
  'stats/vitals@mpRegen': tr('Реген MP'),
  'stats/attack@physical': tr('Физ. атака'),
  'stats/attack@magical': tr('Маг. атака'),
  'stats/attack@attackSpeed': tr('Скорость атаки'),
  'stats/attack@critical': tr('Крит'),
  'stats/attack@accuracy': tr('Точность'),
  'stats/attack@range': tr('Дальность атаки'),
  'stats/defence@physical': tr('Физ. защита'),
  'stats/defence@magical': tr('Маг. защита'),
  'stats/speed/walk@ground': tr('Скорость шага'),
  'stats/speed/run@ground': tr('Скорость бега'),
  'ai@aggroRange': tr('Радиус агрессии'),
  'ai@isAggressive': tr('Агрессивный'),
  'ai@clanHelpRange': tr('Радиус помощи клану'),
}

const groupOf = (path: string) => {
  const i = path.search(/[/@#]/)
  const g = i <= 0 ? '' : path.slice(0, i)
  return g === '' ? tr('Основное') : g
}

function useNames(x: NpcXml | null, drops: NpcXml['drops'] | null, skills: NpcXml['skills'] | null) {
  const [items, setItems] = useState<Record<string, { name: string; icon: string | null }>>({})
  const [sk, setSk] = useState<Record<string, string>>({})
  const itemIds = useMemo(() => {
    if (!drops) return [] as number[]
    const all = [...drops.groups.flatMap((g) => g.items), ...drops.items, ...drops.spoil]
    return [...new Set(all.map((i) => Number(i.id)).filter((n) => n > 0))]
  }, [drops])
  const skillIds = useMemo(() => [...new Set((skills ?? []).map((s) => Number(s.id)).filter((n) => n > 0))], [skills])
  const key = itemIds.join(',') + '|' + skillIds.join(',')
  useEffect(() => {
    if (!x) return
    const h = window.setTimeout(() => {
      api
        .npcNames(itemIds, skillIds)
        .then((r) => {
          setItems(r.items)
          setSk(r.skills)
        })
        .catch(() => undefined)
    }, 300)
    return () => window.clearTimeout(h)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, x])
  return { items, skills: sk }
}

const inputCls = 'h-7 rounded bg-ink-900 px-2 font-mono text-xs text-ink-100 ring-1 ring-ink-600 outline-none focus:ring-gold-500'

export function NpcEdit(props: { id: number; onSaved: (next: string[], historyId: number) => void; onCancel: () => void }) {
  const [x, setX] = useState<NpcXml | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [tab, setTab] = useState<Tab>('attrs')
  const [attrs, setAttrs] = useState<Record<string, string>>({})
  const [drops, setDrops] = useState<NpcXml['drops'] | null>(null)
  const [skills, setSkills] = useState<NpcXml['skills'] | null>(null)
  const [filter, setFilter] = useState('')
  const [busy, setBusy] = useState(false)
  const names = useNames(x, drops, skills)

  useEffect(() => {
    api
      .npcXml(props.id)
      .then((r) => {
        setX(r)
        setDrops(structuredClone(r.drops))
        setSkills(structuredClone(r.skills))
      })
      .catch((e) => setErr(errText(e)))
  }, [props.id])

  const dropsDirty = !!x && JSON.stringify(drops) !== JSON.stringify(x.drops)
  const skillsDirty = !!x && JSON.stringify(skills) !== JSON.stringify(x.skills)
  const nAttr = Object.keys(attrs).length
  const dirty = nAttr > 0 || dropsDirty || skillsDirty
  useDirty(dirty)

  const save = async () => {
    if (!x || !dirty) return
    setBusy(true)
    setErr(null)
    try {
      const r = await api.npcUpdate(props.id, {
        attrs: nAttr > 0 ? attrs : undefined,
        drops: dropsDirty && drops ? drops : undefined,
        skills: skillsDirty && skills ? skills : undefined,
      })
      props.onSaved(r.next, r.history.id)
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }
  useSaveKey(() => {
    if (dirty && !busy) void save()
  })

  if (!x || !drops || !skills)
    return <div className="p-6 text-sm text-ink-300">{err ? <span className="text-red-300">{err}</span> : <Loader2 className="animate-spin" />}</div>

  const groups = new Map<string, NpcXml['attrs']>()
  for (const a of x.attrs) {
    const label = LABELS[a.path] ?? a.path
    if (filter && !label.toLowerCase().includes(filter.toLowerCase()) && !a.path.toLowerCase().includes(filter.toLowerCase())) continue
    const g = groupOf(a.path)
    groups.set(g, [...(groups.get(g) ?? []), a])
  }

  const dropSum = (items: NpcDropItem[]) => items.reduce((s, i) => s + (Number(i.chance) || 0), 0)
  const itemRow = (it: NpcDropItem, onChange: (v: NpcDropItem) => void, onDel: () => void, k: string) => {
    const n = names.items[it.id]
    return (
      <div key={k} className="flex items-center gap-2 py-0.5">
        <TexIcon refName={n?.icon ?? null} size={22} />
        <input className={`${inputCls} w-20`} value={it.id} onChange={(e) => onChange({ ...it, id: e.target.value.trim() })} title={tr('id предмета')} />
        <span className={`w-52 truncate text-xs ${n ? 'text-ink-200' : 'text-red-300'}`}>{n ? n.name : it.id ? tr('нет такого предмета') : ''}</span>
        <input className={`${inputCls} w-20`} value={it.min} onChange={(e) => onChange({ ...it, min: e.target.value.trim() })} title={tr('минимум')} />
        <span className="text-ink-500">–</span>
        <input className={`${inputCls} w-20`} value={it.max} onChange={(e) => onChange({ ...it, max: e.target.value.trim() })} title={tr('максимум')} />
        <input className={`${inputCls} w-20`} value={it.chance} onChange={(e) => onChange({ ...it, chance: e.target.value.trim() })} title={tr('шанс, %')} />
        <span className="text-xs text-ink-500">%</span>
        <button className="text-ink-500 hover:text-red-300" onClick={onDel} title={tr('Убрать')}>
          <Trash2 size={13} />
        </button>
      </div>
    )
  }
  const newItem = (): NpcDropItem => ({ id: '', min: '1', max: '1', chance: '100' })

  return (
    <div className="space-y-3 p-5">
      <div className="rounded-lg bg-sky-500/10 px-3 py-2 text-[12px] leading-relaxed text-sky-200 ring-1 ring-sky-500/20">
        {trx('Правка в {0}: меняются только тронутые значения, остальной файл остаётся как есть. Дроп и скиллы перезаписываются блоком (комментарии с названиями ставятся заново). После сохранения — «Применить в игре» → NPC; уже стоящие мобы обновятся после респавна. Всё отменяется из «Журнала».', x.file)}
      </div>
      <div className="flex items-center gap-2">
        <Seg
          value={tab}
          onChange={setTab}
          options={[
            { value: 'attrs', label: tr('Параметры{0}', nAttr ? ` · ${nAttr}` : '') },
            { value: 'drops', label: tr('Дроп{0}', dropsDirty ? ' ·' : '') },
            { value: 'skills', label: tr('Скиллы{0}', skillsDirty ? ' ·' : '') },
          ]}
        />
        {tab === 'attrs' && <input value={filter} onChange={(e) => setFilter(e.target.value)} placeholder={tr('Найти параметр…')} className={`${inputCls} w-56 font-sans`} />}
        <div className="ml-auto flex gap-2">
          <Button title={tr('Закрыть, ничего не записывая')} variant="ghost" onClick={props.onCancel} disabled={busy}>
            <X size={13} />{' '}{tr('Закрыть')}
          </Button>
          <Button title={tr('Записать в файл (Ctrl+S). Отменить можно в «Журнале»')} variant="primary" onClick={() => void save()} disabled={!dirty || busy}>
            {busy ? <Loader2 size={13} className="animate-spin" /> : <Save size={13} />}{' '}{tr('Сохранить')}
          </Button>
        </div>
      </div>
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}

      {tab === 'attrs' && (
        <div className="space-y-3">
          {[...groups.entries()].map(([g, list]) => (
            <div key={g} className="rounded-lg bg-ink-800/60 p-3 ring-1 ring-ink-700">
              <div className="mb-2 text-xs font-semibold tracking-wide text-gold-300 uppercase">{g}</div>
              <div className="grid gap-x-6 gap-y-1 @3xl:grid-cols-2">
                {list.map((a) => {
                  const v = attrs[a.path] ?? a.value
                  const label = LABELS[a.path]
                  return (
                    <label key={a.path} className="flex items-center gap-2 text-xs">
                      <span className="w-56 shrink-0 truncate text-ink-300" title={a.path}>
                        {label ?? <span className="font-mono text-ink-400">{a.path}</span>}
                      </span>
                      <input
                        className={`${inputCls} min-w-0 flex-1 ${a.path in attrs ? 'ring-gold-500' : ''}`}
                        value={v}
                        disabled={a.readOnly}
                        onChange={(e) => {
                          const nv = e.target.value
                          setAttrs((m) => {
                            const n = { ...m }
                            if (nv === a.value) delete n[a.path]
                            else n[a.path] = nv
                            return n
                          })
                        }}
                      />
                    </label>
                  )
                })}
              </div>
            </div>
          ))}
        </div>
      )}

      {tab === 'drops' && (
        <div className="space-y-3">
          <p className="text-xs text-ink-400">
            {tr('Сначала срабатывает шанс группы, затем внутри группы выбирается один предмет по своим шансам (их сумма обычно 100%). Рейты сервера (RateDrop…) умножают это сверху.')}
          </p>
          {drops.groups.map((g, gi) => {
            const setG = (ng: typeof g) => setDrops({ ...drops, groups: drops.groups.map((x2, i) => (i === gi ? ng : x2)) })
            const sum = dropSum(g.items)
            return (
              <div key={gi} className="rounded-lg bg-ink-800/60 p-3 ring-1 ring-ink-700">
                <div className="mb-1 flex items-center gap-2 text-xs">
                  <span className="font-semibold text-gold-300">{trx('Группа {0}', gi + 1)}</span>
                  <span className="text-ink-400">{tr('шанс группы')}</span>
                  <input title={tr('С каким шансом сработает вся группа. Потом из неё выпадает один предмет')} className={`${inputCls} w-40`} value={g.chance} onChange={(e) => setG({ ...g, chance: e.target.value.trim() })} />
                  <span className="text-ink-500">%</span>
                  <Badge tone={Math.abs(sum - 100) < 0.5 ? 'neutral' : 'gold'}>{trx('сумма предметов {0}%', Math.round(sum * 100) / 100)}</Badge>
                  <button className="ml-auto text-ink-500 hover:text-red-300" title={tr('Удалить группу')} onClick={() => setDrops({ ...drops, groups: drops.groups.filter((_, i) => i !== gi) })}>
                    <Trash2 size={14} />
                  </button>
                </div>
                {g.items.map((it, ii) =>
                  itemRow(
                    it,
                    (v) => setG({ ...g, items: g.items.map((y, j) => (j === ii ? v : y)) }),
                    () => setG({ ...g, items: g.items.filter((_, j) => j !== ii) }),
                    `${gi}-${ii}`,
                  ),
                )}
                <Button variant="ghost" onClick={() => setG({ ...g, items: [...g.items, newItem()] })}>
                  <Plus size={13} />{' '}{tr('предмет')}
                </Button>
              </div>
            )
          })}
          {drops.items.length > 0 && (
            <div className="rounded-lg bg-ink-800/60 p-3 ring-1 ring-ink-700">
              <div className="mb-1 text-xs font-semibold text-gold-300">{tr('Без группы (каждый со своим шансом)')}</div>
              {drops.items.map((it, ii) =>
                itemRow(
                  it,
                  (v) => setDrops({ ...drops, items: drops.items.map((y, j) => (j === ii ? v : y)) }),
                  () => setDrops({ ...drops, items: drops.items.filter((_, j) => j !== ii) }),
                  `l-${ii}`,
                ),
              )}
            </div>
          )}
          <Button title={tr('Группа: из неё за раз выпадает не больше одного предмета')} onClick={() => setDrops({ ...drops, groups: [...drops.groups, { chance: '100', items: [newItem()] }] })}>
            <Plus size={13} />{' '}{tr('Группа дропа')}
          </Button>
          <div className="rounded-lg bg-ink-800/60 p-3 ring-1 ring-ink-700">
            <div className="mb-1 text-xs font-semibold text-gold-300">{tr('Спойл (каждый предмет со своим шансом)')}</div>
            {drops.spoil.map((it, ii) =>
              itemRow(
                it,
                (v) => setDrops({ ...drops, spoil: drops.spoil.map((y, j) => (j === ii ? v : y)) }),
                () => setDrops({ ...drops, spoil: drops.spoil.filter((_, j) => j !== ii) }),
                `s-${ii}`,
              ),
            )}
            <Button variant="ghost" onClick={() => setDrops({ ...drops, spoil: [...drops.spoil, newItem()] })}>
              <Plus size={13} />{' '}{tr('предмет')}
            </Button>
          </div>
          <div className="rounded-lg bg-ink-900/60 p-3 ring-1 ring-gold-700/40">
            <div className="mb-2 text-xs font-semibold text-gold-300">{tr('Проверить в симуляторе — до сохранения')}</div>
            <DropSimPanel npcId={props.id} drops={dropsDirty ? drops : undefined} />
          </div>
        </div>
      )}

      {tab === 'skills' && (
        <div className="rounded-lg bg-ink-800/60 p-3 ring-1 ring-ink-700">
          <p className="mb-2 text-xs text-ink-400">{tr('Пассивные скиллы 44xx задают расу, тип оружия и множители статов — меняйте осознанно.')}</p>
          {skills.map((s, i) => (
            <div key={i} className="flex items-center gap-2 py-0.5 text-xs">
              <input className={`${inputCls} w-24`} value={s.id} onChange={(e) => setSkills(skills.map((y, j) => (j === i ? { ...y, id: e.target.value.trim() } : y)))} title={tr('id скилла')} />
              <span className="text-ink-500">{tr('ур.')}</span>
              <input title={tr('Уровень скилла')} className={`${inputCls} w-16`} value={s.level} onChange={(e) => setSkills(skills.map((y, j) => (j === i ? { ...y, level: e.target.value.trim() } : y)))} />
              <span className={`flex-1 truncate ${names.skills[s.id] ? 'text-ink-200' : 'text-red-300'}`}>{names.skills[s.id] ?? (s.id ? tr('нет такого скилла на сервере') : '')}</span>
              <button className="text-ink-500 hover:text-red-300" onClick={() => setSkills(skills.filter((_, j) => j !== i))} title={tr('Убрать')}>
                <Trash2 size={13} />
              </button>
            </div>
          ))}
          <Button variant="ghost" onClick={() => setSkills([...skills, { id: '', level: '1' }])}>
            <Plus size={13} />{' '}{tr('скилл')}
          </Button>
        </div>
      )}
    </div>
  )
}
