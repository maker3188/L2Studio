// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useMemo, useState } from 'react'
import { AlertTriangle, ArrowDown, ArrowUp, ChevronRight, CopyPlus, Info, Loader2, Pencil, Plus, Trash2, Users, X, XCircle } from 'lucide-react'
import { api, ApiError, type ClassCard, type ClassIssue, type ClassLearn, type ClassList, type ClassPoint } from '../api'
import { Badge, Button, Empty, Seg, useToast } from '../ui'
import { TexIcon } from '../TexIcon'
import { ApplyLive } from '../server/ApplyLive'
import { tr, trx } from '../i18n'
import { useDraft, useTab, useTabPlace, useReload } from '../nav/nav'
import type { Place } from '../nav/model'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const inp = 'h-8 rounded-md bg-ink-900 px-2 text-[13px] text-ink-100 ring-1 ring-ink-700 focus:outline-none focus:ring-gold-500'
const HOW: Record<ClassLearn['how'], { ru: string; tone: 'green' | 'blue' | 'gold' | 'red' }> = {
  auto: { ru: tr('сам'), tone: 'green' },
  npc: { ru: tr('у NPC'), tone: 'blue' },
  fs: { ru: 'Forgotten Scroll', tone: 'gold' },
  none: { ru: tr('никак'), tone: 'red' },
}

function IssueLine({ i }: { i: ClassIssue }) {
  const cls = i.sev === 'error' ? 'text-red-300' : i.sev === 'warn' ? 'text-amber-300' : 'text-ink-400'
  return (
    <div className={`flex items-start gap-1.5 text-[12px] ${cls}`}>
      {i.sev === 'error' ? <XCircle size={13} className="mt-0.5 shrink-0" /> : i.sev === 'warn' ? <AlertTriangle size={13} className="mt-0.5 shrink-0" /> : <Info size={13} className="mt-0.5 shrink-0" />}
      {i.text}
    </div>
  )
}

/** player classes — tree of professions, complete skill tree with checks, initial equipment and creation points. */
export function ClassesView(props: { jump: Place & { token: number }; onOpenItem: (id: number) => void; onOpenSkill: (id: number, level?: number) => void }) {
  const [list, setList] = useState<ClassList | null>(null)
  const [text, setText] = useState('')
  const [problems, setProblems] = useState(false)
  const [sel, setSel] = useState<number | null>(props.jump.id ?? null)
  const tab = useTab()
  const pick = (id: number) => tab.leave({ mod: 'classes', id }, () => setSel(id))
  useEffect(() => setSel(props.jump.id ?? null), [props.jump])
  useReload(() => setRev((r) => r + 1))
  const [rev, setRev] = useState(0)
  const [err, setErr] = useState<string | null>(null)

  useEffect(() => {
    setErr(null)
    api
      .classes()
      .then(setList)
      .catch((e: unknown) => setErr(errText(e)))
  }, [rev])

  // roots first, then each root's descendants depth-first
  const ordered = useMemo(() => {
    if (!list) return []
    const kids = new Map<number, typeof list.rows>()
    for (const r of list.rows) {
      const k = r.parent >= 0 && list.rows.some((x) => x.id === r.parent) ? r.parent : -1
      kids.set(k, [...(kids.get(k) ?? []), r])
    }
    const out: typeof list.rows = []
    const walk = (p: number) => {
      for (const r of kids.get(p) ?? []) {
        out.push(r)
        walk(r.id)
      }
    }
    walk(-1)
    return out
  }, [list])
  const t = text.trim().toLowerCase()
  const shown = ordered.filter((r) => (!problems || r.errors + r.warnings > 0) && (!t || r.name.toLowerCase().includes(t) || String(r.id) === t))

  return (
    <div className="flex h-full">
      <div className="side-list flex w-[300px] shrink-0 flex-col border-r border-ink-700">
        <div className="space-y-2 border-b border-ink-700 p-3">
          <input value={text} onChange={(e) => setText(e.target.value)} placeholder={tr('имя класса или id')} className={`${inp} w-full`} />
          <Seg<'all' | 'bad'>
            value={problems ? 'bad' : 'all'}
            onChange={(v) => setProblems(v === 'bad')}
            options={[{ value: 'all', label: tr('Все') }, { value: 'bad', label: tr('С проблемами') }]}
          />
          {list && (
            <div className="text-[11px] text-ink-400">
              {trx('классов {0} · с ошибками {1} · с предупреждениями {2}', list.total, list.withErrors, list.withWarnings)}
            </div>
          )}
          {err && <div className="text-[11px] text-red-300">{err}</div>}
        </div>
        <div className="flex-1 overflow-y-auto">
          {!list && !err && <div className="p-3 text-xs text-ink-400">{tr('Загрузка…')}</div>}
          {shown.map((r) => (
            <button
              key={r.id}
              onClick={() => pick(r.id)}
              className={`flex w-full items-center gap-2 border-b border-ink-800 py-1.5 pr-3 text-left text-[12.5px] hover:bg-ink-800/60 ${sel === r.id ? 'bg-ink-800' : ''}`}
              style={{ paddingLeft: 12 + (t || problems ? 0 : r.tier * 14) }}
            >
              <span className={`min-w-0 flex-1 truncate ${r.tier === 0 ? 'font-semibold text-gold-300' : 'text-ink-100'}`}>{r.name}</span>
              <span className="font-mono text-[10.5px] text-ink-500">{r.id}</span>
              {r.errors > 0 ? <span className="h-2 w-2 rounded-full bg-red-400" /> : r.warnings > 0 ? <span className="h-2 w-2 rounded-full bg-amber-400" /> : <span className="h-2 w-2" />}
            </button>
          ))}
        </div>
      </div>
      <div className="min-w-0 flex-1 overflow-y-auto">
        {list && (list.overrides.length > 0 || list.fileIssues.length > 0) && (
          <div className="space-y-1 border-b border-ink-700 bg-amber-500/5 px-5 py-2">
            {list.overrides.map((o) => (
              <IssueLine key={o} i={{ sev: 'warn', text: o }} />
            ))}
            {list.fileIssues.map((o) => (
              <IssueLine key={o} i={{ sev: 'error', text: o }} />
            ))}
          </div>
        )}
        {sel === null ? (
          <Empty icon={<Users size={36} className="text-ink-500" />} title={tr('Классы')}>
            {tr('Слева — профессии сервера, вложенные так, как сервер наследует скиллы (по parentClassId в деревьях скиллов). В карточке: полное дерево скиллов с проверками, а у начальных классов — стартовые вещи и точки появления новых персонажей.')}
          </Empty>
        ) : (
          <ClassEditor key={`${sel}#${rev}`} id={sel} onOpen={pick} onSaved={() => setRev((r) => r + 1)} onOpenItem={props.onOpenItem} onOpenSkill={props.onOpenSkill} />
        )}
      </div>
    </div>
  )
}

