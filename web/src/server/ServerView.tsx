// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useRef, useState } from 'react'
import { Loader2, Play, Power, RotateCw, Server, Square, Zap } from 'lucide-react'
import { api, ApiError, fmtBytes, type LogFile, type LogProblem, type SvcState } from '../api'
import { Badge, Button, Seg, useToast } from '../ui'
import { ApplyLive, RELOAD_KINDS } from './ApplyLive'
import { tr, trx } from '../i18n'
import { useTab, useTabInterval } from '../nav/nav'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))

const HINTS: Record<string, string> = {
  db: tr('База хранит персонажей, предметы, рейдбоссов. Запускайте первой, останавливайте последней.'),
  login: tr('Логин-сервер. Нужен, чтобы клиент мог войти.'),
  game: tr('Гейм-сервер. Загрузка ~30 с. Остановка сохраняет всех персонажей и может занять до минуты.'),
}

const STATE: Record<SvcState['state'], { text: string; tone: 'green' | 'gold' | 'red' | 'neutral' | 'blue' }> = {
  running: { text: tr('работает'), tone: 'green' },
  starting: { text: tr('запускается…'), tone: 'gold' },
  stopping: { text: tr('останавливается…'), tone: 'gold' },
  stopped: { text: tr('остановлен'), tone: 'neutral' },
  foreign: { text: tr('порт занят чужим процессом'), tone: 'red' },
}

const fmtUp = (s: number | null) => {
  if (s === null) return ''
  const d = Math.floor(s / 86400)
  const h = Math.floor((s % 86400) / 3600)
  const m = Math.floor((s % 3600) / 60)
  return d > 0 ? tr('{0} д {1} ч', d, h) : h > 0 ? tr('{0} ч {1} мин', h, m) : tr('{0} мин', m)
}

