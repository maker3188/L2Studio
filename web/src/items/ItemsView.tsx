// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { ApplyLive } from '../server/ApplyLive'
import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react'
import { CopyPlus, ExternalLink, Flag, Loader2, PackageSearch, Pencil, Search, Server, TriangleAlert, Monitor } from 'lucide-react'
import { api, ApiError, type ItemBrief, type ItemCard, type ItemSaved, type QuestLinks, type Sev, type TexHit } from '../api'
import { Badge, Button, Empty, Seg, useToast } from '../ui'
import { CreateItemDialog, ItemEditPanel, undoAll } from './ItemEdit'
import { TexIcon } from '../TexIcon'
import type { DatJump } from '../dat/DatView'
import { LOCALE, tr, trx } from '../i18n'
import { useTab, useTabPlace, useReload } from '../nav/nav'
import type { Place } from '../nav/model'
import { refOf } from '../nav/refs'

const ROW_H = 44
const PAGE = 200

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))

export const sevTone: Record<Sev, 'red' | 'gold' | 'blue'> = { error: 'red', warn: 'gold', info: 'blue' }
export const sevDot: Record<Sev, string> = { error: 'bg-red-400', warn: 'bg-amber-400', info: 'bg-sky-400' }

const TYPE_RU: Record<string, string> = { Weapon: tr('Оружие'), Armor: tr('Броня'), EtcItem: tr('Прочее') }

type TypeF = '' | 'Weapon' | 'Armor' | 'EtcItem'
type IssueF = '' | 'any' | 'error'

export function ItemsView(props: {
  jump: Place & { token: number }
  onOpen: (p: Place) => void
  onOpenTexture: (hit: TexHit) => void
  onOpenDat: (j: DatJump) => void
  onOpenNpc: (id: number) => void
  onOpenSkill: (id: number, level?: number) => void
}) {
  const [qText, setQText] = useState('')
  const [q, setQ] = useState('')
  const [type, setType] = useState<TypeF>('')
  const [issues, setIssues] = useState<IssueF>('')
  const [sel, setSel] = useState<number | null>(props.jump.id ?? null)
  const [error, setError] = useState<string | null>(null)
  const [listToken, setListToken] = useState(0)
  const changed = useCallback(() => setListToken((t) => t + 1), [])
  const tab = useTab()
  const pick = (id: number) => tab.leave({ mod: 'items', id }, () => setSel(id))
  useReload(changed)

  useEffect(() => {
    const h = window.setTimeout(() => setQ(qText.trim()), 250)
    return () => window.clearTimeout(h)
  }, [qText])

  useEffect(() => {
    setSel(props.jump.id ?? null)
    if (props.jump.q !== undefined) setQText(props.jump.q)
  }, [props.jump])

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
            <Seg<TypeF>
              value={type}
              onChange={setType}
              options={[
                { value: '', label: tr('Все') },
                { value: 'Weapon', label: tr('Оружие') },
                { value: 'Armor', label: tr('Броня') },
                { value: 'EtcItem', label: tr('Прочее') },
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
          <ItemList q={q} type={type} issues={issues} token={listToken} sel={sel} onSel={pick} onError={setError} />
        )}
      </aside>
      <section className="min-w-0 flex-1">
        {sel === null ? (
          <Empty icon={<PackageSearch size={40} />} title={tr('Предмет = сервер + клиент + иконка')}>
            {tr('Выберите предмет слева. В карточке — серверный XML, название и графика из клиента, иконка, где предмет продаётся и с кого падает, и что между сервером и клиентом не сходится.')}
          </Empty>
        ) : (
          <ItemCardView key={sel} id={sel} token={listToken} onOpenTexture={props.onOpenTexture} onOpenDat={props.onOpenDat} onOpenNpc={props.onOpenNpc} onOpenSkill={props.onOpenSkill} onOpen={props.onOpen} onChanged={changed} onSel={setSel} />
        )}
      </section>
    </div>
  )
}

