// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useState, type ReactNode } from 'react'
import { BookOpen, Loader2, Monitor, Search, Server, Sparkles, TriangleAlert } from 'lucide-react'
import { api, ApiError, type SkillBrief, type SkillCard, type TexHit } from '../api'
import { Badge, Empty, Seg } from '../ui'
import { TexIcon } from '../TexIcon'
import { VList } from '../VList'
import type { DatJump } from '../dat/DatView'
import { KV, LinkBtn, Section, sevDot, sevTone } from '../items/ItemsView'
import { SkillEditPanel } from './SkillEditPanel'
import { tr, trx } from '../i18n'
import { useTab, useTabPlace, useReload } from '../nav/nav'
import type { Place } from '../nav/model'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))

type KindF = '' | 'active' | 'passive' | 'toggle'
type IssueF = '' | 'any' | 'error'

const KIND_RU: Record<string, string> = { active: tr('Активный'), passive: tr('Пассивный'), toggle: tr('Переключаемый') }

/** Russian labels for the most common server skill properties; others are shown as is. */
const PROP_RU: Record<string, string> = {
  operateType: tr('Тип'),
  targetType: tr('Цель'),
  castRange: tr('Дальность'),
  effectRange: tr('Дальность эффекта'),
  hitTime: tr('Каст, мс'),
  coolTime: tr('Откат анимации, мс'),
  reuseDelay: tr('Перезарядка, мс'),
  mpConsume: 'MP',
  mpInitialConsume: tr('MP при начале каста'),
  hpConsume: 'HP',
  power: tr('Сила'),
  magicLevel: tr('Маг. уровень'),
  abnormalTime: tr('Длительность, с'),
  abnormalType: tr('Тип эффекта'),
  abnormalLevel: tr('Уровень эффекта'),
  isMagic: tr('Магия'),
  isDebuff: tr('Дебафф'),
  effectPoint: tr('Агрессия'),
  itemConsumeId: tr('Расходует предмет'),
  itemConsumeCount: tr('Сколько предметов'),
}

const at = (j: Place) => (j.id ? { id: j.id, level: j.level ?? 1 } : null)

