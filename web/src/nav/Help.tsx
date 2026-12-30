// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { ArrowRight, X } from 'lucide-react'
import { Kbd } from '../ui'
import { tr } from '../i18n'
import { GROUPS, GUIDE, KEYS } from './guide'
import { ModuleIcon, moduleLabel } from './modules'
import { useNav, useStored } from './nav'
import { PEEK_KEY, TIPS_KEY } from './Overlays'
import type { ModuleId } from './model'

export function HelpPanel({ mod, onClose }: { mod: ModuleId | null; onClose: () => void }) {
  const [tips, setTips] = useStored(TIPS_KEY, true)
  const [peek, setPeek] = useStored(PEEK_KEY, true)
  const g = mod ? GUIDE[mod] : null
  return (
    <aside className="flex w-[300px] shrink-0 flex-col border-l border-ink-700 bg-ink-900" aria-label={tr('Справка')}>
      <div className="flex items-center gap-2 border-b border-ink-700 px-4 py-2.5">
        {mod && (
          <span className="text-gold-300">
            <ModuleIcon id={mod} size={16} />
          </span>
        )}
        <span className="flex-1 truncate text-[13px] font-semibold text-ink-100">{mod ? moduleLabel(mod) : tr('Как устроена студия')}</span>
        <button onClick={onClose} className="grid size-6 place-items-center rounded text-ink-300 hover:bg-ink-700 hover:text-ink-100" title={tr('Закрыть справку (F1)')}>
          <X size={14} />
        </button>
      </div>
      <div className="flex-1 space-y-4 overflow-y-auto px-4 py-3 text-[12.5px] leading-relaxed">
        {g ? (
          <>
            <p className="text-ink-100">{g.what}</p>
            <ol className="space-y-2">
              {g.steps.map((s, i) => (
                <li key={i} className="flex gap-2.5">
                  <span className="mt-0.5 grid size-5 shrink-0 place-items-center rounded-full bg-ink-700 text-[11px] text-gold-300">{i + 1}</span>
                  <span className="text-ink-200">{s}</span>
                </li>
              ))}
            </ol>
            {g.note && <p className="rounded-md bg-ink-800 px-3 py-2 text-ink-200">{g.note}</p>}
          </>
        ) : (
          <div className="space-y-2 text-ink-200">
            <p>{tr('Каждый раздел и каждая карточка открываются своей вкладкой сверху. Ссылка из карточки не закрывает то, где вы были.')}</p>
            <p>{tr('Стрелка «Назад» возвращает туда, откуда вы пришли. Её правая кнопка показывает весь путь.')}</p>
            <p>{tr('Перед каждой записью студия делает резервную копию. Отменить правку можно в «Журнале».')}</p>
          </div>
        )}
        <div>
          <div className="mb-1.5 text-[12px] font-semibold text-ink-100">{tr('Ссылки')}</div>
          <p className="text-ink-200">{tr('Наведите на NPC, предмет, скилл или квест — появится краткая карточка. Щелчок открывает вкладку, с Ctrl — в фоне, с Alt — рядом.')}</p>
        </div>
        <div>
          <div className="mb-1.5 text-[12px] font-semibold text-ink-100">{tr('Клавиши')}</div>
          <div className="space-y-1">
            {KEYS.map(([k, t]) => (
              <div key={k} className="flex items-center gap-2">
                <span className="w-[108px] shrink-0">
                  <Kbd>{k}</Kbd>
                </span>
                <span className="text-ink-200">{t}</span>
              </div>
            ))}
          </div>
        </div>
        <div className="space-y-1.5 border-t border-ink-700 pt-3">
          <label className="flex items-center gap-2 text-ink-200">
            <input type="checkbox" checked={tips} onChange={(e) => setTips(e.target.checked)} /> {tr('Подсказки у кнопок')}
          </label>
          <label className="flex items-center gap-2 text-ink-200">
            <input type="checkbox" checked={peek} onChange={(e) => setPeek(e.target.checked)} /> {tr('Карточка при наведении на ссылку')}
          </label>
        </div>
      </div>
    </aside>
  )
}

/** The page behind the tabs: every section with one line about it, and the way back to what was open. */
export function StartPage() {
  const { state, dispatch } = useNav()
  const recent = [...state.tabs].sort((a, b) => b.used - a.used).slice(0, 8)
  return (
    <div className="h-full overflow-y-auto">
      <div className="mx-auto max-w-6xl space-y-6 p-6">
        <div>
          <h1 className="text-lg font-semibold text-ink-100">{tr('С чего начать')}</h1>
          <p className="mt-1 text-[13px] text-ink-300">{tr('Выберите раздел или нажмите Ctrl+K и напишите, что ищете: имя NPC, предмет, квест, настройку.')}</p>
        </div>
        {recent.length > 0 && (
          <section>
            <h2 className="mb-2 text-[13px] font-semibold text-ink-200">{tr('Открытые вкладки')}</h2>
            <div className="flex flex-wrap gap-2">
              {recent.map((t) => (
                <button key={t.id} onClick={() => dispatch({ type: 'focus', id: t.id })} className="flex max-w-[260px] items-center gap-2 rounded-md bg-ink-800 px-3 py-1.5 text-[12.5px] text-ink-100 ring-1 ring-ink-600 hover:ring-gold-600">
                  <span className="text-gold-300">
                    <ModuleIcon id={t.place.mod} />
                  </span>
                  <span className="truncate">{t.title}</span>
                </button>
              ))}
            </div>
          </section>
        )}
        {GROUPS.map((g) => (
          <section key={g.title}>
            <h2 className="mb-2 text-[13px] font-semibold text-ink-200">{g.title}</h2>
            <div className="grid grid-cols-[repeat(auto-fill,minmax(260px,1fr))] gap-2">
              {g.mods.map((m) => (
                <button key={m} onClick={() => dispatch({ type: 'section', mod: m, title: moduleLabel(m) })} className="group flex items-start gap-3 rounded-lg bg-ink-850 px-3 py-2.5 text-left ring-1 ring-ink-700 hover:bg-ink-800 hover:ring-ink-500">
                  <span className="mt-0.5 text-gold-300">
                    <ModuleIcon id={m} size={18} />
                  </span>
                  <span className="min-w-0 flex-1">
                    <span className="flex items-center gap-1 text-[13px] font-medium text-ink-100">
                      {moduleLabel(m)} <ArrowRight size={12} className="opacity-0 group-hover:opacity-100" />
                    </span>
                    <span className="mt-0.5 block text-[12px] leading-snug text-ink-300">{GUIDE[m].what}</span>
                  </span>
                </button>
              ))}
            </div>
          </section>
        ))}
      </div>
    </div>
  )
}
