// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useRef, useState } from 'react'
import { Plus, Search, Trash2, Wand2 } from 'lucide-react'
import { api, ApiError, type SpawnBulkResult, type SpawnFilter, type SpawnList, type SpawnOp, type SpawnRow } from './api'
import { Badge, Button, Seg, useToast } from './ui'
import { tr, trx } from './i18n'
import { useReload } from './nav/nav'
import type { Place } from './nav/model'
import { refOf } from './nav/refs'

const PAGE = 100

const OPS: { value: SpawnOp; label: string; hint: string }[] = [
  { value: 'mulRespawn', label: tr('Респаун ×'), hint: tr('Множитель времени возрождения: 0.5 — вдвое быстрее, 2 — вдвое дольше') },
  { value: 'mulCount', label: tr('Количество ×'), hint: tr('Множитель числа мобов в блоке: 2 — вдвое больше') },
  { value: 'setRespawn', label: tr('Респаун ='), hint: tr('Одно значение возрождения (секунды) всем найденным') },
  { value: 'setCount', label: tr('Количество ='), hint: tr('Одно количество всем найденным') },
]

function Cell({ value, onCommit, placeholder, wide }: { value: string; onCommit: (v: string) => Promise<void>; placeholder?: string; wide?: boolean }) {
  const [v, setV] = useState(value)
  useEffect(() => setV(value), [value])
  const commit = () => {
    if (v.trim() !== value) void onCommit(v.trim()).catch(() => setV(value))
  }
  return (
    <input
      value={v}
      placeholder={placeholder}
      onChange={(e) => setV(e.target.value)}
      onBlur={commit}
      onKeyDown={(e) => {
        if (e.key === 'Enter') (e.target as HTMLInputElement).blur()
        if (e.key === 'Escape') {
          setV(value)
          ;(e.target as HTMLInputElement).blur()
        }
      }}
      className={`h-7 ${wide ? 'w-20' : 'w-16'} rounded bg-ink-800 px-1.5 text-right text-[13px] tabular-nums text-ink-100 ring-1 ring-ink-700 focus:ring-gold-500/60 focus:outline-none`}
    />
  )
}

