// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { AlertTriangle, ArrowRight, Info, Loader2, MonitorUp, Plus, ScrollText, Trash2, X, XCircle } from 'lucide-react'
import { api, ApiError, type RecipeBody, type RecipeFull, type RecipeIssue, type RecipeList, type RecipeRow } from '../api'
import { Badge, Button, Empty, Seg, useToast } from '../ui'
import { TexIcon } from '../TexIcon'
import { ApplyLive } from '../server/ApplyLive'
import { tr, trx } from '../i18n'
import { useDirty, useTab, useTabPlace, useReload } from '../nav/nav'
import type { Place } from '../nav/model'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const inp = 'h-8 rounded-md bg-ink-900 px-2 text-[13px] text-ink-100 ring-1 ring-ink-700 focus:outline-none focus:ring-gold-500'
/** successRate values the server's own Recipes.xsd allows (others work, but go to the server log as a schema error). */
const XSD_RATES = [10, 25, 60, 70, 95, 100]

type It = { id: number; count: string; name: string | null; icon: string | null }
interface Draft {
  id: string
  name: string
  type: 'dwarven' | 'common'
  level: string
  success: string
  scroll: It
  product: It
  ingredients: It[]
  rare: (It & { rarity: string }) | null
  mp: string
  hp: string
  xp: string
  sp: string
  gim: string
}

const blank = (): It => ({ id: 0, count: '1', name: null, icon: null })
const emptyDraft = (): Draft => ({
  id: '',
  name: 'mk_',
  type: 'dwarven',
  level: '1',
  success: '100',
  scroll: blank(),
  product: blank(),
  ingredients: [],
  rare: null,
  mp: '30',
  hp: '',
  xp: '',
  sp: '',
  gim: '',
})

async function lookup(id: number): Promise<{ name: string | null; icon: string | null }> {
  try {
    const r = await api.npcNames([id], [])
    return { name: r.items[String(id)]?.name ?? null, icon: r.items[String(id)]?.icon ?? null }
  } catch {
    return { name: null, icon: null }
  }
}

function IssueLine({ i }: { i: RecipeIssue }) {
  const cls = i.sev === 'error' ? 'text-red-300' : i.sev === 'warn' ? 'text-amber-300' : 'text-ink-400'
  return (
    <div className={`flex items-start gap-1.5 text-[12px] ${cls}`}>
      {i.sev === 'error' ? <XCircle size={13} className="mt-0.5 shrink-0" /> : i.sev === 'warn' ? <AlertTriangle size={13} className="mt-0.5 shrink-0" /> : <Info size={13} className="mt-0.5 shrink-0" />}
      {i.text}
    </div>
  )
}

