// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { Component, useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { Boxes, GraduationCap, Loader2, Search, Undo2 } from 'lucide-react'
import { api, ApiError, type DatFile, type Status, type TexHit } from './api'
import { Button, Kbd, ToastProvider, useToast } from './ui'
import { TexturesView } from './textures/TexturesView'
import { LanguageSwitch } from './LanguageSwitch'
import { HistoryView } from './HistoryView'
import { PacksView } from './PacksView'
import { LearnView } from './LearnView'
import { UpdatesView } from './UpdatesView'
import { SpawnsView } from './SpawnsView'
import { RaidView } from './RaidView'
import { BoardView } from './altb/BoardView'
import { ZonesView } from './ZonesView'
import { QuestsView } from './QuestsView'
import { SettingsView } from './SettingsView'
import { ProjectSwitcher } from './ProjectSwitcher'
import { CommandPalette, type NavCommand } from './CommandPalette'
import { DatView } from './dat/DatView'
import { ItemsView } from './items/ItemsView'
import { CheckView } from './items/CheckView'
import { NpcsView } from './npcs/NpcsView'
import { SkillsView } from './skills/SkillsView'
import { HtmlView } from './html/HtmlView'
import { CfgView } from './cfg/CfgView'
import { ShopsView } from './shops/ShopsView'
import { ServerView } from './server/ServerView'
import { DbView } from './server/DbView'
import { LabView } from './sim/LabView'
import { ArmorSetsView } from './items/ArmorSetsView'
import { RecipesView } from './items/RecipesView'
import { ClassesView } from './items/ClassesView'
import { MapView } from './map/MapView'
import { AiView } from './ai/AiView'
import { LOCALE, tr, trx } from './i18n'
import { focused, isHome, tabOf, type ModuleId, type Place, type Tab } from './nav/model'
import { MODULES, ModuleIcon, moduleLabel, SIDEBAR } from './nav/modules'
import { NavProvider, TabProvider, useNav, useStored } from './nav/nav'
import { forgetBriefs } from './nav/refs'
import { Hints, LinkMenu } from './nav/Overlays'
import { TabBar } from './nav/TabBar'
import { HelpPanel, StartPage } from './nav/Help'
import { GUIDE } from './nav/guide'

export function App() {
  return (
    <ToastProvider>
      <Root />
    </ToastProvider>
  )
}

const confirmClose = (titles: string[]) => window.confirm(tr('Есть несохранённые правки: {0}.\n\nЗакрыть и потерять их?', titles.join(', ')))

/** Open tabs are remembered for each project, so the project comes first. */
function Root() {
  const [project, setProject] = useState<string | null>(null)
  useEffect(() => {
    api
      .ping()
      .then((p) => setProject(p.project || 'main'))
      .catch(() => setProject('main'))
  }, [])
  if (project === null) return null
  return (
    <NavProvider project={project} confirmClose={confirmClose}>
      <Shell />
      <Hints />
    </NavProvider>
  )
}

/** Sections with a list on the left that can be folded when something is open. */
const FOLDS: ReadonlySet<ModuleId> = new Set<ModuleId>(['items', 'npc', 'skills', 'quests', 'html', 'shops', 'cfg', 'sets', 'recipes', 'classes', 'dat', 'textures', 'check'])
/** Work of these goes on in the background: they are never put to sleep. */
const AWAKE: ReadonlySet<ModuleId> = new Set<ModuleId>(['ai', 'server', 'db', 'lab', 'packs', 'dat', 'map', 'altb', 'learn', 'updates'])
const MAX_LIVE = 14
/** A pane narrower than this has no room for a list and a card at once. */
const NARROW = 860

interface Shared {
  status: Status | null
  indexVersion: number
  historyToken: number
  undo: (id: number) => Promise<boolean>
  changed: () => void
  indexChanged: () => void
  setDatFiles: (f: DatFile[]) => void
}

