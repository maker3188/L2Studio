// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { AlertTriangle, Loader2 } from 'lucide-react'
import { api, ApiError, type NpcCopyResult } from '../api'
import { tr, trx } from '../i18n'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const inp = 'h-8 rounded-md bg-ink-900 px-2 text-[13px] text-ink-100 ring-1 ring-ink-700 focus:outline-none focus:ring-gold-500'

/** create an NPC based on this one — plan first (files to create / change), then create. */
export function NpcCopyPanel(props: { id: number; name: string; title: string | null; onOpen: (id: number) => void; onClose: () => void }) {
  const [newId, setNewId] = useState('')
  const [name, setName] = useState(props.name)
  const [title, setTitle] = useState(props.title ?? '')
  const [html, setHtml] = useState(true)
  const [lists, setLists] = useState(true)
  const [tele, setTele] = useState(true)
  const [res, setRes] = useState<NpcCopyResult | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    api
      .npcFreeId(900200)
      .then((r) => setNewId(String(r.id)))
      .catch(() => setNewId(''))
  }, [props.id])

  const go = async (apply: boolean) => {
    setBusy(true)
    setErr(null)
    try {
      setRes(await api.npcCopy(props.id, { newId: Number(newId), name: name.trim(), title: title.trim(), html, lists, teleports: tele, apply }))
    } catch (e) {
      setErr(errText(e))
    } finally {
      setBusy(false)
    }
  }
  const reset = () => setRes(null)
  const ok = /^\d+$/.test(newId) && name.trim().length > 0

  return (
    <div className="space-y-3 text-[12.5px] text-ink-300">
      <div className="text-[11px] text-ink-500">
        {tr('Копия получает модель этого NPC (displayId), а имя и титул показывает с сервера — клиент править не нужно. Пишется в stats/npcs/custom/studio-npcs.xml. Сначала «План», потом «Создать».')}
      </div>
      <div className="flex flex-wrap items-center gap-2">
        {trx('новый id{0}имя{1}титул', <input title={tr('Свободный id для нового NPC')} value={newId} onChange={(e) => (setNewId(e.target.value), reset())} className={`${inp} w-24`} />, <input title={tr('Имя, которое увидят игроки')} value={name} onChange={(e) => (setName(e.target.value), reset())} className={`${inp} w-52`} />)}
        <input value={title} onChange={(e) => (setTitle(e.target.value), reset())} placeholder={tr('пусто — без титула')} className={`${inp} w-44`} />
      </div>
      <div className="flex flex-wrap items-center gap-4">
        <label className="flex items-center gap-1" title={tr('html/**/<id>.htm и <id>-*.htm')}>
          <input type="checkbox" checked={html} onChange={(e) => (setHtml(e.target.checked), reset())} />{' '}{tr('скопировать диалоги')}
        </label>
        <label className="flex items-center gap-1" title={tr('Магазины и мультиселлы, где этот NPC указан в <npcs>')}>
          <input type="checkbox" checked={lists} onChange={(e) => (setLists(e.target.checked), reset())} />{' '}{tr('пустить в те же магазины')}
        </label>
        <label className="flex items-center gap-1" title="teleporters/**/<id>.xml">
          <input type="checkbox" checked={tele} onChange={(e) => (setTele(e.target.checked), reset())} />{' '}{tr('скопировать телепорты')}
        </label>
      </div>
      <div className="flex items-center gap-2">
        <button title={tr('Показать список изменений. В файлы пока ничего не пишется')} onClick={() => go(false)} disabled={busy || !ok} className="rounded-md bg-ink-700 px-3 py-1.5 text-ink-100 hover:bg-ink-600 disabled:opacity-40">
          {tr('План')}
        </button>
        <button
          onClick={() => go(true)}
          disabled={busy || !ok || !res || res.applied}
          title={!res ? tr('Сначала посмотрите план') : undefined}
          className="rounded-md bg-gold-600 px-3 py-1.5 font-medium text-ink-950 hover:bg-gold-500 disabled:opacity-40"
        >
          {tr('Создать')}
        </button>
        <button title={tr('Закрыть, ничего не записывая')} onClick={props.onClose} className="rounded-md px-2 py-1.5 text-ink-400 hover:text-ink-200">
          {tr('Закрыть')}
        </button>
        {busy && <Loader2 size={14} className="animate-spin" />}
      </div>
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
      {res && (
        <div className="space-y-1 rounded-md bg-ink-900/60 p-2 ring-1 ring-ink-700">
          <div className="font-medium text-ink-200">{res.applied ? tr('Создано: NPC #{0}', res.id) : tr('План для NPC #{0}', res.id)}</div>
          {res.plan.map((p, i) => (
            <div key={i} className="text-[11.5px]">
              <span className="text-ink-400">{p.action}:</span> <span className="font-mono text-ink-200">{p.file}</span>
            </div>
          ))}
          {res.warnings.map((w, i) => (
            <div key={i} className="flex items-start gap-1 text-[11.5px] text-amber-300">
              <AlertTriangle size={12} className="mt-0.5 shrink-0" /> {w}
            </div>
          ))}
          {res.errors?.map((e, i) => (
            <div key={i} className="text-[11.5px] text-red-300">
              {e}
            </div>
          ))}
          {res.next?.map((n, i) => (
            <div key={i} className={`text-[11.5px] ${/^(ВНИМАНИЕ|WARNING|ATENÇÃO)/.test(n) ? 'text-amber-300' : 'text-emerald-300/90'}`}>
              {n}
            </div>
          ))}
          {res.applied && (
            <button onClick={() => props.onOpen(res.id)} className="mt-1 rounded-md bg-ink-700 px-2.5 py-1 text-ink-100 hover:bg-ink-600">
              {trx('Открыть NPC #{0}', res.id)}
            </button>
          )}
        </div>
      )}
    </div>
  )
}
