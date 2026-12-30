// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useRef, useState } from 'react'
import { Plus, Search, Trash2, Wand2, X } from 'lucide-react'
import { api, ApiError, type ZoneBulkResult, type ZoneCard, type ZoneFilter, type ZoneList, type ZoneOp, type ZoneRow } from './api'
import { Badge, Button, Seg, useToast } from './ui'
import { tr, trx } from './i18n'
import { useReload, useDirty } from './nav/nav'

const PAGE = 100

const OPS: { value: ZoneOp; label: string; hint: string }[] = [
  { value: 'mulStat', label: tr('Параметр ×'), hint: tr('Умножить числовой параметр у всех найденных зон, где он есть (урон в секунду, шанс, задержка)') },
  { value: 'setStat', label: tr('Параметр ='), hint: tr('Задать параметр. Без галки «добавлять» — только там, где он уже есть') },
  { value: 'setZ', label: tr('Высота ='), hint: tr('minZ или maxZ (в поле «параметр» впишите minZ или maxZ)') },
]

/** What the parameters mean — only what the server's own zone files and code show; unknown ones stay unexplained. */
const STAT_HINT: Record<string, string> = {
  dmgHPSec: tr('урон HP в секунду'),
  reuse: tr('период действия, мс'),
  initialDelay: tr('задержка до начала, мс'),
  chance: tr('шанс срабатывания, %'),
  skillIdLvl: tr('скилл на игроке: id-уровень'),
  default_enabled: tr('включена ли зона при старте'),
  NoBookmark: tr('запрет закладок телепорта'),
  NoItemDrop: tr('запрет выбрасывать вещи'),
  allowStore: tr('разрешить личные лавки'),
  restartTime: tr('вышел дольше чем на N секунд — при входе попадёт в город'),
  move_bonus: tr('бонус к скорости'),
  MpRegenBonus: tr('бонус к регену MP'),
  HpRegenBonus: tr('бонус к регену HP'),
  castleId: tr('id замка'),
  fortId: tr('id крепости'),
  clanHallId: tr('id клан-холла'),
  townId: tr('id города'),
  territoryId: tr('id территории осад'),
}

function Cell({ value, onCommit, w = 'w-16' }: { value: string; onCommit: (v: string) => Promise<void>; w?: string }) {
  const [v, setV] = useState(value)
  useEffect(() => setV(value), [value])
  return (
    <input title={tr('Enter или щелчок мимо поля — записать, Esc — вернуть как было')}
      value={v}
      onChange={(e) => setV(e.target.value)}
      onBlur={() => v.trim() !== value && void onCommit(v.trim()).catch(() => setV(value))}
      onKeyDown={(e) => {
        if (e.key === 'Enter') (e.target as HTMLInputElement).blur()
        if (e.key === 'Escape') {
          setV(value)
          ;(e.target as HTMLInputElement).blur()
        }
      }}
      className={`h-7 ${w} rounded bg-ink-800 px-1.5 text-right text-[13px] tabular-nums text-ink-100 ring-1 ring-ink-700 focus:ring-gold-500/60 focus:outline-none`}
    />
  )
}

