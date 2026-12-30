// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { api, thumbUrl, type TexHit } from './api'
import { tr } from './i18n'

// one request per client reference for the whole session
const cache = new Map<string, Promise<TexHit | null>>()

export function resolveRef(ref: string): Promise<TexHit | null> {
  const key = ref.toLowerCase()
  let p = cache.get(key)
  if (!p) {
    p = api.resolveTex(ref).catch(() => null)
    cache.set(key, p)
  }
  return p
}

export function useTex(ref: string | null | undefined): TexHit | null | undefined {
  const [hit, setHit] = useState<TexHit | null | undefined>(ref ? undefined : null)
  useEffect(() => {
    if (!ref) {
      setHit(null)
      return
    }
    let alive = true
    setHit(undefined)
    void resolveRef(ref).then((h) => alive && setHit(h))
    return () => {
      alive = false
    }
  }, [ref])
  return hit
}

/** Client texture reference (e.g. icon.weapon_small_sword_i00) as an image; size = CSS px. */
export function TexIcon({ refName, size = 32, onOpen, title }: { refName: string | null | undefined; size?: number; onOpen?: (hit: TexHit) => void; title?: string }) {
  const hit = useTex(refName)
  const box = `grid shrink-0 place-items-center overflow-hidden rounded bg-ink-950 ring-1 ${hit === null && refName ? 'ring-red-500/60' : 'ring-ink-600'}`
  const inner = hit ? (
    <img src={thumbUrl(hit.pkg, hit.name, hit.version)} alt="" draggable={false} className={size >= hit.w * 2 ? 'pixelated' : ''} style={{ width: size, height: size }} />
  ) : hit === null && refName ? (
    <span className="text-[9px] text-red-300">{tr('нет')}</span>
  ) : null
  const t = title ?? (refName ? `${refName}${hit ? ` — ${hit.w}×${hit.h} ${hit.format}` : hit === null ? tr(' — нет в текстурах клиента') : ''}` : tr('нет иконки'))
  if (onOpen && hit)
    return (
      <button title={tr('{0} · открыть в «Текстурах»', t)} onClick={() => onOpen(hit)} className={`${box} hover:ring-gold-500`} style={{ width: size + 2, height: size + 2 }}>
        {inner}
      </button>
    )
  return (
    <div title={t} className={box} style={{ width: size + 2, height: size + 2 }}>
      {inner}
    </div>
  )
}
