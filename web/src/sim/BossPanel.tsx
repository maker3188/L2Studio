// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useMemo, useState, type ReactNode } from 'react'
import { AlertTriangle, CheckCircle2, Info, Loader2, Search, XCircle } from 'lucide-react'
import { api, ApiError, type BossBrief, type BossDossierData, type BossScript, type LabCheck, type ScriptConst } from '../api'
import { Badge, Seg } from '../ui'
import { DropSimPanel } from './DropSimPanel'
import { LOCALE, tr, trx } from '../i18n'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
type Tab = 'overview' | 'script' | 'drop' | 'settings'

const nf = (n: number) => Math.round(n).toLocaleString(LOCALE)

export function ChecksBox(props: { checks: LabCheck[]; okText?: string }) {
  if (props.checks.length === 0)
    return (
      <div className="flex items-center gap-2 rounded-lg bg-emerald-500/10 px-3 py-2 text-xs text-emerald-300 ring-1 ring-emerald-500/20">
        <CheckCircle2 size={14} /> {props.okText ?? tr('Проблем не найдено')}
      </div>
    )
  const icon = (s: LabCheck['sev']) =>
    s === 'error' ? <XCircle size={14} className="mt-0.5 shrink-0 text-red-400" /> : s === 'warn' ? <AlertTriangle size={14} className="mt-0.5 shrink-0 text-amber-400" /> : <Info size={14} className="mt-0.5 shrink-0 text-sky-400" />
  return (
    <div className="space-y-1 rounded-lg bg-ink-800/60 p-3 ring-1 ring-ink-700">
      {props.checks.map((c, i) => (
        <div key={i} className="flex gap-2 text-xs leading-relaxed text-ink-200">
          {icon(c.sev)}
          <span>{c.text}</span>
        </div>
      ))}
    </div>
  )
}

export function Card(props: { title: string; children: ReactNode; hint?: string }) {
  return (
    <div className="rounded-lg bg-ink-800/60 p-3 ring-1 ring-ink-700">
      <div className="mb-2 flex items-baseline gap-2">
        <span className={`text-xs font-semibold tracking-wide text-gold-300 ${props.title.includes('/') ? 'font-mono' : 'uppercase'}`}>{props.title}</span>
        {props.hint && <span className="text-[11px] text-ink-500">{props.hint}</span>}
      </div>
      {props.children}
    </div>
  )
}

const statusLabel = (s: number | null): { text: string; tone: 'green' | 'gold' | 'red' | 'neutral' } =>
  s === null ? { text: tr('нет в БД'), tone: 'neutral' } : s === 0 ? { text: tr('жив'), tone: 'green' } : s === 3 ? { text: tr('убит'), tone: 'red' } : { text: tr('статус {0}', s), tone: 'gold' }

function num(v: string | undefined) {
  const n = Number(String(v ?? '').replace(/[^\d.-]/g, ''))
  return Number.isFinite(n) ? n : 0
}

