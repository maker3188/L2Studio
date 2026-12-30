// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react'
import { Copy, Pencil, Crown, Dices, FileCode2, Loader2, MapPin, Monitor, Search, Server, Skull, Sparkles, TriangleAlert, User, Users, Gem } from 'lucide-react'
import { api, ApiError, type NpcBrief, type NpcCard, type NpcSkill, type QuestLinks, type TexHit } from '../api'
import { Badge, Button, Empty, Seg, useToast } from '../ui'
import { TexIcon } from '../TexIcon'
import { NpcEdit } from './NpcEdit'
import { NpcCopyPanel } from './NpcCopyPanel'
import { ApplyLive } from '../server/ApplyLive'
import { DropSimPanel } from '../sim/DropSimPanel'
import type { DatJump } from '../dat/DatView'
import { KV, LinkBtn, QuestChips, Section, sevDot, sevTone } from '../items/ItemsView'
import { LOCALE, tr, trx } from '../i18n'
import { useTab, useTabPlace, useReload } from '../nav/nav'
import type { Place } from '../nav/model'
import { refOf } from '../nav/refs'

const ROW_H = 44
const PAGE = 200

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))

type GroupF = '' | 'monster' | 'boss' | 'npc'
type IssueF = '' | 'any' | 'error'

function TypeMark({ group, size = 32 }: { group: NpcBrief['group']; size?: number }) {
  const s = Math.round(size * 0.5)
  const [icon, tone] =
    group === 'boss'
      ? [<Crown size={s} />, 'bg-red-500/15 text-red-300 ring-red-500/30']
      : group === 'monster'
        ? [<Skull size={s} />, 'bg-amber-500/10 text-amber-300 ring-amber-500/25']
        : group === 'npc'
          ? [<User size={s} />, 'bg-sky-500/10 text-sky-300 ring-sky-500/25']
          : [<User size={s} />, 'bg-ink-800 text-ink-500 ring-ink-600']
  return (
    <div className={`grid shrink-0 place-items-center rounded-md ring-1 ${tone}`} style={{ width: size, height: size }}>
      {icon}
    </div>
  )
}

export function NpcsView(props: {
  jump: Place & { token: number }
  onOpen: (p: Place) => void
  onOpenTexture: (hit: TexHit) => void
  onOpenDat: (j: DatJump) => void
  onOpenItem: (id: number) => void
  onOpenSkill: (id: number, level?: number) => void
  onOpenHtml: (path: string) => void
}) {
  const [qText, setQText] = useState('')
  const [q, setQ] = useState('')
  const [group, setGroup] = useState<GroupF>('')
  const [issues, setIssues] = useState<IssueF>('')
  const [sel, setSel] = useState<number | null>(props.jump.id ?? null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    const h = window.setTimeout(() => setQ(qText.trim()), 250)
    return () => window.clearTimeout(h)
  }, [qText])

  useEffect(() => {
    setSel(props.jump.id ?? null)
    if (props.jump.q !== undefined) setQText(props.jump.q)
  }, [props.jump])
  const tab = useTab()
  const pick = (id: number) => tab.leave({ mod: 'npc', id }, () => setSel(id))
  const [token, setToken] = useState(0)
  useReload(() => setToken((t) => t + 1))

  return (
    <div className="flex h-full min-h-0">
      <aside className="side-list flex w-[380px] shrink-0 flex-col border-r border-ink-700 bg-ink-900/60">
        <div className="space-y-2 border-b border-ink-700 p-2">
          <div className="relative">
            <Search size={14} className="pointer-events-none absolute top-2 left-2.5 text-ink-400" />
            <input
              value={qText}
              onChange={(e) => setQText(e.target.value)}
              placeholder={tr('id, имя или титул…')}
              className="h-8 w-full rounded-md bg-ink-800 pr-2 pl-8 text-[13px] ring-1 ring-ink-600 outline-none placeholder:text-ink-500 focus:ring-gold-600"
            />
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <Seg<GroupF>
              value={group}
              onChange={setGroup}
              options={[
                { value: '', label: tr('Все') },
                { value: 'monster', label: tr('Монстры') },
                { value: 'boss', label: tr('Боссы') },
                { value: 'npc', label: 'NPC' },
              ]}
            />
            <Seg<IssueF>
              value={issues}
              onChange={setIssues}
              options={[
                { value: '', label: tr('все') },
                { value: 'any', label: tr('с проблемами'), title: tr('Ошибки и предупреждения') },
                { value: 'error', label: tr('ошибки') },
              ]}
            />
          </div>
        </div>
        {error ? (
          <div className="m-2 rounded-md bg-red-500/10 p-2 text-xs text-red-300">{error}</div>
        ) : (
          <NpcList q={q} group={group} issues={issues} token={token} sel={sel} onSel={pick} onError={setError} />
        )}
      </aside>
      <section className="min-w-0 flex-1">
        {sel === null ? (
          <Empty icon={<Skull size={40} />} title={tr('NPC = сервер + клиент + спаун')}>
            {tr('Выберите NPC слева. В карточке — статы и AI с сервера, имя и модель из клиента, скиллы с иконками, дроп и спойл с итоговыми шансами, свита и где NPC стоит в мире.')}
          </Empty>
        ) : (
          <NpcCardView
            key={sel}
            id={sel}
            token={token}
            onOpen={props.onOpen}
            onOpenTexture={props.onOpenTexture}
            onOpenDat={props.onOpenDat}
            onOpenItem={props.onOpenItem}
            onOpenSkill={props.onOpenSkill}
            onOpenHtml={props.onOpenHtml}
            onSel={pick}
          />
        )}
      </section>
    </div>
  )
}