export function ZonesView({ onChanged }: { onChanged: () => void }) {
  const toast = useToast()
  const [filter, setFilter] = useState<ZoneFilter>({ q: '', type: '', file: '', kind: '' })
  const [qDraft, setQDraft] = useState('')
  const [page, setPage] = useState(0)
  const [data, setData] = useState<ZoneList | null>(null)
  const [open, setOpen] = useState<ZoneRow | null>(null)
  const [adding, setAdding] = useState(false)
  const [op, setOp] = useState<ZoneOp>('mulStat')
  const [stat, setStat] = useState('dmgHPSec')
  const [val, setVal] = useState('0.5')
  const [addMissing, setAddMissing] = useState(false)
  const [preview, setPreview] = useState<ZoneBulkResult | null>(null)
  const seq = useRef(0)

  const err = useCallback((e: unknown) => toast('err', e instanceof ApiError ? e.message : String(e)), [toast])
  const load = useCallback(() => {
    const my = ++seq.current
    api
      .zoneList(filter, page * PAGE, PAGE)
      .then((d) => my === seq.current && setData(d))
      .catch(err)
  }, [filter, page, err])
  useEffect(load, [load])
  useReload(load)
  useEffect(() => {
    const t = setTimeout(() => {
      setPage(0)
      setFilter((f) => (f.q === qDraft ? f : { ...f, q: qDraft }))
    }, 300)
    return () => clearTimeout(t)
  }, [qDraft])

  const changed = () => {
    setPreview(null)
    load()
    onChanged()
  }
  const setF = (p: Partial<ZoneFilter>) => {
    setPage(0)
    setPreview(null)
    setFilter({ ...filter, ...p })
  }

  const rows = data?.rows ?? []
  const pages = data ? Math.max(1, Math.ceil(data.total / PAGE)) : 1
  const sel = 'h-8 rounded-md bg-ink-800 px-2 text-[13px] text-ink-100 ring-1 ring-ink-600'
  const bulk = async (dry: boolean) => {
    try {
      const r = await api.zoneBulk(filter, op, stat.trim(), val.trim(), addMissing, dry)
      if (dry) setPreview(r)
      else {
        toast('ok', tr('Изменено зон: {0} в {1} файлах. Перезапустите гейм-сервер.', r.changed, r.files))
        changed()
      }
    } catch (e) {
      err(e)
    }
  }

  return (
    <div className="h-full overflow-y-auto p-6">
      <div className="mx-auto max-w-6xl">
        <div className="mb-1 flex items-center gap-3">
          <h1 className="text-lg font-semibold text-ink-100">{tr('Зоны')}</h1>
          <span className="flex-1" />
          <Button title={tr('Создать зону: тип, форма и вершины')} onClick={() => setAdding(true)}>
            <Plus size={14} />{' '}{tr('Новая зона')}
          </Button>
        </div>
        <p className="mb-3 text-xs text-ink-400">
          {trx('Все зоны из {0}: мирные, PvP, вода, урон, респауны, лавки, осады. Откройте зону — правятся высота, параметры и вершины. Сервер читает зоны при старте — после правок перезапустите гейм-сервер. Форму зоны видно на «Карте мира». Имена, типы и формы существующих зон не меняются: на них ссылаются скрипты сервера.', <code>data/zones</code>)}
        </p>

        <div className="mb-3 flex flex-wrap items-center gap-2">
          <div className="relative">
            <Search size={14} className="absolute left-2 top-2 text-ink-400" />
            <input
              value={qDraft}
              onChange={(e) => setQDraft(e.target.value)}
              placeholder={tr('имя, id или файл')}
              className="h-8 w-56 rounded-md bg-ink-800 pl-7 pr-2 text-[13px] text-ink-100 ring-1 ring-ink-600 focus:outline-none focus:ring-gold-500/60"
            />
          </div>
          <select title={tr('Показать зоны только одного типа')} value={filter.type} onChange={(e) => setF({ type: e.target.value })} className={sel}>
            <option value="">{tr('Все типы')}</option>
            {Object.entries(data?.types ?? {}).map(([t, n]) => (
              <option key={t} value={t}>
                {t} ({n})
              </option>
            ))}
          </select>
          <select title={tr('Показать зоны только из одного файла data/zones')} value={filter.file} onChange={(e) => setF({ file: e.target.value })} className={sel}>
            <option value="">{tr('Все файлы')}</option>
            {Object.keys(data?.files ?? {}).map((f) => (
              <option key={f} value={f}>
                {f.replace('zones/', '')}
              </option>
            ))}
          </select>
          <Seg
            value={filter.kind}
            onChange={(k) => setF({ kind: k })}
            options={[
              { value: '', label: tr('Все') },
              { value: 'disabled', label: tr('Отключённые файлы'), title: tr('Списки с enabled="false" — сервер не загружает из них ни одной зоны') },
            ]}
          />
          {filter.file && (
            <Button
              variant="ghost"
              title={tr('Выключить/включить весь файл зон')}
              onClick={async () => {
                try {
                  await api.zoneToggle(filter.file, !!data?.files[filter.file])
                  changed()
                } catch (e) {
                  err(e)
                }
              }}
            >
              {data?.files[filter.file] ? tr('включить файл') : tr('отключить файл')}
            </Button>
          )}
          <span className="text-xs text-ink-400">{data ? tr('{0} из {1}', data.total, data.all) : ''}</span>
        </div>

        <div className="mb-4 rounded-lg bg-ink-850 p-3 ring-1 ring-ink-700">
          <div className="mb-2 flex items-center gap-2 text-[13px] font-medium text-ink-100">
            <Wand2 size={15} className="text-gold-300" />{' '}{trx('Массово — ко всем найденным ({0})', data?.total ?? 0)}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <Seg
              value={op}
              onChange={(o) => {
                setOp(o)
                setPreview(null)
                if (o === 'setZ') setStat('maxZ')
              }}
              options={OPS.map((o) => ({ value: o.value, label: o.label, title: o.hint }))}
            />
            <input
              value={stat}
              list="zone-stats"
              onChange={(e) => {
                setStat(e.target.value)
                setPreview(null)
              }}
              placeholder={tr('параметр')}
              className="h-8 w-40 rounded-md bg-ink-800 px-2 text-[13px] text-ink-100 ring-1 ring-ink-600"
            />
            <datalist id="zone-stats">
              {Object.keys(STAT_HINT).map((k) => (
                <option key={k} value={k} />
              ))}
            </datalist>
            <input title={tr('Множитель (2 — вдвое больше) или точное значение — смотря что выбрано слева')}
              value={val}
              onChange={(e) => {
                setVal(e.target.value)
                setPreview(null)
              }}
              className="h-8 w-24 rounded-md bg-ink-800 px-2 text-right text-[13px] tabular-nums text-ink-100 ring-1 ring-ink-600"
            />
            {op === 'setStat' && (
              <label className="flex items-center gap-1.5 text-xs text-ink-300">
                <input type="checkbox" checked={addMissing} onChange={(e) => setAddMissing(e.target.checked)} />{' '}{tr('добавлять, где параметра нет')}
              </label>
            )}
            <Button title={tr('Показать список изменений. В файлы пока ничего не пишется')} disabled={!data?.total || !stat.trim()} onClick={() => void bulk(true)}>
              {tr('Посмотреть, что изменится')}
            </Button>
            <span className="text-xs text-ink-400">{OPS.find((o) => o.value === op)?.hint}</span>
          </div>
          {preview && (
            <div className="mt-3 text-[13px] text-ink-200">
              {trx('Найдено {0}: изменится {1} в {2} файлах, без изменений {3}, пропущено {4}{5}.', preview.matched, <b className="text-gold-300">{preview.changed}</b>, preview.files, preview.unchanged, preview.skipped, preview.skipped > 0 ? tr(' (нет такого параметра или он не число)') : '')}
              {preview.examples.length > 0 && (
                <ul className="mt-1 space-y-0.5 text-xs text-ink-300">
                  {preview.examples.map((e, i) => (
                    <li key={i}>
                      {e.name} — {e.from || '—'} → {e.to} <span className="text-ink-500">({e.file.replace('zones/', '')})</span>
                    </li>
                  ))}
                </ul>
              )}
              <div className="mt-2">
                <Button title={tr('Записать показанные изменения в файлы. Отменить можно в «Журнале»')} variant="primary" disabled={preview.changed === 0} onClick={() => void bulk(false)}>
                  {trx('Применить к {0}', preview.changed)}
                </Button>
                <span className="ml-3 text-xs text-ink-400">{tr('Бэкап каждого файла и откат — в «Журнале».')}</span>
              </div>
            </div>
          )}
        </div>

        {data && data.issues.length > 0 && (
          <div className="mb-3 rounded-lg bg-red-500/10 p-3 text-xs text-red-300">
            {trx('Не прочитаны файлы: {0}{1}', data.issues.slice(0, 5).join('; '), data.issues.length > 5 ? tr(' … ещё {0}', data.issues.length - 5) : '')}
          </div>
        )}

        <div className="overflow-hidden rounded-lg ring-1 ring-ink-700">
          <table className="w-full text-left text-[13px]">
            <thead className="bg-ink-850 text-xs text-ink-400">
              <tr>
                <th className="px-3 py-2 font-medium">{tr('Зона')}</th>
                <th className="px-3 py-2 font-medium">{tr('Тип')}</th>
                <th className="px-3 py-2 font-medium">{tr('Форма')}</th>
                <th className="px-3 py-2 text-right font-medium">minZ</th>
                <th className="px-3 py-2 text-right font-medium">maxZ</th>
                <th className="px-3 py-2 font-medium">{tr('Параметры')}</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <tr key={`${r.file}#${r.ord}`} className={`cursor-pointer border-t border-ink-700 hover:bg-ink-850 ${open && open.file === r.file && open.ord === r.ord ? 'bg-ink-850' : ''}`} onClick={() => setOpen(r)}>
                  <td className="px-3 py-1.5">
                    <div className="text-ink-100">{r.name}</div>
                    <div className="text-xs text-ink-500">
                      {r.id && <span className="mr-2 tabular-nums">id {r.id}</span>}
                      {r.file.replace('zones/', '')}
                      {r.disabled && (
                        <span className="ml-2">
                          <Badge tone="red">{tr('файл отключён')}</Badge>
                        </span>
                      )}
                    </div>
                  </td>
                  <td className="px-3 py-1.5 text-xs text-ink-300">{r.type}</td>
                  <td className="px-3 py-1.5 text-xs text-ink-300">
                    {r.shape}
                    {r.shape === 'Cylinder' ? ` r=${r.rad}` : ` · ${r.nodes}`}
                  </td>
                  <td className="px-3 py-1.5 text-right tabular-nums text-ink-300">{r.minZ}</td>
                  <td className="px-3 py-1.5 text-right tabular-nums text-ink-300">{r.maxZ}</td>
                  <td className="px-3 py-1.5 text-xs text-ink-300">
                    {Object.entries(r.stats)
                      .slice(0, 4)
                      .map(([k, v]) => `${k}=${v}`)
                      .join('  ')}
                    {Object.keys(r.stats).length > 4 ? ` … +${Object.keys(r.stats).length - 4}` : ''}
                  </td>
                </tr>
              ))}
              {data && rows.length === 0 && (
                <tr>
                  <td colSpan={6} className="px-3 py-8 text-center text-ink-400">
                    {tr('Ничего не найдено')}
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
        <div className="mt-3 flex items-center gap-2">
          <Button title={tr('Предыдущая страница списка')} disabled={page === 0} onClick={() => setPage(page - 1)}>
            {tr('Назад')}
          </Button>
          <span className="text-xs text-ink-400">
            {trx('Страница {0} из {1}', page + 1, pages)}
          </span>
          <Button title={tr('Следующая страница списка')} disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>
            {tr('Дальше')}
          </Button>
        </div>
      </div>

      {open && (
        <ZoneDrawer
          row={open}
          onClose={() => setOpen(null)}
          onChanged={() => {
            changed()
          }}
          onDeleted={() => {
            setOpen(null)
            changed()
          }}
          onError={err}
        />
      )}
      {adding && (
        <AddDialog
          data={data}
          onClose={() => setAdding(false)}
          onDone={() => {
            setAdding(false)
            changed()
          }}
          onError={err}
        />
      )}
    </div>
  )
}

