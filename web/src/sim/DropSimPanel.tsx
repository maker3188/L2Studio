// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useState } from 'react'
import { Dices, Loader2 } from 'lucide-react'
import { api, ApiError, type DropSimResult, type DropSimRow, type NpcXml } from '../api'
import { Badge, Button, Seg } from '../ui'
import { TexIcon } from '../TexIcon'
import { LOCALE, tr, trx } from '../i18n'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const pct = (p: number) => (p >= 0.1 ? `${(p * 100).toFixed(1)}%` : p >= 0.001 ? `${(p * 100).toFixed(2)}%` : p > 0 ? `${(p * 100).toFixed(4)}%` : '0%')
const oneIn = (p: number) => (p <= 0 ? '—' : p >= 0.5 ? '' : tr('1 из {0}', Math.round(1 / p).toLocaleString(LOCALE)))
const num = (n: number) => (n >= 100 ? Math.round(n).toLocaleString(LOCALE) : (Math.round(n * 100) / 100).toLocaleString(LOCALE))
const rowKey = (r: DropSimRow) => `${r.kind}:${r.id}`

const inputCls = 'h-7 rounded bg-ink-900 px-2 font-mono text-xs text-ink-100 ring-1 ring-ink-600 outline-none focus:ring-gold-500'

type Kills = '1000' | '10000' | '100000'

/**
 * Drop simulator: kills the NPC N times with the server's own formula and rates.
 * With `drops` (the editor's unsaved lists) it also runs the saved file and shows both side by side.
 */