/** recipes (data/Recipes.xml) — list with checks, edit, create, delete, write into the client's recipe book. */
export function RecipesView(props: { jump: Place & { token: number }; onOpenItem: (id: number) => void }) {
  const [text, setText] = useState(props.jump.q ?? '')
  const [q, setQ] = useState(props.jump.q ?? '')
  const [problems, setProblems] = useState(false)
  const [type, setType] = useState('')
  const [list, setList] = useState<RecipeList | null>(null)
  const [sel, setSel] = useState<number | 'new' | null>(props.jump.id ?? null)
  const [rev, setRev] = useState(0)
  const [err, setErr] = useState<string | null>(null)

  useEffect(() => {
    const h = window.setTimeout(() => setQ(text.trim()), 250)
    return () => window.clearTimeout(h)
  }, [text])
  useEffect(() => {
    setErr(null)
    api
      .recipes({ q, problems, type })
      .then(setList)
      .catch((e: unknown) => setErr(errText(e)))
  }, [q, problems, type, rev])
  useEffect(() => {
    if (props.jump.q !== undefined) setText(props.jump.q)
    if (props.jump.id !== undefined || props.jump.q === undefined) setSel(props.jump.id ?? null)
  }, [props.jump])
  const tab = useTab()
  useReload(() => setRev((r) => r + 1))

  return (
    <div className="flex h-full">
      <div className="side-list flex w-[360px] shrink-0 flex-col border-r border-ink-700">
        <div className="space-y-2 border-b border-ink-700 p-3">
          <input value={text} onChange={(e) => setText(e.target.value)} placeholder={tr('имя, результат, id рецепта / свитка / ингредиента')} className={`${inp} w-full`} />
          <div className="flex flex-wrap items-center gap-2">
            <Seg<string>
              value={type}
              onChange={setType}
              options={[
                { value: '', label: tr('Все типы') },
                { value: 'dwarven', label: tr('Гном') },
                { value: 'common', label: tr('Общие') },
              ]}
            />
            <Seg<'all' | 'bad'>
              value={problems ? 'bad' : 'all'}
              onChange={(v) => setProblems(v === 'bad')}
              options={[
                { value: 'all', label: tr('Все') },
                { value: 'bad', label: tr('С проблемами') },
              ]}
            />
            <Button onClick={() => tab.leave({ mod: 'recipes' }, () => setSel('new'))} title={tr('Новый рецепт в конец Recipes.xml')} className="ml-auto">
              <Plus size={13} />{' '}{tr('Новый')}
            </Button>
          </div>
          {list && (
            <div className="text-[11px] text-ink-400">
              {trx('рецептов {0} · с ошибками {1} · с предупреждениями {2} · показано {3}', list.total, list.withErrors, list.withWarnings, list.rows.length)}
            </div>
          )}
          {list?.clientNote && <div className="text-[11px] text-amber-300">{list.clientNote}</div>}
          {err && <div className="text-[11px] text-red-300">{err}</div>}
        </div>
        <div className="flex-1 overflow-y-auto">
          {!list && !err && <div className="p-3 text-xs text-ink-400">{tr('Загрузка… (первый раз читается и книга рецептов клиента)')}</div>}
          {list?.rows.map((r: RecipeRow) => {
            const e = r.issues.some((i) => i.sev === 'error')
            const w = r.issues.some((i) => i.sev === 'warn')
            return (
              <button
                key={r.ord}
                onClick={() => tab.leave({ mod: 'recipes', id: r.ord }, () => setSel(r.ord))}
                className={`flex w-full items-center gap-2 border-b border-ink-800 px-3 py-1.5 text-left text-[12.5px] hover:bg-ink-800/60 ${sel === r.ord ? 'bg-ink-800' : ''}`}
              >
                <TexIcon refName={r.product?.icon ?? null} size={24} />
                <div className="min-w-0 flex-1">
                  <div className="truncate text-ink-100">
                    {r.product?.name ?? r.name} {r.product && r.product.count > 1 && <span className="text-ink-400">×{r.product.count}</span>}
                  </div>
                  <div className="truncate font-mono text-[10.5px] text-ink-400">
                    {trx('#{0} · {1} ур.{2} · {3}%', r.id, r.type === 'common' ? tr('общий') : tr('гном'), r.level, r.success)}
                  </div>
                </div>
                {e ? <span className="h-2 w-2 rounded-full bg-red-400" /> : w ? <span className="h-2 w-2 rounded-full bg-amber-400" /> : null}
              </button>
            )
          })}
        </div>
      </div>
      <div className="min-w-0 flex-1 overflow-y-auto">
        {sel === null ? (
          <div className="space-y-4 p-5">
            <Empty icon={<ScrollText size={36} className="text-ink-400" />} title={tr('Рецепты')}>
              {tr('Слева — все рецепты сервера (data/Recipes.xml) с проверкой: свиток, ингредиенты и результат существуют, уровень доступен скиллу крафта, схема сервера, и совпадает ли книга рецептов клиента (Recipe-c.dat).')}
            </Empty>
            {list && list.fileIssues.length > 0 && (
              <div className="space-y-1 rounded-md bg-ink-900/60 p-3 ring-1 ring-ink-700">
                {list.fileIssues.map((t, k) => (
                  <IssueLine key={k} i={{ sev: 'warn', text: t }} />
                ))}
              </div>
            )}
            {list && list.orphanScrolls.length > 0 && (
              <div className="mx-auto max-w-2xl rounded-md bg-ink-900/60 p-3 ring-1 ring-ink-700">
                <div className="mb-1 text-[12.5px] font-medium text-amber-300">{trx('Свитки без рецепта: {0}', list.orphanScrolls.length)}</div>
                <div className="mb-2 text-[11.5px] text-ink-400">{tr('У этих предметов handler «Recipes», но рецепта с таким recipeId нет — игрок нажмёт, и ничего не произойдёт.')}</div>
                <div className="grid gap-x-4 @md:grid-cols-2">
                  {list.orphanScrolls.map((o) => (
                    <button key={o.id} {...refOf('item', o.id)} onClick={() => props.onOpenItem(o.id)} className="truncate text-left text-[12px] text-ink-200 hover:text-gold-300">
                      {o.name} <span className="font-mono text-ink-400">#{o.id}</span>
                    </button>
                  ))}
                </div>
              </div>
            )}
          </div>
        ) : (
          <RecipeEditor
            key={sel === 'new' ? 'new' : `${sel}#${rev}`}
            sel={sel}
            onOpenItem={props.onOpenItem}
            onSaved={(ord) => {
              setRev((r) => r + 1)
              setSel(ord < 0 ? null : ord)
            }}
          />
        )}
      </div>
    </div>
  )
}

