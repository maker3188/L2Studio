// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useMemo, useRef, useState } from 'react'
import { Download, PackageOpen, Upload, TriangleAlert } from 'lucide-react'
import { api, ApiError, type PackApplyResult, type PackPreview, type PackPreviewOp, type PackUnit } from './api'
import { Badge, Button, Seg, useToast } from './ui'
import { tr, trx } from './i18n'

type Tab = 'make' | 'apply'

const KIND: Record<string, string> = { xml: 'XML', file: tr('Файл'), texture: tr('Текстура'), dat: 'DAT' }

const STATUS: Record<PackPreviewOp['status'], { label: string; tone: 'green' | 'blue' | 'gold' | 'red' | 'neutral' }> = {
  ok: { label: tr('можно применить'), tone: 'green' },
  new: { label: tr('новое'), tone: 'green' },
  same: { label: tr('уже есть'), tone: 'neutral' },
  conflict: { label: tr('конфликт'), tone: 'gold' },
  blocked: { label: tr('запрещено'), tone: 'red' },
  missing: { label: tr('нет у вас'), tone: 'red' },
}

export function PacksView({ onChanged }: { onChanged: () => void }) {
  const [tab, setTab] = useState<Tab>('make')
  return (
    <div className="h-full overflow-y-auto p-6">
      <div className="mx-auto max-w-5xl">
        <div className="mb-1 flex items-center gap-3">
          <h1 className="text-lg font-semibold text-ink-100">{tr('Пакеты правок')}</h1>
          <Seg
            value={tab}
            onChange={setTab}
            options={[
              { value: 'make', label: tr('Собрать пакет') },
              { value: 'apply', label: tr('Применить пакет') },
            ]}
          />
        </div>
        <p className="mb-4 text-xs text-ink-400">
          {trx('Пакет — один файл {0} с вашими правками (предметы, NPC, скиллы, HTML, текстуры). Его можно передать другому админу и применить на его сервере: чужие правки он не потеряет, а всё применённое попадёт в журнал и отменяется.', <code>.l2pack</code>)}
        </p>
        {tab === 'make' ? <MakePack /> : <ApplyPack onChanged={onChanged} />}
      </div>
    </div>
  )
}

