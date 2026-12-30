// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { Loader2 } from 'lucide-react'
import { api, ApiError, type EnchantResult } from '../api'
import { Seg } from '../ui'
import { ChecksBox } from './BossPanel'
import { LOCALE, tr, trx } from '../i18n'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const nf = (n: number) => (n >= 100 ? Math.round(n).toLocaleString(LOCALE) : (Math.round(n * 100) / 100).toLocaleString(LOCALE))
const pct = (p: number) => (p >= 0.01 ? `${(p * 100).toFixed(1)}%` : p > 0 ? `${(p * 100).toFixed(3)}%` : '0%')
type Mode = 'normal' | 'blessed' | 'crystal'

const GROUP_NAMES: Record<string, string> = {
  ARMOR_GROUP: tr('Броня (части)'),
  FULL_ARMOR_GROUP: tr('Броня (полный комплект)'),
  FIGHTER_WEAPON_GROUP: tr('Оружие бойца'),
  MAGE_WEAPON_GROUP: tr('Оружие мага'),
}

/** Enchant cost: exact expected scrolls and items destroyed, plus bad-luck percentiles. */
export function EnchantPanel() {
  const [group, setGroup] = useState('')
  const [mode, setMode] = useState<Mode>('normal')
  const [res, setRes] = useState<EnchantResult | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    setBusy(true)
    setErr(null)
    api
      .enchantSim(group, mode)
      .then((r) => {
        setRes(r)
        const first = r.groups[0]
        if (!group && first) setGroup(first.name)
      })
      .catch((e) => setErr(errText(e)))
      .finally(() => setBusy(false))
  }, [group, mode])

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-3 text-xs text-ink-300">
        <select title={tr('Группа предметов со своими шансами заточки')} value={group} onChange={(e) => setGroup(e.target.value)} className="h-8 rounded bg-ink-900 px-2 text-xs text-ink-100 ring-1 ring-ink-600">
          {(res?.groups ?? []).map((g) => (
            <option key={g.name} value={g.name}>
              {GROUP_NAMES[g.name] ?? g.name}
            </option>
          ))}
        </select>
        <Seg<Mode>
          value={mode}
          onChange={setMode}
          options={[
            { value: 'normal', label: tr('Обычный свиток'), title: tr('Неудача уничтожает вещь') },
            { value: 'blessed', label: tr('Благословенный'), title: tr('Неудача сбрасывает заточку в 0, вещь остаётся') },
            { value: 'crystal', label: tr('Кристальный'), title: tr('Неудача ничего не меняет (вещь и уровень остаются)') },
          ]}
        />
        {busy && <Loader2 size={14} className="animate-spin" />}
      </div>
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
      {res && (
        <>
          <div className="flex flex-wrap gap-x-6 gap-y-1 text-[11px] text-ink-400">
            {res.groups
              .filter((g) => g.name === group)
              .map((g) => (
                <span key={g.name}>{trx('Шансы группы по текущему уровню: {0}', g.ranges.join(' · '))}</span>
              ))}
            <span>{trx('Свитков в EnchantItemData: {0}', res.scrolls.length)}</span>
          </div>
          {res.checks && res.checks.length > 0 && <ChecksBox checks={res.checks} />}
          <div className="overflow-x-auto rounded-lg ring-1 ring-ink-700">
            <table className="w-full text-xs">
              <thead className="bg-ink-800 text-left text-ink-400">
                <tr>
                  <th className="px-2 py-1.5 font-normal">{tr('Цель')}</th>
                  <th className="px-2 py-1.5 text-right font-normal">{tr('Шанс последнего шага')}</th>
                  <th className="px-2 py-1.5 text-right font-normal">{tr('С первой попытки')}</th>
                  <th className="px-2 py-1.5 text-right font-normal">{tr('Свитков в среднем')}</th>
                  <th className="px-2 py-1.5 text-right font-normal" title={tr('Сколько вещей будет уничтожено по пути в среднем')}>{tr('Потерь вещей')}</th>
                  <th className="px-2 py-1.5 text-right font-normal" title={tr('Половине игроков хватит, 9 из 10, 99 из 100')}>{tr('Свитков: 50% / 90% / 99%')}</th>
                </tr>
              </thead>
              <tbody>
                {res.rows.map((r) => (
                  <tr key={r.target} className={`border-t border-ink-800 ${r.reachable ? '' : 'text-ink-600'}`}>
                    <td className="px-2 py-1 font-mono text-ink-100">+{r.target}</td>
                    <td className="px-2 py-1 text-right font-mono">{pct(r.stepChance)}</td>
                    <td className="px-2 py-1 text-right font-mono">{r.reachable ? pct(r.firstTry) : '—'}</td>
                    <td className="px-2 py-1 text-right font-mono text-ink-100">{r.reachable && r.scrolls !== undefined ? nf(r.scrolls) : tr('невозможно')}</td>
                    <td className="px-2 py-1 text-right font-mono">{r.reachable && r.itemsLost !== undefined ? nf(r.itemsLost) : '—'}</td>
                    <td className="px-2 py-1 text-right font-mono text-ink-300">{r.reachable ? `${r.p50} / ${r.p90} / ${r.p99}` : '—'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <p className="text-[11px] text-ink-500">{tr('Считается точно (цепь Маркова) плюс 20 000 прогонов для процентилей. Бонусные свитки и шанс по предметам-исключениям не учтены.')}</p>
        </>
      )}
    </div>
  )
}
