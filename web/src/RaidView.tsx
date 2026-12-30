// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useState } from 'react'
import { Plus, RotateCcw, Trash2, TriangleAlert } from 'lucide-react'
import { api, ApiError, type RaidBoss, type RaidBulkResult, type RaidList } from './api'
import { Badge, Button, Seg, useToast } from './ui'
import { tr, trx } from './i18n'
import { useReload } from './nav/nav'
import type { Place } from './nav/model'
import { refOf } from './nav/refs'

const h = (sec?: number) => (sec === undefined ? '' : tr('{0} ч', (sec / 3600).toFixed(sec % 3600 === 0 ? 0 : 1)))

function Cell({ value, onCommit, w = 'w-24' }: { value: string; onCommit: (v: string) => Promise<void>; w?: string }) {
  const [v, setV] = useState(value)
  useEffect(() => setV(value), [value])
  return (
    <input title={tr('Enter или щелчок мимо поля — записать, Esc — вернуть как было')}
      value={v}
      onChange={(e) => setV(e.target.value)}
      onBlur={() => {
        if (v.trim() !== value) void onCommit(v.trim()).catch(() => setV(value))
      }}
      onKeyDown={(e) => {
        if (e.key === 'Enter') (e.target as HTMLInputElement).blur()
        if (e.key === 'Escape') {
          setV(value)
          ;(e.target as HTMLInputElement).blur()
        }
      }}
      className={`h-7 ${w} rounded bg-ink-800 px-1.5 text-right text-[13px] tabular-nums text-ink-100 ring-1 ring-ink-700 focus:outline-none focus:ring-gold-500/60`}
    />
  )
}