function ClassEditor(props: {
  id: number
  onOpen: (id: number) => void
  onSaved: () => void
  onOpenItem: (id: number) => void
  onOpenSkill: (id: number, level?: number) => void
}) {
  const [card, setCard] = useState<ClassCard | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [tab, setTab] = useState<'tree' | 'start' | 'stats'>('tree')

  useEffect(() => {
    api
      .classCard(props.id)
      .then((c) => {
        setCard(c)
        if (!c.base) setTab((x) => (x === 'start' ? 'tree' : x))
      })
      .catch((e: unknown) => setErr(errText(e)))
  }, [props.id])
  useTabPlace({ mod: 'classes', id: props.id }, card?.name)

  if (!card) return err ? <div className="p-5 text-xs text-red-300">{err}</div> : <Empty icon={<Loader2 size={28} className="animate-spin" />} title={tr('Загрузка…')} />

  return (
    <div className="space-y-4 p-5">
      <div className="flex flex-wrap items-center gap-2">
        <div className="text-[18px] font-semibold text-ink-100">{card.name}</div>
        <Badge>#{card.id}</Badge>
        <Badge tone={card.base ? 'gold' : 'neutral'}>{card.base ? tr('начальный класс') : tr('{0}-я профессия', card.tier)}</Badge>
        <div className="ml-auto flex gap-2">
          <ApplyLive kind="skilltree" label={tr('Деревья в игре')} title={tr('Перезагрузить деревья скиллов в запущенном гейме')} />
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-1 text-[12px]">
        {card.chain.map((c, i) => (
          <span key={c.id} className="flex items-center gap-1">
            {i > 0 && <ChevronRight size={12} className="text-ink-500" />}
            <button onClick={() => props.onOpen(c.id)} className={c.id === card.id ? 'text-gold-300' : 'text-ink-300 hover:text-gold-300'} title={c.files.join('\n') || tr('нет файла дерева')}>
              {c.name}
            </button>
          </span>
        ))}
        {card.children.length > 0 && (
          <span className="ml-3 text-ink-400">
            {tr('дальше:')}{' '}
            {card.children.map((k, i) => (
              <span key={k.id}>
                {i > 0 && ', '}
                <button onClick={() => props.onOpen(k.id)} className="text-ink-300 hover:text-gold-300">
                  {k.name}
                </button>
              </span>
            ))}
          </span>
        )}
      </div>

      {card.issues.length > 0 && (
        <div className="space-y-1 rounded-md bg-ink-900/60 p-3 ring-1 ring-ink-700">
          {card.issues.map((i, k) => (
            <IssueLine key={k} i={i} />
          ))}
        </div>
      )}

      <Seg<'tree' | 'start' | 'stats'>
        value={tab}
        onChange={setTab}
        options={[
          { value: 'tree', label: tr('Скиллы ({0})', card.tree.length) },
          ...(card.base ? [{ value: 'start' as const, label: tr('Старт персонажа') }] : []),
          { value: 'stats', label: tr('Базовые статы') },
        ]}
      />
      {tab === 'tree' && <TreeTab card={card} onSaved={props.onSaved} onOpen={props.onOpen} onOpenItem={props.onOpenItem} onOpenSkill={props.onOpenSkill} />}
      {tab === 'start' && (
        <div className="space-y-4">
          <EquipEditor card={card} onSaved={props.onSaved} onOpenItem={props.onOpenItem} />
          <PointsEditor card={card} onSaved={props.onSaved} />
        </div>
      )}
      {tab === 'stats' &&
        (card.template ? (
          <div className="space-y-2">
            <div className="font-mono text-[11px] text-ink-500">{card.template.file}</div>
            <div className="grid grid-cols-2 gap-x-6 gap-y-1 text-[12.5px] @md:grid-cols-3 @5xl:grid-cols-4">
              {Object.entries(card.template.stats).map(([k, v]) => (
                <div key={k} className="flex justify-between gap-2 border-b border-ink-800 py-0.5">
                  <span className="text-ink-400">{k}</span>
                  <span className="font-mono text-ink-100">{v}</span>
                </div>
              ))}
            </div>
            <div className="text-[11px] text-ink-500">{tr('Только просмотр: статы правятся в файле шаблона вручную.')}</div>
          </div>
        ) : (
          <div className="text-[12px] text-red-300">{tr('Нет шаблона класса.')}</div>
        ))}
    </div>
  )
}

