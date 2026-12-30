// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useRef, useState } from 'react'
import { Loader2, Search } from 'lucide-react'
import { api, ApiError, type QuestCall, type QuestCard, type QuestChange, type QuestLinks, type QuestListRow } from './api'
import { TexIcon } from './TexIcon'
import { Badge, Button, useToast } from './ui'
import { tr, trx } from './i18n'
import { useTab, useTabPlace, useReload } from './nav/nav'
import type { Place } from './nav/model'
import { refOf } from './nav/refs'

const PAGE = 100

const CALL_HINT: Record<string, string> = {
  giveAdena: tr('адена'),
  addExpAndSp: tr('опыт / SP'),
  rewardItems: tr('награда предметом'),
  giveItems: tr('выдаёт предмет'),
}
const ARG_HINT: Record<string, string[]> = {
  giveAdena: [tr('количество')],
  addExpAndSp: [tr('опыт'), 'SP'],
  rewardItems: [tr('количество')],
  giveItems: [tr('количество')],
}

function Cell({ value, onCommit, w = 'w-24' }: { value: string; onCommit: (v: string) => Promise<void>; w?: string }) {
  const [v, setV] = useState(value)
  useEffect(() => setV(value), [value])
  return (
    <input title={tr('Enter или щелчок мимо поля — записать в скрипт квеста, Esc — вернуть как было')}
      value={v}
      onChange={(e) => setV(e.target.value)}
      onBlur={() => v.trim() !== value && void onCommit(v.trim()).catch(() => setV(value))}
      onKeyDown={(e) => {
        if (e.key === 'Enter') (e.target as HTMLInputElement).blur()
        if (e.key === 'Escape') {
          setV(value)
          ;(e.target as HTMLInputElement).blur()
        }
      }}
      className={`h-7 ${w} rounded bg-ink-800 px-1.5 text-right text-[13px] tabular-nums text-ink-100 ring-1 ring-ink-700 focus:ring-gold-500/60 focus:outline-none`}
    />
  )
}

const ROLE: Record<string, string> = { start: tr('начало'), talk: tr('диалог'), kill: tr('моб'), spawn: tr('появляется') }