function NpcList(props: { q: string; group: string; issues: string; token: number; sel: number | null; onSel: (id: number) => void; onError: (e: string | null) => void }) {
  const { q, group, issues, token, onError } = props
  const scroller = useRef<HTMLDivElement>(null)
  const [scrollTop, setScrollTop] = useState(0)
  const [height, setHeight] = useState(600)
  const [total, setTotal] = useState<number | null>(null)
  const [pages, setPages] = useState<Map<number, NpcBrief[]>>(new Map())
  const inflight = useRef(new Set<number>())
  const gen = useRef(0)

  useEffect(() => {
    gen.current++
    inflight.current.clear()
    setPages(new Map())
    setTotal(null)
    if (scroller.current) scroller.current.scrollTop = 0
    setScrollTop(0)
  }, [q, group, issues])

  // after an edit: read the rows again in place
  useEffect(() => {
    if (token === 0) return
    gen.current++
    inflight.current.clear()
    setPages(new Map())
  }, [token])

  useEffect(() => {
    const el = scroller.current
    if (!el) return
    const ro = new ResizeObserver(() => el.clientHeight > 0 && setHeight(el.clientHeight))
    ro.observe(el)
    setHeight(el.clientHeight)
    return () => ro.disconnect()
  }, [])

  const first = Math.max(0, Math.floor(scrollTop / ROW_H) - 4)
  const last = Math.floor((scrollTop + height) / ROW_H) + 4

  useEffect(() => {
    for (const p of new Set([Math.floor(first / PAGE), Math.floor(last / PAGE)])) {
      if (pages.has(p) || inflight.current.has(p)) continue
      if (p > 0 && total !== null && p * PAGE >= total) continue
      inflight.current.add(p)
      const g = gen.current
      api
        .npcs({ q, group, issues, offset: p * PAGE, limit: PAGE })
        .then((r) => {
          if (g !== gen.current) return
          onError(null)
          setTotal(r.total)
          setPages((m) => new Map(m).set(p, r.rows))
        })
        .catch((e: unknown) => g === gen.current && onError(errText(e)))
        .finally(() => inflight.current.delete(p))
    }
  }, [first, last, pages, total, q, group, issues, onError])

  const rows: ReactNode[] = []
  if (total !== null)
    for (let pos = first; pos <= Math.min(last, total - 1); pos++) {
      const it = pages.get(Math.floor(pos / PAGE))?.[pos % PAGE]
      rows.push(
        <button
          key={pos}
          {...refOf('npc', it?.id)}
          onClick={() => it && props.onSel(it.id)}
          className={`absolute inset-x-0 flex items-center gap-2.5 border-b border-ink-800 px-2.5 text-left ${
            it && it.id === props.sel ? 'bg-gold-900/60' : 'hover:bg-ink-800'
          }`}
          style={{ top: pos * ROW_H, height: ROW_H }}
        >
          {it ? (
            <>
              <TypeMark group={it.group} />
              <div className="min-w-0 flex-1">
                <div className="truncate text-[13px] text-ink-100">
                  {it.name || <span className="text-ink-500">{tr('без имени')}</span>}
                  {it.title && <span className="ml-1.5 text-[11.5px] text-gold-300/80">{it.title}</span>}
                </div>
                <div className="flex items-center gap-2 font-mono text-[10.5px] text-ink-400">
                  <span>{it.id}</span>
                  {it.level && <span>{trx('ур. {0}', it.level)}</span>}
                  {it.typeName && <span>{it.typeName}</span>}
                  {!it.server && <span className="text-sky-300">{tr('только клиент')}</span>}
                </div>
              </div>
              {it.sev && it.sev !== 'info' && <span className={`size-2 shrink-0 rounded-full ${sevDot[it.sev]}`} title={tr('Проблем: {0}', it.issues)} />}
            </>
          ) : (
            <span className="text-ink-500">…</span>
          )}
        </button>,
      )
    }

  return (
    <>
      <div ref={scroller} onScroll={(e) => setScrollTop(e.currentTarget.scrollTop)} className="relative min-h-0 flex-1 overflow-y-auto">
        {total === null ? (
          <div className="flex items-center justify-center gap-2 p-6 text-xs text-ink-400">
            <Loader2 size={14} className="animate-spin" />{' '}{tr('Сводим NPC сервера и клиента…')}
          </div>
        ) : total === 0 ? (
          <div className="p-6 text-center text-xs text-ink-400">{tr('Ничего не найдено')}</div>
        ) : (
          <div style={{ height: total * ROW_H }} className="relative">
            {rows}
          </div>
        )}
      </div>
      <div className="border-t border-ink-700 px-3 py-1.5 text-[11px] text-ink-400">{total !== null && `${total.toLocaleString(LOCALE)} NPC`}</div>
    </>
  )
}

