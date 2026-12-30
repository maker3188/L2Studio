// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useState } from 'react'
import { AlertTriangle, Loader2 } from 'lucide-react'
import { api, ApiError, type DropBulkReq, type DropBulkResult } from '../api'
import { Badge, Seg } from '../ui'
import { tr, trx } from '../i18n'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
type OpType = DropBulkReq['op']['type']
const TYPES = ['Monster', 'RaidBoss', 'GrandBoss', 'FestivalMonster', 'FriendlyMob']
const OPS: { value: OpType; label: string }[] = [
  { value: 'scale', label: tr('× шанс') },
  { value: 'set', label: tr('Задать шанс') },
  { value: 'add', label: tr('Добавить предмет') },
  { value: 'remove', label: tr('Убрать предмет') },
  { value: 'count', label: tr('Задать количество') },
]
const num = (s: string) => (s.trim() === '' ? undefined : Number(s.replace(',', '.')))
const inp = 'h-8 rounded-md bg-ink-900 px-2 text-[13px] text-ink-100 ring-1 ring-ink-700 focus:outline-none focus:ring-gold-500'

/** change drop of many monsters at once — preview the diff first, then write (one undoable history entry per NPC). */
export function DropBulkPanel(props: { onOpenNpc: (id: number) => void; onOpenItem: (id: number) => void }) {
  const [selItem, setSelItem] = useState('')
  const [q, setQ] = useState('')
  const [lmin, setLmin] = useState('')
  const [lmax, setLmax] = useState('')
  const [types, setTypes] = useState<string[]>(['Monster'])
  const [spawned, setSpawned] = useState(true)
  const [op, setOp] = useState<OpType>('scale')
  const [opItem, setOpItem] = useState('')
  const [factor, setFactor] = useState('2')
  const [chance, setChance] = useState('')
  const [cmin, setCmin] = useState('1')
  const [cmax, setCmax] = useState('1')
  const [kind, setKind] = useState<'any' | 'drop' | 'spoil'>('any')
  const [res, setRes] = useState<DropBulkResult | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const build = (apply: boolean): DropBulkReq => ({
    select: {
      item: num(selItem),
      q: q.trim() || undefined,
      levelMin: num(lmin),
      levelMax: num(lmax),
      types: types.length ? types : undefined,
      spawnedOnly: spawned,
    },
    op: {
      type: op,
      item: num(opItem) ?? (op === 'scale' ? undefined : num(selItem)),
      factor: op === 'scale' ? num(factor) : undefined,
      chance: op === 'set' || op === 'add' ? num(chance) : undefined,
      min: op === 'add' || op === 'count' ? num(cmin) : undefined,
      max: op === 'add' || op === 'count' ? num(cmax) : undefined,
      kind,
    },
    apply,
  })

  const go = async (apply: boolean) => {
    if (apply && res && !window.confirm(tr('Записать изменения в {0} NPC? Каждый получит отдельную запись в истории (можно откатить).', res.changed))) return
    setBusy(true)
    setErr(null)
    try {
      setRes(await api.dropBulk(build(apply)))
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }

  const toggle = (t: string) => setTypes((a) => (a.includes(t) ? a.filter((x) => x !== t) : [...a, t]))

  return (
    <div className="space-y-3 text-xs text-ink-300">
      <div className="text-[11px] text-ink-500">
        {tr('1) Выберите, у каких мобов менять. 2) Выберите операцию. 3) «Предпросмотр» ничего не пишет. 4) «Записать» меняет файлы NPC — потом «Применить в игре» на вкладке сервера.')}
      </div>

      <div className="rounded-lg bg-ink-900/60 p-3 ring-1 ring-ink-700">
        <div className="mb-2 font-medium text-ink-200">{tr('Кого менять')}</div>
        <div className="flex flex-wrap items-center gap-2">
          <label className="flex items-center gap-1">
            {tr('падает предмет #')}
            <input value={selItem} onChange={(e) => setSelItem(e.target.value)} placeholder="id" className={`${inp} w-24`} />
          </label>
          <label className="flex items-center gap-1">
            {trx('уровень{0}–', <input value={lmin} onChange={(e) => setLmin(e.target.value)} placeholder={tr('от')} className={`${inp} w-16`} />)}
            <input value={lmax} onChange={(e) => setLmax(e.target.value)} placeholder={tr('до')} className={`${inp} w-16`} />
          </label>
          <label className="flex items-center gap-1">
            {tr('имя / id')}
            <input value={q} onChange={(e) => setQ(e.target.value)} placeholder={tr('часть имени')} className={`${inp} w-40`} />
          </label>
          <label className="flex items-center gap-1" title={tr('Пропускать мобов, которых нет ни в одном спауне')}>
            <input type="checkbox" checked={spawned} onChange={(e) => setSpawned(e.target.checked)} />{' '}{tr('только стоящие в мире')}
          </label>
        </div>
        <div className="mt-2 flex flex-wrap items-center gap-3">
          {TYPES.map((t) => (
            <label key={t} className="flex items-center gap-1">
              <input type="checkbox" checked={types.includes(t)} onChange={() => toggle(t)} /> {t}
            </label>
          ))}
        </div>
      </div>

      <div className="rounded-lg bg-ink-900/60 p-3 ring-1 ring-ink-700">
        <div className="mb-2 font-medium text-ink-200">{tr('Что сделать')}</div>
        <div className="flex flex-wrap items-center gap-3">
          <Seg<OpType> value={op} onChange={setOp} options={OPS} />
          <Seg<'any' | 'drop' | 'spoil'>
            value={kind}
            onChange={setKind}
            options={[{ value: 'any', label: tr('дроп+спойл') }, { value: 'drop', label: tr('дроп') }, { value: 'spoil', label: tr('спойл') }]}
          />
        </div>
        <div className="mt-2 flex flex-wrap items-center gap-2">
          {op !== 'scale' && (
            <label className="flex items-center gap-1">
              {tr('предмет #')}
              <input value={opItem} onChange={(e) => setOpItem(e.target.value)} placeholder={selItem || 'id'} className={`${inp} w-24`} />
            </label>
          )}
          {op === 'scale' && (
            <>
              <label className="flex items-center gap-1">
                {tr('множитель ×')}
                <input value={factor} onChange={(e) => setFactor(e.target.value)} className={`${inp} w-20`} />
              </label>
              <label className="flex items-center gap-1" title={tr('Пусто — умножить шанс всего дропа выбранных мобов')}>
                {tr('предмет #')}
                <input value={opItem} onChange={(e) => setOpItem(e.target.value)} placeholder={selItem || tr('все')} className={`${inp} w-24`} />
              </label>
            </>
          )}
          {(op === 'set' || op === 'add') && (
            <label className="flex items-center gap-1">
              {tr('шанс %')}
              <input value={chance} onChange={(e) => setChance(e.target.value)} className={`${inp} w-20`} />
            </label>
          )}
          {(op === 'add' || op === 'count') && (
            <label className="flex items-center gap-1">
              {trx('кол-во{0}–', <input value={cmin} onChange={(e) => setCmin(e.target.value)} className={`${inp} w-14`} />)}
              <input value={cmax} onChange={(e) => setCmax(e.target.value)} className={`${inp} w-14`} />
            </label>
          )}
        </div>
        {op === 'scale' && (
          <div className="mt-2 text-[11px] text-ink-500">
            {tr('Шанс предмета внутри группы упирается в потолок: сумма шансов группы не больше 100%. Такие случаи помечаются предупреждением.')}
          </div>
        )}
        {op === 'scale' && !opItem.trim() && !selItem.trim() && (
          <div className="mt-2 flex items-center gap-1.5 text-[11px] text-amber-300">
            <AlertTriangle size={12} />{' '}{tr('Предмет не указан — умножится шанс ВСЕГО дропа у выбранных мобов, включая адену.')}
          </div>
        )}
      </div>

      <div className="flex items-center gap-2">
        <button title={tr('Показать список изменений. В файлы пока ничего не пишется')} onClick={() => go(false)} disabled={busy} className="rounded-md bg-ink-700 px-3 py-1.5 text-ink-100 hover:bg-ink-600 disabled:opacity-50">
          {tr('Предпросмотр')}
        </button>
        <button
          onClick={() => go(true)}
          disabled={busy || !res || res.applied || res.changed === 0}
          title={!res ? tr('Сначала сделайте предпросмотр') : undefined}
          className="rounded-md bg-gold-600 px-3 py-1.5 font-medium text-ink-950 hover:bg-gold-500 disabled:opacity-40"
        >
          {tr('Записать')}
        </button>
        {busy && <Loader2 size={14} className="animate-spin" />}
      </div>

      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-red-300">{err}</div>}
      {res && (
        <div className="space-y-2">
          <div className="flex flex-wrap items-center gap-2">
            <Badge tone={res.applied ? 'green' : 'blue'}>{res.applied ? tr('записано') : tr('предпросмотр')}</Badge>
            <span>
              {trx('выбрано {0} · изменится {1} · без изменений {2}{3}{4}{5}', res.matched, res.changed, res.unchanged, res.warnings > 0 ? tr(' · предупреждений {0}', res.warnings) : '', res.applied ? tr(' · записано {0}', res.written) : '', res.failed > 0 ? tr(' · ошибок записи {0}', res.failed) : '')}
            </span>
          </div>
          {res.blocked > 0 && (
            <div className="flex items-center gap-1.5 text-[11px] text-amber-300">
              <AlertTriangle size={12} />{' '}{trx('У {0} NPC шанс уже на потолке (100% или предел группы) — ×K ничего не меняет.', res.blocked)}
            </div>
          )}
          {res.next?.map((n, i) => (
            <div key={i} className="text-[11px] text-ink-400">
              {n}
            </div>
          ))}
          {res.errors.map((e, i) => (
            <div key={i} className="text-[11px] text-red-300">
              {e}
            </div>
          ))}
          <div className="rounded-lg ring-1 ring-ink-700">
            {res.rows.length === 0 && <div className="p-3 text-ink-400">{tr('Ни у одного NPC ничего не изменится.')}</div>}
            {res.rows.map((r) => (
              <div key={r.id} className="border-t border-ink-800 px-3 py-1.5 first:border-t-0">
                <div className="flex flex-wrap items-center gap-2">
                  <button {...refOf('npc', r.id)} onClick={() => props.onOpenNpc(r.id)} className="font-medium text-ink-100 hover:text-gold-300">
                    {r.name}
                  </button>
                  <span className="font-mono text-ink-500">#{r.id}</span>
                  <Badge>{trx('ур. {0}', r.level)}</Badge>
                  <span className="text-ink-500">{r.type}</span>
                </div>
                {r.changes.map((c, i) => (
                  <div key={i} className="text-[11px] text-ink-300">
                    {c}
                  </div>
                ))}
                {r.warnings?.map((w, i) => (
                  <div key={i} className="flex items-center gap-1 text-[11px] text-amber-300">
                    <AlertTriangle size={11} /> {w}
                  </div>
                ))}
              </div>
            ))}
            {res.changed > res.rows.length && (
              <div className="border-t border-ink-800 p-2 text-[11px] text-ink-500">{trx('Показано {0} из {1}; запись затронет всех {2}.', res.rows.length, res.changed, res.changed)}</div>
            )}
          </div>
        </div>
      )}
    </div>
  )
}