function ZoneDrawer({ row, onClose, onChanged, onDeleted, onError }: { row: ZoneRow; onClose: () => void; onChanged: () => void; onDeleted: () => void; onError: (e: unknown) => void }) {
  const [card, setCard] = useState<ZoneCard | null>(null)
  const [nodesText, setNodesText] = useState('')
  const [newStat, setNewStat] = useState('')
  const [newVal, setNewVal] = useState('')
  const reload = useCallback(() => {
    api
      .zoneCard(row.file, row.ord, row.name)
      .then((c) => {
        setCard(c)
        setNodesText(c.nodes.map((n) => `${n[0]}, ${n[1]}`).join('\n'))
      })
      .catch(onError)
  }, [row, onError])
  useEffect(reload, [reload])

  const run = async (body: Parameters<typeof api.zoneEdit>[1]) => {
    try {
      await api.zoneEdit(row, body)
      onChanged()
      reload()
    } catch (e) {
      onError(e)
      throw e
    }
  }
  const parseNodes = (): [number, number][] | null => {
    const out: [number, number][] = []
    for (const line of nodesText.split('\n')) {
      if (!line.trim()) continue
      const m = /^\s*(-?\d+)\s*[, ;]\s*(-?\d+)\s*$/.exec(line)
      if (!m) return null
      out.push([Number(m[1]), Number(m[2])])
    }
    return out
  }
  const nodes = parseNodes()
  useDirty(!!card && nodesText.trim() !== card.nodes.map((n) => `${n[0]}, ${n[1]}`).join('\n'))
  const shape = card?.attrs.shape ?? row.shape
  const hint = shape === 'NPoly' ? tr('многоугольник: от 3 вершин') : shape === 'Cuboid' ? tr('прямоугольник: ровно 2 вершины — противоположные углы') : tr('цилиндр: одна вершина — центр; радиус — в поле «радиус»')

  return (
    <div className="absolute inset-y-0 right-0 z-30 flex w-[26rem] flex-col border-l border-ink-600 bg-ink-900 shadow-2xl">
      <div className="flex items-center gap-2 border-b border-ink-700 px-4 py-3">
        <div className="min-w-0 flex-1">
          <div className="truncate text-sm font-semibold text-ink-100">{row.name}</div>
          <div className="text-xs text-ink-500">
            {row.type} · {row.shape} · {row.file.replace('zones/', '')}
          </div>
        </div>
        <button title={tr('Закрыть')} className="rounded p-1 text-ink-400 hover:bg-ink-700" onClick={onClose}>
          <X size={16} />
        </button>
      </div>
      {card && (
        <div className="min-h-0 flex-1 space-y-4 overflow-y-auto p-4 text-[13px]">
          <div className="flex flex-wrap items-center gap-3">
            <label className="text-xs text-ink-400">
              minZ <Cell value={card.attrs.minZ ?? ''} w="w-20" onCommit={(v) => run({ set: { minZ: v } })} />
            </label>
            <label className="text-xs text-ink-400">
              maxZ <Cell value={card.attrs.maxZ ?? ''} w="w-20" onCommit={(v) => run({ set: { maxZ: v } })} />
            </label>
            {shape === 'Cylinder' && (
              <label className="text-xs text-ink-400">
                {tr('радиус')}{' '}<Cell value={card.attrs.rad ?? ''} w="w-20" onCommit={(v) => run({ set: { rad: v } })} />
              </label>
            )}
          </div>

          <div>
            <div className="mb-1 text-xs font-semibold tracking-wide text-ink-300 uppercase">{tr('Параметры')}</div>
            {card.stats.length === 0 && <p className="text-xs text-ink-500">{tr('У зоны нет параметров.')}</p>}
            {card.stats.map((s) => (
              <div key={s.name} className="mb-1 flex items-center gap-2">
                <span className="w-36 truncate text-ink-200" title={STAT_HINT[s.name] ?? s.name}>
                  {s.name}
                </span>
                <Cell value={s.val} w="w-28" onCommit={(v) => run({ stats: { [s.name]: v } })} />
                <button
                  className="grid size-6 place-items-center rounded text-ink-500 hover:bg-ink-700 hover:text-red-300"
                  title={tr('Убрать параметр')}
                  onClick={() => void run({ stats: { [s.name]: null } }).catch(() => undefined)}
                >
                  <Trash2 size={13} />
                </button>
                <span className="truncate text-[11px] text-ink-500">{STAT_HINT[s.name] ?? ''}</span>
              </div>
            ))}
            <div className="mt-2 flex items-center gap-2">
              <input value={newStat} list="zone-stats" onChange={(e) => setNewStat(e.target.value)} placeholder={tr('параметр')} className="h-7 w-36 rounded bg-ink-800 px-2 text-xs ring-1 ring-ink-600" />
              <input value={newVal} onChange={(e) => setNewVal(e.target.value)} placeholder={tr('значение')} className="h-7 w-24 rounded bg-ink-800 px-2 text-xs ring-1 ring-ink-600" />
              <Button title={tr('Добавить параметр зоне')}
                disabled={!newStat.trim() || !newVal.trim()}
                onClick={() =>
                  void run({ stats: { [newStat.trim()]: newVal.trim() } })
                    .then(() => {
                      setNewStat('')
                      setNewVal('')
                    })
                    .catch(() => undefined)
                }
              >
                <Plus size={14} />{' '}{tr('Добавить')}
              </Button>
            </div>
            <p className="mt-1 text-[11px] text-ink-500">{tr('Какие параметры понимает тип зоны — решает код сервера; о незнакомом он напишет в лог и пропустит его.')}</p>
          </div>

          <div>
            <div className="mb-1 text-xs font-semibold tracking-wide text-ink-300 uppercase">{trx('Вершины (X, Y) — {0}', hint)}</div>
            <textarea title={tr('По одной вершине в строке: X Y. Запишется кнопкой ниже')}
              value={nodesText}
              onChange={(e) => setNodesText(e.target.value)}
              rows={Math.min(12, Math.max(3, card.nodes.length + 1))}
              spellCheck={false}
              className="w-full rounded bg-ink-800 p-2 font-mono text-xs text-ink-100 ring-1 ring-ink-600 focus:outline-none"
            />
            <div className="mt-1 flex items-center gap-2">
              <Button title={tr('Записать новую границу зоны. Отменить можно в «Журнале»')} variant="primary" disabled={!nodes || nodesText.trim() === card.nodes.map((n) => `${n[0]}, ${n[1]}`).join('\n')} onClick={() => nodes && void run({ nodes }).catch(() => undefined)}>
                {tr('Записать вершины')}
              </Button>
              {!nodes && <span className="text-xs text-red-300">{tr('Строки вида «X, Y»')}</span>}
            </div>
          </div>

          {card.spawns.length > 0 && (
            <div>
              <div className="mb-1 text-xs font-semibold tracking-wide text-ink-300 uppercase">{trx('Точки возрождения ({0})', card.spawns.length)}</div>
              <p className="text-xs text-ink-400">{tr('Студия их не правит: меняйте файл зоны вручную, а откат любой правки — в «Журнале».')}</p>
            </div>
          )}

          <div className="border-t border-ink-700 pt-3">
            <Button title={tr('Удалить из файлов сервера. Отменить можно в «Журнале»')}
              variant="danger"
              onClick={async () => {
                if (!window.confirm(tr('Удалить зону «{0}»? Скрипты сервера могут ссылаться на неё по id. Бэкап файла сохранится в журнале.', row.name))) return
                try {
                  await api.zoneDelete(row)
                  onDeleted()
                } catch (e) {
                  onError(e)
                }
              }}
            >
              <Trash2 size={14} />{' '}{tr('Удалить зону')}
            </Button>
          </div>
        </div>
      )}
    </div>
  )
}

