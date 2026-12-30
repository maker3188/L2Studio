// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useMemo, useState } from 'react'
import { Database, DatabaseBackup, Loader2, Play, Search, ShieldAlert, UserCog } from 'lucide-react'
import { api, ApiError, fmtBytes, type AutoBackupState, type DbAction, type DbBackup, type DbResult, type DbTable, type DbTableData } from '../api'
import { Badge, Button, Empty, Seg, useToast } from '../ui'
import { LOCALE, tr, trx } from '../i18n'
import { useTabInterval } from '../nav/nav'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
type Tab = 'tables' | 'query' | 'chars' | 'backups'

function Grid(props: { columns: string[]; rows: (string | null)[][]; keyCols?: Set<string> }) {
  return (
    <div className="min-h-0 flex-1 overflow-auto rounded-lg ring-1 ring-ink-700">
      <table className="w-full border-collapse text-xs">
        <thead className="sticky top-0 bg-ink-800">
          <tr>
            {props.columns.map((c) => (
              <th key={c} className={`whitespace-nowrap border-b border-ink-700 px-2 py-1.5 text-left font-semibold ${props.keyCols?.has(c) ? 'text-gold-300' : 'text-ink-300'}`}>
                {c}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {props.rows.map((r, i) => (
            <tr key={i} className="odd:bg-ink-900/40 hover:bg-ink-800">
              {r.map((v, j) => (
                <td key={j} className="max-w-[320px] truncate border-b border-ink-800 px-2 py-1 font-mono text-ink-100" title={v ?? 'NULL'}>
                  {v === null ? <span className="text-ink-500">NULL</span> : v}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
      {props.rows.length === 0 && <div className="p-4 text-center text-xs text-ink-400">{tr('Нет строк')}</div>}
    </div>
  )
}

export function DbView() {
  const [tab, setTab] = useState<Tab>('tables')
  const [status, setStatus] = useState<{ up: boolean; database?: string } | null>(null)

  useTabInterval(() => void api.dbStatus().then(setStatus).catch(() => setStatus(null)), 3000)

  return (
    <div className="flex h-full flex-col gap-3 p-4">
      <div className="flex items-center gap-3">
        <Database size={20} className="text-gold-300" />
        <h1 className="text-lg font-semibold text-ink-100">{tr('База данных')}</h1>
        {status?.up ? <Badge tone="green">{status.database}</Badge> : <Badge tone="red">{tr('не запущена')}</Badge>}
        <div className="ml-auto">
          <Seg
            value={tab}
            onChange={setTab}
            options={[
              { value: 'tables', label: tr('Таблицы') },
              { value: 'chars', label: tr('Персонажи') },
              { value: 'query', label: tr('Запрос') },
              { value: 'backups', label: tr('Копии') },
            ]}
          />
        </div>
      </div>
      {!status?.up ? (
        <Empty icon={<Database size={28} />} title={tr('База не запущена')}>
          {tr('Запустите MariaDB на вкладке «Сервер».')}
        </Empty>
      ) : (
        <>
          {tab === 'tables' && <TablesTab />}
          {tab === 'chars' && <CharsTab />}
          {tab === 'query' && <QueryTab />}
          {tab === 'backups' && <BackupsTab />}
        </>
      )}
    </div>
  )
}

function TablesTab() {
  const toast = useToast()
  const [tables, setTables] = useState<DbTable[]>([])
  const [filter, setFilter] = useState('')
  const [sel, setSel] = useState<string | null>(null)
  const [q, setQ] = useState('')
  const [text, setText] = useState('')
  const [offset, setOffset] = useState(0)
  const [data, setData] = useState<DbTableData | null>(null)
  const [loading, setLoading] = useState(false)
  const LIMIT = 100

  useEffect(() => {
    api.dbTables().then((r) => setTables(r.tables)).catch((e) => toast('err', errText(e)))
  }, [toast])

  useEffect(() => {
    const h = window.setTimeout(() => {
      setQ(text.trim())
      setOffset(0)
    }, 300)
    return () => window.clearTimeout(h)
  }, [text])

  useEffect(() => {
    if (!sel) return
    let live = true
    setLoading(true)
    api
      .dbTable(sel, q, offset, LIMIT)
      .then((d) => live && setData(d))
      .catch((e) => live && toast('err', errText(e)))
      .finally(() => live && setLoading(false))
    return () => {
      live = false
    }
  }, [sel, q, offset, toast])

  const shown = tables.filter((t) => t.name.toLowerCase().includes(filter.toLowerCase()))
  const keys = useMemo(() => new Set(data?.columns.filter((c) => c.key === 'PRI').map((c) => c.name)), [data])

  return (
    <div className="flex min-h-0 flex-1 gap-3">
      <div className="flex w-64 shrink-0 flex-col rounded-lg bg-ink-800 ring-1 ring-ink-700">
        <div className="p-2">
          <input value={filter} onChange={(e) => setFilter(e.target.value)} placeholder={tr('Таблицы ({0})…', tables.length)} className="h-7 w-full rounded bg-ink-900 px-2 text-xs text-ink-100 ring-1 ring-ink-600" />
        </div>
        <div className="min-h-0 flex-1 overflow-auto">
          {shown.map((t) => (
            <button
              key={t.name}
              onClick={() => {
                setSel(t.name)
                setOffset(0)
                setText('')
              }}
              className={`flex w-full items-center justify-between px-3 py-1 text-left text-xs ${sel === t.name ? 'bg-gold-900/70 text-gold-300' : 'text-ink-200 hover:bg-ink-700'}`}
            >
              <span className="truncate">{t.name}</span>
              <span className="ml-2 shrink-0 text-ink-400" title={tr('Примерное число строк')}>≈{t.rows}</span>
            </button>
          ))}
        </div>
      </div>
      <div className="flex min-w-0 flex-1 flex-col gap-2">
        {!sel || !data ? (
          <Empty icon={<Database size={28} />} title={tr('Выберите таблицу')}>
            {tr('Слева — все таблицы базы. Золотым выделены колонки первичного ключа. Для правок используйте вкладки «Персонажи» и «Запрос».')}
          </Empty>
        ) : (
          <>
            <div className="flex items-center gap-2">
              <span className="text-sm font-semibold text-ink-100">{data.table}</span>
              <Badge>{trx('{0} строк', data.total)}</Badge>
              {loading && <Loader2 size={14} className="animate-spin text-ink-400" />}
              <div className="relative ml-auto">
                <Search size={13} className="absolute top-2 left-2 text-ink-400" />
                <input value={text} onChange={(e) => setText(e.target.value)} placeholder={tr('Поиск по всем колонкам…')} className="h-7 w-64 rounded bg-ink-900 pr-2 pl-7 text-xs text-ink-100 ring-1 ring-ink-600" />
              </div>
              <Button title={tr('Предыдущая страница списка')} disabled={offset === 0} onClick={() => setOffset(Math.max(0, offset - LIMIT))}>←</Button>
              <span className="text-xs text-ink-300">{data.total === 0 ? 0 : offset + 1}–{Math.min(offset + LIMIT, data.total)}</span>
              <Button title={tr('Следующая страница списка')} disabled={offset + LIMIT >= data.total} onClick={() => setOffset(offset + LIMIT)}>→</Button>
            </div>
            <Grid columns={data.columns.map((c) => c.name)} rows={data.rows} keyCols={keys} />
          </>
        )}
      </div>
    </div>
  )
}

function CharsTab() {
  const toast = useToast()
  const [text, setText] = useState('')
  const [res, setRes] = useState<DbResult | null>(null)

  const load = useCallback(() => {
    api.dbCharacters(text.trim()).then(setRes).catch((e) => toast('err', errText(e)))
  }, [text, toast])

  useEffect(() => {
    const h = window.setTimeout(load, 250)
    return () => window.clearTimeout(h)
  }, [load])

  const setLevel = async (id: string, level: number) => {
    try {
      setRes(await api.dbAccess(Number(id), level))
      toast('ok', level === 100 ? tr('Выдан GM (accesslevel 100)') : tr('GM снят'))
    } catch (e) {
      toast('err', errText(e))
    }
  }

  return (
    <div className="flex min-h-0 flex-1 flex-col gap-2">
      <div className="flex items-center gap-2 text-xs text-ink-300">
        <UserCog size={16} className="text-gold-300" />
        {tr('Выдача и снятие прав GM. Персонаж должен быть вне игры — иначе сервер перезапишет изменение.')}
        <input value={text} onChange={(e) => setText(e.target.value)} placeholder={tr('Имя персонажа или аккаунт…')} className="ml-auto h-7 w-64 rounded bg-ink-900 px-2 text-xs text-ink-100 ring-1 ring-ink-600" />
      </div>
      <div className="min-h-0 flex-1 overflow-auto rounded-lg ring-1 ring-ink-700">
        <table className="w-full border-collapse text-xs">
          <thead className="sticky top-0 bg-ink-800 text-ink-300">
            <tr>
              {[tr('Имя'), tr('Аккаунт'), tr('Ур.'), tr('Класс'), tr('В игре'), tr('Доступ'), ''].map((h) => (
                <th key={h} className="border-b border-ink-700 px-2 py-1.5 text-left font-semibold">{h}</th>
              ))}
            </tr>
          </thead>
          <tbody>
            {res?.rows.map((r) => (
              <tr key={r[0] ?? ''} className="odd:bg-ink-900/40">
                <td className="px-2 py-1 text-ink-100">{r[1]}</td>
                <td className="px-2 py-1 text-ink-300">{r[2]}</td>
                <td className="px-2 py-1">{r[3]}</td>
                <td className="px-2 py-1 text-ink-300">{r[4]}</td>
                <td className="px-2 py-1">{r[5] === '1' ? <Badge tone="green">{tr('онлайн')}</Badge> : <span className="text-ink-500">{tr('нет')}</span>}</td>
                <td className="px-2 py-1">{Number(r[6]) > 0 ? <Badge tone="gold">GM {r[6]}</Badge> : <span className="text-ink-500">{tr('игрок')}</span>}</td>
                <td className="px-2 py-1 text-right">
                  {Number(r[6]) > 0 ? (
                    <Button title={tr('Забрать права. Персонаж должен быть не в игре')} disabled={r[5] === '1'} onClick={() => void setLevel(r[0] ?? '', 0)}>{tr('Снять GM')}</Button>
                  ) : (
                    <Button title={tr('Дать полные права администратора. Персонаж должен быть не в игре')} variant="primary" disabled={r[5] === '1'} onClick={() => void setLevel(r[0] ?? '', 100)}>{tr('Сделать GM')}</Button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        {res && res.rows.length === 0 && <div className="p-4 text-center text-xs text-ink-400">{tr('Персонажей нет')}</div>}
      </div>
    </div>
  )
}

function QueryTab() {
  const toast = useToast()
  const [sql, setSql] = useState('SELECT charId, char_name, level FROM characters ORDER BY level DESC LIMIT 20')
  const [write, setWrite] = useState(false)
  const [res, setRes] = useState<DbResult | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const run = async () => {
    let confirm = false
    if (write) {
      confirm = window.confirm(tr('Выполнить запрос, который ИЗМЕНИТ данные?\nПеред этим студия сделает копию базы (если последней нет моложе 10 минут).'))
      if (!confirm) return
    }
    setBusy(true)
    setErr(null)
    try {
      const r = await api.dbQuery(sql, write, confirm)
      setRes(r)
      if (r.kind === 'write') toast('ok', tr('Изменено строк: {0}{1}', r.rows[0]?.[0] ?? '?', r.backup ? tr(' · копия {0}', r.backup) : ''))
    } catch (e) {
      setErr(errText(e))
      setRes(null)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="flex min-h-0 flex-1 flex-col gap-2">
      <textarea title={tr('Запрос к базе сервера. Ctrl+Enter — выполнить')}
        value={sql}
        onChange={(e) => setSql(e.target.value)}
        onKeyDown={(e) => {
          if (e.ctrlKey && e.key === 'Enter') void run()
        }}
        spellCheck={false}
        className="h-28 w-full resize-y rounded-lg bg-ink-900 p-2 font-mono text-xs text-ink-100 ring-1 ring-ink-600 outline-none focus:ring-gold-500"
      />
      <div className="flex items-center gap-3">
        <Button variant="primary" onClick={() => void run()} disabled={busy || !sql.trim()}>
          {busy ? <Loader2 size={14} className="animate-spin" /> : <Play size={14} />}{' '}{tr('Выполнить')}{' '}<span className="text-[10px] opacity-70">Ctrl+Enter</span>
        </Button>
        <label className="flex items-center gap-1.5 text-xs text-ink-300">
          <input type="checkbox" checked={write} onChange={(e) => setWrite(e.target.checked)} />
          <ShieldAlert size={14} className={write ? 'text-red-300' : 'text-ink-500'} />{' '}{tr('режим записи (UPDATE / INSERT / DELETE)')}
        </label>
        <span className="ml-auto text-xs text-ink-400">{tr('Один запрос за раз, без комментариев; DROP/ALTER/TRUNCATE недоступны. Чтение — до 1000 строк.')}</span>
      </div>
      {err && <div className="rounded bg-red-500/10 px-3 py-2 font-mono text-xs break-all text-red-300">{err}</div>}
      {res && res.kind !== 'write' && (
        <>
          <div className="text-xs text-ink-400">
            {trx('{0} строк{1}', res.rows.length, res.truncated ? tr(' (показаны первые — результат обрезан)') : '')}
          </div>
          <Grid columns={res.columns} rows={res.rows} />
        </>
      )}
    </div>
  )
}

const fmtTime = (ms: number) => new Date(ms).toLocaleString(LOCALE)

function BackupsTab() {
  const toast = useToast()
  const [list, setList] = useState<DbBackup[]>([])
  const [actions, setActions] = useState<DbAction[]>([])
  const [label, setLabel] = useState('')
  const [busy, setBusy] = useState(false)
  const [auto, setAuto] = useState<AutoBackupState | null>(null)

  const load = useCallback(() => {
    api.autoBackup().then(setAuto).catch(() => undefined)
    api.dbBackups().then(setList).catch((e) => toast('err', errText(e)))
    api.dbActions().then(setActions).catch(() => undefined)
  }, [toast])
  useEffect(load, [load])

  const make = async () => {
    setBusy(true)
    try {
      const r = await api.dbBackup(label)
      toast('ok', tr('Копия: {0}', r.file))
      setLabel('')
      load()
    } catch (e) {
      toast('err', errText(e))
    } finally {
      setBusy(false)
    }
  }

  const restore = async (file: string) => {
    if (!window.confirm(tr('Восстановить базу из {0}?\nТекущее состояние сначала сохранится в отдельную копию. Гейм и логин должны быть остановлены.', file))) return
    setBusy(true)
    try {
      const r = await api.dbRestore(file)
      toast('ok', tr('Восстановлено. Состояние до этого: {0}', r.safety))
      load()
    } catch (e) {
      toast('err', errText(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="flex min-h-0 flex-1 gap-3">
      <div className="flex min-w-0 flex-1 flex-col gap-2">
        <div className="flex items-center gap-2">
          <DatabaseBackup size={18} className="text-gold-300" />
          <input value={label} onChange={(e) => setLabel(e.target.value)} placeholder={tr('Метка (необязательно)')} className="h-8 w-56 rounded bg-ink-900 px-2 text-xs text-ink-100 ring-1 ring-ink-600" />
          <Button title={tr('Сохранить всю базу в файл: персонажи, предметы, кланы')} variant="primary" disabled={busy} onClick={() => void make()}>
            {busy ? <Loader2 size={14} className="animate-spin" /> : null}{' '}{tr('Сделать копию')}
          </Button>
          <span className="text-xs text-ink-400">{tr('Полный дамп .sql в data\\db-backups. Делайте перед экспериментами.')}</span>
        </div>
        {auto && (
          <div className="flex flex-wrap items-center gap-3 rounded-lg bg-ink-800 px-3 py-2 text-xs text-ink-300 ring-1 ring-ink-700">
            <label className="flex cursor-pointer items-center gap-1.5 text-ink-100">
              <input type="checkbox" className="accent-gold-500" checked={auto.enabled} onChange={(e) => void api.autoBackupSet({ enabled: e.target.checked }).then(setAuto)} />
              {tr('Автокопии')}
            </label>
            <span>{tr('каждые')}</span>
            <select title={tr('Как часто делать копию базы самому')} value={auto.intervalHours} onChange={(e) => void api.autoBackupSet({ intervalHours: Number(e.target.value) }).then(setAuto)} className="h-7 rounded bg-ink-900 px-1 ring-1 ring-ink-600">
              {[1, 3, 6, 12, 24, 72].map((h) => (
                <option key={h} value={h}>{trx('{0} ч', h)}</option>
              ))}
            </select>
            <span>{tr('хранить')}</span>
            <select title={tr('Сколько последних копий держать: старые удаляются')} value={auto.keep} onChange={(e) => void api.autoBackupSet({ keep: Number(e.target.value) }).then(setAuto)} className="h-7 rounded bg-ink-900 px-1 ring-1 ring-ink-600">
              {[5, 10, 20, 50, 100].map((k) => (
                <option key={k} value={k}>{k}</option>
              ))}
            </select>
            <span className="text-ink-500">
              {trx('Сейчас: {0} шт., {1}, свободно {2}{3}{4}', auto.count, fmtBytes(auto.totalBytes), fmtBytes(auto.freeBytes), auto.last ? tr(' · последняя {0}', fmtTime(auto.last.mtime)) : tr(' · ещё не было'), auto.enabled && auto.nextAt ? tr(' · следующая после {0}', fmtTime(auto.nextAt)) : '')}
            </span>
            {auto.enabled && !auto.dbUp && <span className="text-amber-300">{tr('база не запущена — копия ждёт')}</span>}
            {auto.lastError && <span className="text-red-300">{auto.lastError}</span>}
            <span className="basis-full text-[11px] text-ink-500">{tr('Работает, пока открыта студия. Ротация трогает только файлы *-auto.sql; ручные копии и копии «до-восстановления» не удаляются.')}</span>
          </div>
        )}
        <div className="min-h-0 flex-1 overflow-auto rounded-lg ring-1 ring-ink-700">
          {list.map((b) => (
            <div key={b.file} className="flex items-center gap-3 border-b border-ink-800 px-3 py-1.5 text-xs">
              <span className="min-w-0 flex-1 truncate font-mono text-ink-100">{b.file}</span>
              <span className="text-ink-400">{fmtBytes(b.size)}</span>
              <span className="w-36 text-right text-ink-400">{fmtTime(b.mtime)}</span>
              <Button title={tr('Вернуть базу к этой копии: всё, что случилось позже, пропадёт')} disabled={busy} onClick={() => void restore(b.file)}>{tr('Восстановить')}</Button>
            </div>
          ))}
          {list.length === 0 && <div className="p-4 text-center text-xs text-ink-400">{tr('Копий пока нет')}</div>}
        </div>
      </div>
      <div className="flex w-80 shrink-0 flex-col rounded-lg bg-ink-800 ring-1 ring-ink-700">
        <div className="border-b border-ink-700 px-3 py-2 text-xs font-semibold text-ink-100">{tr('Журнал действий с базой')}</div>
        <div className="min-h-0 flex-1 overflow-auto p-2 text-xs">
          {actions.map((a, i) => (
            <div key={i} className="mb-2 text-ink-300">
              <span className="text-ink-500">{a.time.replace('T', ' ')}</span> <Badge tone={a.kind === 'sql' ? 'red' : a.kind === 'restore' ? 'gold' : 'neutral'}>{a.kind}</Badge>
              <div className="break-all font-mono text-ink-200">{a.what}</div>
            </div>
          ))}
          {actions.length === 0 && <div className="text-ink-500">{tr('Пока пусто')}</div>}
        </div>
      </div>
    </div>
  )
}
