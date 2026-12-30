// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useState } from 'react'
import { Loader2, Play, RefreshCw, Square } from 'lucide-react'
import { api, ApiError, type SandboxState } from '../api'
import { Badge, Button } from '../ui'
import { tr, trx } from '../i18n'
import { useTabInterval } from '../nav/nav'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const TONE: Record<string, 'green' | 'gold' | 'neutral'> = { running: 'green', starting: 'gold', stopped: 'neutral' }
const LABEL: Record<string, string> = { running: tr('работает'), starting: tr('запускается'), stopped: tr('остановлен') }

/** a copy of the server and the database on other ports. */
export function SandboxPanel() {
  const [st, setSt] = useState<SandboxState | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [log, setLog] = useState<{ name: string; text: string } | null>(null)

  const load = useCallback(() => {
    api.sandbox().then(setSt).catch((e) => setErr(errText(e)))
  }, [])
  useTabInterval(load, 3000)

  const act = (f: () => Promise<SandboxState>) => {
    setBusy(true)
    setErr(null)
    f()
      .then(setSt)
      .catch((e) => setErr(errText(e)))
      .finally(() => setBusy(false))
  }
  const showLog = (name: string) => api.sandboxLog(name).then((r) => setLog({ name, text: r.text })).catch((e) => setErr(errText(e)))
  const anyUp = st?.services.some((s) => s.running) ?? false

  return (
    <div className="space-y-4 text-sm">
      <div className="text-xs text-ink-300">
        {trx('Отдельная копия LoginServer, GameServer (config + data) и базы {0} на других портах. Живой мир не затрагивается: сценарии «игрок-кликер», квесты и осады гоняются только здесь. Правки в студии попадают в песочницу после «Пересоздать».', <span className="font-mono">{st?.db ?? 'l2sandbox'}</span>)}
      </div>
      {err && <div className="rounded bg-red-500/10 px-3 py-2 text-xs text-red-300">{err}</div>}
      {st && !st.dbUp && <div className="rounded bg-amber-500/10 px-3 py-2 text-xs text-amber-300">{tr('База не запущена — копия базы невозможна, запустите её на вкладке «Сервер».')}</div>}
      <div className="flex flex-wrap items-center gap-3">
        <Button title={tr('Сделать копию сервера и базы для опытов: основной мир не затрагивается')} onClick={() => act(api.sandboxCreate)} disabled={busy || st?.creating || anyUp || !st?.dbUp}>
          {busy || st?.creating ? <Loader2 size={14} className="animate-spin" /> : <RefreshCw size={14} />}
          {st?.exists ? tr('Пересоздать песочницу') : tr('Создать песочницу')}
        </Button>
        {anyUp && <span className="text-xs text-ink-400">{tr('Остановите песочницу перед пересозданием.')}</span>}
        {st?.exists && <span className="text-xs text-ink-400">{trx('Создана: {0}', st.createdAt?.replace('T', ' '))}</span>}
        {(busy || st?.creating) && <span className="text-xs text-ink-400">{tr('Копирование файлов и базы, это около минуты…')}</span>}
      </div>
      {st?.exists && (
        <div className="space-y-2">
          {st.services.map((s) => (
            <div key={s.name} className="flex flex-wrap items-center gap-3 rounded-lg bg-ink-800/50 px-3 py-2 ring-1 ring-ink-700">
              <div className="min-w-[12rem]">
                <div className="text-ink-100">{s.title}</div>
                <div className="text-[11px] text-ink-500">{trx('порт {0}{1}', s.port, s.pid ? ` · pid ${s.pid}` : '')}</div>
              </div>
              <Badge tone={TONE[s.state] ?? 'neutral'}>{LABEL[s.state] ?? s.state}</Badge>
              <div className="ml-auto flex gap-2">
                {!s.running && (
                  <Button title={tr('Запустить эту часть песочницы')} onClick={() => act(() => api.sandboxStart(s.name))} disabled={busy}>
                    <Play size={14} />{' '}{tr('Запустить')}
                  </Button>
                )}
                {s.running && (
                  <Button title={tr('Остановить эту часть песочницы')} onClick={() => act(() => api.sandboxStop(s.name))} disabled={busy}>
                    <Square size={14} />{' '}{tr('Остановить')}
                  </Button>
                )}
                <Button title={tr('Показать последние строки лога')} onClick={() => showLog(s.name)}>{tr('Лог')}</Button>
              </div>
            </div>
          ))}
          <div className="text-[11px] text-ink-500">{tr('Порядок: сначала LoginServer, потом GameServer. Остановка сохраняет персонажей в базу песочницы.')}</div>
        </div>
      )}
      {log && (
        <pre className="max-h-72 overflow-auto rounded bg-ink-900 p-3 text-[11px] text-ink-200">{log.name}: {log.text || tr('(пусто)')}</pre>
      )}
    </div>
  )
}