function AddDialog({ data, onClose, onDone, onError }: { data: ZoneList | null; onClose: () => void; onDone: () => void; onError: (e: unknown) => void }) {
  const files = Object.keys(data?.files ?? {})
  const [file, setFile] = useState(files.find((f) => f.endsWith('/custom_town.xml')) ?? files[0] ?? '')
  const [name, setName] = useState('')
  const [type, setType] = useState('PeaceZone')
  const [shape, setShape] = useState('Cuboid')
  const [minZ, setMinZ] = useState('-3000')
  const [maxZ, setMaxZ] = useState('3000')
  const [rad, setRad] = useState('500')
  const [nodes, setNodes] = useState('0, 0\n1000, 1000')
  const [stats, setStats] = useState('')
  const f = 'mt-1 h-8 w-full rounded-md bg-ink-800 px-2 text-[13px] text-ink-100 ring-1 ring-ink-600 focus:outline-none'
  const go = async () => {
    try {
      const ns: [number, number][] = []
      for (const line of nodes.split('\n')) {
        if (!line.trim()) continue
        const m = /^\s*(-?\d+)\s*[, ;]\s*(-?\d+)\s*$/.exec(line)
        if (!m) throw new ApiError(400, tr('Вершины: строки вида «X, Y»'))
        ns.push([Number(m[1]), Number(m[2])])
      }
      const st: Record<string, string> = {}
      for (const line of stats.split('\n')) {
        if (!line.trim()) continue
        const m = /^\s*([^=\s]+)\s*=\s*(.*?)\s*$/.exec(line)
        if (!m) throw new ApiError(400, tr('Параметры: строки вида «имя = значение»'))
        st[m[1]!] = m[2]!
      }
      await api.zoneAdd({ file, name: name.trim(), type, shape, minZ, maxZ, rad: shape === 'Cylinder' ? rad : undefined, nodes: ns, stats: st })
      onDone()
    } catch (e) {
      onError(e)
    }
  }
  return (
    <div className="fixed inset-0 z-40 flex items-center justify-center bg-black/60" onClick={onClose}>
      <div className="max-h-[90vh] w-[30rem] overflow-y-auto rounded-lg bg-ink-850 p-5 ring-1 ring-ink-600" onClick={(e) => e.stopPropagation()}>
        <div className="mb-3 text-sm font-semibold text-ink-100">{tr('Новая зона')}</div>
        <div className="grid grid-cols-2 gap-3">
          <label className="col-span-2 text-xs text-ink-400">
            {tr('Файл (зона добавится в его конец)')}
            <select className={f} value={file} onChange={(e) => setFile(e.target.value)}>
              {files.map((x) => (
                <option key={x} value={x}>
                  {x.replace('zones/', '')}
                </option>
              ))}
            </select>
          </label>
          <label className="text-xs text-ink-400">
            {tr('Имя')}
            <input className={f} value={name} onChange={(e) => setName(e.target.value)} placeholder="my_peace_zone" />
          </label>
          <label className="text-xs text-ink-400">
            {tr('Тип (из имеющихся на сервере)')}
            <select className={f} value={type} onChange={(e) => setType(e.target.value)}>
              {Object.keys(data?.types ?? {}).map((t) => (
                <option key={t}>{t}</option>
              ))}
            </select>
          </label>
          <label className="text-xs text-ink-400">
            {tr('Форма')}
            <select className={f} value={shape} onChange={(e) => setShape(e.target.value)}>
              <option value="Cuboid">{tr('Cuboid — прямоугольник (2 угла)')}</option>
              <option value="NPoly">{tr('NPoly — многоугольник')}</option>
              <option value="Cylinder">{tr('Cylinder — круг (центр + радиус)')}</option>
            </select>
          </label>
          {shape === 'Cylinder' && (
            <label className="text-xs text-ink-400">
              {tr('Радиус')}
              <input className={f} value={rad} onChange={(e) => setRad(e.target.value)} />
            </label>
          )}
          <label className="text-xs text-ink-400">
            minZ
            <input className={f} value={minZ} onChange={(e) => setMinZ(e.target.value)} />
          </label>
          <label className="text-xs text-ink-400">
            maxZ
            <input className={f} value={maxZ} onChange={(e) => setMaxZ(e.target.value)} />
          </label>
          <label className="text-xs text-ink-400">
            {tr('Вершины X, Y — по строке')}
            <textarea className={`${f} h-24 py-1 font-mono`} value={nodes} onChange={(e) => setNodes(e.target.value)} />
          </label>
          <label className="text-xs text-ink-400">
            {tr('Параметры — «имя = значение» по строке')}
            <textarea className={`${f} h-24 py-1 font-mono`} value={stats} onChange={(e) => setStats(e.target.value)} placeholder="NoBookmark = true" />
          </label>
        </div>
        <p className="mt-2 text-[11px] text-ink-500">{tr('Координаты вершин удобно взять на «Карте мира»: наведите курсор — внизу показаны X и Y.')}</p>
        <div className="mt-4 flex justify-end gap-2">
          <Button title={tr('Закрыть, ничего не записывая')} onClick={onClose}>{tr('Отмена')}</Button>
          <Button title={tr('Добавить зону в файл. На сервере появится после перезапуска')} variant="primary" disabled={!name.trim() || !file} onClick={() => void go()}>
            {tr('Добавить')}
          </Button>
        </div>
      </div>
    </div>
  )
}
