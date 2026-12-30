// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react'
import { ArrowLeft, Bot, Check, ChevronDown, ChevronRight, Download, Loader2, MemoryStick, SendHorizontal, Square, Trash2, Wrench } from 'lucide-react'
import { api, ApiError, type AiJob, type AiProposal, type AiStatus } from '../api'
import { Badge, Button, useToast } from '../ui'
import { LOCALE, tr } from '../i18n'
import { refOf } from '../nav/refs'
import { useTabInterval } from '../nav/nav'
import { AiSetup } from './AiSetup'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const KEY = 'l2studio.ai.chat'

interface Msg {
  role: 'user' | 'assistant'
  text: string
  job?: AiJob
}

const EXAMPLES = [
  tr('Сколько HP у Wolf и что с него падает?'),
  tr('Где лучше всего выбивать Adena?'),
  tr('Какой сейчас рейт опыта? Сделай x5'),
  tr('Сделай респаун рейд-боссов в 2 раза быстрее'),
  tr('Есть ли ошибки в логе сервера?'),
  tr('Как в студии сделать копию базы?'),
]

function load(): Msg[] {
  try {
    const m: unknown = JSON.parse(localStorage.getItem(KEY) ?? '[]')
    return Array.isArray(m) ? (m as Msg[]) : []
  } catch {
    return []
  }
}