function TreeTab(props: { card: ClassCard; onSaved: () => void; onOpen: (id: number) => void; onOpenItem: (id: number) => void; onOpenSkill: (id: number, level?: number) => void }) {
  const { card } = props
  const [q, setQ] = useState('')
  const [how, setHow] = useState<'all' | 'auto' | 'npc' | 'fs' | 'own'>('all')
  const [edit, setEdit] = useState<{ row: ClassLearn | null; own: boolean } | null>(null)
  const files = Object.keys(card.treeRevs)
  const names = useMemo(() => new Map(card.chain.map((c) => [c.id, c.name])), [card])
  const t = q.trim().toLowerCase()
  const rows = card.tree.filter(
    (r) =>
      (how === 'all' || (how === 'own' ? r.from === card.id : r.how === how)) &&
      (!t || (r.name ?? '').toLowerCase().includes(t) || String(r.skillId) === t),
  )
  return (
    <div className="space-y-2">
      <div className="text-[11.5px] text-ink-500">
        {tr('Так сервер собирает дерево: деревья всей цепочки профессий от начального класса к этому; одинаковый скилл того же уровня из более поздней профессии заменяет ранний. Уровень учится, только если выучен предыдущий; «сам» — выдаётся автоматически при достижении уровня персонажа.')}
      </div>
      <div className="flex flex-wrap items-center gap-2">
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder={tr('имя скилла или id')} className={`${inp} w-56`} />
        <Seg<'all' | 'auto' | 'npc' | 'fs' | 'own'>
          value={how}
          onChange={setHow}
          options={[
            { value: 'all', label: tr('Все') },
            { value: 'own', label: tr('Только свои') },
            { value: 'auto', label: tr('Сам') },
            { value: 'npc', label: tr('У NPC') },
            { value: 'fs', label: 'FS' },
          ]}
        />
        <span className="text-[11px] text-ink-400">{trx('показано {0}', rows.length)}</span>
        {files.length > 0 && (
          <div className="ml-auto">
            <Button title={tr('Добавить скилл в дерево этого класса')} onClick={() => setEdit({ row: null, own: false })}>
              <Plus size={13} />{' '}{tr('Добавить скилл')}
            </Button>
          </div>
        )}
      </div>
      {files.length === 0 && <div className="text-[11.5px] text-amber-300">{tr('У класса нет своего дерева скиллов — правка недоступна (файл создаётся вручную).')}</div>}
      {edit && (
        <TreeSkillForm
          key={edit.row ? `${edit.row.skillId}_${edit.row.level}_${edit.own}` : 'new'}
          card={card}
          row={edit.row}
          own={edit.own}
          onClose={() => setEdit(null)}
          onSaved={props.onSaved}
          onOpenSkill={props.onOpenSkill}
        />
      )}
      <table className="w-full text-[12.5px]">
        <thead>
          <tr className="text-left text-[11px] text-ink-400">
            <th className="py-1 font-normal">{tr('Скилл')}</th>
            <th className="font-normal">{tr('Ур.')}</th>
            <th className="font-normal" title={tr('Уровень персонажа')}>{tr('Перс.')}</th>
            <th className="font-normal">SP</th>
            <th className="font-normal">{tr('Как')}</th>
            <th className="font-normal">{tr('Нужно')}</th>
            <th className="font-normal">{tr('Откуда')}</th>
            {files.length > 0 && <th />}
          </tr>
        </thead>
        <tbody>
          {rows.slice(0, 800).map((r) => (
            <tr key={`${r.skillId}_${r.level}`} className="border-t border-ink-800 align-top">
              <td className="py-1">
                <button {...refOf('skill', r.skillId, r.level)} onClick={() => props.onOpenSkill(r.skillId, r.level)} className="flex items-center gap-2 text-left text-ink-100 hover:text-gold-300">
                  <TexIcon refName={r.icon} size={20} />
                  <span>
                    {r.name ?? '?'} <span className="font-mono text-[11px] text-ink-500">#{r.skillId}</span>
                  </span>
                </button>
              </td>
              <td className="font-mono">{r.level}</td>
              <td className="font-mono">{r.getLevel}</td>
              <td className="font-mono text-ink-300">{r.sp ? r.sp.toLocaleString('ru') : ''}</td>
              <td>
                <Badge tone={HOW[r.how].tone}>{HOW[r.how].ru}</Badge>
              </td>
              <td className="text-[11.5px] text-ink-300">
                {r.items.map((it) => (
                  <button key={it.id} {...refOf('item', it.id)} onClick={() => props.onOpenItem(it.id)} className="mr-2 hover:text-gold-300">
                    {it.name ?? it.id} ×{it.count}
                  </button>
                ))}
                {r.pre.length > 0 && <span className="text-ink-400">{trx('после {0}', r.pre.map((x) => tr('{0} ур. {1}', x.name ?? x.id, x.lvl)).join(', '))} </span>}
                {r.extra.length > 0 && <span className="text-ink-500">{r.extra.join(', ')}</span>}
              </td>
              <td className="text-[11.5px]">
                <button onClick={() => props.onOpen(r.from)} className={r.from === card.id ? 'text-ink-200' : 'text-ink-400 hover:text-gold-300'} title={r.file}>
                  {r.from < 0 ? tr('общее дерево') : (names.get(r.from) ?? r.from)}
                </button>
                {r.overrides !== null && <div className="text-[10.5px] text-ink-500">{trx('заменяет {0}', names.get(r.overrides) ?? r.overrides)}</div>}
              </td>
              {files.length > 0 && (
                <td className="text-right whitespace-nowrap">
                  {r.from === card.id ? (
                    <button onClick={() => setEdit({ row: r, own: true })} className="p-1 text-ink-400 hover:text-gold-300" title={tr('Изменить или убрать')}>
                      <Pencil size={13} />
                    </button>
                  ) : (
                    <button onClick={() => setEdit({ row: r, own: false })} className="p-1 text-ink-500 hover:text-gold-300" title={tr('Переопределить в этом классе: копия строки в своё дерево, её можно изменить')}>
                      <CopyPlus size={13} />
                    </button>
                  )}
                </td>
              )}
            </tr>
          ))}
        </tbody>
      </table>
      {rows.length > 800 && <div className="text-[11px] text-ink-400">{tr('Показаны первые 800 — уточните поиск.')}</div>}
    </div>
  )
}

