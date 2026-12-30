// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { ArrowDown, ArrowUp, Download, Plus, RotateCcw, Save, Trash2, TriangleAlert } from 'lucide-react'
import { api, ApiError, type ItemBrief, type SkillBrief } from '../api'
import { TexIcon } from '../TexIcon'
import { Badge, Button, useToast } from '../ui'
import { toPreview } from '../html/l2html'
import {
  ACTION_PRESETS,
  PALETTE,
  defaultBoard,
  estimate,
  genHome,
  genNavigation,
  genPreview,
  parseBoard,
  type Board,
  type Card,
  type MenuItem,
  type QuickButton,
  type Rate,
} from './board'
import { tr, trx } from '../i18n'
import { useDirty } from '../nav/nav'

const NAV = 'CommunityBoard/Custom/navigation.html'
const HOME = 'CommunityBoard/Custom/home.html'

const inp = 'h-7 rounded bg-ink-900 px-2 text-xs text-ink-100 ring-1 ring-ink-600 outline-none placeholder:text-ink-500 focus:ring-gold-600'

function Field(props: { label?: string; value: string; onChange: (v: string) => void; w?: string; placeholder?: string; mono?: boolean }) {
  return (
    <label className="flex items-center gap-1.5 text-[11px] text-ink-400">
      {props.label}
      <input
        value={props.value}
        placeholder={props.placeholder}
        onChange={(e) => props.onChange(e.target.value)}
        className={`${inp} ${props.w ?? 'w-40'} ${props.mono ? 'font-mono' : ''}`}
      />
    </label>
  )
}

function ColorField({ value, onChange }: { value: string; onChange: (v: string) => void }) {
  return (
    <span className="flex items-center gap-1">
      {PALETTE.map((c) => (
        <button
          key={c}
          title={c}
          onClick={() => onChange(c)}
          style={{ background: `#${c}` }}
          className={`size-4 rounded-sm ring-1 ${value.toUpperCase() === c ? 'ring-2 ring-white' : 'ring-ink-600'}`}
        />
      ))}
      <input title={tr('Цвет в виде RRGGBB, например FFCC00')} value={value} onChange={(e) => onChange(e.target.value.replace(/[^0-9a-fA-F]/g, '').slice(0, 6))} className={`${inp} w-[62px] font-mono`} />
    </span>
  )
}

/** Icon: shows the picture, takes a reference (icon.xxx / skill1068 / item icon name) or searches by item or skill name. */
function IconField({ value, onChange }: { value: string; onChange: (v: string) => void }) {
  const [text, setText] = useState('')
  const [items, setItems] = useState<ItemBrief[]>([])
  const [skills, setSkills] = useState<SkillBrief[]>([])
  useEffect(() => {
    const t = text.trim()
    if (t.length < 2) {
      setItems([])
      setSkills([])
      return
    }
    const h = window.setTimeout(() => {
      api.items({ q: t, offset: 0, limit: 6 }).then((r) => setItems(r.rows.filter((x) => x.icon))).catch(() => setItems([]))
      api.skills({ q: t, offset: 0, limit: 6 }).then((r) => setSkills(r.rows.filter((x) => x.icon))).catch(() => setSkills([]))
    }, 250)
    return () => window.clearTimeout(h)
  }, [text])
  const pick = (ref: string) => {
    onChange(ref.startsWith('icon.') ? ref : `icon.${ref}`)
    setText('')
  }
  return (
    <div className="relative flex items-center gap-1.5">
      <TexIcon refName={value} size={28} />
      <input
        value={text}
        onChange={(e) => setText(e.target.value)}
        onKeyDown={(e) => e.key === 'Enter' && text.trim() && /^[\w.]+$/.test(text.trim()) && pick(text.trim())}
        placeholder={value.replace(/^icon\./, '') || tr('предмет или скилл…')}
        title={tr('Название предмета/скилла для поиска, либо имя иконки (например skill1068) и Enter')}
        className={`${inp} w-44`}
      />
      {(items.length > 0 || skills.length > 0) && (
        <div className="absolute top-8 left-0 z-20 max-h-64 w-72 overflow-y-auto rounded-md bg-ink-800 shadow-lg ring-1 ring-ink-600">
          {[...items.map((x) => ({ k: `i${x.id}`, name: x.name, icon: x.icon!, tag: tr('предмет') })), ...skills.map((x) => ({ k: `s${x.id}`, name: x.name, icon: x.icon!, tag: tr('скилл') }))].map((h) => (
            <button key={h.k} className="flex w-full items-center gap-2 px-2 py-1 text-left text-xs hover:bg-ink-700" onClick={() => pick(h.icon)}>
              <TexIcon refName={h.icon} size={20} />
              <span className="flex-1 truncate text-ink-100">{h.name}</span>
              <span className="text-ink-500">{h.tag}</span>
            </button>
          ))}
        </div>
      )}
    </div>
  )
}

