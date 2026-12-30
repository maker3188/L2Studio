// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useState } from 'react'
import { Loader2, Radio } from 'lucide-react'
import { api, ApiError } from '../api'
import { Button, useToast } from '../ui'
import { tr } from '../i18n'

export const RELOAD_KINDS: { kind: string; label: string; hint: string }[] = [
  { kind: 'html', label: tr('HTML (все)'), hint: tr('Диалоги NPC и Community Board') },
  { kind: 'item', label: tr('Предметы'), hint: 'stats/items' },
  { kind: 'npc', label: 'NPC', hint: tr('stats/npcs (уже заспавненные NPC обновятся после респавна)') },
  { kind: 'skill', label: tr('Скиллы'), hint: 'stats/skills' },
  { kind: 'multisell', label: tr('Мультиселлы'), hint: 'multisell/*.xml' },
  { kind: 'buylist', label: tr('Магазины'), hint: 'buylists/*.xml' },
  { kind: 'teleport', label: tr('Телепорты'), hint: 'teleporters' },
  { kind: 'skilltree', label: tr('Деревья скиллов'), hint: 'skillTrees' },
  { kind: 'classlist', label: tr('Список классов'), hint: 'classList.xml' },
  { kind: 'armorset', label: tr('Сеты брони'), hint: 'stats/armorsets' },
  { kind: 'recipe', label: tr('Рецепты'), hint: 'Recipes.xml' },
  { kind: 'initequip', label: tr('Стартовые вещи'), hint: tr('initialEquipment.xml (для новых персонажей)') },
  { kind: 'templates', label: tr('Шаблоны классов'), hint: tr('templates: статы и точки появления (для новых персонажей)') },
]

/** Runs what //reload does, inside the live GameServer (no game client or GM needed). */
export function ApplyLive(props: { kind: string; arg?: string; label?: string; title?: string; variant?: 'subtle' | 'primary' | 'ghost' }) {
  const toast = useToast()
  const [busy, setBusy] = useState(false)
  const run = async () => {
    setBusy(true)
    try {
      const r = await api.serverReload(props.kind, props.arg ?? '')
      toast('ok', tr('В игре применено: {0}{1} ({2})', props.label ?? props.kind, props.arg ? ' ' + props.arg : '', r.message.replace('OK ', '')))
    } catch (e) {
      toast('err', e instanceof ApiError ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }
  return (
    <Button variant={props.variant} onClick={() => void run()} disabled={busy} title={props.title ?? tr('Перезагрузить в запущенном гейм-сервере (как //reload)')}>
      {busy ? <Loader2 size={13} className="animate-spin" /> : <Radio size={13} />} {props.label ?? tr('Применить в игре')}
    </Button>
  )
}
