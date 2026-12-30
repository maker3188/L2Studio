// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useState } from 'react'
import { CloudDownload, ExternalLink, FolderOpen, Hammer, Loader2, RefreshCw, Square, TriangleAlert, Undo2 } from 'lucide-react'
import { api, ApiError, type MobiusBuildInfo, type MobiusPlanFile, type MobiusState } from './api'
import { Badge, Button, Seg, useToast } from './ui'
import { PathPicker } from './SettingsView'
import { LOCALE, tr, trx } from './i18n'

type Tone = 'neutral' | 'gold' | 'green' | 'red' | 'blue'
type Page = 'update' | 'clean'

const ACTION: Record<string, { label: string; tone: Tone; help: string }> = {
  conflict: { label: tr('конфликт'), tone: 'red', help: tr('И вы, и команда Mobius изменили одно и то же место') },
  merge: { label: tr('объединён'), tone: 'gold', help: tr('Ваши правки остались, правки команды добавлены') },
  kept: { label: tr('ваш вариант'), tone: 'neutral', help: tr('Файл не трогаем') },
  delete: { label: tr('удаляется'), tone: 'neutral', help: tr('Команда убрала этот файл, вы его не меняли') },
  new: { label: tr('новый'), tone: 'green', help: tr('Такого файла у вас не было') },
  update: { label: tr('обновляется'), tone: 'blue', help: tr('Вы его не меняли, берём новую версию') },
}
const WHY: Record<string, string> = {
  gone: tr('вы удалили его раньше'),
  removed: tr('команда убрала файл, но в нём есть ваши правки: он останется, сервер его может уже не читать'),
  binary: tr('не текст, объединить нельзя'),
  both: tr('файл появился и у вас, и у команды'),
  different: tr('версии слишком разные, объединить по строкам нельзя'),
  lines: tr('спорные места остаются вашими, остальное обновляется'),
}

const msg = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const day = (s?: string | null) => (s ? new Date(s).toLocaleDateString(LOCALE, { day: '2-digit', month: '2-digit', year: 'numeric' }) : '')