export function SkillsView(props: {
  jump: Place & { token: number }
  onOpen: (p: Place) => void
  onOpenTexture: (hit: TexHit) => void
  onOpenDat: (j: DatJump) => void
  onOpenItem: (id: number) => void
  onOpenNpc: (id: number) => void
}) {
  const [qText, setQText] = useState('')
  const [q, setQ] = useState('')
  const [kind, setKind] = useState<KindF>('')
  const [issues, setIssues] = useState<IssueF>('')
  const [sel, setSel] = useState<{ id: number; level: number } | null>(at(props.jump))
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    const h = window.setTimeout(() => setQ(qText.trim()), 250)
    return () => window.clearTimeout(h)
  }, [qText])

  useEffect(() => {
    setSel(at(props.jump))
    if (props.jump.q !== undefined) setQText(props.jump.q)
  }, [props.jump])
  const tab = useTab()
  const [token, setToken] = useState(0)
  useReload(() => setToken((t) => t + 1))

  const fetch = useCallback((offset: number, limit: number) => api.skills({ q, kind, issues, offset, limit }), [q, kind, issues])

  return (
    <div className="flex h-full min-h-0">
      <aside className="side-list flex w-[380px] shrink-0 flex-col border-r border-ink-700 bg-ink-900/60">
        <div className="space-y-2 border-b border-ink-700 p-2">
          <div className="relative">
            <Search size={14} className="pointer-events-none absolute top-2 left-2.5 text-ink-400" />
            <input
              value={qText}
              onChange={(e) => setQText(e.target.value)}
              placeholder={tr('id или название…')}
              className="h-8 w-full rounded-md bg-ink-800 pr-2 pl-8 text-[13px] ring-1 ring-ink-600 outline-none placeholder:text-ink-500 focus:ring-gold-600"
            />
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <Seg<KindF>
              value={kind}
              onChange={setKind}
              options={[
                { value: '', label: tr('Все') },
                { value: 'active', label: tr('Активные') },
                { value: 'passive', label: tr('Пассивные') },
                { value: 'toggle', label: tr('Тогглы') },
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
          <VList<SkillBrief>
            query={`${q}|${kind}|${issues}`}
            fetch={fetch}
            sel={sel?.id ?? null}
            onSel={(id) => tab.leave({ mod: 'skills', id }, () => setSel({ id, level: 1 }))}
            link={(it) => refOf('skill', it.id)}
            token={token}
            onError={setError}
            loading={tr('Сводим скиллы сервера и клиента…')}
            unit={tr('скиллов')}
            render={(it) => (
              <>
                <TexIcon refName={it.icon} size={32} />
                <div className="min-w-0 flex-1">
                  <div className="truncate text-[13px] text-ink-100">{it.name || <span className="text-ink-500">{tr('без названия')}</span>}</div>
                  <div className="flex items-center gap-2 font-mono text-[10.5px] text-ink-400">
                    <span>{it.id}</span>
                    <span>{trx('ур. {0}', it.levels)}</span>
                    {it.routes > 0 && <span className="text-gold-300/80">{trx('заточка ×{0}', it.routes)}</span>}
                    {it.kind && <span>{KIND_RU[it.kind]}</span>}
                    {!it.server && <span className="text-sky-300">{tr('только клиент')}</span>}
                  </div>
                </div>
                {it.sev && it.sev !== 'info' && <span className={`size-2 shrink-0 rounded-full ${sevDot[it.sev]}`} title={tr('Проблем: {0}', it.issues)} />}
              </>
            )}
          />
        )}
      </aside>
      <section className="min-w-0 flex-1">
        {sel === null ? (
          <Empty icon={<Sparkles size={40} />} title={tr('Скилл = сервер + клиент, по уровням')}>
            {tr('Выберите скилл слева. В карточке — значения сервера и описание клиента на любом уровне и уровне заточки, кто изучает скилл (классы, уровни), какие предметы и NPC его используют, и что не сходится.')}
          </Empty>
        ) : (
          <SkillCardView
            key={sel.id}
            token={token}
            onOpen={props.onOpen}
            id={sel.id}
            level={sel.level}
            onLevel={(level) => setSel({ id: sel.id, level })}
            onOpenTexture={props.onOpenTexture}
            onOpenDat={props.onOpenDat}
            onOpenItem={props.onOpenItem}
            onOpenNpc={props.onOpenNpc}
          />
        )}
      </section>
    </div>
  )
}

/** [1,2,3,5] -> "1–3, 5" */
function ranges(v: number[]): string {
  const s = [...v].sort((a, b) => a - b)
  const out: string[] = []
  for (let i = 0; i < s.length; ) {
    let j = i
    while (j + 1 < s.length && s[j + 1] === (s[j] ?? 0) + 1) j++
    out.push(j > i ? `${s[i]}–${s[j]}` : String(s[i]))
    i = j + 1
  }
  return out.join(', ')
}

