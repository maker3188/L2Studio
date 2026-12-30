// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { Loader2, Search } from 'lucide-react'
import { api, ApiError, type ItemBrief, type WhereResult } from '../api'
import { Badge } from '../ui'
import { TexIcon } from '../TexIcon'
import { LOCALE, tr, trx } from '../i18n'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const pct = (p: number) => (p >= 0.1 ? `${(p * 100).toFixed(1)}%` : p > 0 ? `${(p * 100).toFixed(3)}%` : '0%')
const num = (n: number) => (n >= 100 ? Math.round(n).toLocaleString(LOCALE) : (Math.round(n * 1000) / 1000).toLocaleString(LOCALE))

const dur = (min: number) => {
  if (min < 90) return tr('{0} мин', Math.max(1, Math.round(min)))
  const h = min / 60
  return h < 48 ? tr('{0} ч', h.toFixed(1)) : tr('{0} сут', (h / 24).toFixed(1))
}

/** «Где фармить»: pick an item, see which mobs drop it and how fast at the server's real rates. */
export function WherePanel(props: { onOpenNpc: (id: number) => void; onSim: (id: number, name: string) => void }) {
  const [text, setText] = useState('')
  const [hits, setHits] = useState<ItemBrief[]>([])
  const [res, setRes] = useState<WhereResult | null>(null)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)
  const [need, setNeed] = useState(1)
  const [perMin, setPerMin] = useState(8)

  useEffect(() => {
    const t = text.trim()
    if (!t) {
      setHits([])
      return
    }
    const h = window.setTimeout(() => {
      api
        .items({ q: t, offset: 0, limit: 10 })
        .then((r) => setHits(r.rows))
        .catch(() => setHits([]))
    }, 200)
    return () => window.clearTimeout(h)
  }, [text])

  const pick = async (id: number, n: number = need) => {
    setText('')
    setHits([])
    setBusy(true)
    setErr(null)
    try {
      setRes(await api.dropWhere(id, undefined, n))
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div>
      <div className="relative mb-3 max-w-md">
        <Search size={14} className="pointer-events-none absolute top-2 left-2.5 text-ink-400" />
        <input
          value={text}
          onChange={(e) => setText(e.target.value)}
          placeholder={tr('Предмет: id или название…')}
          className="h-8 w-full rounded-md bg-ink-900 pr-2 pl-8 text-[13px] ring-1 ring-ink-600 outline-none placeholder:text-ink-500 focus:ring-gold-600"
        />
        {hits.length > 0 && (
          <div className="absolute z-10 mt-1 w-full overflow-hidden rounded-md bg-ink-800 shadow-lg ring-1 ring-ink-600">
            {hits.map((h) => (
              <button key={h.id} className="flex w-full items-center gap-2 px-2.5 py-1.5 text-left text-xs hover:bg-ink-700" onClick={() => void pick(h.id)}>
                <TexIcon refName={h.icon ?? null} size={20} />
                <span className="font-mono text-ink-500">{h.id}</span>
                <span className="flex-1 truncate text-ink-100">{h.name}</span>
              </button>
            ))}
          </div>
        )}
      </div>
      <div className="mb-3 flex flex-wrap items-center gap-3 text-xs text-ink-300">
        <label className="flex items-center gap-1.5">
          {tr('Нужно штук')}
          <input
            type="number"
            min={1}
            value={need}
            onChange={(e) => setNeed(Math.max(1, Math.min(1000000, Number(e.target.value) || 1)))}
            onBlur={() => res && void pick(res.itemId, need)}
            onKeyDown={(e) => e.key === 'Enter' && res && void pick(res.itemId, need)}
            className="h-7 w-24 rounded bg-ink-900 px-2 font-mono ring-1 ring-ink-600 outline-none focus:ring-gold-600"
          />
        </label>
        <label className="flex items-center gap-1.5" title={tr('Сколько мобов вы убиваете в минуту (фарм в группе или автофарм — больше)')}>
          {tr('Убийств в минуту')}
          <input
            type="number"
            min={0.1}
            step={0.5}
            value={perMin}
            onChange={(e) => setPerMin(Math.max(0.1, Number(e.target.value) || 1))}
            className="h-7 w-20 rounded bg-ink-900 px-2 font-mono ring-1 ring-ink-600 outline-none focus:ring-gold-600"
          />
        </label>
      </div>
      {busy && <Loader2 className="animate-spin text-ink-400" size={18} />}
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
      {!res && !busy && !err && <p className="text-xs text-ink-400">{tr('Выберите предмет — покажу, с каких мобов он падает и как быстро его набрать.')}</p>}
      {res && (
        <div className="space-y-2">
          <div className="flex items-center gap-2 text-sm">
            <TexIcon refName={res.icon} size={24} />
            <span className="font-semibold text-ink-100">{res.itemName ?? `#${res.itemId}`}</span>
            <span className="font-mono text-xs text-ink-500">{res.itemId}</span>
            <span className="text-xs text-ink-400">
              {trx('· падает у {0} NPC{1} · симуляция по {2} убийств', res.sources, res.sources > res.shown ? tr(', показаны {0} лучших по номинальному шансу', res.shown) : '', res.kills.toLocaleString(LOCALE))}
            </span>
          </div>
          {res.rows.length === 0 ? (
            <p className="text-xs text-amber-200">{tr('Этот предмет не падает ни с одного моба — только магазин, крафт или квест.')}</p>
          ) : (
            <div className="overflow-x-auto rounded-lg ring-1 ring-ink-700">
              <table className="w-full text-xs">
                <thead className="bg-ink-800 text-left text-ink-400">
                  <tr>
                    <th className="px-2 py-1.5 font-normal">{tr('Моб')}</th>
                    <th className="px-2 py-1.5 text-right font-normal">{tr('Ур.')}</th>
                    <th className="px-2 py-1.5 text-right font-normal" title={tr('Сколько таких мобов стоит в мире (по spawns/)')}>{tr('Спаунов')}</th>
                    <th className="px-2 py-1.5 text-right font-normal">{tr('Шанс в файле')}</th>
                    <th className="px-2 py-1.5 text-right font-normal">{tr('Реальный шанс')}</th>
                    <th className="px-2 py-1.5 text-right font-normal">{tr('Убийств на 1 шт.')}</th>
                    <th className="px-2 py-1.5 text-right font-normal">{tr('Штук за убийство')}</th>
                    <th className="px-2 py-1.5 text-right font-normal" title={tr('Сколько убийств нужно, чтобы с вероятностью 50% / 90% / 99% набрать нужное число штук')}>
                      {trx('Убийств на {0} шт. (50/90/99%)', res.need)}
                    </th>
                    <th className="px-2 py-1.5 text-right font-normal" title={tr('Время на 90% вероятность при указанной скорости убийств')}>{tr('Время (90%)')}</th>
                  </tr>
                </thead>
                <tbody>
                  {res.rows.map((r) => (
                    <tr key={`${r.npcId}-${r.kind}`} className="border-t border-ink-800 hover:bg-ink-800/50">
                      <td className="px-2 py-1">
                        <span className="flex items-center gap-2">
                          <button {...refOf('npc', r.npcId)} className="truncate text-left text-ink-100 hover:text-gold-300" onClick={() => props.onOpenNpc(r.npcId)}>
                            {r.name}
                          </button>
                          <span className="font-mono text-ink-500">{r.npcId}</span>
                          {r.kind === 'spoil' && <Badge tone="blue">{tr('спойл')}</Badge>}
                          {r.type && r.type !== 'Monster' && <Badge tone="red">{r.type}</Badge>}
                          <button className="text-ink-500 hover:text-gold-300" onClick={() => props.onSim(r.npcId, r.name)}>
                            {tr('симулятор')}
                          </button>
                        </span>
                      </td>
                      <td className="px-2 py-1 text-right font-mono text-ink-300">{r.level}</td>
                      <td className={`px-2 py-1 text-right font-mono ${r.spawns ? 'text-ink-200' : 'text-ink-500'}`}>{r.spawns || '—'}</td>
                      <td className="px-2 py-1 text-right font-mono text-ink-400">{Number(r.nominal.toPrecision(4))}%</td>
                      <td className="px-2 py-1 text-right font-mono text-ink-100">{pct(r.perKill)}</td>
                      <td className="px-2 py-1 text-right font-mono text-ink-100">{r.perKill > 0 ? Math.round(1 / r.perKill).toLocaleString(LOCALE) : '—'}</td>
                      <td className="px-2 py-1 text-right font-mono text-ink-200">{num(r.avgPerKill)}</td>
                      <td className="whitespace-nowrap px-2 py-1 text-right font-mono text-ink-100">
                        {r.kills50 < 0 ? '—' : `${r.kills50.toLocaleString(LOCALE)} / ${r.kills90.toLocaleString(LOCALE)} / ${r.kills99.toLocaleString(LOCALE)}`}
                      </td>
                      <td className="px-2 py-1 text-right font-mono text-ink-200">{r.kills90 < 0 ? '—' : dur(r.kills90 / perMin)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          <p className="text-[11px] text-ink-500">{tr('Отсортировано по среднему числу штук за убийство. Столбец «Убийств на N шт.» — сколько мобов нужно убить, чтобы получить нужное число штук с вероятностью 50 / 90 / 99%. Для нескольких штук расчёт берёт среднее количество за выпадение. «Спаунов» = 0 — моба нет в spawns/ (рейды и эпики берутся из БД/скриптов).')}</p>
        </div>
      )}
    </div>
  )
}