function Shell() {
  const toast = useToast()
  const nav = useNav()
  const { state, dispatch, open, close } = nav
  const [status, setStatus] = useState<Status | null>(null)
  const [offline, setOffline] = useState(false)
  const [palette, setPalette] = useState(false)
  const [help, setHelp] = useStored('l2studio.help', false)
  const [historyToken, setHistoryToken] = useState(0)
  const [indexVersion, setIndexVersion] = useState(0)
  const [datFiles, setDatFiles] = useState<DatFile[]>([])
  const [ratio, setRatio] = useState(0.5)
  const box = useRef<HTMLDivElement>(null)
  const cur = tabOf(state, focused(state))
  const [boxW, setBoxW] = useState(0)
  useEffect(() => {
    const el = box.current
    if (!el) return
    const o = new ResizeObserver(() => setBoxW(el.clientWidth))
    o.observe(el)
    return () => o.disconnect()
  }, [])
  /** The list on the left of a card gives way in a narrow pane, unless the user has decided otherwise. */
  const folded = (t: Tab) => {
    if (!FOLDS.has(t.place.mod) || isHome(t.place)) return false
    const w = !state.side ? boxW : t.id === state.side ? boxW * (1 - ratio) : boxW * ratio
    return t.fold ?? (w > 0 && w < NARROW)
  }
  const mod = cur?.place.mod ?? null

  // first run / paths not found: open Settings (the setup wizard)
  useEffect(() => {
    api
      .config()
      .then((c) => {
        if (c.firstRun || !c.ready) dispatch({ type: 'section', mod: 'settings', title: moduleLabel('settings') })
      })
      .catch(() => {})
  }, [dispatch])
  useEffect(() => {
    api
      .datFiles()
      .then((r) => setDatFiles(r.files))
      .catch(() => {})
  }, [])

  // status polling
  useEffect(() => {
    let alive = true
    let lastDone = -1
    const tick = () =>
      api
        .status()
        .then((s) => {
          if (!alive) return
          setStatus(s)
          setOffline(false)
          if (s.index.done !== lastDone) {
            lastDone = s.index.done
            setIndexVersion((v) => v + 1)
          }
        })
        .catch(() => alive && setOffline(true))
    void tick()
    const h = window.setInterval(tick, 2000)
    return () => {
      alive = false
      window.clearInterval(h)
    }
  }, [])

  const rev = status ? `${status.changes}:${status.last?.id ?? 0}:${status.last?.undone ? 1 : 0}` : ''
  useEffect(() => forgetBriefs(), [rev])

  // ---- which tabs are alive. A tab starts when it is first shown and keeps its state while it is open;
  // the ones not looked at for long are put to sleep and come back at the same place.
  const live = useRef(new Set<number>())
  for (const id of [state.main, state.side]) if (id) live.current.add(id)
  const alive = state.tabs.filter((t) => live.current.has(t.id))
  if (alive.length > MAX_LIVE)
    for (const t of alive.filter((x) => !x.dirty && !AWAKE.has(x.place.mod) && x.id !== state.main && x.id !== state.side).sort((a, b) => a.used - b.used).slice(0, alive.length - MAX_LIVE)) live.current.delete(t.id)
  // by id, not by the order of the tabs: moving a tab must not move its page in the document (frames would reload, scrolling would be lost)
  const pages = state.tabs.filter((t) => live.current.has(t.id)).sort((a, b) => a.id - b.id)

  // ---- help: a dot on the button until the help of the section was seen once
  const [seen, setSeen] = useState<string[]>(() => (localStorage.getItem('l2studio.helpSeen') ?? '').split(','))
  const helpKey = mod ?? 'start'
  useEffect(() => {
    if (!help || seen.includes(helpKey)) return
    const next = [...seen, helpKey]
    setSeen(next)
    localStorage.setItem('l2studio.helpSeen', next.join(','))
  }, [help, helpKey, seen])

  // ---- keys. By key code, so they work with any keyboard layout
  const cycle = useRef<{ ids: number[]; at: number } | null>(null)
  const live2 = useRef({ state, help, folded })
  live2.current = { state, help, folded }
  useEffect(() => {
    const go = (d: -1 | 1) => {
      const s = live2.current.state
      dispatch({ type: 'go', to: s.main === 0 && d < 0 ? s.at : s.at + d })
    }
    const onKey = (e: KeyboardEvent) => {
      const s = live2.current.state
      const ctrl = e.ctrlKey || e.metaKey
      const act = (f: () => void) => {
        e.preventDefault()
        e.stopPropagation()
        f()
      }
      if (e.code === 'F1') return act(() => setHelp(!live2.current.help))
      if (e.altKey && !ctrl && e.code === 'ArrowLeft') return act(() => go(-1))
      if (e.altKey && !ctrl && e.code === 'ArrowRight') return act(() => go(1))
      if (!ctrl || e.altKey) return
      if (e.code === 'KeyK' || e.code === 'KeyP') return act(() => setPalette((p) => !p))
      if (e.code === 'KeyW') return act(() => focused(s) && close([focused(s)]))
      if (e.code === 'KeyT' && e.shiftKey) return act(() => dispatch({ type: 'reopen' }))
      if (e.code === 'KeyT') return act(() => setPalette(true))
      if (e.code === 'KeyB') 
        return act(() => {
          const t = tabOf(s, focused(s))
          if (t) dispatch({ type: 'fold', id: t.id, on: !live2.current.folded(t) })
        })
      if (e.code === 'Backslash') return act(() => dispatch({ type: 'split' }))
      if (e.code === 'Tab')
        return act(() => {
          // like in code editors: while Ctrl is held, Tab walks through the tabs from the most recent one
          cycle.current ??= { ids: [...s.tabs].sort((a, b) => b.used - a.used).map((t) => t.id), at: s.main ? 0 : -1 }
          const c = cycle.current
          if (c.ids.length === 0) return
          c.at = (c.at + (e.shiftKey ? -1 : 1) + c.ids.length) % c.ids.length
          dispatch({ type: 'focus', id: c.ids[c.at] ?? 0 })
        })
      const n = /^Digit([1-9])$/.exec(e.code)
      if (n) {
        const t = n[1] === '9' ? s.tabs[s.tabs.length - 1] : s.tabs[Number(n[1]) - 1]
        if (t) act(() => dispatch({ type: 'focus', id: t.id }))
      }
    }
    const onUp = (e: KeyboardEvent) => {
      if (e.key === 'Control' || e.key === 'Meta') cycle.current = null
    }
    // side buttons of the mouse
    const onMouse = (e: MouseEvent) => {
      if (e.button !== 3 && e.button !== 4) return
      e.preventDefault()
      if (e.type === 'mouseup') go(e.button === 3 ? -1 : 1)
    }
    window.addEventListener('keydown', onKey, true)
    window.addEventListener('keyup', onUp, true)
    window.addEventListener('mousedown', onMouse, true)
    window.addEventListener('mouseup', onMouse, true)
    return () => {
      window.removeEventListener('keydown', onKey, true)
      window.removeEventListener('keyup', onUp, true)
      window.removeEventListener('mousedown', onMouse, true)
      window.removeEventListener('mouseup', onMouse, true)
    }
  }, [dispatch, close, setHelp])

  const undo = useCallback(
    async (id: number) => {
      try {
        const e = await api.undo(id)
        toast('ok', e.target)
        setHistoryToken((t) => t + 1)
        return true
      } catch (err) {
        toast('err', err instanceof ApiError ? err.message : String(err))
        return false
      }
    },
    [toast],
  )

  const section = useCallback((m: ModuleId) => dispatch({ type: 'section', mod: m, title: moduleLabel(m) }), [dispatch])
  const commands: NavCommand[] = useMemo(
    () => [
      ...MODULES.map((m) => ({ id: m.id, mod: m.id, label: m.label, hint: tr('раздел'), run: () => section(m.id) })),
      { id: 'buylists', mod: 'shops' as const, label: tr('Магазины NPC (buylists)'), hint: tr('раздел'), run: () => open({ mod: 'shops', kind: 'buylist' }) },
      ...datFiles
        .filter((f) => !f.unsupported)
        .map((f) => ({ id: `dat:${f.name}`, mod: 'dat' as const, label: `${f.title ?? f.name} — ${f.name}`, hint: 'DAT', run: () => open({ mod: 'dat', path: f.name }) })),
    ],
    [datFiles, open, section],
  )

  const shared: Shared = useMemo(
    () => ({
      status,
      indexVersion,
      historyToken,
      undo,
      changed: () => setHistoryToken((t) => t + 1),
      indexChanged: () => setIndexVersion((v) => v + 1),
      setDatFiles,
    }),
    [status, indexVersion, historyToken, undo],
  )

  const idx = status?.index
  const indexing = idx ? idx.running || idx.done < idx.total : false
  const place = (id: number) => {
    if (!state.side) return id === state.main ? { left: 0, width: '100%' } : null
    if (id === state.main) return { left: 0, width: `${ratio * 100}%` }
    if (id === state.side) return { left: `${ratio * 100}%`, width: `${(1 - ratio) * 100}%` }
    return null
  }

  return (
    <div className="flex h-full flex-col">
      <div className="flex min-h-0 flex-1">
        {/* sidebar */}
        <nav className="flex w-[200px] shrink-0 flex-col border-r border-ink-700 bg-ink-900">
          <div className="flex items-center gap-2.5 px-4 pt-4 pb-3">
            <div className="grid size-8 place-items-center rounded-lg bg-gradient-to-br from-gold-400 to-gold-600 text-sm font-black text-ink-950">L2</div>
            <div>
              <div className="text-[14px] leading-tight font-semibold text-ink-100">L2 Studio</div>
              <div className="text-[11px] text-ink-400">{tr('клиент + сервер')}</div>
            </div>
          </div>
          <ProjectSwitcher serverOnline={!!status?.loginOnline && !!status?.gameOnline} />
          <button
            onClick={() => setPalette(true)}
            title={tr('NPC, предметы, скиллы, квесты, файлы и разделы — одним полем')}
            className="mx-3 mb-3 flex h-8 items-center gap-2 rounded-md bg-ink-800 px-2.5 text-xs text-ink-300 ring-1 ring-ink-600 hover:text-ink-100"
          >
            <Search size={13} />
            <span className="flex-1 text-left">{tr('Поиск…')}</span>
            <Kbd>Ctrl K</Kbd>
          </button>
          <div className="flex-1 space-y-0.5 overflow-y-auto px-2">
            {SIDEBAR.map((m) => (
              <NavItem key={m.id} id={m.id} active={mod === m.id} tabs={state.tabs.filter((t) => t.place.mod === m.id).length} />
            ))}
          </div>
          <div className="space-y-0.5 border-t border-ink-700 p-2">
            <NavItem id="history" active={mod === 'history'} badge={status?.changes || undefined} />
            <NavItem id="settings" active={mod === 'settings'} />
          </div>
        </nav>

        {/* tabs */}
        <main className="flex min-w-0 flex-1 flex-col">
          <TabBar help={help} helpNew={!seen.includes(helpKey)} onHelp={() => setHelp(!help)} onFind={() => setPalette(true)} canFold={!!cur && FOLDS.has(cur.place.mod) && !isHome(cur.place)} folded={!!cur && folded(cur)} />
          <div className="flex min-h-0 flex-1">
            <div ref={box} className="relative min-w-0 flex-1 overflow-hidden">
              {state.main === 0 && <StartPage />}
              {pages.map((t) => {
                const at = state.main === 0 ? null : place(t.id)
                return (
                  <div
                    key={t.id}
                    data-page={t.id}
                    data-fold={folded(t) ? '' : undefined}
                    onPointerDownCapture={() => state.side && at && dispatch({ type: 'pane', pane: t.id === state.side ? 'side' : 'main' })}
                    className={`@container absolute inset-y-0 ${at ? '' : 'hidden'} ${state.side && at ? (t.id === cur?.id ? 'border-t border-gold-600' : 'border-t border-transparent') : ''}`}
                    style={at ?? undefined}
                  >
                    <TabProvider tab={t} rev={rev}>
                      <Guard key={t.id} title={t.title}>
                        <Page tab={t} shared={shared} />
                      </Guard>
                    </TabProvider>
                  </div>
                )
              })}
              {state.main !== 0 && state.side !== 0 && (
                <div
                  className="absolute inset-y-0 z-10 w-1.5 -translate-x-1/2 cursor-col-resize bg-ink-700 hover:bg-gold-600"
                  style={{ left: `${ratio * 100}%` }}
                  onPointerDown={(e) => e.currentTarget.setPointerCapture(e.pointerId)}
                  onPointerMove={(e) => {
                    const r = box.current?.getBoundingClientRect()
                    if (e.buttons && r) setRatio(Math.min(0.8, Math.max(0.2, (e.clientX - r.left) / r.width)))
                  }}
                  onDoubleClick={() => setRatio(0.5)}
                  title={tr('Потяните, чтобы изменить ширину. Двойной щелчок — поровну')}
                />
              )}
            </div>
            {help && <HelpPanel mod={mod} onClose={() => setHelp(false)} />}
          </div>
        </main>
      </div>

      {/* status bar */}
      <footer className="flex h-7 shrink-0 items-center gap-4 border-t border-ink-700 bg-ink-900 px-3 text-[11px] text-ink-400">
        {offline ? (
          <span className="text-red-300">{tr('● Нет связи с сервисом L2 Studio — запустите L2 Studio ещё раз')}</span>
        ) : (
          <>
            <Dot on={!status?.clientRunning} onText={tr('Клиент закрыт')} offText={tr('Клиент запущен — запись в файлы клиента заблокирована')} warn />
            <Dot on={!!status?.loginOnline && !!status?.gameOnline} onText={tr('Сервер онлайн')} offText={status?.loginOnline ? tr('Гейм-сервер офлайн') : tr('Сервер офлайн')} />
            {indexing && idx ? (
              <span className="flex items-center gap-1">
                <Loader2 size={11} className="animate-spin" />{' '}{trx('Индексация {0}/{1}', idx.done, idx.total)}
              </span>
            ) : idx ? (
              <span className="flex items-center gap-1">
                <Boxes size={11} /> {trx('{0} пакетов · {1} текстур', idx.total, idx.textures.toLocaleString(LOCALE))}
              </span>
            ) : null}
            {!!status?.clientUnread?.length && (
              <button className="flex items-center gap-1 text-gold-300 hover:text-gold-200" title={tr('Студия пока не понимает эти файлы клиента: {0}. Сервер можно править и без них', status.clientUnread.join(', '))} onClick={() => nav.open({ mod: 'learn' })}>
                <GraduationCap size={11} />{' '}{trx('Не прочитано файлов клиента: {0}', status.clientUnread.length)}
              </button>
            )}
          </>
        )}
        <span className="flex-1" />
        {status?.last && status.last.action !== 'undo' && !status.last.undone && (
          <button className="flex items-center gap-1 text-ink-300 hover:text-gold-300" onClick={() => void undo(status.last!.id)} title={tr('Вернуть файл к прежнему виду: {0}', status.last.file)}>
            <Undo2 size={11} />{' '}{trx('Отменить: {0}', status.last.target)}
          </button>
        )}
        <LanguageSwitch />
      </footer>

      <CommandPalette open={palette} onClose={() => setPalette(false)} commands={commands} />
      <LinkMenu onCopied={(t) => toast('ok', tr('Скопировано: {0}', t))} />
    </div>
  )
}