function ItemList(props: {
  q: string
  type: string
  issues: string
  token: number
  sel: number | null
  onSel: (id: number) => void
  onError: (e: string | null) => void
}) {
  const { q, type, issues, token, onError } = props
  const scroller = useRef<HTMLDivElement>(null)
  const [scrollTop, setScrollTop] = useState(0)
  const [height, setHeight] = useState(600)
  const [total, setTotal] = useState<number | null>(null)
  const [pages, setPages] = useState<Map<number, ItemBrief[]>>(new Map())
  const inflight = useRef(new Set<number>())
  const gen = useRef(0)

  useEffect(() => {
    gen.current++
    inflight.current.clear()
    setPages(new Map())
    setTotal(null)
    if (scroller.current) scroller.current.scrollTop = 0
    setScrollTop(0)
  }, [q, type, issues])

  // after an edit: reload the pages in place, keeping the scroll position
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
        .items({ q, type, issues, offset: p * PAGE, limit: PAGE })
        .then((r) => {
          if (g !== gen.current) return
          onError(null)
          setTotal(r.total)
          setPages((m) => new Map(m).set(p, r.rows))
        })
        .catch((e: unknown) => g === gen.current && onError(errText(e)))
        .finally(() => inflight.current.delete(p))
    }
  }, [first, last, pages, total, q, type, issues, onError])

  const rows: ReactNode[] = []
  if (total !== null)
    for (let pos = first; pos <= Math.min(last, total - 1); pos++) {
      const it = pages.get(Math.floor(pos / PAGE))?.[pos % PAGE]
      rows.push(
        <button
          key={pos}
          {...refOf('item', it?.id)}
          onClick={() => it && props.onSel(it.id)}
          className={`absolute inset-x-0 flex items-center gap-2.5 border-b border-ink-800 px-2.5 text-left ${
            it && it.id === props.sel ? 'bg-gold-900/60' : 'hover:bg-ink-800'
          }`}
          style={{ top: pos * ROW_H, height: ROW_H }}
        >
          {it ? (
            <>
              <TexIcon refName={it.icon} size={32} />
              <div className="min-w-0 flex-1">
                <div className="truncate text-[13px] text-ink-100">
                  {it.name || <span className="text-ink-500">{tr('без названия')}</span>}
                  {it.add && <span className="ml-1.5 text-[11.5px] text-gold-300/80">{it.add}</span>}
                </div>
                <div className="flex items-center gap-2 font-mono text-[10.5px] text-ink-400">
                  <span>{it.id}</span>
                  {it.type && <span>{TYPE_RU[it.type] ?? it.type}</span>}
                  {!it.server && <span className="text-sky-300">{tr('только клиент')}</span>}
                  {!it.client && it.server && <span className="text-red-300">{tr('нет в клиенте')}</span>}
                </div>
              </div>
              {it.sev && it.sev !== 'info' && (
                <span className={`size-2 shrink-0 rounded-full ${sevDot[it.sev]}`} title={tr('Проблем: {0}', it.issues)} />
              )}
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
            <Loader2 size={14} className="animate-spin" />{' '}{tr('Сводим сервер и клиент… (первый раз до ~20 с)')}
          </div>
        ) : total === 0 ? (
          <div className="p-6 text-center text-xs text-ink-400">{tr('Ничего не найдено')}</div>
        ) : (
          <div style={{ height: total * ROW_H }} className="relative">
            {rows}
          </div>
        )}
      </div>
      <div className="border-t border-ink-700 px-3 py-1.5 text-[11px] text-ink-400">{total !== null && tr('{0} предметов', total.toLocaleString(LOCALE))}</div>
    </>
  )
}

// ------------------------------------------------------------------ card