export function BossPanel(props: { initialId?: number | null; onOpenNpc: (id: number) => void; onOpenItem: (id: number) => void }) {
  const [list, setList] = useState<BossBrief[]>([])
  const [dbUp, setDbUp] = useState(true)
  const [sel, setSel] = useState<number | null>(props.initialId ?? null)
  const [d, setD] = useState<BossDossierData | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [tab, setTab] = useState<Tab>('overview')
  const [text, setText] = useState('')
  const [hits, setHits] = useState<{ id: number; name: string; level: string | null }[]>([])

  useEffect(() => {
    api
      .labBosses()
      .then((r) => {
        setList(r.bosses)
        setDbUp(r.dbUp)
      })
      .catch((e) => setErr(errText(e)))
  }, [])

  useEffect(() => {
    if (sel === null) return
    let alive = true
    setBusy(true)
    setErr(null)
    api
      .labBoss(sel)
      .then((r) => alive && setD(r))
      .catch((e) => alive && setErr(errText(e)))
      .finally(() => alive && setBusy(false))
    return () => {
      alive = false
    }
  }, [sel])

  useEffect(() => {
    const t = text.trim()
    if (!t) {
      setHits([])
      return
    }
    const h = window.setTimeout(() => {
      api
        .npcs({ q: t, group: 'boss', offset: 0, limit: 10 })
        .then((r) => setHits(r.rows.filter((x) => x.server).map((x) => ({ id: x.id, name: x.name, level: x.level }))))
        .catch(() => setHits([]))
    }, 200)
    return () => window.clearTimeout(h)
  }, [text])

  return (
    <div className="flex min-h-[560px] gap-4">
      <aside className="w-[250px] shrink-0 space-y-2">
        <div className="relative">
          <Search size={14} className="pointer-events-none absolute top-2 left-2.5 text-ink-400" />
          <input
            value={text}
            onChange={(e) => setText(e.target.value)}
            placeholder={tr('Любой рейд-босс: id, имя…')}
            className="h-8 w-full rounded-md bg-ink-900 pr-2 pl-8 text-xs ring-1 ring-ink-600 outline-none placeholder:text-ink-500 focus:ring-gold-600"
          />
          {hits.length > 0 && (
            <div className="absolute z-10 mt-1 w-full overflow-hidden rounded-md bg-ink-800 shadow-lg ring-1 ring-ink-600">
              {hits.map((h) => (
                <button
                  key={h.id}
                  className="flex w-full items-center gap-2 px-2 py-1.5 text-left text-xs hover:bg-ink-700"
                  onClick={() => {
                    setSel(h.id)
                    setText('')
                    setHits([])
                  }}
                >
                  <span className="font-mono text-ink-500">{h.id}</span>
                  <span className="flex-1 truncate text-ink-100">{h.name}</span>
                  <span className="text-ink-400">{h.level}</span>
                </button>
              ))}
            </div>
          )}
        </div>
        <div className="text-[11px] text-ink-500">{trx('Эпические боссы{0}', dbUp ? '' : tr(' (БД не запущена — статусов нет)'))}</div>
        <div className="space-y-0.5">
          {list.map((b) => {
            const st = statusLabel(b.dbStatus)
            return (
              <button
                key={b.id}
                onClick={() => {
                  setSel(b.id)
                  setTab('overview')
                }}
                className={`flex w-full items-center gap-2 rounded-md px-2 py-1.5 text-left text-xs ${sel === b.id ? 'bg-gold-900/60 text-gold-200' : 'text-ink-200 hover:bg-ink-800'}`}
              >
                <span className="flex-1 truncate">{b.name}</span>
                <span className="text-ink-500">{b.level}</span>
                {dbUp && <Badge tone={st.tone}>{st.text}</Badge>}
              </button>
            )
          })}
        </div>
      </aside>

      <div className="min-w-0 flex-1 space-y-3">
        {sel === null && <p className="text-xs text-ink-400">{tr('Выберите босса слева — соберу досье: параметры, респаун, условия входа, скрипт, инстанс и найду ошибки конфигурации.')}</p>}
        {busy && <Loader2 className="animate-spin text-ink-400" size={18} />}
        {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
        {d && sel !== null && !busy && (
          <>
            <div className="flex flex-wrap items-center gap-2">
              <button {...refOf('npc', d.id)} className="text-[17px] font-semibold text-ink-100 hover:text-gold-300" onClick={() => props.onOpenNpc(d.id)} title={tr('Открыть карточку NPC')}>
                {d.name}
              </button>
              {d.title && <span className="text-sm text-gold-300">{d.title}</span>}
              <Badge>id {d.id}</Badge>
              <Badge>{trx('ур. {0}', d.level)}</Badge>
              <Badge tone={d.type === 'GrandBoss' ? 'red' : 'gold'}>{d.type === 'GrandBoss' ? tr('эпик') : d.type}</Badge>
              <Seg<Tab>
                value={tab}
                onChange={setTab}
                options={[
                  { value: 'overview', label: tr('Обзор') },
                  { value: 'script', label: tr('Скрипт{0}', d.scripts.filter((s) => !s.brief).length ? ` · ${d.scripts.filter((s) => !s.brief).length}` : '') },
                  { value: 'drop', label: tr('Дроп') },
                  { value: 'settings', label: tr('Настройки') },
                ]}
              />
            </div>
            <ChecksBox checks={d.checks} okText={tr('Проблем с конфигурацией босса не найдено')} />
            {tab === 'overview' && <Overview d={d} onOpenItem={props.onOpenItem} />}
            {tab === 'script' && <ScriptTab d={d} onOpenItem={props.onOpenItem} />}
            {tab === 'drop' && <DropSimPanel key={d.id} npcId={d.id} onOpenItem={props.onOpenItem} />}
            {tab === 'settings' && <SettingsTab d={d} />}
          </>
        )}
      </div>
    </div>
  )
}

function Overview(props: { d: BossDossierData; onOpenItem: (id: number) => void }) {
  const { d } = props
  const main = d.scripts.find((s) => s.main)
  const hp = num(d.stats.find((s) => s[0] === 'HP')?.[1])
  const [players, setPlayers] = useState('9')
  const [dps, setDps] = useState('4000')
  const total = Math.max(0, Number(players) * Number(dps))
  const minutes = total > 0 ? hp / total / 60 : 0
  const inst = d.instances[0]
  const limit = inst ? Number(inst.activityMin) : 0
  const rs = d.respawn
  const db = rs.db.row
  const stat = (label: string) => d.stats.find((s) => s[0] === label)?.[1]
  const entryItems = main?.requiredItems ?? []
  const playerLimits = (main?.limits ?? []).filter((l) => /PLAYER|PEOPLE|MEMBER|MIN_|MAX_|LEVEL|LV/i.test(l.name))
  const iniMin = rs.ini.filter((e) => /Min|Max|Player/i.test(e.key) && !/Interval|Random/.test(e.key))
  return (
    <div className="grid gap-3 @3xl:grid-cols-2">
      <Card title={tr('Параметры боя')} hint={tr('из stats/npcs')}>
        <div className="grid grid-cols-2 gap-x-4 gap-y-0.5 text-xs">
          {d.stats.slice(0, 16).map(([k, v]) => (
            <div key={k} className="flex justify-between gap-2">
              <span className="text-ink-400">{k}</span>
              <span className="font-mono text-ink-100">{v}</span>
            </div>
          ))}
        </div>
        <div className="mt-2 text-[11px] text-ink-500">
          {trx('Скиллов: {0}', d.skills.length)}
          {d.skills.some((s) => !s.server) && <span className="ml-1 text-red-300">{tr('(есть отсутствующие на сервере)')}</span>}
          {d.minions.length > 0 && <>{' '}{trx('· Свита: {0}', d.minions.map((m) => `${m.name ?? m.id} ×${m.count}`).join(', '))}</>}
        </div>
      </Card>

      <Card title={tr('Сколько убивать')} hint={tr('грубая оценка по HP')}>
        <div className="flex flex-wrap items-center gap-2 text-xs text-ink-300">
          <input title={tr('Сколько игроков бьёт босса')} className="h-7 w-14 rounded bg-ink-900 px-2 font-mono text-ink-100 ring-1 ring-ink-600" value={players} onChange={(e) => setPlayers(e.target.value.replace(/\D/g, ''))} />
          {trx('игроков по{0}урона/сек', <input title={tr('Сколько урона в секунду наносит один игрок')} className="h-7 w-20 rounded bg-ink-900 px-2 font-mono text-ink-100 ring-1 ring-ink-600" value={dps} onChange={(e) => setDps(e.target.value.replace(/\D/g, ''))} />)}
        </div>
        <div className="mt-2 text-sm text-ink-100">
          {hp > 0 && total > 0 ? (
            <>
              {trx('≈ {0} мин на {1} HP', <b>{minutes < 1 ? '<1' : Math.round(minutes)}</b>, nf(hp))}
              {limit > 0 && (
                <span className={minutes <= limit ? 'ml-2 text-emerald-300' : 'ml-2 text-red-300'}>
                  {minutes <= limit ? tr('укладываются в {0} мин инстанса', limit) : tr('не укладываются в {0} мин инстанса', limit)}
                </span>
              )}
            </>
          ) : (
            '—'
          )}
        </div>
        <p className="mt-1 text-[11px] text-ink-500">
          {trx('Без учёта защиты ({0} физ / {1} маг), регенерации, лечения босса и перерывов. Реальный DPS вашего класса считайте из игры.', stat('P. Def.') ?? '?', stat('M. Def.') ?? '?')}
        </p>
      </Card>

      <Card title={tr('Респаун')}>
        {rs.minH !== undefined && rs.maxH !== undefined ? (
          <div className="text-xs text-ink-200">
            {trx('Интервал {0} ± разброс {1} → возвращается через {2} ({3}–{4} суток) после убийства.', <b>{trx('{0} ч', rs.intervalH)}</b>, <b>{trx('{0} ч', rs.randomH)}</b>, <b>{trx('{0}–{1} ч', rs.minH, rs.maxH)}</b>, Math.round((rs.minH / 24) * 10) / 10, Math.round((rs.maxH / 24) * 10) / 10)}
          </div>
        ) : (
          <div className="text-xs text-ink-400">{rs.note ?? tr('Респаун задаётся спауном/скриптом, не GrandBoss.ini')}</div>
        )}
        <div className="mt-2 text-xs text-ink-300">
          {!rs.db.dbUp ? (
            tr('БД не запущена — состояние неизвестно')
          ) : db ? (
            <>
              {trx('В БД ({0}): статус {1}{2} · HP {3} · точка {4}, {5}, {6}', rs.db.table, <b>{db.status}</b>, db.respawnTime ? <>{' '}{trx('· вернётся {0}', db.respawnTime)}</> : '', nf(db.currentHp), db.x, db.y, db.z)}
            </>
          ) : (
            tr('Строки этого босса в БД нет')
          )}
        </div>
      </Card>

      <Card title={tr('Вход и лимиты')} hint={tr('по коду скрипта и настройкам')}>
        {playerLimits.length === 0 && entryItems.length === 0 && iniMin.length === 0 && !inst ? (
          <div className="text-xs text-ink-400">{tr('Особых условий входа в коде не найдено (проверьте вкладку «Скрипт», строки с условиями).')}</div>
        ) : (
          <div className="space-y-1 text-xs text-ink-200">
            {playerLimits.map((l) => (
              <Line key={l.name} k={l.name} v={String(l.value)} hint={l.comment} />
            ))}
            {iniMin.map((e) => (
              <Line key={e.key} k={e.key} v={e.value} hint={e.comment} />
            ))}
            {entryItems.map((r) => (
              <div key={r.name} className="flex items-center gap-2">
                <span className="text-ink-400">{tr('Нужен предмет')}</span>
                <button {...refOf('item', r.id)} className="text-gold-300 hover:underline" onClick={() => props.onOpenItem(r.id)}>
                  {r.item ?? `#${r.id}`}
                </button>
                <span className="text-ink-500">
                  {r.dropSources !== undefined && tr('дроп: {0} NPC · магазины/обмен: {1}', r.dropSources, r.shops)}
                </span>
              </div>
            ))}
            {inst && (
              <div className="text-ink-300">
                {trx('Инстанс {0}{1}: {2} мин, призыв {3}, повторный вход: {4}', inst.id, inst.name ? ` «${inst.name}»` : '', inst.activityMin, inst.allowSummon === 'true' ? tr('разрешён') : tr('запрещён'), inst.reenter.length ? inst.reenter.join('; ') : tr('без ограничений'))}
              </div>
            )}
          </div>
        )}
      </Card>

      {d.skills.length > 0 && (
        <div className="@3xl:col-span-2">
          <Card title={tr('Скиллы босса')}>
            <div className="flex flex-wrap gap-1.5">
              {d.skills.map((s, i) => (
                <span key={i} className={`rounded px-1.5 py-0.5 text-[11px] ring-1 ${s.server ? 'bg-ink-900 text-ink-200 ring-ink-700' : 'bg-red-500/10 text-red-300 ring-red-500/30'}`} title={s.ai ? tr('используется AI-скриптом') : undefined}>
                  {s.name ?? `#${s.id}`} <span className="text-ink-500">{s.level}</span>
                  {s.ai && ' · AI'}
                </span>
              ))}
            </div>
          </Card>
        </div>
      )}
    </div>
  )
}

function Line(props: { k: string; v: string; hint?: string | null }) {
  return (
    <div className="flex items-baseline gap-2">
      <span className="font-mono text-ink-400">{props.k}</span>
      <span className="font-mono text-ink-100">{props.v}</span>
      {props.hint && <span className="truncate text-ink-500">{props.hint}</span>}
    </div>
  )
}

function ConstTable(props: { title: string; rows: ScriptConst[] | undefined; onOpenItem?: (id: number) => void; item?: boolean }) {
  if (!props.rows || props.rows.length === 0) return null
  return (
    <div>
      <div className="mb-0.5 text-[11px] text-ink-500">{props.title}</div>
      {props.rows.map((r) => (
        <div key={r.name} className="flex items-baseline gap-2 text-xs">
          <span className="w-64 shrink-0 truncate font-mono text-ink-400" title={tr('строка {0}', r.line)}>
            {r.name}
          </span>
          <span className="w-20 shrink-0 text-right font-mono text-ink-100">{r.value}</span>
          {r.resolved !== undefined && (
            <button className={`truncate ${r.resolved ? 'text-gold-300 hover:underline' : 'text-red-300'}`} onClick={() => props.item && props.onOpenItem?.(r.value)} disabled={!props.item}>
              {r.resolved ?? tr('нет на сервере')}
            </button>
          )}
          {r.comment && <span className="truncate text-ink-500">{r.comment}</span>}
        </div>
      ))}
    </div>
  )
}

function ScriptTab(props: { d: BossDossierData; onOpenItem: (id: number) => void }) {
  const [open, setOpen] = useState<string | null>(null)
  const scripts = props.d.scripts
  if (scripts.length === 0) return <p className="text-xs text-ink-400">{tr('Ни один скрипт не упоминает этого босса — он работает на обычном AI из XML.')}</p>
  return (
    <div className="space-y-3">
      {scripts.map((s: BossScript) =>
        s.brief ? (
          <div key={s.path} className="font-mono text-[11px] text-ink-500">
            {s.path} <span className="text-ink-600">{tr('(упоминание)')}</span>
          </div>
        ) : (
          <Card key={s.path} title={s.path} hint={s.main ? tr('основной скрипт') : tr('связанный скрипт')}>
            <div className="space-y-2">
              <ConstTable title={tr('Лимиты и условия')} rows={s.limits} />
              <ConstTable title={tr('Время')} rows={s.times} />
              <ConstTable title={tr('Предметы')} rows={s.items} item onOpenItem={props.onOpenItem} />
              <ConstTable title={tr('NPC в скрипте')} rows={s.npcs} />
              <ConstTable title={tr('Статусы')} rows={s.statuses} />
              {s.skills && s.skills.length > 0 && (
                <div>
                  <div className="mb-0.5 text-[11px] text-ink-500">{tr('Скиллы скрипта')}</div>
                  {s.skills.map((k) => (
                    <div key={k.name + k.line} className="flex items-baseline gap-2 text-xs">
                      <span className={k.ok ? 'text-emerald-400' : 'text-red-400'}>{k.ok ? '✓' : '✗'}</span>
                      <span className="w-60 shrink-0 truncate font-mono text-ink-400">{k.name}</span>
                      <span className="font-mono text-ink-100">
                        {k.id}:{k.level}
                      </span>
                      <span className={`truncate ${k.serverName ? 'text-ink-200' : 'text-red-300'}`}>{k.serverName ?? tr('нет на сервере')}</span>
                    </div>
                  ))}
                </div>
              )}
              {s.zones && s.zones.length > 0 && (
                <div className="text-xs text-ink-300">
                  {tr('Зоны:')}{' '}
                  {s.zones.map((z) => (
                    <span key={z.id} className={`mr-2 font-mono ${z.ok ? 'text-ink-200' : 'text-red-300'}`}>
                      {z.id}
                      {z.ok ? '' : tr(' (нет!)')}
                    </span>
                  ))}
                </div>
              )}
              {s.doors && s.doors.length > 0 && (
                <div className="text-xs text-ink-300">{trx('Двери: {0}', s.doors.map((x) => `${x.name} (${x.count})`).join(', '))}</div>
              )}
              {s.conditions && s.conditions.length > 0 && (
                <div>
                  <button className="text-[11px] text-ink-500 hover:text-gold-300" onClick={() => setOpen(open === s.path ? null : s.path)}>
                    {trx('{0} строки кода с проверками входа ({1})', open === s.path ? '▾' : '▸', s.conditions.length)}
                  </button>
                  {open === s.path && (
                    <pre className="mt-1 max-h-72 overflow-auto rounded bg-ink-950 p-2 text-[11px] leading-snug text-ink-300">
                      {s.conditions.map((c) => `${String(c.line).padStart(5)}  ${c.text}`).join('\n')}
                    </pre>
                  )}
                </div>
              )}
            </div>
          </Card>
        ),
      )}
    </div>
  )
}

function SettingsTab(props: { d: BossDossierData }) {
  const { d } = props
  const all = useMemo(() => d.settings, [d.settings])
  return (
    <div className="space-y-3">
      <Card title={tr('Настройки этого босса')} hint="GrandBoss.ini">
        {d.respawn.ini.length === 0 ? (
          <div className="text-xs text-ink-400">{tr('Для этого босса в GrandBoss.ini ничего нет.')}</div>
        ) : (
          d.respawn.ini.map((e) => (
            <div key={e.key} className="py-0.5 text-xs">
              <span className="font-mono text-ink-300">{e.key}</span> = <span className="font-mono text-ink-100">{e.value}</span>
              {e.default !== null && e.default !== e.value && <span className="ml-2 text-amber-300">{trx('(по умолчанию {0})', e.default)}</span>}
              <div className="text-[11px] text-ink-500">{e.comment}</div>
            </div>
          ))
        )}
      </Card>
      <Card title={tr('Общие настройки рейдов и боссов')} hint={tr('NPC.ini, Rates.ini, GrandBoss.ini — влияют на всех')}>
        {all.length === 0 && <div className="text-xs text-ink-400">{tr('Нет.')}</div>}
        {all.map((e) => (
          <div key={e.file + e.key} className="py-0.5 text-xs">
            <span className="text-ink-500">{e.file}</span> <span className="font-mono text-ink-300">{e.key}</span> = <span className={`font-mono ${e.changed ? 'text-gold-300' : 'text-ink-100'}`}>{e.value}</span>
            {e.changed && <span className="ml-2 text-amber-300">{trx('(по умолчанию {0})', e.default)}</span>}
          </div>
        ))}
      </Card>
    </div>
  )
}
