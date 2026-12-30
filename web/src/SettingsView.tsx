// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState, type ReactNode } from 'react'
import { ArrowUp, CheckCircle2, CircleHelp, File, Folder, FolderOpen, HardDrive, RefreshCw, Search, TriangleAlert, Wand2, X } from 'lucide-react'
import { api, ApiError, type ConfigInfo, type FsList, type IndexStatus, type PathKey } from './api'
import { Button, useToast } from './ui'
import { LOCALE, tr, trx } from './i18n'

export interface PathDef {
  key: PathKey
  label: string
  hint: string
  /** file picker: extension to show and accept; folder picker when absent */
  file?: string
}

const MAIN: PathDef[] = [
  { key: 'serverDir', label: tr('Папка сервера'), hint: tr('Где лежат game, login и libs (сборка L2J Mobius)') },
  { key: 'clientDir', label: tr('Папка клиента'), hint: tr('Где лежат system, SysTextures, Textures') },
]

const MORE: PathDef[] = [
  { key: 'mariadbDir', label: tr('MariaDB (папка bin)'), hint: tr('Где лежат mariadbd.exe и mariadb.exe — для запуска базы, бэкапов, SQL и песочницы') },
  { key: 'myIni', label: tr('my.ini базы'), hint: tr('С каким файлом настроек запускать MariaDB. Пусто — MariaDB берёт свой по умолчанию'), file: 'ini' },
  { key: 'datEngineDir', label: tr('Движок L2ClientDat (dist)'), hint: tr('Нужен для правки .dat клиента. В установочном архиве лежит в engine\\L2ClientDat') },
  { key: 'sandboxDir', label: tr('Папка песочницы'), hint: tr('Пустая или новая папка: студия кладёт туда копию сервера и сама её пересоздаёт') },
  {
    key: 'secretsFile',
    label: tr('Файл с паролем root (необязательно)'),
    hint: tr('Текстовый файл со строкой «root password: …». Пусто — используется учётка из Database.ini сервера. Пароль никуда не выводится'),
    file: 'txt',
  },
  { key: 'mobiusDistDir', label: tr('Исходные конфиги сборки (dist, необязательно)'), hint: tr('Папка dist исходников L2J Mobius — для подсветки «изменено от умолчания» в настройках сервера') },
  { key: 'serverJava', label: tr('java.exe для сервера (необязательно)'), hint: tr('Пусто — сервер запускается той же Java, что и студия'), file: 'exe' },
]

