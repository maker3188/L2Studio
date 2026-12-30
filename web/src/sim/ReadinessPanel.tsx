// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useState } from 'react'
import { AlertTriangle, CheckCircle2, CircleSlash, Loader2, RefreshCw, XCircle } from 'lucide-react'
import { api, ApiError, type ReadinessResult } from '../api'
import { Button } from '../ui'
import { tr, trx } from '../i18n'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
type St = ReadinessResult['sections'][number]['status']

const ICON: Record<St, JSX.Element> = {
  ok: <CheckCircle2 size={16} className="text-emerald-400" />,
  warn: <AlertTriangle size={16} className="text-amber-300" />,
  error: <XCircle size={16} className="text-red-400" />,
  skip: <CircleSlash size={16} className="text-ink-500" />,
}
const VERDICT = {
  ok: { text: tr('Можно открываться: проверки студии чистые'), cls: 'bg-emerald-500/10 text-emerald-300 ring-emerald-500/30' },
  warn: { text: tr('Есть предупреждения или непроверенные разделы — разберите их перед открытием'), cls: 'bg-amber-500/10 text-amber-300 ring-amber-500/30' },
  error: { text: tr('Открываться рано: есть ошибки'), cls: 'bg-red-500/10 text-red-300 ring-red-500/30' },
}

/** One traffic light over every check the studio has. */
export function ReadinessPanel() {
  const [res, setRes] = useState<ReadinessResult | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const load = useCallback(() => {
    setBusy(true)
    setErr(null)
    api
      .readiness()
      .then(setRes)
      .catch((e) => setErr(errText(e)))
      .finally(() => setBusy(false))
  }, [])
  useEffect(load, [load])

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-3">
        <Button title={tr('Проверить сервер ещё раз. Ничего не меняет')} onClick={load} disabled={busy}>
          {busy ? <Loader2 size={14} className="animate-spin" /> : <RefreshCw size={14} />}{' '}{tr('Перепроверить')}
        </Button>
        {res && <span className="text-[11px] text-ink-500">{trx('проверено {0}{1}', res.at.replace('T', ' '), res.dbUp ? '' : tr(' · база не запущена, часть разделов пропущена'))}</span>}
        {busy && <span className="text-[11px] text-ink-500">{tr('Проверка занимает несколько секунд…')}</span>}
      </div>
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
      {res && (
        <>
          <div className={`rounded-lg px-4 py-3 text-sm font-semibold ring-1 ${VERDICT[res.overall].cls}`}>
            {VERDICT[res.overall].text}
            <span className="ml-3 text-xs font-normal opacity-80">
              {trx('зелёных {0} · предупреждений {1} · ошибок {2}{3}', res.counts.ok, res.counts.warn, res.counts.error, res.counts.skip ? tr(' · пропущено {0}', res.counts.skip) : '')}
            </span>
          </div>
          <div className="rounded-lg ring-1 ring-ink-700">
            {res.sections.map((s) => (
              <div key={s.id} className="flex items-start gap-3 border-t border-ink-800 px-3 py-2 text-xs first:border-t-0">
                <span className="mt-0.5 shrink-0">{ICON[s.status]}</span>
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-baseline gap-2">
                    <span className="text-[13px] font-medium text-ink-100">{s.title}</span>
                    <span className="text-ink-400">{s.summary}</span>
                  </div>
                  {s.details.map((d, i) => (
                    <div key={i} className="text-[11px] text-ink-300">
                      {d}
                    </div>
                  ))}
                  {s.status !== 'ok' && <div className="text-[11px] text-ink-500">{trx('Где смотреть: {0}', s.where)}</div>}
                </div>
              </div>
            ))}
          </div>
          <div className="text-[11px] text-ink-500">
            {tr('Светофор собирает только то, что студия умеет проверить по файлам и базе. Живую игру он не заменяет: вход клиентом, квесты и осады по-прежнему надо пройти руками.')}
          </div>
        </>
      )}
    </div>
  )
}
