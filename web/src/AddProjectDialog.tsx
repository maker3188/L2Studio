// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { FolderSearch, Loader2, RefreshCw, X } from 'lucide-react'
import { api, ApiError, type ProjectCandidate } from './api'
import { PathPicker, type PathDef } from './SettingsView'
import { Badge, Button, useToast } from './ui'
import { tr, trx } from './i18n'

const SERVER: PathDef = { key: 'serverDir', label: tr('Папка сервера'), hint: '' }
const CLIENT: PathDef = { key: 'clientDir', label: tr('Папка клиента'), hint: '' }

/**
 * "Add project": the studio looks for servers and clients on the disks, says what each one is, and the user ticks a pair
 * (or points at folders by hand). Nothing is written until "Создать и открыть".
 */
export function AddProjectDialog(props: { onClose: () => void; onCreate: (req: { name: string; serverDir: string; clientDir: string }) => void }) {
  const toast = useToast()
  const [servers, setServers] = useState<ProjectCandidate[]>([])
  const [clients, setClients] = useState<ProjectCandidate[]>([])
  const [scanning, setScanning] = useState(true)
  const [server, setServer] = useState('')
  const [client, setClient] = useState('')
  const [name, setName] = useState('')
  const [pick, setPick] = useState<'server' | 'client' | null>(null)

  const scan = () => {
    setScanning(true)
    api
      .projectScan()
      .then((s) => {
        setServers(s.servers)
        setClients(s.clients)
        // the only candidate of its kind is the obvious choice
        const [s0, c0] = [s.servers[0], s.clients[0]]
        if (s.servers.length === 1 && s0 && !s0.usedBy?.length) setServer(s0.path)
        if (s.clients.length === 1 && c0 && !c0.usedBy?.length) setClient(c0.path)
      })
      .catch((e) => toast('err', e instanceof ApiError ? e.message : String(e)))
      .finally(() => setScanning(false))
  }
  useEffect(scan, []) // eslint-disable-line react-hooks/exhaustive-deps

  const picked = async (kind: 'server' | 'client', path: string) => {
    setPick(null)
    try {
      const c = await api.projectInspect(kind, path)
      if (c.problem) {
        toast('err', `${kind === 'server' ? tr('Сервер') : tr('Клиент')}: ${c.problem}`)
        return
      }
      const add = (l: ProjectCandidate[]) => (l.some((x) => x.path.toLowerCase() === c.path.toLowerCase()) ? l : [c, ...l])
      if (kind === 'server') {
        setServers(add)
        setServer(c.path)
      } else {
        setClients(add)
        setClient(c.path)
      }
    } catch (e) {
      toast('err', e instanceof ApiError ? e.message : String(e))
    }
  }

  const base = (p: string) => p.replace(/[\\/]+$/, '').split(/[\\/]/).pop() || p
  const suggested = name.trim() || (server ? base(server) : client ? base(client) : '')

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4" onMouseDown={props.onClose}>
      <div className="flex max-h-[88vh] w-full max-w-2xl flex-col rounded-lg bg-ink-850 ring-1 ring-ink-600" onMouseDown={(e) => e.stopPropagation()}>
        <div className="flex items-center gap-2 border-b border-ink-700 px-4 py-2.5">
          <div className="flex-1 text-sm font-medium text-ink-100">{tr('Добавить проект')}</div>
          <button title={tr('Закрыть')} onClick={props.onClose} className="text-ink-400 hover:text-ink-100">
            <X size={16} />
          </button>
        </div>

        <div className="space-y-4 overflow-y-auto px-4 py-3">
          <p className="text-xs leading-relaxed text-ink-300">
            {tr('Проект — это один сервер и один клиент. Студия нашла на дисках то, что похоже на них. Отметьте нужные или выберите папки вручную. У проекта будут свои настройки, журнал правок и бэкапы.')}
          </p>

          <Section
            title={tr('Сервер')}
            list={servers}
            value={server}
            onChange={setServer}
            scanning={scanning}
            empty={tr('Сервер на дисках не найден. Выберите его папку вручную (внутри должны быть game, login, libs).')}
            onBrowse={() => setPick('server')}
          />
          <Section
            title={tr('Клиент')}
            list={clients}
            value={client}
            onChange={setClient}
            scanning={scanning}
            empty={tr('Клиент на дисках не найден. Выберите его папку вручную (внутри должны быть system и SysTextures).')}
            onBrowse={() => setPick('client')}
          />

          <label className="block text-xs text-ink-300">
            {tr('Имя проекта')}
            <input
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder={suggested || tr('Например: Тестовый x55')}
              className="mt-1 h-8 w-full rounded bg-ink-900 px-2.5 text-[13px] text-ink-100 ring-1 ring-ink-600 outline-none focus:ring-gold-500"
            />
          </label>
        </div>

        <div className="flex items-center gap-2 border-t border-ink-700 px-4 py-2.5">
          <Button onClick={scan} disabled={scanning} title={tr('Искать на дисках заново')}>
            {scanning ? <Loader2 size={14} className="animate-spin" /> : <RefreshCw size={14} />}{' '}{tr('Искать заново')}
          </Button>
          <div className="flex-1 text-[11px] text-ink-400">{tr('Студия перезапустится и откроет новый проект. Файлы сервера и клиента она не меняет.')}</div>
          <Button title={tr('Закрыть, ничего не записывая')} onClick={props.onClose}>{tr('Отмена')}</Button>
          <Button title={tr('Добавить проект в список и сразу перейти в него')} variant="primary" disabled={!suggested} onClick={() => props.onCreate({ name: name.trim(), serverDir: server, clientDir: client })}>
            {tr('Создать и открыть')}
          </Button>
        </div>
      </div>

      {pick && <PathPicker def={pick === 'server' ? SERVER : CLIENT} start="" onClose={() => setPick(null)} onPick={(p) => void picked(pick, p)} />}
    </div>
  )
}