/** What is inside a tab. */
function Page({ tab, shared }: { tab: Tab; shared: Shared }) {
  const { open } = useNav()
  const { status, indexVersion, historyToken, undo, changed, indexChanged, setDatFiles } = shared
  // the view gets a new jump only when the navigation moved the tab, not after each click inside it
  const latest = useRef(tab.place)
  latest.current = tab.place
  const jump = useMemo(() => ({ ...latest.current, token: tab.token }), [tab.token])
  const go = useMemo(() => {
    const to = (p: Place) => open(p)
    return {
      item: (id: number) => to({ mod: 'items', id }),
      npc: (id: number) => to({ mod: 'npc', id }),
      skill: (id: number, level?: number) => to({ mod: 'skills', id, level }),
      html: (path: string) => to({ mod: 'html', path }),
      tex: (h: TexHit) => to({ mod: 'textures', path: h.pkg, name: h.name }),
      dat: (j: { file: string; q?: string }) => to({ mod: 'dat', path: j.file, q: j.q }),
      place: to,
    }
  }, [open])
  const both = useCallback(() => {
    changed()
    indexChanged()
  }, [changed, indexChanged])
  const client = !!status?.clientRunning

  switch (tab.place.mod) {
    case 'textures':
      return <TexturesView jump={jump} clientRunning={client} indexVersion={indexVersion} onUndo={undo} />
    case 'dat':
      return <DatView clientRunning={client} jump={jump} refreshToken={historyToken} onUndo={undo} onFilesChanged={setDatFiles} onOpenTexture={go.tex} />
    case 'items':
      return <ItemsView jump={jump} onOpenTexture={go.tex} onOpenDat={go.dat} onOpenNpc={go.npc} onOpenSkill={go.skill} onOpen={go.place} />
    case 'npc':
      return <NpcsView jump={jump} onOpenTexture={go.tex} onOpenDat={go.dat} onOpenItem={go.item} onOpenSkill={go.skill} onOpenHtml={go.html} onOpen={go.place} />
    case 'skills':
      return <SkillsView jump={jump} onOpenTexture={go.tex} onOpenDat={go.dat} onOpenItem={go.item} onOpenNpc={go.npc} onOpen={go.place} />
    case 'html':
      return <HtmlView jump={jump} onOpenNpc={go.npc} />
    case 'shops':
      return <ShopsView jump={jump} onOpenItem={go.item} onOpenNpc={go.npc} />
    case 'ai':
      return <AiView onOpen={(kind, id) => (kind === 'item' ? go.item(id) : kind === 'npc' ? go.npc(id) : go.skill(id))} onUndo={undo} onChanged={both} />
    case 'sets':
      return <ArmorSetsView jump={jump} onOpenItem={go.item} onOpenSkill={(id) => go.skill(id)} />
    case 'recipes':
      return <RecipesView jump={jump} onOpenItem={go.item} />
    case 'classes':
      return <ClassesView jump={jump} onOpenItem={go.item} onOpenSkill={go.skill} />
    case 'map':
      return <MapView jump={jump} onOpenNpc={go.npc} />
    case 'lab':
      return <LabView jump={jump} onOpenItem={go.item} onOpenNpc={go.npc} onOpen={go.place} />
    case 'cfg':
      return <CfgView jump={jump} />
    case 'server':
      return <ServerView onOpenHtml={go.html} />
    case 'db':
      return <DbView />
    case 'spawns':
      return <SpawnsView jump={jump} onOpenNpc={go.npc} onChanged={both} />
    case 'raid':
      return <RaidView jump={jump} onOpenNpc={go.npc} />
    case 'altb':
      return <BoardView />
    case 'quests':
      return <QuestsView jump={jump} onOpenNpc={go.npc} onOpenItem={go.item} onChanged={changed} />
    case 'zones':
      return <ZonesView onChanged={changed} />
    case 'learn':
      return <LearnView onOpenDat={(file, q) => go.dat({ file, q })} onChanged={both} />
    case 'updates':
      return <UpdatesView onChanged={both} />
    case 'packs':
      return <PacksView onChanged={both} />
    case 'check':
      return <CheckView jump={jump} onOpenItem={go.item} onOpenNpc={go.npc} onOpenSkill={go.skill} />
    case 'history':
      return <HistoryView refreshToken={historyToken} onUndo={undo} />
    case 'settings':
      return <SettingsView index={status?.index ?? null} onSaved={indexChanged} />
  }
}