export function ServerView(props: { onOpenHtml?: (path: string) => void }) {
  const toast = useToast()
  const [svc, setSvc] = useState<SvcState[]>([])
  const [busy, setBusy] = useState<string | null>(null)
  const [offline, setOffline] = useState(false)
  const svcRef = useRef<SvcState[]>([])
  svcRef.current = svc

  const refresh = useCallback(async () => {
    try {
      setSvc((await api.serverStatus()).services)
      setOffline(false)
    } catch {
      setOffline(true)
    }
  }, [])

  useTabInterval(() => void refresh(), 2000)

  const act = async (key: string, label: string, fn: () => Promise<unknown>) => {
    setBusy(key)
    try {
      await fn()
      toast('ok', label)
    } catch (e) {
      toast('err', errText(e))
    } finally {
      setBusy(null)
      void refresh()
    }
  }

  const waitState = async (name: string, want: (s: SvcState) => boolean, sec: number) => {
    const end = Date.now() + sec * 1000
    while (Date.now() < end) {
      const s = (await api.serverStatus()).services.find((x) => x.name === name)
      if (s && want(s)) return
      await new Promise((r) => setTimeout(r, 1000))
    }
    throw new Error(tr('Не дождались: {0}', name))
  }

  const startAll = () =>
    act('all', tr('Всё запущено'), async () => {
      for (const n of ['db', 'login', 'game'] as const) {
        const s = svcRef.current.find((x) => x.name === n)
        if (s && s.state !== 'stopped') continue
        await api.serverStart(n)
        await waitState(n, (x) => x.state === 'running', n === 'game' ? 120 : 60)
      }
    })

  const stopAll = () => {
    if (!window.confirm(tr('Остановить гейм, логин и базу? Персонажи сохранятся.'))) return
    void act('all', tr('Всё остановлено'), async () => {
      for (const n of ['game', 'login', 'db'] as const) {
        const s = svcRef.current.find((x) => x.name === n)
        if (!s || !s.running) continue
        await api.serverStop(n)
        await waitState(n, (x) => !x.running, 120)
      }
    })
  }

  return (
    <div className="flex h-full flex-col gap-4 overflow-auto p-4">
      <div className="flex items-center gap-3">
        <Server size={20} className="text-gold-300" />
        <h1 className="text-lg font-semibold text-ink-100">{tr('Сервер')}</h1>
        {offline && <Badge tone="red">{tr('нет связи')}</Badge>}
        <div className="ml-auto flex gap-2">
          <Button variant="primary" onClick={() => void startAll()} disabled={busy !== null} title={tr('База → логин → гейм по очереди')}>
            {busy === 'all' ? <Loader2 size={14} className="animate-spin" /> : <Zap size={14} />}{' '}{tr('Запустить всё')}
          </Button>
          <Button variant="danger" onClick={stopAll} disabled={busy !== null} title={tr('Гейм → логин → база')}>
            <Power size={14} />{' '}{tr('Остановить всё')}
          </Button>
        </div>
      </div>

      <div className="grid gap-3 @3xl:grid-cols-3">
        {svc.map((s) => {
          const st = STATE[s.state]
          const running = s.running
          return (
            <div key={s.name} className="rounded-lg bg-ink-800 p-3 ring-1 ring-ink-700">
              <div className="flex items-center gap-2">
                <span className="text-sm font-semibold text-ink-100">{s.title}</span>
                <Badge tone={st.tone}>{st.text}</Badge>
                <span className="ml-auto text-xs text-ink-400">{trx('порт {0}', s.port)}</span>
              </div>
              <div className="mt-1 h-4 text-xs text-ink-400">
                {running ? `PID ${s.pid} · ${fmtUp(s.uptimeSec)}${s.viaStudio ? tr(' · запущен из студии') : ''}` : ''}
              </div>
              <p className="mt-2 min-h-[48px] text-xs text-ink-300">{HINTS[s.name]}</p>
              <div className="mt-2 flex flex-wrap gap-2">
                <Button variant="primary" disabled={busy !== null || running || s.state === 'foreign'} onClick={() => void act(s.name + 'start', tr('{0}: запуск', s.title), () => api.serverStart(s.name))}>
                  <Play size={13} />{' '}{tr('Старт')}
                </Button>
                <Button disabled={busy !== null || !running} onClick={() => void act(s.name + 'stop', tr('{0}: остановка', s.title), () => api.serverStop(s.name))}>
                  <Square size={13} />{' '}{tr('Стоп')}
                </Button>
                <Button disabled={busy !== null || !running} onClick={() => void act(s.name + 'rs', tr('{0}: перезапущен', s.title), () => api.serverRestart(s.name))}>
                  <RotateCw size={13} />{' '}{tr('Перезапуск')}
                </Button>
                {running && (
                  <Button
                    variant="danger"
                    title={tr('Убить процесс без сохранения. Только если обычный стоп завис')}
                    onClick={() => {
                      if (window.confirm(tr('Принудительно убить {0}? Несохранённое пропадёт.', s.title))) void act(s.name + 'kill', tr('Процесс убит'), () => api.serverStop(s.name, true))
                    }}
                  >
                    {tr('Принудительно')}
                  </Button>
                )}
              </div>
            </div>
          )
        })}
      </div>

      <div className="rounded-lg bg-ink-800 p-3 ring-1 ring-ink-700">
        <div className="mb-2 flex items-center gap-2 text-sm font-semibold text-ink-100">
          {tr('Применить правки в игре без перезапуска')}
          <span className="text-xs font-normal text-ink-400">{tr('— то же, что //reload, но из студии. Нужен запущенный гейм.')}</span>
        </div>
        <div className="flex flex-wrap gap-2">
          {RELOAD_KINDS.map((k) => (
            <ApplyLive key={k.kind} kind={k.kind} label={k.label} title={k.hint} />
          ))}
        </div>
      </div>

      <ProblemsPanel onOpenHtml={props.onOpenHtml} />

      <LogPanel />

      <div className="rounded-lg bg-ink-800 p-3 text-xs text-ink-300 ring-1 ring-ink-700">
        <div className="mb-1 font-semibold text-ink-100">{tr('Подсказки')}</div>
        <ul className="list-inside list-disc space-y-0.5">
          <li>{trx('После правки html в студии — в игре GM-командой {0}, для предметов {1}, NPC — {2}, скиллов — {3}.', <code className="text-gold-300">{tr('//reload html <файл>')}</code>, <code className="text-gold-300">//reload item</code>, <code className="text-gold-300">//reload npc</code>, <code className="text-gold-300">//reload skill</code>)}</li>
          <li>{tr('Серверы, запущенные .bat-файлами, студия тоже видит и может остановить (штатно, с сохранением персонажей).')}</li>
          <li>{tr('Если гейм «запускается» дольше 2 минут — смотрите лог ниже: чаще всего база не запущена или ошибка в правленом XML.')}</li>
        </ul>
      </div>
    </div>
  )
}

function LogPanel() {
  const [name, setName] = useState<'game' | 'login' | 'db'>('game')
  const [files, setFiles] = useState<LogFile[]>([])
  const [file, setFile] = useState('')
  const [text, setText] = useState('')
  const [auto, setAuto] = useState(true)
  const [filter, setFilter] = useState('')
  const [err, setErr] = useState<string | null>(null)
  const box = useRef<HTMLPreElement>(null)
  const stick = useRef(true)

  useEffect(() => {
    let live = true
    void api
      .serverLogs(name)
      .then((l) => {
        if (!live) return
        setFiles(l)
        setFile(l[0]?.file ?? '')
        setErr(null)
      })
      .catch((e) => live && setErr(errText(e)))
    return () => {
      live = false
    }
  }, [name])

  const { visible } = useTab()
  useEffect(() => {
    if (!file) {
      setText('')
      return
    }
    if (!visible) return
    let live = true
    const load = () =>
      api
        .serverLog(name, file, 128)
        .then((r) => live && setText(r.text))
        .catch((e) => live && setErr(errText(e)))
    void load()
    if (!auto) return () => void (live = false)
    const t = window.setInterval(() => void load(), 2000)
    return () => {
      live = false
      window.clearInterval(t)
    }
  }, [name, file, auto, visible])

  useEffect(() => {
    const el = box.current
    if (el && stick.current) el.scrollTop = el.scrollHeight
  }, [text, filter])

  const lines = text.split('\n').filter((l) => !filter || l.toLowerCase().includes(filter.toLowerCase()))

  return (
    <div className="flex min-h-[320px] flex-1 flex-col rounded-lg bg-ink-800 ring-1 ring-ink-700">
      <div className="flex flex-wrap items-center gap-2 border-b border-ink-700 p-2">
        <Seg value={name} onChange={setName} options={[{ value: 'game', label: tr('Гейм') }, { value: 'login', label: tr('Логин') }, { value: 'db', label: tr('База') }]} />
        <select title={tr('Какой файл лога показать: текущий или один из прошлых')} value={file} onChange={(e) => setFile(e.target.value)} className="h-7 max-w-[260px] rounded bg-ink-900 px-2 text-xs text-ink-100 ring-1 ring-ink-600">
          {files.map((f) => (
            <option key={f.file} value={f.file}>
              {f.file} · {fmtBytes(f.size)}
            </option>
          ))}
        </select>
        <input value={filter} onChange={(e) => setFilter(e.target.value)} placeholder={tr('Фильтр строк…')} className="h-7 w-44 rounded bg-ink-900 px-2 text-xs text-ink-100 ring-1 ring-ink-600" />
        <label className="ml-auto flex items-center gap-1.5 text-xs text-ink-300">
          <input type="checkbox" checked={auto} onChange={(e) => setAuto(e.target.checked)} />{' '}{tr('обновлять')}
        </label>
      </div>
      {err && <div className="px-3 py-1 text-xs text-red-300">{err}</div>}
      <pre
        ref={box}
        onScroll={(e) => {
          const el = e.currentTarget
          stick.current = el.scrollHeight - el.scrollTop - el.clientHeight < 40
        }}
        className="min-h-0 flex-1 overflow-auto whitespace-pre-wrap break-all p-3 font-mono text-[11.5px] leading-[1.45] text-ink-200"
      >
        {lines.length === 0 || (lines.length === 1 && !lines[0])
          ? tr('Лог пуст. Файл «*.out» появляется после запуска из студии; остальные — логи самого сервера.')
          : lines.map((l, i) => (
              <div key={i} className={/SEVERE|ERROR|Exception|FATAL/.test(l) ? 'text-red-300' : /WARN/.test(l) ? 'text-amber-300' : undefined}>
                {l || ' '}
              </div>
            ))}
      </pre>
    </div>
  )
}

function ProblemsPanel(props: { onOpenHtml?: (path: string) => void }) {
  const [name, setName] = useState<'game' | 'login'>('game')
  const [data, setData] = useState<{ items: LogProblem[]; total: number } | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [open, setOpen] = useState(true)

  const load = useCallback(() => {
    api
      .serverProblems(name)
      .then((d) => {
        setData(d)
        setErr(null)
      })
      .catch((e) => setErr(errText(e)))
  }, [name])
  useEffect(load, [load])
  useTabInterval(load, 8000)

  const htmlRel = (f: string) => {
    const i = f.toLowerCase().indexOf('data/html/')
    return i >= 0 ? f.slice(i + 'data/html/'.length) : null
  }

  return (
    <div className="rounded-lg bg-ink-800 ring-1 ring-ink-700">
      <div className="flex items-center gap-2 p-2">
        <button className="flex items-center gap-2 text-sm font-semibold text-ink-100" onClick={() => setOpen((o) => !o)}>
          {tr('Проблемы в логе')}
          {data && <Badge tone={data.total === 0 ? 'green' : 'gold'}>{data.total}</Badge>}
        </button>
        <span className="text-xs text-ink-400">{tr('предупреждения и ошибки самого сервера (java0.log, error0.log)')}</span>
        <div className="ml-auto">
          <Seg value={name} onChange={setName} options={[{ value: 'game', label: tr('Гейм') }, { value: 'login', label: tr('Логин') }]} />
        </div>
      </div>
      {open && (
        <div className="max-h-64 overflow-auto border-t border-ink-700">
          {err && <div className="px-3 py-2 text-xs text-red-300">{err}</div>}
          {data?.items.map((p, i) => {
            const rel = p.file ? htmlRel(p.file) : null
            return (
              <div key={i} className="border-b border-ink-900 px-3 py-1.5 text-xs">
                <div className="flex items-start gap-2">
                  <Badge tone={p.level === 'SEVERE' ? 'red' : 'gold'}>{p.level === 'SEVERE' ? tr('ошибка') : tr('предупр.')}</Badge>
                  <div className="min-w-0 flex-1">
                    <div className="break-all text-ink-100">{p.message}</div>
                    {p.detail.length > 0 && <div className="mt-0.5 break-all font-mono text-[11px] text-ink-400">{p.detail.join(' ⏎ ')}</div>}
                    <div className="mt-0.5 text-[11px] text-ink-500">
                      {p.source} · {p.last ?? p.time}
                      {p.count > 1 ? ` · ×${p.count}` : ''}
                    </div>
                  </div>
                  {rel && props.onOpenHtml && <Button title={tr('Открыть этот файл в разделе HTML')} onClick={() => props.onOpenHtml?.(rel)}>{tr('Открыть HTML')}</Button>}
                </div>
              </div>
            )
          })}
          {data && data.total === 0 && <div className="px-3 py-3 text-xs text-emerald-300">{tr('Чисто: предупреждений и ошибок нет.')}</div>}
        </div>
      )}
    </div>
  )
}
