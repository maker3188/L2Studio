// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useMemo, useState } from 'react'
import { ArrowDown, ArrowUp, Copy, Loader2, Plus, Save, Search, ShoppingBag, Store, Trash2, Undo2 } from 'lucide-react'
import { api, ApiError, type ShopFile, type ShopLine, type ShopRow } from '../api'
import { Badge, Button, Empty, Seg, useToast } from '../ui'
import { TexIcon } from '../TexIcon'
import { ApplyLive } from '../server/ApplyLive'
import { tr, trx } from '../i18n'
import { useDirty, useTab, useTabPlace, useReload, useSaveKey } from '../nav/nav'
import type { Place } from '../nav/model'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
type Kind = 'multisell' | 'buylist'
type MsEntry = { ingredients: ShopLine[]; productions: ShopLine[] }
const isMs = (e: ShopFile['entries'][number]): e is MsEntry => Array.isArray((e as MsEntry).ingredients)
const inputCls = 'h-7 rounded bg-ink-900 px-2 font-mono text-xs text-ink-100 ring-1 ring-ink-600 outline-none focus:ring-gold-500'

const kindOf = (j: Place): Kind => (j.kind === 'buylist' ? 'buylist' : 'multisell')

export function ShopsView(props: { jump: Place & { token: number }; onOpenItem: (id: number) => void; onOpenNpc: (id: number) => void }) {
  const toast = useToast()
  const [kind, setKind] = useState<Kind>(kindOf(props.jump))
  const [text, setText] = useState(props.jump.q ?? '')
  const [q, setQ] = useState(props.jump.q ?? '')
  const [rows, setRows] = useState<ShopRow[]>([])
  const [sel, setSel] = useState<string | null>(props.jump.path ?? null)
  const [file, setFile] = useState<ShopFile | null>(null)
  const [npcs, setNpcs] = useState<number[]>([])
  const [entries, setEntries] = useState<ShopFile['entries']>([])
  const [attrs, setAttrs] = useState<Record<string, string>>({})
  const [names, setNames] = useState<ShopFile['itemNames']>({})
  const [saving, setSaving] = useState(false)
  const [newNpc, setNewNpc] = useState('')

  useEffect(() => {
    setKind(kindOf(props.jump))
    if (props.jump.q !== undefined) setText(props.jump.q)
    if (props.jump.path || props.jump.q === undefined) setSel(props.jump.path ?? null)
  }, [props.jump])

  useEffect(() => {
    const h = window.setTimeout(() => setQ(text.trim()), 250)
    return () => window.clearTimeout(h)
  }, [text])

  useEffect(() => {
    api.shops(kind, q).then((r) => setRows(r.rows)).catch((e) => toast('err', errText(e)))
  }, [kind, q, toast])

  const open = useCallback(
    (f: string) => {
      api
        .shopFile(kind, f)
        .then((r) => {
          setFile(r)
          setNpcs(r.npcs)
          setEntries(structuredClone(r.entries))
          setAttrs({ ...r.listAttrs })
          setNames(r.itemNames)
        })
        .catch((e) => toast('err', errText(e)))
    },
    [kind, toast],
  )
  useEffect(() => {
    if (sel) open(sel)
    else setFile(null)
  }, [sel, open])

  // names for ids typed by hand
  const allIds = useMemo(() => {
    const out = new Set<number>()
    for (const e of entries) {
      if (isMs(e)) for (const l of [...e.ingredients, ...e.productions]) out.add(Number(l.id))
      else out.add(Number((e as ShopLine).id))
    }
    return [...out].filter((n) => n > 0 && !(String(n) in names))
  }, [entries, names])
  useEffect(() => {
    if (allIds.length === 0) return
    const h = window.setTimeout(() => {
      api
        .npcNames(allIds, [])
        .then((r) => setNames((m) => ({ ...m, ...r.items })))
        .catch(() => undefined)
    }, 400)
    return () => window.clearTimeout(h)
  }, [allIds])

  const dirty =
    !!file &&
    (JSON.stringify(entries) !== JSON.stringify(file.entries) ||
      JSON.stringify(npcs) !== JSON.stringify(file.npcs) ||
      JSON.stringify(attrs) !== JSON.stringify(file.listAttrs))

  useDirty(dirty)
  const tab = useTab()
  const choose = (f: string) => tab.leave({ mod: 'shops', kind, path: f }, () => setSel(f))
  useTabPlace(sel ? { mod: 'shops', kind, path: sel } : null, sel)
  useReload(() => sel && open(sel))

  const save = async () => {
    if (!file || !dirty) return
    setSaving(true)
    try {
      const r = await api.shopSave(kind, file.file, { listAttrs: attrs, npcs, entries, hash: file.hash })
      toast('ok', [tr('Сохранён {0}', file.file), ...r.next].join(' · '), {
        label: tr('Отменить'),
        run: () =>
          api
            .undo(r.history.id)
            .then(() => {
              toast('info', tr('Отменено'))
              open(file.file)
            })
            .catch((e: unknown) => toast('err', errText(e))),
      })
      open(file.file)
    } catch (e) {
      toast('err', errText(e))
    } finally {
      setSaving(false)
    }
  }
  useSaveKey(() => {
    if (dirty && !saving && file?.editable) void save()
  })

  const ro = !!file && !file.editable

  const lineEditor = (l: ShopLine, onChange: (v: ShopLine) => void, onDel: () => void, cols: { k: string; label: string; w: string; ph?: string }[], key: string) => {
    const n = names[l.id ?? '']
    return (
      <div key={key} className="flex items-center gap-2 py-0.5">
        <button {...refOf('item', Number(l.id))} onClick={() => Number(l.id) > 0 && props.onOpenItem(Number(l.id))} title={tr('Открыть предмет')}>
          <TexIcon refName={n?.icon ?? null} size={22} />
        </button>
        <input className={`${inputCls} w-20`} value={l.id ?? ''} disabled={ro} onChange={(e) => onChange({ ...l, id: e.target.value.trim() })} title={tr('id предмета')} />
        <span className={`w-56 truncate text-xs ${n ? 'text-ink-200' : 'text-red-300'}`}>{n ? n.name : l.id ? tr('нет такого предмета') : ''}</span>
        {cols.map((c) => (
          <label key={c.k} className="flex items-center gap-1 text-[11px] text-ink-400">
            {c.label}
            <input className={`${inputCls} ${c.w}`} value={l[c.k] ?? ''} placeholder={c.ph} disabled={ro} onChange={(e) => onChange({ ...l, [c.k]: e.target.value.trim() })} />
          </label>
        ))}
        {!ro && (
          <button className="text-ink-500 hover:text-red-300" onClick={onDel} title={tr('Убрать')}>
            <Trash2 size={13} />
          </button>
        )}
      </div>
    )
  }

  const move = (i: number, d: number) => {
    const j = i + d
    if (j < 0 || j >= entries.length) return
    const n = [...entries]
    const a = n[i]
    const b = n[j]
    if (!a || !b) return
    n[i] = b
    n[j] = a
    setEntries(n)
  }

  return (
    <div className="flex h-full">
      <div className="side-list flex w-72 shrink-0 flex-col border-r border-ink-700">
        <div className="space-y-2 p-2">
          <Seg
            value={kind}
            onChange={(k) =>
              tab.leave({ mod: 'shops', kind: k }, () => {
                setKind(k)
                setSel(null)
              })
            }
            options={[
              { value: 'multisell', label: tr('Мультиселлы (обмен)') },
              { value: 'buylist', label: tr('Магазины') },
            ]}
          />
          <div className="relative">
            <Search size={13} className="absolute top-2.5 left-2 text-ink-400" />
            <input value={text} onChange={(e) => setText(e.target.value)} placeholder={tr('номер · item:57 · npc:30006')} className="h-8 w-full rounded bg-ink-900 pr-2 pl-7 text-xs text-ink-100 ring-1 ring-ink-600" />
          </div>
          <div className="text-[11px] text-ink-500">{tr('item:ID — где используется предмет; npc:ID — списки этого NPC')}</div>
        </div>
        <div className="min-h-0 flex-1">
          <div className="h-full overflow-auto">
            {rows.map((r) => (
              <button
                key={r.file}
                onClick={() => choose(r.file)}
                className={`flex h-9 w-full items-center gap-2 px-3 text-left text-xs ${sel === r.file ? 'bg-gold-900/70 text-gold-300' : 'text-ink-200 hover:bg-ink-800'}`}
              >
                <span className="min-w-0 flex-1 truncate font-mono">{r.file}</span>
                <span className="text-ink-500">{r.entries}</span>
                {r.npcs.length > 0 && <Badge tone="blue">NPC {r.npcs.length}</Badge>}
              </button>
            ))}
          </div>
        </div>
        <div className="border-t border-ink-700 px-3 py-1.5 text-[11px] text-ink-500">{trx('{0} файлов', rows.length)}</div>
      </div>

      <div className="flex min-w-0 flex-1 flex-col">
        {!file ? (
          <Empty icon={kind === 'multisell' ? <ShoppingBag size={30} /> : <Store size={30} />} title={kind === 'multisell' ? tr('Мультиселлы') : tr('Магазины NPC')}>
            {kind === 'multisell'
              ? tr('Обмен «отдай → получи»: каждая строка — набор того, что игрок отдаёт, и того, что получает. Номер файла = номер в bypass multisell N.')
              : tr('Обычные магазины: список предметов и цен. Пустая цена = цена из данных предмета. Номер файла = номер в bypass Buy N.')}
          </Empty>
        ) : (
          <>
            <div className="flex flex-wrap items-center gap-2 border-b border-ink-700 p-2">
              <span className="font-mono text-sm font-semibold text-ink-100">{file.file}</span>
              <Badge>{trx('{0} строк', entries.length)}</Badge>
              {ro && <Badge tone="red">{tr('только просмотр')}</Badge>}
              {kind === 'multisell' &&
                ['applyTaxes', 'maintainEnchantment'].map((k) => (
                  <label key={k} className="flex items-center gap-1 text-xs text-ink-300" title={k === 'applyTaxes' ? tr('Налог замка добавляется к цене') : tr('Заточка предмета-ингредиента переносится на результат')}>
                    <input
                      type="checkbox"
                      disabled={ro}
                      checked={attrs[k] === 'true'}
                      onChange={(e) => setAttrs((a) => ({ ...a, [k]: e.target.checked ? 'true' : '' }))}
                    />
                    {k === 'applyTaxes' ? tr('налог замка') : tr('сохранять заточку')}
                  </label>
                ))}
              <div className="ml-auto flex gap-2">
                <ApplyLive kind={kind === 'multisell' ? 'multisell' : 'buylist'} label={tr('Применить в игре')} />
                <Button title={tr('Вернуть всё как в файле: несохранённые правки пропадут')} onClick={() => open(file.file)} disabled={!dirty || saving}>
                  <Undo2 size={13} />{' '}{tr('Сбросить')}
                </Button>
                <Button title={tr('Записать в файл (Ctrl+S). Отменить можно в «Журнале»')} variant="primary" onClick={() => void save()} disabled={!dirty || saving || ro}>
                  {saving ? <Loader2 size={13} className="animate-spin" /> : <Save size={13} />}{' '}{tr('Сохранить')}
                </Button>
              </div>
            </div>
            {ro && <div className="bg-red-500/10 px-3 py-1.5 text-xs text-red-300">{file.readOnlyReason}</div>}
            {!ro && file.lostComments > 0 && (
              <div className="bg-amber-500/10 px-3 py-1.5 text-xs text-amber-200">
                {trx('В файле {0} комментариев-пометок (разделы и т.п.) — при сохранении они пропадут; названия предметов и NPC в комментариях ставятся заново.', file.lostComments)}
              </div>
            )}
            <div className="min-h-0 flex-1 space-y-3 overflow-auto p-3">
              <div className="flex flex-wrap items-center gap-2 text-xs">
                <span className="text-ink-400">{tr('Открывают NPC:')}</span>
                {npcs.length === 0 && <span className="text-ink-500">{tr('не привязан — доступен любому NPC, который на него ссылается')}</span>}
                {npcs.map((n) => (
                  <span key={n} className="inline-flex items-center gap-1 rounded bg-ink-800 px-2 py-0.5 ring-1 ring-ink-700">
                    <button className="text-sky-300 hover:underline" onClick={() => props.onOpenNpc(n)}>
                      {n} {file.npcNames[n] ?? ''}
                    </button>
                    {!ro && (
                      <button title={tr('Убрать NPC из магазина')} className="text-ink-500 hover:text-red-300" onClick={() => setNpcs(npcs.filter((x) => x !== n))}>
                        ×
                      </button>
                    )}
                  </span>
                ))}
                {!ro && (
                  <>
                    <input value={newNpc} onChange={(e) => setNewNpc(e.target.value.trim())} placeholder="id NPC" className={`${inputCls} w-24`} />
                    <Button title={tr('Добавить NPC с этим id в продавцы')}
                      variant="ghost"
                      disabled={!/^\d+$/.test(newNpc)}
                      onClick={() => {
                        if (!npcs.includes(Number(newNpc))) setNpcs([...npcs, Number(newNpc)])
                        setNewNpc('')
                      }}
                    >
                      <Plus size={13} /> NPC
                    </Button>
                  </>
                )}
              </div>

              {kind === 'multisell'
                ? (entries as MsEntry[]).map((e, i) => {
                    const setE = (ne: MsEntry) => setEntries(entries.map((x, j) => (j === i ? ne : x)))
                    const cols = [{ k: 'count', label: '×', w: 'w-28' }]
                    return (
                      <div key={i} className="rounded-lg bg-ink-800/60 p-2.5 ring-1 ring-ink-700">
                        <div className="mb-1 flex items-center gap-2 text-[11px]">
                          <span className="font-semibold text-gold-300">#{i + 1}</span>
                          {!ro && (
                            <span className="ml-auto flex gap-1 text-ink-500">
                              <button title={tr('Выше')} onClick={() => move(i, -1)}>
                                <ArrowUp size={13} />
                              </button>
                              <button title={tr('Ниже')} onClick={() => move(i, 1)}>
                                <ArrowDown size={13} />
                              </button>
                              <button title={tr('Копия строки')} onClick={() => setEntries([...entries.slice(0, i + 1), structuredClone(e), ...entries.slice(i + 1)])}>
                                <Copy size={13} />
                              </button>
                              <button className="hover:text-red-300" title={tr('Удалить строку')} onClick={() => setEntries(entries.filter((_, j) => j !== i))}>
                                <Trash2 size={13} />
                              </button>
                            </span>
                          )}
                        </div>
                        <div className="grid gap-2 @5xl:grid-cols-2">
                          <div>
                            <div className="text-[11px] text-ink-400">{tr('Отдаёт')}</div>
                            {e.ingredients.map((l, k) =>
                              lineEditor(
                                l,
                                (v) => setE({ ...e, ingredients: e.ingredients.map((y, z) => (z === k ? v : y)) }),
                                () => setE({ ...e, ingredients: e.ingredients.filter((_, z) => z !== k) }),
                                cols,
                                `i${k}`,
                              ),
                            )}
                            {!ro && (
                              <Button variant="ghost" onClick={() => setE({ ...e, ingredients: [...e.ingredients, { id: '57', count: '1' }] })}>
                                <Plus size={13} />{' '}{tr('что отдаёт')}
                              </Button>
                            )}
                          </div>
                          <div>
                            <div className="text-[11px] text-ink-400">{tr('Получает')}</div>
                            {e.productions.map((l, k) =>
                              lineEditor(
                                l,
                                (v) => setE({ ...e, productions: e.productions.map((y, z) => (z === k ? v : y)) }),
                                () => setE({ ...e, productions: e.productions.filter((_, z) => z !== k) }),
                                cols,
                                `p${k}`,
                              ),
                            )}
                            {!ro && (
                              <Button variant="ghost" onClick={() => setE({ ...e, productions: [...e.productions, { id: '', count: '1' }] })}>
                                <Plus size={13} />{' '}{tr('что получает')}
                              </Button>
                            )}
                          </div>
                        </div>
                      </div>
                    )
                  })
                : (entries as ShopLine[]).map((l, i) =>
                    lineEditor(
                      l,
                      (v) => setEntries(entries.map((x, j) => (j === i ? v : x))),
                      () => setEntries(entries.filter((_, j) => j !== i)),
                      [
                        { k: 'price', label: tr('цена'), w: 'w-28', ph: tr('из предмета') },
                        { k: 'count', label: tr('запас'), w: 'w-16', ph: '∞' },
                        { k: 'restock_delay', label: tr('пополн., мин'), w: 'w-16' },
                      ],
                      `b${i}`,
                    ),
                  )}
              {!ro && (
                <Button title={tr('Добавить строку в конец списка')}
                  onClick={() =>
                    setEntries([...entries, kind === 'multisell' ? { ingredients: [{ id: '57', count: '1' }], productions: [{ id: '', count: '1' }] } : { id: '' }])
                  }
                >
                  <Plus size={13} />{' '}{tr('Строка')}
                </Button>
              )}
            </div>
          </>
        )}
      </div>
    </div>
  )
}