export function RaidView({ jump, onOpenNpc }: { jump: Place & { token: number }; onOpenNpc: (id: number) => void }) {
  const toast = useToast()
  const [data, setData] = useState<RaidList | null>(null)
  const [adding, setAdding] = useState<RaidBoss | null>(null)
  const [op, setOp] = useState<'mulRespawn' | 'setRespawn'>('mulRespawn')
  const [val, setVal] = useState('0.5')
  const [prev, setPrev] = useState<RaidBulkResult | null>(null)
  const [q, setQ] = useState(jump.q ?? '')
  const [only, setOnly] = useState<'all' | 'spawn' | 'free'>('all')

  const err = useCallback((e: unknown) => toast('err', e instanceof ApiError ? e.message : String(e)), [toast])
  const load = useCallback(() => {
    api.raidList().then(setData).catch(err)
  }, [err])
  useEffect(load, [load])
  useReload(load)
  useEffect(() => {
    if (jump.q === undefined) return
    setQ(jump.q)
    setOnly('all')
  }, [jump])

  const edit = async (b: RaidBoss, field: string, v: string) => {
    try {
      await api.raidEdit(b.id, { [field]: v })
      toast('ok', tr('{0}: записано. Перезапустите гейм-сервер.', b.name))
      setPrev(null)
      load()
    } catch (e) {
      err(e)
      throw e
    }
  }

  const bosses = (data?.bosses ?? []).filter((b) => {
    if (only === 'spawn' && !b.hasSpawn) return false
    if (only === 'free' && b.hasSpawn) return false
    if (!q.trim()) return true
    return /^\d+$/.test(q.trim()) ? String(b.id).startsWith(q.trim()) : b.name.toLowerCase().includes(q.trim().toLowerCase())
  })

  const preview = async () => {
    try {
      setPrev(await api.raidBulk(op, Number(val.replace(',', '.')), true))
    } catch (e) {
      err(e)
    }
  }
  const apply = async () => {
    try {
      const r = await api.raidBulk(op, Number(val.replace(',', '.')), false)
      toast('ok', tr('Изменено боссов: {0}. Перезапустите гейм-сервер.', r.changed))
      setPrev(null)
      load()
    } catch (e) {
      err(e)
    }
  }

  if (!data) return null
  const canEdit = data.dbUp || data.source === 'files'
  return (
    <div className="h-full overflow-y-auto p-6">
      <div className="mx-auto max-w-6xl">
        <h1 className="mb-1 text-lg font-semibold text-ink-100">{tr('Рейд-боссы')}</h1>
        <p className="mb-3 text-xs text-ink-400">
          {data.source === 'files' ? trx('Файлы {0}: где стоит босс, сколько их, респаун и разброс (секунды). Гейм-сервер читает их при старте, поэтому после правок его нужно перезапустить. Каждую правку можно отменить в «Журнале». Таймеры и HP — в таблице {1}. Эпические боссы — в «Лаборатории → Эпики и боссы».', <code>spawns/</code>, <code>npc_respawns</code>) : trx('Таблица {0}: где стоит босс, сколько их, респаун и случайная добавка (секунды). Гейм-сервер читает её при старте, поэтому после правок его нужно перезапустить. Перед каждой записью студия делает копию базы. Эпические боссы — в «Лаборатории → Эпики и боссы».', <code>raidboss_spawnlist</code>)}
        </p>

        {!data.dbUp && (
          <div className="mb-3 flex items-start gap-2 rounded-lg bg-gold-500/10 p-3 text-[13px] text-gold-300">
            <TriangleAlert size={16} className="mt-0.5 shrink-0" />{' '}{data.source === 'files' ? tr('База не запущена: место и респаун править можно, но кто из боссов сейчас убит — неизвестно.') : tr('База не запущена — запустите её на вкладке «Сервер». Список без неё показывает только боссов из файлов сервера.')}
          </div>
        )}
        {data.gameOnline && (
          <div className="mb-3 rounded-lg bg-ink-850 p-3 text-xs text-ink-300 ring-1 ring-ink-700">
            {data.source === 'files' ? tr('Гейм-сервер сейчас работает. Правки вступят в силу после его перезапуска.') : tr('Гейм-сервер сейчас работает. Правки в таблице вступят в силу после его перезапуска; при остановке он перезапишет только таймеры и HP.')}
          </div>
        )}

        <div className="mb-3 flex flex-wrap items-center gap-2">
          <input
            value={q}
            onChange={(e) => setQ(e.target.value)}
            placeholder={tr('id или имя босса')}
            className="h-8 w-56 rounded-md bg-ink-800 px-2 text-[13px] text-ink-100 ring-1 ring-ink-600 focus:outline-none focus:ring-gold-500/60"
          />
          <Seg
            value={only}
            onChange={setOnly}
            options={[
              { value: 'all', label: tr('Все') },
              { value: 'spawn', label: tr('Со спауном') },
              { value: 'free', label: tr('Без спауна') },
            ]}
          />
          <span className="text-xs text-ink-400">{trx('{0} из {1}', bosses.length, data.bosses.length)}</span>
          <div className="flex-1" />
          <Button
            disabled={!data.dbUp || data.gameOnline}
            title={data.gameOnline ? tr('Сначала остановите гейм-сервер: он сам пишет таймеры при остановке') : tr('respawn_time = 0: все боссы появятся при старте')}
            onClick={async () => {
              if (!window.confirm(tr('Сбросить таймеры всех боссов? При следующем старте сервера все они появятся сразу.'))) return
              try {
                toast('ok', (await api.raidReset()).summary)
                load()
              } catch (e) {
                err(e)
              }
            }}
          >
            <RotateCcw size={14} />{' '}{tr('Сбросить таймеры')}
          </Button>
        </div>

        <div className="mb-4 rounded-lg bg-ink-850 p-3 ring-1 ring-ink-700">
          <div className="mb-2 text-[13px] font-medium text-ink-100">{tr('Респаун всем боссам со спауном')}</div>
          <div className="flex flex-wrap items-center gap-2">
            <Seg
              value={op}
              onChange={(o) => {
                setOp(o)
                setPrev(null)
              }}
              options={[
                { value: 'mulRespawn', label: tr('Респаун ×'), title: tr('Множитель респауна и разброса: 0.5 — вдвое быстрее') },
                { value: 'setRespawn', label: tr('Респаун ='), title: tr('Одно значение в секундах всем (разброс не меняется)') },
              ]}
            />
            <input title={tr('Множитель (0.5 — вдвое меньше) или точное значение — смотря что выбрано слева')}
              value={val}
              onChange={(e) => {
                setVal(e.target.value)
                setPrev(null)
              }}
              className="h-8 w-24 rounded-md bg-ink-800 px-2 text-right text-[13px] tabular-nums text-ink-100 ring-1 ring-ink-600"
            />
            <Button title={tr('Показать список изменений. В файлы пока ничего не пишется')} disabled={!canEdit} onClick={() => void preview()}>
              {tr('Посмотреть, что изменится')}
            </Button>
            <span className="text-xs text-ink-400">{tr('Для ×: 0.5 — вдвое быстрее, 2 — вдвое дольше. Для «=» значение в секундах (86400 = сутки).')}</span>
          </div>
          {prev && (
            <div className="mt-3 text-[13px] text-ink-200">
              {tr('Изменится боссов:')}{' '}<b className="text-gold-300">{prev.changed}</b>
              <ul className="mt-1 space-y-0.5 text-xs text-ink-300">
                {prev.examples.map((e) => (
                  <li key={e.id}>
                    {trx('{0} {1}: респаун {2} → {3}, разброс {4} → {5}', e.id, e.name, h(e.delayFrom), h(e.delayTo), h(e.randomFrom), h(e.randomTo))}
                  </li>
                ))}
              </ul>
              <div className="mt-2">
                <Button title={tr('Записать показанные изменения в файлы. Отменить можно в «Журнале»')} variant="primary" disabled={prev.changed === 0} onClick={() => void apply()}>
                  {trx('Применить к {0}', prev.changed)}
                </Button>
              </div>
            </div>
          )}
        </div>

        <div className="overflow-hidden rounded-lg ring-1 ring-ink-700">
          <table className="w-full text-left text-[13px]">
            <thead className="bg-ink-850 text-xs text-ink-400">
              <tr>
                <th className="px-3 py-2 font-medium">{tr('Босс')}</th>
                <th className="px-3 py-2 text-right font-medium">{tr('Кол-во')}</th>
                <th className="px-3 py-2 text-right font-medium">x</th>
                <th className="px-3 py-2 text-right font-medium">y</th>
                <th className="px-3 py-2 text-right font-medium">z</th>
                <th className="px-3 py-2 text-right font-medium" title={tr('Секунды до возрождения')}>{tr('Респаун, с')}</th>
                <th className="px-3 py-2 text-right font-medium" title={tr('Случайная добавка к респауну, секунды')}>{tr('Разброс, с')}</th>
                <th className="px-3 py-2 font-medium">{tr('Состояние')}</th>
                <th className="px-3 py-2" />
              </tr>
            </thead>
            <tbody>
              {bosses.map((b) => (
                <tr key={b.id} className="border-t border-ink-700 hover:bg-ink-850">
                  <td className="px-3 py-1.5">
                    <button {...refOf('npc', b.id)} className="text-left text-ink-100 hover:text-gold-300" onClick={() => onOpenNpc(b.id)} title={tr('Карточка NPC')}>
                      <span className="tabular-nums text-ink-400">{b.id}</span> {b.name}
                    </button>
                    {b.level && <span className="ml-2 text-xs text-ink-400">{trx('ур. {0}', b.level)}</span>}
                  </td>
                  {b.hasSpawn ? (
                    <>
                      <td className="px-3 py-1.5 text-right">
                        <Cell w="w-14" value={String(b.amount ?? '')} onCommit={(v) => edit(b, 'amount', v)} />
                      </td>
                      <td className="px-3 py-1.5 text-right">
                        <Cell value={String(b.x ?? '')} onCommit={(v) => edit(b, 'x', v)} />
                      </td>
                      <td className="px-3 py-1.5 text-right">
                        <Cell value={String(b.y ?? '')} onCommit={(v) => edit(b, 'y', v)} />
                      </td>
                      <td className="px-3 py-1.5 text-right">
                        <Cell w="w-20" value={String(b.z ?? '')} onCommit={(v) => edit(b, 'z', v)} />
                      </td>
                      <td className="px-3 py-1.5 text-right">
                        <Cell value={String(b.delay ?? '')} onCommit={(v) => edit(b, 'delay', v)} />
                        <div className="text-[11px] text-ink-500">{h(b.delay)}</div>
                      </td>
                      <td className="px-3 py-1.5 text-right">
                        <Cell value={String(b.random ?? '')} onCommit={(v) => edit(b, 'random', v)} />
                        <div className="text-[11px] text-ink-500">{h(b.random)}</div>
                      </td>
                      <td className="px-3 py-1.5">
                        {b.state === 'dead' ? <Badge tone="gold">{trx('до {0}', b.respawnAt)}</Badge> : <Badge tone="green">{tr('стоит')}</Badge>}
                      </td>
                      <td className="px-3 py-1.5 text-right">
                        <Button
                          variant="ghost"
                          title={tr('Удалить спаун')}
                          onClick={async () => {
                            if (!window.confirm(tr('Удалить спаун босса {0} {1}?', b.id, b.name))) return
                            try {
                              await api.raidDelete(b.id)
                              load()
                            } catch (e) {
                              err(e)
                            }
                          }}
                        >
                          <Trash2 size={14} />
                        </Button>
                      </td>
                    </>
                  ) : (
                    <>
                      <td colSpan={7} className="px-3 py-1.5 text-xs text-ink-500">
                        {data.source === 'files' ? tr('нет в spawns/ — если босса не ставит скрипт, он не появляется') : data.dbUp ? tr('нет строки в raidboss_spawnlist — босс не появляется') : tr('спаун неизвестен: база не запущена')}
                      </td>
                      <td className="px-3 py-1.5 text-right">
                        <Button variant="ghost" disabled={!canEdit} title={tr('Добавить спаун')} onClick={() => setAdding(b)}>
                          <Plus size={14} />{' '}{tr('спаун')}
                        </Button>
                      </td>
                    </>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
      {adding && (
        <AddDialog
          boss={adding}
          onClose={() => setAdding(null)}
          onDone={() => {
            setAdding(null)
            load()
          }}
          onError={err}
        />
      )}
    </div>
  )
}

function AddDialog({ boss, onClose, onDone, onError }: { boss: RaidBoss; onClose: () => void; onDone: () => void; onError: (e: unknown) => void }) {
  const [f, setF] = useState({ x: '', y: '', z: '', delay: '86400', random: '43200' })
  const field = 'mt-1 h-8 w-full rounded-md bg-ink-800 px-2 text-[13px] text-ink-100 ring-1 ring-ink-600 focus:outline-none'
  const go = async () => {
    try {
      await api.raidAdd({ id: boss.id, x: Number(f.x), y: Number(f.y), z: Number(f.z), delay: Number(f.delay), random: Number(f.random) })
      onDone()
    } catch (e) {
      onError(e)
    }
  }
  return (
    <div className="fixed inset-0 z-40 flex items-center justify-center bg-black/60" onClick={onClose}>
      <div className="w-[26rem] rounded-lg bg-ink-850 p-5 ring-1 ring-ink-600" onClick={(e) => e.stopPropagation()}>
        <div className="mb-1 text-sm font-semibold text-ink-100">{trx('Спаун босса {0}', boss.name)}</div>
        <div className="mb-3 text-xs text-ink-400">{tr('Координаты можно взять в игре командой /loc или с «Карты мира».')}</div>
        <div className="grid grid-cols-3 gap-3">
          {(['x', 'y', 'z'] as const).map((k) => (
            <label key={k} className="text-xs text-ink-400">
              {k}
              <input autoFocus={k === 'x'} className={field} value={f[k]} onChange={(e) => setF({ ...f, [k]: e.target.value })} />
            </label>
          ))}
          <label className="col-span-2 text-xs text-ink-400">
            {tr('Респаун, с')}
            <input className={field} value={f.delay} onChange={(e) => setF({ ...f, delay: e.target.value })} />
          </label>
          <label className="text-xs text-ink-400">
            {tr('Разброс, с')}
            <input className={field} value={f.random} onChange={(e) => setF({ ...f, random: e.target.value })} />
          </label>
        </div>
        <div className="mt-4 flex justify-end gap-2">
          <Button title={tr('Закрыть, ничего не записывая')} onClick={onClose}>{tr('Отмена')}</Button>
          <Button title={tr('Добавить рейд-босса с этими координатами и респауном')} variant="primary" disabled={!f.x.trim() || !f.y.trim() || !f.z.trim()} onClick={() => void go()}>
            {tr('Добавить')}
          </Button>
        </div>
      </div>
    </div>
  )
}