function SkillCardView(props: {
  id: number
  token: number
  onOpen: (p: Place) => void
  level: number
  onLevel: (lv: number) => void
  onOpenTexture: (hit: TexHit) => void
  onOpenDat: (j: DatJump) => void
  onOpenItem: (id: number) => void
  onOpenNpc: (id: number) => void
}) {
  const { id, token, onOpen, level, onLevel, onOpenTexture, onOpenDat, onOpenItem, onOpenNpc } = props
  const [card, setCard] = useState<SkillCard | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [rev, setRev] = useState(0)

  useEffect(() => {
    setErr(null)
    setBusy(true)
    api
      .skillCard(id, level)
      .then(setCard)
      .catch((e: unknown) => setErr(errText(e)))
      .finally(() => setBusy(false))
  }, [id, level, rev, token])
  useTabPlace({ mod: 'skills', id, level: level > 1 ? level : undefined }, card?.id === id ? (card.cli?.name ?? card.name) || tr('Скилл {0}', id) : null)

  if (err) return <Empty icon={<TriangleAlert size={36} className="text-red-400" />} title={tr('Скилл {0}', id)}>{err}</Empty>
  if (!card || card.id !== id) return <Empty icon={<Loader2 size={28} className="animate-spin" />} title={tr('Загрузка…')} />

  const srv = card.srv
  const cli = card.cli
  const normal = card.levelList.filter((l) => l.route === 0)
  const routes = [...new Set(card.levelList.filter((l) => l.route > 0).map((l) => l.route))]

  // users, grouped: skill trees by class, then items, NPCs, pets
  const trees = new Map<string, { levels: number[]; charLv: number[]; rest: Set<string>; file?: string; id: number }>()
  for (const u of card.used.filter((x) => x.kind === 'tree')) {
    const g = trees.get(u.owner) ?? { levels: [], charLv: [], rest: new Set<string>(), file: u.file, id: u.linkId }
    g.levels.push(u.level)
    for (const part of u.detail.split(', ').filter(Boolean)) {
      const m = /^(?:с ур\.|from lv\.|a partir do nv\.) (\d+)$/.exec(part)
      if (m) g.charLv.push(Number(m[1]))
      else if (!/^(книга|book|livro) /.test(part)) g.rest.add(part)
    }
    trees.set(u.owner, g)
  }
  const treeDetail = (g: { charLv: number[]; rest: Set<string> }) =>
    [g.charLv.length ? tr('перс. ур. {0}{1}', Math.min(...g.charLv), Math.max(...g.charLv) !== Math.min(...g.charLv) ? `–${Math.max(...g.charLv)}` : '') : '', ...g.rest]
      .filter(Boolean)
      .join(', ')
  const others = card.used.filter((x) => x.kind !== 'tree')

  return (
    <div className="h-full overflow-y-auto">
      <div className="flex items-start gap-4 border-b border-ink-700 px-5 py-4">
        <TexIcon refName={cli?.icon ?? card.icon} size={64} onOpen={onOpenTexture} />
        <div className="min-w-0 flex-1">
          <div className="text-[18px] font-semibold text-ink-100">
            {cli?.name ?? card.name}
            {card.at >= 100 && cli?.enchName && <span className="ml-2 text-[14px] font-medium text-gold-300">{cli.enchName}</span>}
          </div>
          <div className="mt-1 flex flex-wrap items-center gap-1.5">
            <Badge>id {card.id}</Badge>
            <Badge>{trx('уровней {0}', card.levels)}</Badge>
            {card.kind && (
              <Badge tone="gold">
                {KIND_RU[card.kind]} · {card.operate}
              </Badge>
            )}
            {card.routes > 0 && <Badge tone="gold">{trx('заточка: {0} маршр.', card.routes)}</Badge>}
            {card.server ? <Badge tone="green">{tr('на сервере')}</Badge> : <Badge tone="red">{tr('нет на сервере')}</Badge>}
            {card.client ? <Badge tone="green">{tr('в клиенте')}</Badge> : <Badge tone="red">{tr('нет в клиенте')}</Badge>}
            {srv?.custom && <Badge tone="blue">custom</Badge>}
          </div>
          {cli?.desc && <p className="mt-2 max-w-3xl text-[12.5px] leading-relaxed text-ink-300">{cli.desc}</p>}
          {card.at >= 100 && cli?.enchDesc && <p className="mt-1 max-w-3xl text-[12.5px] leading-relaxed text-gold-200/80">{cli.enchDesc}</p>}
        </div>
      </div>

      {card.problems.length > 0 && (
        <div className="space-y-1 border-b border-ink-700 px-5 py-3">
          {card.problems.map((p, k) => (
            <div key={k} className="flex items-start gap-2 text-[12.5px]">
              <Badge tone={sevTone[p.sev]}>{p.title}</Badge>
              <span className="text-ink-300">{p.text}</span>
            </div>
          ))}
        </div>
      )}

      {/* level picker */}
      <div className="space-y-2 border-b border-ink-700 px-5 py-3">
        <div className="flex items-center gap-2 text-[11px] font-semibold tracking-wider text-ink-400 uppercase">
          {tr('Уровень')}{' '}{busy && <Loader2 size={11} className="animate-spin" />}
        </div>
        <LevelRow levels={normal} at={card.at} onLevel={onLevel} />
        {routes.map((r) => {
          const info = srv?.routes.find((x) => x.route === r)
          return (
            <div key={r} className="flex items-start gap-2">
              <span className="w-40 shrink-0 pt-1 text-[11.5px] text-gold-300/90" title={info ? tr('группа заточки {0}', info.group) : undefined}>
                {trx('Маршрут {0}{1}', r, info?.name && info.name !== 'none' ? `: ${info.name.replace(/^\+\d+\s*/, '')}` : '')}
              </span>
              <LevelRow levels={card.levelList.filter((l) => l.route === r)} at={card.at} onLevel={onLevel} enchant />
            </div>
          )
        })}
        <div className="text-[11px] text-ink-500">{tr('Красная рамка — уровня нет на сервере или в клиенте.')}</div>
      </div>

      <div className="grid gap-4 p-5 @5xl:grid-cols-2">
        <Section icon={<Server size={14} />} title={tr('Сервер · ур. {0}', card.at < 100 ? card.at : `${Math.floor(card.at / 100)}-${card.at % 100}`)}>
          {srv ? (
            <>
              <KV k={tr('Название')} v={srv.name} />
              <KV k={tr('Файл')} v={srv.file} mono />
              {srv.overrides && <KV k={tr('Перекрывает')} v={srv.overrides} mono />}
              {srv.props.length > 0 ? (
                <table className="mt-2 w-full text-[12px]">
                  <tbody>
                    {srv.props.map(([k, v, table, ench]) => (
                      <tr key={k} className="border-t border-ink-800">
                        <td className="py-1 pr-3 whitespace-nowrap text-ink-400" title={k}>
                          {PROP_RU[k] ?? <span className="font-mono">{k}</span>}
                        </td>
                        <td className={`py-1 font-mono break-all ${ench ? 'text-gold-300' : 'text-ink-100'}`}>{v}</td>
                        <td className="py-1 pl-2 text-right font-mono text-[10.5px] text-ink-500">{table}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              ) : (
                <div className="mt-2 text-xs text-red-300">{tr('Этого уровня на сервере нет.')}</div>
              )}
              {srv.effects.length > 0 && (
                <div className="mt-3">
                  <div className="mb-1 text-[11px] font-semibold tracking-wider text-ink-400 uppercase">
                    {trx('Эффекты{0}', srv.effectsEnchanted ? tr(' (заточка)') : '')}
                  </div>
                  <div className="flex flex-wrap gap-1">
                    {srv.effects.map((e, k) => (
                      <span key={k} className="rounded bg-ink-800 px-2 py-0.5 font-mono text-[11.5px] text-sky-200">
                        {e}
                      </span>
                    ))}
                  </div>
                </div>
              )}
              {srv.extra.length > 0 && <div className="mt-2 text-[11.5px] text-ink-400">{trx('Ещё в XML: {0}', srv.extra.join(', '))}</div>}
              <div className="mt-2 text-[11px] text-ink-500">{tr('Золотым — значения из enchantN. Справа — таблица (#…), из которой взято значение уровня.')}</div>
            </>
          ) : (
            <div className="text-xs text-ink-300">{tr('На сервере этого скилла нет.')}</div>
          )}
        </Section>

        <Section icon={<Monitor size={14} />} title={tr('Клиент')}>
          {cli ? (
            <>
              <KV k={tr('Название')} v={cli.name} />
              {card.at >= 100 && <KV k={tr('Заточка')} v={cli.enchName} />}
              <KV k="MP" v={cli.mp} />
              <KV k={tr('Дальность')} v={cli.range} />
              <KV k={tr('Каст, с')} v={cli.hitTime} />
              <KV k={tr('Магия')} v={cli.magic === '1' ? tr('да') : cli.magic === '0' ? tr('нет') : cli.magic} />
              <KV k={tr('Дебафф')} v={cli.debuff === '1' ? tr('да') : cli.debuff === '0' ? tr('нет') : cli.debuff} />
              <KV k={tr('Иконка')} v={cli.icon} mono />
              {cli.nameRow < 0 && <div className="text-xs text-amber-300">{tr('Нет строки в skillname-e.dat для этого уровня.')}</div>}
              {cli.grpRow < 0 && <div className="text-xs text-amber-300">{tr('Нет строки в skillgrp.dat для этого уровня.')}</div>}
              <div className="flex flex-wrap gap-2 pt-3">
                <LinkBtn title={tr('Показать строку этого скилла в skillname-e.dat')} onClick={() => onOpenDat({ file: 'skillname-e.dat', q: `skill_id=${card.id}`, token: Date.now() })}>skillname-e.dat</LinkBtn>
                <LinkBtn title={tr('Показать строку этого скилла в skillgrp.dat')} onClick={() => onOpenDat({ file: 'skillgrp.dat', q: `skill_id=${card.id}`, token: Date.now() })}>skillgrp.dat</LinkBtn>
              </div>
              <div className="mt-2 text-[11px] text-ink-500">{tr('Клиент только показывает эти числа — реальные MP, дальность и каст берутся с сервера.')}</div>
            </>
          ) : (
            <div className="text-xs text-red-300">{trx('В клиенте нет строк для уровня {0}: в игре пустое название и значок.', card.at)}</div>
          )}
        </Section>
      </div>

      {card.server && <SkillEditPanel id={card.id} onSaved={() => setRev((r) => r + 1)} />}

      <div className="px-5 pb-6">
        <Section icon={<BookOpen size={14} />} title={tr('Кто изучает и использует · {0}{1}', card.used.length, card.npcTotal > 300 ? '+' : '')}>
          {card.used.length === 0 ? (
            <div className="text-xs text-ink-400">{tr('Не изучается классами и не используется предметами, NPC или питомцами (может вызываться скриптами).')}</div>
          ) : (
            <table className="w-full text-[12px]">
              <tbody>
                {[...trees.entries()].map(([owner, g]) => (
                  <Row key={`t-${owner}`} kind={tr('класс')} owner={owner} level={tr('ур. скилла {0}', ranges(g.levels.filter((x) => x > 0)))} detail={treeDetail(g)} file={g.file} title={tr('Открыть класс')} onClick={() => onOpen({ mod: 'classes', id: g.id })} />
                ))}
                {others.map((u, k) => (
                  <Row
                    key={k}
                    kind={u.kind === 'item' ? tr('предмет') : u.kind === 'npc' ? 'NPC' : tr('питомец')}
                    icon={u.icon}
                    owner={u.owner}
                    level={u.level > 0 ? tr('ур. {0}', u.level) : ''}
                    detail={u.detail}
                    link={u.kind === 'item' ? refOf('item', u.linkId) : refOf('npc', u.linkId)}
                    onClick={u.kind === 'item' ? () => onOpenItem(u.linkId) : () => onOpenNpc(u.linkId)}
                  />
                ))}
              </tbody>
            </table>
          )}
        </Section>
      </div>
    </div>
  )
}

function LevelRow({ levels, at, onLevel, enchant }: { levels: SkillCard['levelList']; at: number; onLevel: (lv: number) => void; enchant?: boolean }) {
  return (
    <div className="flex flex-wrap gap-1">
      {levels.map((l) => {
        const ok = l.server && l.client
        return (
          <button
            key={l.level}
            onClick={() => onLevel(l.level)}
            title={`${l.label}${l.server ? '' : tr(' — нет на сервере')}${l.client ? '' : tr(' — нет в клиенте')}`}
            className={`h-6 min-w-7 rounded px-1.5 font-mono text-[11px] ring-1 transition-colors ${
              l.level === at ? 'bg-gold-500 text-ink-950 ring-gold-400' : ok ? 'bg-ink-800 text-ink-200 ring-ink-700 hover:bg-ink-700' : 'bg-red-500/10 text-red-300 ring-red-500/50 hover:bg-red-500/20'
            }`}
          >
            {enchant ? `+${l.level % 100}` : l.level}
          </button>
        )
      })}
    </div>
  )
}

function Row(props: { kind: string; owner: string; level: string; detail: string; file?: string; icon?: string | null; title?: string; link?: { 'data-ref'?: string }; onClick?: () => void }): ReactNode {
  return (
    <tr {...props.link} title={props.title} onClick={props.onClick} className={`border-t border-ink-800 ${props.onClick ? 'cursor-pointer hover:bg-ink-800' : ''}`}>
      <td className="py-1 pr-3 whitespace-nowrap text-ink-400">{props.kind}</td>
      <td className="py-1 pr-3 text-ink-100">
        <span className="inline-flex items-center gap-1.5">
          {props.icon !== undefined && <TexIcon refName={props.icon} size={20} />}
          {props.owner}
        </span>
      </td>
      <td className="py-1 pr-3 whitespace-nowrap text-ink-300">{props.level}</td>
      <td className="py-1 pr-3 text-ink-300">{props.detail}</td>
      <td className="py-1 font-mono text-[11px] text-ink-500">{props.file ?? ''}</td>
    </tr>
  )
}