export function SettingsView({ index, onSaved }: { index: IndexStatus | null; onSaved: () => void }) {
  const toast = useToast()
  const [cfg, setCfg] = useState<ConfigInfo | null>(null)
  const [vals, setVals] = useState<Partial<Record<PathKey, string>>>({})
  const [busy, setBusy] = useState(false)
  const [pick, setPick] = useState<PathDef | null>(null)

  const take = (c: ConfigInfo) => {
    setCfg(c)
    const v: Partial<Record<PathKey, string>> = {}
    for (const d of [...MAIN, ...MORE]) v[d.key] = c[d.key]
    setVals(v)
  }

  useEffect(() => {
    api
      .config()
      .then(take)
      .catch(() => {})
  }, [])

  const dirty = cfg != null && [...MAIN, ...MORE].some((d) => (vals[d.key] ?? '') !== cfg[d.key])

  const save = async () => {
    setBusy(true)
    try {
      const c = await api.saveConfig(vals)
      take(c)
      toast(
        c.ready ? 'ok' : 'err',
        c.ready ? tr('Сохранено. Если меняли папку сервера — перезапустите студию, чтобы перечитать данные.') : tr('Сохранено, но не все обязательные пути подходят.'),
      )
      onSaved()
    } catch (e) {
      toast('err', e instanceof ApiError ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const detect = async (force: boolean) => {
    setBusy(true)
    try {
      const c = await api.detectConfig(force)
      take(c)
      const n = Object.keys(c.changed ?? {}).length
      toast(n ? 'ok' : 'info', n ? tr('Найдено и сохранено путей: {0}', n) : tr('Ничего нового не найдено — укажите пути вручную'))
      if (n) onSaved()
    } catch (e) {
      toast('err', e instanceof ApiError ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const rebuild = async () => {
    try {
      await api.rebuildIndex()
      toast('info', tr('Индекс пересобирается — меняются только изменённые пакеты.'))
      onSaved()
    } catch (e) {
      toast('err', e instanceof ApiError ? e.message : String(e))
    }
  }

  if (!cfg) return null
  const b = cfg.build
  const setVal = (k: PathKey) => (v: string) => setVals((s) => ({ ...s, [k]: v }))
  return (
    <div className="h-full overflow-y-auto p-6">
      <div className="mx-auto max-w-2xl space-y-6">
        <div>
          <h1 className="text-lg font-semibold text-ink-100">{tr('Настройки студии')}</h1>
          <p className="text-xs text-ink-400">
            {trx('Все пути этого компьютера хранятся в {0}\\data\\config.json. Кнопка с папкой открывает выбор, кнопка с лупой ищет на дисках.', cfg.home)}
          </p>
        </div>

        {(cfg.layoutWarnings ?? []).length > 0 && (
          <div className="rounded-lg bg-red-900/30 p-3 text-xs leading-relaxed text-ink-200 ring-1 ring-red-500/40">
            <div className="mb-1 font-medium text-red-300">{tr('Студия, сервер и клиент должны лежать в разных папках')}</div>
            <ul className="list-disc space-y-0.5 pl-5">
              {(cfg.layoutWarnings ?? []).map((t) => (
                <li key={t}>{t}</li>
              ))}
            </ul>
          </div>
        )}

        {!cfg.ready && (
          <div className="rounded-lg bg-gold-900/40 p-4 text-[13px] leading-relaxed text-ink-200 ring-1 ring-gold-600/50">
            <div className="mb-1 flex items-center gap-2 font-medium text-gold-300">
              <Wand2 size={15} />{' '}{tr('Первый запуск: настройка за три шага')}
            </div>
            <ol className="list-decimal space-y-0.5 pl-5 text-xs text-ink-300">
              <li>{tr('Нажмите «Найти автоматически» — студия поищет сервер, клиент и MariaDB на дисках.')}</li>
              <li>{tr('Что не нашлось — выберите кнопкой с папкой справа от поля.')}</li>
              <li>{tr('Нажмите «Сохранить». Когда у папок сервера и клиента зелёная галочка — можно работать.')}</li>
            </ol>
          </div>
        )}

        <div className="flex flex-wrap gap-2">
          <Button title={tr('Поискать сервер, клиент, Java и базу на дисках и заполнить пустые поля')} variant="primary" onClick={() => void detect(false)} disabled={busy}>
            <Search size={14} />{' '}{tr('Найти автоматически')}
          </Button>
          <Button onClick={() => void detect(true)} disabled={busy} title={tr('Искать заново для всех путей, даже уже заданных')}>
            <RefreshCw size={14} />{' '}{tr('Искать заново всё')}
          </Button>
        </div>

        {MAIN.map((d) => (
          <PathField key={d.key} def={d} cfg={cfg} value={vals[d.key] ?? ''} onChange={setVal(d.key)} onPick={() => setPick(d)} />
        ))}

        <div className="rounded-lg bg-ink-850 p-4 ring-1 ring-ink-700">
          <div className="mb-2 text-sm font-medium text-ink-100">{tr('Что распознано')}</div>
          <div className="grid grid-cols-[110px_1fr] gap-y-1 text-xs">
            <span className="text-ink-400">{tr('Сборка сервера')}</span>
            <span className="text-ink-200">
              {b.server || '—'} {b.serverChronicle && `· ${b.serverChronicle}`}
              {b.protocols.length > 0 && <span className="text-ink-400">{' '}{trx('(протоколы {0})', b.protocols.join(', '))}</span>}
            </span>
            <span className="text-ink-400">{tr('Клиент')}</span>
            <span className="text-ink-200">
              {b.client || '—'} {b.clientChronicle && `· ${b.clientChronicle}`}
            </span>
            <span className="text-ink-400">{tr('Порты')}</span>
            <span className="font-mono text-ink-200">
              {trx('база {0} · логин {1} · игра {2} · связь {3}', cfg.ports.db, cfg.ports.login, cfg.ports.game, cfg.ports.link)}
              <span className="font-sans text-ink-400">{' '}{tr('(из конфигов сервера)')}</span>
            </span>
          </div>
          <div className={`mt-2 flex items-center gap-1.5 text-xs ${b.serverSupported ? 'text-emerald-400' : 'text-amber-300'}`}>
            {b.serverSupported ? <CheckCircle2 size={13} /> : <CircleHelp size={13} />} {b.note}
          </div>
        </div>

        <div className="space-y-5">
          <div className="text-sm font-medium text-ink-100">{tr('Дополнительно')}</div>
          {MORE.map((d) => (
            <PathField key={d.key} def={d} cfg={cfg} value={vals[d.key] ?? ''} onChange={setVal(d.key)} onPick={() => setPick(d)} />
          ))}
        </div>

        <div className="sticky bottom-0 flex items-center gap-3 border-t border-ink-700 bg-ink-900 py-3">
          <Button title={tr('Запомнить пути. Студия перечитает файлы, если папка сменилась')} variant="primary" onClick={() => void save()} disabled={busy || !dirty}>
            {tr('Сохранить')}
          </Button>
          {dirty && <span className="text-xs text-amber-300">{tr('Есть несохранённые изменения')}</span>}
        </div>

        <div className="rounded-lg bg-ink-850 p-4 ring-1 ring-ink-700">
          <div className="mb-1 text-sm font-medium text-ink-100">{tr('Индекс текстур')}</div>
          <div className="mb-3 text-xs text-ink-400">
            {trx('{0}. Индекс хранится в {1}\\cache и обновляется сам, когда пакет меняется.', index
              ? tr('{0} из {1} пакетов, {2} текстур{3}', index.done, index.total, index.textures.toLocaleString(LOCALE), index.running ? tr(' — идёт индексация…') : '')
              : '—', cfg.home)}
          </div>
          <Button title={tr('Прочитать все файлы сервера и клиента заново: нужно, если их меняли не из студии')} onClick={rebuild}>
            <RefreshCw size={14} />{' '}{tr('Пересобрать')}
          </Button>
        </div>

        <div className="rounded-lg bg-ink-850 p-4 text-xs leading-relaxed text-ink-400 ring-1 ring-ink-700">
          <div className="mb-1 text-sm font-medium text-ink-100">{tr('Безопасность')}</div>
          {trx('L2 Studio слушает только 127.0.0.1 — с других компьютеров недоступна. Перед любой записью делается бэкап ({0}\\data\\backups), каждое изменение есть в журнале и отменяется. Файлы клиента не меняются, пока запущена игра. Пароли базы не показываются и не пишутся в логи.', cfg.home)}
        </div>
      </div>
      {pick && (
        <PathPicker
          def={pick}
          start={vals[pick.key] ?? ''}
          onClose={() => setPick(null)}
          onPick={(p) => {
            setVals((s) => ({ ...s, [pick.key]: p }))
            setPick(null)
          }}
        />
      )}
    </div>
  )
}

function PathField(props: { def: PathDef; cfg: ConfigInfo; value: string; onChange: (v: string) => void; onPick: () => void }) {
  const { def, cfg } = props
  const chk = cfg.checks[def.key]
  const changed = props.value !== cfg[def.key]
  const [cands, setCands] = useState<string[] | null>(null)
  const findOne = async () => {
    try {
      const r = await api.configCandidates(def.key)
      setCands(r.candidates)
    } catch {
      setCands([])
    }
  }
  return (
    <div>
      <div className="mb-1 flex flex-wrap items-center gap-2 text-[13px] font-medium text-ink-200">
        {def.label}
        {changed ? (
          <span className="text-xs font-normal text-ink-400">{tr('проверится после сохранения')}</span>
        ) : chk.ok && cfg[def.key] ? (
          <span className="flex items-center gap-1 text-xs font-normal text-emerald-400">
            <CheckCircle2 size={13} />{' '}{tr('найдено')}
          </span>
        ) : chk.problem ? (
          <span className={`flex items-center gap-1 text-xs font-normal ${chk.optional ? 'text-amber-300' : 'text-red-300'}`}>
            <TriangleAlert size={13} /> {chk.problem}
          </span>
        ) : (
          <span className="text-xs font-normal text-ink-400">{tr('не задано')}</span>
        )}
      </div>
      <div className="flex gap-1.5">
        <input title={tr('Путь можно вставить целиком или выбрать кнопкой справа')}
          value={props.value}
          onChange={(e) => props.onChange(e.target.value)}
          spellCheck={false}
          className="h-9 min-w-0 flex-1 rounded-md bg-ink-800 px-3 font-mono text-[12px] text-ink-100 ring-1 ring-ink-600 outline-none focus:ring-gold-600"
        />
        <Button onClick={props.onPick} title={def.file ? tr('Выбрать файл') : tr('Выбрать папку')} className="h-9">
          <FolderOpen size={15} />
        </Button>
        <Button onClick={() => void findOne()} title={tr('Поискать на дисках')} className="h-9">
          <Search size={15} />
        </Button>
      </div>
      <div className="mt-1 text-[11px] text-ink-400">{def.hint}</div>
      {cands && (
        <div className="mt-1.5 rounded-md bg-ink-850 p-2 text-[12px] ring-1 ring-ink-700">
          {cands.length === 0 ? (
            <span className="text-ink-400">{tr('Ничего не найдено — выберите вручную.')}</span>
          ) : (
            cands.slice(0, 8).map((c) => (
              <button
                key={c}
                onClick={() => {
                  props.onChange(c)
                  setCands(null)
                }}
                className="block w-full truncate rounded px-1.5 py-0.5 text-left font-mono text-ink-200 hover:bg-ink-700"
              >
                {c}
              </button>
            ))
          )}
        </div>
      )}
    </div>
  )
}

export function PathPicker(props: { def: PathDef; start: string; onClose: () => void; onPick: (p: string) => void }) {
  const { def } = props
  const [list, setList] = useState<FsList | null>(null)
  const [err, setErr] = useState('')
  const open = (p: string) => {
    api
      .fsList(p, def.file ?? '')
      .then((l) => {
        setList(l)
        setErr(l.error ?? '')
      })
      .catch((e) => setErr(e instanceof ApiError ? e.message : String(e)))
  }
  useEffect(() => {
    open(props.start)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])
  const join = (dir: string, name: string) => (dir.endsWith('\\') ? dir + name : `${dir}\\${name}`)
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4" onMouseDown={props.onClose}>
      <div className="flex max-h-[80vh] w-full max-w-xl flex-col rounded-lg bg-ink-850 ring-1 ring-ink-600" onMouseDown={(e) => e.stopPropagation()}>
        <div className="flex items-center gap-2 border-b border-ink-700 px-4 py-2.5">
          <div className="flex-1 text-sm font-medium text-ink-100">
            {def.file ? tr('Выбор файла (*.{0})', def.file) : tr('Выбор папки')}: {def.label}
          </div>
          <button title={tr('Закрыть')} onClick={props.onClose} className="text-ink-400 hover:text-ink-100">
            <X size={16} />
          </button>
        </div>
        <div className="flex items-center gap-1.5 px-4 py-2">
          <Button onClick={() => open(list?.parent ?? '')} disabled={!list || list.parent === null} title={tr('Вверх')} className="h-8">
            <ArrowUp size={14} />
          </Button>
          <Button onClick={() => open('')} title={tr('Диски')} className="h-8">
            <HardDrive size={14} />
          </Button>
          <div className="min-w-0 flex-1 truncate font-mono text-[12px] text-ink-300">{list?.path || tr('Компьютер')}</div>
        </div>
        <div className="min-h-[240px] flex-1 overflow-y-auto px-2 pb-2">
          {err && <div className="px-2 py-1 text-xs text-red-300">{err}</div>}
          {list?.places?.map((p) => (
            <Row key={p.path} icon={<HardDrive size={14} />} name={p.name === p.path ? p.name : `${p.name} — ${p.path}`} onClick={() => open(p.path)} />
          ))}
          {list?.dirs.map((d) => <Row key={d} icon={<Folder size={14} />} name={d} onClick={() => open(join(list.path, d))} />)}
          {list?.files.map((f) => (
            <Row key={f} icon={<File size={14} />} name={f} onClick={() => props.onPick(join(list.path, f))} accent />
          ))}
          {list?.cut && <div className="px-2 py-1 text-xs text-ink-400">{tr('Показаны первые 2000 записей')}</div>}
          {list && list.path && list.dirs.length === 0 && list.files.length === 0 && !err && <div className="px-2 py-1 text-xs text-ink-400">{tr('Пусто')}</div>}
        </div>
        <div className="flex items-center gap-2 border-t border-ink-700 px-4 py-2.5">
          <div className="flex-1 text-[11px] text-ink-400">
            {def.file ? tr('Нажмите на файл, чтобы выбрать его.') : tr('Откройте нужную папку и нажмите «Выбрать эту папку».')}
          </div>
          {!def.file && (
            <Button title={tr('Подставить открытую папку в поле')} variant="primary" onClick={() => list?.path && props.onPick(list.path)} disabled={!list?.path}>
              {tr('Выбрать эту папку')}
            </Button>
          )}
        </div>
      </div>
    </div>
  )
}

function Row(props: { icon: ReactNode; name: string; onClick: () => void; accent?: boolean }) {
  return (
    <button
      onClick={props.onClick}
      className={`flex w-full items-center gap-2 rounded px-2 py-1 text-left text-[13px] hover:bg-ink-700 ${props.accent ? 'text-gold-300' : 'text-ink-200'}`}
    >
      <span className="shrink-0 text-ink-400">{props.icon}</span>
      <span className="truncate">{props.name}</span>
    </button>
  )
}