type EqRow = { id: number; count: string; equipped: boolean; name: string | null; icon: string | null }

function EquipEditor(props: { card: ClassCard; onSaved: () => void; onOpenItem: (id: number) => void }) {
  const toast = useToast()
  const [rows, setRows] = useState<EqRow[]>(() => (props.card.equipment ?? []).map((x) => ({ id: x.id, count: String(x.count), equipped: !!x.equipped, name: x.name, icon: x.icon })))
  const [add, setAdd] = useState('')
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)
  useDraft(rows)

  const addItem = async () => {
    const id = Number(add)
    if (!Number.isInteger(id) || id <= 0) return
    let name: string | null = null
    let icon: string | null = null
    try {
      const r = await api.npcNames([id], [])
      name = r.items[String(id)]?.name ?? null
      icon = r.items[String(id)]?.icon ?? null
    } catch {
      // name stays unknown
    }
    setRows((s) => [...s, { id, count: '1', equipped: false, name, icon }])
    setAdd('')
  }
  const move = (i: number, d: number) =>
    setRows((s) => {
      const j = i + d
      if (j < 0 || j >= s.length) return s
      const a = s[i]
      const b = s[j]
      if (!a || !b) return s
      return s.map((x, k) => (k === i ? b : k === j ? a : x))
    })
  const save = async () => {
    setBusy(true)
    setErr(null)
    try {
      const r = await api.classEquipment(props.card.id, { rev: props.card.equipRev, items: rows.map((x) => ({ id: x.id, count: Number(x.count), equipped: x.equipped })) })
      toast('ok', [tr('Стартовые вещи сохранены'), ...r.next].join(' · '))
      props.onSaved()
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="rounded-md bg-ink-900/50 p-3 ring-1 ring-ink-700">
      <div className="flex items-center gap-2">
        <div className="text-[11px] font-semibold tracking-wider text-ink-400 uppercase">{tr('Стартовые вещи')}</div>
        <span className="font-mono text-[10.5px] text-ink-500">initialEquipment.xml</span>
        <div className="ml-auto">
          <ApplyLive kind="initequip" label={tr('В игре')} title={tr('Перезагрузить стартовые вещи в запущенном гейме')} />
        </div>
      </div>
      <div className="mb-2 text-[11px] text-ink-500">{tr('Выдаются новому персонажу при создании. «Надеть» работает, только если вещь надевается; иначе она просто ляжет в инвентарь. Уже созданных персонажей это не касается.')}</div>
      <div className="space-y-1">
        {rows.map((x, i) => (
          <div key={i} className="flex items-center gap-2 text-[12.5px]">
            <TexIcon refName={x.icon} size={22} />
            <button {...refOf('item', x.id)} onClick={() => props.onOpenItem(x.id)} className="min-w-0 flex-1 truncate text-left text-ink-100 hover:text-gold-300">
              {x.name ?? '?'} <span className="font-mono text-ink-500">#{x.id}</span>
            </button>
            <input value={x.count} onChange={(e) => setRows((s) => s.map((y, j) => (j === i ? { ...y, count: e.target.value } : y)))} className={`${inp} h-7 w-20`} title={tr('Количество')} />
            <label className="flex items-center gap-1 text-[11.5px] text-ink-300">
              <input type="checkbox" checked={x.equipped} onChange={(e) => setRows((s) => s.map((y, j) => (j === i ? { ...y, equipped: e.target.checked } : y)))} />
              {tr('надеть')}
            </label>
            <button onClick={() => move(i, -1)} className="text-ink-500 hover:text-ink-200" title={tr('Выше')}>
              <ArrowUp size={13} />
            </button>
            <button onClick={() => move(i, 1)} className="text-ink-500 hover:text-ink-200" title={tr('Ниже')}>
              <ArrowDown size={13} />
            </button>
            <button onClick={() => setRows((s) => s.filter((_, j) => j !== i))} className="text-ink-500 hover:text-red-300" title={tr('Убрать')}>
              <X size={13} />
            </button>
          </div>
        ))}
        {rows.length === 0 && <div className="text-[11.5px] text-ink-500">{tr('нет вещей — персонаж появится без снаряжения')}</div>}
      </div>
      <div className="mt-2 flex flex-wrap items-center gap-2">
        <input value={add} onChange={(e) => setAdd(e.target.value)} onKeyDown={(e) => e.key === 'Enter' && addItem()} placeholder={tr('id предмета')} className={`${inp} h-7 w-32`} />
        <button title={tr('Добавить предмет с этим id')} onClick={addItem} className="h-7 rounded-md bg-ink-700 px-2 text-[12px] text-ink-100 hover:bg-ink-600">
          <Plus size={12} />
        </button>
        <Button title={tr('Записать в файлы. Отменить можно в «Журнале»')} variant="primary" onClick={save} disabled={busy || rows.length === 0}>
          {tr('Сохранить вещи')}
        </Button>
        {busy && <Loader2 size={14} className="animate-spin" />}
      </div>
      {err && <div className="mt-2 rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
    </div>
  )
}

type PtRow = { x: string; y: string; z: string }

function PointsEditor(props: { card: ClassCard; onSaved: () => void }) {
  const toast = useToast()
  const tpl = props.card.template
  const [rows, setRows] = useState<PtRow[]>(() => (tpl?.points ?? []).map((p) => ({ x: String(p.x), y: String(p.y), z: String(p.z) })))
  const [paste, setPaste] = useState('')
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)
  useDraft(rows)
  if (!tpl) return null

  // "/loc" in the game prints "Current location: x, y, z" — accept any three integers
  const addPasted = () => {
    const n = paste.match(/-?\d+/g)
    const [x, y, z] = n ?? []
    if (x === undefined || y === undefined || z === undefined) return
    setRows((s) => [...s, { x, y, z }])
    setPaste('')
  }
  const save = async () => {
    setBusy(true)
    setErr(null)
    try {
      const points: ClassPoint[] = rows.map((r) => ({ x: Number(r.x), y: Number(r.y), z: Number(r.z) }))
      const r = await api.classPoints(props.card.id, { rev: tpl.rev, points })
      toast('ok', [tr('Точки сохранены'), ...r.next].join(' · '))
      props.onSaved()
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }
  const set = (i: number, k: keyof PtRow, v: string) => setRows((s) => s.map((y, j) => (j === i ? { ...y, [k]: v } : y)))

  return (
    <div className="rounded-md bg-ink-900/50 p-3 ring-1 ring-ink-700">
      <div className="flex items-center gap-2">
        <div className="text-[11px] font-semibold tracking-wider text-ink-400 uppercase">{tr('Точки появления')}</div>
        <span className="font-mono text-[10.5px] text-ink-500">{tpl.file}</span>
        <div className="ml-auto">
          <ApplyLive kind="templates" label={tr('В игре')} title={tr('Перезагрузить шаблоны классов в запущенном гейме')} />
        </div>
      </div>
      <div className="mb-2 text-[11px] text-ink-500">
        {tr('Новый персонаж появляется в случайной точке из списка. Координаты удобно взять в игре командой /loc. Если в Custom/StartingLocation.ini включено CustomStartingLocation, эти точки не используются.')}
      </div>
      <div className="space-y-1">
        {rows.map((r, i) => (
          <div key={i} className="flex items-center gap-2 text-[12px] text-ink-400">
            X <input title={tr('Координата X')} value={r.x} onChange={(e) => set(i, 'x', e.target.value)} className={`${inp} h-7 w-24`} />
            Y <input title={tr('Координата Y')} value={r.y} onChange={(e) => set(i, 'y', e.target.value)} className={`${inp} h-7 w-24`} />
            Z <input title={tr('Координата Z (высота)')} value={r.z} onChange={(e) => set(i, 'z', e.target.value)} className={`${inp} h-7 w-20`} />
            <button onClick={() => setRows((s) => s.filter((_, j) => j !== i))} className="text-ink-500 hover:text-red-300" title={tr('Убрать')}>
              <X size={13} />
            </button>
          </div>
        ))}
        {rows.length === 0 && <div className="text-[11.5px] text-red-300">{tr('Нужна хотя бы одна точка — без неё персонаж этого класса не создастся.')}</div>}
      </div>
      <div className="mt-2 flex flex-wrap items-center gap-2">
        <input value={paste} onChange={(e) => setPaste(e.target.value)} onKeyDown={(e) => e.key === 'Enter' && addPasted()} placeholder={tr('x y z или вывод /loc')} className={`${inp} h-7 w-56`} />
        <button title={tr('Добавить точку с этими координатами')} onClick={addPasted} className="h-7 rounded-md bg-ink-700 px-2 text-[12px] text-ink-100 hover:bg-ink-600">
          <Plus size={12} />
        </button>
        <Button title={tr('Записать в файлы. Отменить можно в «Журнале»')} variant="primary" onClick={save} disabled={busy || rows.length === 0}>
          {tr('Сохранить точки')}
        </Button>
        {busy && <Loader2 size={14} className="animate-spin" />}
      </div>
      {err && <div className="mt-2 rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
    </div>
  )
}

type ItRow = { id: string; count: string }
type PreRow = { id: string; lvl: string }

/** One row of the class's own skill tree: edit / delete (own), or a new row (also an override of an inherited one). */
function TreeSkillForm(props: {
  card: ClassCard
  row: ClassLearn | null
  own: boolean
  onClose: () => void
  onSaved: () => void
  onOpenSkill: (id: number, level?: number) => void
}) {
  const { card, row, own } = props
  const toast = useToast()
  const files = Object.keys(card.treeRevs)
  const [file, setFile] = useState(own && row ? row.file : (files[0] ?? ''))
  const [f, setF] = useState({
    skillId: row ? String(row.skillId) : '',
    level: row ? String(row.level) : '1',
    getLevel: row ? String(row.getLevel) : '1',
    sp: row ? String(row.sp) : '0',
    autoGet: row ? row.flags[0] : false,
    npc: row ? row.flags[1] : true,
    fs: row ? row.flags[2] : false,
  })
  const [items, setItems] = useState<ItRow[]>(() => (row?.items ?? []).map((x) => ({ id: String(x.id), count: String(x.count) })))
  const [pre, setPre] = useState<PreRow[]>(() => (row?.pre ?? []).map((x) => ({ id: String(x.id), lvl: String(x.lvl) })))
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)
  useDraft([file, f, items, pre])

  const sid = Number(f.skillId)
  const lv = Number(f.level)
  const have = new Set(card.tree.map((r) => `${r.skillId}_${r.level}`))
  const gap = Number.isInteger(sid) && lv > 1 && !have.has(`${sid}_${lv - 1}`)
  const none = !f.autoGet && !f.npc && !f.fs

  const run = async (del: boolean) => {
    if (del && !window.confirm(tr('Убрать скилл {0} ур. {1} из дерева «{2}»? Откат — через «Журнал».', row?.name ?? row?.skillId, row?.level, card.name))) return
    setBusy(true)
    setErr(null)
    try {
      const rev = card.treeRevs[file] ?? ''
      const orig = own && row ? { skillId: row.skillId, level: row.level } : null
      const r = del
        ? await api.classTreeSkill(card.id, { rev, file, orig, delete: true })
        : await api.classTreeSkill(card.id, {
            rev,
            file,
            orig,
            skillId: sid,
            level: lv,
            getLevel: Number(f.getLevel),
            sp: Number(f.sp || '0'),
            autoGet: f.autoGet,
            learnedByNpc: f.npc,
            learnedByFS: f.fs,
            items: items.filter((x) => x.id.trim()).map((x) => ({ id: Number(x.id), count: Number(x.count) })),
            pre: pre.filter((x) => x.id.trim()).map((x) => ({ id: Number(x.id), lvl: Number(x.lvl) })),
          })
      toast('ok', [del ? tr('Скилл убран') : tr('Дерево сохранено'), ...r.next].join(' · '))
      props.onSaved()
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }

  const title = !row ? tr('Новый скилл в дереве') : own ? tr('{0} ур. {1}', row.name ?? row.skillId, row.level) : tr('Переопределить: {0} ур. {1}', row.name ?? row.skillId, row.level)
  return (
    <div className="space-y-3 rounded-md bg-ink-900/60 p-3 ring-1 ring-gold-500/40">
      <div className="flex items-center gap-2">
        <div className="text-[13px] font-semibold text-ink-100">{title}</div>
        {files.length > 1 && !own ? (
          <select title={tr('Файл дерева, в который попадёт скилл')} value={file} onChange={(e) => setFile(e.target.value)} className={`${inp} h-7`}>
            {files.map((x) => (
              <option key={x}>{x}</option>
            ))}
          </select>
        ) : (
          <span className="font-mono text-[10.5px] text-ink-500">{file}</span>
        )}
        <button onClick={props.onClose} className="ml-auto text-ink-500 hover:text-ink-200" title={tr('Закрыть')}>
          <X size={14} />
        </button>
      </div>
      {row && !own && (
        <div className="text-[11px] text-ink-500">
          {trx('Строка унаследована от «{0}». Сохранение добавит её копию в дерево этого класса — у этого класса и следующих профессий она заменит унаследованную, у родителя не изменится.', row.from < 0 ? tr('общего дерева') : (card.chain.find((c) => c.id === row.from)?.name ?? row.from))}
        </div>
      )}
      <div className="flex flex-wrap items-end gap-3 text-[12px] text-ink-400">
        <label className="flex flex-col gap-1">
          {tr('id скилла')}
          <input value={f.skillId} onChange={(e) => setF({ ...f, skillId: e.target.value })} className={`${inp} w-24`} />
        </label>
        <label className="flex flex-col gap-1">
          {tr('уровень скилла')}
          <input value={f.level} onChange={(e) => setF({ ...f, level: e.target.value })} className={`${inp} w-20`} />
        </label>
        <label className="flex flex-col gap-1" title={tr('С какого уровня персонажа (1–85)')}>
          {tr('уровень персонажа')}
          <input value={f.getLevel} onChange={(e) => setF({ ...f, getLevel: e.target.value })} className={`${inp} w-20`} />
        </label>
        <label className="flex flex-col gap-1">
          SP
          <input value={f.sp} onChange={(e) => setF({ ...f, sp: e.target.value })} className={`${inp} w-28`} />
        </label>
        <div className="flex flex-col gap-1">
          {tr('как получить')}
          <div className="flex h-8 items-center gap-3 text-ink-200">
            <label className="flex items-center gap-1" title={tr('autoGet — выдаётся сам при достижении уровня')}>
              <input type="checkbox" checked={f.autoGet} onChange={(e) => setF({ ...f, autoGet: e.target.checked })} />{' '}{tr('сам')}
            </label>
            <label className="flex items-center gap-1" title={tr('learnedByNpc — учится у NPC-учителя за SP')}>
              <input type="checkbox" checked={f.npc} onChange={(e) => setF({ ...f, npc: e.target.checked })} />{' '}{tr('у NPC')}
            </label>
            <label className="flex items-center gap-1" title={tr('learnedByFS — через Forgotten Scroll')}>
              <input type="checkbox" checked={f.fs} onChange={(e) => setF({ ...f, fs: e.target.checked })} /> Forgotten Scroll
            </label>
          </div>
        </div>
        {Number.isInteger(sid) && sid > 0 && (
          <button onClick={() => props.onOpenSkill(sid, lv || 1)} className="h-8 text-[11.5px] text-ink-400 hover:text-gold-300">
            {tr('открыть скилл →')}
          </button>
        )}
      </div>
      {gap && <IssueLine i={{ sev: 'warn', text: tr('В дереве нет ур. {0} этого скилла — без него ур. {1} не выучить', lv - 1, lv) }} />}
      {none && <IssueLine i={{ sev: 'warn', text: tr('Ни один способ не отмечен — скилл нельзя будет получить') }} />}
      <div className="grid gap-3 @3xl:grid-cols-2">
        <div>
          <div className="mb-1 text-[11px] text-ink-400">{tr('Нужные предметы (книга, свиток…)')}</div>
          {items.map((x, i) => (
            <div key={i} className="mb-1 flex items-center gap-1">
              <input value={x.id} onChange={(e) => setItems((s) => s.map((y, j) => (j === i ? { ...y, id: e.target.value } : y)))} placeholder={tr('id предмета')} className={`${inp} h-7 w-28`} />
              ×
              <input title={tr('Количество')} value={x.count} onChange={(e) => setItems((s) => s.map((y, j) => (j === i ? { ...y, count: e.target.value } : y)))} className={`${inp} h-7 w-16`} />
              <button title={tr('Убрать')} onClick={() => setItems((s) => s.filter((_, j) => j !== i))} className="text-ink-500 hover:text-red-300">
                <X size={13} />
              </button>
            </div>
          ))}
          <button onClick={() => setItems((s) => [...s, { id: '', count: '1' }])} className="text-[11.5px] text-ink-400 hover:text-gold-300">
            {tr('+ предмет')}
          </button>
        </div>
        <div>
          <div className="mb-1 text-[11px] text-ink-400">{tr('Сначала выучить скилл')}</div>
          {pre.map((x, i) => (
            <div key={i} className="mb-1 flex items-center gap-1 text-[12px] text-ink-400">
              <input value={x.id} onChange={(e) => setPre((s) => s.map((y, j) => (j === i ? { ...y, id: e.target.value } : y)))} placeholder={tr('id скилла')} className={`${inp} h-7 w-28`} />
              {tr('ур.')}
              <input title={tr('Уровень скилла')} value={x.lvl} onChange={(e) => setPre((s) => s.map((y, j) => (j === i ? { ...y, lvl: e.target.value } : y)))} className={`${inp} h-7 w-16`} />
              <button title={tr('Убрать')} onClick={() => setPre((s) => s.filter((_, j) => j !== i))} className="text-ink-500 hover:text-red-300">
                <X size={13} />
              </button>
            </div>
          ))}
          <button onClick={() => setPre((s) => [...s, { id: '', lvl: '1' }])} className="text-[11.5px] text-ink-400 hover:text-gold-300">
            {tr('+ скилл')}
          </button>
        </div>
      </div>
      <div className="flex flex-wrap items-center gap-2">
        <Button variant="primary" onClick={() => run(false)} disabled={busy || !f.skillId.trim()}>
          {own ? tr('Сохранить') : tr('Добавить в дерево')}
        </Button>
        {own && row && (
          <Button onClick={() => run(true)} disabled={busy}>
            <Trash2 size={13} />{' '}{tr('Убрать из дерева')}
          </Button>
        )}
        {busy && <Loader2 size={14} className="animate-spin" />}
        <span className="text-[11px] text-ink-500">{tr('Переписывается только эта строка <skill>; прочие её теги (race, socialClass…) сохраняются.')}</span>
      </div>
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
    </div>
  )
}
