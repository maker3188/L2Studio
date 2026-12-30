// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { AlertTriangle, Loader2, XCircle } from 'lucide-react'
import { api, ApiError, type CraftResult, type CraftRow } from '../api'
import { Badge, Seg } from '../ui'
import { LOCALE, tr, trx } from '../i18n'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const nf = (n: number) => Math.round(n).toLocaleString(LOCALE)
type Sort = 'ratio' | 'cost' | 'profit'

/** Recipes: cost vs value, obtainability, arbitrage. */
export function CraftPanel(props: { onOpenItem: (id: number) => void }) {
  const [text, setText] = useState('')
  const [q, setQ] = useState('')
  const [problems, setProblems] = useState(true)
  const [sort, setSort] = useState<Sort>('ratio')
  const [res, setRes] = useState<CraftResult | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [open, setOpen] = useState<number | null>(null)

  useEffect(() => {
    const h = window.setTimeout(() => setQ(text.trim()), 250)
    return () => window.clearTimeout(h)
  }, [text])

  useEffect(() => {
    setBusy(true)
    setErr(null)
    api
      .craftSim(q, problems, sort)
      .then(setRes)
      .catch((e) => setErr(errText(e)))
      .finally(() => setBusy(false))
  }, [q, problems, sort])

  const sev = (r: CraftRow) => (r.flags.some((f) => f.sev === 'error') ? 'error' : r.flags.some((f) => f.sev === 'warn') ? 'warn' : null)

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-3 text-xs text-ink-300">
        <input
          value={text}
          onChange={(e) => setText(e.target.value)}
          placeholder={tr('Название, id рецепта или результата…')}
          className="h-8 w-64 rounded-md bg-ink-900 px-2.5 text-[13px] ring-1 ring-ink-600 outline-none placeholder:text-ink-500 focus:ring-gold-600"
        />
        <Seg<'all' | 'problems'> value={problems ? 'problems' : 'all'} onChange={(v) => setProblems(v === 'problems')} options={[{ value: 'problems', label: tr('Только с проблемами') }, { value: 'all', label: tr('Все рецепты') }]} />
        <Seg<Sort>
          value={sort}
          onChange={setSort}
          options={[
            { value: 'ratio', label: tr('По выгодности') },
            { value: 'profit', label: tr('По прибыли') },
            { value: 'cost', label: tr('По цене ингредиентов') },
          ]}
        />
        {busy && <Loader2 size={14} className="animate-spin" />}
      </div>
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
      {res && (
        <>
          <div className="flex flex-wrap items-center gap-2 text-xs text-ink-300">
            <span>
              {tr('Рецептов:')}{' '}<b className="text-ink-100">{res.total}</b>
            </span>
            <Badge tone={res.withErrors ? 'red' : 'green'}>{trx('{0} с ошибками', res.withErrors)}</Badge>
            <Badge tone={res.withWarnings ? 'gold' : 'neutral'}>{trx('{0} с предупреждениями', res.withWarnings)}</Badge>
            <Badge tone={res.arbitrage ? 'red' : 'neutral'}>{trx('{0} NPC-арбитраж', res.arbitrage)}</Badge>
            <span className="text-ink-500">{trx('показано {0} из {1}', res.rows.length, res.matched)}</span>
          </div>
          <div className="overflow-x-auto rounded-lg ring-1 ring-ink-700">
            <table className="w-full text-xs">
              <thead className="bg-ink-800 text-left text-ink-400">
                <tr>
                  <th className="px-2 py-1.5 font-normal">{tr('Рецепт')}</th>
                  <th className="px-2 py-1.5 font-normal">{tr('Результат')}</th>
                  <th className="px-2 py-1.5 text-right font-normal">{tr('Ингредиенты, адены')}</th>
                  <th className="px-2 py-1.5 text-right font-normal">{tr('Результат, адены')}</th>
                  <th className="px-2 py-1.5 text-right font-normal">×</th>
                  <th className="px-2 py-1.5 font-normal">{tr('Проблемы')}</th>
                </tr>
              </thead>
              <tbody>
                {res.rows.map((r) => (
                  <>
                    <tr key={r.id} className="cursor-pointer border-t border-ink-800 hover:bg-ink-800/50" onClick={() => setOpen(open === r.id ? null : r.id)}>
                      <td className="px-2 py-1">
                        <span className="text-ink-100">{r.recipeName ?? r.name}</span> <span className="text-ink-500">{trx('{0} · ур. {1}{2}', r.type, r.craftLevel, r.success < 100 ? ` · ${r.success}%` : '')}</span>
                      </td>
                      <td className="px-2 py-1 text-ink-200">
                        {r.products.map((p) => `${p.name ?? '#' + p.id}${p.count > 1 ? ' ×' + nf(p.count) : ''}`).join(', ')}
                      </td>
                      <td className="px-2 py-1 text-right font-mono text-ink-300">{nf(r.cost)}</td>
                      <td className="px-2 py-1 text-right font-mono text-ink-300">{nf(r.value)}</td>
                      <td className={`px-2 py-1 text-right font-mono ${r.ratio >= 2 ? 'text-gold-300' : 'text-ink-400'}`}>{r.cost ? r.ratio.toFixed(1) : '—'}</td>
                      <td className="px-2 py-1">
                        <span className="flex items-center gap-1">
                          {sev(r) === 'error' && <XCircle size={13} className="text-red-400" />}
                          {sev(r) === 'warn' && <AlertTriangle size={13} className="text-amber-400" />}
                          <span className="text-ink-500">{r.flags.length ? r.flags.length : ''}</span>
                        </span>
                      </td>
                    </tr>
                    {open === r.id && (
                      <tr key={r.id + 'x'} className="bg-ink-900/70">
                        <td colSpan={6} className="px-3 py-2">
                          <div className="flex flex-wrap gap-x-6 gap-y-1 text-[11px] text-ink-300">
                            <span>{trx('Рецепт: {0}', r.recipeId)}</span>
                            <span>{r.mp}</span>
                            {r.ingredients.map((i) => (
                              <button key={i.id} {...refOf('item', i.id)} className="hover:text-gold-300" onClick={() => props.onOpenItem(i.id)}>
                                {i.name ?? `#${i.id}`} ×{nf(i.count)} <span className="text-ink-500">({nf(i.price)})</span>
                              </button>
                            ))}
                          </div>
                          <div className="mt-1 space-y-0.5">
                            {r.flags.map((f, k) => (
                              <div key={k} className={`text-xs ${f.sev === 'error' ? 'text-red-300' : f.sev === 'warn' ? 'text-amber-200' : 'text-ink-400'}`}>
                                {f.text}
                              </div>
                            ))}
                          </div>
                        </td>
                      </tr>
                    )}
                  </>
                ))}
              </tbody>
            </table>
          </div>
          <p className="text-[11px] text-ink-500">{tr('Цены берутся из items/ (price) — реальная цена в магазине может отличаться через buylists и налог. «×» = стоимость результата / стоимость ингредиентов. «Нигде не добывается» не видит рыбалку, квесты, события, сбор и GM-выдачу — проверьте такие случаи вручную.')}</p>
        </>
      )}
    </div>
  )
}
