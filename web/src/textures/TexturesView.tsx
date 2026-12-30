// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useMemo, useState } from 'react'
import { FolderOpen, Globe, Loader2, Package, Search, X } from 'lucide-react'
import { api, ApiError, fmtBytes, shortName, thumbUrl, type Pkg, type Tex, type TexHit } from '../api'
import { Badge, Empty, Seg, formatBadgeTone, useToast } from '../ui'
import { VirtualGrid } from './VirtualGrid'
import { Inspector } from './Inspector'
import { tr, trx } from '../i18n'
import { useTabPlace } from '../nav/nav'
import type { Place } from '../nav/model'

export interface Jump {
  pkg: string
  name: string
  token: number
}

type Scope = 'pkg' | 'all'
type Item = Tex & { pkg: string; version: number }

export function TexturesView(props: {
  jump: Place & { token: number }
  clientRunning: boolean
  indexVersion: number
  onUndo: (id: number) => Promise<unknown>
}) {
  const { clientRunning, indexVersion, onUndo } = props
  const jump = useMemo<Jump | null>(() => (props.jump.path && props.jump.name ? { pkg: props.jump.path, name: props.jump.name, token: props.jump.token } : null), [props.jump])
  const toast = useToast()
  const [pkgs, setPkgs] = useState<Pkg[]>([])
  const [pkgFilter, setPkgFilter] = useState('')
  const [folder, setFolder] = useState<'all' | 'SysTextures' | 'Textures'>('all')
  const [current, setCurrent] = useState<string | null>(null)
  const [textures, setTextures] = useState<Item[]>([])
  const [loading, setLoading] = useState(false)
  const [scope, setScope] = useState<Scope>('pkg')
  const [query, setQuery] = useState('')
  const [format, setFormat] = useState('all')
  const [hits, setHits] = useState<{ total: number; items: Item[] } | null>(null)
  const [sel, setSel] = useState(-1)
  const [selName, setSelName] = useState<string | null>(null)
  const [versions, setVersions] = useState<Record<string, number>>({})
  const [scrollToken, setScrollToken] = useState(0)

  // packages (refresh while indexing progresses)
  useEffect(() => {
    api.packages().then(setPkgs).catch(() => {})
  }, [indexVersion])

  // first package by default
  useEffect(() => {
    if (!current && pkgs.length) {
      const icon = pkgs.find((p) => p.key === 'SysTextures/Icon')
      setCurrent((icon ?? pkgs[0])!.key)
    }
  }, [pkgs, current])

  const loadPkg = (key: string, selectName?: string) => {
    setLoading(true)
    api
      .list(key)
      .then((l) => {
        const v = l.version
        setTextures(l.textures.map((t) => ({ ...t, pkg: l.key, version: v })))
        setVersions((m) => ({ ...m, [l.key]: v }))
        if (selectName) setSelName(selectName)
      })
      .catch((e: unknown) => toast('err', e instanceof ApiError ? e.message : String(e)))
      .finally(() => setLoading(false))
  }

  useEffect(() => {
    if (current) loadPkg(current, jump && jump.pkg === current ? jump.name : undefined)
  }, [current])

  // external jump (command palette / search)
  useEffect(() => {
    if (!jump) return
    setScope('pkg')
    setQuery('')
    setFormat('all')
    if (jump.pkg === current) {
      setSelName(jump.name)
      setScrollToken((t) => t + 1)
    } else {
      setCurrent(jump.pkg)
      setSelName(jump.name)
    }
  }, [jump?.token])

  // global search
  useEffect(() => {
    if (scope !== 'all' || query.trim().length < 2) {
      setHits(null)
      return
    }
    const h = window.setTimeout(() => {
      api
        .search(query.trim(), 1500)
        .then((r) => setHits({ total: r.total, items: r.items.map((i: TexHit) => ({ ...i })) }))
        .catch(() => {})
    }, 160)
    return () => window.clearTimeout(h)
  }, [scope, query, indexVersion])

  const visible: Item[] = useMemo(() => {
    let base: Item[] = scope === 'all' ? hits?.items ?? [] : textures
    if (scope === 'pkg' && query.trim()) {
      const words = query.toLowerCase().trim().split(/\s+/)
      base = base.filter((t) => {
        const n = t.name.toLowerCase()
        return words.every((w) => n.includes(w))
      })
    }
    if (format !== 'all') base = base.filter((t) => t.format === format)
    return base
  }, [scope, hits, textures, query, format])

  // keep selection by name across filtering / reloads
  useEffect(() => {
    if (selName === null) return
    const i = visible.findIndex((t) => t.name === selName)
    setSel(i)
    if (i >= 0) setScrollToken((t) => t + 1)
  }, [visible, selName])

  const selected = sel >= 0 ? visible[sel] ?? null : null
  const selVersion = selected ? versions[selected.pkg] ?? selected.version : 0

  useTabPlace(selected ? { mod: 'textures', path: selected.pkg, name: selected.name } : null, selected ? shortName(selected.name) : null)

  const formats = useMemo(() => {
    const c = new Map<string, number>()
    for (const t of scope === 'all' ? hits?.items ?? [] : textures) c.set(t.format, (c.get(t.format) ?? 0) + 1)
    return [...c.entries()].sort((a, b) => b[1] - a[1])
  }, [scope, hits, textures])

  const shownPkgs = useMemo(() => {
    const f = pkgFilter.toLowerCase().trim()
    return pkgs.filter((p) => (folder === 'all' || p.folder === folder) && (!f || p.name.toLowerCase().includes(f)))
  }, [pkgs, pkgFilter, folder])

  const curPkg = pkgs.find((p) => p.key === current)

  return (
    <div className="flex h-full min-h-0">
      {/* packages */}
      <aside className="side-list flex w-64 shrink-0 flex-col border-r border-ink-700 bg-ink-900">
        <div className="space-y-2 border-b border-ink-700 p-3">
          <div className="relative">
            <Search size={14} className="absolute top-2 left-2.5 text-ink-400" />
            <input
              value={pkgFilter}
              onChange={(e) => setPkgFilter(e.target.value)}
              placeholder={tr('Пакет…')}
              className="h-8 w-full rounded-md bg-ink-800 pr-2 pl-8 text-[13px] text-ink-100 ring-1 ring-ink-600 outline-none placeholder:text-ink-400 focus:ring-gold-600"
            />
          </div>
          <Seg
            value={folder}
            onChange={setFolder}
            options={[
              { value: 'all', label: tr('Все') },
              { value: 'SysTextures', label: 'SysTextures', title: tr('Интерфейс, иконки') },
              { value: 'Textures', label: 'Textures', title: tr('Мир, броня, монстры') },
            ]}
          />
        </div>
        <div className="flex-1 overflow-y-auto py-1">
          {shownPkgs.map((p) => (
            <button
              key={p.key}
              onClick={() => {
                setScope('pkg')
                setSelName(null)
                setSel(-1)
                setCurrent(p.key)
              }}
              className={`flex w-full items-center gap-2 px-3 py-1.5 text-left text-[13px] transition-colors ${
                p.key === current && scope === 'pkg' ? 'bg-gold-900/60 text-gold-300' : 'text-ink-200 hover:bg-ink-800'
              }`}
              title={`${p.key}.utx · ${fmtBytes(p.size)}${p.error ? ' · ' + p.error : ''}`}
            >
              <Package size={13} className="shrink-0 opacity-60" />
              <span className="flex-1 truncate">{p.name}</span>
              {p.error ? <Badge tone="red">!</Badge> : <span className="text-[11px] text-ink-400 tabular-nums">{p.count ?? '…'}</span>}
            </button>
          ))}
          {!shownPkgs.length && <div className="p-4 text-xs text-ink-400">{tr('Ничего не найдено')}</div>}
        </div>
        <div className="border-t border-ink-700 px-3 py-2 text-[11px] text-ink-400">
          {trx('{0} из {1} пакетов. Иконки — {2}, окна — {3}.', shownPkgs.length, pkgs.length, <b className="text-ink-300">Icon</b>, <b className="text-ink-300">L2UI*</b>)}
        </div>
      </aside>

      {/* grid */}
      <section className="flex min-w-0 flex-1 flex-col">
        <div className="flex items-center gap-2 border-b border-ink-700 px-3 py-2">
          <Seg<Scope>
            value={scope}
            onChange={(s) => {
              setScope(s)
              setSel(-1)
            }}
            options={[
              { value: 'pkg', label: <span className="flex items-center gap-1"><FolderOpen size={12} /> {curPkg?.name ?? tr('Пакет')}</span>, title: tr('Искать в текущем пакете') },
              { value: 'all', label: <span className="flex items-center gap-1"><Globe size={12} />{' '}{tr('Везде')}</span>, title: tr('Искать во всех пакетах клиента') },
            ]}
          />
          <div className="relative flex-1">
            <Search size={14} className="absolute top-2 left-2.5 text-ink-400" />
            <input
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder={scope === 'all' ? tr('Поиск по всем 45 тыс. текстур: skill1068, armor_t89, Button_DF…') : tr('Фильтр по имени в пакете…')}
              className="h-8 w-full rounded-md bg-ink-800 pr-8 pl-8 text-[13px] text-ink-100 ring-1 ring-ink-600 outline-none placeholder:text-ink-400 focus:ring-gold-600"
            />
            {query && (
              <button title={tr('Очистить поиск')} className="absolute top-2 right-2 text-ink-400 hover:text-ink-100" onClick={() => setQuery('')}>
                <X size={14} />
              </button>
            )}
          </div>
          <select title={tr('Показать текстуры только одного формата')}
            value={format}
            onChange={(e) => setFormat(e.target.value)}
            className="h-8 rounded-md bg-ink-800 px-2 text-[13px] text-ink-100 ring-1 ring-ink-600 outline-none"
          >
            <option value="all">{tr('Все форматы')}</option>
            {formats.map(([f, n]) => (
              <option key={f} value={f}>
                {f} · {n}
              </option>
            ))}
          </select>
          <div className="w-28 text-right text-xs text-ink-400 tabular-nums">
            {scope === 'all' && hits ? (hits.total > hits.items.length ? tr('{0} из {1}', hits.items.length, hits.total) : tr('{0} найдено', visible.length)) : tr('{0} шт.', visible.length)}
          </div>
        </div>

        <div className="min-h-0 flex-1 bg-ink-950">
          {loading && scope === 'pkg' ? (
            <div className="flex h-full items-center justify-center text-ink-400">
              <Loader2 size={20} className="animate-spin" />
            </div>
          ) : scope === 'all' && query.trim().length < 2 ? (
            <Empty icon={<Globe size={36} />} title={tr('Поиск по всему клиенту')}>
              {trx('Введите часть имени — например {0}, {1} или {2}. Ищу во всех пакетах сразу; клик — открою текстуру.', <b>skill1068</b>, <b>etc_coins</b>, <b>Button_DF</b>)}
            </Empty>
          ) : !visible.length ? (
            <Empty icon={<Search size={36} />} title={tr('Ничего не найдено')}>
              {tr('Проверьте фильтр формата или поищите во всех пакетах (кнопка «Везде»).')}
            </Empty>
          ) : (
            <VirtualGrid
              items={visible}
              cellW={112}
              cellH={136}
              selectedIndex={sel}
              scrollToSelectedToken={scrollToken}
              onSelect={(i) => {
                setSel(i)
                setSelName(visible[i]?.name ?? null)
              }}
              keyOf={(t) => t.pkg + '|' + t.name}
              render={(t, _i, s) => (
                <div
                  className={`flex h-full flex-col rounded-lg p-1.5 transition-colors ${
                    s ? 'bg-gold-900/70 ring-1 ring-gold-500' : 'bg-ink-850 hover:bg-ink-800'
                  }`}
                >
                  <div className="checker grid h-[92px] place-items-center overflow-hidden rounded-md">
                    {t.format === '?' ? (
                      <span className="text-xs text-ink-400">{tr('нет превью')}</span>
                    ) : (
                      <img
                        src={thumbUrl(t.pkg, t.name, versions[t.pkg] ?? t.version)}
                        alt=""
                        loading="lazy"
                        draggable={false}
                        className={t.w <= 48 && t.h <= 48 ? 'pixelated' : ''}
                        style={{ width: Math.min(88, Math.max(t.w, t.w <= 48 ? t.w * 2 : t.w)), maxHeight: 88, objectFit: 'contain' }}
                      />
                    )}
                  </div>
                  <div className="mt-1 truncate text-[11px] leading-tight text-ink-100" title={t.name}>
                    {shortName(t.name)}
                  </div>
                  <div className="flex items-center justify-between text-[10px] text-ink-400">
                    <span>
                      {t.w}×{t.h}
                    </span>
                    <span className={formatBadgeTone(t.format) === 'red' ? 'text-red-300' : ''}>{scope === 'all' ? t.pkg.split('/')[1] : t.format}</span>
                  </div>
                </div>
              )}
            />
          )}
        </div>
      </section>

      {/* inspector */}
      <aside className="w-[380px] shrink-0 border-l border-ink-700 bg-ink-900">
        <Inspector
          pkg={selected?.pkg ?? current ?? ''}
          version={selVersion}
          tex={selected}
          clientRunning={clientRunning}
          onReplaced={(v) => {
            if (selected) {
              setVersions((m) => ({ ...m, [selected.pkg]: v }))
              if (scope === 'pkg' && current) loadPkg(current, selected.name)
            }
          }}
          onUndo={async (id) => {
            await onUndo(id)
            if (selected) {
              setVersions((m) => ({ ...m, [selected.pkg]: Date.now() }))
              if (current) loadPkg(current, selected.name)
            }
          }}
        />
      </aside>
    </div>
  )
}
