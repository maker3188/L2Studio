// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { AlertTriangle, Info, Loader2, XCircle } from 'lucide-react'
import { api, ApiError, type ClickerResult } from '../api'
import { Badge, Seg } from '../ui'
import { tr, trx } from '../i18n'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
type Mode = 'problems' | 'all'

/** S2.1: presses every button of every NPC dialog (statically) and reports where it leads. */
export function ClickerPanel(props: { onOpenNpc: (id: number) => void }) {
  const [text, setText] = useState('')
  const [q, setQ] = useState('')
  const [mode, setMode] = useState<Mode>('problems')
  const [res, setRes] = useState<ClickerResult | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    const h = window.setTimeout(() => setQ(text.trim()), 250)
    return () => window.clearTimeout(h)
  }, [text])
  useEffect(() => {
    setBusy(true)
    setErr(null)
    api
      .clickerSim(q, mode === 'problems')
      .then(setRes)
      .catch((e) => setErr(errText(e)))
      .finally(() => setBusy(false))
  }, [q, mode])

  const s = res?.summary
  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-3 text-xs text-ink-300">
        <input
          value={text}
          onChange={(e) => setText(e.target.value)}
          placeholder={tr('id, имя или тип NPC')}
          className="h-8 w-56 rounded-md bg-ink-900 px-2 text-[13px] text-ink-100 ring-1 ring-ink-700 focus:outline-none focus:ring-gold-500"
        />
        <Seg<Mode> value={mode} onChange={setMode} options={[{ value: 'problems', label: tr('Только проблемы') }, { value: 'all', label: tr('Все') }]} />
        {busy && <Loader2 size={14} className="animate-spin" />}
      </div>
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
      {s && (
        <div className="grid grid-cols-2 gap-2 text-xs @md:grid-cols-4">
          <Stat label={tr('NPC с диалогом')} value={tr('{0} из {1}', s.withDialog, s.npcs)} />
          <Stat label={tr('Страниц / кнопок')} value={`${s.pages} / ${s.buttons}`} />
          <Stat label={tr('NPC с ошибками')} value={String(s.npcsWithErrors)} tone={s.npcsWithErrors ? 'red' : undefined} />
          <Stat label={tr('Только предупреждения')} value={String(s.npcsWithWarnings)} tone={s.npcsWithWarnings ? 'gold' : undefined} />
        </div>
      )}
      {s && s.missingShopItems.length > 0 && (
        <div className="text-[11px] text-red-300">{trx('Предметы из магазинов, которых нет на сервере: {0}', s.missingShopItems.join(', '))}</div>
      )}
      {res && (
        <div className="rounded-lg ring-1 ring-ink-700">
          {res.items.length === 0 && <div className="p-3 text-xs text-ink-400">{tr('Проблем не найдено.')}</div>}
          {res.items.map((n) => (
            <div key={n.id} className="border-t border-ink-800 px-3 py-2 text-xs first:border-t-0">
              <div className="flex flex-wrap items-center gap-2">
                <button {...refOf('npc', n.id)} className="font-medium text-gold-300 hover:underline" onClick={() => props.onOpenNpc(n.id)}>
                  {n.name} <span className="font-mono text-ink-500">#{n.id}</span>
                </button>
                <Badge>{n.type}</Badge>
                <span className="text-[11px] text-ink-500">
                  {trx('{0} стр. · {1} кнопок · спаун {2}', n.pages, n.links, n.spawns)}
                </span>
              </div>
              {n.issues.map((i, k) => (
                <div key={k} className={`mt-0.5 flex items-start gap-1.5 text-[11px] ${i.sev === 'error' ? 'text-red-300' : i.sev === 'warn' ? 'text-amber-300' : 'text-ink-400'}`}>
                  {i.sev === 'error' ? <XCircle size={12} className="mt-0.5 shrink-0" /> : i.sev === 'warn' ? <AlertTriangle size={12} className="mt-0.5 shrink-0" /> : <Info size={12} className="mt-0.5 shrink-0" />}
                  {i.text}
                </div>
              ))}
            </div>
          ))}
          {res.total > res.items.length && <div className="border-t border-ink-800 p-2 text-[11px] text-ink-500">{trx('Показано {0} из {1}: уточните поиск.', res.items.length, res.total)}</div>}
        </div>
      )}
      {res?.notes.map((n, i) => (
        <div key={i} className="text-[11px] text-ink-500">
          {n}
        </div>
      ))}
    </div>
  )
}

function Stat(props: { label: string; value: string; tone?: 'red' | 'gold' }) {
  const c = props.tone === 'red' ? 'text-red-300' : props.tone === 'gold' ? 'text-amber-300' : 'text-ink-100'
  return (
    <div className="rounded-lg bg-ink-800/50 px-3 py-2 ring-1 ring-ink-700">
      <div className="text-[11px] text-ink-500">{props.label}</div>
      <div className={`text-sm font-semibold ${c}`}>{props.value}</div>
    </div>
  )
}
