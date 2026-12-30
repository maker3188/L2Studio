// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { AlertTriangle, Crosshair, Loader2, Map as MapIcon, MapPinPlus, Pencil, Save, Search, Trash2, X } from 'lucide-react'
import { api, ApiError, type MapBosses, type MapEditResult, type MapLayers, type MapRegions, type MapTerritory, type MapZone, type MapZones } from '../api'
import { Badge, Button, Empty, useToast } from '../ui'
import { tr, trx } from '../i18n'
import { useTab, useDirty, useReload } from '../nav/nav'
import type { Place } from '../nav/model'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const inp = 'h-8 rounded-md bg-ink-900 px-2 text-[13px] text-ink-100 ring-1 ring-ink-700 focus:outline-none focus:ring-gold-500'
const MONSTER = new Set(['Monster', 'FeedableBeast', 'FriendlyMob', 'Chest', 'RaidBoss', 'GrandBoss'])

type LayerKey = 'monsters' | 'npcs' | 'terr' | 'banned' | 'tele' | 'bosses' | 'zones' | 'disabled'
const LAYERS: { k: LayerKey; ru: string; color: string }[] = [
  { k: 'monsters', ru: tr('Монстры (точки)'), color: 'bg-red-400' },
  { k: 'npcs', ru: tr('NPC (точки)'), color: 'bg-sky-400' },
  { k: 'terr', ru: tr('Территории спауна'), color: 'bg-amber-400' },
  { k: 'banned', ru: tr('Запрещённые территории'), color: 'bg-rose-600' },
  { k: 'bosses', ru: tr('Рейды и эпики (из базы)'), color: 'bg-yellow-300' },
  { k: 'tele', ru: tr('Телепорты'), color: 'bg-cyan-300' },
  { k: 'zones', ru: tr('Зоны (zones/)'), color: 'bg-violet-400' },
  { k: 'disabled', ru: tr('Отключённые списки (enabled=false)'), color: 'bg-ink-500' },
]

type View = { cx: number; cy: number; s: number }
type Sel =
  | { kind: 'point'; i: number }
  | { kind: 'terr'; i: number }
  | { kind: 'boss'; i: number }
  | { kind: 'tele'; i: number }
  | { kind: 'zone'; i: number }
/** An unsaved change made on the map. */
type Pend = { kind: 'point'; i: number; x: number; y: number; z: number } | { kind: 'terr'; i: number; pts: number[] } | { kind: 'new'; x: number; y: number }
type DragWhat = 'pan' | 'point' | 'new' | { v: number }

function inPoly(x: number, y: number, pts: number[]) {
  let c = false
  for (let i = 0, j = pts.length - 2; i < pts.length; j = i, i += 2) {
    const xi = pts[i] ?? 0
    const yi = pts[i + 1] ?? 0
    const xj = pts[j] ?? 0
    const yj = pts[j + 1] ?? 0
    if (yi > y !== yj > y && x < ((xj - xi) * (y - yi)) / (yj - yi) + xi) c = !c
  }
  return c
}
function area(pts: number[]) {
  let a = 0
  for (let i = 0, j = pts.length - 2; i < pts.length; j = i, i += 2) a += ((pts[j] ?? 0) + (pts[i] ?? 0)) * ((pts[j + 1] ?? 0) - (pts[i + 1] ?? 0))
  return Math.abs(a / 2)
}
/** Area of the zone if (x, y) is inside it, else null. Cuboid = two corners, Cylinder = centre + rad. */
function zoneHit(z: MapZone, x: number, y: number): number | null {
  const p = z.pts
  if (z.shape.toLowerCase() === 'cylinder') return Math.hypot(x - (p[0] ?? 0), y - (p[1] ?? 0)) <= z.rad ? Math.PI * z.rad * z.rad : null
  if (z.shape.toLowerCase() === 'cuboid') {
    const [ax = 0, ay = 0, bx = 0, by = 0] = p
    return x >= Math.min(ax, bx) && x <= Math.max(ax, bx) && y >= Math.min(ay, by) && y <= Math.max(ay, by) ? Math.abs((bx - ax) * (by - ay)) : null
  }
  return inPoly(x, y, p) ? area(p) : null
}
const isWater = (z: MapZone) => z.type === 'WaterZone'
/** Region-sized water zones are bounded by height (water = below maxZ), not by outline: filling them would paint land blue. */
function zoneArea(z: MapZone) {
  const p = z.pts
  const s = z.shape.toLowerCase()
  if (s === 'cylinder') return Math.PI * z.rad * z.rad
  if (s === 'cuboid') return Math.abs(((p[2] ?? 0) - (p[0] ?? 0)) * ((p[3] ?? 0) - (p[1] ?? 0)))
  return area(p)
}
const BIG_ZONE = 32768 * 32768 * 0.25

