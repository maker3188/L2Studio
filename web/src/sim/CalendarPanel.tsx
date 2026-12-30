// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { AlertTriangle, Loader2 } from 'lucide-react'
import { api, ApiError, type CalendarEvent, type CalendarResult } from '../api'
import { Badge, Seg } from '../ui'
import { tr } from '../i18n'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const KIND: Record<CalendarEvent['kind'], { label: string; tone: 'red' | 'gold' | 'blue' | 'green' | 'neutral' }> = {
  siege: { label: tr('осада'), tone: 'red' },
  boss: { label: tr('эпик'), tone: 'gold' },
  raid: { label: tr('рейд'), tone: 'gold' },
  olympiad: { label: tr('олимпиада'), tone: 'blue' },
  reset: { label: tr('сброс'), tone: 'neutral' },
}
type Days = '7' | '30' | '60'

/** Everything that will happen on the server in the next N days. */
export function CalendarPanel() {
  const [days, setDays] = useState<Days>('30')
  const [res, setRes] = useState<CalendarResult | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [hide, setHide] = useState<Record<string, boolean>>({ reset: true })

  useEffect(() => {
    setBusy(true)
    setErr(null)
    api
      .calendarSim(Number(days))
      .then(setRes)
      .catch((e) => setErr(errText(e)))
      .finally(() => setBusy(false))
  }, [days])

  const shown = (res?.events ?? []).filter((e) => !hide[e.kind])
  let lastDay = ''
  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-3 text-xs text-ink-300">
        <Seg<Days> value={days} onChange={setDays} options={[{ value: '7', label: tr('7 дней') }, { value: '30', label: tr('30 дней') }, { value: '60', label: tr('60 дней') }]} />
        {(Object.keys(KIND) as CalendarEvent['kind'][]).map((k) => (
          <label key={k} className="flex cursor-pointer items-center gap-1">
            <input type="checkbox" className="accent-gold-500" checked={!hide[k]} onChange={(e) => setHide({ ...hide, [k]: !e.target.checked })} />
            {KIND[k].label}
          </label>
        ))}
        {busy && <Loader2 size={14} className="animate-spin" />}
      </div>
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
      {res && (
        <>
          {res.notes.map((n, i) => (
            <div key={i} className="text-[11px] text-ink-500">
              {n}
            </div>
          ))}
          <div className="rounded-lg ring-1 ring-ink-700">
            {shown.length === 0 && <div className="p-3 text-xs text-ink-400">{tr('Событий нет.')}</div>}
            {shown.map((e, i) => {
              const day = e.when.slice(0, 10)
              const head = day !== lastDay
              lastDay = day
              return (
                <div key={i}>
                  {head && <div className="bg-ink-800 px-3 py-1 text-[11px] font-semibold text-gold-300">{day}</div>}
                  <div className="flex items-start gap-3 border-t border-ink-800 px-3 py-1.5 text-xs">
                    <span className="w-12 shrink-0 font-mono text-ink-300">{e.when.slice(11)}</span>
                    <Badge tone={KIND[e.kind].tone}>{KIND[e.kind].label}</Badge>
                    <div className="min-w-0 flex-1">
                      <div className="text-ink-100">{e.title}</div>
                      {e.detail && <div className="text-[11px] text-ink-500">{e.detail}</div>}
                      {e.conflict && (
                        <div className="mt-0.5 flex items-center gap-1 text-[11px] text-amber-300">
                          <AlertTriangle size={12} /> {e.conflict}
                        </div>
                      )}
                    </div>
                  </div>
                </div>
              )
            })}
          </div>
        </>
      )}
    </div>
  )
}
