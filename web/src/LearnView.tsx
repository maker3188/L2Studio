// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useMemo, useState } from 'react'
import { Check, ChevronDown, ChevronRight, Eye, FolderOpen, GraduationCap, Loader2, Pencil, Radar, Square, Table2, X } from 'lucide-react'
import { api, ApiError, type LearnAddons, type LearnDiff, type LearnEvent, type LearnField, type LearnFile, type LearnState } from './api'
import { Badge, Button, Empty, Seg, useToast } from './ui'
import { PathPicker } from './SettingsView'
import { LOCALE, tr, trx } from './i18n'

type Tone = 'neutral' | 'gold' | 'green' | 'red' | 'blue'
type Pane = 'events' | 'files' | 'addons'

const STATUS: Record<string, { label: string; tone: Tone; help: string }> = {
  known: { label: tr('понятен'), tone: 'green', help: tr('Устроен как обычный файл этой хроники') },
  accepted: { label: tr('изучен'), tone: 'green', help: tr('Студия читает и пишет его по изученной структуре') },
  other: { label: tr('от другой хроники'), tone: 'blue', help: tr('Файл собран как в другой хронике') },
  learned: { label: tr('изменён, разобран'), tone: 'gold', help: tr('В файле есть поля, которых нет в обычном: студия их нашла') },
  drafted: { label: tr('разобран с нуля'), tone: 'gold', help: tr('Такого файла нет ни в одной хронике: структура выведена из самих данных') },
  unknown: { label: tr('не понят'), tone: 'red', help: tr('Структуру найти не удалось. Файл остаётся нетронутым') },
  protected: { label: tr('закрыт защитой'), tone: 'neutral', help: tr('Зашифрован защитой сервера. Студия чужую защиту не вскрывает: нужны исходные файлы') },
  locked: { label: tr('не расшифрован'), tone: 'neutral', help: tr('Незнакомый шифр') },
  text: { label: tr('текст'), tone: 'neutral', help: tr('Обычный текст, таблицы внутри нет') },
  plain: { label: tr('не таблица'), tone: 'neutral', help: tr('Файл без записей') },
  names: { label: tr('таблица имён'), tone: 'neutral', help: tr('Обновляется сама вместе с другими файлами') },
  empty: { label: tr('пустой'), tone: 'neutral', help: tr('В файле нет данных') },
}

const SURE: Record<string, { label: string; tone: Tone }> = {
  high: { label: tr('уверенно'), tone: 'green' },
  medium: { label: tr('вероятно'), tone: 'gold' },
  low: { label: tr('проверьте глазами'), tone: 'red' },
}

const GUESS: Record<string, string> = {
  counter: tr('счётчик списка'),
  empty: tr('пустая строка'),
  zero: tr('всегда 0'),
  constant: tr('одно и то же значение'),
  resource: tr('путь к иконке, модели или текстуре'),
  text: tr('текст'),
  ratio: tr('дробное число'),
  fraction: tr('дробное число'),
  flag: tr('да или нет'),
  colour: tr('цвет'),
  name: tr('имя из таблицы имён'),
  id: tr('номер (id)'),
  link: tr('ссылка на другую запись'),
  number: tr('число'),
}