function Section(props: {
  title: string
  list: ProjectCandidate[]
  value: string
  onChange: (v: string) => void
  scanning: boolean
  empty: string
  onBrowse: () => void
}) {
  return (
    <div>
      <div className="mb-1.5 flex items-center gap-2">
        <div className="text-[13px] font-medium text-ink-100">{props.title}</div>
        {props.scanning && (
          <span className="flex items-center gap-1 text-[11px] text-ink-400">
            <Loader2 size={11} className="animate-spin" />{' '}{tr('ищу на дисках…')}
          </span>
        )}
        <span className="flex-1" />
        <button title={tr('Указать папку самому, если её нет в списке найденных')} onClick={props.onBrowse} className="flex items-center gap-1 text-[11px] text-gold-300 hover:text-gold-200">
          <FolderSearch size={12} />{' '}{tr('Выбрать папку…')}
        </button>
      </div>
      <div className="space-y-1.5">
        {props.list.map((c) => {
          const on = props.value.toLowerCase() === c.path.toLowerCase()
          return (
            <button
              key={c.path}
              onClick={() => props.onChange(on ? '' : c.path)}
              className={`block w-full rounded-md px-3 py-2 text-left ring-1 transition-colors ${on ? 'bg-gold-900/40 ring-gold-600/60' : 'bg-ink-800 ring-ink-600 hover:ring-ink-500'}`}
            >
              <div className="flex items-center gap-2">
                <span className={`size-3 shrink-0 rounded-full ring-1 ${on ? 'bg-gold-400 ring-gold-300' : 'ring-ink-500'}`} />
                <span className="truncate text-[13px] text-ink-100">{c.name}</span>
                {c.what && <span className="truncate text-[11px] text-ink-300">{c.what}{c.chronicle ? ` · ${c.chronicle}` : ''}</span>}
                <span className="flex-1" />
                {c.chronicle !== undefined && c.supported !== undefined && c.chronicle !== '' && (
                  <Badge tone={c.supported ? 'green' : 'neutral'}>{c.supported ? tr('Проверено') : tr('Не проверялось')}</Badge>
                )}
              </div>
              <div className="mt-0.5 truncate pl-5 font-mono text-[11px] text-ink-400">{c.path}</div>
              {!!c.usedBy?.length && <div className="pl-5 text-[11px] text-amber-300">{trx('Уже в проекте: {0}', c.usedBy.join(', '))}</div>}
            </button>
          )
        })}
        {!props.scanning && props.list.length === 0 && <div className="rounded-md bg-ink-800 px-3 py-2 text-xs text-ink-400 ring-1 ring-ink-700">{props.empty}</div>}
      </div>
    </div>
  )
}
