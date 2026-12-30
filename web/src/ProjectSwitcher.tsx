// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useRef, useState } from 'react'
import { Check, ChevronsUpDown, FolderOpen, Loader2, Pencil, Plus, Trash2, X } from 'lucide-react'
import { api, ApiError, type ProjectList } from './api'
import { useToast } from './ui'
import { AddProjectDialog } from './AddProjectDialog'
import { tr } from './i18n'
import { allowLeave } from './nav/nav'

const base = (p: string) => p.replace(/[\\/]+$/, '').split(/[\\/]/).pop() || p

/**
 * Project = one server + one client the studio works with. Each project keeps its own settings, journal, backups and caches.
 * Switching restarts the service (the window reloads by itself once the new process answers).
 */
export function ProjectSwitcher({ serverOnline }: { serverOnline: boolean }) {
  const toast = useToast()
  const [list, setList] = useState<ProjectList | null>(null)
  const [open, setOpen] = useState(false)
  const [busy, setBusy] = useState<string | null>(null)
  const [wizard, setWizard] = useState(false)
  const [name, setName] = useState('')
  const [editId, setEditId] = useState<string | null>(null)
  const box = useRef<HTMLDivElement>(null)

  const load = useCallback(() => {
    api
      .projects()
      .then(setList)
      .catch(() => undefined)
  }, [])
  useEffect(() => load(), [load])

  useEffect(() => {
    if (!open) return
    const h = (e: MouseEvent) => {
      if (box.current && !box.current.contains(e.target as Node)) setOpen(false)
    }
    document.addEventListener('mousedown', h)
    return () => document.removeEventListener('mousedown', h)
  }, [open])

  const cur = list?.projects.find((p) => p.active)

  /** Waits for the restarted service (a new pid) and reloads the window. */
  const restarted = async (before: number | undefined, label: string) => {
    setBusy(label)
    const t0 = Date.now()
    for (;;) {
      await new Promise((r) => setTimeout(r, 700))
      const p = await api.ping().catch(() => null)
      if (p && p.pid !== before) {
        allowLeave()
        window.location.reload()
        return
      }
      if (Date.now() - t0 > 60000) break
    }
    setBusy(null)
    toast('err', tr('Студия не перезапустилась за минуту — запустите её ярлыком'))
  }

  const run = async (label: string, fn: () => Promise<unknown>) => {
    const before = (await api.ping().catch(() => null))?.pid
    try {
      await fn()
    } catch (e) {
      toast('err', e instanceof ApiError ? e.message : String(e))
      return
    }
    await restarted(before, label)
  }

  const switchTo = (id: string, title: string) => {
    if (!window.confirm(tr('Открыть проект «{0}»?\n\nСтудия перезапустится: несохранённые правки (например, черновик DAT) пропадут.{1}', title, serverOnline ? tr('\nСервер, запущенный из студии, продолжит работать.') : ''))) return
    setOpen(false)
    void run(tr('Открываю проект «{0}»…', title), () => api.projectSwitch(id))
  }

  const create = (req: { name: string; serverDir: string; clientDir: string }) => {
    setWizard(false)
    setOpen(false)
    void run(tr('Создаю проект{0}…', req.name ? ` «${req.name}»` : ''), () => api.projectCreate(req))
  }

  const rename = async (id: string) => {
    const n = name.trim()
    if (!n) return
    try {
      setList(await api.projectRename(id, n))
      setEditId(null)
      setName('')
    } catch (e) {
      toast('err', e instanceof ApiError ? e.message : String(e))
    }
  }

  const remove = async (id: string, title: string) => {
    if (!window.confirm(tr('Убрать проект «{0}» из списка?\n\nФайлы проекта (журнал правок, бэкапы, копии базы) останутся на диске. Сервер и клиент студия не трогает.', title))) return
    try {
      const res = await api.projectRemove(id)
      setList(res)
      toast('ok', tr('Проект убран из списка. Его файлы: {0}', res.leftOnDisk ?? ''))
    } catch (e) {
      toast('err', e instanceof ApiError ? e.message : String(e))
    }
  }

  return (
    <div ref={box} className="relative mx-3 mb-2">
      <button
        onClick={() => {
          setOpen((o) => !o)
          load()
        }}
        title={cur ? tr('Сервер: {0}\nКлиент: {1}', cur.serverDir || tr('не выбран'), cur.clientDir || tr('не выбран')) : tr('Проекты')}
        className="flex h-9 w-full items-center gap-2 rounded-md bg-ink-800 px-2.5 text-left ring-1 ring-ink-600 hover:ring-ink-500"
      >
        <FolderOpen size={14} className="shrink-0 text-gold-400" />
        <span className="min-w-0 flex-1">
          <span className="block truncate text-[12px] leading-tight text-ink-100">{cur?.name ?? tr('Проект')}</span>
          <span className="block truncate text-[10px] leading-tight text-ink-400">{cur?.serverDir ? base(cur.serverDir) : tr('сервер не выбран')}</span>
        </span>
        <ChevronsUpDown size={13} className="shrink-0 text-ink-400" />
      </button>

      {open && list && (
        <div className="absolute top-10 right-0 left-0 z-40 rounded-lg bg-ink-800 p-1.5 shadow-2xl ring-1 ring-ink-500">
          <div className="px-2 pt-1 pb-1.5 text-[10px] tracking-wide text-ink-400 uppercase">{tr('Проекты (сервер + клиент)')}</div>
          {list.projects.map((p) => (
            <div key={p.id} className={`group rounded-md px-2 py-1.5 ${p.active ? 'bg-gold-900/40' : 'hover:bg-ink-700'}`}>
              {editId === p.id ? (
                <div className="flex items-center gap-1">
                  <input title={tr('Имя проекта: Enter — сохранить, Esc — отмена')}
                    autoFocus
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter') void rename(p.id)
                      if (e.key === 'Escape') setEditId(null)
                    }}
                    className="h-6 min-w-0 flex-1 rounded bg-ink-900 px-1.5 text-xs text-ink-100 ring-1 ring-ink-500 outline-none"
                  />
                  <button title={tr('Сохранить')} onClick={() => void rename(p.id)} className="text-emerald-400">
                    <Check size={14} />
                  </button>
                  <button title={tr('Отмена')} onClick={() => setEditId(null)} className="text-ink-400">
                    <X size={14} />
                  </button>
                </div>
              ) : (
                <div className="flex items-center gap-1.5">
                  <button
                    className="min-w-0 flex-1 text-left"
                    disabled={p.active}
                    onClick={() => switchTo(p.id, p.name)}
                    title={tr('Сервер: {0}\nКлиент: {1}\nФайлы проекта: {2}', p.serverDir || '—', p.clientDir || '—', p.dir)}
                  >
                    <span className={`flex items-center gap-1 truncate text-[12px] ${p.active ? 'text-gold-300' : 'text-ink-100'}`}>
                      {p.active && <Check size={12} />}
                      {p.name}
                    </span>
                    <span className="block truncate text-[10px] text-ink-400">
                      {p.serverDir ? base(p.serverDir) : tr('сервер не выбран')} · {p.clientDir ? base(p.clientDir) : tr('клиент не выбран')}
                    </span>
                  </button>
                  <button
                    title={tr('Переименовать')}
                    onClick={() => {
                      setEditId(p.id)
                      setName(p.name)
                    }}
                    className="hidden text-ink-400 hover:text-ink-100 group-hover:block"
                  >
                    <Pencil size={12} />
                  </button>
                  {!p.active && list.projects.length > 1 && (
                    <button title={tr('Убрать из списка')} onClick={() => void remove(p.id, p.name)} className="hidden text-ink-400 hover:text-red-300 group-hover:block">
                      <Trash2 size={12} />
                    </button>
                  )}
                </div>
              )}
            </div>
          ))}
          <div className="mt-1 border-t border-ink-700 pt-1.5">
            <button title={tr('Ещё один сервер или клиент: у каждого проекта свои папки и своя история')}
              onClick={() => {
                setOpen(false)
                setWizard(true)
              }}
              className="flex h-7 w-full items-center gap-1.5 rounded px-2 text-xs text-ink-200 hover:bg-ink-700"
            >
              <Plus size={13} />{' '}{tr('Добавить проект…')}
            </button>
            <div className="px-2 pt-1 text-[10px] leading-snug text-ink-500">{tr('У каждого проекта свои настройки, журнал и бэкапы. Сервер и клиент выбираются при добавлении проекта.')}</div>
          </div>
        </div>
      )}

      {wizard && <AddProjectDialog onClose={() => setWizard(false)} onCreate={create} />}

      {busy && (
        <div className="fixed inset-0 z-[100] grid place-items-center bg-ink-950/80">
          <div className="flex items-center gap-3 rounded-lg bg-ink-800 px-5 py-4 text-sm text-ink-100 shadow-2xl ring-1 ring-ink-500">
            <Loader2 size={18} className="animate-spin text-gold-400" />
            {busy}
          </div>
        </div>
      )}
    </div>
  )
}
