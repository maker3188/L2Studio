// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useState } from 'react'
import { FlaskConical, Search } from 'lucide-react'
import { api, type NpcBrief } from '../api'
import { Badge, Seg } from '../ui'
import { DropSimPanel } from './DropSimPanel'
import { WherePanel } from './WherePanel'
import { BossPanel } from './BossPanel'
import { SiegePanel } from './SiegePanel'
import { LevelPanel } from './LevelPanel'
import { EnchantPanel } from './EnchantPanel'
import { CraftPanel } from './CraftPanel'
import { CalendarPanel } from './CalendarPanel'
import { SandboxPanel } from './SandboxPanel'
import { ClickerPanel } from './ClickerPanel'
import { ReadinessPanel } from './ReadinessPanel'
import { QuestPanel } from './QuestPanel'
import { DropBulkPanel } from './DropBulkPanel'
import { tr, trx } from '../i18n'
import { useTabPlace } from '../nav/nav'
import type { Place } from '../nav/model'
import { refOf } from '../nav/refs'

type Tab = 'ready' | 'drop' | 'where' | 'level' | 'enchant' | 'craft' | 'calendar' | 'clicker' | 'quests' | 'bulk' | 'sandbox' | 'boss' | 'siege'

const TITLES: Record<Tab, string> = {
  ready: tr('Готовность'), drop: tr('Дроп моба'), where: tr('Где фармить'), level: tr('Прокачка'), enchant: tr('Заточка'), craft: tr('Крафт'), calendar: tr('Календарь'),
  clicker: tr('Игрок-кликер'), quests: tr('Квесты'), bulk: tr('Массовый дроп'), sandbox: tr('Песочница'), boss: tr('Эпики и боссы'), siege: tr('Замки и осады'),
}
const tabAt = (j: Place): Tab => (j.name && j.name in TITLES ? (j.name as Tab) : 'ready')

