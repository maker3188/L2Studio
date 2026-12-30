// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { AlertTriangle, Info, Loader2, XCircle } from 'lucide-react'
import { api, ApiError, type QuestResult } from '../api'
import { Badge, Seg } from '../ui'
import { tr, trx } from '../i18n'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
type Mode = 'problems' | 'all'
const ROLE: Record<string, string> = { start: tr('старт'), talk: tr('диалог'), kill: tr('моб'), spawn: tr('спаун') }

/** Static quest dossier: NPCs, items and html pages of every quest script against the server data. */
export function QuestPanel(props: { onOpenQuest: (name: string) => void; onOpenNpc: (id: number) => void; onOpenItem: (id: number) => void }) {
  const [text, setText] = useState('')
  const [q, setQ] = useState('')
  const [mode, setMode] = useState<Mode>('problems')
  const [res, setRes] = useState<QuestResult | null>(null)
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
      .questDossier(q, mode === 'problems')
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
          placeholder={tr('название, номер квеста или id NPC')}
          className="h-8 w-64 rounded-md bg-ink-900 px-2 text-[13px] text-ink-100 ring-1 ring-ink-700 focus:outline-none focus:ring-gold-500"
        />
        <Seg<Mode> value={mode} onChange={setMode} options={[{ value: 'problems', label: tr('Только проблемы') }, { value: 'all', label: tr('Все') }]} />
        {busy && <Loader2 size={14} className="animate-spin" />}
        {s && (
          <span className="text-ink-400">
            {trx('квестов {0} · с ошибками {1} · с предупреждениями {2} · отключено {3}', s.quests, s.withErrors, s.withWarnings, s.disabled)}
          </span>
        )}
      </div>
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
      {res && (
        <div className="rounded-lg ring-1 ring-ink-700">
          {res.rows.length === 0 && <div className="p-3 text-xs text-ink-400">{tr('Ничего не найдено.')}</div>}
          {res.rows.map((r) => (
            <div key={r.name} className="border-t border-ink-800 px-3 py-2 text-xs first:border-t-0">
              <div className="flex flex-wrap items-center gap-2">
                <button className="font-medium text-ink-100 hover:text-gold-300" {...refOf('quest', `${r.name}/${r.name}.java`)} onClick={() => props.onOpenQuest(r.name)}>
                  {r.title}
                </button>
                <span className="font-mono text-ink-500">{r.name}</span>
                {r.minLevel ? <Badge>{trx('от {0} ур.', r.minLevel)}</Badge> : null}
                {r.disabled && <Badge tone="gold">{tr('отключён')}</Badge>}
              </div>
              {r.issues.map((i, k) => (
                <div key={k} className={`mt-0.5 flex items-start gap-1.5 text-[11px] ${i.sev === 'error' ? 'text-red-300' : i.sev === 'warn' ? 'text-amber-300' : 'text-ink-400'}`}>
                  {i.sev === 'error' ? <XCircle size={12} className="mt-0.5 shrink-0" /> : i.sev === 'warn' ? <AlertTriangle size={12} className="mt-0.5 shrink-0" /> : <Info size={12} className="mt-0.5 shrink-0" />}
                  {i.text}
                </div>
              ))}
              {r.npcs && r.npcs.length > 0 && (
                <div className="mt-1 flex flex-wrap gap-1.5">
                  {r.npcs.map((n) => (
                    <button key={n.role + n.id} {...refOf('npc', n.id)} onClick={() => props.onOpenNpc(n.id)} className="rounded bg-ink-800 px-1.5 py-0.5 text-[11px] text-ink-200 hover:text-gold-300" title={tr('спаунов: {0}', n.spawns)}>
                      {ROLE[n.role] ?? n.role}: {n.name ?? '?'} #{n.id}
                    </button>
                  ))}
                </div>
              )}
              {r.items && r.items.length > 0 && (
                <div className="mt-1 flex flex-wrap gap-1.5">
                  {r.items.map((n) => (
                    <button key={n.id} {...refOf('item', n.id)} onClick={() => props.onOpenItem(n.id)} className="rounded bg-ink-800 px-1.5 py-0.5 text-[11px] text-ink-300 hover:text-gold-300">
                      {n.name ?? '?'} #{n.id}
                    </button>
                  ))}
                </div>
              )}
            </div>
          ))}
          {res.total > res.rows.length && <div className="border-t border-ink-800 p-2 text-[11px] text-ink-500">{trx('Показано {0} из {1}: уточните поиск.', res.rows.length, res.total)}</div>}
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
