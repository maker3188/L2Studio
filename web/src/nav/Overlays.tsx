// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import { TexIcon } from '../TexIcon'
import { tr } from '../i18n'
import { describe, placeOf, type Brief } from './refs'
import { ModuleIcon } from './modules'
import { useNav, useStored } from './nav'
import type { Place } from './model'

export const TIPS_KEY = 'l2studio.tips'
export const PEEK_KEY = 'l2studio.peek'

/** Keeps a floating box inside the window: under the anchor, or above it when there is no room. */
function useFit(at: { x: number; top: number; bottom: number } | null, dep: unknown) {
  const box = useRef<HTMLDivElement>(null)
  const [pos, setPos] = useState<{ left: number; top: number } | null>(null)
  useLayoutEffect(() => {
    const el = box.current
    if (!el || !at) return setPos(null)
    const w = el.offsetWidth
    const h = el.offsetHeight
    const left = Math.max(6, Math.min(at.x, window.innerWidth - w - 6))
    const top = at.bottom + 6 + h > window.innerHeight - 6 && at.top - h - 6 > 6 ? at.top - h - 6 : Math.max(6, Math.min(at.bottom + 6, window.innerHeight - h - 6))
    setPos({ left, top })
  }, [at, dep])
  return { box, style: pos ? pos : { left: -9999, top: 0 } }
}

type Anchor = { x: number; top: number; bottom: number }

/**
 * One layer for all hints of the studio. Any element with a title gets a calm tooltip in the studio's own style;
 * an element with data-ref (a link to an NPC, item, skill or quest) gets a small card of that thing.
 */
export function Hints() {
  const [tips] = useStored(TIPS_KEY, true)
  const [peek] = useStored(PEEK_KEY, true)
  const [tip, setTip] = useState<{ text: string; at: Anchor } | null>(null)
  const [card, setCard] = useState<{ brief: Brief; at: Anchor } | null>(null)
  const on = useRef({ tips, peek })
  on.current = { tips, peek }

  useEffect(() => {
    let el: Element | null = null
    let taken: { el: Element; title: string } | null = null
    let timer = 0
    let shownAt = 0
    const hide = () => {
      window.clearTimeout(timer)
      if (taken) {
        // give the title back, unless the view has set a new one meanwhile
        if (!taken.el.getAttribute('title')) taken.el.setAttribute('title', taken.title)
        taken = null
      }
      el = null
      setTip(null)
      setCard(null)
    }
    const over = (e: PointerEvent) => {
      if (e.buttons) return
      const t = e.target instanceof Element ? e.target : null
      const hit = t?.closest('[data-ref],[title]') ?? null
      // the title of `el` is taken away for now, so inside it only a hint of an inner element counts
      if (hit === el || (el?.contains(t) && !(hit && el.contains(hit)))) return
      if (tipVisible()) shownAt = Date.now()
      hide()
      if (!hit || hit.tagName === 'IFRAME') return
      el = hit
      const ref = hit.closest('[data-ref]')?.getAttribute('data-ref')
      const title = hit.getAttribute('title')
      // the browser's own tooltip is always replaced, also when hints are switched off
      if (title) {
        taken = { el: hit, title }
        hit.removeAttribute('title')
      }
      const r = hit.getBoundingClientRect()
      const at: Anchor = { x: Math.min(Math.max(r.left, e.clientX - 12), r.right), top: r.top, bottom: Math.min(r.bottom, r.top + 60) }
      const place = ref && on.current.peek ? placeOf(ref) : null
      const warm = Date.now() - shownAt < 400
      const mine = hit
      if (place)
        timer = window.setTimeout(() => {
          void describe(place).then((b) => {
            if (el === mine && b) setCard({ brief: b, at })
            else if (el === mine && title && on.current.tips) setTip({ text: title, at })
          })
        }, 420)
      else if (title && on.current.tips)
        timer = window.setTimeout(() => {
          visible = true
          setTip({ text: title, at })
        }, warm ? 60 : 450)
    }
    let visible = false
    const tipVisible = () => {
      const v = visible
      visible = false
      return v
    }
    const key = (e: KeyboardEvent) => {
      if (e.key !== 'Control' && e.key !== 'Alt' && e.key !== 'Shift') hide()
    }
    document.addEventListener('pointerover', over, true)
    document.addEventListener('pointerdown', hide, true)
    document.addEventListener('wheel', hide, { capture: true, passive: true })
    document.addEventListener('keydown', key, true)
    document.documentElement.addEventListener('pointerleave', hide)
    return () => {
      hide()
      document.removeEventListener('pointerover', over, true)
      document.removeEventListener('pointerdown', hide, true)
      document.removeEventListener('wheel', hide, { capture: true })
      document.removeEventListener('keydown', key, true)
      document.documentElement.removeEventListener('pointerleave', hide)
    }
  }, [])

  const a = useFit(tip?.at ?? null, tip?.text)
  const b = useFit(card?.at ?? null, card?.brief)
  return (
    <>
      {tip && (
        <div ref={a.box} style={a.style} role="tooltip" className="anim-tip pointer-events-none fixed z-[70] max-w-[360px] rounded-md bg-ink-700 px-2.5 py-1.5 text-[12px] leading-snug whitespace-pre-line text-ink-100 shadow-xl ring-1 ring-ink-500">
          {tip.text}
        </div>
      )}
      {card && (
        <div ref={b.box} style={b.style} role="tooltip" className="anim-tip pointer-events-none fixed z-[70] w-[300px] rounded-lg bg-ink-800 p-3 shadow-2xl ring-1 ring-ink-500">
          <PeekCard b={card.brief} />
        </div>
      )}
    </>
  )
}

