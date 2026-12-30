// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useRef, useState } from 'react'
import { ArrowLeft, ArrowRight, CircleHelp, Columns2, Home, PanelLeft, Pin, Plus, X } from 'lucide-react'
import { tr } from '../i18n'
import { focused, isHome, tabOf, type Tab } from './model'
import { ModuleIcon, moduleLabel } from './modules'
import { useNav } from './nav'
import { Menu, type MenuItem } from './Overlays'

const btn = 'grid size-7 shrink-0 place-items-center rounded-md text-ink-200 hover:bg-ink-700 hover:text-ink-100 disabled:text-ink-500 disabled:hover:bg-transparent'

export function TabBar(props: { help: boolean; helpNew: boolean; onHelp: () => void; onFind: () => void; canFold: boolean; folded: boolean }) {
  const { state, dispatch, close, open } = useNav()
  const [menu, setMenu] = useState<{ x: number; y: number; items: (MenuItem | null)[] } | null>(null)
  const [drag, setDrag] = useState<{ id: number; over: number } | null>(null)
  const strip = useRef<HTMLDivElement>(null)
  const cur = focused(state)
  const tab = tabOf(state, cur)
  const back = state.hist[state.at - (state.main === 0 ? 0 : 1)]
  const backTo = state.main === 0 ? state.at : state.at - 1
  const fwd = state.hist[state.at + 1]

  useEffect(() => {
    strip.current?.querySelector(`[data-tab="${cur}"]`)?.scrollIntoView({ block: 'nearest', inline: 'nearest' })
  }, [cur, state.tabs.length])

  const history = (dir: -1 | 1): MenuItem[] => {
    const out: MenuItem[] = []
    for (let i = dir < 0 ? backTo : state.at + 1; i >= 0 && i < state.hist.length && out.length < 15; i += dir) {
      const h = state.hist[i]
      if (h) out.push({ label: h.title, keys: moduleLabel(h.place.mod), icon: <ModuleIcon id={h.place.mod} />, run: () => dispatch({ type: 'go', to: i }) })
    }
    return out
  }
  const tabMenu = (t: Tab): (MenuItem | null)[] => {
    const i = state.tabs.findIndex((x) => x.id === t.id)
    const others = state.tabs.filter((x) => x.id !== t.id && !x.pinned).map((x) => x.id)
    const right = state.tabs.slice(i + 1).filter((x) => !x.pinned).map((x) => x.id)
    return [
      { label: tr('Закрыть'), keys: 'Ctrl+W', run: () => close([t.id]) },
      { label: tr('Закрыть остальные'), disabled: others.length === 0, run: () => close(others) },
      { label: tr('Закрыть те, что справа'), disabled: right.length === 0, run: () => close(right) },
      null,
      { label: t.pinned ? tr('Открепить') : tr('Закрепить'), run: () => dispatch({ type: 'pin', id: t.id }) },
      { label: tr('Показать рядом'), disabled: state.main === t.id && !state.side, run: () => open(t.place, 'side') },
      null,
      { label: tr('Вернуть закрытую'), keys: 'Ctrl+Shift+T', disabled: state.closed.length === 0, run: () => dispatch({ type: 'reopen' }) },
    ]
  }

  return (
    <div className="flex h-10 shrink-0 items-center gap-1 border-b border-ink-700 bg-ink-900 px-1.5" role="tablist">
      <button
        className={btn}
        disabled={!back}
        onClick={() => dispatch({ type: 'go', to: backTo })}
        onContextMenu={(e) => {
          e.preventDefault()
          setMenu({ x: e.clientX, y: e.clientY, items: history(-1) })
        }}
        title={back ? tr('Назад: {0} (Alt+←)\nПравая кнопка — весь путь', back.title) : tr('Назад (Alt+←)')}
      >
        <ArrowLeft size={16} />
      </button>
      {back && (
        <button onClick={() => dispatch({ type: 'go', to: backTo })} className="hidden max-w-[130px] truncate rounded px-1 text-[12px] text-ink-300 hover:text-gold-300 lg:block">
          {back.title}
        </button>
      )}
      <button
        className={btn}
        disabled={!fwd}
        onClick={() => dispatch({ type: 'go', to: state.at + 1 })}
        onContextMenu={(e) => {
          e.preventDefault()
          setMenu({ x: e.clientX, y: e.clientY, items: history(1) })
        }}
        title={fwd ? tr('Вперёд: {0} (Alt+→)', fwd.title) : tr('Вперёд (Alt+→)')}
      >
        <ArrowRight size={16} />
      </button>
      <button className={`${btn} ${state.main === 0 ? 'text-gold-300' : ''}`} onClick={() => dispatch({ type: 'start' })} title={tr('Начало: все разделы с описанием')}>
        <Home size={15} />
      </button>
      <div className="mx-0.5 h-5 w-px bg-ink-600" />

      <div
        ref={strip}
        className="tab-strip flex h-full min-w-0 flex-1 items-end gap-0.5 overflow-x-auto overflow-y-hidden pt-1.5"
        onWheel={(e) => {
          if (strip.current && e.deltaY) strip.current.scrollLeft += e.deltaY
        }}
        onDragOver={(e) => drag && e.preventDefault()}
        onDrop={() => {
          if (drag) dispatch({ type: 'move', id: drag.id, before: drag.over })
          setDrag(null)
        }}
      >
        {state.tabs.map((t) => {
          const active = t.id === cur
          const shown = active || (state.main !== 0 && (t.id === state.main || t.id === state.side))
          return (
            <div
              key={t.id}
              data-tab={t.id}
              role="tab"
              aria-selected={active}
              draggable
              onDragStart={(e) => {
                e.dataTransfer.effectAllowed = 'move'
                setDrag({ id: t.id, over: t.id })
              }}
              onDragEnd={() => setDrag(null)}
              onDragOver={(e) => {
                if (!drag) return
                e.preventDefault()
                const r = e.currentTarget.getBoundingClientRect()
                const next = e.clientX < r.left + r.width / 2 ? t.id : (state.tabs[state.tabs.findIndex((x) => x.id === t.id) + 1]?.id ?? 0)
                if (next !== drag.over) setDrag({ ...drag, over: next })
              }}
              onMouseDown={(e) => {
                if (e.button === 1) e.preventDefault()
                if (e.button === 0 && !(e.target as Element).closest('button')) dispatch({ type: 'focus', id: t.id })
              }}
              onAuxClick={(e) => e.button === 1 && close([t.id])}
              onContextMenu={(e) => {
                e.preventDefault()
                setMenu({ x: e.clientX, y: e.clientY, items: tabMenu(t) })
              }}
              title={[isHome(t.place) ? moduleLabel(t.place.mod) : `${moduleLabel(t.place.mod)} · ${t.title}`, t.dirty ? tr('Есть несохранённые правки') : ''].filter(Boolean).join('\n')}
              className={`group flex h-full max-w-[200px] min-w-[84px] shrink-0 cursor-default items-center gap-1.5 rounded-t-md border-t-2 pr-1 pl-2 text-[12.5px] ${
                active ? 'border-gold-500 bg-ink-950 text-ink-100' : shown ? 'border-ink-500 bg-ink-850 text-ink-100' : 'border-transparent text-ink-300 hover:bg-ink-800 hover:text-ink-100'
              } ${drag && drag.over === t.id && drag.id !== t.id ? 'shadow-[inset_2px_0_0_var(--color-gold-400)]' : ''}`}
            >
              <span className={active ? 'text-gold-300' : ''}>
                <ModuleIcon id={t.place.mod} />
              </span>
              <span className="min-w-0 flex-1 truncate">{t.title}</span>
              {t.pinned ? (
                <button className="grid size-5 place-items-center rounded text-ink-300 hover:bg-ink-600" onClick={() => dispatch({ type: 'pin', id: t.id })} title={tr('Открепить')}>
                  <Pin size={11} />
                </button>
              ) : (
                <button
                  className={`relative grid size-5 place-items-center rounded text-ink-300 hover:bg-ink-600 hover:text-ink-100 ${active || t.dirty ? '' : 'opacity-0 group-hover:opacity-100'}`}
                  onClick={() => close([t.id])}
                  title={tr('Закрыть (Ctrl+W)')}
                >
                  {t.dirty && <span className="absolute size-2 rounded-full bg-gold-400 group-hover:hidden" />}
                  <X size={12} className={t.dirty ? 'hidden group-hover:block' : ''} />
                </button>
              )}
            </div>
          )
        })}
        <button className={`${btn} mb-1 ml-0.5`} onClick={props.onFind} title={tr('Найти и открыть (Ctrl+K)')}>
          <Plus size={15} />
        </button>
      </div>

      <button className={`${btn} ${props.folded && props.canFold ? 'text-gold-300' : ''}`} disabled={!tab || !props.canFold} onClick={() => dispatch({ type: 'fold', id: cur, on: !props.folded })} title={props.folded ? tr('Показать список слева (Ctrl+B)') : tr('Свернуть список слева (Ctrl+B)')}>
        <PanelLeft size={16} />
      </button>
      <button className={`${btn} ${state.side ? 'text-gold-300' : ''}`} disabled={state.tabs.length < 2 || !state.main} onClick={() => dispatch({ type: 'split' })} title={state.side ? tr('Убрать вторую вкладку (Ctrl+\\)') : tr('Две вкладки рядом (Ctrl+\\)')}>
        <Columns2 size={16} />
      </button>
      <button className={`${btn} relative ${props.help ? 'text-gold-300' : ''}`} onClick={props.onHelp} title={tr('Что можно сделать в этом разделе (F1)')}>
        <CircleHelp size={16} />
        {props.helpNew && !props.help && <span className="absolute top-1 right-1 size-1.5 rounded-full bg-gold-400" />}
      </button>
      {menu && <Menu key={`${menu.x},${menu.y}`} {...menu} onClose={() => setMenu(null)} />}
    </div>
  )
}