export function UpdatesView({ onChanged }: { onChanged: () => void }) {
  const toast = useToast()
  const [page, setPage] = useState<Page>('update')
  const [st, setSt] = useState<MobiusState | null>(null)
  const [busy, setBusy] = useState(false)

  const load = useCallback(() => api.mobius().then(setSt), [])
  useEffect(() => {
    load().catch((e) => toast('err', msg(e)))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])
  const running = !!st?.running
  useEffect(() => {
    if (!running) return
    const t = window.setInterval(() => void load().catch(() => {}), 700)
    return () => window.clearInterval(t)
  }, [running, load])
  const done = st?.done
  useEffect(() => {
    if (running || !done) return
    if (done.kind === 'applied') toast('ok', tr('Сервер обновлён, записано файлов: {0}', done.files ?? 0))
    if (done.kind === 'undone') toast('ok', tr('Обновление отменено, возвращено файлов: {0}', done.files ?? 0))
    if (done.kind !== 'clean') onChanged()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [running])

  const act = async (f: () => Promise<MobiusState>, ok?: string) => {
    setBusy(true)
    try {
      setSt(await f())
      if (ok) toast('ok', ok)
    } catch (e) {
      toast('err', msg(e))
    } finally {
      setBusy(false)
    }
  }
  if (!st) return null
  return (
    <div className="h-full overflow-y-auto p-6">
      <div className="mx-auto max-w-5xl space-y-4">
        <div>
          <div className="mb-1 flex flex-wrap items-center gap-3">
            <h1 className="text-lg font-semibold text-ink-100">{tr('Обновления Mobius')}</h1>
            <Seg
              value={page}
              onChange={setPage}
              options={[
                { value: 'update', label: tr('Обновить мой сервер'), title: tr('Новые исправления команды L2J Mobius для вашей сборки') },
                { value: 'clean', label: tr('Скачать чистую сборку'), title: tr('Последняя версия сервера любой хроники в новую папку') },
              ]}
            />
          </div>
          <p className="text-xs leading-relaxed text-ink-400">
            {page === 'update'
              ? tr('Студия берёт новые исправления из открытого репозитория L2J Mobius, сравнивает их с вашим сервером и сохраняет всё, что меняли вы. Перед записью делается копия, обновление отменяется одной кнопкой.')
              : tr('Студия скачает исходники выбранной хроники, соберёт из них сервер и разложит по папкам. Ничего ставить отдельно не нужно.')}
          </p>
        </div>
        {st.error && <div className="whitespace-pre-wrap rounded-lg bg-red-900/30 p-3 text-xs text-red-200 ring-1 ring-red-500/40">{st.error}</div>}
        {running && (
          <div className="flex items-center gap-2 rounded-lg bg-ink-850 p-3 text-xs text-ink-200 ring-1 ring-ink-700">
            <Loader2 size={14} className="animate-spin text-gold-300" />
            <span className="flex-1">{st.stage || tr('Работаю…')}</span>
            <Button title={tr('Прервать. Файлы сервера останутся как были')} onClick={() => void act(api.mobiusStop)}>
              <Square size={12} /> {tr('Остановить')}
            </Button>
          </div>
        )}
        {page === 'update' ? <Update st={st} busy={busy || running} act={act} /> : <Clean st={st} busy={busy || running} act={act} />}
      </div>
    </div>
  )
}

type Act = (f: () => Promise<MobiusState>, ok?: string) => Promise<void>

function Update({ st, busy, act }: { st: MobiusState; busy: boolean; act: Act }) {
  const [date, setDate] = useState('')
  const [pick, setPick] = useState(false)
  const commits = st.commits ?? []
  if (st.problem) return <div className="rounded-lg bg-ink-850 p-4 text-sm text-ink-300 ring-1 ring-ink-700">{st.problem}</div>
  return (
    <>
      <div className="space-y-3 rounded-lg bg-ink-850 p-4 ring-1 ring-ink-700">
        <div className="flex flex-wrap items-center gap-2 text-[13px] text-ink-200">
          <Badge tone="gold">{st.chronicle}</Badge>
          {st.baseDate ? (
            <span>
              {tr('Ваша версия: {0}', day(st.baseDate))}{' '}
              <span className="text-xs text-ink-500">{st.baseBy === 'hand' ? tr('(дату указали вы)') : st.baseBy === 'update' ? tr('(после обновления)') : tr('(по дате сборки сервера)')}</span>
            </span>
          ) : (
            <span className="text-ink-400">{tr('Версия вашего сервера определится при первой проверке')}</span>
          )}
          <span className="flex-1" />
          <a className="inline-flex items-center gap-1 text-xs text-ink-400 hover:text-gold-300" href={st.web} target="_blank" rel="noreferrer" title={tr('Открыть эту сборку на GitLab')}>
            GitLab <ExternalLink size={11} />
          </a>
        </div>
        <div className="flex flex-wrap items-center gap-3">
          <Button variant="primary" disabled={busy} onClick={() => void act(api.mobiusCheck)} title={tr('Спросить у GitLab, что нового для вашей сборки. О вашем сервере ничего не отправляется')}>
            <RefreshCw size={14} /> {tr('Проверить обновления')}
          </Button>
          <label className="flex items-center gap-1.5 text-xs text-ink-300">
            <input type="checkbox" checked={st.auto} disabled={busy} title={tr('Раз в сутки, пока студия открыта. Само ничего не устанавливается')} onChange={(e) => void act(() => api.mobiusSettings({ auto: e.target.checked }))} />
            {tr('проверять каждый день')}
          </label>
          {st.checkedAt && <span className="text-xs text-ink-500">{tr('проверено {0}', new Date(st.checkedAt).toLocaleString(LOCALE))}</span>}
        </div>
        <details className="text-xs text-ink-400">
          <summary className="cursor-pointer hover:text-ink-200">{tr('Если версия определилась неверно или у вас свои исходники')}</summary>
          <div className="mt-2 space-y-3">
            <div className="flex flex-wrap items-center gap-2">
              <label className="flex items-center gap-2">
                {tr('Сервер собран')}
                <input type="date" className="h-8 rounded-md bg-ink-800 px-2 text-ink-100 ring-1 ring-ink-600" value={date} onChange={(e) => setDate(e.target.value)} />
              </label>
              <Button disabled={busy || !date} title={tr('Считать, что сервер сделан из версии этого дня')} onClick={() => void act(() => api.mobiusBase(date))}>
                {tr('Взять эту дату')}
              </Button>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <Button disabled={busy} title={tr('Папка, где лежит java\\org\\l2jmobius вашей сборки. Её правки тоже объединятся с новыми')} onClick={() => setPick(true)}>
                <FolderOpen size={13} /> {tr('Мои исходники Java')}
              </Button>
              {st.sourceDir ? (
                <>
                  <span className="font-mono">{st.sourceDir}</span>
                  <Button disabled={busy} title={tr('Собирать из исходников Mobius без ваших')} onClick={() => void act(() => api.mobiusSettings({ sourceDir: '' }))}>
                    {tr('Убрать')}
                  </Button>
                </>
              ) : (
                <span>{tr('Нужны, только если вы меняли код ядра. Студия объединит ваши изменения с новыми и соберёт общий jar.')}</span>
              )}
            </div>
          </div>
        </details>
      </div>

      {st.checkedAt && !st.plan && (
        <div className="space-y-2">
          <div className="flex items-center gap-3">
            <h2 className="flex-1 text-sm font-medium text-ink-100">{commits.length ? tr('Новых изменений: {0}', commits.length) : st.jarBase ? tr('Файлы последней версии, jar сервера прежние') : tr('У вас последняя версия')}</h2>
            {(commits.length > 0 || st.jarBase) && (
              <Button variant="primary" disabled={busy} onClick={() => void act(api.mobiusPrepare)} title={tr('Скачать новую версию и показать, что изменится. На сервер пока ничего не пишется')}>
                <CloudDownload size={14} /> {tr('Подготовить обновление')}
              </Button>
            )}
          </div>
          {commits.length > 0 && (
            <div className="max-h-96 overflow-y-auto rounded-lg ring-1 ring-ink-700">
              {commits.map((c) => (
                <div key={c.id} className="flex gap-3 border-t border-ink-800 px-3 py-1.5 text-[13px] first:border-t-0">
                  <span className="w-20 shrink-0 text-xs leading-5 text-ink-500">{day(c.date)}</span>
                  <span className={c.title.startsWith('Release') ? 'font-medium text-gold-300' : 'text-ink-200'}>{c.title}</span>
                </div>
              ))}
            </div>
          )}
        </div>
      )}
      {st.plan && <Plan st={st} busy={busy} act={act} />}
      {st.last && !st.plan && (
        <div className="flex flex-wrap items-center gap-3 rounded-lg bg-ink-850 p-3 text-xs text-ink-300 ring-1 ring-ink-700">
          <span className="flex-1">
            {tr('Последнее обновление: {0}. Копия прежних файлов: {1}', new Date(st.last.time).toLocaleString(LOCALE), st.last.backup)}
          </span>
          <Button variant="danger" disabled={busy || st.serverUp} title={st.serverUp ? tr('Сначала остановите сервер') : tr('Вернуть все файлы, которые изменило обновление')} onClick={() => void act(api.mobiusRollback)}>
            <Undo2 size={13} /> {tr('Отменить обновление')}
          </Button>
        </div>
      )}
      {pick && (
        <PathPicker
          def={{ key: 'mobiusDistDir', label: tr('Мои исходники Java'), hint: tr('Папка, внутри которой лежит java\\org\\l2jmobius') }}
          start={st.sourceDir}
          onClose={() => setPick(false)}
          onPick={(d) => {
            setPick(false)
            void act(() => api.mobiusSettings({ sourceDir: d }))
          }}
        />
      )}
    </>
  )
}

function Plan({ st, busy, act }: { st: MobiusState; busy: boolean; act: Act }) {
  const p = st.plan!
  const [choice, setChoice] = useState<Record<string, string>>({})
  const ownCode = p.ownCode ?? []
  const risky = ownCode.length > 0
  const [jars, setJars] = useState(!risky)
  const [show, setShow] = useState<string>(p.count.conflict ? 'conflict' : p.count.merge ? 'merge' : 'all')
  const rows = p.files.filter((f) => show === 'all' || f.action === show)
  const total = Object.entries(p.count).reduce((a, [k, n]) => a + (k === 'kept' ? 0 : n), 0)
  return (
    <div className="space-y-3">
      <div className="space-y-2 rounded-lg bg-ink-850 p-4 text-[13px] text-ink-200 ring-1 ring-ink-700">
        <div className="font-medium text-ink-100">{tr('Обновление готово: изменится файлов {0}', total + (jars ? p.jars.length : 0))}</div>
        <ul className="list-disc space-y-1 pl-5 text-xs text-ink-300">
          <li>{tr('Ваш сервер совпадает с исходной версией на {0}%. Файлов с вашими правками, которых обновление не касается: {1}.', p.share, p.mine)}</li>
          {p.jars.length > 0 && <li>{tr('Собраны новые jar: {0}. Изменено файлов кода: {1}.', p.jars.join(', '), p.java)}</li>}
          {p.sql.length > 0 && (
            <li className="text-gold-300">
              {tr('В новой версии изменились таблицы базы ({0}). Файлы SQL обновятся, но саму базу студия не меняет: проверьте их перед запуском.', p.sql.length)}
              <div className="font-mono text-[11px] text-ink-400">{p.sql.slice(0, 12).join(', ')}{p.sql.length > 12 ? ' …' : ''}</div>
            </li>
          )}
        </ul>
        {p.share < 60 && (
          <Warn>{tr('Совпадений мало: похоже, версия определена неверно. Укажите дату сборки сервера выше и подготовьте обновление ещё раз.')}</Warn>
        )}
        {p.javaOld && <Warn>{tr('Новой версии нужна Java {0}, а сервер запускается на Java {1}. Уберите свой java.exe в настройках студии: тогда сервер возьмёт Java студии.', p.javaOld[0], p.javaOld[1])}</Warn>}
        {risky && (
          <Warn>
            {tr('В ваших jar есть код, которого нет у Mobius (классов: {0}). Новые jar его не содержат. Укажите свои исходники выше, тогда студия объединит код, или оставьте свои jar.', ownCode.length)}
            <div className="font-mono text-[11px] text-ink-400">{ownCode.slice(0, 6).map((c) => c.replace(/^org\/l2jmobius\//, '').replace(/\.class$/, '')).join(', ')}{ownCode.length > 6 ? ' …' : ''}</div>
          </Warn>
        )}
        {p.jars.length > 0 && (
          <label className="flex items-center gap-1.5 text-xs text-ink-200">
            <input type="checkbox" checked={jars} onChange={(e) => setJars(e.target.checked)} title={tr('Без новых jar часть исправлений не заработает')} />
            {tr('заменить jar сервера новыми')}
          </label>
        )}
        {!jars && <div className="text-xs text-ink-400">{tr('Файлы данных новой версии иногда требуют нового jar. После запуска посмотрите лог сервера.')}</div>}
        <div className="flex flex-wrap items-center gap-2 pt-1">
          <Button variant="primary" disabled={busy || st.serverUp} title={st.serverUp ? tr('Сначала остановите сервер') : tr('Сделать копию и записать новую версию')} onClick={() => void act(() => api.mobiusApply(choice, jars))}>
            <CloudDownload size={14} /> {tr('Обновить сервер')}
          </Button>
          <Button disabled={busy} title={tr('Подготовить заново: например, после ваших правок')} onClick={() => void act(api.mobiusPrepare)}>
            <RefreshCw size={13} /> {tr('Подготовить заново')}
          </Button>
          {st.serverUp && <span className="text-xs text-gold-300">{tr('Сервер запущен: остановите его, чтобы обновить')}</span>}
        </div>
      </div>
      <Seg
        value={show}
        onChange={setShow}
        options={[
          ...Object.keys(ACTION)
            .filter((k) => p.count[k])
            .map((k) => ({ value: k, label: `${ACTION[k]!.label} ${p.count[k]}`, title: ACTION[k]!.help })),
          { value: 'all', label: tr('все'), title: tr('Весь список') },
        ]}
      />
      <div className="overflow-hidden rounded-lg ring-1 ring-ink-700">
        {rows.slice(0, 300).map((f) => (
          <PlanRow key={f.id} f={f} value={choice[f.id] ?? ''} set={(v) => setChoice((c) => ({ ...c, [f.id]: v }))} />
        ))}
        {(rows.length > 300 || (show !== 'all' && (p.count[show] ?? 0) > rows.length)) && <div className="px-3 py-2 text-xs text-ink-500">{tr('Показаны первые {0}', Math.min(300, rows.length))}</div>}
      </div>
    </div>
  )
}

function Warn({ children }: { children: React.ReactNode }) {
  return (
    <div className="flex gap-2 rounded bg-gold-900/40 p-2 text-xs leading-relaxed text-ink-200 ring-1 ring-gold-600/40">
      <TriangleAlert size={14} className="mt-0.5 shrink-0 text-gold-300" />
      <div>{children}</div>
    </div>
  )
}

function PlanRow({ f, value, set }: { f: MobiusPlanFile; value: string; set: (v: string) => void }) {
  const a = ACTION[f.action]!
  return (
    <div className="border-t border-ink-800 px-3 py-1.5 first:border-t-0">
      <div className="flex items-center gap-2 text-xs">
        <span title={a.help}>
          <Badge tone={a.tone}>{a.label}</Badge>
        </span>
        <span className="min-w-0 truncate font-mono text-ink-100" title={f.id}>
          {f.id.replace(/^server\//, '')}
        </span>
        {f.why && <span className="text-ink-400">{WHY[f.why] ?? f.why}</span>}
        <span className="flex-1" />
        {f.action === 'conflict' && (
          <select title={tr('Чью версию оставить')} className="h-6 rounded bg-ink-800 px-1 text-ink-100 ring-1 ring-ink-600" value={value} onChange={(e) => set(e.target.value)}>
            <option value="">{f.why === 'lines' ? tr('моё в спорных местах') : tr('оставить мой файл')}</option>
            <option value="theirs">{tr('взять файл Mobius целиком')}</option>
            {f.why === 'lines' && <option value="skip">{tr('не трогать файл')}</option>}
          </select>
        )}
      </div>
      {f.conflicts.map((c) => (
        <div key={c.line} className="mt-1 grid gap-2 pl-4 font-mono text-[11px] @2xl:grid-cols-2">
          <pre className="overflow-x-auto rounded bg-ink-900 p-1.5 text-ink-300">
            <span className="text-ink-500">{tr('у вас, строка {0}', c.line)}{'\n'}</span>
            {c.mine || tr('(удалено)')}
          </pre>
          <pre className="overflow-x-auto rounded bg-ink-900 p-1.5 text-ink-300">
            <span className="text-ink-500">Mobius{'\n'}</span>
            {c.theirs || tr('(удалено)')}
          </pre>
        </div>
      ))}
      {f.places > f.conflicts.length && <div className="pl-4 text-[11px] text-ink-500">{tr('всего спорных мест: {0}', f.places)}</div>}
    </div>
  )
}

function Clean({ st, busy, act }: { st: MobiusState; busy: boolean; act: Act }) {
  const [builds, setBuilds] = useState<MobiusBuildInfo[]>([])
  const [id, setId] = useState('CT_0_Interlude')
  const [dir, setDir] = useState('')
  const [pick, setPick] = useState(false)
  useEffect(() => {
    api.mobiusBuilds().then(setBuilds).catch(() => {})
  }, [])
  const b = builds.find((x) => x.id === id)
  return (
    <div className="space-y-3 rounded-lg bg-ink-850 p-4 ring-1 ring-ink-700">
      <div className="grid gap-3 @2xl:grid-cols-2">
        <label className="text-xs text-ink-400">
          {tr('Хроника')}
          <select className="mt-1 h-8 w-full rounded-md bg-ink-800 px-2 text-[13px] text-ink-100 ring-1 ring-ink-600" value={id} onChange={(e) => setId(e.target.value)}>
            {builds.map((x) => (
              <option key={x.id} value={x.id}>
                {x.title}
              </option>
            ))}
          </select>
        </label>
        <label className="text-xs text-ink-400">
          {tr('Новая папка для сервера')}
          <span className="mt-1 flex gap-1">
            <input className="h-8 w-full rounded-md bg-ink-800 px-2 text-[13px] text-ink-100 ring-1 ring-ink-600" placeholder="C:\L2\interlude" value={dir} onChange={(e) => setDir(e.target.value)} />
            <Button title={tr('Выбрать пустую папку')} onClick={() => setPick(true)}>
              <FolderOpen size={14} />
            </Button>
          </span>
        </label>
      </div>
      {b && !b.client && <div className="text-xs text-gold-300">{tr('Для этой хроники нет готовых описаний файлов клиента: студия будет изучать клиент сама.')}</div>}
      <Button variant="primary" disabled={busy || !dir.trim()} onClick={() => void act(() => api.mobiusClean(id, dir))} title={tr('Скачать исходники, собрать jar и разложить сервер в эту папку')}>
        <Hammer size={14} /> {tr('Скачать и собрать')}
      </Button>
      {st.done?.kind === 'clean' && (
        <div className="rounded bg-emerald-500/10 p-3 text-xs leading-relaxed text-ink-200 ring-1 ring-emerald-500/30">
          {trx('Готово: {0} лежит в {1}. Добавьте его проектом: список проектов слева вверху, «Добавить». Базу данных для нового сервера создаёт db_installer из этой же папки.', st.done.title, <code>{st.done.dir}</code>)}
        </div>
      )}
      {pick && <PathPicker def={{ key: 'sandboxDir', label: tr('Новая папка для сервера'), hint: tr('Пустая папка') }} start={dir} onClose={() => setPick(false)} onPick={(d) => { setPick(false); setDir(d) }} />}
    </div>
  )
}
