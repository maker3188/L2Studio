// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { FileCode2, ListChecks, Loader2, Save, Search, Skull, Undo2 } from 'lucide-react'
import { api, ApiError, type HtmlCheckSummary, type HtmlFile, type HtmlIssue, type HtmlLink } from '../api'
import { Badge, Button, Empty, Seg, useToast } from '../ui'
import { VList } from '../VList'
import { sevDot, sevTone } from '../items/ItemsView'
import { toPreview } from './l2html'
import { ApplyLive } from '../server/ApplyLive'
import { LOCALE, tr, trx } from '../i18n'
import { useDirty, useTab, useTabPlace, useReload, useSaveKey } from '../nav/nav'
import type { Place } from '../nav/model'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))
const LINE_H = 18

type Width = '270' | '760' | '420'

export function HtmlView(props: { jump: Place & { token: number }; onOpenNpc: (id: number) => void }) {
  const toast = useToast()
  const [qText, setQText] = useState('')
  const [q, setQ] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [sel, setSel] = useState<{ id?: number; path?: string; line?: number; token: number } | null>(props.jump.path ? { path: props.jump.path, line: props.jump.line, token: props.jump.token } : null)
  const [file, setFile] = useState<HtmlFile | null>(null)
  const [text, setText] = useState('')
  const [loadErr, setLoadErr] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)
  const [report, setReport] = useState(false)
  const [width, setWidth] = useState<Width>('270')
  const [lint, setLint] = useState<{ issues: HtmlIssue[]; links: HtmlLink[]; length: number } | null>(null)
  const area = useRef<HTMLTextAreaElement>(null)
  const frame = useRef<HTMLIFrameElement>(null)

  useEffect(() => {
    const h = window.setTimeout(() => setQ(qText.trim()), 250)
    return () => window.clearTimeout(h)
  }, [qText])

  const dirty = file !== null && text !== file.text

  useDirty(dirty)
  const tab = useTab()
  const { leave } = tab
  const open = useCallback(
    (target: { path: string; line?: number }) =>
      leave({ mod: 'html', ...target }, () => {
        setReport(false)
        setSel({ ...target, token: Date.now() })
      }),
    [leave],
  )
  useTabPlace(file && !loadErr ? { mod: 'html', path: file.path } : null, file ? file.path.slice(file.path.lastIndexOf('/') + 1) : null)
  useReload(() => file && setSel({ path: file.path, token: Date.now() }))

  const first = useRef(true)
  useEffect(() => {
    if (first.current) {
      first.current = false
      return
    }
    setReport(false)
    setSel(props.jump.path ? { path: props.jump.path, line: props.jump.line, token: Date.now() } : null)
  }, [props.jump])

  // load
  useEffect(() => {
    if (!sel) return
    let alive = true
    setLoadErr(null)
    api
      .htmlFile({ id: sel.path ? undefined : sel.id, path: sel.path })
      .then((f) => {
        if (!alive) return
        setFile(f)
        setText(f.text)
        setLint({ issues: f.issues, links: f.links, length: f.length })
        if (sel.line) window.setTimeout(() => goto(sel.line ?? 1), 60)
      })
      .catch((e: unknown) => alive && (setLoadErr(errText(e)), setFile(null)))
    return () => {
      alive = false
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [sel?.token])

  // live lint
  const lintSeq = useRef(0)
  useEffect(() => {
    if (!file) return
    if (text === file.text) {
      setLint({ issues: file.issues, links: file.links, length: file.length })
      return
    }
    const seq = ++lintSeq.current
    const h = window.setTimeout(() => {
      api
        .htmlLint(file.path, text)
        .then((r) => seq === lintSeq.current && setLint({ issues: r.issues, links: r.links, length: r.length }))
        .catch(() => {})
    }, 450)
    return () => window.clearTimeout(h)
  }, [text, file])

  // preview (debounced)
  const [previewSrc, setPreviewSrc] = useState('')
  useEffect(() => {
    const h = window.setTimeout(() => setPreviewSrc(text), 200)
    return () => window.clearTimeout(h)
  }, [text])
  const pane = useRef<HTMLDivElement>(null)
  const [paneW, setPaneW] = useState(500)
  useEffect(() => {
    const el = pane.current
    if (!el) return
    const ro = new ResizeObserver(() => el.clientWidth > 0 && setPaneW(el.clientWidth)) // 0 = the tab is hidden
    ro.observe(el)
    setPaneW(el.clientWidth)
    return () => ro.disconnect()
  }, [file])
  const zoom = Math.max(0.3, Math.min(1, (paneW - 40) / (Number(width) + 16)))
  const srcdoc = useMemo(() => toPreview(previewSrc, { width: Number(width), zoom }), [previewSrc, width, zoom])

  const goto = (line: number) => {
    const el = area.current
    if (!el) return
    const lines = el.value.split('\n')
    let pos = 0
    for (let i = 0; i < Math.min(line - 1, lines.length); i++) pos += (lines[i]?.length ?? 0) + 1
    el.focus()
    el.setSelectionRange(pos, pos + (lines[line - 1]?.length ?? 0))
    el.scrollTop = Math.max(0, (line - 4) * LINE_H)
  }

  // click in the preview -> follow the link
  const linksRef = useRef<HtmlLink[]>([])
  linksRef.current = lint?.links ?? []
  useEffect(() => {
    const onMsg = (e: MessageEvent) => {
      if (e.source !== frame.current?.contentWindow) return // the preview of another tab
      const d = e.data as { l2bypass?: string; i?: number } | null
      if (!d || typeof d.l2bypass !== 'string') return
      const l = linksRef.current[d.i ?? -1]
      if (l?.path) open({ path: l.path })
      else if (l && l.ok === false) toast('err', tr('Эта кнопка ведёт в никуда: {0}', l.target))
      else toast('info', tr('Кнопка: {0} — серверная команда, в студии не открывается', l ? l.target : d.l2bypass))
    }
    window.addEventListener('message', onMsg)
    return () => window.removeEventListener('message', onMsg)
  }, [open, toast])

  const save = async () => {
    if (!file || !dirty || saving) return
    setSaving(true)
    try {
      const r = await api.htmlSave(file.path, text, file.hash)
      const f = await api.htmlFile({ path: file.path })
      setFile(f)
      setText(f.text)
      setLint({ issues: f.issues, links: f.links, length: f.length })
      toast('ok', [tr('Сохранён {0}', file.path), ...r.next].join(' · '), {
        label: tr('Отменить'),
        run: () =>
          api
            .undo(r.history.id)
            .then(() => {
              toast('info', tr('Отменено, файл восстановлен из резервной копии'))
              setSel({ path: file.path, token: Date.now() })
            })
            .catch((e: unknown) => toast('err', errText(e))),
      })
    } catch (e) {
      toast('err', errText(e))
    } finally {
      setSaving(false)
    }
  }

  useSaveKey(() => void save())

  const fetchList = useCallback((offset: number, limit: number) => api.htmlFiles({ q, offset, limit }), [q])
  const len = lint?.length ?? text.length
  const tooLong = len > 17200
  const worst = lint?.issues.some((i) => i.sev === 'error') ? 'error' : lint?.issues.some((i) => i.sev === 'warn') ? 'warn' : null

  return (
    <div className="flex h-full min-h-0">
      <aside className="side-list flex w-[300px] shrink-0 flex-col border-r border-ink-700 bg-ink-900/60">
        <div className="space-y-2 border-b border-ink-700 p-2">
          <div className="relative">
            <Search size={14} className="pointer-events-none absolute top-2 left-2.5 text-ink-400" />
            <input
              value={qText}
              onChange={(e) => setQText(e.target.value)}
              placeholder={tr('путь или имя файла…')}
              className="h-8 w-full rounded-md bg-ink-800 pr-2 pl-8 text-[13px] ring-1 ring-ink-600 outline-none placeholder:text-ink-500 focus:ring-gold-600"
            />
          </div>
          <Button title={tr('Найти битые ссылки, картинки и ошибки во всех HTML сервера')} variant={report ? 'primary' : 'subtle'} onClick={() => setReport((r) => !r)} className="w-full justify-center">
            <ListChecks size={14} />{' '}{tr('Проверить все файлы')}
          </Button>
        </div>
        {error ? (
          <div className="m-2 rounded-md bg-red-500/10 p-2 text-xs text-red-300">{error}</div>
        ) : (
          <VList<{ id: number; path: string }>
            query={q}
            fetch={fetchList}
            sel={file && !report ? file.id : null}
            onSel={(_, it) => open({ path: it.path })}
            link={(it) => refOf('html', it.path)}
            onError={setError}
            loading={tr('Читаю список html…')}
            unit={tr('файлов')}
            render={(it) => {
              const slash = it.path.lastIndexOf('/')
              return (
                <>
                  <FileCode2 size={15} className="shrink-0 text-ink-400" />
                  <div className="min-w-0 flex-1">
                    <div className="truncate text-[12.5px] text-ink-100">{it.path.slice(slash + 1)}</div>
                    <div className="truncate font-mono text-[10.5px] text-ink-500">{slash >= 0 ? it.path.slice(0, slash) : '/'}</div>
                  </div>
                </>
              )
            }}
          />
        )}
      </aside>

      <section className="flex min-w-0 flex-1 flex-col">
        {report ? (
          <Report onOpen={(path, line) => open({ path, line })} />
        ) : !sel ? (
          <Empty icon={<FileCode2 size={40} />} title={tr('HTML сервера: правка + превью как в игре')}>
            {tr('Выберите файл слева. Справа от текста — превью на настоящих текстурах клиента (кнопки, рамки, значки), под текстом — проверка: лишние теги, ссылки на несуществующие файлы, мультиселлы и магазины, текстуры, которых нет в клиенте, лимит 17 200 символов. Клик по ссылке в превью открывает файл, на который она ведёт.')}
          </Empty>
        ) : loadErr ? (
          <Empty icon={<FileCode2 size={36} className="text-red-400" />} title={tr('Файл не открыт')}>
            {loadErr}
          </Empty>
        ) : !file ? (
          <Empty icon={<Loader2 size={28} className="animate-spin" />} title={tr('Загрузка…')} />
        ) : (
          <>
            <div className="flex flex-wrap items-center gap-2 border-b border-ink-700 px-4 py-2">
              <div className="min-w-0 flex-1 basis-full @3xl:basis-0">
                <div className="truncate font-mono text-[12.5px] text-ink-100">{file.path}</div>
                <div className="flex items-center gap-2 text-[11px] text-ink-400">
                  <span className={tooLong ? 'font-semibold text-red-300' : ''}>{trx('{0} / 17 200 симв.', len.toLocaleString(LOCALE))}</span>
                  <span>{file.crlf ? 'CRLF' : 'LF'}</span>
                  {dirty && <Badge tone="gold">{tr('не сохранено')}</Badge>}
                  {worst && <Badge tone={sevTone[worst]}>{trx('{0} замечаний', lint?.issues.length)}</Badge>}
                </div>
              </div>
              {file.npcId !== null && (
                <Button link={refOf('npc', file.npcId)} onClick={() => props.onOpenNpc(file.npcId ?? 0)} title={tr('Страница этого NPC (по номеру в имени файла)')}>
                  <Skull size={13} /> NPC {file.npcId}
                </Button>
              )}
              <Seg<Width>
                value={width}
                onChange={setWidth}
                options={[
                  { value: '270', label: tr('диалог 270'), title: tr('Ширина окна диалога NPC — примерная') },
                  { value: '420', label: '420' },
                  { value: '760', label: tr('доска 760'), title: tr('Ширина Community Board') },
                ]}
              />
              <Button onClick={() => setText(file.text)} disabled={!dirty || saving} title={tr('Вернуть текст как в файле')}>
                <Undo2 size={13} />{' '}{tr('Сбросить')}
              </Button>
              <ApplyLive kind="html" arg={file.path} label={tr('Применить в игре')} title={tr('Перезагрузить этот файл в запущенном гейме (как //reload html). Сначала сохраните.')} />
              <Button variant="primary" onClick={save} disabled={!dirty || saving} title={tr('Записать в файл (Ctrl+S). Отменить можно в «Журнале»')}>
                {saving ? <Loader2 size={13} className="animate-spin" /> : <Save size={13} />}{' '}{tr('Сохранить')}
              </Button>
            </div>

            <div className="flex min-h-0 flex-1">
              <div className="flex min-w-0 flex-1 flex-col border-r border-ink-700">
                <textarea title={tr('Текст страницы. Справа видно, как она выглядит в игре. Ctrl+S — сохранить')}
                  ref={area}
                  value={text}
                  onChange={(e) => setText(e.target.value)}
                  spellCheck={false}
                  wrap="off"
                  className="min-h-0 flex-1 resize-none bg-ink-950 p-3 font-mono text-[12.5px] text-ink-100 outline-none"
                  style={{ lineHeight: `${LINE_H}px`, tabSize: 4 }}
                />
                <Problems lint={lint} onGoto={goto} onOpen={(p) => open({ path: p })} texturesChecked={file.texturesChecked} />
              </div>
              <div ref={pane} className="w-[46%] min-w-[320px] overflow-auto bg-ink-900/40 p-3">
                <div className="mb-1.5 text-[11px] text-ink-500">
                  {trx('Превью: текстуры настоящие, цвета окна и шрифты приблизительные{0}', zoom < 1 ? tr(' · масштаб {0}%', Math.round(zoom * 100)) : '')}
                </div>
                <iframe key={srcdoc} ref={frame} title={tr('Предпросмотр')} sandbox="allow-scripts" srcDoc={srcdoc} className="h-[calc(100%-22px)] w-full rounded border border-ink-700 bg-ink-950" />
              </div>
            </div>
          </>
        )}
      </section>
    </div>
  )
}

function Problems(props: {
  lint: { issues: HtmlIssue[]; links: HtmlLink[] } | null
  texturesChecked: boolean
  onGoto: (line: number) => void
  onOpen: (path: string) => void
}) {
  const [tab, setTab] = useState<'issues' | 'links'>('issues')
  const issues = props.lint?.issues ?? []
  const links = props.lint?.links ?? []
  return (
    <div className="flex h-[200px] shrink-0 flex-col border-t border-ink-700 bg-ink-900/60">
      <div className="flex items-center gap-3 border-b border-ink-800 px-3 py-1.5">
        <Seg<'issues' | 'links'>
          value={tab}
          onChange={setTab}
          options={[
            { value: 'issues', label: tr('Замечания {0}', issues.length) },
            { value: 'links', label: tr('Ссылки {0}', links.length) },
          ]}
        />
        {!props.texturesChecked && <span className="text-[11px] text-amber-300">{tr('текстуры не проверены: идёт индексация')}</span>}
      </div>
      <div className="min-h-0 flex-1 overflow-y-auto">
        {tab === 'issues' ? (
          issues.length === 0 ? (
            <div className="p-3 text-xs text-emerald-300">{tr('Замечаний нет.')}</div>
          ) : (
            issues.map((i, k) => (
              <button key={k} onClick={() => props.onGoto(i.line)} title={i.hint} className="flex w-full items-start gap-2 border-b border-ink-800 px-3 py-1 text-left text-[12px] hover:bg-ink-800">
                <span className={`mt-1.5 size-2 shrink-0 rounded-full ${sevDot[i.sev]}`} />
                <span className="w-10 shrink-0 font-mono text-ink-400">{i.line}</span>
                <span className="shrink-0 text-ink-100">{i.title}</span>
                <span className="min-w-0 truncate text-ink-400">{i.text}</span>
              </button>
            ))
          )
        ) : links.length === 0 ? (
          <div className="p-3 text-xs text-ink-400">{tr('В файле нет bypass-ссылок.')}</div>
        ) : (
          links.map((l, k) => (
            <button
              key={k}
              onClick={() => (l.path ? props.onOpen(l.path) : props.onGoto(l.line))}
              className="flex w-full items-center gap-2 border-b border-ink-800 px-3 py-1 text-left text-[12px] hover:bg-ink-800"
            >
              <span className={`size-2 shrink-0 rounded-full ${l.ok === null ? 'bg-ink-500' : l.ok ? 'bg-emerald-400' : 'bg-red-400'}`} />
              <span className="w-10 shrink-0 font-mono text-ink-400">{l.line}</span>
              <span className="w-24 shrink-0 text-ink-300">{KIND[l.kind]}</span>
              <span className="min-w-0 truncate font-mono text-ink-100">{l.target}</span>
              {l.path && <span className="ml-auto shrink-0 text-[11px] text-gold-300">{tr('открыть')}</span>}
            </button>
          ))
        )}
      </div>
    </div>
  )
}

const KIND: Record<string, string> = { html: tr('файл html'), chat: tr('диалог NPC'), multisell: tr('мультиселл'), buylist: tr('магазин'), other: tr('команда') }

function Report({ onOpen }: { onOpen: (path: string, line: number) => void }) {
  const [sum, setSum] = useState<HtmlCheckSummary | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [code, setCode] = useState<string | null>(null)
  const [rows, setRows] = useState<{ total: number; hint: string; rows: { path: string; line: number; text: string }[] } | null>(null)

  useEffect(() => {
    api
      .htmlCheck()
      .then((s) => {
        setSum(s)
        setCode(s.summary.find((x) => x.count > 0 && x.sev !== 'info')?.code ?? null)
      })
      .catch((e: unknown) => setErr(errText(e)))
  }, [])
  useEffect(() => {
    if (!code) return
    setRows(null)
    api
      .htmlCheckList(code)
      .then(setRows)
      .catch((e: unknown) => setErr(errText(e)))
  }, [code])

  if (err) return <Empty icon={<FileCode2 size={36} className="text-red-400" />} title={tr('Проверка не выполнена')}>{err}</Empty>
  if (!sum) return <Empty icon={<Loader2 size={28} className="animate-spin" />} title={tr('Проверяю все файлы html…')} />
  const cur = sum.summary.find((s) => s.code === code)
  return (
    <div className="flex h-full min-h-0">
      <div className="w-[340px] shrink-0 space-y-1 overflow-y-auto border-r border-ink-700 p-2">
        <div className="px-2 pb-2 text-[12px] text-ink-300">{trx('Файлов: {0}{1}', sum.files.toLocaleString(LOCALE), sum.notUtf8 > 0 && tr(' · не в UTF-8: {0}', sum.notUtf8))}</div>
        {sum.summary.map((s) => (
          <button
            key={s.code}
            onClick={() => setCode(s.code)}
            disabled={s.count === 0}
            className={`flex w-full items-start gap-2.5 rounded-md px-3 py-2 text-left ${code === s.code ? 'bg-gold-900/60' : s.count === 0 ? 'opacity-45' : 'hover:bg-ink-800'}`}
          >
            <span className={`mt-1.5 size-2 shrink-0 rounded-full ${s.count ? sevDot[s.sev] : 'bg-emerald-500'}`} />
            <span className="flex-1 text-[13px] text-ink-100">{s.title}</span>
            <span className="font-mono text-[12px] text-ink-300" title={tr('в {0} файлах', s.files)}>{s.count}</span>
          </button>
        ))}
      </div>
      <div className="min-w-0 flex-1 overflow-y-auto">
        {!cur ? (
          <Empty icon={<ListChecks size={40} className="text-emerald-400" />} title={tr('Ошибок и предупреждений нет')} />
        ) : (
          <>
            <div className="border-b border-ink-700 px-5 py-3">
              <div className="flex items-center gap-2 text-[14px] font-semibold text-ink-100">
                {cur.title} <Badge tone={sevTone[cur.sev]}>{cur.count}</Badge>
              </div>
              <p className="mt-1 max-w-3xl text-[12.5px] leading-relaxed text-ink-300">{cur.hint}</p>
            </div>
            {!rows ? (
              <div className="flex items-center gap-2 p-5 text-xs text-ink-400">
                <Loader2 size={13} className="animate-spin" />{' '}{tr('Загрузка…')}
              </div>
            ) : (
              <table className="w-full text-[12.5px]">
                <tbody>
                  {rows.rows.map((r, k) => (
                    <tr key={k} onClick={() => onOpen(r.path, r.line)} className="cursor-pointer border-b border-ink-800 hover:bg-ink-800" title={tr('Открыть файл на этой строке')}>
                      <td className="py-1.5 pl-5 font-mono text-ink-100">{r.path}</td>
                      <td className="w-14 py-1.5 font-mono text-ink-400">{r.line}</td>
                      <td className="py-1.5 pr-5 text-ink-300">{r.text}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
            {rows && rows.total > rows.rows.length && <div className="p-3 text-center text-[11px] text-ink-500">{trx('Показаны первые {0} из {1}', rows.rows.length, rows.total)}</div>}
          </>
        )}
      </div>
    </div>
  )
}
