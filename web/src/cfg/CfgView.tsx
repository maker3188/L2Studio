// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useMemo, useState } from 'react'
import { Loader2, RotateCcw, Save, SlidersHorizontal, Undo2 } from 'lucide-react'
import { api, ApiError, type CfgEntry, type CfgFile } from '../api'
import { Badge, Button, Empty, useToast } from '../ui'
import { ApplyLive } from '../server/ApplyLive'
import { tr, trx } from '../i18n'
import { useDirty, useTab, useTabPlace, useReload, useSaveKey } from '../nav/nav'
import type { Place } from '../nav/model'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))

export function CfgView({ jump }: { jump: Place & { token: number } }) {
  const toast = useToast()
  const [files, setFiles] = useState<CfgFile[]>([])
  const [fq, setFq] = useState('')
  const [onlyChanged, setOnlyChanged] = useState(false)
  const [sel, setSel] = useState<string | null>(null)
  const [data, setData] = useState<{ hash: string; hasDefault: boolean; entries: CfgEntry[] } | null>(null)
  const [edits, setEdits] = useState<Record<string, string>>({})
  const [kq, setKq] = useState('')
  const [onlyDiff, setOnlyDiff] = useState(false)
  const [saving, setSaving] = useState(false)

  const loadFiles = useCallback(() => {
    api.cfgFiles().then((r) => setFiles(r.files)).catch((e) => toast('err', errText(e)))
  }, [toast])
  useEffect(loadFiles, [loadFiles])
  const tab = useTab()

  const open = useCallback(
    (path: string) => {
      setSel(path)
      setEdits({})
      setData(null)
      api.cfgFile(path).then(setData).catch((e) => toast('err', errText(e)))
    },
    [toast],
  )

  useEffect(() => {
    if (jump.path) open(jump.path)
    else {
      setSel(null)
      setData(null)
      setEdits({})
    }
    setKq(jump.q ?? '')
  }, [jump, open])
  useTabPlace(sel ? { mod: 'cfg', path: sel } : null, sel)
  useDirty(Object.keys(edits).length > 0)
  useReload(() => {
    loadFiles()
    if (sel) api.cfgFile(sel).then(setData).catch((e) => toast('err', errText(e)))
  })

  const shownFiles = files.filter((f) => f.path.toLowerCase().includes(fq.toLowerCase()) && (!onlyChanged || f.changed > 0))
  const dirtyKeys = Object.keys(edits)
  const entries = useMemo(() => {
    if (!data) return []
    const t = kq.toLowerCase()
    return data.entries.filter(
      (e) =>
        (!t || e.key.toLowerCase().includes(t) || e.comment.toLowerCase().includes(t)) &&
        (!onlyDiff || (e.default !== null && (edits[e.key] ?? e.value) !== e.default)),
    )
  }, [data, kq, onlyDiff, edits])

  const save = async () => {
    if (!sel || !data || dirtyKeys.length === 0) return
    setSaving(true)
    try {
      const r = await api.cfgSet(sel, edits, data.hash)
      toast('ok', tr('Сохранено {0} знач. в {1}', r.changed, sel), {
        label: tr('Отменить'),
        run: () =>
          api
            .undo(r.history.id)
            .then(() => {
              toast('info', tr('Отменено'))
              open(sel)
              loadFiles()
            })
            .catch((e: unknown) => toast('err', errText(e))),
      })
      open(sel)
      loadFiles()
    } catch (e) {
      toast('err', errText(e))
    } finally {
      setSaving(false)
    }
  }
  useSaveKey(() => {
    if (dirtyKeys.length > 0 && !saving) void save()
  })

  return (
    <div className="flex h-full">
      <div className="side-list flex w-72 shrink-0 flex-col border-r border-ink-700">
        <div className="space-y-2 p-2">
          <input value={fq} onChange={(e) => setFq(e.target.value)} placeholder={tr('Файлы настроек ({0})…', files.length)} className="h-8 w-full rounded bg-ink-900 px-2 text-xs text-ink-100 ring-1 ring-ink-600" />
          <label className="flex items-center gap-1.5 text-xs text-ink-300">
            <input type="checkbox" checked={onlyChanged} onChange={(e) => setOnlyChanged(e.target.checked)} />{' '}{tr('только изменённые мной')}
          </label>
        </div>
        <div className="min-h-0 flex-1 overflow-auto">
          {shownFiles.map((f) => (
            <button
              key={f.path}
              onClick={() => tab.leave({ mod: 'cfg', path: f.path }, () => open(f.path))}
              className={`flex w-full items-center justify-between gap-2 px-3 py-1.5 text-left text-xs ${sel === f.path ? 'bg-gold-900/70 text-gold-300' : 'text-ink-200 hover:bg-ink-800'}`}
            >
              <span className="truncate">{f.path}</span>
              {f.changed > 0 && <Badge tone="gold">{f.changed}</Badge>}
            </button>
          ))}
        </div>
      </div>

      <div className="flex min-w-0 flex-1 flex-col">
        {!sel ? (
          <Empty icon={<SlidersHorizontal size={30} />} title={tr('Настройки сервера')}>
            {tr('Выберите файл слева. Золотой значок — сколько параметров отличается от стандартных значений сборки. Рейты — в Rates.ini, заточка и дроп — в соответствующих файлах.')}
          </Empty>
        ) : !data ? (
          <Empty icon={<Loader2 size={28} className="animate-spin" />} title={tr('Загрузка…')} />
        ) : (
          <>
            <div className="flex flex-wrap items-center gap-2 border-b border-ink-700 p-2">
              <span className="text-sm font-semibold text-ink-100">{sel}</span>
              <Badge>{trx('{0} параметров', data.entries.length)}</Badge>
              <input value={kq} onChange={(e) => setKq(e.target.value)} placeholder={tr('Параметр или слово из описания…')} className="h-7 w-64 rounded bg-ink-900 px-2 text-xs text-ink-100 ring-1 ring-ink-600" />
              {data.hasDefault && (
                <label className="flex items-center gap-1.5 text-xs text-ink-300">
                  <input type="checkbox" checked={onlyDiff} onChange={(e) => setOnlyDiff(e.target.checked)} />{' '}{tr('только отличия от стандарта')}
                </label>
              )}
              <div className="ml-auto flex items-center gap-2">
                <ApplyLive kind="config" label={tr('Применить в игре')} title={tr('Перечитать все конфиги в запущенном гейме (как //reload config). Часть параметров всё равно требует перезапуска.')} />
                <Button title={tr('Вернуть всё как в файле: несохранённые правки пропадут')} onClick={() => setEdits({})} disabled={dirtyKeys.length === 0 || saving}>
                  <Undo2 size={13} />{' '}{tr('Сбросить')}
                </Button>
                <Button title={tr('Записать в файл (Ctrl+S). Отменить можно в «Журнале»')} variant="primary" onClick={() => void save()} disabled={dirtyKeys.length === 0 || saving}>
                  {saving ? <Loader2 size={13} className="animate-spin" /> : <Save size={13} />}{' '}{trx('Сохранить{0}', dirtyKeys.length > 0 ? ` (${dirtyKeys.length})` : '')}
                </Button>
              </div>
            </div>
            <div className="min-h-0 flex-1 overflow-auto">
              {entries.map((e) => {
                const val = edits[e.key] ?? e.value
                const isDiff = e.default !== null && val !== e.default
                return (
                  <div key={e.key} className="border-b border-ink-800 px-4 py-2">
                    <div className="flex items-center gap-3">
                      <span className="w-72 shrink-0 truncate font-mono text-[12.5px] text-ink-100" title={e.key}>{e.key}</span>
                      <input title={tr('Новое значение. Запишется кнопкой «Сохранить», сервер увидит его после перезапуска')}
                        value={val}
                        onChange={(ev) => {
                          const v = ev.target.value
                          setEdits((m) => {
                            const n = { ...m }
                            if (v === e.value) delete n[e.key]
                            else n[e.key] = v
                            return n
                          })
                        }}
                        className={`h-7 w-72 rounded bg-ink-900 px-2 font-mono text-xs text-ink-100 ring-1 outline-none focus:ring-gold-500 ${e.key in edits ? 'ring-gold-500' : 'ring-ink-600'}`}
                      />
                      {isDiff && (
                        <>
                          <Badge tone="gold">{trx('стандарт: {0}', e.default || tr('(пусто)'))}</Badge>
                          <button
                            title={tr('Вернуть стандартное значение')}
                            className="text-ink-400 hover:text-gold-300"
                            onClick={() => setEdits((m) => ({ ...m, [e.key]: e.default ?? '' }))}
                          >
                            <RotateCcw size={13} />
                          </button>
                        </>
                      )}
                    </div>
                    {e.comment && <p className="mt-1 max-w-4xl text-[11.5px] leading-snug whitespace-pre-line text-ink-400">{e.comment}</p>}
                  </div>
                )
              })}
              {entries.length === 0 && <div className="p-6 text-center text-xs text-ink-400">{tr('Ничего не найдено')}</div>}
            </div>
          </>
        )}
      </div>
    </div>
  )
}