function MakePack() {
  const toast = useToast()
  const [units, setUnits] = useState<PackUnit[] | null>(null)
  const [sel, setSel] = useState<Set<string>>(new Set())
  const [name, setName] = useState('')
  const [author, setAuthor] = useState('')
  const [description, setDescription] = useState('')
  const [busy, setBusy] = useState(false)

  const load = () =>
    api
      .packCandidates()
      .then((r) => {
        setUnits(r.units)
        setSel(new Set(r.units.filter((u) => u.supported).map((u) => u.id)))
      })
      .catch((e: unknown) => toast('err', e instanceof ApiError ? e.message : String(e)))
  useEffect(() => {
    void load()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const supported = useMemo(() => (units ?? []).filter((u) => u.supported), [units])

  const make = async () => {
    setBusy(true)
    try {
      const { blob, filename } = await api.packBuild({ name: name.trim() || tr('Мои правки'), author: author.trim(), description: description.trim() }, [...sel])
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = filename
      a.click()
      URL.revokeObjectURL(url)
      toast('ok', tr('Пакет собран: {0} правок, {1} КБ', sel.size, (blob.size / 1024).toFixed(0)))
    } catch (e) {
      toast('err', e instanceof ApiError ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  if (units === null) return null
  if (!units.length)
    return (
      <div className="rounded-lg bg-ink-850 p-6 text-sm text-ink-300 ring-1 ring-ink-700">
        {tr('В журнале нет правок, которые можно положить в пакет. Сначала измените что-нибудь в студии (предмет, NPC, HTML, текстуру) — потом вернитесь сюда.')}
      </div>
    )

  return (
    <div className="space-y-4">
      <div className="overflow-hidden rounded-lg ring-1 ring-ink-700">
        <table className="w-full text-left text-[13px]">
          <thead className="bg-ink-850 text-xs text-ink-400">
            <tr>
              <th className="w-10 px-3 py-2">
                <input title={tr('Отметить всё или снять отметки')}
                  type="checkbox"
                  checked={supported.length > 0 && supported.every((u) => sel.has(u.id))}
                  onChange={(e) => setSel(e.target.checked ? new Set(supported.map((u) => u.id)) : new Set())}
                />
              </th>
              <th className="px-3 py-2 font-medium">{tr('Что')}</th>
              <th className="px-3 py-2 font-medium">{tr('Тип')}</th>
              <th className="px-3 py-2 font-medium">{tr('Где')}</th>
            </tr>
          </thead>
          <tbody>
            {units.map((u) => (
              <tr key={u.id} className="border-t border-ink-700">
                <td className="px-3 py-2">
                  <input title={tr('Включить в пакет')}
                    type="checkbox"
                    disabled={!u.supported}
                    checked={sel.has(u.id)}
                    onChange={(e) => {
                      const n = new Set(sel)
                      if (e.target.checked) n.add(u.id)
                      else n.delete(u.id)
                      setSel(n)
                    }}
                  />
                </td>
                <td className={`px-3 py-2 ${u.supported ? 'text-ink-100' : 'text-ink-400'}`}>
                  {u.label}
                  {!u.supported && <div className="text-xs text-ink-500">{u.reason}</div>}
                </td>
                <td className="px-3 py-2">
                  <Badge>{KIND[u.kind] ?? u.kind}</Badge>
                </td>
                <td className="px-3 py-2 text-xs text-ink-400">{u.file}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <div className="grid gap-3 @md:grid-cols-2">
        <label className="text-xs text-ink-400">
          {tr('Название')}
          <input className="mt-1 h-8 w-full rounded-md bg-ink-800 px-2 text-[13px] text-ink-100 ring-1 ring-ink-600" value={name} onChange={(e) => setName(e.target.value)} placeholder={tr('Например: Новые мечи x55')} />
        </label>
        <label className="text-xs text-ink-400">
          {tr('Автор')}
          <input className="mt-1 h-8 w-full rounded-md bg-ink-800 px-2 text-[13px] text-ink-100 ring-1 ring-ink-600" value={author} onChange={(e) => setAuthor(e.target.value)} />
        </label>
        <label className="text-xs text-ink-400 @md:col-span-2">
          {tr('Описание')}
          <textarea className="mt-1 h-16 w-full rounded-md bg-ink-800 px-2 py-1 text-[13px] text-ink-100 ring-1 ring-ink-600" value={description} onChange={(e) => setDescription(e.target.value)} />
        </label>
      </div>
      <div className="flex items-center gap-3">
        <Button title={tr('Собрать отмеченное в один файл .l2pack: его можно перенести на другой сервер')} variant="primary" disabled={busy || sel.size === 0} onClick={() => void make()}>
          <Download size={14} />{' '}{trx('Собрать пакет ({0})', sel.size)}
        </Button>
        <span className="text-xs text-ink-400">{tr('Пакет скачается как файл .l2pack. В него попадает только то, что вы отметили.')}</span>
      </div>
    </div>
  )
}

function ApplyPack({ onChanged }: { onChanged: () => void }) {
  const toast = useToast()
  const input = useRef<HTMLInputElement>(null)
  const [pv, setPv] = useState<PackPreview | null>(null)
  const [sel, setSel] = useState<Set<string>>(new Set())
  const [overwrite, setOverwrite] = useState<Set<string>>(new Set())
  const [result, setResult] = useState<PackApplyResult | null>(null)
  const [busy, setBusy] = useState(false)

  const open = async (f: File) => {
    setBusy(true)
    setResult(null)
    try {
      const p = await api.packPreview(f)
      setPv(p)
      setSel(new Set(p.ops.filter((o) => o.status === 'ok' || o.status === 'new').map((o) => o.id)))
      setOverwrite(new Set())
    } catch (e) {
      setPv(null)
      toast('err', e instanceof ApiError ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const apply = async () => {
    if (!pv) return
    setBusy(true)
    try {
      // conflicts are applied only for rows the admin explicitly ticked as "overwrite"
      const safe = [...sel].filter((id) => !overwrite.has(id))
      const r1 = safe.length ? await api.packApply(pv.token, safe, false) : { applied: 0, results: [] }
      const ow = [...overwrite].filter((id) => sel.has(id))
      const r2 = ow.length ? await api.packApply(pv.token, ow, true) : { applied: 0, results: [] }
      const r = { applied: r1.applied + r2.applied, results: [...r1.results, ...r2.results] }
      setResult(r)
      toast('ok', tr('Применено правок: {0}. Всё в журнале, отмена — там же.', r.applied))
      onChanged()
    } catch (e) {
      toast('err', e instanceof ApiError ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const ops = pv?.ops ?? []
  const forbidden = ops.filter((o) => o.status === 'blocked').length

  return (
    <div className="space-y-4">
      <input
        ref={input}
        type="file"
        accept=".l2pack,.zip"
        className="hidden"
        onChange={(e) => {
          const f = e.target.files?.[0]
          e.target.value = ''
          if (f) void open(f)
        }}
      />
      <div
        className="flex items-center gap-3 rounded-lg border border-dashed border-ink-600 bg-ink-850 p-5"
        onDragOver={(e) => e.preventDefault()}
        onDrop={(e) => {
          e.preventDefault()
          const f = e.dataTransfer.files[0]
          if (f) void open(f)
        }}
      >
        <PackageOpen size={22} className="text-gold-300" />
        <div className="flex-1 text-sm text-ink-300">{trx('Выберите файл пакета {0} или перетащите его сюда. Пока вы не нажмёте «Применить», ничего не меняется.', <code>.l2pack</code>)}</div>
        <Button title={tr('Открыть пакет и посмотреть, что внутри. Применится только отмеченное')} variant="primary" disabled={busy} onClick={() => input.current?.click()}>
          <Upload size={14} />{' '}{tr('Выбрать файл…')}
        </Button>
      </div>

      {pv && (
        <>
          <div className="rounded-lg bg-ink-850 p-4 ring-1 ring-ink-700">
            <div className="text-sm font-semibold text-ink-100">{pv.name || tr('Без названия')}</div>
            <div className="mt-0.5 text-xs text-ink-400">
              {pv.author ? tr('Автор: {0} · ', pv.author) : ''}
              {pv.created.replace('T', ' ')} · L2 Studio {pv.studio}
              {pv.target.server ? ` · ${pv.target.server} ${pv.target.chronicle ?? ''}` : ''}
            </div>
            {pv.description && <p className="mt-2 text-[13px] text-ink-200">{pv.description}</p>}
          </div>
          {pv.warnings.map((w) => (
            <div key={w} className="flex items-start gap-2 rounded-lg bg-gold-500/10 p-3 text-[13px] text-gold-300">
              <TriangleAlert size={16} className="mt-0.5 shrink-0" /> {w}
            </div>
          ))}
          {forbidden > 0 && (
            <div className="flex items-start gap-2 rounded-lg bg-red-500/10 p-3 text-[13px] text-red-300">
              <TriangleAlert size={16} className="mt-0.5 shrink-0" />{' '}{trx('В пакете есть {0} запрещённых правок (например скрипты или конфиги). Студия их не применит. Если вы не знаете автора пакета — не применяйте его.', forbidden)}
            </div>
          )}
          <div className="overflow-hidden rounded-lg ring-1 ring-ink-700">
            <table className="w-full text-left text-[13px]">
              <thead className="bg-ink-850 text-xs text-ink-400">
                <tr>
                  <th className="w-10 px-3 py-2" />
                  <th className="px-3 py-2 font-medium">{tr('Что')}</th>
                  <th className="px-3 py-2 font-medium">{tr('Где')}</th>
                  <th className="px-3 py-2 font-medium">{tr('Состояние')}</th>
                  <th className="px-3 py-2 font-medium">{tr('При конфликте')}</th>
                </tr>
              </thead>
              <tbody>
                {ops.map((o) => {
                  const can = o.status === 'ok' || o.status === 'new' || o.status === 'conflict'
                  return (
                    <tr key={o.id} className="border-t border-ink-700">
                      <td className="px-3 py-2">
                        <input title={tr('Применить эту часть пакета')}
                          type="checkbox"
                          disabled={!can}
                          checked={sel.has(o.id)}
                          onChange={(e) => {
                            const n = new Set(sel)
                            if (e.target.checked) n.add(o.id)
                            else n.delete(o.id)
                            setSel(n)
                          }}
                        />
                      </td>
                      <td className="px-3 py-2 text-ink-100">{o.label}</td>
                      <td className="px-3 py-2 text-xs text-ink-400">{o.file}</td>
                      <td className="px-3 py-2">
                        <Badge tone={STATUS[o.status].tone}>{STATUS[o.status].label}</Badge>
                        {o.detail && <div className="mt-0.5 text-xs text-ink-400">{o.detail}</div>}
                      </td>
                      <td className="px-3 py-2">
                        {o.status === 'conflict' && (
                          <label className="flex items-center gap-1.5 text-xs text-gold-300">
                            <input
                              type="checkbox"
                              checked={overwrite.has(o.id)}
                              onChange={(e) => {
                                const n = new Set(overwrite)
                                const s2 = new Set(sel)
                                if (e.target.checked) {
                                  n.add(o.id)
                                  s2.add(o.id)
                                } else n.delete(o.id)
                                setOverwrite(n)
                                setSel(s2)
                              }}
                            />
                            {tr('перезаписать')}
                          </label>
                        )}
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
          <div className="flex items-center gap-3">
            <Button title={tr('Записать показанные изменения в файлы. Отменить можно в «Журнале»')} variant="primary" disabled={busy || sel.size === 0} onClick={() => void apply()}>
              {trx('Применить ({0})', sel.size)}
            </Button>
            <span className="text-xs text-ink-400">{tr('Перед каждой записью делается бэкап. Конфликтные строки применяются только с галкой «перезаписать».')}</span>
          </div>
        </>
      )}

      {result && (
        <div className="rounded-lg bg-ink-850 p-4 ring-1 ring-ink-700">
          <div className="mb-2 text-sm font-semibold text-ink-100">{trx('Результат: применено {0}', result.applied)}</div>
          <ul className="space-y-1 text-[13px]">
            {result.results.map((r) => (
              <li key={r.id} className="flex items-center gap-2">
                <Badge tone={r.result === 'applied' ? 'green' : r.result === 'error' ? 'red' : 'neutral'}>{r.result === 'applied' ? tr('готово') : r.result === 'error' ? tr('ошибка') : tr('пропущено')}</Badge>
                <span className="text-ink-200">{r.label}</span>
                {r.detail && <span className="text-xs text-ink-400">— {r.detail}</span>}
              </li>
            ))}
          </ul>
          <p className="mt-2 text-xs text-ink-400">{tr('Чтобы изменения подхватил работающий сервер: «Применить в игре» (//reload) или перезапуск. Правки текстур видны после перезапуска клиента.')}</p>
        </div>
      )}
    </div>
  )
}