function PeekCard({ b }: { b: Brief }) {
  return (
    <>
      <div className="flex items-center gap-2.5">
        {b.icon ? (
          <TexIcon refName={b.icon} size={32} />
        ) : (
          <span className="grid size-8 shrink-0 place-items-center rounded-md bg-ink-700 text-gold-300">
            <ModuleIcon id={b.kind} size={16} />
          </span>
        )}
        <div className="min-w-0">
          <div className="truncate text-[13px] font-semibold text-ink-100">{b.title}</div>
          <div className="truncate text-[11px] text-ink-300">{b.sub}</div>
        </div>
      </div>
      {b.facts.length > 0 && (
        <div className="mt-2 grid grid-cols-[auto_1fr] gap-x-3 gap-y-0.5 text-[12px]">
          {b.facts.map(([k, v]) => (
            <div key={k} className="contents">
              <span className="text-ink-300">{k}</span>
              <span className="truncate text-ink-100">{v}</span>
            </div>
          ))}
        </div>
      )}
      {b.text && <p className="mt-2 text-[11.5px] leading-snug text-ink-300">{b.text}</p>}
      <div className="mt-2 border-t border-ink-600 pt-1.5 text-[11px] text-ink-300">{tr('Щелчок — открыть · Ctrl — в фоне · Alt — рядом')}</div>
    </>
  )
}

// ------------------------------------------------------------------ menus

export interface MenuItem {
  label: string
  keys?: string
  icon?: ReactNode
  disabled?: boolean
  run: () => void
}

export function Menu({ x, y, items, onClose }: { x: number; y: number; items: (MenuItem | null)[]; onClose: () => void }) {
  const [at] = useState({ x, top: y, bottom: y - 4 })
  const { box, style } = useFit(at, items.length)
  useEffect(() => {
    const down = (e: PointerEvent) => !box.current?.contains(e.target as Node) && onClose()
    const key = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.stopPropagation()
        onClose()
      }
    }
    window.addEventListener('pointerdown', down, true)
    window.addEventListener('keydown', key, true)
    window.addEventListener('blur', onClose)
    return () => {
      window.removeEventListener('pointerdown', down, true)
      window.removeEventListener('keydown', key, true)
      window.removeEventListener('blur', onClose)
    }
  }, [onClose, box])
  return (
    <div ref={box} style={style} role="menu" className="anim-tip fixed z-[60] max-h-[70vh] max-w-[340px] min-w-[210px] overflow-y-auto rounded-lg bg-ink-800 py-1 shadow-2xl ring-1 ring-ink-500">
      {items.map((m, i) =>
        m ? (
          <button
            key={i}
            role="menuitem"
            disabled={m.disabled}
            onClick={() => {
              onClose()
              m.run()
            }}
            className="flex w-full items-center gap-2 px-3 py-1.5 text-left text-[12.5px] text-ink-100 hover:bg-ink-600 disabled:text-ink-400 disabled:hover:bg-transparent"
          >
            {m.icon}
            <span className="min-w-0 flex-1 truncate">{m.label}</span>
            {m.keys && <span className="pl-4 text-[11px] text-ink-300">{m.keys}</span>}
          </button>
        ) : (
          <div key={i} className="my-1 border-t border-ink-600" />
        ),
      )}
    </div>
  )
}

/** Middle and right button on links. */
export function LinkMenu({ onCopied }: { onCopied: (text: string) => void }) {
  const { open } = useNav()
  const [menu, setMenu] = useState<{ x: number; y: number; place: Place; id: string } | null>(null)
  useEffect(() => {
    const at = (e: Event) => {
      const r = e.target instanceof Element ? e.target.closest('[data-ref]')?.getAttribute('data-ref') : null
      const place = r ? placeOf(r) : null
      return r && place ? { place, id: r.slice(r.indexOf(':') + 1).split('@')[0] ?? '' } : null
    }
    const down = (e: MouseEvent) => {
      if (e.button === 1 && at(e)) e.preventDefault() // no autoscroll
    }
    const aux = (e: MouseEvent) => {
      const l = e.button === 1 ? at(e) : null
      if (l) {
        e.preventDefault()
        open(l.place, 'bg')
      }
    }
    const ctx = (e: MouseEvent) => {
      const l = at(e)
      if (l) {
        e.preventDefault()
        setMenu({ x: e.clientX, y: e.clientY, ...l })
      }
    }
    document.addEventListener('mousedown', down)
    document.addEventListener('auxclick', aux)
    document.addEventListener('contextmenu', ctx)
    return () => {
      document.removeEventListener('mousedown', down)
      document.removeEventListener('auxclick', aux)
      document.removeEventListener('contextmenu', ctx)
    }
  }, [open])
  if (!menu) return null
  return (
    <Menu
      key={`${menu.x},${menu.y}`}
      x={menu.x}
      y={menu.y}
      onClose={() => setMenu(null)}
      items={[
        { label: tr('Открыть'), run: () => open(menu.place, 'here') },
        { label: tr('Открыть в фоне'), keys: 'Ctrl', run: () => open(menu.place, 'bg') },
        { label: tr('Открыть рядом'), keys: 'Alt', run: () => open(menu.place, 'side') },
        null,
        { label: tr('Копировать: {0}', menu.id), run: () => void navigator.clipboard.writeText(menu.id).then(() => onCopied(menu.id)) },
      ]}
    />
  )
}