export function QuestsView({ jump, onOpenNpc, onOpenItem, onChanged }: { jump: Place & { token: number }; onOpenNpc: (id: number) => void; onOpenItem: (id: number) => void; onChanged: () => void }) {
  const toast = useToast()
  const [qDraft, setQDraft] = useState('')
  const [qq, setQq] = useState('')
  const [page, setPage] = useState(0)
  const [data, setData] = useState<{ total: number; all: number; rows: QuestListRow[] } | null>(null)
  const [file, setFile] = useState<string | null>(jump.path ?? null)
  const [cur, setCur] = useState<QuestListRow | null>(null)
  const [links, setLinks] = useState<QuestLinks | null>(null)
  const tab = useTab()
  const [card, setCard] = useState<QuestCard | null>(null)
  const [showIds, setShowIds] = useState(false)
  const [showHand, setShowHand] = useState(false)
  const seq = useRef(0)

  const err = useCallback((e: unknown) => toast('err', e instanceof ApiError ? e.message : String(e)), [toast])
  const load = useCallback(() => {
    const my = ++seq.current
    api
      .questList(qq, page * PAGE, PAGE)
      .then((d) => my === seq.current && setData(d))
      .catch(err)
  }, [qq, page, err])
  useEffect(load, [load])
  useEffect(() => {
    setFile(jump.path ?? null)
    if (jump.q !== undefined) setQDraft(jump.q)
  }, [jump])
  useEffect(() => {
    const t = setTimeout(() => {
      setPage(0)
      setQq(qDraft)
    }, 300)
    return () => clearTimeout(t)
  }, [qDraft])
  const loadCard = useCallback(
    (f: string) => {
      api
        .questCard(f)
        .then(setCard)
        .catch((e: unknown) => {
          err(e)
          if (e instanceof ApiError && e.status >= 400) setFile(null) // no such script any more
        })
    },
    [err],
  )
  useEffect(() => {
    setCard(null)
    setLinks(null)
    setCur(null)
    if (!file) return
    let alive = true
    loadCard(file)
    api
      .questList(file, 0, 5)
      .then((d) => alive && setCur(d.rows.find((r) => r.file === file) ?? null))
      .catch(err)
    api
      .questLinks({ file })
      .then((l) => alive && setLinks(l))
      .catch(() => {})
    return () => {
      alive = false
    }
  }, [file, loadCard, err])
  useTabPlace(file ? { mod: 'quests', path: file } : null, cur?.name)
  useReload(() => {
    load()
    if (file) loadCard(file)
  })

  const run = async (changes: QuestChange[]) => {
    if (!cur) return
    try {
      await api.questEdit(cur.file, changes)
      toast('ok', tr('Записано. Скрипты квестов компилируются при старте — перезапустите гейм-сервер.'))
      loadCard(cur.file)
      load()
      onChanged()
    } catch (e) {
      err(e)
      throw e
    }
  }

  const callBox = (c: QuestCall) => (
    <div key={`${c.line}.${c.k}`} className="rounded-lg bg-ink-850 p-2 ring-1 ring-ink-700">
                      <div className="mb-1 flex items-center gap-2 text-xs text-ink-300">
                        <Badge tone={c.call === 'giveAdena' || c.call === 'addExpAndSp' ? 'gold' : 'neutral'}>{CALL_HINT[c.call] ?? c.call}</Badge>
                        {c.item && (
                          <button className="flex items-center gap-1.5 hover:text-gold-300" {...refOf('item', c.item.id)} onClick={() => c.item && onOpenItem(c.item.id)}>
                            <TexIcon refName={c.item.icon || null} size={20} />
                            <span className="text-ink-100">{c.item.name || `#${c.item.id}`}</span>
                            <span className="text-ink-500">#{c.item.id}</span>
                          </button>
                        )}
                        <span className="flex-1" />
                        <span className="text-ink-500">{trx('строка {0}', c.line)}</span>
                      </div>
                      <div className="mb-1.5 truncate font-mono text-[11px] text-ink-500" title={c.text}>
                        {c.text}
                      </div>
                      <div className="flex flex-wrap items-center gap-3">
                        {c.editable.map((e) => (
                          <label key={e.arg} className="flex items-center gap-1.5 text-xs text-ink-400">
                            {ARG_HINT[c.call]?.[c.call === 'addExpAndSp' ? e.arg - 1 : 0] ?? tr('значение')}
                            <Cell value={e.value} onCommit={(v) => run([{ line: c.line, call: c.call, k: c.k, arg: e.arg, old: e.value, value: v.replace(/[lL]$/, '') }])} />
                          </label>
                        ))}
                      </div>
                    </div>
  )

  const rows = data?.rows ?? []
  const pages = data ? Math.max(1, Math.ceil(data.total / PAGE)) : 1
  return (
    <div className="flex h-full min-h-0">
      <div className="side-list flex w-[22rem] shrink-0 min-h-0 flex-col border-r border-ink-700">
        <div className="border-b border-ink-700 p-3">
          <h1 className="mb-2 text-base font-semibold text-ink-100">{tr('Квесты')}</h1>
          <div className="relative">
            <Search size={14} className="absolute left-2 top-2 text-ink-400" />
            <input
              value={qDraft}
              onChange={(e) => setQDraft(e.target.value)}
              placeholder={tr('название, номер или папка')}
              className="h-8 w-full rounded-md bg-ink-800 pl-7 pr-2 text-[13px] text-ink-100 ring-1 ring-ink-600 focus:outline-none focus:ring-gold-500/60"
            />
          </div>
          <div className="mt-1 text-xs text-ink-400">{data ? tr('{0} из {1}', data.total, data.all) : ''}</div>
        </div>
        <div className="min-h-0 flex-1 overflow-y-auto">
          {rows.map((r) => (
            <button key={r.file} {...refOf('quest', r.file)} onClick={() => tab.leave({ mod: 'quests', path: r.file }, () => setFile(r.file))} className={`block w-full border-b border-ink-800 px-3 py-2 text-left hover:bg-ink-850 ${file === r.file ? 'bg-gold-900/60' : ''}`}>
              <div className="truncate text-[13px] text-ink-100">{r.name}</div>
              <div className="text-xs text-ink-500">
                {trx('{0}чисел {1} · наград {2}', r.minLevel > 0 ? tr('с {0} ур. · ', r.minLevel) : '', r.numbers, r.rewards)}
              </div>
            </button>
          ))}
          {data && rows.length === 0 && <div className="p-6 text-center text-sm text-ink-400">{tr('Ничего не найдено')}</div>}
          {pages > 1 && (
            <div className="flex items-center gap-2 p-3">
              <Button title={tr('Предыдущая страница списка')} disabled={page === 0} onClick={() => setPage(page - 1)}>
                {tr('Назад')}
              </Button>
              <span className="text-xs text-ink-400">
                {page + 1} / {pages}
              </span>
              <Button title={tr('Следующая страница списка')} disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>
                {tr('Дальше')}
              </Button>
            </div>
          )}
        </div>
      </div>
      <div className="min-h-0 min-w-0 flex-1 overflow-y-auto p-6">
        {!file && (
          <div className="max-w-xl text-sm leading-relaxed text-ink-300">
            <p className="mb-2">
              {trx('Квесты в Lineage II — это Java-скрипты, а не таблицы данных, поэтому логику (что кому говорит NPC и в каком порядке) здесь не изменить. Зато студия показывает и правит {0}: минимальный уровень, сколько предметов принести, шанс выпадения, награды — адену, опыт, SP и предметы.', <b>{tr('числа')}</b>)}
            </p>
            <p className="text-ink-400">
              {tr('Меняются только цифры одного литерала, остальной текст файла остаётся как был; бэкап и откат — в «Журнале». Названия и описания квестов, которые видит игрок, лежат в таблице questname-e в разделе «Данные (DAT)». Скрипты сервер компилирует при старте — после правок перезапустите гейм-сервер.')}
            </p>
          </div>
        )}
        {file && !(cur && card) && (
          <div className="flex items-center gap-2 text-sm text-ink-400">
            <Loader2 size={15} className="animate-spin" />{' '}{tr('Загрузка…')}
          </div>
        )}
        {cur && card && (
          <div className="mx-auto max-w-4xl space-y-5">
            <div>
              <h2 className="text-lg font-semibold text-ink-100">{cur.name}</h2>
              <div className="text-xs text-ink-500">{cur.file}</div>
            </div>
            {links && links.npcs.length > 0 && (
              <section>
                <h3 className="mb-2 text-xs font-semibold tracking-wide text-ink-300 uppercase">{tr('NPC и мобы квеста')}</h3>
                <div className="flex flex-wrap gap-2">
                  {links.npcs.map((n) => (
                    <button key={n.id} {...refOf('npc', n.id)} onClick={() => onOpenNpc(n.id)} className="rounded bg-ink-800 px-2.5 py-1 text-[12px] ring-1 ring-ink-600 hover:bg-ink-700">
                      <span className={n.name ? 'text-ink-100' : 'text-red-300'}>{n.name ?? tr('нет на сервере: {0}', n.id)}</span>
                      <span className="ml-1.5 text-ink-300">{n.roles.map((r) => ROLE[r] ?? r).join(', ')}</span>
                    </button>
                  ))}
                </div>
              </section>
            )}
            {links && links.items.length > 0 && (
              <section>
                <h3 className="mb-2 text-xs font-semibold tracking-wide text-ink-300 uppercase">{tr('Предметы квеста')}</h3>
                <div className="flex flex-wrap gap-2">
                  {links.items.map((n) => (
                    <button key={n.id} {...refOf('item', n.id)} onClick={() => onOpenItem(n.id)} className="rounded bg-ink-800 px-2.5 py-1 text-[12px] ring-1 ring-ink-600 hover:bg-ink-700">
                      <span className={n.name ? 'text-ink-100' : 'text-red-300'}>{n.name ?? tr('нет на сервере: {0}', n.id)}</span>
                    </button>
                  ))}
                </div>
              </section>
            )}
            <section>
              <h3 className="mb-2 text-xs font-semibold tracking-wide text-ink-300 uppercase">{tr('Числа квеста')}</h3>
              {card.params.length === 0 && <p className="text-xs text-ink-500">{tr('В скрипте нет именованных чисел (уровень, количество, шанс).')}</p>}
              <div className="space-y-1">
                {card.params.map((c) => (
                  <div key={c.line} className="flex items-center gap-3">
                    <span className="w-72 truncate font-mono text-xs text-ink-200" title={tr('строка {0}', c.line)}>
                      {c.name}
                    </span>
                    <Cell value={c.value} onCommit={(v) => run([{ line: c.line, name: c.name, old: c.value, value: v.replace(/[lLfFdD]$/, '') }])} />
                    <Badge>{c.type}</Badge>
                  </div>
                ))}
              </div>
            </section>
            <section>
              <h3 className="mb-2 text-xs font-semibold tracking-wide text-ink-300 uppercase">{tr('Награды и выдача в коде')}</h3>
              {card.calls.length === 0 && <p className="text-xs text-ink-500">{tr('Вызовов с числом-литералом нет (количества заданы константами — они выше).')}</p>}
              <div className="space-y-2">
                {card.calls.filter((c) => c.call !== 'giveItems').map((c) => callBox(c))}
              </div>
              {card.calls.some((c) => c.call === 'giveItems') && (
                <div className="mt-3">
                  <button className="text-xs text-ink-400 hover:text-ink-200" onClick={() => setShowHand(!showHand)}>
                    {trx('{0} Выдача предметов по ходу квеста ({1}): письма, задания, иногда награда', showHand ? '▾' : '▸', card.calls.filter((c) => c.call === 'giveItems').length)}
                  </button>
                  {showHand && <div className="mt-2 space-y-2">{card.calls.filter((c) => c.call === 'giveItems').map((c) => callBox(c))}</div>}
                </div>
              )}
              <p className="mt-2 text-[11px] text-ink-500">
                {tr('Рейты наград (Rates.ini) применяются поверх этих чисел: опыт и SP всегда умножаются на RateQuestRewardXP / …SP, адена на RateQuestRewardAdena — только если последний аргумент giveAdena равен true; giveItems выдаёт ровно столько, сколько написано.')}
              </p>
            </section>
            <section>
              <button className="text-xs text-ink-400 hover:text-ink-200" onClick={() => setShowIds(!showIds)}>
                {trx('{0} Остальные константы ({1}): id NPC, мобов, предметов — только просмотр', showIds ? '▾' : '▸', card.others.length)}
              </button>
              {showIds && (
                <div className="mt-2 grid grid-cols-2 gap-x-6 gap-y-0.5 font-mono text-xs text-ink-300">
                  {card.others.map((c) => (
                    <div key={c.line} className="flex justify-between gap-2">
                      <span className="truncate">{c.name}</span>
                      <span className="text-ink-400">{c.value}</span>
                    </div>
                  ))}
                </div>
              )}
            </section>
          </div>
        )}
      </div>
    </div>
  )
}
