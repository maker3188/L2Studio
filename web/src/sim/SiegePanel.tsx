// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { Loader2 } from 'lucide-react'
import { api, ApiError, type SiegeCastle, type SiegeData } from '../api'
import { Badge } from '../ui'
import { Card, ChecksBox } from './BossPanel'
import { LOCALE, tr, trx } from '../i18n'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const nf = (n: number) => Math.round(n).toLocaleString(LOCALE)

const LABELS: Record<string, string> = {
  SiegeCycle: tr('Цикл осад, недель'),
  SiegeLength: tr('Длительность осады, мин'),
  MaxFlags: tr('Флагов на клан'),
  SiegeClanMinLevel: tr('Мин. уровень клана'),
  AttackerMaxClans: tr('Макс. атакующих кланов'),
  DefenderMaxClans: tr('Макс. защитников'),
  AttackerRespawn: tr('Респаун атакующих, сек'),
  BloodAllianceReward: tr('Blood Alliance за победу'),
}

export function SiegePanel(props: { onOpenNpc: (id: number) => void }) {
  const [d, setD] = useState<SiegeData | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [sel, setSel] = useState(0)
  const [busy, setBusy] = useState(false)

  const load = () => {
    setBusy(true)
    setErr(null)
    api
      .labSieges()
      .then(setD)
      .catch((e) => setErr(errText(e)))
      .finally(() => setBusy(false))
  }
  useEffect(load, [])

  if (err) return <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>
  if (!d) return <Loader2 className="animate-spin text-ink-400" size={18} />
  const c: SiegeCastle | undefined = d.castles[sel]
  const totalErr = d.castles.reduce((s, x) => s + x.errors, 0)
  const totalWarn = d.castles.reduce((s, x) => s + x.warnings, 0)

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-2 text-xs text-ink-300">
        <span>
          {trx('Сейчас {0} ({1})', d.now, d.zone)}
        </span>
        <Badge tone={totalErr ? 'red' : 'green'}>{trx('{0} ошибок', totalErr)}</Badge>
        <Badge tone={totalWarn ? 'gold' : 'neutral'}>{trx('{0} предупреждений', totalWarn)}</Badge>
        {!d.dbUp && <Badge tone="gold">{tr('БД не запущена — состояние замков не проверено')}</Badge>}
        <button title={tr('Перечитать состояние осад')} className="ml-auto text-ink-400 hover:text-gold-300" onClick={load} disabled={busy}>
          {busy ? tr('обновляю…') : tr('обновить')}
        </button>
      </div>
      {d.globalChecks.length > 0 && <ChecksBox checks={d.globalChecks} />}

      <div className="grid gap-3 @3xl:grid-cols-2">
        <Card title={tr('Правила осады')} hint="Siege.ini">
          <div className="grid grid-cols-2 gap-x-4 gap-y-0.5 text-xs">
            {Object.entries(d.global).map(([k, v]) => (
              <div key={k} className="flex justify-between gap-2">
                <span className="text-ink-400">{LABELS[k] ?? k}</span>
                <span className="font-mono text-ink-100">{v}</span>
              </div>
            ))}
          </div>
        </Card>
        <Card title={tr('Ближайшие осады')} hint={tr('по расписанию и датам в БД')}>
          <div className="max-h-40 space-y-0.5 overflow-y-auto text-xs">
            {d.calendar.slice(0, 18).map((e, i) => (
              <div key={i} className="flex gap-2">
                <span className="w-32 shrink-0 font-mono whitespace-nowrap text-ink-300">{e.start}</span>
                <span className="text-ink-100">{e.castle}</span>
                <span className="text-ink-500">{trx('до {0}', e.end.slice(-5))}</span>
                {e.concurrent > 1 && <span className="text-ink-500">{trx('· ещё {0} одновременно', e.concurrent - 1)}</span>}
              </div>
            ))}
          </div>
        </Card>
      </div>

      <div className="flex gap-4">
        <aside className="w-[190px] shrink-0 space-y-0.5">
          {d.castles.map((x, i) => (
            <button key={x.id} onClick={() => setSel(i)} className={`flex w-full items-center gap-2 rounded-md px-2 py-1.5 text-left text-xs ${sel === i ? 'bg-gold-900/60 text-gold-200' : 'text-ink-200 hover:bg-ink-800'}`}>
              <span className="flex-1">{x.name}</span>
              {x.errors > 0 && <Badge tone="red">{x.errors}</Badge>}
              {x.warnings > 0 && <Badge tone="gold">{x.warnings}</Badge>}
              {x.errors === 0 && x.warnings === 0 && <span className="text-emerald-400">✓</span>}
            </button>
          ))}
        </aside>
        {c && (
          <div className="min-w-0 flex-1 space-y-3">
            <div className="flex flex-wrap items-center gap-2">
              <span className="text-[17px] font-semibold text-ink-100">{c.name}</span>
              <Badge>id {c.id}</Badge>
              <Badge tone={c.schedule.enabled ? 'green' : 'red'}>{c.schedule.enabled ? tr('осады включены') : tr('осады выключены')}</Badge>
              <span className="text-xs text-ink-400">
                {trx('по расписанию: {0}, {1}:00', c.schedule.day, c.schedule.hour)}
              </span>
            </div>
            <ChecksBox checks={c.checks} okText={tr('Проблем с конфигурацией замка не найдено')} />
            <div className="grid gap-3 @3xl:grid-cols-2">
              <Card title={tr('Состояние в БД')}>
                {c.state ? (
                  <div className="space-y-0.5 text-xs text-ink-200">
                    <Row k={tr('Владелец')} v={c.state.owner ?? tr('никто (замок у NPC)')} />
                    <Row k={tr('Следующая осада')} v={c.state.siegeDate ? `${c.state.siegeDate}${c.state.siegeInDays !== undefined ? tr(' (через {0} дн.)', c.state.siegeInDays.toFixed(1)) : ''}` : tr('не назначена')} />
                    <Row k={tr('Регистрация')} v={c.state.registrationClosed ? tr('закрыта') : tr('открыта')} />
                    <Row k={tr('Налог / казна')} v={tr('{0}% / {1} адены', c.state.tax, nf(c.state.treasury))} />
                    <Row k={tr('Заявки: атака / защита / ждут')} v={`${c.state.clans[1] ?? 0} / ${c.state.clans[0] ?? 0} / ${c.state.clans[2] ?? 0}`} />
                    <Row k={tr('Нанято наёмников')} v={`${c.state.guards}${c.maxMercenaries ? tr(' из {0}', c.maxMercenaries) : ''}`} />
                    <Row k={tr('Улучшения: двери / ловушки / функции')} v={`${c.state.doorUpgrades} / ${c.state.trapUpgrades} / ${c.state.functions}`} />
                  </div>
                ) : (
                  <div className="text-xs text-ink-400">{tr('Нет данных (БД не запущена или замка нет в таблице castle).')}</div>
                )}
                <div className="mt-2 text-[11px] text-ink-500">{trx('Следующие по циклу: {0}', c.upcoming.slice(0, 4).join(' · '))}</div>
              </Card>
              <Card title={tr('Поле боя')}>
                <div className="space-y-0.5 text-xs text-ink-200">
                  <Row k={tr('Двери и стены')} v={tr('{0} шт. (стен {1})', c.doors.count, c.doors.walls)} />
                  <Row k={tr('Общее HP дверей')} v={nf(c.doors.hpTotal)} />
                  <Row k={tr('Зоны')} v={Object.entries(c.zones).map(([k, v]) => `${k} ×${v}`).join(', ') || '—'} />
                  <Row k={tr('NPC замка')} v={tr('{0} шт. ({1} видов)', c.npcTotal, c.npcs.length)} />
                </div>
              </Card>
            </div>
            <Card title={tr('Башни')} hint={tr('Siege.ini — разрушение огненных включает ловушки')}>
              <table className="w-full text-xs">
                <thead className="text-left text-ink-500">
                  <tr>
                    <th className="py-0.5 font-normal">{tr('Ключ')}</th>
                    <th className="font-normal">NPC</th>
                    <th className="font-normal">{tr('Координаты')}</th>
                    <th className="font-normal">{tr('В поле боя')}</th>
                    <th className="font-normal">{tr('Зоны ловушек')}</th>
                  </tr>
                </thead>
                <tbody>
                  {c.towers.map((t) => (
                    <tr key={t.key} className="border-t border-ink-800">
                      <td className="py-0.5 font-mono text-ink-300">{t.key}</td>
                      <td className="text-ink-100">
                        <button {...refOf('npc', t.npcId)} className="hover:text-gold-300" onClick={() => props.onOpenNpc(t.npcId)}>
                          {t.npcName ?? <span className="text-red-300">{trx('нет {0}', t.npcId)}</span>}
                        </button>
                      </td>
                      <td className="font-mono text-ink-400">
                        {t.x}, {t.y}, {t.z}
                      </td>
                      <td className={t.inBattlefield ? 'text-emerald-400' : 'text-red-300'}>{t.inBattlefield ? tr('да') : tr('НЕТ')}</td>
                      <td className="font-mono text-ink-300">{t.trapZones.length ? t.trapZones.map((z) => `${z.id}${z.name ? '' : '✗'}`).join(' ') : '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </Card>
            <Card title={tr('NPC замка')} hint={`spawns/Castles/${c.name}.xml`}>
              <div className="flex flex-wrap gap-1.5">
                {c.npcs.map((n) => (
                  <button key={n.id} {...refOf('npc', n.id)} className="rounded bg-ink-900 px-1.5 py-0.5 text-[11px] text-ink-200 ring-1 ring-ink-700 hover:text-gold-300" onClick={() => props.onOpenNpc(n.id)} title={`${n.type ?? '?'} · id ${n.id}`}>
                    {n.name ?? `#${n.id}`}
                    {n.count > 1 && <span className="text-ink-500"> ×{n.count}</span>}
                  </button>
                ))}
              </div>
            </Card>
          </div>
        )}
      </div>
    </div>
  )
}

function Row(props: { k: string; v: string }) {
  return (
    <div className="flex justify-between gap-3">
      <span className="text-ink-400">{props.k}</span>
      <span className="text-right text-ink-100">{props.v}</span>
    </div>
  )
}
