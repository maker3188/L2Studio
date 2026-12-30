// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { createContext, useCallback, useContext, useState, type ReactNode } from 'react'
import { CheckCircle2, Info, TriangleAlert, X } from 'lucide-react'
import { tr } from './i18n'

type Variant = 'primary' | 'ghost' | 'danger' | 'subtle'

const variants: Record<Variant, string> = {
  primary: 'bg-gold-500 text-ink-950 hover:bg-gold-400 disabled:bg-ink-600 disabled:text-ink-400',
  ghost: 'text-ink-200 hover:bg-ink-700 hover:text-ink-100 disabled:text-ink-500',
  danger: 'bg-red-500/15 text-red-300 hover:bg-red-500/25 disabled:opacity-40',
  subtle: 'bg-ink-700 text-ink-100 hover:bg-ink-600 disabled:opacity-40',
}

export function Button(props: {
  children: ReactNode
  onClick?: () => void
  variant?: Variant
  disabled?: boolean
  title?: string
  className?: string
  type?: 'button' | 'submit'
  /** refOf(...): the button leads to an NPC, item, skill… */
  link?: { 'data-ref'?: string }
}) {
  const { children, onClick, variant = 'subtle', disabled, title, className = '', type = 'button', link } = props
  return (
    <button
      {...link}
      type={type}
      title={title}
      disabled={disabled}
      onClick={onClick}
      className={`inline-flex h-8 items-center gap-1.5 rounded-md px-3 text-[13px] font-medium transition-colors disabled:cursor-not-allowed ${variants[variant]} ${className}`}
    >
      {children}
    </button>
  )
}

export function Seg<T extends string>(props: {
  value: T
  options: { value: T; label: ReactNode; title?: string }[]
  onChange: (v: T) => void
}) {
  return (
    <div className="inline-flex max-w-full flex-wrap rounded-md bg-ink-800 p-0.5 ring-1 ring-ink-600">
      {props.options.map((o) => (
        <button
          key={o.value}
          title={o.title}
          onClick={() => props.onChange(o.value)}
          className={`h-6 whitespace-nowrap rounded px-2 text-xs transition-colors ${
            props.value === o.value ? 'bg-ink-600 text-gold-300' : 'text-ink-300 hover:text-ink-100'
          }`}
        >
          {o.label}
        </button>
      ))}
    </div>
  )
}

export function Badge({ children, tone = 'neutral' }: { children: ReactNode; tone?: 'neutral' | 'gold' | 'green' | 'red' | 'blue' }) {
  const t = {
    neutral: 'bg-ink-700 text-ink-200',
    gold: 'bg-gold-900 text-gold-300',
    green: 'bg-emerald-500/15 text-emerald-300',
    red: 'bg-red-500/15 text-red-300',
    blue: 'bg-sky-500/15 text-sky-300',
  }[tone]
  return <span className={`inline-flex items-center rounded px-1.5 py-px text-[11px] font-medium ${t}`}>{children}</span>
}

export function Kbd({ children }: { children: ReactNode }) {
  return (
    <kbd className="rounded border border-ink-500 bg-ink-800 px-1 font-mono text-[10px] text-ink-300">{children}</kbd>
  )
}

export function Empty({ icon, title, children }: { icon: ReactNode; title: string; children?: ReactNode }) {
  return (
    <div className="flex h-full flex-col items-center justify-center gap-3 p-8 text-center">
      <div className="text-ink-500">{icon}</div>
      <div className="text-sm font-medium text-ink-200">{title}</div>
      {children && <div className="max-w-sm text-xs leading-relaxed text-ink-400">{children}</div>}
    </div>
  )
}

export function formatBadgeTone(format: string): 'neutral' | 'gold' | 'blue' | 'green' | 'red' {
  if (format === 'DXT1') return 'blue'
  if (format === 'DXT3' || format === 'DXT5') return 'gold'
  if (format === 'RGBA8') return 'green'
  if (format === '?') return 'red'
  return 'neutral'
}

// ------------------------------------------------------------------ toasts

type ToastKind = 'ok' | 'err' | 'info'
interface Toast {
  id: number
  kind: ToastKind
  text: string
  action?: { label: string; run: () => void }
}

const ToastCtx = createContext<(kind: ToastKind, text: string, action?: Toast['action']) => void>(() => {})

export const useToast = () => useContext(ToastCtx)

let toastSeq = 0

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([])
  const close = (id: number) => setToasts((t) => t.filter((x) => x.id !== id))
  const push = useCallback((kind: ToastKind, text: string, action?: Toast['action']) => {
    const id = ++toastSeq
    setToasts((t) => [...t.slice(-3), { id, kind, text, action }])
    window.setTimeout(() => close(id), kind === 'err' ? 9000 : action ? 8000 : 4000)
  }, [])
  return (
    <ToastCtx.Provider value={push}>
      {children}
      <div className="pointer-events-none fixed right-4 bottom-10 z-50 flex w-96 flex-col gap-2">
        {toasts.map((t) => (
          <div
            key={t.id}
            className="anim-in pointer-events-auto flex items-start gap-2.5 rounded-lg bg-ink-700 px-3 py-2.5 shadow-2xl ring-1 ring-ink-500"
          >
            <span className="mt-0.5">
              {t.kind === 'ok' ? (
                <CheckCircle2 size={16} className="text-emerald-400" />
              ) : t.kind === 'err' ? (
                <TriangleAlert size={16} className="text-red-400" />
              ) : (
                <Info size={16} className="text-sky-400" />
              )}
            </span>
            <div className="flex-1 text-[13px] leading-snug text-ink-100">{t.text}</div>
            {t.action && (
              <button
                className="text-xs font-semibold text-gold-400 hover:text-gold-300"
                onClick={() => {
                  t.action?.run()
                  close(t.id)
                }}
              >
                {t.action.label}
              </button>
            )}
            <button title={tr('Закрыть')} className="text-ink-400 hover:text-ink-100" onClick={() => close(t.id)}>
              <X size={14} />
            </button>
          </div>
        ))}
      </div>
    </ToastCtx.Provider>
  )
}