function ItemCardView(props: {
  id: number
  token: number
  onOpenTexture: (hit: TexHit) => void
  onOpenDat: (j: DatJump) => void
  onOpenNpc: (id: number) => void
  onOpenSkill: (id: number, level?: number) => void
  onOpen: (p: Place) => void
  onChanged: () => void
  onSel: (id: number) => void
}) {
  const { id, token, onOpenTexture, onOpenDat, onOpenNpc, onOpenSkill, onOpen, onChanged, onSel } = props
  const toast = useToast()
  const [card, setCard] = useState<ItemCard | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [editing, setEditing] = useState(false)
  const [creating, setCreating] = useState(false)

  const load = useCallback(() => {
    setErr(null)
    api
      .itemCard(id)
      .then(setCard)
      .catch((e: unknown) => setErr(errText(e)))
  }, [id])
  useEffect(load, [load, token])
  useTabPlace({ mod: 'items', id }, card?.id === id ? card.name || tr('Предмет {0}', id) : null)
  const [quests, setQuests] = useState<QuestLinks['quests']>([])
  useEffect(() => {
    let alive = true
    api
      .questLinks({ item: id })
      .then((r) => alive && setQuests(r.quests))
      .catch(() => {})
    return () => {
      alive = false
    }
  }, [id])

  const report = (r: ItemSaved, what: string) => {
    onChanged()
    toast('ok', [what, ...r.next].join(' · '), {
      label: tr('Отменить'),
      run: () =>
        undoAll(r.history)
          .then(() => {
            toast('info', tr('Отменено, файлы восстановлены из резервной копии'))
            onChanged()
          })
          .catch((e: unknown) => toast('err', errText(e))),
    })
  }

  if (err) return <Empty icon={<TriangleAlert size={36} className="text-red-400" />} title={tr('Предмет {0}', id)}>{err}</Empty>
  if (!card || card.id !== id) return <Empty icon={<Loader2 size={28} className="animate-spin" />} title={tr('Загрузка…')} />

  const cli = card.cli
  const srv = card.srv
  const bigIcon = cli?.icons[0] ?? srv?.sets.find(([k]) => k === 'icon')?.[1] ?? null
  const canCreate = !!srv && !!cli && cli.nameRow >= 0 && !!cli.grpFile

  return (
    <div className="h-full overflow-y-auto">
      {/* header */}
      <div className="flex items-start gap-4 border-b border-ink-700 px-5 py-4">
        <TexIcon refName={bigIcon} size={64} onOpen={onOpenTexture} />
        <div className="min-w-0 flex-1">
          <div className="text-[18px] font-semibold text-ink-100">
            {card.name || <span className="text-ink-500">{tr('без названия')}</span>}
            {card.add && <span className="ml-2 text-[14px] font-medium text-gold-300">{card.add}</span>}
          </div>
          <div className="mt-1 flex flex-wrap items-center gap-1.5">
            <Badge>id {card.id}</Badge>
            {card.type && <Badge tone="gold">{TYPE_RU[card.type] ?? card.type}</Badge>}
            {card.server ? <Badge tone="green">{tr('на сервере')}</Badge> : <Badge tone="red">{tr('нет на сервере')}</Badge>}
            {card.client ? <Badge tone="green">{tr('в клиенте')}</Badge> : <Badge tone="red">{tr('нет в клиенте')}</Badge>}
            {srv?.custom && <Badge tone="blue">custom</Badge>}
          </div>
          {cli?.desc && <p className="mt-2 max-w-3xl text-[12.5px] leading-relaxed text-ink-300">{cli.desc}</p>}
        </div>
        {!editing && (
          <div className="flex shrink-0 gap-2">
            <Button onClick={() => setEditing(true)} disabled={!srv && !(cli && cli.nameRow >= 0)} title={tr('Название, описание, set и stats')}>
              <Pencil size={13} />{' '}{tr('Изменить')}
            </Button>
            <ApplyLive kind="item" label={tr('В игре')} title={tr('Перезагрузить предметы в запущенном гейме (как //reload item)')} />
            <Button
              onClick={() => setCreating(true)}
              disabled={!canCreate}
              title={canCreate ? tr('Копия на сервере и в клиенте с новым id') : tr('Образец должен быть и на сервере, и в клиенте')}
            >
              <CopyPlus size={13} />{' '}{tr('Создать на основе…')}
            </Button>
          </div>
        )}
      </div>
      {creating && (
        <CreateItemDialog
          source={card}
          onClose={() => setCreating(false)}
          onCreated={(r) => {
            setCreating(false)
            report(r, tr('Создан предмет {0}', r.id))
            onSel(r.id)
          }}
        />
      )}
      {editing && (
        <ItemEditPanel
          card={card}
          onCancel={() => setEditing(false)}
          onSaved={(r) => {
            setEditing(false)
            report(r, tr('Предмет {0} сохранён', r.id))
          }}
        />
      )}
      {!editing && (
        <>

      {/* problems */}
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

      <div className="grid gap-4 p-5 @5xl:grid-cols-2">
        {/* client */}
        <Section icon={<Monitor size={14} />} title={tr('Клиент')}>
          {cli ? (
            <>
              <KV k={tr('Название')} v={cli.name} />
              <KV k={tr('Доп. название')} v={cli.add} />
              <KV k={tr('Вес (клиент)')} v={cli.weight} />
              <KV k={tr('Графика')} v={cli.grpFile ? tr('{0}, строка {1}', cli.grpFile, cli.grpRow + 1) : null} />
              {cli.icons.length > 0 && (
                <div className="flex flex-wrap gap-2 pt-1">
                  {cli.icons.map((r, k) => (
                    <TexIcon key={`${r}-${k}`} refName={r} size={32} onOpen={onOpenTexture} />
                  ))}
                </div>
              )}
              <div className="flex flex-wrap gap-2 pt-2">
                {cli.nameFile && (
                  <LinkBtn title={tr('Показать строку этого предмета в itemname-e.dat')} onClick={() => onOpenDat({ file: cli.nameFile ?? 'itemname-e.dat', q: `id=${card.id}`, token: Date.now() })}>itemname-e.dat</LinkBtn>
                )}
                {cli.grpFile && <LinkBtn title={tr('Показать строку этого предмета в файле клиента')} onClick={() => onOpenDat({ file: cli.grpFile ?? '', q: `object_id=${card.id}`, token: Date.now() })}>{cli.grpFile}</LinkBtn>}
              </div>
            </>
          ) : (
            <div className="text-xs text-red-300">{tr('В клиенте этого предмета нет: в игре он будет без названия и иконки.')}</div>
          )}
        </Section>

        {/* server */}
        <Section icon={<Server size={14} />} title={tr('Сервер')}>
          {srv ? (
            <>
              <KV k={tr('Название')} v={srv.name} />
              <KV k={tr('Файл')} v={srv.file} mono />
              {srv.overrides && <KV k={tr('Перекрывает')} v={srv.overrides} mono />}
              <table className="mt-2 w-full text-[12px]">
                <tbody>
                  {srv.sets.map(([k, v]) => (
                    <tr key={k} className="border-t border-ink-800">
                      <td className="py-1 pr-3 font-mono text-ink-400">{k}</td>
                      <td className="py-1 break-all text-ink-100">{v}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              {srv.stats.length > 0 && (
                <>
                  <div className="mt-3 mb-1 text-[11px] font-semibold tracking-wider text-ink-400 uppercase">{tr('Статы')}</div>
                  <div className="flex flex-wrap gap-1.5">
                    {srv.stats.map(([k, v], i) => (
                      <span key={i} className="rounded bg-ink-800 px-2 py-0.5 text-[12px]">
                        <span className="text-ink-400">{k}</span> <span className="font-mono text-sky-200">{v}</span>
                      </span>
                    ))}
                  </div>
                </>
              )}
              {srv.skills.length > 0 && (
                <>
                  <div className="mt-3 mb-1 text-[11px] font-semibold tracking-wider text-ink-400 uppercase">{tr('Скиллы предмета')}</div>
                  <div className="flex flex-wrap gap-1.5">
                    {srv.skills.map(([sid, lv], i) => (
                      <button key={i} onClick={() => onOpenSkill(sid, lv)} className="rounded bg-ink-800 px-2 py-0.5 font-mono text-[12px] text-gold-300 ring-1 ring-ink-600 hover:bg-ink-700">
                        {trx('скилл {0} · ур. {1}', sid, lv)}
                      </button>
                    ))}
                  </div>
                </>
              )}
              {srv.extra.filter((x) => x !== 'skills').length > 0 && (
                <div className="mt-2 text-[11.5px] text-ink-400">{trx('Ещё в XML: {0}', [...new Set(srv.extra.filter((x) => x !== 'skills'))].join(', '))}</div>
              )}
            </>
          ) : (
            <div className="text-xs text-ink-300">{tr('На сервере этого предмета нет: в игре он не появится.')}</div>
          )}
        </Section>
      </div>

      {/* usage */}
      <div className="space-y-4 px-5 pb-6">
        <div className="flex flex-wrap gap-2">
          <LinkBtn onClick={() => onOpen({ mod: 'shops', kind: 'multisell', q: `item:${id}` })} title={tr('Все списки обмена, где есть этот предмет')}>{tr('в обмене')}</LinkBtn>
          <LinkBtn onClick={() => onOpen({ mod: 'shops', kind: 'buylist', q: `item:${id}` })} title={tr('Все обычные магазины с этим предметом')}>{tr('в магазинах')}</LinkBtn>
          <LinkBtn onClick={() => onOpen({ mod: 'recipes', q: String(id) })} title={tr('Рецепты, где предмет — результат, свиток или материал')}>{tr('в рецептах')}</LinkBtn>
          <LinkBtn onClick={() => onOpen({ mod: 'sets', q: String(id) })} title={tr('Сеты брони с этим предметом')}>{tr('в сетах')}</LinkBtn>
        </div>
        <QuestChips quests={quests} onOpen={onOpen} />
        <Section icon={<ExternalLink size={14} />} title={tr('Где встречается{0}', card.usedTotal ? ` · ${card.usedTotal}` : '')}>
          {card.used.length === 0 ? (
            <div className="text-xs text-ink-400">{tr('Не продаётся в магазинах и мультиселлах, не падает с мобов.')}</div>
          ) : (
            <table className="w-full text-[12px]">
              <tbody>
                {card.used.map((u, k) => {
                  const npc = u.kind === 'drop' || u.kind === 'spoil' ? parseInt(u.owner, 10) : NaN
                  const shop: Place | null = u.kind.startsWith('multisell') ? { mod: 'shops', kind: 'multisell', path: u.file.replace(/^multisell\//, '') } : u.kind === 'buylist' ? { mod: 'shops', kind: 'buylist', path: u.file.replace(/^buylists\//, '') } : null
                  const link = !Number.isNaN(npc) || shop !== null
                  return (
                  <tr
                    key={k}
                    {...refOf('npc', npc)}
                    onClick={shop ? () => onOpen(shop) : Number.isNaN(npc) ? undefined : () => onOpenNpc(npc)}
                    title={shop ? tr('Открыть этот магазин') : undefined}
                    className={`border-t border-ink-800 ${link ? 'cursor-pointer hover:bg-ink-800' : ''}`}
                  >
                    <td className="py-1 pr-3 whitespace-nowrap text-ink-400">{u.kindName}</td>
                    <td className="py-1 pr-3 text-ink-100">{u.owner}</td>
                    <td className="py-1 pr-3 text-ink-300">{u.detail}</td>
                    <td className="py-1 font-mono text-[11px] text-ink-500">{u.file}</td>
                  </tr>
                  )
                })}
              </tbody>
            </table>
          )}
          {card.usedTotal > card.used.length && <div className="mt-1 text-[11px] text-ink-500">{trx('Показаны первые {0}', card.used.length)}</div>}
        </Section>
      </div>
        </>
      )}
    </div>
  )
}

export function Section({ icon, title, children }: { icon: ReactNode; title: string; children: ReactNode }) {
  return (
    <div className="rounded-lg bg-ink-900/60 p-4 ring-1 ring-ink-700">
      <div className="mb-2 flex items-center gap-1.5 text-[12px] font-semibold tracking-wider text-ink-300 uppercase">
        {icon} {title}
      </div>
      {children}
    </div>
  )
}

export function KV({ k, v, mono }: { k: string; v: string | null | undefined; mono?: boolean }) {
  if (v === null || v === undefined || v === '') return null
  return (
    <div className="flex gap-3 py-0.5 text-[12.5px]">
      <span className="w-28 shrink-0 text-ink-400">{k}</span>
      <span className={`min-w-0 break-all text-ink-100 ${mono ? 'font-mono text-[11.5px]' : ''}`}>{v}</span>
    </div>
  )
}

const QUEST_ROLE: Record<string, string> = { start: tr('начало'), talk: tr('диалог'), kill: tr('моб'), spawn: tr('появляется'), item: '' }

/** Quests that mention this NPC or item. */
export function QuestChips({ quests, onOpen }: { quests: QuestLinks['quests']; onOpen: (p: Place) => void }) {
  if (quests.length === 0) return null
  return (
    <Section icon={<Flag size={14} />} title={tr('Квесты · {0}', quests.length)}>
      <div className="flex flex-wrap gap-2">
        {quests.map((x) => (
          <button key={x.file} {...refOf('quest', x.file)} onClick={() => onOpen({ mod: 'quests', path: x.file })} className="rounded bg-ink-800 px-2.5 py-1 text-[12px] text-ink-100 ring-1 ring-ink-600 hover:bg-ink-700">
            {x.name}
            {x.roles.map((r) => QUEST_ROLE[r]).filter(Boolean).length > 0 && <span className="ml-1.5 text-ink-300">{x.roles.map((r) => QUEST_ROLE[r]).join(', ')}</span>}
          </button>
        ))}
      </div>
    </Section>
  )
}

export function LinkBtn({ children, onClick, title, link }: { children: ReactNode; onClick: () => void; title?: string; link?: { 'data-ref'?: string } }) {
  return (
    <button onClick={onClick} title={title} {...link} className="inline-flex items-center gap-1 rounded bg-ink-800 px-2 py-1 font-mono text-[11.5px] text-gold-300 ring-1 ring-ink-600 hover:bg-ink-700">
      <ExternalLink size={11} /> {children}
    </button>
  )
}
