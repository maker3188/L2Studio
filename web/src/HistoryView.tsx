// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { History, Undo2 } from 'lucide-react'
import { api, ApiError, type HistoryEntry } from './api'
import { Badge, Button, Empty, useToast } from './ui'
import { tr } from './i18n'
import { useReload } from './nav/nav'

const MODULE_LABEL: Record<string, string> = { textures: tr('Текстуры') }

export function HistoryView({ refreshToken, onUndo }: { refreshToken: number; onUndo: (id: number) => Promise<unknown> }) {
  const toast = useToast()
  const [items, setItems] = useState<HistoryEntry[] | null>(null)

  const load = () =>
    api
      .history()
      .then(setItems)
      .catch((e: unknown) => toast('err', e instanceof ApiError ? e.message : String(e)))

  useEffect(() => {
    void load()
  }, [refreshToken])
  useReload(() => void load())

  if (items === null) return null
  if (!items.length)
    return (
      <Empty icon={<History size={36} />} title={tr('Изменений пока нет')}>
        {tr('Любая правка файлов клиента или сервера из L2 Studio попадёт сюда. Перед каждой правкой делается бэкап, отменить можно любую строку.')}
      </Empty>
    )

  return (
    <div className="h-full overflow-y-auto p-6">
      <div className="mx-auto max-w-5xl">
        <h1 className="mb-1 text-lg font-semibold text-ink-100">{tr('Журнал изменений')}</h1>
        <p className="mb-4 text-xs text-ink-400">
          {tr('Отмена возвращает файл к состоянию до правки. Более поздние правки того же файла тоже откатятся — они помечаются «отменено». Текущая версия перед отменой сохраняется в бэкап.')}
        </p>
        <div className="overflow-hidden rounded-lg ring-1 ring-ink-700">
          <table className="w-full text-left text-[13px]">
            <thead className="bg-ink-850 text-xs text-ink-400">
              <tr>
                <th className="px-3 py-2 font-medium">#</th>
                <th className="px-3 py-2 font-medium">{tr('Время')}</th>
                <th className="px-3 py-2 font-medium">{tr('Модуль')}</th>
                <th className="px-3 py-2 font-medium">{tr('Что')}</th>
                <th className="px-3 py-2 font-medium">{tr('Статус')}</th>
                <th className="px-3 py-2" />
              </tr>
            </thead>
            <tbody>
              {items.map((e) => (
                <tr key={e.id} className="border-t border-ink-700 hover:bg-ink-850">
                  <td className="px-3 py-2 text-ink-400 tabular-nums">{e.id}</td>
                  <td className="px-3 py-2 whitespace-nowrap text-ink-300 tabular-nums">{e.time.replace('T', ' ')}</td>
                  <td className="px-3 py-2 text-ink-300">{MODULE_LABEL[e.module] ?? e.module}</td>
                  <td className="px-3 py-2 text-ink-100" title={tr('{0}\nбэкап: {1}', e.file, e.backup)}>
                    {e.action === 'undo' ? <span className="text-ink-300">{e.target}</span> : e.target}
                  </td>
                  <td className="px-3 py-2">
                    {e.action === 'undo' ? <Badge tone="blue">{tr('отмена')}</Badge> : e.undone ? <Badge>{tr('отменено')}</Badge> : <Badge tone="green">{tr('активно')}</Badge>}
                  </td>
                  <td className="px-3 py-2 text-right">
                    {e.action !== 'undo' && !e.undone && (
                      <Button title={tr('Вернуть файл к состоянию до этого изменения')}
                        variant="ghost"
                        onClick={async () => {
                          await onUndo(e.id)
                          void load()
                        }}
                      >
                        <Undo2 size={14} />{' '}{tr('Отменить')}
                      </Button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  )
}