export function AiView(props: { onOpen: (kind: 'item' | 'npc' | 'skill', id: number) => void; onUndo: (id: number) => Promise<boolean>; onChanged: () => void }) {
  const toast = useToast()
  const [st, setSt] = useState<AiStatus | null>(null)
  const [msgs, setMsgs] = useState<Msg[]>(load)
  const [job, setJob] = useState<AiJob | null>(null)
  const [text, setText] = useState('')
  const [starting, setStarting] = useState(false)
  const [setup, setSetup] = useState(false)
  const [applied, setApplied] = useState<Record<string, number[] | 'busy' | 'undone'>>({})
  const end = useRef<HTMLDivElement>(null)
  const alive = useRef(true)

  const refresh = useCallback(() => api.aiStatus().then(setSt).catch((e) => toast('err', errText(e))), [toast])
  useEffect(() => {
    alive.current = true
    void refresh()
    return () => {
      alive.current = false
    }
  }, [refresh])
  useEffect(() => {
    localStorage.setItem(KEY, JSON.stringify(msgs.slice(-40)))
  }, [msgs])
  useEffect(() => {
    end.current?.scrollIntoView({ block: 'end' })
  }, [msgs, job?.text, job?.steps.length])

  const start = async () => {
    setStarting(true)
    try {
      setSt(await api.aiStart())
    } catch (e) {
      toast('err', errText(e))
    } finally {
      setStarting(false)
    }
  }

  const send = async (question: string) => {
    const t = question.trim()
    if (!t || job) return
    const next: Msg[] = [...msgs, { role: 'user', text: t }]
    setMsgs(next)
    setText('')
    try {
      let j = await api.aiAsk(next.filter((m) => m.text).map((m) => ({ role: m.role, text: m.text })))
      setJob(j)
      while (['loading', 'thinking', 'tools', 'answering'].includes(j.state)) {
        await new Promise((r) => window.setTimeout(r, 350))
        if (!alive.current) return
        j = await api.aiJob(j.id)
        setJob(j)
      }
      setMsgs((m) => [...m, { role: 'assistant', text: j.text, job: j }])
    } catch (e) {
      toast('err', errText(e))
      setText(t)
      setMsgs((m) => (m[m.length - 1]?.role === 'user' ? m.slice(0, -1) : m))
    } finally {
      if (alive.current) {
        setJob(null)
        void refresh()
      }
    }
  }

  const apply = async (p: AiProposal) => {
    setApplied((a) => ({ ...a, [p.id]: 'busy' }))
    try {
      const r = await api.aiApply(p.id)
      setApplied((a) => ({ ...a, [p.id]: r.history }))
      toast('ok', tr('Применено: {0}', r.title))
      props.onChanged()
    } catch (e) {
      setApplied((a) => {
        const n = { ...a }
        delete n[p.id]
        return n
      })
      toast('err', errText(e))
    }
  }

  const undo = async (p: AiProposal, ids: number[]) => {
    for (const id of [...ids].reverse()) if (!(await props.onUndo(id))) return
    setApplied((a) => ({ ...a, [p.id]: 'undone' }))
  }

  // while something is missing, notice by itself when it appears
  const ready = !!st?.running && st.models.length > 0
  useTabInterval(() => {
    if (!ready || setup) void api.aiStatus().then(setSt).catch(() => {})
  }, 3000)

  if (!st)
    return (
      <div className="grid h-full place-items-center text-ink-400">
        <Loader2 className="animate-spin" />
      </div>
    )

  if (!ready || setup)
    return (
      <div className="flex h-full flex-col">
        {ready && (
          <div className="flex items-center gap-2 border-b border-ink-700 px-4 py-2">
            <Button title={tr('Вернуться к разговору')} onClick={() => setSetup(false)}>
              <ArrowLeft size={14} /> {tr('К разговору')}
            </Button>
          </div>
        )}
        <div className="min-h-0 flex-1 overflow-y-auto">
          <AiSetup st={st} starting={starting} onStart={() => void start()} />
        </div>
      </div>
    )

  const cur = st.models.find((m) => m.name === st.model)
  const change = (b: { model?: string; ctx?: number }) => api.aiSettings(b).then(setSt).catch((e) => toast('err', errText(e)))

  const card = (p: AiProposal) => {
    const a = applied[p.id]
    return (
      <div key={p.id} className="rounded-lg bg-ink-900 p-3 ring-1 ring-gold-900">
        <div className="flex items-center gap-2 text-[13px] font-medium text-gold-300">
          <Wrench size={14} /> {p.title}
        </div>
        <div className="mt-0.5 font-mono text-[11px] break-all text-ink-400">{p.target}</div>
        <div className="mt-2 space-y-1 text-xs">
          {p.changes.map((c, i) => (
            <div key={i} className="break-words whitespace-pre-wrap">
              {c.label && <span className="text-ink-300">{c.label}: </span>}
              <span className="text-red-300 line-through">{c.from}</span> <span className="text-ink-500">→</span> <span className="text-emerald-300">{c.to}</span>
            </div>
          ))}
        </div>
        <div className="mt-2 text-[11px] text-ink-400">{p.note}</div>
        <div className="mt-2 flex gap-2">
          {Array.isArray(a) ? (
            <>
              <Badge tone="green">
                <Check size={11} className="mr-1" /> {tr('Применено')}
              </Badge>
              {a.length > 0 && (
                <button title={tr('Не делать то, что предложил помощник')} className="text-xs text-ink-300 hover:text-gold-300" onClick={() => void undo(p, a)}>
                  {tr('Отменить')}
                </button>
              )}
            </>
          ) : a === 'undone' ? (
            <Badge>{tr('Отменено')}</Badge>
          ) : (
            <Button title={tr('Выполнить предложенное. Отменить можно в «Журнале»')} variant="primary" disabled={a === 'busy'} onClick={() => void apply(p)}>
              {a === 'busy' ? <Loader2 size={14} className="animate-spin" /> : <Check size={14} />} {tr('Применить')}
            </Button>
          )}
        </div>
      </div>
    )
  }

  const answer = (j: AiJob | undefined, body: string, live: boolean) => (
    <div className="max-w-3xl space-y-2">
      {j?.steps.map((s, i) => <Step key={i} title={s.title} output={s.output} />)}
      {body && <Rich text={body} />}
      {j?.error && <div className="rounded-md bg-red-500/10 px-3 py-2 text-xs text-red-300">{j.error}</div>}
      {j?.state === 'stopped' && <div className="text-xs text-ink-500">{tr('Остановлено')}</div>}
      {j && !live && j.proposals.map((p) => card(p))}
      {j && !live && j.refs.length > 0 && (
        <div className="flex flex-wrap gap-1.5">
          {j.refs.map((r) => (
            <button key={r.kind + r.id} {...refOf(r.kind, r.id)} onClick={() => props.onOpen(r.kind, r.id)} className="rounded bg-ink-800 px-2 py-0.5 text-[11px] text-ink-200 ring-1 ring-ink-600 hover:text-gold-300">
              {r.name} <span className="text-ink-500">{r.id}</span>
            </button>
          ))}
        </div>
      )}
      {j && !live && <div className="text-[11px] text-ink-500">{tr('{0} с', (j.ms / 1000).toLocaleString(LOCALE, { maximumFractionDigits: 1 }))}</div>}
    </div>
  )

  return (
    <div className="flex h-full flex-col">
      <div className="flex flex-wrap items-center gap-2 border-b border-ink-700 px-4 py-2">
        <Bot size={18} className="text-gold-400" />
        <span className="text-sm font-semibold text-ink-100">{tr('ИИ-помощник')}</span>
        <Badge tone="green">{tr('на этом ПК, без интернета')}</Badge>
        <span className="flex-1" />
        <select title={tr('Модель, которая отвечает. Большая умнее, но медленнее')} value={st.model} disabled={!!job} onChange={(e) => void change({ model: e.target.value })} className="h-7 rounded bg-ink-800 px-2 text-xs text-ink-100 ring-1 ring-ink-600">
          {st.models.map((m) => (
            <option key={m.name} value={m.name}>
              {m.name}
            </option>
          ))}
        </select>
        <select
          value={st.ctx}
          disabled={!!job}
          onChange={(e) => void change({ ctx: Number(e.target.value) })}
          title={tr('Сколько текста модель держит в голове. Больше — дольше помнит разговор, но медленнее и нужно больше памяти.')}
          className="h-7 rounded bg-ink-800 px-2 text-xs text-ink-100 ring-1 ring-ink-600"
        >
          {st.ctxOptions.map((c) => (
            <option key={c} value={c}>
              {tr('контекст {0}', c)}
            </option>
          ))}
        </select>
        <Button disabled={!!job} title={tr('Какие модели подойдут, где их скачать и как подключить')} onClick={() => setSetup(true)}>
          <Download size={14} /> {tr('Модели')}
        </Button>
        <Button
          disabled={!!job || !st.models.some((m) => m.loaded)}
          title={tr('Освобождает память и видеокарту, например перед запуском игры. Следующий ответ начнётся на несколько секунд позже.')}
          onClick={() => void api.aiUnload().then(setSt).catch((e) => toast('err', errText(e)))}
        >
          <MemoryStick size={14} /> {tr('Выгрузить из памяти')}
        </Button>
        <Button title={tr('Забыть переписку и начать сначала. Файлы не меняются')} disabled={!!job || msgs.length === 0} onClick={() => setMsgs([])}>
          <Trash2 size={14} /> {tr('Новый разговор')}
        </Button>
      </div>
      {cur && !cur.tools && <div className="bg-amber-500/10 px-4 py-1.5 text-xs text-amber-300">{tr('Эта модель не умеет пользоваться инструментами: она не видит ваш сервер и отвечает только из общих знаний.')}</div>}

      <div className="min-h-0 flex-1 space-y-5 overflow-y-auto px-5 py-4">
        {msgs.length === 0 && !job && (
          <div className="mx-auto max-w-2xl pt-8 text-center">
            <div className="text-sm text-ink-200">{tr('Спросите о своём сервере обычными словами')}</div>
            <div className="mt-1 text-xs leading-relaxed text-ink-400">
              {tr('Помощник ищет в предметах, NPC, скиллах, настройках, файлах сервера и справке студии. Сам он ничего не записывает: правки появляются карточкой с кнопкой «Применить» и попадают в журнал с отменой.')}
            </div>
            <div className="mt-5 grid gap-2 @md:grid-cols-2">
              {EXAMPLES.map((e) => (
                <button key={e} onClick={() => void send(e)} className="rounded-lg bg-ink-800 px-3 py-2 text-left text-xs text-ink-200 ring-1 ring-ink-600 hover:text-gold-300">
                  {e}
                </button>
              ))}
            </div>
          </div>
        )}
        {msgs.map((m, i) =>
          m.role === 'user' ? (
            <div key={i} className="ml-auto w-fit max-w-2xl rounded-lg bg-ink-700 px-3 py-2 text-[13px] whitespace-pre-wrap text-ink-100">
              {m.text}
            </div>
          ) : (
            <div key={i}>{answer(m.job, m.text, false)}</div>
          ),
        )}
        {job && (
          <div>
            {answer(job, job.text, true)}
            <div className="mt-2 flex items-center gap-2 text-xs text-ink-400">
              <Loader2 size={13} className="animate-spin" />
              {job.state === 'loading' ? tr('Модель загружается и читает вопрос…') : job.state === 'tools' ? tr('Смотрит данные…') : job.state === 'thinking' ? tr('Думает…') : tr('Отвечает…')}
              <span className="text-ink-500">{tr('{0} с', Math.round(job.ms / 1000))}</span>
            </div>
          </div>
        )}
        <div ref={end} />
      </div>

      <div className="border-t border-ink-700 p-3">
        <div className="flex items-end gap-2">
          <textarea
            value={text}
            onChange={(e) => setText(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
                e.preventDefault()
                void send(text)
              }
            }}
            rows={2}
            maxLength={4000}
            placeholder={tr('Вопрос… Enter — отправить, Shift+Enter — новая строка')}
            className="min-h-10 flex-1 resize-none rounded-md bg-ink-900 px-3 py-2 text-[13px] text-ink-100 ring-1 ring-ink-600 outline-none focus:ring-gold-600"
          />
          {job ? (
            <Button title={tr('Остановить ответ')} variant="danger" onClick={() => void api.aiStop().catch((e) => toast('err', errText(e)))}>
              <Square size={14} /> {tr('Стоп')}
            </Button>
          ) : (
            <Button title={tr('Отправить вопрос (Enter)')} variant="primary" disabled={!text.trim()} onClick={() => void send(text)}>
              <SendHorizontal size={14} /> {tr('Спросить')}
            </Button>
          )}
        </div>
        <div className="mt-1.5 text-[11px] text-ink-500">{tr('Маленькая модель может ошибаться. Точные данные — в строках со значком инструмента над ответом.')}</div>
      </div>
    </div>
  )
}

