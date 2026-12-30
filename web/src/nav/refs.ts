// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { api, type ItemCard, type NpcCard, type SkillCard } from '../api'
import { tr } from '../i18n'
import type { Place } from './model'

/**
 * Links between things of the studio. An element with data-ref="npc:20120" is a link: hovering shows the card, the middle button opens it
 * in the background, the right button shows a menu. The left click stays with the element itself.
 */
export type RefKind = 'npc' | 'item' | 'skill' | 'quest' | 'html'

export function refOf(kind: RefKind, id: number | string | null | undefined, level?: number): { 'data-ref'?: string } {
  if (id === null || id === undefined || id === '' || (typeof id === 'number' && !(id > 0))) return {}
  return { 'data-ref': `${kind}:${id}${level ? `@${level}` : ''}` }
}

export function placeOf(ref: string): Place | null {
  const i = ref.indexOf(':')
  const kind = ref.slice(0, i)
  const rest = ref.slice(i + 1)
  if (kind === 'html') return { mod: 'html', path: rest }
  if (kind === 'quest') return { mod: 'quests', path: rest }
  const [id, level] = rest.split('@').map(Number)
  if (!id) return null
  if (kind === 'npc') return { mod: 'npc', id }
  if (kind === 'item') return { mod: 'items', id }
  if (kind === 'skill') return { mod: 'skills', id, level: level || undefined }
  return null
}

export interface Brief {
  title: string
  sub: string
  icon?: string | null
  /** what the picture stands for when there is no icon */
  kind: Place['mod']
  facts: [string, string][]
  text?: string
}

const cache = new Map<string, Promise<Brief | null>>()

/** Short facts about a place: the title of a tab and the card under the cursor. */
export function describe(p: Place): Promise<Brief | null> {
  const key = [p.mod, p.id, p.level, p.path].join('|')
  let r = cache.get(key)
  if (!r) {
    r = load(p).catch(() => null)
    cache.set(key, r)
    if (cache.size > 400) cache.delete(cache.keys().next().value as string)
  }
  return r
}
/** After an edit the remembered facts may be old. */
export const forgetBriefs = () => cache.clear()

const cut = (s: string | null | undefined, n: number) => (s && s.length > n ? s.slice(0, n - 1) + '…' : (s ?? ''))

async function load(p: Place): Promise<Brief | null> {
  if (p.mod === 'npc' && p.id) {
    const c: NpcCard = await api.npcCard(p.id)
    const stat = (k: string) => c.srv?.stats.find(([n]) => n === k)?.[1]
    const facts: [string, string][] = []
    if (c.level) facts.push([tr('Уровень'), c.level])
    const hp = stat('HP')
    if (hp) facts.push(['HP', hp])
    if (c.spawnCount > 0) facts.push([tr('В мире'), tr('{0} шт.', c.spawnCount)])
    if (c.drops?.length) facts.push([tr('Дроп'), tr('{0} строк', c.drops.length)])
    return { title: c.name || `NPC ${c.id}`, sub: [c.id, c.title, c.typeName].filter(Boolean).join(' · '), kind: 'npc', facts }
  }
  if (p.mod === 'items' && p.id) {
    const c: ItemCard = await api.itemCard(p.id)
    const facts: [string, string][] = (c.srv?.stats ?? []).slice(0, 4)
    const price = c.srv?.sets.find(([k]) => k === 'price')?.[1]
    if (price) facts.push([tr('Цена'), price])
    if (c.usedTotal) facts.push([tr('Где встречается'), String(c.usedTotal)])
    return { title: c.name || tr('Предмет {0}', c.id), sub: [c.id, c.add, c.type].filter(Boolean).join(' · '), icon: c.icon, kind: 'items', facts, text: cut(c.cli?.desc, 160) }
  }
  if (p.mod === 'skills' && p.id) {
    const c: SkillCard = await api.skillCard(p.id, p.level ?? 1)
    const facts: [string, string][] = [[tr('Уровней'), String(c.levels)]]
    if (c.cli?.mp && c.cli.mp !== '0') facts.push(['MP', c.cli.mp])
    return { title: c.cli?.name ?? c.name ?? tr('Скилл {0}', c.id), sub: [c.id, tr('ур. {0}', c.at)].join(' · '), icon: c.cli?.icon ?? c.icon, kind: 'skills', facts, text: cut(c.cli?.desc, 160) }
  }
  if (p.mod === 'quests' && p.path) {
    const [list, links] = await Promise.all([api.questList(p.path, 0, 1), api.questLinks({ file: p.path })])
    const r = list.rows[0]
    if (!r) return null
    const facts: [string, string][] = []
    if (r.minLevel > 0) facts.push([tr('Уровень от'), String(r.minLevel)])
    const start = links.npcs.filter((n) => n.roles.includes('start')).map((n) => n.name ?? `NPC ${n.id}`)
    if (start.length) facts.push([tr('Начало'), cut(start.join(', '), 40)])
    return { title: r.name, sub: tr('квест'), kind: 'quests', facts }
  }
  if (p.path) return { title: p.path.slice(p.path.lastIndexOf('/') + 1), sub: p.path, kind: p.mod, facts: [] }
  return null
}
