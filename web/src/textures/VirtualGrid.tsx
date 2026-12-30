// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useLayoutEffect, useRef, useState, type ReactNode } from 'react'

/** Fixed-cell virtualized grid: renders only visible rows (+overscan). Arrow keys move selection. */
export function VirtualGrid<T>(props: {
  items: T[]
  cellW: number
  cellH: number
  gap?: number
  selectedIndex: number
  onSelect: (index: number) => void
  render: (item: T, index: number, selected: boolean) => ReactNode
  keyOf: (item: T) => string
  scrollToSelectedToken?: number
}) {
  const { items, cellW, cellH, gap = 8, selectedIndex, onSelect, render, keyOf } = props
  const ref = useRef<HTMLDivElement>(null)
  const [width, setWidth] = useState(800)
  const [height, setHeight] = useState(600)
  const [scroll, setScroll] = useState(0)

  useLayoutEffect(() => {
    const el = ref.current
    if (!el) return
    const ro = new ResizeObserver(() => {
      if (el.clientWidth === 0) return // the tab is hidden
      setWidth(el.clientWidth)
      setHeight(el.clientHeight)
    })
    ro.observe(el)
    return () => ro.disconnect()
  }, [])

  const pad = 12
  const cols = Math.max(1, Math.floor((width - pad * 2 + gap) / (cellW + gap)))
  const rows = Math.ceil(items.length / cols)
  const rowH = cellH + gap
  const total = rows * rowH + pad * 2
  const first = Math.max(0, Math.floor((scroll - pad) / rowH) - 2)
  const last = Math.min(rows - 1, Math.ceil((scroll + height) / rowH) + 2)

  // keep selected visible when it changes via keyboard or external jump
  useEffect(() => {
    const el = ref.current
    if (!el || selectedIndex < 0) return
    const r = Math.floor(selectedIndex / cols)
    const top = pad + r * rowH
    if (top < el.scrollTop) el.scrollTop = top - pad
    else if (top + cellH > el.scrollTop + el.clientHeight) el.scrollTop = top + cellH - el.clientHeight + pad
  }, [selectedIndex, cols, rowH, cellH, props.scrollToSelectedToken])

  useEffect(() => {
    if (ref.current) ref.current.scrollTop = 0
  }, [items])

  const onKey = (e: React.KeyboardEvent) => {
    if (!items.length) return
    const cur = selectedIndex < 0 ? 0 : selectedIndex
    let next = cur
    if (e.key === 'ArrowRight') next = cur + 1
    else if (e.key === 'ArrowLeft') next = cur - 1
    else if (e.key === 'ArrowDown') next = cur + cols
    else if (e.key === 'ArrowUp') next = cur - cols
    else if (e.key === 'Home') next = 0
    else if (e.key === 'End') next = items.length - 1
    else if (e.key === 'PageDown') next = cur + cols * Math.max(1, Math.floor(height / rowH))
    else if (e.key === 'PageUp') next = cur - cols * Math.max(1, Math.floor(height / rowH))
    else return
    e.preventDefault()
    onSelect(Math.max(0, Math.min(items.length - 1, next)))
  }

  const cells: ReactNode[] = []
  for (let r = first; r <= last; r++) {
    for (let c = 0; c < cols; c++) {
      const i = r * cols + c
      const item = items[i]
      if (item === undefined) break
      cells.push(
        <div
          key={keyOf(item)}
          onMouseDown={() => onSelect(i)}
          style={{ position: 'absolute', left: pad + c * (cellW + gap), top: pad + r * rowH, width: cellW, height: cellH }}
        >
          {render(item, i, i === selectedIndex)}
        </div>,
      )
    }
  }

  return (
    <div
      ref={ref}
      tabIndex={0}
      onKeyDown={onKey}
      onScroll={(e) => setScroll(e.currentTarget.scrollTop)}
      className="relative h-full overflow-y-auto outline-none"
    >
      <div style={{ height: total, position: 'relative' }}>{cells}</div>
    </div>
  )
}