/** world map — relief from the client's heightmaps, server spawns, territories, teleports and bosses on top. */
export function MapView(props: { jump: Place & { token: number }; onOpenNpc: (id: number) => void }) {
  const toast = useToast()
  const [reg, setReg] = useState<MapRegions | null>(null)
  const [lay, setLay] = useState<MapLayers | null>(null)
  const [boss, setBoss] = useState<MapBosses | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [on, setOn] = useState<Record<LayerKey, boolean>>({ monsters: true, npcs: true, terr: true, banned: false, tele: true, bosses: true, zones: false, disabled: false })
  const [q, setQ] = useState(props.jump.q ?? '')
  const [sel, setSel] = useState<Sel | null>(null)
  const [hover, setHover] = useState<{ x: number; y: number; text: string } | null>(null)
  const [cursor, setCursor] = useState<{ x: number; y: number } | null>(null)
  const [showIssues, setShowIssues] = useState(false)
  const [zones, setZones] = useState<MapZones | null>(null)
  const [zoneType, setZoneType] = useState('WaterZone')
  const [edit, setEdit] = useState(false)
  const [pend, setPend] = useState<Pend | null>(null)
  const [placing, setPlacing] = useState(false)
  const [newPt, setNewPt] = useState({ id: '', z: '', respawn: '60' })
  const [zNote, setZNote] = useState('')
  const [busy, setBusy] = useState(false)
  const wrap = useRef<HTMLDivElement>(null)
  const canvas = useRef<HTMLCanvasElement>(null)
  const view = useRef<View>({ cx: 0, cy: 0, s: 0.002 })
  const tiles = useRef(new Map<string, HTMLImageElement | 'loading' | 'none'>())
  const frame = useRef(0)
  const drag = useRef<{ x: number; y: number; cx: number; cy: number; moved: boolean; what: DragWhat } | null>(null)

  useEffect(() => {
    api.mapRegions().then(setReg).catch((e: unknown) => setErr(errText(e)))
    api.mapLayers().then(setLay).catch((e: unknown) => setErr(errText(e)))
    api
      .mapBosses()
      .then(setBoss)
      .catch((e: unknown) => setBoss({ bosses: [], notes: [errText(e)] }))
  }, [])
  useEffect(() => {
    if (on.zones && !zones)
      api
        .mapZones()
        .then(setZones)
        .catch((e: unknown) => {
          setZones({ zones: [], issues: [errText(e)] })
        })
  }, [on.zones, zones])
  const zoneTypes = useMemo(() => {
    const m = new Map<string, number>()
    for (const z of zones?.zones ?? []) m.set(z.type, (m.get(z.type) ?? 0) + 1)
    return [...m.entries()].sort((a, b) => b[1] - a[1])
  }, [zones])
  const zoneVisible = useCallback((z: MapZone) => zoneType === '*' || z.type === zoneType, [zoneType])

  const U = reg?.region ?? 32768
  const bounds = useMemo(() => {
    if (!reg || reg.regions.length === 0) return null
    const xs = reg.regions.map((r) => r[0])
    const ys = reg.regions.map((r) => r[1])
    return {
      x0: (Math.min(...xs) - reg.originX) * U,
      x1: (Math.max(...xs) + 1 - reg.originX) * U,
      y0: (Math.min(...ys) - reg.originY) * U,
      y1: (Math.max(...ys) + 1 - reg.originY) * U,
    }
  }, [reg, U])

  // search: matching NPC ids
  const match = useMemo(() => {
    const t = q.trim().toLowerCase()
    if (!lay || !t) return null
    const ids = new Set<number>()
    for (const [id, v] of Object.entries(lay.npcs)) if (id === t || v[0].toLowerCase().includes(t)) ids.add(Number(id))
    for (const b of boss?.bosses ?? []) if (String(b[0]) === t || b[5].toLowerCase().includes(t)) ids.add(b[0])
    return ids
  }, [q, lay, boss])

  const pointVisible = useCallback(
    (p: number[]) => {
      if (!lay) return false
      if (p[6] && !on.disabled) return false
      const id = p[0] ?? 0
      if (match) return match.has(id)
      const type = lay.npcs[String(id)]?.[2] ?? ''
      return MONSTER.has(type) ? on.monsters : on.npcs
    },
    [lay, on, match],
  )
  const terrVisible = useCallback(
    (t: MapTerritory) => {
      if (t.disabled && !on.disabled) return false
      if (t.banned) return on.banned && !match
      if (match) return t.npcs.some((n) => match.has(n[0]))
      return on.terr
    },
    [on, match],
  )

  const draw = useCallback(() => {
    frame.current = 0
    const c = canvas.current
    if (!c || !reg) return
    const g = c.getContext('2d')
    if (!g) return
    const dpr = window.devicePixelRatio || 1
    const W = c.width / dpr
    const H = c.height / dpr
    const v = view.current
    const sx = (x: number) => (x - v.cx) * v.s + W / 2
    const sy = (y: number) => (y - v.cy) * v.s + H / 2
    g.setTransform(dpr, 0, 0, dpr, 0, 0)
    g.fillStyle = '#0e1a26'
    g.fillRect(0, 0, W, H)
    g.imageSmoothingEnabled = v.s * 128 < 2
    for (const [rx, ry] of reg.regions) {
      const x0 = sx((rx - reg.originX) * U)
      const y0 = sy((ry - reg.originY) * U)
      const sz = U * v.s
      if (x0 > W || y0 > H || x0 + sz < 0 || y0 + sz < 0) continue
      const key = `${rx}_${ry}`
      const im = tiles.current.get(key)
      if (im instanceof HTMLImageElement) g.drawImage(im, x0, y0, sz + 0.5, sz + 0.5)
      else if (im === undefined) {
        tiles.current.set(key, 'loading')
        const img = new Image()
        img.onload = () => {
          tiles.current.set(key, img)
          if (!frame.current) frame.current = requestAnimationFrame(() => drawRef.current())
        }
        img.onerror = () => tiles.current.set(key, 'none')
        img.src = `/api/map/tile?x=${rx}&y=${ry}`
      }
    }
    if (!lay) return
    const poly = (pts: number[]) => {
      g.beginPath()
      for (let k = 0; k < pts.length; k += 2) {
        const X = sx(pts[k] ?? 0)
        const Y = sy(pts[k + 1] ?? 0)
        if (k === 0) g.moveTo(X, Y)
        else g.lineTo(X, Y)
      }
      g.closePath()
    }
    // zones
    g.lineWidth = 1
    if (on.zones && zones)
      zones.zones.forEach((z, i) => {
        if (!zoneVisible(z)) return
        const p = z.pts
        const shape = z.shape.toLowerCase()
        if (shape === 'cylinder') {
          g.beginPath()
          g.arc(sx(p[0] ?? 0), sy(p[1] ?? 0), Math.max(1, z.rad * v.s), 0, Math.PI * 2)
        } else if (shape === 'cuboid') {
          const [ax = 0, ay = 0, bx = 0, by = 0] = p
          g.beginPath()
          g.rect(sx(Math.min(ax, bx)), sy(Math.min(ay, by)), Math.abs(bx - ax) * v.s, Math.abs(by - ay) * v.s)
        } else poly(p)
        const isSel = sel?.kind === 'zone' && sel.i === i
        const big = zoneArea(z) > BIG_ZONE
        g.fillStyle = isSel ? 'rgba(255,255,255,.18)' : isWater(z) && !big ? 'rgba(56,189,248,.4)' : 'rgba(167,139,250,.06)'
        g.strokeStyle = isSel ? '#fff' : isWater(z) ? 'rgba(125,211,252,.9)' : 'rgba(167,139,250,.75)'
        if (big) g.setLineDash([6, 4])
        if (!big || isSel) g.fill()
        g.stroke()
        g.setLineDash([])
      })
    // territories
    lay.territories.forEach((t, i) => {
      if (!terrVisible(t)) return
      poly(pend?.kind === 'terr' && pend.i === i ? pend.pts : t.pts)
      const isSel = sel?.kind === 'terr' && sel.i === i
      g.strokeStyle = t.banned ? 'rgba(225,29,72,.9)' : t.disabled ? 'rgba(150,150,150,.6)' : isSel ? 'rgba(255,230,120,1)' : 'rgba(251,191,36,.55)'
      g.fillStyle = isSel ? 'rgba(251,191,36,.25)' : t.banned ? 'rgba(225,29,72,.12)' : match ? 'rgba(251,191,36,.18)' : 'rgba(251,191,36,.05)'
      g.fill()
      g.stroke()
    })
    // vertex handles of the territory being edited: squares = vertices, circles = "add a vertex here"
    if (pend?.kind === 'terr') {
      const P = pend.pts
      for (let k = 0; k < P.length; k += 2) {
        const X = sx(P[k] ?? 0)
        const Y = sy(P[k + 1] ?? 0)
        const X2 = sx(P[(k + 2) % P.length] ?? 0)
        const Y2 = sy(P[(k + 3) % P.length] ?? 0)
        g.fillStyle = '#fff'
        g.strokeStyle = '#000'
        g.lineWidth = 1
        g.fillRect(X - 4, Y - 4, 8, 8)
        g.strokeRect(X - 4, Y - 4, 8, 8)
        g.beginPath()
        g.arc((X + X2) / 2, (Y + Y2) / 2, 3.5, 0, Math.PI * 2)
        g.fillStyle = 'rgba(255,230,120,.9)'
        g.fill()
        g.stroke()
      }
    }
    // points
    const r = Math.max(1.3, Math.min(4.5, v.s * 120))
    for (let i = 0; i < lay.points.length; i++) {
      const p = lay.points[i]
      if (!p || !pointVisible(p)) continue
      const moved = pend?.kind === 'point' && pend.i === i ? pend : null
      const X = sx(moved ? moved.x : (p[1] ?? 0))
      const Y = sy(moved ? moved.y : (p[2] ?? 0))
      if (X < -5 || Y < -5 || X > W + 5 || Y > H + 5) continue
      const type = lay.npcs[String(p[0])]?.[2] ?? ''
      g.fillStyle = p[6] ? '#8a8f98' : MONSTER.has(type) ? '#f87171' : '#60a5fa'
      const rr = match ? r + 1.5 : r
      g.fillRect(X - rr, Y - rr, rr * 2, rr * 2)
      if (sel?.kind === 'point' && sel.i === i) {
        g.strokeStyle = '#fff'
        g.lineWidth = 2
        g.strokeRect(X - rr - 3, Y - rr - 3, rr * 2 + 6, rr * 2 + 6)
      }
      if (moved) {
        // where it was
        g.strokeStyle = 'rgba(255,255,255,.6)'
        g.lineWidth = 1
        g.setLineDash([3, 3])
        g.beginPath()
        g.moveTo(sx(p[1] ?? 0), sy(p[2] ?? 0))
        g.lineTo(X, Y)
        g.stroke()
        g.setLineDash([])
      }
    }
    if (pend?.kind === 'new') {
      const X = sx(pend.x)
      const Y = sy(pend.y)
      g.strokeStyle = '#4ade80'
      g.lineWidth = 2
      g.beginPath()
      g.moveTo(X - 8, Y)
      g.lineTo(X + 8, Y)
      g.moveTo(X, Y - 8)
      g.lineTo(X, Y + 8)
      g.stroke()
      g.strokeRect(X - 4, Y - 4, 8, 8)
    }
    // teleports
    g.font = '11px sans-serif'
    if (on.tele && !match)
      lay.teleports.forEach((t, i) => {
        const X = sx(t[1])
        const Y = sy(t[2])
        if (X < -50 || Y < -20 || X > W + 50 || Y > H + 20) return
        g.fillStyle = '#67e8f9'
        g.beginPath()
        g.moveTo(X, Y - 5)
        g.lineTo(X + 5, Y)
        g.lineTo(X, Y + 5)
        g.lineTo(X - 5, Y)
        g.closePath()
        g.fill()
        if (sel?.kind === 'tele' && sel.i === i) {
          g.strokeStyle = '#fff'
          g.lineWidth = 2
          g.stroke()
        }
        if (v.s > 0.012) {
          g.fillStyle = 'rgba(0,0,0,.6)'
          g.fillText(t[0], X + 8, Y + 4)
          g.fillStyle = '#cffafe'
          g.fillText(t[0], X + 7, Y + 3)
        }
      })
    // bosses
    if (boss && on.bosses)
      boss.bosses.forEach((b, i) => {
        if (match && !match.has(b[0])) return
        const X = sx(b[1])
        const Y = sy(b[2])
        if (X < -60 || Y < -20 || X > W + 60 || Y > H + 20) return
        g.fillStyle = b[4] === 'grand' ? '#f97316' : '#fde047'
        g.strokeStyle = '#000'
        g.lineWidth = 1.5
        g.beginPath()
        g.arc(X, Y, b[4] === 'grand' ? 7 : 5, 0, Math.PI * 2)
        g.fill()
        g.stroke()
        if (sel?.kind === 'boss' && sel.i === i) {
          g.strokeStyle = '#fff'
          g.lineWidth = 2
          g.beginPath()
          g.arc(X, Y, 10, 0, Math.PI * 2)
          g.stroke()
        }
        if (v.s > 0.008 || b[4] === 'grand') {
          g.fillStyle = 'rgba(0,0,0,.7)'
          g.fillText(b[5], X + 10, Y + 4)
          g.fillStyle = '#fef08a'
          g.fillText(b[5], X + 9, Y + 3)
        }
      })
  }, [reg, lay, boss, on, sel, match, U, pointVisible, terrVisible, zones, zoneVisible, pend])

  const drawRef = useRef(draw)
  drawRef.current = draw
  const redraw = useCallback(() => {
    if (!frame.current) frame.current = requestAnimationFrame(() => drawRef.current())
  }, [])
  useEffect(redraw, [redraw, draw])

  // canvas size
  useEffect(() => {
    const el = wrap.current
    const c = canvas.current
    if (!el || !c) return
    const ro = new ResizeObserver(() => {
      if (el.clientWidth === 0) return // the tab is hidden
      const dpr = window.devicePixelRatio || 1
      c.width = Math.round(el.clientWidth * dpr)
      c.height = Math.round(el.clientHeight * dpr)
      c.style.width = `${el.clientWidth}px`
      c.style.height = `${el.clientHeight}px`
      redraw()
    })
    ro.observe(el)
    return () => ro.disconnect()
  }, [redraw, reg])

  const fit = useCallback(
    (b: { x0: number; x1: number; y0: number; y1: number }) => {
      const el = wrap.current
      if (!el) return
      const w = Math.max(b.x1 - b.x0, 3000)
      const h = Math.max(b.y1 - b.y0, 3000)
      view.current = { cx: (b.x0 + b.x1) / 2, cy: (b.y0 + b.y1) / 2, s: Math.min(0.08, Math.min(el.clientWidth / w, el.clientHeight / h) * 0.9) }
      redraw()
    },
    [redraw],
  )
  const fitted = useRef(false)
  useEffect(() => {
    if (bounds && !fitted.current) {
      fitted.current = true
      fit(bounds)
    }
  }, [bounds, fit])

  // search results: fit to them
  const found = useMemo(() => {
    if (!match || !lay) return null
    let pts = 0
    let terr = 0
    let bb = { x0: Infinity, x1: -Infinity, y0: Infinity, y1: -Infinity }
    const add = (x: number, y: number) => {
      bb = { x0: Math.min(bb.x0, x), x1: Math.max(bb.x1, x), y0: Math.min(bb.y0, y), y1: Math.max(bb.y1, y) }
    }
    for (const p of lay.points)
      if (match.has(p[0] ?? -1) && (!p[6] || on.disabled)) {
        pts++
        add(p[1] ?? 0, p[2] ?? 0)
      }
    for (const t of lay.territories)
      if (!t.banned && t.npcs.some((n) => match.has(n[0])) && (!t.disabled || on.disabled)) {
        terr++
        for (let k = 0; k < t.pts.length; k += 2) add(t.pts[k] ?? 0, t.pts[k + 1] ?? 0)
      }
    let bosses = 0
    for (const b of boss?.bosses ?? [])
      if (match.has(b[0])) {
        bosses++
        add(b[1], b[2])
      }
    return { npcs: match.size, pts, terr, bosses, bb: Number.isFinite(bb.x0) ? bb : null }
  }, [match, lay, boss, on.disabled])

  // a link from a card (“on the map”): show all places of that NPC at once
  const wanted = useRef<string | null>(props.jump.q ?? null)
  useEffect(() => {
    if (props.jump.q === undefined) return
    wanted.current = props.jump.q
    setQ(props.jump.q)
  }, [props.jump])
  const { visible } = useTab()
  useEffect(() => {
    if (!visible || wanted.current === null || wanted.current !== q || !found?.bb) return
    wanted.current = null
    fit(found.bb)
  }, [found, q, fit, visible])
  useDirty(pend !== null)
  useReload(() => {
    api.mapLayers().then(setLay).catch((e: unknown) => toast('err', errText(e)))
  })

  const toWorld = (e: { clientX: number; clientY: number }) => {
    const c = canvas.current
    if (!c) return { x: 0, y: 0, px: 0, py: 0 }
    const rc = c.getBoundingClientRect()
    const v = view.current
    const px = e.clientX - rc.left
    const py = e.clientY - rc.top
    return { x: (px - rc.width / 2) / v.s + v.cx, y: (py - rc.height / 2) / v.s + v.cy, px, py }
  }

  const hit = (px: number, py: number, wx: number, wy: number): Sel | null => {
    if (!lay) return null
    const c = canvas.current
    if (!c) return null
    const rc = c.getBoundingClientRect()
    const v = view.current
    const sx = (x: number) => (x - v.cx) * v.s + rc.width / 2
    const sy = (y: number) => (y - v.cy) * v.s + rc.height / 2
    const near = (x: number, y: number, lim: number) => {
      const d = Math.hypot(sx(x) - px, sy(y) - py)
      return d <= lim ? d : Infinity
    }
    let best: Sel | null = null
    let bd = Infinity
    if (boss && on.bosses)
      boss.bosses.forEach((b, i) => {
        if (match && !match.has(b[0])) return
        const d = near(b[1], b[2], 10)
        if (d < bd) {
          bd = d
          best = { kind: 'boss', i }
        }
      })
    if (best) return best
    lay.points.forEach((p, i) => {
      if (!pointVisible(p)) return
      const d = near(p[1] ?? 0, p[2] ?? 0, 7)
      if (d < bd) {
        bd = d
        best = { kind: 'point', i }
      }
    })
    if (best) return best
    if (on.tele && !match)
      lay.teleports.forEach((t, i) => {
        const d = near(t[1], t[2], 8)
        if (d < bd) {
          bd = d
          best = { kind: 'tele', i }
        }
      })
    if (best) return best
    let ba = Infinity
    lay.territories.forEach((t, i) => {
      if (!terrVisible(t) || !inPoly(wx, wy, t.pts)) return
      const a = area(t.pts)
      if (a < ba) {
        ba = a
        best = { kind: 'terr', i }
      }
    })
    if (best) return best
    if (on.zones && zones)
      zones.zones.forEach((z, i) => {
        if (!zoneVisible(z)) return
        const a = zoneHit(z, wx, wy)
        if (a !== null && a < ba) {
          ba = a
          best = { kind: 'zone', i }
        }
      })
    return best
  }
  const screenDist = (px: number, py: number, x: number, y: number) => {
    const c = canvas.current
    if (!c) return Infinity
    const rc = c.getBoundingClientRect()
    const v = view.current
    return Math.hypot((x - v.cx) * v.s + rc.width / 2 - px, (y - v.cy) * v.s + rc.height / 2 - py)
  }
  /** Index (in pts) of the vertex under the cursor, or -1. */
  const vertexAt = (P: number[], px: number, py: number) => {
    for (let k = 0; k < P.length; k += 2) if (screenDist(px, py, P[k] ?? 0, P[k + 1] ?? 0) <= 7) return k
    return -1
  }

  const label = (s: Sel): string => {
    if (!lay) return ''
    if (s.kind === 'point') {
      const p = lay.points[s.i] ?? []
      const n = lay.npcs[String(p[0])]
      return tr('{0} ({1}) · ур. {2}', n?.[0] ?? 'NPC', p[0], n?.[1] ?? '?')
    }
    if (s.kind === 'terr') {
      const t = lay.territories[s.i]
      return t ? `${t.banned ? tr('Запрет: ') : tr('Территория ')}${t.name} · NPC ${t.npcs.length}` : ''
    }
    if (s.kind === 'zone') {
      const z = zones?.zones[s.i]
      return z ? tr('Зона {0} ({1})', z.name, z.type) : ''
    }
    if (s.kind === 'boss') {
      const b = boss?.bosses[s.i]
      return b ? `${b[4] === 'grand' ? tr('Эпик') : tr('Рейд')}: ${b[5]} (${b[0]})` : ''
    }
    const t = lay.teleports[s.i]
    return t ? tr('Телепорт: {0}', t[0]) : ''
  }

  const onDown = (e: React.MouseEvent) => {
    if (e.button !== 0) return
    let what: DragWhat = 'pan'
    if (edit && lay) {
      const w = toWorld(e)
      if (pend?.kind === 'terr') {
        const P = pend.pts
        const k = vertexAt(P, w.px, w.py)
        if (k >= 0) what = { v: k }
        else
          for (let m = 0; m < P.length; m += 2) {
            const mx = ((P[m] ?? 0) + (P[(m + 2) % P.length] ?? 0)) / 2
            const my = ((P[m + 1] ?? 0) + (P[(m + 3) % P.length] ?? 0)) / 2
            if (screenDist(w.px, w.py, mx, my) <= 6) {
              const np = [...P.slice(0, m + 2), Math.round(mx), Math.round(my), ...P.slice(m + 2)]
              setPend({ kind: 'terr', i: pend.i, pts: np })
              what = { v: m + 2 }
              break
            }
          }
      } else if (pend?.kind === 'new' && screenDist(w.px, w.py, pend.x, pend.y) <= 9) what = 'new'
      else if (sel?.kind === 'point') {
        const p = lay.points[sel.i]
        const cur = pend?.kind === 'point' && pend.i === sel.i ? pend : p ? { x: p[1] ?? 0, y: p[2] ?? 0, z: p[3] ?? 0 } : null
        if (cur && screenDist(w.px, w.py, cur.x, cur.y) <= 9) {
          what = 'point'
          setPend({ kind: 'point', i: sel.i, x: cur.x, y: cur.y, z: cur.z })
        }
      }
    }
    drag.current = { x: e.clientX, y: e.clientY, cx: view.current.cx, cy: view.current.cy, moved: false, what }
  }
  const onMove = (e: React.MouseEvent) => {
    const w = toWorld(e)
    setCursor({ x: Math.round(w.x), y: Math.round(w.y) })
    const d = drag.current
    if (d) {
      const dx = e.clientX - d.x
      const dy = e.clientY - d.y
      if (Math.abs(dx) + Math.abs(dy) > 3) d.moved = true
      if (d.moved && d.what !== 'pan') {
        const X = Math.round(w.x)
        const Y = Math.round(w.y)
        const what = d.what
        setPend((pp) => {
          if (!pp) return pp
          if (what === 'point' && pp.kind === 'point') return { ...pp, x: X, y: Y }
          if (what === 'new' && pp.kind === 'new') return { ...pp, x: X, y: Y }
          if (typeof what === 'object' && pp.kind === 'terr') {
            const pts = [...pp.pts]
            pts[what.v] = X
            pts[what.v + 1] = Y
            return { ...pp, pts }
          }
          return pp
        })
        return
      }
      if (d.moved) {
        view.current = { ...view.current, cx: d.cx - dx / view.current.s, cy: d.cy - dy / view.current.s }
        setHover(null)
        redraw()
      }
      return
    }
    const h = hit(w.px, w.py, w.x, w.y)
    setHover(h && h.kind !== 'terr' ? { x: w.px, y: w.py, text: label(h) } : null)
  }
  const onUp = (e: React.MouseEvent) => {
    const d = drag.current
    drag.current = null
    if (!d || d.moved || d.what !== 'pan') return
    const w = toWorld(e)
    if (placing) {
      placeNew(Math.round(w.x), Math.round(w.y))
      return
    }
    const h = hit(w.px, w.py, w.x, w.y)
    if (pend && pend.kind !== 'new' && !(h && h.kind === pend.kind && h.i === pend.i)) {
      if (!window.confirm(tr('Есть несохранённая правка на карте. Выбрать другое и отбросить её?'))) return
      setPend(null)
    }
    setSel(h)
  }
  const onContext = (e: React.MouseEvent) => {
    if (!edit || pend?.kind !== 'terr') return
    e.preventDefault()
    const w = toWorld(e)
    const k = vertexAt(pend.pts, w.px, w.py)
    if (k < 0) return
    if (pend.pts.length <= 6) {
      toast('err', tr('У территории должно остаться хотя бы 3 вершины'))
      return
    }
    setPend({ ...pend, pts: [...pend.pts.slice(0, k), ...pend.pts.slice(k + 2)] })
  }

  /** The new point's Z is not known from the map: suggest the Z of the nearest spawn point. */
  const placeNew = (x: number, y: number) => {
    setPlacing(false)
    setPend({ kind: 'new', x, y })
    setSel(null)
    let best: number[] | null = null
    let bd = Infinity
    for (const p of lay?.points ?? []) {
      const d = Math.hypot((p[1] ?? 0) - x, (p[2] ?? 0) - y)
      if (d < bd) {
        bd = d
        best = p
      }
    }
    if (best && bd < 3000) {
      setNewPt((s) => ({ ...s, z: String(best[3] ?? 0) }))
      setZNote(tr('Z взят у ближайшей точки: {0}, {1} от неё. Проверьте в игре (/loc).', lay?.npcs[String(best[0])]?.[0] ?? `NPC ${best[0]}`, Math.round(bd)))
    } else setZNote(tr('Рядом нет точек — Z узнайте в игре (/loc) и впишите.'))
  }

  const saved = (r: MapEditResult, what: string) => {
    toast('ok', `${what}. ${r.next[0] ?? ''}`)
    setPend(null)
    api.mapLayers().then(setLay).catch((e: unknown) => toast('err', errText(e)))
  }
  const run = async (f: () => Promise<MapEditResult>, what: string, after?: () => void) => {
    setBusy(true)
    try {
      saved(await f(), what)
      after?.()
    } catch (e) {
      toast('err', errText(e))
    } finally {
      setBusy(false)
    }
  }
  const pointRef = (i: number) => {
    const p = lay?.points[i]
    if (!p || !lay) return null
    return { file: lay.files[p[4] ?? 0] ?? '', ord: p[7] ?? -1, id: p[0] ?? 0, x0: p[1] ?? 0, y0: p[2] ?? 0 }
  }
  const onWheel = (e: React.WheelEvent) => {
    const w = toWorld(e)
    const v = view.current
    const k = e.deltaY < 0 ? 1.25 : 0.8
    const s = Math.max(0.0005, Math.min(0.08, v.s * k))
    // keep the world point under the cursor in place
    view.current = { s, cx: w.x - (w.x - v.cx) * (v.s / s), cy: w.y - (w.y - v.cy) * (v.s / s) }
    redraw()
  }

  const copy = (t: string) => {
    void navigator.clipboard.writeText(t).then(() => toast('ok', tr('Скопировано: {0}', t)))
  }
  const zoomTo = (x: number, y: number) => {
    view.current = { cx: x, cy: y, s: Math.max(view.current.s, 0.02) }
    redraw()
  }

  if (err) return <div className="p-5 text-xs text-red-300">{err}</div>
  if (!reg) return <Empty icon={<Loader2 size={28} className="animate-spin" />} title={tr('Загрузка карты…')} />
  if (reg.regions.length === 0)
    return (
      <Empty icon={<MapIcon size={36} className="text-ink-500" />} title={tr('Нет карт высот клиента')}>
        {tr('Карта строится из текстур Textures/T_XX_YY клиента. Проверьте путь к клиенту в «Настройках».')}
      </Empty>
    )

  const count = (k: LayerKey) =>
    !lay
      ? 0
      : k === 'monsters'
        ? lay.points.filter((p) => !p[6] && MONSTER.has(lay.npcs[String(p[0])]?.[2] ?? '')).length
        : k === 'npcs'
          ? lay.points.filter((p) => !p[6] && !MONSTER.has(lay.npcs[String(p[0])]?.[2] ?? '')).length
          : k === 'terr'
            ? lay.territories.filter((t) => !t.banned && !t.disabled).length
            : k === 'banned'
              ? lay.territories.filter((t) => t.banned).length
              : k === 'tele'
                ? lay.teleports.length
                : k === 'bosses'
                  ? (boss?.bosses.length ?? 0)
                  : k === 'zones'
                    ? (zones?.zones.length ?? 0)
                    : lay.points.filter((p) => p[6]).length + lay.territories.filter((t) => t.disabled).length

  return (
    <div className="flex h-full">
      <div ref={wrap} className="relative min-w-0 flex-1 overflow-hidden">
        <canvas
          ref={canvas}
          className={placing ? 'cursor-cell' : drag.current?.moved ? 'cursor-grabbing' : 'cursor-crosshair'}
          onMouseDown={onDown}
          onMouseMove={onMove}
          onMouseUp={onUp}
          onContextMenu={onContext}
          onMouseLeave={() => {
            drag.current = null
            setHover(null)
            setCursor(null)
          }}
          onWheel={onWheel}
        />
        {hover && (
          <div className="pointer-events-none absolute rounded bg-ink-950/90 px-2 py-1 text-[11.5px] text-ink-100 ring-1 ring-ink-700" style={{ left: hover.x + 14, top: hover.y + 10 }}>
            {hover.text}
          </div>
        )}
        <div className="pointer-events-none absolute bottom-2 left-2 rounded bg-ink-950/80 px-2 py-1 font-mono text-[11px] text-ink-300">
          {cursor
            ? tr('x {0}  y {1}  · регион {2}_{3}', cursor.x, cursor.y, Math.floor(cursor.x / U) + reg.originX, Math.floor(cursor.y / U) + reg.originY)
            : placing
              ? tr('щёлкните место для новой точки')
              : tr('колесо — масштаб, перетаскивание — сдвиг, щелчок — сведения')}
        </div>
        {!lay && (
          <div className="absolute top-2 left-2 flex items-center gap-2 rounded bg-ink-950/80 px-2 py-1 text-[11.5px] text-ink-300">
            <Loader2 size={12} className="animate-spin" />{' '}{tr('читаю spawns/ и teleporters/…')}
          </div>
        )}
      </div>
      <div className="w-[320px] shrink-0 space-y-3 overflow-y-auto border-l border-ink-700 p-3">
        <div className="relative">
          <Search size={13} className="absolute top-2.5 left-2 text-ink-500" />
          <input value={q} onChange={(e) => setQ(e.target.value)} placeholder={tr('NPC: имя или id')} className={`${inp} w-full pl-7`} />
          {q && (
            <button title={tr('Очистить поиск')} onClick={() => setQ('')} className="absolute top-2 right-2 text-ink-500 hover:text-ink-200">
              <X size={14} />
            </button>
          )}
        </div>
        {found && (
          <div className="space-y-1 rounded-md bg-ink-900/60 p-2 text-[12px] text-ink-300 ring-1 ring-ink-700">
            <div>
              {trx('NPC под запрос: {0} · точек {1} · территорий {2}{3}', found.npcs, found.pts, found.terr, found.bosses > 0 && tr(' · из базы {0}', found.bosses))}
            </div>
            {found.bb ? (
              <Button title={tr('Подобрать масштаб так, чтобы были видны все найденные точки')} onClick={() => found.bb && fit(found.bb)}>
                <Crosshair size={13} />{' '}{tr('Показать все')}
              </Button>
            ) : (
              <div className="text-ink-500">{tr('В спаунах не найдено (может ставиться скриптом или из базы).')}</div>
            )}
          </div>
        )}
        <div className="space-y-1">
          {LAYERS.map((l) => (
            <label key={l.k} className="flex items-center gap-2 text-[12.5px] text-ink-200">
              <input type="checkbox" checked={on[l.k]} onChange={(e) => setOn((s) => ({ ...s, [l.k]: e.target.checked }))} />
              <span className={`h-2.5 w-2.5 rounded-sm ${l.color}`} />
              <span className="flex-1">{l.ru}</span>
              <span className="font-mono text-[11px] text-ink-500">{count(l.k)}</span>
            </label>
          ))}
        </div>
        {on.zones && (
          <div className="space-y-1">
            <select title={tr('Какие зоны рисовать на карте')} value={zoneType} onChange={(e) => setZoneType(e.target.value)} className={`${inp} w-full`}>
              <option value="*">{trx('Все типы зон ({0})', zones?.zones.length ?? '…')}</option>
              {zoneTypes.map(([t, n]) => (
                <option key={t} value={t}>
                  {t} ({n})
                </option>
              ))}
            </select>
            {zones && zones.issues.length > 0 && <div className="text-[11px] text-amber-300">{zones.issues.slice(0, 5).join('; ')}</div>}
          </div>
        )}
        <div className="flex flex-wrap items-center gap-2">
          <Button
            variant={edit ? 'primary' : 'subtle'}
            onClick={() => {
              if (edit && pend && !window.confirm(tr('Выйти из правки и отбросить несохранённое?'))) return
              setEdit(!edit)
              setPend(null)
              setPlacing(false)
            }}
          >
            <Pencil size={13} /> {edit ? tr('Правка включена') : tr('Править спауны')}
          </Button>
          {edit && (
            <Button
              variant={placing ? 'primary' : 'subtle'}
              onClick={() => {
                setPlacing(!placing)
                if (pend?.kind === 'new') setPend(null)
              }}
            >
              <MapPinPlus size={13} />{' '}{tr('Новая точка')}
            </Button>
          )}
        </div>
        {edit && (
          <div className="text-[11px] leading-relaxed text-ink-500">
            {tr('Правится только spawns/ сервера; бэкап и откат — в «Журнале». Спауны читаются при старте — после правки перезапустите гейм-сервер.')}
          </div>
        )}
        {edit && (placing || pend?.kind === 'new') && (
          <div className="space-y-1.5 rounded-md bg-ink-900/60 p-2 text-[12px] ring-1 ring-green-500/40">
            <div className="font-semibold text-ink-100">{tr('Новая точка спауна')}</div>
            <div className="grid grid-cols-3 gap-1.5">
              <label className="text-[11px] text-ink-400">
                NPC id
                <input value={newPt.id} onChange={(e) => setNewPt({ ...newPt, id: e.target.value })} className={`${inp} w-full`} />
              </label>
              <label className="text-[11px] text-ink-400">
                Z
                <input value={newPt.z} onChange={(e) => setNewPt({ ...newPt, z: e.target.value })} className={`${inp} w-full`} />
              </label>
              <label className="text-[11px] text-ink-400">
                {tr('Возрожд., с')}
                <input value={newPt.respawn} onChange={(e) => setNewPt({ ...newPt, respawn: e.target.value })} className={`${inp} w-full`} />
              </label>
            </div>
            {newPt.id && lay && <div className="text-ink-300">{lay.npcs[newPt.id.trim()]?.[0] ?? tr('нет в спаунах — сервер проверит, что такой NPC есть')}</div>}
            {pend?.kind === 'new' ? (
              <>
                <div className="font-mono text-ink-300">
                  x {pend.x} y {pend.y} <span className="text-ink-500">{tr('(крестик можно тянуть)')}</span>
                </div>
                {zNote && <div className="text-[11px] text-amber-300">{zNote}</div>}
                <div className="text-[11px] text-ink-500">{tr('Пишется в spawns/l2studio/studio.xml, блок <spawn name="l2studio">.')}</div>
                <div className="flex gap-2">
                  <Button
                    variant="primary"
                    disabled={busy || !newPt.id.trim() || !newPt.z.trim()}
                    onClick={() =>
                      void run(
                        () => api.mapAddPoint({ id: Number(newPt.id), x: pend.x, y: pend.y, z: Number(newPt.z), respawn: Number(newPt.respawn || 0) }),
                        tr('Точка добавлена'),
                      )
                    }
                  >
                    <Save size={13} />{' '}{tr('Создать')}
                  </Button>
                  <Button variant="ghost" onClick={() => setPend(null)}>
                    {tr('Отмена')}
                  </Button>
                </div>
              </>
            ) : (
              <div className="text-ink-400">{tr('Щёлкните место на карте.')}</div>
            )}
          </div>
        )}
        {edit && sel?.kind === 'point' && lay && (() => {
          const p = lay.points[sel.i]
          if (!p) return null
          const cur = pend?.kind === 'point' && pend.i === sel.i ? pend : { x: p[1] ?? 0, y: p[2] ?? 0, z: p[3] ?? 0 }
          const ref = pointRef(sel.i)
          const monster = MONSTER.has(lay.npcs[String(p[0])]?.[2] ?? '')
          const setC = (k: 'x' | 'y' | 'z', val: string) => {
            const n = Number(val)
            if (!Number.isFinite(n)) return
            setPend({ kind: 'point', i: sel.i, x: cur.x, y: cur.y, z: cur.z, [k]: Math.round(n) })
          }
          const changed = pend?.kind === 'point' && pend.i === sel.i && (cur.x !== p[1] || cur.y !== p[2] || cur.z !== p[3])
          return (
            <div className="space-y-1.5 rounded-md bg-ink-900/60 p-2 text-[12px] ring-1 ring-gold-500/40">
              <div className="font-semibold text-ink-100">{tr('Правка точки')}</div>
              <div className="text-ink-400">{tr('Тяните квадрат на карте или впишите координаты.')}</div>
              <div className="grid grid-cols-3 gap-1.5">
                {(['x', 'y', 'z'] as const).map((k) => (
                  <label key={k} className="text-[11px] text-ink-400">
                    {k.toUpperCase()}
                    <input value={cur[k]} onChange={(e) => setC(k, e.target.value)} className={`${inp} w-full font-mono`} />
                  </label>
                ))}
              </div>
              <div className="text-[11px] text-amber-300">
                {monster
                  ? tr('Z монстра сервер подправит по геодате, если ошибка не больше 300. Перенося далеко, проверьте Z (/loc в игре).')
                  : tr('Z этого NPC сервер ставит как есть: неверный Z — NPC в воздухе или под землёй. Проверьте (/loc в игре).')}
              </div>
              <div className="flex flex-wrap gap-2">
                <Button
                  variant="primary"
                  disabled={busy || !changed || !ref}
                  onClick={() => ref && void run(() => api.mapMovePoint({ ...ref, x: cur.x, y: cur.y, z: cur.z }), tr('Точка перенесена'))}
                >
                  <Save size={13} />{' '}{tr('Сохранить')}
                </Button>
                {changed && (
                  <Button variant="ghost" onClick={() => setPend(null)}>
                    {tr('Вернуть')}
                  </Button>
                )}
                <Button
                  variant="danger"
                  disabled={busy || !ref}
                  onClick={() => {
                    if (!ref || !window.confirm(tr('Удалить точку {0} из {1}? Откат — через «Журнал».', lay.npcs[String(ref.id)]?.[0] ?? ref.id, ref.file))) return
                    void run(() => api.mapDeletePoint(ref), tr('Точка удалена'), () => setSel(null))
                  }}
                >
                  <Trash2 size={13} />{' '}{tr('Удалить')}
                </Button>
              </div>
            </div>
          )
        })()}
        {edit && sel?.kind === 'terr' && lay && (() => {
          const t = lay.territories[sel.i]
          if (!t) return null
          const editing = pend?.kind === 'terr' && pend.i === sel.i ? pend : null
          return (
            <div className="space-y-1.5 rounded-md bg-ink-900/60 p-2 text-[12px] ring-1 ring-gold-500/40">
              <div className="font-semibold text-ink-100">{tr('Правка вершин')}</div>
              {editing ? (
                <>
                  <div className="text-ink-400">
                    {trx('Тяните белые квадраты; жёлтый кружок на стороне — потяните, чтобы добавить вершину; правый щелчок по квадрату — удалить вершину. Вершин: {0}.', editing.pts.length / 2)}
                  </div>
                  <div className="text-[11px] text-ink-500">{tr('Высоты minZ/maxZ не меняются. Монстры встают на землю по геодате внутри территории.')}</div>
                  <div className="flex gap-2">
                    <Button
                      variant="primary"
                      disabled={busy}
                      onClick={() =>
                        void run(() => api.mapSaveTerritory({ file: lay.files[t.file] ?? '', ord: t.ord, pts0: t.pts, pts: editing.pts }), tr('Территория сохранена'))
                      }
                    >
                      <Save size={13} />{' '}{tr('Сохранить')}
                    </Button>
                    <Button variant="ghost" onClick={() => setPend(null)}>
                      {tr('Отмена')}
                    </Button>
                  </div>
                </>
              ) : (
                <Button onClick={() => setPend({ kind: 'terr', i: sel.i, pts: [...t.pts] })}>
                  <Pencil size={13} />{' '}{tr('Править вершины')}
                </Button>
              )}
            </div>
          )
        })()}
        {boss && boss.notes.length > 0 && (
          <div className="text-[11px] text-amber-300">
            {trx('Боссы из базы не прочитаны: {0}', boss.notes.join('; '))}
          </div>
        )}
        <SelInfo sel={sel} lay={lay} boss={boss} zones={zones} onOpenNpc={props.onOpenNpc} onCopy={copy} onZoom={zoomTo} onClose={() => setSel(null)} />
        {bounds && (
          <Button onClick={() => fit(bounds)}>
            <MapIcon size={13} />{' '}{tr('Весь мир')}
          </Button>
        )}
        <div className="text-[11px] leading-relaxed text-ink-500">
          {tr('Подложка — рельеф из карт высот клиента (Textures/T_XX_YY), точно по координатам сервера. Синим — только «пустой» уровень клиента (открытое море); озёра и прибрежная вода показаны как рельеф, но видны слоем «Зоны» (WaterZone). Рейды и эпики берутся из базы (raidboss_spawnlist, grandboss_data) — нужна запущенная база.')}
        </div>
        {lay && lay.issuesTotal > 0 && (
          <div>
            <button onClick={() => setShowIssues((v) => !v)} className="flex items-center gap-1 text-[12px] text-amber-300">
              <AlertTriangle size={13} />{' '}{trx('Замечания по спаунам: {0}', lay.issuesTotal)}
            </button>
            {showIssues && (
              <div className="mt-1 space-y-0.5 text-[11px] text-ink-400">
                {lay.issues.map((i) => (
                  <div key={i}>{i}</div>
                ))}
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  )
}

function SelInfo(props: {
  sel: Sel | null
  lay: MapLayers | null
  boss: MapBosses | null
  zones: MapZones | null
  onOpenNpc: (id: number) => void
  onCopy: (t: string) => void
  onZoom: (x: number, y: number) => void
  onClose: () => void
}) {
  const { sel, lay, boss } = props
  if (!sel || !lay) return <div className="text-[11.5px] text-ink-500">{tr('Щёлкните точку, территорию, зону, телепорт или босса — здесь появятся сведения.')}</div>
  const box = (title: string, body: React.ReactNode) => (
    <div className="space-y-1.5 rounded-md bg-ink-900/60 p-2 text-[12px] ring-1 ring-gold-500/40">
      <div className="flex items-start gap-2">
        <div className="flex-1 font-semibold text-ink-100">{title}</div>
        <button title={tr('Закрыть')} onClick={props.onClose} className="text-ink-500 hover:text-ink-200">
          <X size={13} />
        </button>
      </div>
      {body}
    </div>
  )
  const coords = (x: number, y: number, z: number) => (
    <div className="flex items-center gap-2">
      <span className="font-mono text-ink-300">
        {x} {y} {z}
      </span>
      <button onClick={() => props.onCopy(`${x} ${y} ${z}`)} className="text-[11px] text-ink-400 hover:text-gold-300">
        {tr('копировать')}
      </button>
      <button onClick={() => props.onZoom(x, y)} className="text-[11px] text-ink-400 hover:text-gold-300">
        {tr('приблизить')}
      </button>
    </div>
  )
  if (sel.kind === 'point') {
    const p = lay.points[sel.i]
    if (!p) return null
    const id = p[0] ?? 0
    const n = lay.npcs[String(id)]
    return box(
      tr('{0} · ур. {1}', n?.[0] ?? 'NPC', n?.[1] ?? '?'),
      <>
        <div className="flex flex-wrap gap-1">
          <Badge>#{id}</Badge>
          <Badge tone={MONSTER.has(n?.[2] ?? '') ? 'red' : 'blue'}>{n?.[2] ?? tr('нет на сервере')}</Badge>
          {p[6] ? <Badge>{tr('список отключён')}</Badge> : null}
        </div>
        {coords(p[1] ?? 0, p[2] ?? 0, p[3] ?? 0)}
        <div className="text-ink-400">{trx('возрождение: {0}', p[5] ? tr('{0} с', p[5]) : '—')}</div>
        <div className="font-mono text-[11px] break-all text-ink-500">{lay.files[p[4] ?? 0]}</div>
        <Button link={refOf('npc', id)} onClick={() => props.onOpenNpc(id)}>{tr('Карточка NPC')}</Button>
      </>,
    )
  }
  if (sel.kind === 'terr') {
    const t = lay.territories[sel.i]
    if (!t) return null
    return box(
      `${t.banned ? tr('Запрещённая территория') : tr('Территория')} ${t.name}`,
      <>
        <div className="text-ink-400">
          {trx('Z {0} … {1} · вершин {2}{3}', t.minZ, t.maxZ, t.pts.length / 2, t.disabled && tr(' · список отключён'))}
        </div>
        <div className="font-mono text-[11px] break-all text-ink-500">{lay.files[t.file]}</div>
        {t.npcs.length > 0 && (
          <div className="space-y-0.5">
            {t.npcs.map(([id, cnt], k) => {
              const n = lay.npcs[String(id)]
              return (
                <button key={k} {...refOf('npc', id)} onClick={() => props.onOpenNpc(id)} className="block w-full truncate text-left text-ink-200 hover:text-gold-300">
                  {n?.[0] ?? `NPC ${id}`} <span className="text-ink-500">{trx('ур. {0} · ×{1}', n?.[1] ?? '?', cnt)}</span>
                </button>
              )
            })}
          </div>
        )}
        {t.banned && <div className="text-ink-500">{tr('Внутри неё NPC территорий того же блока не появляются.')}</div>}
      </>,
    )
  }
  if (sel.kind === 'zone') {
    const z = props.zones?.zones[sel.i]
    if (!z) return null
    return box(
      tr('Зона {0}', z.name || tr('(без имени)')),
      <>
        <div className="flex flex-wrap gap-1">
          <Badge tone={isWater(z) ? 'blue' : 'neutral'}>{z.type}</Badge>
          <Badge>{z.shape}</Badge>
          {z.id > 0 && <Badge>id {z.id}</Badge>}
        </div>
        <div className="text-ink-400">
          Z {z.minZ} … {z.maxZ}
          {z.shape.toLowerCase() === 'cylinder' ? tr(' · радиус {0}', z.rad) : tr(' · точек {0}', z.pts.length / 2)}
        </div>
        <div className="font-mono text-[11px] break-all text-ink-500">{z.file}</div>
        {isWater(z) && zoneArea(z) > BIG_ZONE && (
          <div className="text-[11px] text-ink-400">{trx('Большая водная зона: вода в ней — всё, что ниже maxZ ({0}). На карте только пунктирный контур: рельеф по высоте студия с Z сервера пока не сопоставляет.', z.maxZ)}</div>
        )}
        <div className="text-[11px] text-ink-500">{tr('Карта только показывает зоны; правка — в разделе «Зоны».')}</div>
      </>,
    )
  }
  if (sel.kind === 'boss') {
    const b = boss?.bosses[sel.i]
    if (!b) return null
    return box(
      tr('{0} · ур. {1}', b[5], b[6]),
      <>
        <div className="flex gap-1">
          <Badge>#{b[0]}</Badge>
          <Badge tone="gold">{b[4] === 'grand' ? tr('эпик (grandboss_data)') : tr('рейд-босс')}</Badge>
        </div>
        {coords(b[1], b[2], b[3])}
        <Button link={refOf('npc', b[0])} onClick={() => props.onOpenNpc(b[0])}>{tr('Карточка NPC')}</Button>
      </>,
    )
  }
  const t = lay.teleports[sel.i]
  if (!t) return null
  return box(tr('Телепорт: {0}', t[0]), coords(t[1], t[2], t[3]))
}