// ------------------------------------------------------------------ card

function NpcCardView(props: {
  id: number
  token: number
  onOpen: (p: Place) => void
  onOpenTexture: (hit: TexHit) => void
  onOpenDat: (j: DatJump) => void
  onOpenItem: (id: number) => void
  onOpenSkill: (id: number, level?: number) => void
  onOpenHtml: (path: string) => void
  onSel: (id: number) => void
}) {
  const { id, token, onOpen, onOpenDat, onOpenItem, onOpenSkill, onOpenHtml, onSel } = props
  const [card, setCard] = useState<NpcCard | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [editing, setEditing] = useState(false)
  const [sim, setSim] = useState(false)
  const [copying, setCopying] = useState(false)
  const toast = useToast()
  useEffect(() => {
    setEditing(false)
    setSim(false)
    setCopying(false)
  }, [id])

  const load = useCallback(() => {
    setErr(null)
    api
      .npcCard(id)
      .then(setCard)
      .catch((e: unknown) => setErr(errText(e)))
  }, [id])
  useEffect(load, [load, token])
  useTabPlace({ mod: 'npc', id }, card?.id === id ? card.name || `NPC ${id}` : null)

  const [quests, setQuests] = useState<QuestLinks['quests']>([])
  useEffect(() => {
    let alive = true
    api
      .questLinks({ npc: id })
      .then((r) => alive && setQuests(r.quests))
      .catch(() => {})
    return () => {
      alive = false
    }
  }, [id])

  // dialogs of this NPC: html files named <id>.htm / <id>-N.htm
  const [pages, setPages] = useState<string[]>([])
  useEffect(() => {
    let alive = true
    api
      .htmlFiles({ q: String(id), offset: 0, limit: 100 })
      .then((r) => alive && setPages(r.rows.map((x) => x.path).filter((p) => new RegExp(`(^|/)${id}(-[^/]*)?\.html?$`, 'i').test(p))))
      .catch(() => alive && setPages([]))
    return () => {
      alive = false
    }
  }, [id])

  if (err) return <Empty icon={<TriangleAlert size={36} className="text-red-400" />} title={`NPC ${id}`}>{err}</Empty>
  if (!card || card.id !== id) return <Empty icon={<Loader2 size={28} className="animate-spin" />} title={tr('Загрузка…')} />

  const srv = card.srv
  const cli = card.cli
  const drops = card.drops ?? []
  const dropRows = drops.filter((d) => d.kind === 'drop')
  const spoilRows = drops.filter((d) => d.kind === 'spoil')

  return (
    <div className="h-full overflow-y-auto">
      <div className="flex items-start gap-4 border-b border-ink-700 px-5 py-4">
        <TypeMark group={card.group} size={64} />
        <div className="min-w-0 flex-1">
          <div className="text-[18px] font-semibold text-ink-100">
            {card.name || <span className="text-ink-500">{tr('без имени')}</span>}
            {card.title && <span className="ml-2 text-[14px] font-medium text-gold-300">{card.title}</span>}
          </div>
          <div className="mt-1 flex flex-wrap items-center gap-1.5">
            <Badge>id {card.id}</Badge>
            {card.level && <Badge>{trx('ур. {0}', card.level)}</Badge>}
            {card.typeName && <Badge tone="gold">{card.typeName}</Badge>}
            {card.server ? <Badge tone="green">{tr('на сервере')}</Badge> : <Badge tone="red">{tr('нет на сервере')}</Badge>}
            {card.client ? <Badge tone="green">{tr('модель в клиенте')}</Badge> : srv?.fakePlayer ? <Badge tone="blue">{tr('фейк-игрок')}</Badge> : <Badge tone="red">{tr('нет модели')}</Badge>}
            {srv?.displayId != null && <Badge tone="blue">{trx('выглядит как {0}', srv.displayId)}</Badge>}
            {srv?.custom && <Badge tone="blue">custom</Badge>}
            {srv?.ssName && <Badge>{tr('имя с сервера')}</Badge>}
          </div>
          <div className="mt-2 text-[12px] text-ink-400">
            {card.spawnCount > 0 ? (
              <>
                <MapPin size={12} className="mr-1 inline" />{trx('В мире: {0} шт. в {1} точках спауна', card.spawnCount, card.spawnTotal)}
              </>
            ) : card.type === 'RaidBoss' ? (
              tr('В spawns/ не стоит: на старых сборках рейд-боссы берутся из таблицы БД raidboss_spawnlist (раздел «Рейд-боссы»)')
            ) : card.type === 'GrandBoss' ? (
              tr('В spawns/ не стоит: эпик-боссы спаунятся скриптом по таблице БД grandboss_data')
            ) : (
              tr('В spawns/ не стоит — появляется скриптом, квестом, событием или GM-командой')
            )}
          </div>
        </div>
        {card.server && !editing && (
          <div className="flex shrink-0 gap-2">
            <Button onClick={() => setEditing(true)} title={tr('Статы, дроп, скиллы — правка XML сервера')}>
              <Pencil size={13} />{' '}{tr('Изменить')}
            </Button>
            {(card.drops ?? []).length > 0 && (
              <Button onClick={() => setSim((v) => !v)} title={tr('Убить моба 10 000 раз по формуле сервера и посмотреть, что выпало')}>
                <Dices size={13} />{' '}{tr('Симулятор')}
              </Button>
            )}
            <Button onClick={() => setCopying((v) => !v)} title={tr('Новый NPC на основе этого: та же модель, своё имя, копия диалогов и магазинов')}>
              <Copy size={13} />{' '}{tr('Копия')}
            </Button>
            <ApplyLive kind="npc" label={tr('В игре')} title={tr('Перезагрузить NPC в запущенном гейме (как //reload npc)')} />
          </div>
        )}
      </div>
      {copying && !editing && (
        <div className="border-b border-ink-700 px-5 py-4">
          <NpcCopyPanel id={id} name={card.name ?? ''} title={card.title} onOpen={onSel} onClose={() => setCopying(false)} />
        </div>
      )}
      {sim && !editing && (
        <div className="border-b border-ink-700 px-5 py-4">
          <DropSimPanel npcId={id} onOpenItem={onOpenItem} />
        </div>
      )}

      {editing && (
        <NpcEdit
          id={id}
          onCancel={() => setEditing(false)}
          onSaved={(next, hid) => {
            setEditing(false)
            load()
            toast('ok', [tr('NPC {0} сохранён', id), ...next].join(' · '), {
              label: tr('Отменить'),
              run: () =>
                api
                  .undo(hid)
                  .then(() => {
                    toast('info', tr('Отменено, файл восстановлен'))
                    load()
                  })
                  .catch((e: unknown) => toast('err', errText(e))),
            })
          }}
        />
      )}
      {!editing && card.problems.length > 0 && (
        <div className="space-y-1 border-b border-ink-700 px-5 py-3">
          {card.problems.map((p, k) => (
            <div key={k} className="flex items-start gap-2 text-[12.5px]">
              <Badge tone={sevTone[p.sev]}>{p.title}</Badge>
              <span className="text-ink-300">{p.text}</span>
            </div>
          ))}
        </div>
      )}

      <div className={editing ? "hidden" : "grid gap-4 p-5 @5xl:grid-cols-2"}>
        <Section icon={<Server size={14} />} title={tr('Сервер')}>
          {srv ? (
            <>
              <KV k={tr('Имя')} v={srv.name} />
              <KV k={tr('Титул')} v={srv.title} />
              <KV k={tr('Файл')} v={srv.file} mono />
              {srv.overrides && <KV k={tr('Перекрывает')} v={srv.overrides} mono />}
              {srv.info.map(([k, v]) => (
                <KV key={k} k={k} v={v} mono={k.startsWith('ai.')} />
              ))}
              {srv.stats.length > 0 && (
                <div className="mt-3 grid grid-cols-3 gap-1.5">
                  {srv.stats.map(([k, v]) => (
                    <div key={k} className="rounded bg-ink-800 px-2 py-1">
                      <div className="text-[10.5px] text-ink-400">{k}</div>
                      <div className="font-mono text-[12px] text-sky-200">{v}</div>
                    </div>
                  ))}
                </div>
              )}
            </>
          ) : (
            <div className="text-xs text-ink-300">{tr('На сервере этого NPC нет: в игре он не появится.')}</div>
          )}
        </Section>

        <Section icon={<Monitor size={14} />} title={cli && cli.clientId !== card.id ? tr('Клиент · id {0}', cli.clientId) : tr('Клиент')}>
          {cli ? (
            <>
              <KV k={tr('Имя')} v={cli.name} />
              <KV k={tr('Титул')} v={cli.nick} />
              <KV k={tr('Цвет титула')} v={cli.nickColor} mono />
              <KV k={tr('Класс')} v={cli.className} mono />
              <KV k={tr('Меш')} v={cli.mesh} mono />
              {cli.textures && cli.textures.length > 0 && (
                <div className="flex gap-3 py-0.5 text-[12.5px]">
                  <span className="w-28 shrink-0 text-ink-400">{tr('Текстуры')}</span>
                  <span className="min-w-0 font-mono text-[11.5px] break-all text-ink-100">
                    {cli.textures.join(', ')}
                    <span className="mt-0.5 block font-sans text-[11px] text-ink-500">{tr('лежат внутри Animations\\*.ukx вместе с моделью — превью нет')}</span>
                  </span>
                </div>
              )}
              {cli.props && cli.props.length > 0 && (
                <div className="mt-2">
                  <div className="mb-1 text-[11px] text-ink-400">{tr('Значки в окне цели (property_list)')}</div>
                  <div className="flex flex-wrap gap-1">
                    {cli.props.map((s, k) => (
                      <SkillChip key={k} s={s} compact onOpen={onOpenSkill} />
                    ))}
                  </div>
                </div>
              )}
              <div className="flex flex-wrap gap-2 pt-3">
                {cli.nameRow >= 0 && <LinkBtn title={tr('Показать строку этого NPC в npcname-e.dat')} onClick={() => onOpenDat({ file: 'npcname-e.dat', q: `id=${cli.clientId}`, token: Date.now() })}>npcname-e.dat</LinkBtn>}
                {cli.grpRow >= 0 && <LinkBtn title={tr('Показать строку этого NPC в npcgrp.dat')} onClick={() => onOpenDat({ file: 'npcgrp.dat', q: `npc_id=${cli.clientId}`, token: Date.now() })}>npcgrp.dat</LinkBtn>}
              </div>
            </>
          ) : srv?.fakePlayer ? (
            <div className="text-xs text-ink-300">{tr('Фейк-игрок: клиент рисует его моделью персонажа, имя и внешность присылает сервер.')}</div>
          ) : (
            <div className="text-xs text-red-300">{trx('В клиенте нет ни имени, ни модели для id {0}.', srv?.displayId ?? card.id)}</div>
          )}
        </Section>
      </div>

      <div className="space-y-4 px-5 pb-6">
        {!editing && (
          <div className="flex flex-wrap gap-2">
            {card.spawnTotal > 0 && (
              <>
                <LinkBtn onClick={() => onOpen({ mod: 'map', q: String(id) })} title={tr('Показать все места этого NPC на карте мира')}>{tr('на карте')}</LinkBtn>
                <LinkBtn onClick={() => onOpen({ mod: 'spawns', q: String(id) })} title={tr('Сколько их стоит и как быстро возрождаются')}>{tr('спауны')}</LinkBtn>
              </>
            )}
            {card.type === 'RaidBoss' && <LinkBtn onClick={() => onOpen({ mod: 'raid', q: String(id) })} title={tr('Место и время возрождения рейд-босса')}>{tr('рейд-босс')}</LinkBtn>}
            {card.group === 'npc' && (
              <>
                <LinkBtn onClick={() => onOpen({ mod: 'shops', kind: 'buylist', q: `npc:${id}` })} title={tr('Обычные магазины этого NPC')}>{tr('магазины')}</LinkBtn>
                <LinkBtn onClick={() => onOpen({ mod: 'shops', kind: 'multisell', q: `npc:${id}` })} title={tr('Списки обмена этого NPC')}>{tr('обмен')}</LinkBtn>
              </>
            )}
          </div>
        )}
        <QuestChips quests={quests} onOpen={onOpen} />
        {pages.length > 0 && (
          <Section icon={<FileCode2 size={14} />} title={tr('Диалоги · {0}', pages.length)}>
            <div className="flex flex-wrap gap-2">
              {pages.map((p) => (
                <LinkBtn key={p} link={refOf('html', p)} onClick={() => onOpenHtml(p)}>
                  {p}
                </LinkBtn>
              ))}
            </div>
          </Section>
        )}

        {card.skills && card.skills.length > 0 && (
          <Section icon={<Sparkles size={14} />} title={tr('Скиллы · {0}', card.skills.length)}>
            <div className="flex flex-wrap gap-1.5">
              {card.skills.map((s, k) => (
                <SkillChip key={k} s={s} onOpen={onOpenSkill} />
              ))}
            </div>
            {card.skills.some((s) => s.ai) && <div className="mt-2 text-[11px] text-ink-500">{tr('AI — скиллы из параметров скрипта AI (их NPC кастует), не из skillList.')}</div>}
          </Section>
        )}

        {(dropRows.length > 0 || spoilRows.length > 0) && (
          <Section icon={<Gem size={14} />} title={tr('Дроп {0}{1}', dropRows.length, spoilRows.length ? tr(' · спойл {0}', spoilRows.length) : '')}>
            <DropTable rows={dropRows} onOpenItem={onOpenItem} />
            {spoilRows.length > 0 && (
              <>
                <div className="mt-3 mb-1 text-[11px] font-semibold tracking-wider text-ink-400 uppercase">{tr('Спойл')}</div>
                <DropTable rows={spoilRows} onOpenItem={onOpenItem} />
              </>
            )}
            <div className="mt-2 text-[11px] text-ink-500">{tr('Шанс — итоговый: шанс группы × шанс предмета в группе, без рейтов сервера.')}</div>
          </Section>
        )}

        {card.minions && card.minions.length > 0 && (
          <Section icon={<Users size={14} />} title={tr('Свита')}>
            <div className="flex flex-wrap gap-2">
              {card.minions.map((m, k) => (
                <button key={k} {...refOf('npc', m.id)} onClick={() => onOpen({ mod: 'npc', id: m.id })} className="rounded bg-ink-800 px-2.5 py-1 text-[12px] ring-1 ring-ink-600 hover:bg-ink-700">
                  <span className="text-ink-100">{m.name ?? <span className="text-red-300">{tr('нет на сервере')}</span>}</span>
                  <span className="ml-1.5 font-mono text-ink-400">
                    {m.id} × {m.count}
                  </span>
                </button>
              ))}
            </div>
          </Section>
        )}

        {card.spawns.length > 0 && (
          <Section icon={<MapPin size={14} />} title={tr('Спаун · {0}', card.spawnTotal)}>
            <table className="w-full text-[12px]">
              <tbody>
                {card.spawns.map((s, k) => (
                  <tr key={k} className="border-t border-ink-800">
                    <td className="py-1 pr-3 text-ink-100">{s.where || '—'}</td>
                    <td className="py-1 pr-3 whitespace-nowrap text-ink-300">× {s.count}</td>
                    <td className="py-1 pr-3 whitespace-nowrap text-ink-400">{s.respawn && tr('респаун {0}', s.respawn)}</td>
                    <td className="py-1 font-mono text-[11px] text-ink-500">{s.file}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            {card.spawnTotal > card.spawns.length && <div className="mt-1 text-[11px] text-ink-500">{trx('Показаны первые {0}', card.spawns.length)}</div>}
          </Section>
        )}
      </div>
    </div>
  )
}

function SkillChip({ s, compact, onOpen }: { s: NpcSkill; compact?: boolean; onOpen?: (id: number, level: number) => void }) {
  return (
    <span
      {...refOf('skill', s.id, s.level)}
      onClick={onOpen ? () => onOpen(s.id, s.level) : undefined}
      className={`inline-flex items-center gap-1.5 rounded px-1.5 py-0.5 text-[12px] ring-1 ${onOpen ? 'cursor-pointer hover:bg-ink-700' : ''} ${s.server ? 'bg-ink-800 ring-ink-700' : 'bg-red-500/10 ring-red-500/30'}`}
      title={tr('{0} ур. {1}{2}', s.id, s.level, s.server ? '' : tr(' — нет на сервере'))}
    >
      <TexIcon refName={s.icon} size={compact ? 18 : 22} />
      {!compact && <span className="text-ink-100">{s.name ?? <span className="text-ink-500">id {s.id}</span>}</span>}
      <span className="font-mono text-[10.5px] text-ink-400">{compact ? `${s.id}:${s.level}` : tr('ур. {0}', s.level)}</span>
      {s.ai && <span className="text-[10px] font-semibold text-sky-300">AI</span>}
    </span>
  )
}

function DropTable({ rows, onOpenItem }: { rows: NonNullable<NpcCard['drops']>; onOpenItem: (id: number) => void }) {
  let lastGroup = ''
  return (
    <table className="w-full text-[12px]">
      <tbody>
        {rows.map((d, k) => {
          const newGroup = d.group !== lastGroup
          lastGroup = d.group
          return (
            <tr key={k} {...refOf('item', d.itemId)} onClick={() => onOpenItem(d.itemId)} className={`cursor-pointer hover:bg-ink-800 ${newGroup && k > 0 ? 'border-t-2 border-ink-700' : 'border-t border-ink-800'}`} title={tr('Открыть карточку предмета')}>
              <td className="w-8 py-1">
                <TexIcon refName={d.icon} size={22} />
              </td>
              <td className="py-1 pr-3 text-ink-100">
                {d.name ?? <span className="text-red-300">{trx('нет предмета {0}', d.itemId)}</span>}
                {d.add && <span className="ml-1.5 text-gold-300/80">{d.add}</span>}
              </td>
              <td className="py-1 pr-3 whitespace-nowrap text-ink-300">{trx('{0} шт', d.count)}</td>
              <td className="py-1 pr-3 text-right font-mono whitespace-nowrap text-sky-200">{d.chance}</td>
              <td className="py-1 text-right font-mono text-[10.5px] whitespace-nowrap text-ink-500">{newGroup && d.group ? tr('группа {0}', d.group) : ''}</td>
            </tr>
          )
        })}
      </tbody>
    </table>
  )
}
