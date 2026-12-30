// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useMemo, useState } from 'react'
import { AlertTriangle, Loader2, Pencil } from 'lucide-react'
import { api, ApiError, type SkillBatchResult, type SkillXml } from '../api'
import { Badge, Seg } from '../ui'
import { Section } from '../items/ItemsView'
import { tr, trx } from '../i18n'
import { useDirty, useReload, useSaveKey } from '../nav/nav'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
type Op = 'scale' | 'add' | 'set'
type Grow = 'linear' | 'repeat'
const NUM = /^-?\d+(\.\d+)?$/
const INT = /^-?\d+$/
const inp = 'h-7 rounded-md bg-ink-900 px-2 text-[12.5px] text-ink-100 ring-1 ring-ink-700 focus:outline-none focus:ring-gold-500'

const split = (s: string) => s.trim().split(/\s+/).filter(Boolean)
const fmt = (v: number) => {
  const s = v.toFixed(4).replace(/0+$/, '').replace(/\.$/, '')
  return s === '-0' ? '0' : s
}

/** Same rule as the server: integer tables stay integers, non-numbers are left alone. */
function transform(vals: string[], op: Op, v: number, from: number, to: number): string[] {
  const ints = vals.every((x) => INT.test(x))
  return vals.map((x, i) => {
    const lv = i + 1
    if (lv < from || lv > to || !NUM.test(x)) return x
    const n = Number(x)
    const y = op === 'scale' ? n * v : op === 'add' ? n + v : v
    return ints ? String(Math.round(y)) : fmt(y)
  })
}

function resize(vals: string[], n: number, grow: Grow): string[] {
  if (n <= vals.length) return vals.slice(0, n)
  const out = [...vals]
  const ints = vals.every((x) => INT.test(x))
  const last = vals[vals.length - 1] ?? '0'
  const prev = vals[vals.length - 2]
  const step = grow === 'linear' && prev !== undefined && NUM.test(last) && NUM.test(prev) ? Number(last) - Number(prev) : 0
  for (let k = 1; out.length < n; k++) {
    if (!NUM.test(last)) out.push(last)
    else {
      const y = Number(last) + step * k
      out.push(ints ? String(Math.round(y)) : fmt(y))
    }
  }
  return out
}

function Graph({ base, now }: { base: string[]; now: string[] }) {
  const a = base.map(Number)
  const b = now.map(Number)
  if (![...a, ...b].every(Number.isFinite) || b.length < 2) return null
  const all = [...a, ...b]
  const lo = Math.min(...all)
  const hi = Math.max(...all)
  const W = 220
  const H = 44
  const n = Math.max(a.length, b.length)
  const pts = (v: number[]) =>
    v.map((y, i) => `${((i / Math.max(1, n - 1)) * (W - 4) + 2).toFixed(1)},${(H - 2 - ((y - lo) / (hi - lo || 1)) * (H - 4)).toFixed(1)}`).join(' ')
  const changed = base.join(' ') !== now.join(' ')
  return (
    <svg width={W} height={H} className="shrink-0 rounded bg-ink-900/70" aria-label={tr('график значений по уровням')}>
      {changed && <polyline points={pts(a)} fill="none" stroke="currentColor" strokeWidth="1" className="text-ink-500" />}
      <polyline points={pts(b)} fill="none" stroke="currentColor" strokeWidth="1.5" className={changed ? 'text-gold-400' : 'text-sky-300'} />
    </svg>
  )
}

