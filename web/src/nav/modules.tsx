// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import type { ReactNode } from 'react'
import {
  Bot, CloudDownload, Crown, Database, FileCode2, Flag, FlaskConical, GraduationCap, History as HistoryIcon, Image as ImageIcon, Layers, LayoutTemplate, Map as MapIcon, MapPin, Package,
  ScrollText, Server, Settings, Shield, ShieldCheck, Skull, SlidersHorizontal, Sparkles, Store, Swords, Table2, Users, type LucideIcon,
} from 'lucide-react'
import { tr } from '../i18n'
import type { ModuleId } from './model'

export interface ModuleInfo {
  id: ModuleId
  label: string
  icon: LucideIcon
}

/** In the order of the panel on the left; the last two stand apart at its bottom. */
export const MODULES: ModuleInfo[] = [
  { id: 'textures', label: tr('Текстуры'), icon: ImageIcon },
  { id: 'dat', label: tr('Данные (DAT)'), icon: Table2 },
  { id: 'learn', label: tr('Изучение клиента'), icon: GraduationCap },
  { id: 'items', label: tr('Предметы'), icon: Swords },
  { id: 'sets', label: tr('Сеты брони'), icon: Shield },
  { id: 'recipes', label: tr('Рецепты'), icon: ScrollText },
  { id: 'classes', label: tr('Классы'), icon: Users },
  { id: 'map', label: tr('Карта мира'), icon: MapIcon },
  { id: 'spawns', label: tr('Спауны'), icon: MapPin },
  { id: 'raid', label: tr('Рейд-боссы'), icon: Crown },
  { id: 'zones', label: tr('Зоны'), icon: Layers },
  { id: 'quests', label: tr('Квесты'), icon: Flag },
  { id: 'skills', label: tr('Скиллы'), icon: Sparkles },
  { id: 'npc', label: 'NPC', icon: Skull },
  { id: 'html', label: 'HTML', icon: FileCode2 },
  { id: 'altb', label: 'Alt+B', icon: LayoutTemplate },
  { id: 'check', label: tr('Проверка'), icon: ShieldCheck },
  { id: 'shops', label: tr('Магазины'), icon: Store },
  { id: 'lab', label: tr('Лаборатория'), icon: FlaskConical },
  { id: 'cfg', label: tr('Настройки сервера'), icon: SlidersHorizontal },
  { id: 'server', label: tr('Сервер'), icon: Server },
  { id: 'db', label: tr('База'), icon: Database },
  { id: 'updates', label: tr('Обновления Mobius'), icon: CloudDownload },
  { id: 'packs', label: tr('Пакеты правок'), icon: Package },
  { id: 'ai', label: tr('ИИ-помощник'), icon: Bot },
  { id: 'history', label: tr('Журнал'), icon: HistoryIcon },
  { id: 'settings', label: tr('Настройки'), icon: Settings },
]
export const SIDEBAR = MODULES.filter((m) => m.id !== 'history' && m.id !== 'settings')
export const MODULE_IDS: ReadonlySet<string> = new Set(MODULES.map((m) => m.id))

const byId = new Map(MODULES.map((m) => [m.id, m]))
export const moduleLabel = (id: ModuleId) => byId.get(id)?.label ?? id
export function ModuleIcon({ id, size = 14 }: { id: ModuleId; size?: number }): ReactNode {
  const I = byId.get(id)?.icon
  return I ? <I size={size} className="shrink-0" /> : null
}