function ActionField({ value, onChange }: { value: string; onChange: (v: string) => void }) {
  const known = ACTION_PRESETS.find((p) => p.action === value)
  return (
    <span className="flex items-center gap-1.5">
      <select
        value={known ? known.action : ''}
        onChange={(e) => e.target.value && onChange(e.target.value)}
        className={`${inp} w-40`}
        title={tr('Готовые действия сервера')}
      >
        <option value="">{tr('своё…')}</option>
        {ACTION_PRESETS.map((p) => (
          <option key={p.action} value={p.action}>
            {p.label}
          </option>
        ))}
      </select>
      <input value={value} onChange={(e) => onChange(e.target.value)} placeholder="bypass …" className={`${inp} w-64 font-mono`} />
    </span>
  )
}

function Section({ title, children, right }: { title: string; children: ReactNode; right?: ReactNode }) {
  return (
    <section className="rounded-lg bg-ink-850 p-3 ring-1 ring-ink-700">
      <div className="mb-2 flex items-center gap-2">
        <h3 className="text-xs font-semibold tracking-wide text-ink-200 uppercase">{title}</h3>
        <span className="flex-1" />
        {right}
      </div>
      <div className="space-y-2">{children}</div>
    </section>
  )
}

function Mini({ onUp, onDown, onDel }: { onUp?: () => void; onDown?: () => void; onDel: () => void }) {
  const b = 'grid size-6 place-items-center rounded text-ink-400 hover:bg-ink-700 hover:text-ink-100 disabled:opacity-30'
  return (
    <span className="flex shrink-0 items-center">
      <button className={b} onClick={onUp} disabled={!onUp} title={tr('Выше')}>
        <ArrowUp size={13} />
      </button>
      <button className={b} onClick={onDown} disabled={!onDown} title={tr('Ниже')}>
        <ArrowDown size={13} />
      </button>
      <button className={`${b} hover:text-red-300`} onClick={onDel} title={tr('Убрать')}>
        <Trash2 size={13} />
      </button>
    </span>
  )
}

function move<T>(arr: T[], i: number, d: number): T[] {
  const a = arr.slice()
  const [x] = a.splice(i, 1)
  a.splice(i + d, 0, x!)
  return a
}

const x = (n: string) => `x${n.replace(/\.0+$/, '')}`