/** edit a skill's per-level tables and simple props, add/remove levels, run one table change over many skills. */
export function SkillEditPanel({ id, onSaved }: { id: number; onSaved: () => void }) {
  const [base, setBase] = useState<SkillXml | null>(null)
  const [tables, setTables] = useState<Record<string, string>>({})
  const [props, setProps] = useState<Record<string, string>>({})
  const [levels, setLevels] = useState(0)
  const [err, setErr] = useState<string | null>(null)
  const [msg, setMsg] = useState<string[]>([])
  const [busy, setBusy] = useState(false)
  // tool row
  const [tName, setTName] = useState('')
  const [op, setOp] = useState<Op>('scale')
  const [val, setVal] = useState('1.1')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [grow, setGrow] = useState<Grow>('linear')
  const [newLv, setNewLv] = useState('')
  // batch
  const [bq, setBq] = useState('')
  const [bres, setBres] = useState<SkillBatchResult | null>(null)
  // copy
  const [cpOpen, setCpOpen] = useState(false)
  const [cpId, setCpId] = useState('')
  const [cpName, setCpName] = useState('')
  const [cpMsg, setCpMsg] = useState<string[]>([])

  const load = () => {
    setErr(null)
    api
      .skillXml(id)
      .then((x) => {
        setBase(x)
        setTables(Object.fromEntries(x.tables.map((t) => [t.name, t.values.join(' ')])))
        setProps(Object.fromEntries(x.props.map((p) => [p.tag, p.value])))
        setLevels(x.levels)
        setNewLv(String(x.levels))
        setTName((cur) => (x.tables.some((t) => t.name === cur) ? cur : (x.tables.find((t) => t.perLevel && t.numeric)?.name ?? x.tables[0]?.name ?? '')))
        setBres(null)
      })
      .catch((e: unknown) => setErr(errText(e)))
  }
  useEffect(load, [id])

  const dirty = useMemo(() => {
    if (!base) return { tables: {} as Record<string, string[]>, props: {} as Record<string, string>, levels: false }
    const t: Record<string, string[]> = {}
    for (const x of base.tables) if (split(tables[x.name] ?? '').join(' ') !== x.values.join(' ')) t[x.name] = split(tables[x.name] ?? '')
    const p: Record<string, string> = {}
    for (const x of base.props) if ((props[x.tag] ?? '').trim() !== x.value) p[x.tag] = (props[x.tag] ?? '').trim()
    return { tables: t, props: p, levels: levels !== base.levels }
  }, [base, tables, props, levels])
  const nDirty = Object.keys(dirty.tables).length + Object.keys(dirty.props).length + (dirty.levels ? 1 : 0)
  useDirty(nDirty > 0)
  useSaveKey(() => {
    if (nDirty > 0 && !busy) void save()
  })
  useReload(load)

  if (err && !base) return <div className="px-5 pb-4 text-xs text-red-300">{trx('Редактор: {0}', err)}</div>
  if (!base) return null

  const opNum = Number(val.replace(',', '.'))
  const fromN = from.trim() ? Number(from) : 1
  const toN = to.trim() ? Number(to) : Number.MAX_SAFE_INTEGER

  const applyTool = () => {
    if (!tName || !Number.isFinite(opNum)) return
    setTables((s) => ({ ...s, [tName]: transform(split(s[tName] ?? ''), op, opNum, fromN, toN).join(' ') }))
  }

  const applyLevels = () => {
    const n = Number(newLv)
    if (!Number.isInteger(n) || n < 1 || n > 999) return
    setTables((s) => {
      const out = { ...s }
      for (const t of base.tables) if (t.perLevel) out[t.name] = resize(split(s[t.name] ?? ''), n, grow).join(' ')
      return out
    })
    setLevels(n)
  }

  const save = async () => {
    setBusy(true)
    setErr(null)
    setMsg([])
    try {
      const body: { tables?: Record<string, string[]>; props?: Record<string, string>; levels?: number } = {}
      if (Object.keys(dirty.tables).length) body.tables = dirty.tables
      if (Object.keys(dirty.props).length) body.props = dirty.props
      if (dirty.levels) body.levels = levels
      const r = await api.skillUpdate(id, body)
      setMsg(r.next)
      load()
      onSaved()
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }

  const batch = async (apply: boolean) => {
    if (apply && bres && !window.confirm(tr('Записать изменение таблицы {0} в {1} скиллов? Каждый получит отдельную запись в истории.', tName, bres.changed))) return
    setBusy(true)
    setErr(null)
    try {
      const ids = bq
        .split(/[\s,]+/)
        .filter((x) => /^\d+$/.test(x))
        .map(Number)
      const onlyIds = ids.length > 0 && bq.split(/[\s,]+/).filter(Boolean).every((x) => /^\d+$/.test(x))
      const r = await api.skillBatch({
        table: tName,
        op,
        value: opNum,
        from: from.trim() ? fromN : undefined,
        to: to.trim() ? toN : undefined,
        select: onlyIds ? { ids } : bq.trim() ? { q: bq.trim() } : { ids: [id] },
        apply,
      })
      setBres(r)
      if (apply) {
        load()
        onSaved()
      }
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }

  const openCopy = () => {
    setCpOpen(true)
    setCpMsg([])
    setCpName(tr('{0} (копия)', base.name))
    api
      .skillFreeId(100000)
      .then((r) => setCpId(String(r.id)))
      .catch(() => setCpId(''))
  }

  const doCopy = async () => {
    setBusy(true)
    setErr(null)
    try {
      const r = await api.skillCopy(id, Number(cpId), cpName.trim())
      setCpMsg([tr('Создан скилл #{0} в {1} — найдите его в списке по id.', r.id, r.file), ...r.next])
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }

  const perLevelLen = (t: SkillXml['tables'][number]) => split(tables[t.name] ?? '').length

  return (
    <div className="px-5 pb-4">
      <Section icon={<Pencil size={14} />} title={tr('Правка на сервере · {0}', base.file)}>
        <div className="mb-2 text-[11px] text-ink-500">
          {tr('Значения по уровням — через пробел, по одному на уровень. Инструмент ниже меняет выбранную таблицу на диапазоне уровней. Ничего не пишется до «Сохранить».')}
        </div>

        {/* tool row */}
        <div className="flex flex-wrap items-center gap-2 rounded-md bg-ink-900/60 p-2 text-[12px] text-ink-300 ring-1 ring-ink-700">
          <select title={tr('Таблица, которую меняем')} value={tName} onChange={(e) => setTName(e.target.value)} className={`${inp} font-mono`}>
            {base.tables.map((t) => (
              <option key={t.name} value={t.name}>
                {t.name}
              </option>
            ))}
          </select>
          <Seg<Op> value={op} onChange={setOp} options={[{ value: 'scale', label: '×' }, { value: 'add', label: '+' }, { value: 'set', label: '=' }]} />
          <input title={tr('Число для действия: ×1.1 — на 10% больше, +5 — прибавить, = — задать')} value={val} onChange={(e) => setVal(e.target.value)} className={`${inp} w-20`} />
          {trx('ур.{0}–', <input value={from} onChange={(e) => setFrom(e.target.value)} placeholder="1" className={`${inp} w-12`} />)}
          <input value={to} onChange={(e) => setTo(e.target.value)} placeholder={tr('все')} className={`${inp} w-12`} />
          <button title={tr('Пересчитать выбранные уровни таблицы. В файл попадёт после «Сохранить»')} onClick={applyTool} disabled={!tName} className="rounded-md bg-ink-700 px-2.5 py-1 text-ink-100 hover:bg-ink-600 disabled:opacity-40">
            {tr('Применить к таблице')}
          </button>
        </div>

        {base.tables.some((t) => t.name.toLowerCase().startsWith('#ench')) && base.tables.find((t) => t.name === tName)?.perLevel && (
          <div className="mt-1 flex items-center gap-1 text-[11px] text-amber-300">
            <AlertTriangle size={11} />{' '}{trx('Таблицы заточки (#ench…) меняются отдельно: подняли {0} — проверьте, что заточка не стала слабее последнего уровня.', tName)}
          </div>
        )}

        {/* tables */}
        <div className="mt-2 space-y-2">
          {base.tables.length === 0 && <div className="text-xs text-ink-400">{tr('У скилла нет таблиц по уровням.')}</div>}
          {base.tables.map((t) => {
            const now = split(tables[t.name] ?? '')
            const bad = t.perLevel && now.length !== levels
            return (
              <div key={t.name} className="flex flex-wrap items-start gap-2">
                <div className="w-40 shrink-0 pt-1">
                  <div className="font-mono text-[12px] text-ink-100">{t.name}</div>
                  <div className="mt-0.5 flex flex-wrap gap-1">
                    {t.perLevel ? <Badge>{tr('по уровням')}</Badge> : <Badge tone="gold">{trx('{0} знач.', t.values.length)}</Badge>}
                    {dirty.tables[t.name] && <Badge tone="blue">{tr('изменено')}</Badge>}
                  </div>
                </div>
                {t.numeric && <Graph base={t.values} now={now} />}
                <div className="min-w-[240px] flex-1">
                  <textarea title={tr('Значения по уровням через пробел: первое — уровень 1')}
                    value={tables[t.name] ?? ''}
                    onChange={(e) => setTables((s) => ({ ...s, [t.name]: e.target.value }))}
                    rows={2}
                    spellCheck={false}
                    className="w-full rounded-md bg-ink-900 px-2 py-1 font-mono text-[11.5px] text-ink-100 ring-1 ring-ink-700 focus:outline-none focus:ring-gold-500"
                  />
                  {bad && (
                    <div className="flex items-center gap-1 text-[11px] text-amber-300">
                      <AlertTriangle size={11} />{' '}{trx('значений {0}, а уровней {1}', perLevelLen(t), levels)}
                    </div>
                  )}
                </div>
              </div>
            )
          })}
        </div>

        {/* props */}
        {base.props.length > 0 && (
          <div className="mt-3 grid gap-x-4 gap-y-1 @md:grid-cols-2">
            {base.props.map((p) => (
              <label key={p.tag} className="flex items-center gap-2 text-[12px]">
                <span className="w-36 shrink-0 truncate font-mono text-ink-400" title={p.tag}>
                  {p.tag}
                </span>
                <input
                  value={props[p.tag] ?? ''}
                  onChange={(e) => setProps((s) => ({ ...s, [p.tag]: e.target.value }))}
                  className={`${inp} min-w-0 flex-1 font-mono ${dirty.props[p.tag] !== undefined ? 'ring-sky-500' : ''}`}
                />
              </label>
            ))}
          </div>
        )}

        {/* levels */}
        <div className="mt-3 flex flex-wrap items-center gap-2 text-[12px] text-ink-300">
          {tr('Уровней:')}
          <input title={tr('Сколько уровней должно быть у скилла')} value={newLv} onChange={(e) => setNewLv(e.target.value)} className={`${inp} w-16`} />
          <Seg<Grow> value={grow} onChange={setGrow} options={[{ value: 'linear', label: tr('продолжить шаг') }, { value: 'repeat', label: tr('повторить последнее') }]} />
          <button title={tr('Удлинить или укоротить таблицы. В файл попадёт после «Сохранить»')} onClick={applyLevels} className="rounded-md bg-ink-700 px-2.5 py-1 text-ink-100 hover:bg-ink-600">
            {tr('Изменить число уровней')}
          </button>
          <span className="text-[11px] text-ink-500">{tr('дотягивает все таблицы «по уровням»; таблицы заточки не трогает')}</span>
        </div>

        <div className="mt-3 flex flex-wrap items-center gap-2">
          <button title={tr('Записать в файл (Ctrl+S). Отменить можно в «Журнале»')} onClick={save} disabled={busy || nDirty === 0} className="rounded-md bg-gold-600 px-3 py-1.5 text-[12.5px] font-medium text-ink-950 hover:bg-gold-500 disabled:opacity-40">
            {trx('Сохранить{0}', nDirty ? ` (${nDirty})` : '')}
          </button>
          <button title={tr('Вернуть всё как в файле: несохранённые правки пропадут')} onClick={load} disabled={busy || nDirty === 0} className="rounded-md bg-ink-700 px-3 py-1.5 text-[12.5px] text-ink-100 hover:bg-ink-600 disabled:opacity-40">
            {tr('Сбросить')}
          </button>
          {busy && <Loader2 size={14} className="animate-spin" />}
        </div>
        {err && <div className="mt-2 rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
        {msg.map((m, i) => (
          <div key={i} className="mt-1 text-[11px] text-emerald-300/90">
            {m}
          </div>
        ))}

        {/* copy */}
        <div className="mt-4 rounded-md bg-ink-900/60 p-2 ring-1 ring-ink-700">
          {!cpOpen ? (
            <button title={tr('Сделать свой скилл с такими же таблицами и эффектами под новым id')} onClick={openCopy} className="rounded-md bg-ink-700 px-2.5 py-1 text-[12px] text-ink-100 hover:bg-ink-600">
              {tr('Создать скилл на основе этого…')}
            </button>
          ) : (
            <div className="space-y-2 text-[12px] text-ink-300">
              <div className="text-[11px] text-ink-500">
                {tr('Копия всего блока (таблицы, эффекты, условия, маршруты заточки) под новым id — в stats/skills/custom/studio-skills.xml. Исходный скилл не меняется.')}
              </div>
              <div className="flex flex-wrap items-center gap-2">
                {trx('новый id{0}имя', <input title={tr('Свободный id для нового скилла')} value={cpId} onChange={(e) => setCpId(e.target.value)} className={`${inp} w-24`} />)}
                <input title={tr('Имя нового скилла')} value={cpName} onChange={(e) => setCpName(e.target.value)} className={`${inp} w-64`} />
                <button title={tr('Записать копию скилла в файл. Отменить можно в «Журнале»')}
                  onClick={doCopy}
                  disabled={busy || !/^\d+$/.test(cpId) || !cpName.trim()}
                  className="rounded-md bg-gold-600 px-2.5 py-1 font-medium text-ink-950 hover:bg-gold-500 disabled:opacity-40"
                >
                  {tr('Создать')}
                </button>
                <button title={tr('Закрыть, ничего не записывая')} onClick={() => setCpOpen(false)} className="rounded-md px-2 py-1 text-ink-400 hover:text-ink-200">
                  {tr('Отмена')}
                </button>
              </div>
              {cpMsg.map((m, i) => (
                <div key={i} className={`text-[11px] ${/^(ВНИМАНИЕ|WARNING|ATENÇÃO|Клиент|Client)/.test(m) ? 'text-amber-300' : 'text-emerald-300/90'}`}>
                  {m}
                </div>
              ))}
            </div>
          )}
        </div>

        {/* batch */}
        <div className="mt-4 rounded-md bg-ink-900/60 p-2 ring-1 ring-ink-700">
          <div className="text-[12px] font-medium text-ink-200">
            {trx('Пакетно: та же операция с {0} в других скиллах', <span className="font-mono">{tName || '#…'}</span>)}
          </div>
          <div className="mt-1 text-[11px] text-ink-500">{tr('Скиллы: часть имени или список id через запятую. Пусто — только этот скилл. Берутся те, у кого есть такая таблица.')}</div>
          <div className="mt-2 flex flex-wrap items-center gap-2">
            <input value={bq} onChange={(e) => setBq(e.target.value)} placeholder={tr('напр. Slash или 1, 2, 3')} className={`${inp} w-56`} />
            <button title={tr('Показать список изменений. В файлы пока ничего не пишется')} onClick={() => batch(false)} disabled={busy || !tName} className="rounded-md bg-ink-700 px-2.5 py-1 text-[12px] text-ink-100 hover:bg-ink-600 disabled:opacity-40">
              {tr('Предпросмотр')}
            </button>
            <button title={tr('Записать показанные изменения в файлы. Отменить можно в «Журнале»')}
              onClick={() => batch(true)}
              disabled={busy || !bres || bres.applied || bres.changed === 0}
              className="rounded-md bg-gold-600 px-2.5 py-1 text-[12px] font-medium text-ink-950 hover:bg-gold-500 disabled:opacity-40"
            >
              {tr('Записать')}
            </button>
          </div>
          {bres && (
            <div className="mt-2 space-y-1 text-[11.5px]">
              <div className="text-ink-300">
                {trx('{0}: подходит {1} · изменится {2}{3}{4}', bres.applied ? tr('записано') : tr('предпросмотр'), bres.matched, bres.changed, bres.applied ? tr(' · записано {0}', bres.written) : '', bres.failed ? tr(' · ошибок {0}', bres.failed) : '')}
              </div>
              {bres.next?.map((n, i) => (
                <div key={i} className="text-emerald-300/90">
                  {n}
                </div>
              ))}
              {bres.errors.map((e, i) => (
                <div key={i} className="text-red-300">
                  {e}
                </div>
              ))}
              {bres.rows.slice(0, 50).map((r) => (
                <div key={r.id} className="flex flex-wrap gap-2">
                  <span className="w-48 truncate text-ink-200">
                    {r.name} <span className="font-mono text-ink-500">#{r.id}</span>
                  </span>
                  <span className="font-mono text-ink-400">
                    {r.before[0]}…{r.before[r.before.length - 1]} → <span className="text-gold-300">{r.after[0]}…{r.after[r.after.length - 1]}</span>
                  </span>
                </div>
              ))}
              {bres.rows.length > 50 && <div className="text-ink-500">{trx('…и ещё {0}', bres.changed - 50)}</div>}
            </div>
          )}
        </div>
      </Section>
    </div>
  )
}