/** A failure inside one tab leaves the others alone. */
class Guard extends Component<{ title: string; children: ReactNode }, { error: Error | null }> {
  override state = { error: null as Error | null }
  static getDerivedStateFromError(error: Error) {
    return { error }
  }
  override render() {
    if (!this.state.error) return this.props.children
    return (
      <div className="flex h-full flex-col items-center justify-center gap-3 p-8 text-center">
        <div className="text-sm font-medium text-ink-100">{tr('Вкладка «{0}» не открылась', this.props.title)}</div>
        <div className="max-w-lg font-mono text-xs text-red-300 select-text">{this.state.error.message}</div>
        <Button title={tr('Загрузить вкладку заново: остальные вкладки не пострадают')} onClick={() => this.setState({ error: null })}>{tr('Открыть заново')}</Button>
      </div>
    )
  }
}

function NavItem({ id, active, badge, tabs = 0 }: { id: ModuleId; active: boolean; badge?: number; tabs?: number }) {
  const { open, dispatch } = useNav()
  return (
    <button
      onClick={(e) => (e.ctrlKey || e.altKey ? open({ mod: id }, e.altKey ? 'side' : 'new') : dispatch({ type: 'section', mod: id, title: moduleLabel(id) }))}
      onMouseDown={(e) => e.button === 1 && e.preventDefault()}
      onAuxClick={(e) => e.button === 1 && open({ mod: id }, 'new')}
      title={`${GUIDE[id].what}\n${tr('Ctrl+щелчок — ещё одна вкладка этого раздела')}`}
      className={`flex h-9 w-full items-center gap-2.5 rounded-md px-2.5 text-[13px] transition-colors ${active ? 'bg-gold-900/70 text-gold-300' : 'text-ink-200 hover:bg-ink-800'}`}
    >
      <ModuleIcon id={id} size={18} />
      <span className="flex-1 truncate text-left">{moduleLabel(id)}</span>
      {tabs > 1 && <span className="text-[11px] text-ink-300">{tabs}</span>}
      {badge ? <span className="rounded bg-ink-700 px-1.5 text-[10px] text-ink-200">{badge}</span> : null}
    </button>
  )
}

function Dot({ on, onText, offText, warn }: { on: boolean; onText: string; offText: string; warn?: boolean }) {
  return (
    <span className={`flex items-center gap-1 ${on ? '' : warn ? 'text-amber-300' : ''}`}>
      <span className={`size-1.5 rounded-full ${on ? 'bg-emerald-400' : warn ? 'bg-amber-400' : 'bg-ink-500'}`} />
      {on ? onText : offText}
    </span>
  )
}