export function BoardView() {
  const toast = useToast()
  const [board, setBoard] = useState<Board>(defaultBoard())
  const [serverText, setServerText] = useState<{ nav: string; home: string } | null>(null)
  const [serverErr, setServerErr] = useState<string | null>(null)
  const [saved, setSaved] = useState('')
  /** the pages on the server were not made by this designer: saving replaces another design */
  const [foreign, setForeign] = useState(false)
  const [busy, setBusy] = useState(false)
  const [view, setView] = useState<'page' | 'menu'>('page')
  const [zoom, setZoom] = useState(0) // 0 = the pane is not measured yet
  const [pane, setPane] = useState<HTMLDivElement | null>(null)

  const err = useCallback((e: unknown) => toast('err', e instanceof ApiError ? e.message : String(e)), [toast])

  const readServer = useCallback(async () => {
    try {
      const [n, h] = await Promise.all([api.htmlFile({ path: NAV }), api.htmlFile({ path: HOME })])
      setServerText({ nav: n.text, home: h.text })
      setServerErr(null)
      setForeign(!parseBoard(n.text, h.text))
      return { nav: n, home: h }
    } catch (e) {
      setServerText(null)
      setServerErr(e instanceof ApiError ? e.message : String(e))
      return null
    }
  }, [])

  // start: the saved model, otherwise what is on the server now, otherwise the default design
  useEffect(() => {
    void (async () => {
      const s = await readServer()
      let m: Board | null = null
      try {
        const r = await api.altbModel()
        if (r.model) m = { ...defaultBoard(), ...(r.model as unknown as Board) }
      } catch {
        /* no saved model */
      }
      if (!m && s) m = parseBoard(s.nav.text, s.home.text)
      if (m) setBoard(m)
      setSaved(JSON.stringify(m ?? defaultBoard()))
    })()
  }, [readServer])

  const upd = (fn: (b: Board) => void) =>
    setBoard((b) => {
      const c = structuredClone(b)
      fn(c)
      return c
    })

  const est = useMemo(() => estimate(board), [board])
  const nav = useMemo(() => genNavigation(board), [board])
  const home = useMemo(() => genHome(board), [board])
  const norm = (s: string) => s.replace(/\r/g, '')
  const onServer = serverText ? norm(serverText.nav) === norm(nav) && norm(serverText.home) === norm(home) : false
  const dirty = JSON.stringify(board) !== saved
  useDirty(saved !== '' && dirty)

  useEffect(() => {
    const el = pane
    if (!el) return
    const fit = () => el.clientWidth > 0 && setZoom(Math.min(1, (el.clientWidth - 36) / (view === 'page' ? 796 : 216)))
    fit()
    const ro = new ResizeObserver(fit)
    ro.observe(el)
    return () => ro.disconnect()
  }, [pane, view])

  const srcdoc = useMemo(
    () => toPreview(view === 'page' ? genPreview(board) : nav, { width: view === 'page' ? 780 : 200, zoom }),
    [board, nav, view, zoom],
  )

  const save = async () => {
    if (foreign && !window.confirm(tr('Сейчас на сервере другой дизайн Alt+B. Запись заменит navigation.html и home.html целиком. Прежние файлы останутся в «Журнале» — их можно вернуть кнопкой «Отменить». Продолжить?'))) return
    setBusy(true)
    try {
      const s = await readServer()
      if (!s) throw new ApiError(404, tr('Файлов Alt+B нет на сервере (CommunityBoard/Custom/navigation.html, home.html)'))
      let n = 0
      if (norm(s.nav.text) !== norm(nav)) {
        await api.htmlSave(NAV, nav, s.nav.hash)
        n++
      }
      if (norm(s.home.text) !== norm(home)) {
        await api.htmlSave(HOME, home, s.home.hash)
        n++
      }
      await api.altbSaveModel(board)
      setSaved(JSON.stringify(board))
      await readServer()
      toast('ok', n ? tr('Записано файлов: {0}. В игре: //reload html', n) : tr('На сервере уже то же самое; модель сохранена'))
    } catch (e) {
      err(e)
    } finally {
      setBusy(false)
    }
  }

  const fromServer = async () => {
    const s = await readServer()
    if (!s) return toast('err', tr('Файлы Alt+B не прочитались'))
    const b = parseBoard(s.nav.text, s.home.text)
    if (!b) return toast('err', tr('Эти файлы сделаны не нашим конструктором — разобрать их в блоки не получилось. Правьте их в разделе «HTML».'))
    setBoard(b)
    toast('ok', tr('Загружено то, что сейчас на сервере'))
  }

  const ratesFromServer = async () => {
    try {
      const files = await api.cfgFiles()
      const f = files.files.find((q) => /(^|\/)Rates\.ini$/i.test(q.path))
      if (!f) throw new ApiError(404, tr('Rates.ini не найден в настройках сервера'))
      const r = await api.cfgFile(f.path)
      const v = (k: string) => r.entries.find((e) => e.key === k)?.value ?? ''
      const adena = /(?:^|;)57,([\d.]+)/.exec(v('DropAmountMultiplierByItemId'))?.[1] ?? v('RateXp')
      upd((c) => {
        const set = (label: string, value: string) => {
          const i = c.rates.findIndex((q) => q.label.toUpperCase() === label)
          if (i >= 0 && value) c.rates[i]!.value = x(value)
        }
        set('EXP', v('RateXp'))
        set('SP', v('RateSp'))
        set('ADENA', adena)
        set('DROP', v('DeathDropChanceMultiplier'))
        set('SPOIL', v('SpoilDropChanceMultiplier'))
      })
      toast('ok', tr('Рейты подставлены из Rates.ini (плитки EXP / SP / ADENA / DROP / SPOIL)'))
    } catch (e) {
      err(e)
    }
  }

  const row = 'flex flex-wrap items-center gap-2 rounded-md bg-ink-900/60 p-1.5'
  return (
    <div className="flex h-full min-h-0 flex-col">
      <div className="flex flex-wrap items-center gap-2 border-b border-ink-700 px-4 py-2">
        <h2 className="text-sm font-semibold text-ink-100">{tr('Alt+B: конструктор')}</h2>
        {serverErr ? <Badge tone="red">{tr('файлов на сервере нет')}</Badge> : onServer ? <Badge tone="green">{tr('совпадает с сервером')}</Badge> : <Badge tone="gold">{tr('отличается от сервера')}</Badge>}
        {dirty && <Badge tone="neutral">{tr('не сохранено')}</Badge>}
        <span className="flex-1" />
        <Button variant="ghost" onClick={() => void fromServer()} title={tr('Прочитать navigation.html и home.html с сервера в блоки')}>
          <Download size={14} />{' '}{tr('С сервера')}
        </Button>
        <Button variant="ghost" onClick={() => setBoard(defaultBoard())} title={tr('Вернуть исходный набор блоков (на сервер не пишется до «Записать»)')}>
          <RotateCcw size={14} />{' '}{tr('Стандартный вид')}
        </Button>
        <Button variant="primary" onClick={() => void save()} disabled={busy || !!serverErr || est.tooTall} title={tr('Записать navigation.html и home.html (с бэкапом, откат — в журнале)')}>
          <Save size={14} />{' '}{tr('Записать на сервер')}
        </Button>
      </div>
      <div className="grid min-h-0 flex-1 grid-cols-[minmax(0,1fr)_minmax(0,0.9fr)] gap-3 p-3">
        <div className="min-h-0 space-y-3 overflow-y-auto pr-1">
          {serverErr && (
            <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">
              {trx('{0}. Конструктор правит два файла: {1} и {2}; они появляются, когда на сервере включён кастомный Alt+B (CustomCommunityBoard = True).', serverErr, NAV, HOME)}
            </div>
          )}
          {foreign && (
            <div className="rounded bg-amber-500/10 px-3 py-2 text-xs text-amber-200">
              {tr('На сервере сейчас другой дизайн Alt+B: в блоки он не разбирается, поэтому показан стандартный набор. «Записать на сервер» заменит navigation.html и home.html целиком; вернуть прежние можно в «Журнале».')}
            </div>
          )}
          {est.problems.length > 0 && (
            <div className="space-y-1 rounded bg-amber-500/10 px-3 py-2 text-xs text-amber-200">
              {est.problems.map((p) => (
                <div key={p} className="flex gap-1.5">
                  <TriangleAlert size={13} className="mt-0.5 shrink-0" />
                  {p}
                </div>
              ))}
            </div>
          )}
          <Section title={tr('Шапка и цвета')}>
            <div className="flex flex-wrap gap-3">
              <Field label={tr('Название')} value={board.brand} onChange={(v) => upd((c) => void (c.brand = v))} w="w-36" />
              <Field label={tr('Подпись')} value={board.tagline} onChange={(v) => upd((c) => void (c.tagline = v))} w="w-44" />
            </div>
            <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px] text-ink-400">
              <span>{tr('Акцент')}{' '}<ColorField value={board.accent} onChange={(v) => upd((c) => void (c.accent = v))} /></span>
              <span>{tr('Верхняя полоса')}{' '}<ColorField value={board.bar} onChange={(v) => upd((c) => void (c.bar = v))} /></span>
              <span>{tr('Заголовок страницы')}{' '}<ColorField value={board.title} onChange={(v) => upd((c) => void (c.title = v))} /></span>
            </div>
          </Section>

          <Section
            title={tr('Меню слева ({0})', board.menu.length)}
            right={
              <Button title={tr('Добавить пункт в меню слева')} variant="ghost" onClick={() => upd((c) => void c.menu.push({ icon: 'icon.etc_crystal_ball_gold_i00', label: 'New', action: 'bypass _bbstop;home.html' }))}>
                <Plus size={14} />{' '}{tr('Пункт')}
              </Button>
            }
          >
            {board.menu.map((m: MenuItem, i) => (
              <div key={i} className={row}>
                <IconField value={m.icon} onChange={(v) => upd((c) => void (c.menu[i]!.icon = v))} />
                <Field value={m.label} onChange={(v) => upd((c) => void (c.menu[i]!.label = v))} w="w-28" placeholder={tr('Подпись')} />
                <ActionField value={m.action} onChange={(v) => upd((c) => void (c.menu[i]!.action = v))} />
                <Mini
                  onUp={i > 0 ? () => upd((c) => void (c.menu = move(c.menu, i, -1))) : undefined}
                  onDown={i < board.menu.length - 1 ? () => upd((c) => void (c.menu = move(c.menu, i, 1))) : undefined}
                  onDel={() => upd((c) => void c.menu.splice(i, 1))}
                />
              </div>
            ))}
          </Section>

          <Section
            title={tr('Быстрые кнопки (под меню)')}
            right={
              <Button title={tr('Добавить новый ряд кнопок')} variant="ghost" onClick={() => upd((c) => void c.quick.push([{ label: 'New', action: 'bypass _bbsheal;home' }]))}>
                <Plus size={14} />{' '}{tr('Ряд')}
              </Button>
            }
          >
            {board.quick.map((r: QuickButton[], ri) => (
              <div key={ri} className="space-y-1 rounded-md bg-ink-900/60 p-1.5">
                {r.map((q, qi) => (
                  <div key={qi} className="flex flex-wrap items-center gap-2">
                    <Field value={q.label} onChange={(v) => upd((c) => void (c.quick[ri]![qi]!.label = v))} w="w-24" placeholder={tr('Подпись')} />
                    <ActionField value={q.action} onChange={(v) => upd((c) => void (c.quick[ri]![qi]!.action = v))} />
                    <button
                      className="grid size-6 place-items-center rounded text-ink-400 hover:bg-ink-700 hover:text-red-300"
                      title={tr('Убрать кнопку')}
                      onClick={() => upd((c) => void (c.quick[ri]!.splice(qi, 1), c.quick[ri]!.length || c.quick.splice(ri, 1)))}
                    >
                      <Trash2 size={13} />
                    </button>
                  </div>
                ))}
                {r.length < 3 && (
                  <Button title={tr('Добавить кнопку в этот ряд: помещается не больше трёх')} variant="ghost" onClick={() => upd((c) => void c.quick[ri]!.push({ label: 'New', action: 'bypass _bbsheal;home' }))}>
                    <Plus size={14} />{' '}{trx('Кнопка в ряд ({0}/3)', r.length)}
                  </Button>
                )}
              </div>
            ))}
          </Section>

          <Section title={tr('Стартовая страница')}>
            <Field label={tr('Заголовок')} value={board.heroTitle} onChange={(v) => upd((c) => void (c.heroTitle = v))} w="w-72" />
            <Field label={tr('Текст')} value={board.heroText} onChange={(v) => upd((c) => void (c.heroText = v))} w="w-[28rem]" />
            <Field label={tr('Подвал')} value={board.footer} onChange={(v) => upd((c) => void (c.footer = v))} w="w-[28rem]" />
          </Section>

          <Section
            title={tr('Плитки рейтов')}
            right={
              <>
                <Button variant="ghost" onClick={() => void ratesFromServer()} title={tr('Подставить числа из Rates.ini (плитки с подписями EXP, SP, ADENA, DROP, SPOIL)')}>
                  <Download size={14} />{' '}{tr('Из Rates.ini')}
                </Button>
                <Button title={tr('Добавить плитку на главную страницу')} variant="ghost" onClick={() => upd((c) => void c.rates.push({ value: 'x1', label: 'NEW', color: c.accent }))}>
                  <Plus size={14} />{' '}{tr('Плитка')}
                </Button>
              </>
            }
          >
            {board.rates.map((r: Rate, i) => (
              <div key={i} className={row}>
                <Field value={r.value} onChange={(v) => upd((c) => void (c.rates[i]!.value = v))} w="w-20" placeholder="x55" />
                <Field value={r.label} onChange={(v) => upd((c) => void (c.rates[i]!.label = v))} w="w-24" placeholder="EXP" />
                <ColorField value={r.color} onChange={(v) => upd((c) => void (c.rates[i]!.color = v))} />
                <Mini
                  onUp={i > 0 ? () => upd((c) => void (c.rates = move(c.rates, i, -1))) : undefined}
                  onDown={i < board.rates.length - 1 ? () => upd((c) => void (c.rates = move(c.rates, i, 1))) : undefined}
                  onDel={() => upd((c) => void c.rates.splice(i, 1))}
                />
              </div>
            ))}
          </Section>

          <Section
            title={tr('Карточки ({0})', board.cards.length)}
            right={
              <Button title={tr('Добавить карточку на главную страницу')}
                variant="ghost"
                onClick={() =>
                  upd(
                    (c) =>
                      void c.cards.push({ icon: 'icon.etc_crystal_ball_gold_i00', title: 'New', text: 'Short description', button: 'Open', action: 'bypass _bbstop;home.html', color: 'E9C46A' }),
                  )
                }
              >
                <Plus size={14} />{' '}{tr('Карточка')}
              </Button>
            }
          >
            {board.cards.map((cd: Card, i) => (
              <div key={i} className="space-y-1.5 rounded-md bg-ink-900/60 p-1.5">
                <div className="flex flex-wrap items-center gap-2">
                  <IconField value={cd.icon} onChange={(v) => upd((c) => void (c.cards[i]!.icon = v))} />
                  <Field value={cd.title} onChange={(v) => upd((c) => void (c.cards[i]!.title = v))} w="w-32" placeholder={tr('Заголовок')} />
                  <Field value={cd.text} onChange={(v) => upd((c) => void (c.cards[i]!.text = v))} w="w-52" placeholder={tr('Описание')} />
                  <Mini
                    onUp={i > 0 ? () => upd((c) => void (c.cards = move(c.cards, i, -1))) : undefined}
                    onDown={i < board.cards.length - 1 ? () => upd((c) => void (c.cards = move(c.cards, i, 1))) : undefined}
                    onDel={() => upd((c) => void c.cards.splice(i, 1))}
                  />
                </div>
                <div className="flex flex-wrap items-center gap-2">
                  <Field value={cd.button} onChange={(v) => upd((c) => void (c.cards[i]!.button = v))} w="w-20" placeholder={tr('Кнопка')} />
                  <ActionField value={cd.action} onChange={(v) => upd((c) => void (c.cards[i]!.action = v))} />
                  <ColorField value={cd.color} onChange={(v) => upd((c) => void (c.cards[i]!.color = v))} />
                </div>
              </div>
            ))}
          </Section>

          <Section
            title={tr('Подсказка внизу')}
            right={
              <label className="flex items-center gap-1.5 text-xs text-ink-300">
                <input type="checkbox" checked={board.tipOn} onChange={(e) => upd((c) => void (c.tipOn = e.target.checked))} />{' '}{tr('показывать')}
              </label>
            }
          >
            {board.tipOn && (
              <div className={row}>
                <IconField value={board.tipIcon} onChange={(v) => upd((c) => void (c.tipIcon = v))} />
                <Field value={board.tipLabel} onChange={(v) => upd((c) => void (c.tipLabel = v))} w="w-20" />
                <Field value={board.tipText} onChange={(v) => upd((c) => void (c.tipText = v))} w="w-[26rem]" />
              </div>
            )}
          </Section>
          <p className="pb-6 text-[11px] leading-relaxed text-ink-500">
            {tr('Конструктор пишет только navigation.html и home.html. Остальные страницы (магазин, телепорт, баффер) правятся в разделе «HTML», а их кнопки здесь — просто действия. В игре после записи: GM-команда //reload html. Текст — по-английски: клиент HF английский, кириллица в Alt+B не проверена. Блок «Рейты» — обычный текст, он не обновляется сам при смене Rates.ini: нажмите «Из Rates.ini».')}
          </p>
        </div>
        <div className="flex min-h-0 flex-col gap-2">
          <div className="flex items-center gap-2 text-xs text-ink-400">
            <span>{tr('Предпросмотр')}</span>
            {(['page', 'menu'] as const).map((v) => (
              <button title={tr('Что показать в предпросмотре')} key={v} onClick={() => setView(v)} className={`rounded px-2 py-0.5 ${view === v ? 'bg-ink-700 text-gold-300' : 'hover:text-ink-100'}`}>
                {v === 'page' ? tr('Страница целиком') : tr('Только меню')}
              </button>
            ))}
            <span className="flex-1" />
            <span className="tabular-nums">
              {trx('меню ≈ {0}px · страница ≈ {1}px из 480', est.navHeight, est.homeHeight)}
            </span>
          </div>
          <div ref={setPane} className="min-h-0 flex-1 overflow-auto rounded-lg bg-ink-950 ring-1 ring-ink-700">
            {/* key: Chrome can lose a new srcdoc while the previous one is still loading */}
            {zoom > 0 && <iframe key={srcdoc} title="Alt+B" sandbox="allow-scripts" srcDoc={srcdoc} className="h-[560px] w-full border-0 bg-ink-950" />}
          </div>
          <p className="text-[11px] text-ink-500">{tr('Предпросмотр приблизительный: шрифты и оттенки в клиенте чуть другие, раскладка и размеры — по исходнику.')}</p>
        </div>
      </div>
    </div>
  )
}