const msg = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const time = (t: string) => new Date(t).toLocaleString(LOCALE, { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' })

export function LearnView({ onOpenDat, onChanged }: { onOpenDat: (file: string, q?: string) => void; onChanged: () => void }) {
  const toast = useToast()
  const [st, setSt] = useState<LearnState | null>(null)
  const [pane, setPane] = useState<Pane>('files')
  const [names, setNames] = useState<string[]>([])
  const [pick, setPick] = useState(false)
  const [open, setOpen] = useState('')

  const load = useCallback((full: boolean) => api.learn(full).then((s) => setSt((o) => (full ? s : { ...s, files: o?.files }))), [])
  useEffect(() => {
    load(true).catch((e) => toast('err', msg(e)))
    api.learnChronicles().then(setNames).catch(() => {})
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const running = !!st?.running
  const watching = !!st?.watch
  const stamp = `${st?.at ?? ''}|${st?.events[0]?.time ?? ''}|${st?.events.length ?? 0}`
  useEffect(() => {
    if (!running && !watching) return
    const t = window.setInterval(() => void load(false).catch(() => {}), running ? 500 : 2000)
    return () => window.clearInterval(t)
  }, [running, watching, load])
  useEffect(() => {
    if (st && !running) {
      void load(true).catch(() => {})
      onChanged()
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [running, stamp])

  const act = async (f: () => Promise<LearnState>, ok?: string) => {
    try {
      const s = await f()
      setSt((o) => ({ ...s, files: s.files ?? o?.files }))
      if (ok) toast('ok', ok)
    } catch (e) {
      toast('err', msg(e))
    }
  }

  const files = useMemo(() => st?.files ?? [], [st])
  const count = useMemo(() => {
    const c = { good: 0, learned: 0, wait: 0, bad: 0, closed: 0 }
    for (const f of files) {
      if (f.status === 'known') c.good++
      else if (f.accepted) c.learned++
      else if (['other', 'learned', 'drafted'].includes(f.status)) c.wait++
      else if (f.status === 'unknown') c.bad++
      else if (['protected', 'locked'].includes(f.status)) c.closed++
    }
    return c
  }, [files])

  if (!st) return null
  const p = st.progress
  return (
    <div className="h-full overflow-y-auto p-6">
      <div className="mx-auto max-w-5xl space-y-4">
        <div>
          <h1 className="text-lg font-semibold text-ink-100">{tr('Изучение клиента')}</h1>
          <p className="text-xs leading-relaxed text-ink-400">
            {tr('Студия сама узнаёт хронику клиента и разбирает файлы .dat, которые авторы дополнений изменили: находит новые поля, проверяет, что файл собирается обратно без потерь, и сразу работает с ним. Файлы клиента при этом не меняются.')}
          </p>
        </div>

        {st.problem && <div className="rounded-lg bg-red-900/30 p-3 text-xs text-red-200 ring-1 ring-red-500/40">{st.problem}</div>}
        {st.error && <div className="rounded-lg bg-red-900/30 p-3 text-xs text-red-200 ring-1 ring-red-500/40">{st.error}</div>}

        <div className="flex flex-wrap items-center gap-2 rounded-lg bg-ink-850 p-3 ring-1 ring-ink-700">
          {running ? (
            <Button onClick={() => void act(api.learnStop)} title={tr('Прервать изучение. То, что уже принято, останется')}>
              <Square size={13} /> {tr('Остановить')}
            </Button>
          ) : (
            <Button variant="primary" disabled={!!st.problem} onClick={() => void act(api.learnStart)} title={tr('Прочитать все .dat клиента и разобрать незнакомые. Занимает от нескольких секунд до минуты')}>
              <GraduationCap size={14} /> {st.studied ? tr('Изучить заново') : tr('Изучить клиент')}
            </Button>
          )}
          <Button
            disabled={!st.studied || !!st.problem}
            onClick={() => void act(() => api.learnWatch(!st.watch), st.watch ? tr('Слежение выключено') : tr('Слежу за папкой клиента'))}
            title={tr('Пока включено, студия замечает каждый новый и изменённый файл клиента и сразу его изучает. Удобно при установке дополнения')}
          >
            {st.watch ? <Radar size={14} className="text-emerald-300" /> : <Eye size={14} />} {st.watch ? tr('Слежу за клиентом') : tr('Следить за клиентом')}
          </Button>
          <span className="flex-1" />
          <label className="flex items-center gap-2 text-xs text-ink-400">
            {tr('Хроника клиента')}
            <select
              className="h-8 max-w-60 rounded-md bg-ink-800 px-2 text-[13px] text-ink-100 ring-1 ring-ink-600"
              title={tr('Обычно студия узнаёт её сама. Выберите вручную, только если она ошиблась')}
              value={st.chronicleFixed ? st.chronicle : ''}
              onChange={(e) => void act(() => api.learnChronicle(e.target.value), tr('Хроника выбрана. Изучите клиент заново'))}
            >
              <option value="">{tr('сама: {0}', st.chronicle)}</option>
              {names.map((n) => (
                <option key={n} value={n}>
                  {n}
                </option>
              ))}
            </select>
          </label>
        </div>

        {running && (
          <div className="rounded-lg bg-ink-850 p-3 ring-1 ring-ink-700">
            <div className="mb-2 flex items-center gap-2 text-xs text-ink-300">
              <Loader2 size={13} className="animate-spin text-gold-300" />
              {p.stage === 'learn' ? tr('Разбираю {0}', p.file ?? '') : tr('Читаю файлы клиента')}
              <span className="flex-1" />
              {p.of ? `${p.done ?? 0} / ${p.of}` : ''}
            </div>
            <div className="h-1.5 overflow-hidden rounded bg-ink-700">
              <div className="h-full bg-gold-500 transition-all" style={{ width: `${p.of ? Math.round((100 * (p.done ?? 0)) / p.of) : 3}%` }} />
            </div>
          </div>
        )}

        {st.studied && (
          <>
            <div className="grid grid-cols-2 gap-2 @2xl:grid-cols-5">
              <Stat n={count.good} label={tr('понятны сразу')} tone="text-emerald-300" />
              <Stat n={count.learned} label={tr('изучены студией')} tone="text-gold-300" />
              <Stat n={count.wait} label={tr('ждут вашего решения')} tone={count.wait ? 'text-gold-300' : 'text-ink-300'} />
              <Stat n={count.bad} label={tr('не поняты')} tone={count.bad ? 'text-red-300' : 'text-ink-300'} />
              <Stat n={count.closed} label={tr('закрыты защитой')} tone="text-ink-300" />
            </div>
            <Seg
              value={pane}
              onChange={setPane}
              options={[
                { value: 'files', label: tr('Файлы'), title: tr('Все .dat клиента и что студия о них знает') },
                { value: 'events', label: tr('Лента изменений ({0})', st.events.length), title: tr('Что менялось в папке клиента, пока студия следила') },
                { value: 'addons', label: tr('Дополнения'), title: tr('Чем ваш клиент отличается от чистого') },
              ]}
            />
            {pane === 'files' && <Files files={files} open={open} setOpen={setOpen} act={act} onOpenDat={onOpenDat} onChanged={onChanged} />}
            {pane === 'events' && <Events st={st} onOpenDat={onOpenDat} onRebase={() => void act(api.learnRebase, tr('Запомнил клиент таким, какой он сейчас'))} />}
            {pane === 'addons' && <Addons st={st} onPick={() => setPick(true)} onClear={() => void act(() => api.learnClean(''))} />}
          </>
        )}
        {!st.studied && !running && !st.problem && (
          <div className="h-56">
            <Empty icon={<GraduationCap size={36} />} title={tr('Клиент ещё не изучен')}>
              {tr('Нажмите «Изучить клиент». Подойдёт Interlude, High Five и любая другая хроника, в том числе с чужими дополнениями.')}
            </Empty>
          </div>
        )}
      </div>
      {pick && (
        <PathPicker
          def={{ key: 'clientDir', label: tr('Чистый клиент'), hint: tr('Такой же клиент без дополнений. Студия только читает его') }}
          start={st.cleanDir}
          onClose={() => setPick(false)}
          onPick={(d) => {
            setPick(false)
            void act(() => api.learnClean(d), tr('Сравниваю с чистым клиентом'))
          }}
        />
      )}
    </div>
  )
}

function Stat({ n, label, tone }: { n: number; label: string; tone: string }) {
  return (
    <div className="rounded-lg bg-ink-850 px-3 py-2 ring-1 ring-ink-700">
      <div className={`text-xl font-semibold ${tone}`}>{n}</div>
      <div className="text-[11px] text-ink-400">{label}</div>
    </div>
  )
}

function Files(props: {
  files: LearnFile[]
  open: string
  setOpen: (f: string) => void
  act: (f: () => Promise<LearnState>, ok?: string) => Promise<void>
  onOpenDat: (file: string, q?: string) => void
  onChanged: () => void
}) {
  const { files, open, setOpen, act } = props
  const [q, setQ] = useState('')
  const [all, setAll] = useState(false)
  const odd = (f: LearnFile) => !['known', 'text', 'plain', 'names', 'empty'].includes(f.status)
  const rows = files.filter((f) => (all || q || odd(f)) && f.file.toLowerCase().includes(q.toLowerCase()))
  const hidden = files.length - files.filter(odd).length
  return (
    <div className="space-y-2">
      <div className="flex items-center gap-3">
        <input className="h-8 w-64 rounded-md bg-ink-800 px-2 text-[13px] text-ink-100 ring-1 ring-ink-600" placeholder={tr('Имя файла')} value={q} onChange={(e) => setQ(e.target.value)} />
        <label className="flex items-center gap-1.5 text-xs text-ink-300">
          <input type="checkbox" checked={all} onChange={(e) => setAll(e.target.checked)} title={tr('Показать и те файлы, которые устроены как обычно')} />
          {tr('показать и обычные ({0})', hidden)}
        </label>
      </div>
      {rows.length === 0 && <div className="rounded-lg bg-ink-850 p-4 text-sm text-ink-300 ring-1 ring-ink-700">{tr('Нестандартных файлов нет: студия читает и пишет весь клиент.')}</div>}
      <div className="overflow-hidden rounded-lg ring-1 ring-ink-700">
        {rows.map((f) => {
          const s = STATUS[f.accepted && f.status !== 'known' ? 'accepted' : f.status] ?? { label: f.status, tone: 'neutral' as Tone, help: '' }
          const on = open === f.file
          const fresh = (f.fields ?? []).filter((x) => x.origin === 'new').length
          return (
            <div key={f.file} className="border-t border-ink-700 first:border-t-0">
              <button className={`flex w-full items-center gap-2 px-3 py-2 text-left text-[13px] hover:bg-ink-800 ${on ? 'bg-ink-800' : ''}`} title={s.help} onClick={() => setOpen(on ? '' : f.file)}>
                {on ? <ChevronDown size={14} className="text-ink-400" /> : <ChevronRight size={14} className="text-ink-400" />}
                <span className="w-64 truncate font-mono text-xs text-ink-100">{f.file}</span>
                <Badge tone={s.tone}>{s.label}</Badge>
                {f.confidence && f.status !== 'known' && <Badge tone={SURE[f.confidence]?.tone}>{SURE[f.confidence]?.label ?? f.confidence}</Badge>}
                {fresh > 0 && <span className="text-xs text-gold-300">{tr('новых полей: {0}', fresh)}</span>}
                <span className="flex-1" />
                {f.records ? <span className="text-xs text-ink-500">{tr('записей: {0}', f.records.toLocaleString(LOCALE))}</span> : null}
              </button>
              {on && <FileCard f={f} act={act} onOpenDat={props.onOpenDat} onChanged={props.onChanged} help={s.help} />}
            </div>
          )
        })}
      </div>
    </div>
  )
}

function FileCard({ f, act, onOpenDat, onChanged, help }: { f: LearnFile; act: (f: () => Promise<LearnState>, ok?: string) => Promise<void>; onOpenDat: (file: string, q?: string) => void; onChanged: () => void; help: string }) {
  const toast = useToast()
  const [diff, setDiff] = useState<LearnDiff | null>(null)
  const [busy, setBusy] = useState(false)
  const found = ['other', 'learned', 'drafted', 'accepted'].includes(f.status)
  const readable = f.accepted || f.status === 'known'
  const fields = (f.fields ?? []).filter((x) => f.status === 'drafted' || x.origin)
  const showDiff = async () => {
    setBusy(true)
    try {
      setDiff(await api.learnDiff(f.file))
    } catch (e) {
      toast('err', msg(e))
    } finally {
      setBusy(false)
    }
  }
  return (
    <div className="space-y-3 bg-ink-900/60 px-4 py-3 text-xs text-ink-300">
      <div>
        {help}
        {f.status === 'other' && f.chronicle ? `: ${f.chronicle}` : ''}
        {f.problem ? <div className="mt-1 text-ink-400">{f.problem}</div> : null}
      </div>
      {found && (
        <div className="flex flex-wrap items-center gap-2">
          {f.verified === 'same' && <Badge tone="green">{tr('собирается обратно байт в байт')}</Badge>}
          {f.verified === 'equal' && <Badge tone="green">{tr('собирается обратно без потерь')}</Badge>}
          {f.verified === 'readonly' && <Badge tone="red">{tr('обратная сборка не сошлась: только чтение')}</Badge>}
          {(f.rivals ?? 0) > 0 && <span className="text-ink-400">{tr('Подходят и другие варианты ({0}): посмотрите на значения', f.rivals ?? 0)}</span>}
        </div>
      )}
      {f.status === 'unknown' && f.nearest && (
        <div className="text-ink-400">{tr('Ближе всего {0}: сходится {1} записей, дальше поле {2} не читается.', f.nearest.chronicle, f.nearest.records, f.nearest.field ?? '?')}</div>
      )}
      {fields.length > 0 && (
        <table className="w-full text-left">
          <thead className="text-[11px] text-ink-500">
            <tr>
              <th className="py-1 pr-3 font-medium">{tr('Поле')}</th>
              <th className="py-1 pr-3 font-medium">{tr('Тип')}</th>
              <th className="py-1 pr-3 font-medium">{tr('Похоже на')}</th>
              <th className="py-1 font-medium">{tr('Примеры значений')}</th>
            </tr>
          </thead>
          <tbody>
            {fields.slice(0, 80).map((x) => (
              <FieldRow key={x.name} f={f} x={x} act={act} />
            ))}
          </tbody>
        </table>
      )}
      <div className="flex flex-wrap gap-2">
        {found && !f.accepted && (
          <Button variant="primary" disabled={f.verified === 'readonly'} title={tr('Читать и писать этот файл по найденной структуре')} onClick={() => void act(() => api.learnAccept(f.file), tr('{0}: структура принята', f.file)).then(onChanged)}>
            <Check size={13} /> {tr('Использовать структуру')}
          </Button>
        )}
        {f.accepted && f.status !== 'known' && (
          <Button title={tr('Забыть структуру. Файл клиента не изменится')} onClick={() => void act(() => api.learnRevoke(f.file)).then(onChanged)}>
            <X size={13} /> {tr('Не использовать')}
          </Button>
        )}
        {readable && (
          <Button title={tr('Открыть таблицу этого файла')} onClick={() => onOpenDat(f.file)}>
            <Table2 size={13} /> {tr('Открыть таблицу')}
          </Button>
        )}
        {readable && (
          <Button disabled={busy} title={tr('Какие записи добавлены, изменены и удалены по сравнению с чистым клиентом или с первой копией')} onClick={() => void showDiff()}>
            {busy ? <Loader2 size={13} className="animate-spin" /> : <Eye size={13} />} {tr('Что изменилось')}
          </Button>
        )}
      </div>
      {diff && <Diff d={diff} onOpenDat={onOpenDat} />}
    </div>
  )
}

function FieldRow({ f, x, act }: { f: LearnFile; x: LearnField; act: (f: () => Promise<LearnState>, ok?: string) => Promise<void> }) {
  const [edit, setEdit] = useState<string | null>(null)
  const save = () => {
    const v = (edit ?? '').trim()
    setEdit(null)
    if (v && v !== x.name) void act(() => api.learnRename(f.file, x.name, v), tr('Поле названо {0}', v))
  }
  return (
    <tr className="border-t border-ink-800 align-top">
      <td className="py-1 pr-3 font-mono text-ink-100">
        {edit !== null ? (
          <input
            autoFocus
            title={tr('Имя поля: латинские буквы, цифры и _. Enter — сохранить')}
            className="h-6 w-40 rounded bg-ink-800 px-1 ring-1 ring-ink-600"
            value={edit}
            onChange={(e) => setEdit(e.target.value)}
            onBlur={save}
            onKeyDown={(e) => {
              if (e.key === 'Enter') save()
              if (e.key === 'Escape') setEdit(null)
            }}
          />
        ) : x.origin === 'new' ? (
          <button className="inline-flex items-center gap-1 hover:text-gold-300" title={tr('Дать полю понятное имя')} onClick={() => setEdit(x.name)}>
            {x.name} <Pencil size={11} className="text-ink-500" />
          </button>
        ) : (
          x.name
        )}
      </td>
      <td className="py-1 pr-3 font-mono text-ink-400">
        {x.type}
        {x.was ? ` ← ${x.was}` : ''}
      </td>
      <td className="py-1 pr-3 text-ink-200">{GUESS[x.guess ?? ''] ?? x.guess ?? ''}</td>
      <td className="py-1 font-mono text-ink-400">{(x.samples ?? []).slice(0, 4).join(' · ')}</td>
    </tr>
  )
}

const KIND: Record<string, { label: string; tone: Tone }> = {
  added: { label: tr('новая'), tone: 'green' },
  changed: { label: tr('изменена'), tone: 'gold' },
  removed: { label: tr('удалена'), tone: 'red' },
}

function Diff({ d, onOpenDat }: { d: LearnDiff; onOpenDat: (file: string, q?: string) => void }) {
  if (d.noReference) return <div className="text-ink-400">{tr('Сравнивать не с чем: этого файла нет ни в чистом клиенте, ни в первой копии.')}</div>
  if (d.same) return <div className="text-ink-400">{d.against === 'clean' ? tr('Файл такой же, как в чистом клиенте.') : tr('Файл не менялся с первого изучения.')}</div>
  return (
    <div className="space-y-2">
      <div className="text-ink-200">
        {tr('Записей: новых {0}, изменённых {1}, удалённых {2}.', d.added ?? 0, d.changed ?? 0, d.removed ?? 0)}
        {(d.newColumns ?? []).length > 0 && <span className="text-gold-300">{' '}{tr('Новые поля: {0}.', (d.newColumns ?? []).join(', '))}</span>}
        {(d.goneColumns ?? []).length > 0 && <span className="text-red-300">{' '}{tr('Пропали поля: {0}.', (d.goneColumns ?? []).join(', '))}</span>}
      </div>
      <div className="max-h-80 overflow-y-auto rounded ring-1 ring-ink-700">
        {(d.rows ?? []).map((r) => (
          <div key={r.kind + r.key} className="flex items-start gap-2 border-t border-ink-800 px-2 py-1 first:border-t-0">
            <Badge tone={KIND[r.kind]?.tone}>{KIND[r.kind]?.label ?? r.kind}</Badge>
            <button
              className="shrink-0 font-mono text-ink-100 hover:text-gold-300 disabled:hover:text-ink-100"
              disabled={r.kind === 'removed'}
              title={tr('Найти эту запись в таблице')}
              onClick={() => onOpenDat(d.file, r.key.split(' / ').pop()?.replace(/^\[|\]$/g, ''))}
            >
              {r.key}
            </button>
            {r.title && <span className="text-ink-300">{r.title}</span>}
            <span className="min-w-0 break-all font-mono text-[11px] text-ink-400">
              {r.fields.map(([n, a, b]) => (
                <span key={n} className="mr-3">
                  {n}: <s className="text-ink-500">{a}</s> → <span className="text-ink-200">{b}</span>
                </span>
              ))}
              {r.more ? tr('и ещё полей: {0}', r.more) : ''}
            </span>
          </div>
        ))}
      </div>
    </div>
  )
}

function eventText(e: LearnEvent): string {
  if (e.kind === 'removed') return tr('удалён из клиента')
  const what = e.kind === 'added' ? tr('новый файл') : tr('изменён')
  if (!e.status) return what
  const parts = [what]
  if (e.same) return tr('перезаписан, содержимое прежнее')
  if (e.newColumns?.length) parts.push(tr('новые поля: {0}', e.newColumns.join(', ')))
  if (e.rowsAdded) parts.push(tr('новых записей {0}', e.rowsAdded))
  if (e.rowsChanged) parts.push(tr('изменённых {0}', e.rowsChanged))
  if (e.rowsRemoved) parts.push(tr('удалённых {0}', e.rowsRemoved))
  return parts.join(' · ')
}

function Events({ st, onOpenDat, onRebase }: { st: LearnState; onOpenDat: (file: string) => void; onRebase: () => void }) {
  return (
    <div className="space-y-2">
      <div className="flex items-center gap-3 text-xs text-ink-400">
        <span className="flex-1">
          {st.watch ? tr('Положите дополнение в папку клиента: через несколько секунд здесь появится, что оно изменило.') : tr('Слежение выключено. Включите его перед установкой дополнения.')}
        </span>
        <Button title={tr('Дальше сравнивать с клиентом, какой он сейчас, и очистить ленту')} onClick={onRebase}>
          {tr('Запомнить как есть')}
        </Button>
      </div>
      {st.events.length === 0 ? (
        <div className="h-40">
          <Empty icon={<Radar size={32} />} title={tr('Изменений не было')} />
        </div>
      ) : (
        <div className="overflow-hidden rounded-lg ring-1 ring-ink-700">
          {st.events.map((e, i) => (
            <div key={`${e.time}${e.file}${i}`} className="flex items-center gap-3 border-t border-ink-700 px-3 py-2 text-[13px] first:border-t-0">
              <span className="w-24 shrink-0 text-xs text-ink-500">{time(e.time)}</span>
              <span className="w-56 truncate font-mono text-xs text-ink-100">{e.file}</span>
              <span className="flex-1 text-xs text-ink-300">{eventText(e)}</span>
              {e.own && <Badge>{tr('из студии')}</Badge>}
              {e.status && <Badge tone={e.ready ? 'green' : STATUS[e.status]?.tone}>{e.ready ? tr('студия готова с ним работать') : (STATUS[e.status]?.label ?? e.status)}</Badge>}
              {e.ready && (
                <button className="text-ink-400 hover:text-gold-300" title={tr('Открыть таблицу этого файла')} onClick={() => onOpenDat(e.file)}>
                  <Table2 size={14} />
                </button>
              )}
            </div>
          ))}
        </div>
      )}
    </div>
  )
}

function Addons({ st, onPick, onClear }: { st: LearnState; onPick: () => void; onClear: () => void }) {
  const toast = useToast()
  const [d, setD] = useState<LearnAddons | null>(null)
  const [busy, setBusy] = useState(false)
  useEffect(() => setD(null), [st.cleanDir])
  const run = async () => {
    setBusy(true)
    try {
      setD(await api.learnAddons())
    } catch (e) {
      toast('err', msg(e))
    } finally {
      setBusy(false)
    }
  }
  const list = (title: string, l: [string, number][] | undefined, tone: Tone) =>
    l && l.length > 0 ? (
      <div>
        <div className="mb-1 flex items-center gap-2 text-xs text-ink-300">
          <Badge tone={tone}>{l.length}</Badge> {title}
        </div>
        <div className="max-h-64 overflow-y-auto rounded-lg font-mono text-xs ring-1 ring-ink-700">
          {l.map(([n, s]) => (
            <div key={n} className="flex justify-between border-t border-ink-800 px-3 py-1 text-ink-200 first:border-t-0">
              <span>{n}</span>
              <span className="text-ink-500">{(s / 1024).toLocaleString(LOCALE, { maximumFractionDigits: 0 })} {tr('КБ')}</span>
            </div>
          ))}
        </div>
      </div>
    ) : null
  return (
    <div className="space-y-3">
      <p className="text-xs text-ink-400">
        {tr('Укажите такой же клиент без дополнений, и студия покажет, что добавили авторы сборки: новые модели, текстуры, интерфейс и записи в таблицах. С ним же она точнее находит новые поля.')}
      </p>
      <div className="flex flex-wrap items-center gap-2">
        <Button onClick={onPick} title={tr('Папка чистого клиента. Студия её только читает')}>
          <FolderOpen size={14} /> {st.cleanDir ? tr('Другой чистый клиент') : tr('Указать чистый клиент')}
        </Button>
        {st.cleanDir && (
          <>
            <Button variant="primary" disabled={busy} onClick={() => void run()} title={tr('Сравнить файлы двух клиентов')}>
              {busy ? <Loader2 size={14} className="animate-spin" /> : <Eye size={14} />} {tr('Сравнить')}
            </Button>
            <Button onClick={onClear} title={tr('Больше не сравнивать с этой папкой')}>
              <X size={13} /> {tr('Убрать')}
            </Button>
            <span className="font-mono text-xs text-ink-400">{st.cleanDir}</span>
          </>
        )}
      </div>
      {d && (
        <div className="space-y-3">
          {!d.added?.length && !d.changed?.length && !d.removed?.length && <div className="text-xs text-ink-300">{tr('Клиенты одинаковые.')}</div>}
          {list(tr('добавлены: их нет в чистом клиенте'), d.added, 'green')}
          {list(tr('изменены'), d.changed, 'gold')}
          {list(tr('есть только в чистом клиенте'), d.removed, 'red')}
          <div className="text-xs text-ink-500">{trx('Что изменилось внутри таблиц .dat, показывает кнопка «{0}» у файла.', tr('Что изменилось'))}</div>
        </div>
      )}
    </div>
  )
}