/** «Лаборатория»: game-mechanics simulators run against the server's own data and rates. */
export function LabView(props: { jump: Place & { token: number }; onOpen: (p: Place) => void; onOpenItem: (id: number) => void; onOpenNpc: (id: number) => void }) {
  const [text, setText] = useState('')
  const [hits, setHits] = useState<NpcBrief[]>([])
  const [npc, setNpc] = useState<NpcBrief | null>(null)
  const [tab, setTab] = useState<Tab>(tabAt(props.jump))
  useEffect(() => {
    if (props.jump.name) setTab(tabAt(props.jump))
  }, [props.jump])
  useTabPlace({ mod: 'lab', name: tab }, TITLES[tab])

  useEffect(() => {
    const t = text.trim()
    if (!t) {
      setHits([])
      return
    }
    const h = window.setTimeout(() => {
      api
        .npcs({ q: t, group: undefined, offset: 0, limit: 12 })
        .then((r) => setHits(r.rows.filter((x) => x.server && x.group !== 'npc')))
        .catch(() => setHits([]))
    }, 200)
    return () => window.clearTimeout(h)
  }, [text])

  return (
    <div className="h-full overflow-y-auto">
      <div className="mx-auto max-w-6xl space-y-4 p-6">
        <div className="flex items-center gap-3">
          <FlaskConical className="text-gold-400" size={22} />
          <div>
            <div className="text-[17px] font-semibold text-ink-100">{tr('Лаборатория — симуляторы до старта сервера')}</div>
            <div className="text-xs text-ink-400">{tr('Считает по формулам Mobius и вашим текущим рейтам. Игра для этого не нужна.')}</div>
          </div>
        </div>

        <Seg<Tab>
          value={tab}
          onChange={setTab}
          options={[
            { value: 'ready', label: TITLES.ready, title: tr('Светофор по всем проверкам студии: можно ли открывать сервер') },
            { value: 'drop', label: TITLES.drop, title: tr('Что и как часто падает с моба или босса') },
            { value: 'where', label: TITLES.where, title: tr('С каких мобов падает предмет и как быстро его набрать') },
            { value: 'level', label: TITLES.level, title: tr('Сколько убийств стоит каждый уровень и где в кривой дыры') },
            { value: 'enchant', label: TITLES.enchant, title: tr('Сколько свитков и вещей стоит +N по шансам сервера') },
            { value: 'craft', label: TITLES.craft, title: tr('Рецепты: себестоимость, доступность ингредиентов, арбитраж') },
            { value: 'calendar', label: TITLES.calendar, title: tr('Осады, респауны, олимпиада и сбросы на ближайшие 30 дней') },
            { value: 'clicker', label: TITLES.clicker, title: tr('Нажать каждую кнопку в диалогах всех NPC: пустые страницы, мёртвые ссылки, магазины, телепорты') },
            { value: 'quests', label: TITLES.quests, title: tr('Скрипты квестов: NPC, предметы и страницы, которых нет на сервере') },
            { value: 'bulk', label: TITLES.bulk, title: tr('Изменить дроп сразу у многих мобов: ×K шанс, добавить/убрать предмет, по уровням и типам') },
            { value: 'sandbox', label: TITLES.sandbox, title: tr('Копия сервера и базы на других портах — для сценариев без риска для живого мира') },
            { value: 'boss', label: TITLES.boss, title: tr('Досье босса: параметры, респаун, вход, скрипт, ошибки') },
            { value: 'siege', label: TITLES.siege, title: tr('Расписание, башни, двери, зоны и состояние всех замков') },
          ]}
        />
        {tab === 'ready' && (
          <div className="rounded-lg bg-ink-800/30 p-4 ring-1 ring-ink-700">
            <ReadinessPanel />
          </div>
        )}
        {tab === 'where' && (
          <div className="rounded-lg bg-ink-800/60 p-4 ring-1 ring-ink-700">
            <WherePanel
              onOpenNpc={props.onOpenNpc}
              onSim={(id, name) => {
                setNpc({ id, name, title: null, level: null, type: null, typeName: null, group: 'monster', server: true, client: true, sev: null, issues: 0 })
                setTab('drop')
              }}
            />
          </div>
        )}
        {tab === 'level' && (
          <div className="rounded-lg bg-ink-800/30 p-4 ring-1 ring-ink-700">
            <LevelPanel onOpenNpc={props.onOpenNpc} />
          </div>
        )}
        {tab === 'enchant' && (
          <div className="rounded-lg bg-ink-800/30 p-4 ring-1 ring-ink-700">
            <EnchantPanel />
          </div>
        )}
        {tab === 'craft' && (
          <div className="rounded-lg bg-ink-800/30 p-4 ring-1 ring-ink-700">
            <CraftPanel onOpenItem={props.onOpenItem} />
          </div>
        )}
        {tab === 'calendar' && (
          <div className="rounded-lg bg-ink-800/30 p-4 ring-1 ring-ink-700">
            <CalendarPanel />
          </div>
        )}
        {tab === 'clicker' && (
          <div className="rounded-lg bg-ink-800/30 p-4 ring-1 ring-ink-700">
            <ClickerPanel onOpenNpc={props.onOpenNpc} />
          </div>
        )}
        {tab === 'quests' && (
          <div className="rounded-lg bg-ink-800/30 p-4 ring-1 ring-ink-700">
            <QuestPanel onOpenQuest={(name) => props.onOpen({ mod: 'quests', path: `${name}/${name}.java` })} onOpenNpc={props.onOpenNpc} onOpenItem={props.onOpenItem} />
          </div>
        )}
        {tab === 'bulk' && (
          <div className="rounded-lg bg-ink-800/30 p-4 ring-1 ring-ink-700">
            <DropBulkPanel onOpenNpc={props.onOpenNpc} onOpenItem={props.onOpenItem} />
          </div>
        )}
        {tab === 'sandbox' && (
          <div className="rounded-lg bg-ink-800/30 p-4 ring-1 ring-ink-700">
            <SandboxPanel />
          </div>
        )}
        {tab === 'boss' && (
          <div className="rounded-lg bg-ink-800/30 p-4 ring-1 ring-ink-700">
            <BossPanel onOpenNpc={props.onOpenNpc} onOpenItem={props.onOpenItem} />
          </div>
        )}
        {tab === 'siege' && (
          <div className="rounded-lg bg-ink-800/30 p-4 ring-1 ring-ink-700">
            <SiegePanel onOpenNpc={props.onOpenNpc} />
          </div>
        )}
        {tab === 'drop' && (
        <div className="rounded-lg bg-ink-800/60 p-4 ring-1 ring-ink-700">
          <div className="relative mb-3 max-w-md">
            <Search size={14} className="pointer-events-none absolute top-2 left-2.5 text-ink-400" />
            <input
              value={text}
              onChange={(e) => setText(e.target.value)}
              placeholder={tr('Моб или босс: id или имя…')}
              className="h-8 w-full rounded-md bg-ink-900 pr-2 pl-8 text-[13px] ring-1 ring-ink-600 outline-none placeholder:text-ink-500 focus:ring-gold-600"
            />
            {hits.length > 0 && (
              <div className="absolute z-10 mt-1 w-full overflow-hidden rounded-md bg-ink-800 shadow-lg ring-1 ring-ink-600">
                {hits.map((h) => (
                  <button
                    key={h.id}
                    className="flex w-full items-center gap-2 px-2.5 py-1.5 text-left text-xs hover:bg-ink-700"
                    onClick={() => {
                      setNpc(h)
                      setText('')
                      setHits([])
                    }}
                  >
                    <span className="font-mono text-ink-500">{h.id}</span>
                    <span className="flex-1 truncate text-ink-100">{h.name}</span>
                    {h.level && <span className="text-ink-400">{trx('ур. {0}', h.level)}</span>}
                    {h.group === 'boss' && <Badge tone="red">{tr('босс')}</Badge>}
                  </button>
                ))}
              </div>
            )}
          </div>
          {npc ? (
            <>
              <div className="mb-2 flex items-center gap-2 text-sm">
                <button {...refOf('npc', npc.id)} className="font-semibold text-ink-100 hover:text-gold-300" onClick={() => props.onOpenNpc(npc.id)} title={tr('Открыть карточку NPC')}>
                  {npc.name}
                </button>
                <span className="font-mono text-xs text-ink-500">{npc.id}</span>
                {npc.level && <Badge>{trx('ур. {0}', npc.level)}</Badge>}
                {npc.typeName && <Badge tone="gold">{npc.typeName}</Badge>}
              </div>
              <DropSimPanel key={npc.id} npcId={npc.id} onOpenItem={props.onOpenItem} />
            </>
          ) : (
            <p className="text-xs text-ink-400">
              {tr('Найдите моба выше. Ещё симулятор открывается кнопкой «Симулятор» в карточке NPC, а в редакторе дропа — сравнивает правку с файлом до сохранения.')}
            </p>
          )}
        </div>
        )}

        <div className="rounded-lg bg-ink-800/30 p-4 text-xs text-ink-400 ring-1 ring-ink-700">
          <div className="mb-1 font-semibold text-ink-300">{tr('Дальше в лаборатории')}</div>
          {tr('Экономика адены · сценарии «игрок-кликер» (инстансы, квесты, олимпиада).')}
        </div>
      </div>
    </div>
  )
}
