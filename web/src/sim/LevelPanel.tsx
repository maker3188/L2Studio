// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { Loader2 } from 'lucide-react'
import { api, ApiError, type LevelSimResult } from '../api'
import { Button } from '../ui'
import { ChecksBox } from './BossPanel'
import { LOCALE, tr, trx } from '../i18n'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const nf = (n: number) => Math.round(n).toLocaleString(LOCALE)
const hours = (h: number) => (h < 1 ? tr('{0} мин', Math.round(h * 60)) : h < 48 ? tr('{0} ч', h.toFixed(1)) : tr('{0} дн', (h / 24).toFixed(1)))
const inputCls = 'h-7 rounded bg-ink-900 px-2 font-mono text-xs text-ink-100 ring-1 ring-ink-600 outline-none focus:ring-gold-500'

/** Levelling curve: best mob per level, kills and time per level, holes and cliffs. */
export function LevelPanel(props: { onOpenNpc: (id: number) => void }) {
  const [above, setAbove] = useState('2')
  const [below, setBelow] = useState('5')
  const [kph, setKph] = useState('600')
  const [res, setRes] = useState<LevelSimResult | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const run = () => {
    setBusy(true)
    setErr(null)
    api
      .levelSim(Number(above) || 0, Number(below) || 0)
      .then(setRes)
      .catch((e) => setErr(errText(e)))
      .finally(() => setBusy(false))
  }
  useEffect(run, [])

  const perHour = Math.max(1, Number(kph) || 1)
  const rows = res?.rows ?? []
  const maxKills = Math.max(1, ...rows.map((r) => r.kills ?? 0))
  let acc = 0
  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-3 text-xs text-ink-300">
        <label className="flex items-center gap-1.5">
          {trx('Моб выше игрока до{0} ур.', <input className={`${inputCls} w-12`} value={above} onChange={(e) => setAbove(e.target.value.replace(/\D/g, ''))} />)}
        </label>
        <label className="flex items-center gap-1.5">
          {trx('и ниже до{0} ур.', <input className={`${inputCls} w-12`} value={below} onChange={(e) => setBelow(e.target.value.replace(/\D/g, ''))} />)}
        </label>
        <label className="flex items-center gap-1.5" title={tr('Сколько мобов игрок убивает за час (соло ≈ 400–800, пати больше)')}>
          {tr('Убийств в час')}
          <input className={`${inputCls} w-16`} value={kph} onChange={(e) => setKph(e.target.value.replace(/\D/g, ''))} />
        </label>
        <Button title={tr('Посчитать заново с этими числами. Файлы не меняются')} onClick={run} disabled={busy}>
          {busy ? <Loader2 size={13} className="animate-spin" /> : null}{' '}{tr('Пересчитать')}
        </Button>
      </div>
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
      {res && (
        <>
          <div className="text-sm text-ink-100">
            {trx('Рейт опыта {0}{1} · всего {2} убийств до {3} уровня ≈ {4} чистой охоты', <b>×{res.rateXp}</b>, res.dynamic ? tr(' (динамические рейты по уровням)') : '', <b>{nf(res.totalKills)}</b>, res.maxLevel, <b>{hours(res.totalKills / perHour)}</b>)}
            <span>{' '}{tr('· адены по пути:')}{' '}<b>{nf(res.totalAdena)}</b></span>
            <span className="text-xs text-ink-500">{' '}{trx('· мобов в расчёте: {0}', res.mobs)}</span>
          </div>
          <ChecksBox checks={res.checks} />
          <div className="overflow-x-auto rounded-lg ring-1 ring-ink-700">
            <table className="w-full text-xs">
              <thead className="bg-ink-800 text-left text-ink-400">
                <tr>
                  <th className="px-2 py-1.5 font-normal">{tr('Ур.')}</th>
                  <th className="px-2 py-1.5 text-right font-normal">{tr('Опыта до следующего')}</th>
                  <th className="px-2 py-1.5 font-normal">{tr('Лучший моб')}</th>
                  <th className="px-2 py-1.5 text-right font-normal">{tr('Опыта за убийство')}</th>
                  <th className="px-2 py-1.5 text-right font-normal">{tr('Убийств')}</th>
                  <th className="px-2 py-1.5 text-right font-normal" title={tr('Средняя адена с убийства лучшего моба по формуле дропа')}>{tr('Адены/убийство')}</th>
                  <th className="px-2 py-1.5 text-right font-normal">{tr('Адены в час')}</th>
                  <th className="px-2 py-1.5 font-normal" style={{ width: '22%' }}>
                    {tr('Время · накопленно')}
                  </th>
                </tr>
              </thead>
              <tbody>
                {rows.map((r) => {
                  acc += (r.kills ?? 0) / perHour
                  return (
                    <tr key={r.level} className={`border-t border-ink-800 ${r.best ? 'hover:bg-ink-800/50' : 'bg-red-500/10'}`}>
                      <td className="px-2 py-1 font-mono text-ink-100">{r.level}</td>
                      <td className="px-2 py-1 text-right font-mono text-ink-400">{nf(r.toNext)}</td>
                      <td className="px-2 py-1">
                        {r.best ? (
                          <span className="flex items-center gap-2">
                            <button {...refOf('npc', r.best!.id)} className="text-ink-100 hover:text-gold-300" onClick={() => props.onOpenNpc(r.best!.id)}>
                              {r.best.name}
                            </button>
                            <span className="text-ink-500">{trx('ур. {0} · HP {1} · спаунов {2}', r.best.level, nf(r.best.hp), r.best.spawns)}</span>
                          </span>
                        ) : (
                          <span className="text-red-300">{tr('нет подходящих мобов')}</span>
                        )}
                      </td>
                      <td className="px-2 py-1 text-right font-mono text-ink-200">{r.best ? nf(r.best.expPerKill) : '—'}</td>
                      <td className="px-2 py-1 text-right font-mono text-ink-100">{r.kills !== undefined ? nf(r.kills) : '—'}</td>
                      <td className="px-2 py-1 text-right font-mono text-ink-300">{r.best?.adenaPerKill !== undefined ? nf(r.best.adenaPerKill) : '—'}</td>
                      <td className="px-2 py-1 text-right font-mono text-ink-300">{r.best?.adenaPerKill !== undefined ? nf(r.best.adenaPerKill * perHour) : '—'}</td>
                      <td className="px-2 py-1">
                        {r.kills !== undefined && (
                          <span className="flex items-center gap-2">
                            <span className="h-2 rounded bg-gold-500/70" style={{ width: `${Math.max(2, (r.kills / maxKills) * 90)}px` }} />
                            <span className="font-mono text-ink-300">{hours(r.kills / perHour)}</span>
                            <span className="font-mono text-ink-500">{hours(acc)}</span>
                          </span>
                        )}
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        </>
      )}
    </div>
  )
}