export function SpawnsView({ jump, onOpenNpc, onChanged }: { jump: Place & { token: number }; onOpenNpc: (id: number) => void; onChanged: () => void }) {
  const toast = useToast()
  const [filter, setFilter] = useState<SpawnFilter>({ q: jump.q ?? '', folder: '', kind: '' })
  const [qDraft, setQDraft] = useState(jump.q ?? '')
  const [page, setPage] = useState(0)
  const [data, setData] = useState<SpawnList | null>(null)
  const [adding, setAdding] = useState<SpawnRow | null>(null)
  const [bulkOp, setBulkOp] = useState<SpawnOp>('mulRespawn')
  const [bulkVal, setBulkVal] = useState('0.5')
  const [preview, setPreview] = useState<SpawnBulkResult | null>(null)
  const seq = useRef(0)

  const err = useCallback((e: unknown) => toast('err', e instanceof ApiError ? e.message : String(e)), [toast])

  const load = useCallback(() => {
    const my = ++seq.current
    api
      .spawnList(filter, page * PAGE, PAGE)
      .then((d) => {
        if (my === seq.current) setData(d)
      })
      .catch(err)
  }, [filter, page, err])

  useEffect(() => {
    load()
  }, [load])
  useReload(load)
  useEffect(() => {
    if (jump.q === undefined) return
    setQDraft(jump.q)
    setPage(0)
    setPreview(null)
    setFilter({ q: jump.q, folder: '', kind: '' })
  }, [jump])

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

  const edit = async (r: SpawnRow, field: string, v: string) => {
    try {
      await api.spawnEdit(r, { [field]: v })
      changed()
    } catch (e) {
      err(e)
      throw e
    }
  }

  const doPreview = async () => {
    try {
      setPreview(await api.spawnBulk(filter, bulkOp, Number(bulkVal.replace(',', '.')), true))
    } catch (e) {
      err(e)
    }
  }

  const doApply = async () => {
    try {
      const r = await api.spawnBulk(filter, bulkOp, Number(bulkVal.replace(',', '.')), false)
      toast('ok', tr('Изменено записей: {0} в {1} файлах. Перезапустите гейм-сервер.', r.changed, r.files))
      changed()
    } catch (e) {
      err(e)
    }
  }

  const rows = data?.rows ?? []
  const pages = data ? Math.max(1, Math.ceil(data.total / PAGE)) : 1
  const op = OPS.find((o) => o.value === bulkOp)

  return (
    <div className="h-full overflow-y-auto p-6">
      <div className="mx-auto max-w-6xl">
        <h1 className="mb-1 text-lg font-semibold text-ink-100">{tr('Спауны')}</h1>
        <p className="mb-3 text-xs text-ink-400">
          {trx('Все записи {0} из {1} одной таблицей. Значение в ячейке правится на месте (Enter — записать, Esc — отменить). Спауны сервер читает при старте — после правок перезапустите гейм-сервер. Точки и формы территорий двигаются на «Карте мира».', <code>&lt;npc&gt;</code>, <code>data/spawns</code>)}
        </p>

        <div className="mb-3 flex flex-wrap items-center gap-2">
          <div className="relative">
            <Search size={14} className="absolute left-2 top-2 text-ink-400" />
            <input
              value={qDraft}
              onChange={(e) => setQDraft(e.target.value)}
              placeholder={tr('id NPC, имя, зона или файл')}
              className="h-8 w-64 rounded-md bg-ink-800 pl-7 pr-2 text-[13px] text-ink-100 ring-1 ring-ink-600 focus:outline-none focus:ring-gold-500/60"
            />
          </div>
          <select title={tr('Показать спауны только из одной папки data/spawns')}
            value={filter.folder}
            onChange={(e) => {
              setPage(0)
              setFilter({ ...filter, folder: e.target.value })
            }}
            className="h-8 rounded-md bg-ink-800 px-2 text-[13px] text-ink-100 ring-1 ring-ink-600"
          >
            <option value="">{tr('Все регионы')}</option>
            {(data?.folders ?? []).map((f) => (
              <option key={f} value={f}>
                {f}
              </option>
            ))}
          </select>
          <Seg
            value={filter.kind}
            onChange={(k) => {
              setPage(0)
              setFilter({ ...filter, kind: k })
            }}
            options={[
              { value: '', label: tr('Все') },
              { value: 'territory', label: tr('Области'), title: tr('Мобы в территории или зоне') },
              { value: 'point', label: tr('Точки'), title: tr('NPC с собственными координатами') },
              { value: 'disabled', label: tr('Отключённые'), title: tr('enabled="false" у файла или spawnByDefault="false" у блока: сам сервер их не ставит, только скрипт') },
            ]}
          />
          <span className="text-xs text-ink-400">{data ? tr('{0} из {1}', data.total, data.all) : ''}</span>
        </div>

        <div className="mb-4 rounded-lg bg-ink-850 p-3 ring-1 ring-ink-700">
          <div className="mb-2 flex items-center gap-2 text-[13px] font-medium text-ink-100">
            <Wand2 size={15} className="text-gold-300" />{' '}{trx('Массово — ко всем найденным ({0})', data?.total ?? 0)}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <Seg
              value={bulkOp}
              onChange={(o) => {
                setBulkOp(o)
                setPreview(null)
              }}
              options={OPS.map((o) => ({ value: o.value, label: o.label, title: o.hint }))}
            />
            <input title={tr('Множитель (2 — вдвое больше) или точное значение — смотря что выбрано слева')}
              value={bulkVal}
              onChange={(e) => {
                setBulkVal(e.target.value)
                setPreview(null)
              }}
              className="h-8 w-20 rounded-md bg-ink-800 px-2 text-right text-[13px] tabular-nums text-ink-100 ring-1 ring-ink-600"
            />
            <Button title={tr('Показать список изменений. В файлы пока ничего не пишется')} disabled={!data?.total} onClick={() => void doPreview()}>
              {tr('Посмотреть, что изменится')}
            </Button>
            <span className="text-xs text-ink-400">{op?.hint}</span>
          </div>
          {preview && (
            <div className="mt-3 text-[13px] text-ink-200">
              <div>
                {trx('Найдено {0}: изменится {1} в {2} файлах, без изменений {3}, пропущено {4}{5}.', preview.matched, <b className="text-gold-300">{preview.changed}</b>, preview.files, preview.unchanged, preview.skipped, preview.skipped > 0 && bulkOp === 'mulRespawn' ? tr(' (у записи нет своего respawnDelay)') : '')}
              </div>
              {preview.examples.length > 0 && (
                <ul className="mt-1 space-y-0.5 text-xs text-ink-300">
                  {preview.examples.map((e, i) => (
                    <li key={i}>
                      {e.id} {e.name} — {e.from || '—'} → {e.to} <span className="text-ink-500">({e.file})</span>
                    </li>
                  ))}
                </ul>
              )}
              <div className="mt-2">
                <Button title={tr('Записать показанные изменения в файлы. Отменить можно в «Журнале»')} variant="primary" disabled={preview.changed === 0} onClick={() => void doApply()}>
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
                <th className="px-3 py-2 font-medium">NPC</th>
                <th className="px-3 py-2 font-medium">{tr('Где')}</th>
                <th className="px-3 py-2 text-right font-medium">{tr('Кол-во')}</th>
                <th className="px-3 py-2 text-right font-medium" title={tr('Секунды до возрождения')}>{tr('Респаун')}</th>
                <th className="px-3 py-2 text-right font-medium" title={tr('respawnRandom: случайная добавка')}>{tr('Разброс')}</th>
                <th className="px-3 py-2 text-right font-medium" title="chaseRange">{tr('Погоня')}</th>
                <th className="px-3 py-2" />
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <tr key={`${r.file}#${r.ord}`} className="border-t border-ink-700 hover:bg-ink-850">
                  <td className="px-3 py-1.5">
                    <button {...refOf('npc', r.id)} className="text-left text-ink-100 hover:text-gold-300" onClick={() => onOpenNpc(r.id)} title={tr('Карточка NPC')}>
                      <span className="tabular-nums text-ink-400">{r.id}</span> {r.name || <span className="text-red-300">{tr('нет на сервере')}</span>}
                    </button>
                    {r.disabled && (
                      <span className="ml-2">
                        <Badge tone="red">{tr('файл отключён')}</Badge>
                      </span>
                    )}
                    {r.period && (
                      <span className="ml-2">
                        <Badge>{r.period === 'day' ? tr('день') : tr('ночь')}</Badge>
                      </span>
                    )}
                  </td>
                  <td className="px-3 py-1.5 text-xs text-ink-300" title={r.file}>
                    {r.territory ? r.where || '—' : tr('точка {0}, {1}, {2}', r.x, r.y, r.z)}
                    <div className="text-ink-500">{r.file.replace('spawns/', '')}</div>
                  </td>
                  <td className="px-3 py-1.5 text-right">
                    <Cell value={r.count} placeholder="1" onCommit={(v) => edit(r, 'count', v)} />
                  </td>
                  <td className="px-3 py-1.5 text-right">
                    <Cell value={r.respawnDelay} wide placeholder="—" onCommit={(v) => edit(r, 'respawnDelay', v)} />
                  </td>
                  <td className="px-3 py-1.5 text-right">
                    <Cell value={r.respawnRandom} placeholder="—" onCommit={(v) => edit(r, 'respawnRandom', v)} />
                  </td>
                  <td className="px-3 py-1.5 text-right">
                    <Cell value={r.chaseRange} wide placeholder="—" onCommit={(v) => edit(r, 'chaseRange', v)} />
                  </td>
                  <td className="whitespace-nowrap px-3 py-1.5 text-right">
                    {r.territory && (
                      <Button variant="ghost" title={tr('Добавить NPC в этот блок')} onClick={() => setAdding(r)}>
                        <Plus size={14} />
                      </Button>
                    )}
                    {data?.canToggle && <Button
                      variant="ghost"
                      title={r.disabled ? tr('Включить файл') : tr('Отключить весь файл')}
                      onClick={async () => {
                        try {
                          await api.spawnToggle(r.file, r.disabled)
                          changed()
                        } catch (e) {
                          err(e)
                        }
                      }}
                    >
                      {r.disabled ? tr('вкл. файл') : tr('откл. файл')}
                    </Button>}
                    <Button
                      variant="ghost"
                      title={tr('Удалить запись')}
                      onClick={async () => {
                        if (!window.confirm(tr('Удалить {0} {1} из {2}?', r.id, r.name, r.file))) return
                        try {
                          await api.spawnDelete(r)
                          changed()
                        } catch (e) {
                          err(e)
                        }
                      }}
                    >
                      <Trash2 size={14} />
                    </Button>
                  </td>
                </tr>
              ))}
              {data && rows.length === 0 && (
                <tr>
                  <td colSpan={7} className="px-3 py-8 text-center text-ink-400">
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

      {adding && (
        <AddDialog
          row={adding}
          onClose={() => setAdding(null)}
          onDone={() => {
            setAdding(null)
            changed()
          }}
          onError={err}
        />
      )}
    </div>
  )
}

function AddDialog({ row, onClose, onDone, onError }: { row: SpawnRow; onClose: () => void; onDone: () => void; onError: (e: unknown) => void }) {
  const [id, setId] = useState('')
  const [count, setCount] = useState('1')
  const [resp, setResp] = useState(row.respawnDelay || '60')
  const go = async () => {
    try {
      await api.spawnAdd(row.file, row.spawnOrd, Number(id), Number(count), Number(resp))
      onDone()
    } catch (e) {
      onError(e)
    }
  }
  const field = 'mt-1 h-8 w-full rounded-md bg-ink-800 px-2 text-[13px] text-ink-100 ring-1 ring-ink-600 focus:outline-none'
  return (
    <div className="fixed inset-0 z-40 flex items-center justify-center bg-black/60" onClick={onClose}>
      <div className="w-96 rounded-lg bg-ink-850 p-5 ring-1 ring-ink-600" onClick={(e) => e.stopPropagation()}>
        <div className="mb-1 text-sm font-semibold text-ink-100">{tr('Добавить NPC в блок')}</div>
        <div className="mb-3 text-xs text-ink-400">
          {row.where || tr('без имени')} · {row.file.replace('spawns/', '')}
        </div>
        <div className="grid grid-cols-3 gap-3">
          <label className="text-xs text-ink-400">
            id NPC
            <input autoFocus className={field} value={id} onChange={(e) => setId(e.target.value)} />
          </label>
          <label className="text-xs text-ink-400">
            {tr('Количество')}
            <input className={field} value={count} onChange={(e) => setCount(e.target.value)} />
          </label>
          <label className="text-xs text-ink-400">
            {tr('Респаун, с')}
            <input className={field} value={resp} onChange={(e) => setResp(e.target.value)} />
          </label>
        </div>
        <div className="mt-4 flex justify-end gap-2">
          <Button title={tr('Закрыть, ничего не записывая')} onClick={onClose}>{tr('Отмена')}</Button>
          <Button title={tr('Добавить эту точку в файл спаунов')} variant="primary" disabled={!id.trim()} onClick={() => void go()}>
            {tr('Добавить')}
          </Button>
        </div>
      </div>
    </div>
  )
}