export function DropSimPanel(props: { npcId: number; drops?: NpcXml['drops']; onOpenItem?: (id: number) => void }) {
  const [level, setLevel] = useState('')
  const [kills, setKills] = useState<Kills>('10000')
  const [champion, setChampion] = useState(false)
  const [premium, setPremium] = useState(false)
  const [spoil, setSpoil] = useState(true)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)
  const [res, setRes] = useState<DropSimResult | null>(null)
  const [base, setBase] = useState<DropSimResult | null>(null)

  const run = async () => {
    setBusy(true)
    setErr(null)
    try {
      const lv = Number(level)
      const req = {
        npcId: props.npcId,
        kills: Number(kills),
        playerLevel: level.trim() && lv > 0 ? lv : undefined,
        champion,
        premium,
        spoil,
      }
      if (props.drops) {
        const [a, b] = await Promise.all([api.dropSim({ ...req, drops: props.drops }), api.dropSim(req)])
        setRes(a)
        setBase(b)
      } else {
        setRes(await api.dropSim(req))
        setBase(null)
      }
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }

  const baseMap = new Map((base?.rows ?? []).map((r) => [rowKey(r), r]))
  const rows = res ? [...res.rows] : []
  if (res && base) for (const b of base.rows) if (!res.rows.some((r) => rowKey(r) === rowKey(b))) rows.push({ ...b, times: 0, perKill: 0, total: 0, avgPerKill: 0, min: 0, max: 0 })
  const cmp = !!base

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-3 rounded-lg bg-ink-800/60 p-3 text-xs ring-1 ring-ink-700">
        <label className="flex items-center gap-1.5 text-ink-300">
          {tr('Уровень игрока')}
          <input className={`${inputCls} w-16`} value={level} onChange={(e) => setLevel(e.target.value.replace(/\D/g, ''))} placeholder={res ? String(res.npcLevel) : tr('как моб')} />
        </label>
        <span className="flex items-center gap-1.5 text-ink-300">
          {tr('Убийств')}
          <Seg
            value={kills}
            onChange={setKills}
            options={[
              { value: '1000', label: '1 000' },
              { value: '10000', label: '10 000' },
              { value: '100000', label: '100 000' },
            ]}
          />
        </span>
        <Check on={spoil} set={setSpoil} label={tr('Спойл')} title={tr('Гном-спойлер использует Spoil на каждом мобе')} />
        <Check on={champion} set={setChampion} label={tr('Чемпион')} title={tr('Моб-чемпион (ChampionMonsters.ini)')} />
        <Check on={premium} set={setPremium} label={tr('Премиум')} title={tr('Игрок с премиум-аккаунтом (PremiumSystem.ini)')} />
        <Button title={tr('Разыграть дроп по правилам сервера и показать, что выпадет. Файлы не меняются')} variant="primary" onClick={() => void run()} disabled={busy || !props.npcId}>
          {busy ? <Loader2 size={13} className="animate-spin" /> : <Dices size={13} />} {props.drops ? tr('Сравнить: сейчас и в файле') : tr('Симулировать')}
        </Button>
      </div>
      {!res && !err && !busy && (
        <p className="text-xs text-ink-400">
          {trx('Убивает моба выбранное число раз по формуле сервера Mobius и текущим рейтам из Rates.ini. Видно, как часто падает каждый предмет и сколько в среднем.{0}', props.drops ? tr(' Сравнивает несохранённый дроп из редактора с тем, что сейчас в файле.') : '')}
        </p>
      )}
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}

      {res && (
        <>
          <div className="flex flex-wrap items-center gap-2 text-xs text-ink-300">
            <span className="font-semibold text-ink-100">
              {trx('{0} · ур. {1}', res.npcName || `NPC ${res.npcId}`, res.npcLevel)}
            </span>
            {res.raid && <Badge tone="red">{tr('рейд')}</Badge>}
            <span>{trx('игрок ур. {0}', res.playerLevel)}</span>
            <span>{trx('· {0} убийств', res.kills.toLocaleString(LOCALE))}</span>
            <span>{trx('· пустых {0}', pct(res.emptyKills / res.kills))}</span>
            <span>{trx('· до {0} разных предметов за раз', res.maxItemsPerKill)}</span>
          </div>
          {rows.length === 0 ? (
            <p className="text-xs text-ink-400">{tr('Ничего не выпало.')}</p>
          ) : (
            <div className="overflow-x-auto rounded-lg ring-1 ring-ink-700">
              <table className="w-full text-xs">
                <thead className="bg-ink-800 text-left text-ink-400">
                  <tr>
                    <th className="px-2 py-1.5 font-normal">{tr('Предмет')}</th>
                    <th className="px-2 py-1.5 text-right font-normal">{tr('Шанс за убийство')}</th>
                    {cmp && <th className="px-2 py-1.5 text-right font-normal">{tr('В файле')}</th>}
                    <th className="px-2 py-1.5 text-right font-normal">{tr('Кол-во, когда падает')}</th>
                    <th className="px-2 py-1.5 text-right font-normal">{tr('В среднем за убийство')}</th>
                    {cmp && <th className="px-2 py-1.5 text-right font-normal">{tr('В файле')}</th>}
                  </tr>
                </thead>
                <tbody>
                  {rows.map((r) => {
                    const b = baseMap.get(rowKey(r))
                    const per = r.times ? r.total / r.times : 0
                    return (
                      <tr key={rowKey(r)} className="border-t border-ink-800 hover:bg-ink-800/50">
                        <td className="px-2 py-1">
                          <span className="flex items-center gap-2">
                            <TexIcon refName={r.icon} size={22} />
                            <button {...refOf('item', r.id)} className="truncate text-left text-ink-100 hover:text-gold-300" onClick={() => props.onOpenItem?.(r.id)} disabled={!props.onOpenItem}>
                              {r.name || `#${r.id}`}
                            </button>
                            <span className="font-mono text-ink-500">{r.id}</span>
                            {r.kind === 'spoil' && <Badge tone="blue">{tr('спойл')}</Badge>}
                          </span>
                        </td>
                        <td className={`px-2 py-1 text-right font-mono ${cmp ? delta(r.perKill, b?.perKill ?? 0) : 'text-ink-100'}`}>
                          {pct(r.perKill)} <span className="text-ink-500">{oneIn(r.perKill)}</span>
                        </td>
                        {cmp && <td className="px-2 py-1 text-right font-mono text-ink-400">{b ? pct(b.perKill) : '—'}</td>}
                        <td className="px-2 py-1 text-right font-mono text-ink-200">
                          {r.times ? (
                            <>
                              {num(per)} <span className="text-ink-500">({num(r.min)}–{num(r.max)})</span>
                            </>
                          ) : (
                            '—'
                          )}
                        </td>
                        <td className={`px-2 py-1 text-right font-mono ${cmp ? delta(r.avgPerKill, b?.avgPerKill ?? 0) : 'text-ink-100'}`}>{num(r.avgPerKill)}</td>
                        {cmp && <td className="px-2 py-1 text-right font-mono text-ink-400">{b ? num(b.avgPerKill) : '—'}</td>}
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          )}
          {res.skipped.length > 0 && (
            <div className="rounded bg-amber-500/10 px-3 py-2 text-xs text-amber-200">
              {trx('Сервер пропустит предметы, которых у него нет: {0} (в логе будет «Could not find drop with id»).', res.skipped.join(', '))}
            </div>
          )}
          {res.notes.length > 0 && (
            <ul className="list-disc space-y-0.5 pl-5 text-[11px] text-ink-400">
              {res.notes.map((n, i) => (
                <li key={i}>{n}</li>
              ))}
            </ul>
          )}
        </>
      )}
    </div>
  )
}

/** Highlights a number the unsaved edit really moved (beyond ±5% of random noise). */
function delta(now: number, saved: number) {
  return Math.abs(now - saved) <= Math.max(saved, now) * 0.05 ? 'text-ink-100' : 'text-gold-300'
}

function Check(props: { on: boolean; set: (v: boolean) => void; label: string; title: string }) {
  return (
    <label className="flex cursor-pointer items-center gap-1.5 text-ink-300" title={props.title}>
      <input type="checkbox" checked={props.on} onChange={(e) => props.set(e.target.checked)} className="accent-gold-500" />
      {props.label}
    </label>
  )
}