/** What the assistant looked at: the exact data, closed by default. */
function Step({ title, output }: { title: string; output: string | null }) {
  const [open, setOpen] = useState(false)
  return (
    <div className="text-xs">
      <button className="flex items-center gap-1.5 text-ink-400 hover:text-ink-200" onClick={() => setOpen((o) => !o)}>
        {output === null ? <Loader2 size={12} className="animate-spin" /> : open ? <ChevronDown size={12} /> : <ChevronRight size={12} />}
        <Wrench size={12} /> {title}
      </button>
      {open && output && <pre className="mt-1 max-h-72 overflow-auto rounded-md bg-ink-900 p-2 font-mono text-[11px] whitespace-pre-wrap text-ink-300">{output}</pre>}
    </div>
  )
}

/** The little markdown such models write: code blocks, bold, inline code. Everything stays plain text for React. */
function Rich({ text }: { text: string }) {
  const parts = text.split(/```[\w-]*\n?/)
  return (
    <div className="space-y-2 text-[13px] leading-relaxed text-ink-100">
      {parts.map((p, i) =>
        i % 2 ? (
          <pre key={i} className="overflow-auto rounded-md bg-ink-900 p-2 font-mono text-[12px] text-ink-200">
            {p.trimEnd()}
          </pre>
        ) : p.trim() ? (
          <div key={i} className="whitespace-pre-wrap">
            {inline(p.trim())}
          </div>
        ) : null,
      )}
    </div>
  )
}

function inline(s: string): ReactNode[] {
  return s.split(/(\*\*[^*\n]+\*\*|`[^`\n]+`)/).map((x, i) =>
    x.startsWith('**') && x.endsWith('**') && x.length > 4 ? (
      <b key={i}>{x.slice(2, -2)}</b>
    ) : x.startsWith('`') && x.endsWith('`') && x.length > 2 ? (
      <code key={i} className="rounded bg-ink-800 px-1 font-mono text-[12px] text-gold-300">
        {x.slice(1, -1)}
      </code>
    ) : (
      x
    ),
  )
}