function ItemChip(props: { it: It; onOpen: (id: number) => void }) {
  return (
    <button {...refOf('item', props.it.id)} onClick={() => props.it.id > 0 && props.onOpen(props.it.id)} className="flex min-w-0 items-center gap-2 text-left text-[12.5px] text-ink-100 hover:text-gold-300">
      <TexIcon refName={props.it.icon} size={22} />
      <span className="truncate">
        {props.it.id > 0 ? (props.it.name ?? '?') : '—'} {props.it.id > 0 && <span className="font-mono text-ink-400">#{props.it.id}</span>}
      </span>
    </button>
  )
}

/** id field that looks the item up on Enter / blur. */
function IdInput(props: { value: number; onChange: (it: { id: number; name: string | null; icon: string | null }) => void; placeholder?: string; width?: string }) {
  const [v, setV] = useState(props.value > 0 ? String(props.value) : '')
  useEffect(() => setV(props.value > 0 ? String(props.value) : ''), [props.value])
  const commit = async () => {
    const id = Number(v)
    if (!Number.isInteger(id) || id <= 0 || id === props.value) return
    props.onChange({ id, ...(await lookup(id)) })
  }
  return (
    <input
      value={v}
      onChange={(e) => setV(e.target.value)}
      onKeyDown={(e) => e.key === 'Enter' && void commit()}
      onBlur={() => void commit()}
      placeholder={props.placeholder ?? 'id'}
      className={`${inp} h-7 ${props.width ?? 'w-24'}`}
    />
  )
}

function Field(props: { label: string; hint?: string; children: React.ReactNode }) {
  return (
    <label className="block">
      <div className="mb-0.5 text-[11px] font-semibold tracking-wider text-ink-400 uppercase">{props.label}</div>
      {props.children}
      {props.hint && <div className="mt-0.5 text-[10.5px] text-ink-400">{props.hint}</div>}
    </label>
  )
}

function RecipeEditor(props: { sel: number | 'new'; onOpenItem: (id: number) => void; onSaved: (ord: number) => void }) {
  const { sel } = props
  const toast = useToast()
  const [full, setFull] = useState<RecipeFull | null>(null)
  const [d, setD] = useState<Draft>(emptyDraft)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)
  const [addId, setAddId] = useState('')
  const [addCnt, setAddCnt] = useState('1')

  useEffect(() => {
    if (sel === 'new') {
      api
        .recipeFreeId()
        .then((r) => {
          setD((s) => ({ ...s, id: String(r.id) }))
          setClean(JSON.stringify({ ...emptyDraft, id: String(r.id) }))
        })
        .catch(() => {})
      return
    }
    api
      .recipe(sel)
      .then((f) => {
        setFull(f)
        const it = (x: { id: number; count: number; name: string | null; icon: string | null }): It => ({ id: x.id, count: String(x.count), name: x.name, icon: x.icon })
        const next: Draft = {
          id: String(f.id),
          name: f.name ?? '',
          type: f.type === 'common' ? 'common' : 'dwarven',
          level: String(f.level),
          success: String(f.success),
          scroll: it(f.scroll),
          product: f.product ? it(f.product) : blank(),
          ingredients: f.ingredients.map(it),
          rare: f.rare ? { ...it(f.rare), rarity: String(f.rare.rarity) } : null,
          mp: f.mp == null ? '' : String(f.mp),
          hp: f.hp == null ? '' : String(f.hp),
          xp: f.alt.XP == null ? '' : String(f.alt.XP),
          sp: f.alt.SP == null ? '' : String(f.alt.SP),
          gim: f.alt.GIM == null ? '' : String(f.alt.GIM),
        }
        setD(next)
        setClean(JSON.stringify(next))
      })
      .catch((e: unknown) => setErr(errText(e)))
  }, [sel])

  const [clean, setClean] = useState<string | null>(null)
  useDirty(clean !== null && JSON.stringify(d) !== clean)
  useTabPlace(sel === 'new' ? null : { mod: 'recipes', id: sel }, full ? (full.product?.name ?? full.name) : null)

  if (sel !== 'new' && !full) return err ? <div className="p-5 text-xs text-red-300">{err}</div> : <Empty icon={<Loader2 size={28} className="animate-spin" />} title={tr('Загрузка…')} />

  const n = (s: string) => (s.trim() === '' ? undefined : Number(s))
  const body = (): RecipeBody => ({
    expectId: full?.id,
    id: sel === 'new' ? n(d.id) : undefined,
    recipeId: d.scroll.id,
    name: d.name.trim(),
    type: d.type,
    level: Number(d.level),
    success: Number(d.success),
    ingredients: d.ingredients.map((x) => ({ id: x.id, count: Number(x.count) })),
    product: { id: d.product.id, count: Number(d.product.count) },
    rare: d.rare ? { id: d.rare.id, count: Number(d.rare.count), rarity: Number(d.rare.rarity) } : undefined,
    mp: n(d.mp),
    hp: n(d.hp),
    alt: { XP: n(d.xp), SP: n(d.sp), GIM: n(d.gim) },
  })

  const run = async (what: () => Promise<{ next: string[]; ord?: number }>, ok: string, after: (ord: number) => void) => {
    setBusy(true)
    setErr(null)
    try {
      const r = await what()
      toast('ok', [ok, ...r.next].join(' · '))
      after(r.ord ?? -1)
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }
  const save = () =>
    void run(() => (sel === 'new' ? api.recipeCreate(body()) : api.recipeUpdate(sel, body())), sel === 'new' ? tr('Рецепт создан') : tr('Рецепт сохранён'), props.onSaved)
  const remove = () => {
    if (sel === 'new' || !full) return
    if (!window.confirm(tr('Удалить рецепт {0} ({1})? Откат — через «Журнал».', full.id, full.name))) return
    void run(() => api.recipeDelete(sel, full.id), tr('Рецепт удалён'), () => props.onSaved(-1))
  }
  const toClient = () => {
    if (sel === 'new' || !full) return
    void run(
      async () => {
        const r = await api.recipeToClient(sel, full.id)
        return { next: [r.added ? tr('в Recipe-c.dat добавлена новая строка') : tr('строка Recipe-c.dat обновлена'), ...r.next], ord: sel }
      },
      tr('Записано в клиент'),
      props.onSaved,
    )
  }

  const maxLv = full ? (d.type === 'common' ? full.maxLevel.common : full.maxLevel.dwarven) : 0
  const succ = Number(d.success)
  const rate = full?.masterwork.rate ?? 1
  const rareWorks = d.rare && (full?.masterwork.enabled !== false || d.rare.id === d.product.id)
  const rareChance = d.rare ? Math.min(100, Number(d.rare.rarity) * rate) : 0
  const setIng = (i: number, patch: Partial<It>) => setD((s) => ({ ...s, ingredients: s.ingredients.map((x, j) => (j === i ? { ...x, ...patch } : x)) }))
  const addIng = async () => {
    const id = Number(addId)
    if (!Number.isInteger(id) || id <= 0) return
    if (d.ingredients.some((x) => x.id === id)) return
    const info = await lookup(id)
    setD((s) => ({ ...s, ingredients: [...s.ingredients, { id, count: addCnt || '1', ...info }] }))
    setAddId('')
    setAddCnt('1')
  }
  const c = full?.client

  return (
    <div className="space-y-4 p-5">
      <div className="flex flex-wrap items-center gap-2">
        <TexIcon refName={d.product.icon} size={32} />
        <div className="text-[18px] font-semibold text-ink-100">{sel === 'new' ? tr('Новый рецепт') : (d.product.name ?? d.name)}</div>
        {full && <Badge>{trx('Recipes.xml · строка {0}', full.line)}</Badge>}
        {sel === 'new' && <Badge tone="blue">{tr('в конец Recipes.xml')}</Badge>}
        <div className="ml-auto flex gap-2">
          <ApplyLive kind="recipe" label={tr('В игре')} title={tr('Перезагрузить рецепты в запущенном гейме (как //reload recipe)')} />
        </div>
      </div>

      {full && full.issues.length > 0 && (
        <div className="space-y-1 rounded-md bg-ink-900/60 p-3 ring-1 ring-ink-700">
          {full.issues.map((i, k) => (
            <IssueLine key={k} i={i} />
          ))}
        </div>
      )}

      <div className="grid gap-3 @md:grid-cols-2 @5xl:grid-cols-4">
        <Field label={tr('id рецепта')} hint={sel === 'new' ? tr('свободный, можно поменять') : tr('не меняется')}>
          <input value={d.id} disabled={sel !== 'new'} onChange={(e) => setD((s) => ({ ...s, id: e.target.value }))} className={`${inp} w-full disabled:opacity-60`} />
        </Field>
        <Field label={tr('Имя')} hint={tr('латиница, как mk_wooden_arrow')}>
          <input value={d.name} onChange={(e) => setD((s) => ({ ...s, name: e.target.value }))} className={`${inp} w-full font-mono`} />
        </Field>
        <Field label={tr('Тип')} hint={d.type === 'common' ? 'Create Common Item (1320)' : tr('Create Item гнома (172)')}>
          <Seg<'dwarven' | 'common'>
            value={d.type}
            onChange={(v) => setD((s) => ({ ...s, type: v }))}
            options={[
              { value: 'dwarven', label: tr('Гном') },
              { value: 'common', label: tr('Общий') },
            ]}
          />
        </Field>
        <Field label={tr('Уровень крафта')} hint={maxLv ? tr('скилл есть до ур. {0}', maxLv) : undefined}>
          <input value={d.level} onChange={(e) => setD((s) => ({ ...s, level: e.target.value }))} className={`${inp} w-full ${maxLv && Number(d.level) > maxLv ? 'ring-red-500' : ''}`} />
        </Field>
        <Field label={tr('Шанс успеха, %')} hint={XSD_RATES.includes(succ) ? tr('из списка схемы') : tr('не из схемы — сервер запишет предупреждение в лог')}>
          <input value={d.success} list="recipe-rates" onChange={(e) => setD((s) => ({ ...s, success: e.target.value }))} className={`${inp} w-full`} />
          <datalist id="recipe-rates">
            {XSD_RATES.map((r) => (
              <option key={r} value={r} />
            ))}
          </datalist>
        </Field>
        <Field label={tr('Расход MP')}>
          <input value={d.mp} onChange={(e) => setD((s) => ({ ...s, mp: e.target.value }))} className={`${inp} w-full`} />
        </Field>
        <Field label={tr('Расход HP')} hint={tr('обычно пусто')}>
          <input value={d.hp} onChange={(e) => setD((s) => ({ ...s, hp: e.target.value }))} className={`${inp} w-full`} />
        </Field>
        <Field label={tr('Свиток рецепта (recipeId)')} hint={tr('предмет с handler «Recipes»')}>
          <div className="flex items-center gap-2">
            <IdInput value={d.scroll.id} onChange={(it) => setD((s) => ({ ...s, scroll: { ...it, count: '1' } }))} width="w-20" />
            <ItemChip it={d.scroll} onOpen={props.onOpenItem} />
          </div>
        </Field>
      </div>

      <div className="grid gap-3 @5xl:grid-cols-[1fr_auto_1fr]">
        <div className="rounded-md bg-ink-900/50 p-2 ring-1 ring-ink-700">
          <div className="mb-1 text-[11px] font-semibold tracking-wider text-ink-400 uppercase">{tr('Ингредиенты')}</div>
          <div className="space-y-1">
            {d.ingredients.map((x, i) => (
              <div key={x.id} className="flex items-center gap-2">
                <div className="min-w-0 flex-1">
                  <ItemChip it={x} onOpen={props.onOpenItem} />
                </div>
                <span className="text-[12px] text-ink-400">×</span>
                <input title={tr('Сколько штук нужно на один крафт')} value={x.count} onChange={(e) => setIng(i, { count: e.target.value })} className={`${inp} h-7 w-20`} />
                <button onClick={() => setD((s) => ({ ...s, ingredients: s.ingredients.filter((_, j) => j !== i) }))} className="text-ink-400 hover:text-red-300" title={tr('Убрать')}>
                  <X size={13} />
                </button>
              </div>
            ))}
            {d.ingredients.length === 0 && <div className="text-[11.5px] text-red-300">{tr('нужен хотя бы один')}</div>}
          </div>
          <div className="mt-1.5 flex gap-1">
            <input value={addId} onChange={(e) => setAddId(e.target.value)} onKeyDown={(e) => e.key === 'Enter' && void addIng()} placeholder={tr('id предмета')} className={`${inp} h-7 w-28`} />
            <input value={addCnt} onChange={(e) => setAddCnt(e.target.value)} onKeyDown={(e) => e.key === 'Enter' && void addIng()} placeholder={tr('кол-во')} className={`${inp} h-7 w-16`} />
            <button title={tr('Добавить предмет с этим id')} onClick={() => void addIng()} className="rounded-md bg-ink-700 px-2 text-[12px] text-ink-100 hover:bg-ink-600">
              <Plus size={12} />
            </button>
          </div>
        </div>
        <div className="hidden items-center text-ink-400 @5xl:flex">
          <ArrowRight size={20} />
        </div>
        <div className="space-y-3">
          <div className="rounded-md bg-ink-900/50 p-2 ring-1 ring-ink-700">
            <div className="mb-1 text-[11px] font-semibold tracking-wider text-ink-400 uppercase">{tr('Результат')}</div>
            <div className="flex items-center gap-2">
              <IdInput value={d.product.id} onChange={(it) => setD((s) => ({ ...s, product: { ...it, count: s.product.count } }))} width="w-20" />
              <span className="text-[12px] text-ink-400">×</span>
              <input title={tr('Сколько штук получится за один крафт')} value={d.product.count} onChange={(e) => setD((s) => ({ ...s, product: { ...s.product, count: e.target.value } }))} className={`${inp} h-7 w-20`} />
            </div>
            <div className="mt-1">
              <ItemChip it={d.product} onOpen={props.onOpenItem} />
            </div>
          </div>
          <div className="rounded-md bg-ink-900/50 p-2 ring-1 ring-ink-700">
            <div className="mb-1 flex items-center gap-2">
              <span className="text-[11px] font-semibold tracking-wider text-ink-400 uppercase">{tr('Мастерворк (productionRare)')}</span>
              <label className="ml-auto flex items-center gap-1 text-[12px] text-ink-300">
                <input
                  type="checkbox"
                  checked={d.rare !== null}
                  onChange={(e) => setD((s) => ({ ...s, rare: e.target.checked ? { ...blank(), rarity: '1' } : null }))}
                />
                {tr('есть')}
              </label>
            </div>
            {d.rare && (
              <>
                <div className="flex flex-wrap items-center gap-2">
                  <IdInput value={d.rare.id} onChange={(it) => setD((s) => ({ ...s, rare: s.rare ? { ...s.rare, ...it } : null }))} width="w-20" />
                  <span className="text-[12px] text-ink-400">×</span>
                  <input title={tr('Сколько штук редкого предмета получится')} value={d.rare.count} onChange={(e) => setD((s) => ({ ...s, rare: s.rare ? { ...s.rare, count: e.target.value } : null }))} className={`${inp} h-7 w-16`} />
                  <span className="text-[12px] text-ink-400">rarity</span>
                  <input title={tr('Шанс редкого предмета вместо обычного, %')} value={d.rare.rarity} onChange={(e) => setD((s) => ({ ...s, rare: s.rare ? { ...s.rare, rarity: e.target.value } : null }))} className={`${inp} h-7 w-14`} />
                </div>
                <div className="mt-1">
                  <ItemChip it={d.rare} onOpen={props.onOpenItem} />
                </div>
              </>
            )}
          </div>
        </div>
      </div>

      <div className="rounded-md bg-ink-900/40 px-3 py-2 text-[12px] text-ink-300 ring-1 ring-ink-700">
        {trx('За попытку: забирается всё из «Ингредиентов» и {0} MP{1}; успех {2}%{3}. Проверка уровня: у игрока Create {4}Item не ниже {5}.', d.mp || '0', d.hp ? tr(' и {0} HP', d.hp) : '', Number.isFinite(succ) ? succ : '?', d.rare
          ? rareWorks
            ? tr('; из успешных {0}% — мастерворк (rarity × CraftMasterworkChanceRate {1})', rareChance.toFixed(rareChance % 1 ? 1 : 0), rate)
            : tr('; мастерворк выключен в Player.ini (CraftMasterwork = False)')
          : '', d.type === 'common' ? 'Common ' : '', d.level || '?')}
      </div>

      <details className="rounded-md bg-ink-900/40 px-3 py-2 ring-1 ring-ink-700">
        <summary className="cursor-pointer text-[12px] text-ink-300">{tr('altStatChange (XP / SP / GIM, работает только при AltGameCreation = True)')}</summary>
        <div className="mt-2 flex flex-wrap gap-3">
          {(['xp', 'sp', 'gim'] as const).map((k) => (
            <label key={k} className="flex items-center gap-1 text-[12px] text-ink-300">
              {k.toUpperCase()}
              <input value={d[k]} onChange={(e) => setD((s) => ({ ...s, [k]: e.target.value }))} className={`${inp} h-7 w-20`} />
            </label>
          ))}
        </div>
      </details>

      <div className="flex flex-wrap items-center gap-2">
        <Button title={tr('Записать в файлы. Отменить можно в «Журнале»')} variant="primary" onClick={save} disabled={busy || d.ingredients.length === 0 || d.product.id <= 0 || d.scroll.id <= 0}>
          {sel === 'new' ? tr('Создать рецепт') : tr('Сохранить')}
        </Button>
        {sel !== 'new' && (
          <Button title={tr('Удалить из файлов сервера. Отменить можно в «Журнале»')} onClick={remove} disabled={busy}>
            <Trash2 size={13} />{' '}{tr('Удалить')}
          </Button>
        )}
        {busy && <Loader2 size={14} className="animate-spin" />}
        <span className="text-[11px] text-ink-400">{tr('Блок <item> переписывается целиком в порядке схемы сервера; остальной файл не трогается.')}</span>
      </div>
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}

      {sel !== 'new' && full && (
        <div className="rounded-md bg-ink-900/50 p-3 ring-1 ring-ink-700">
          <div className="mb-2 flex items-center gap-2">
            <span className="text-[13px] font-medium text-ink-100">{tr('Книга рецептов клиента (Recipe-c.dat)')}</span>
            {c ? c.same ? <Badge tone="green">{tr('совпадает с сервером')}</Badge> : <Badge tone="gold">{tr('отличается')}</Badge> : <Badge tone="gold">{tr('нет записи')}</Badge>}
            <Button onClick={toClient} disabled={busy || !!c?.same} className="ml-auto" title={tr('Записать сохранённый на сервере рецепт в Recipe-c.dat (с бэкапом и отменой)')}>
              <MonitorUp size={13} />{' '}{tr('Записать в клиент')}
            </Button>
          </div>
          {full.clientNote && <div className="text-[12px] text-amber-300">{full.clientNote}</div>}
          {c && (
            <div className="grid grid-cols-[140px_1fr_1fr] gap-x-3 gap-y-1 text-[12px]">
              <span />
              <span className="text-ink-400">{tr('сервер')}</span>
              <span className="text-ink-400">{tr('клиент')}</span>
              {(
                [
                  [tr('Свиток'), full.recipeId, c.recipeId],
                  [tr('Уровень'), full.level, c.level],
                  [tr('Шанс'), `${full.success}%`, `${c.success}%`],
                  ['MP', full.mp ?? 0, c.mp],
                  [tr('Результат'), `${full.product?.name ?? full.product?.id} ×${full.product?.count}`, `${c.product.name ?? c.product.id} ×${c.product.count}`],
                  [tr('Ингредиенты'), full.ingredients.map((x) => `${x.name ?? x.id} ×${x.count}`).join(', '), c.ingredients.map((x) => `${x.name ?? x.id} ×${x.count}`).join(', ')],
                ] as [string, string | number, string | number][]
              ).map(([k, a, b]) => (
                <div key={k} className="contents">
                  <span className="text-ink-400">{k}</span>
                  <span className="text-ink-200">{a}</span>
                  <span className={String(a) === String(b) ? 'text-ink-200' : 'text-amber-300'}>{b}</span>
                </div>
              ))}
            </div>
          )}
          <div className="mt-2 text-[11px] text-ink-400">
            {tr('Сервер решает, что реально получится; клиент только показывает книгу. Записывается то, что уже сохранено на сервере. Новый Recipe-c.dat нужно раздать игрокам.')}
          </div>
        </div>
      )}
    </div>
  )
}
