// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { Loader2, RefreshCw, ShieldCheck, TriangleAlert } from 'lucide-react'
import { api, ApiError, type CheckKind, type CheckSummary, type ItemProblem } from '../api'
import { Badge, Button, Empty, Seg } from '../ui'
import { TexIcon } from '../TexIcon'
import { sevDot, sevTone } from './ItemsView'
import { LOCALE, tr, trx } from '../i18n'
import type { Place } from '../nav/model'
import { refOf } from '../nav/refs'

const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e))

export function CheckView({ jump, onOpenItem, onOpenNpc, onOpenSkill }: { jump: Place & { token: number }; onOpenItem: (id: number) => void; onOpenNpc: (id: number) => void; onOpenSkill: (id: number) => void }) {
  const [kind, setKind] = useState<CheckKind>((jump.kind as CheckKind | undefined) ?? 'items')
  const [sum, setSum] = useState<CheckSummary | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)
  const [code, setCode] = useState<string | null>(null)
  const [list, setList] = useState<{ total: number; rows: ItemProblem[]; hint: string } | null>(null)

  const run = () => {
    setLoading(true)
    setErr(null)
    setSum(null)
    setCode(null)
    setList(null)
    api
      .checkSummary(kind)
      .then((s) => {
        setSum(s)
        const first = s.summary.find((x) => x.count > 0 && x.sev !== 'info')
        setCode((c) => c ?? first?.code ?? null)
      })
      .catch((e: unknown) => setErr(errText(e)))
      .finally(() => setLoading(false))
  }
  // eslint-disable-next-line react-hooks/exhaustive-deps
  useEffect(run, [kind])
  useEffect(() => {
    if (jump.kind) setKind(jump.kind as CheckKind)
  }, [jump])

  useEffect(() => {
    if (!code) return
    setList(null)
    api
      .checkList(code, 0, 1000, kind)
      .then(setList)
      .catch((e: unknown) => setErr(errText(e)))
  }, [code, sum, kind])
  const open = kind === 'items' ? onOpenItem : kind === 'npcs' ? onOpenNpc : onOpenSkill
  const what = kind === 'items' ? tr('Предметы') : kind === 'npcs' ? 'NPC' : tr('Скиллы')

  if (err) return <Empty icon={<TriangleAlert size={36} className="text-red-400" />} title={tr('Проверка не выполнена')}>{err}</Empty>
  if (!sum) return <Empty icon={<Loader2 size={28} className="animate-spin" />} title={tr('Сводим сервер и клиент…')}>{tr('Первый раз до ~20 секунд: читаются XML сервера и dat клиента.')}</Empty>

  const errors = sum.summary.filter((s) => s.sev === 'error').reduce((a, s) => a + s.count, 0)
  const warns = sum.summary.filter((s) => s.sev === 'warn').reduce((a, s) => a + s.count, 0)

  return (
    <div className="flex h-full min-h-0">
      <aside className="side-list flex w-[360px] shrink-0 flex-col border-r border-ink-700 bg-ink-900/60">
        <div className="border-b border-ink-700 p-4">
          <div className="flex items-center gap-2">
            <ShieldCheck size={18} className={errors ? 'text-red-400' : 'text-emerald-400'} />
            <div className="flex-1 text-[14px] font-semibold text-ink-100">{trx('{0}: сервер ↔ клиент', what)}</div>
            <Button variant="ghost" onClick={run} disabled={loading} title={tr('Перечитать сервер и клиент')}>
              {loading ? <Loader2 size={13} className="animate-spin" /> : <RefreshCw size={13} />}
            </Button>
          </div>
          <div className="mt-2">
            <Seg<CheckKind>
              value={kind}
              onChange={setKind}
              options={[
                { value: 'items', label: tr('Предметы') },
                { value: 'npcs', label: 'NPC' },
                { value: 'skills', label: tr('Скиллы') },
              ]}
            />
          </div>
          <div className="mt-2 text-[12px] leading-relaxed text-ink-300">
            {trx('Сервер {0} · клиент {1} · общих {2}{3}{4} ·', sum.serverItems.toLocaleString(LOCALE), sum.clientItems.toLocaleString(LOCALE), sum.both.toLocaleString(LOCALE), <br />, <span className={errors ? 'text-red-300' : 'text-emerald-300'}>{trx('ошибок {0}', errors)}</span>)}{' '}<span className={warns ? 'text-amber-300' : ''}>{trx('предупреждений {0}', warns)}</span>
            {!sum.iconsChecked && <span className="text-amber-300">{' '}{tr('· иконки не проверены: идёт индексация текстур')}</span>}
          </div>
          {sum.serverErrors.length > 0 && (
            <div className="mt-2 rounded bg-red-500/10 p-2 text-[11px] text-red-300">
              {trx('Не прочитаны XML сервера: {0}', sum.serverErrors.slice(0, 3).join('; '))}
            </div>
          )}
        </div>
        <div className="flex-1 space-y-1 overflow-y-auto p-2">
          {sum.summary.map((s) => (
            <button
              key={s.code}
              onClick={() => setCode(s.code)}
              disabled={s.count === 0}
              className={`flex w-full items-start gap-2.5 rounded-md px-3 py-2 text-left transition-colors ${
                code === s.code ? 'bg-gold-900/60' : s.count === 0 ? 'opacity-45' : 'hover:bg-ink-800'
              }`}
            >
              <span className={`mt-1.5 size-2 shrink-0 rounded-full ${s.count ? sevDot[s.sev] : 'bg-emerald-500'}`} />
              <div className="min-w-0 flex-1">
                <div className="flex items-center gap-2 text-[13px] text-ink-100">
                  <span className="flex-1">{s.title}</span>
                  <span className="font-mono text-[12px] text-ink-300">{s.count}</span>
                </div>
              </div>
            </button>
          ))}
        </div>
      </aside>
      <section className="flex min-w-0 flex-1 flex-col">
        {!code ? (
          <Empty icon={<ShieldCheck size={40} className="text-emerald-400" />} title={tr('Ошибок и предупреждений нет')} />
        ) : (
          <>
            <div className="border-b border-ink-700 px-5 py-3">
              <div className="flex items-center gap-2 text-[14px] font-semibold text-ink-100">
                {sum.summary.find((s) => s.code === code)?.title}
                {list && <Badge tone={sevTone[sum.summary.find((s) => s.code === code)?.sev ?? 'info']}>{list.total}</Badge>}
              </div>
              <p className="mt-1 max-w-3xl text-[12.5px] leading-relaxed text-ink-300">{sum.summary.find((s) => s.code === code)?.hint}</p>
            </div>
            <div className="flex-1 overflow-y-auto">
              {!list ? (
                <div className="flex items-center gap-2 p-5 text-xs text-ink-400">
                  <Loader2 size={13} className="animate-spin" />{' '}{tr('Загрузка…')}
                </div>
              ) : (
                <table className="w-full text-[12.5px]">
                  <tbody>
                    {list.rows.map((r, k) => (
                      <tr key={k} {...refOf(kind === 'items' ? 'item' : kind === 'npcs' ? 'npc' : 'skill', r.id)} onClick={() => open(r.id)} className="cursor-pointer border-b border-ink-800 hover:bg-ink-800" title={tr('Открыть карточку')}>
                        <td className="w-12 py-1.5 pl-5">
                          <TexIcon refName={r.icon} size={24} />
                        </td>
                        <td className="w-20 py-1.5 font-mono text-ink-400">{r.id}</td>
                        <td className="py-1.5 pr-3 text-ink-100">{r.name}</td>
                        <td className="py-1.5 pr-5 text-ink-300">{r.text}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
              {list && list.total > list.rows.length && <div className="p-3 text-center text-[11px] text-ink-500">{trx('Показаны первые {0} из {1}', list.rows.length, list.total)}</div>}
            </div>
          </>
        )}
      </section>
    </div>
  )
}
