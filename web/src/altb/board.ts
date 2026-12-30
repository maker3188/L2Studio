// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { tr } from '../i18n'
/**
 * Alt+B designer: model of the Community Board (left menu + start page) and the generator of the two html files.
 * The output follows the rules of the client's html engine (see docs): tables with explicit heights, icon rows with an
 * explicit height, buttons through back/fore textures, no entities, one text colour per <font>.
 * Pure functions, no browser APIs: the same code is checked by a script outside the browser.
 */

export interface MenuItem {
  /** texture reference, e.g. icon.etc_coins_gold_i00 */
  icon: string
  label: string
  /** the button's action, e.g. bypass _bbstop;merchant/main.html */
  action: string
}

export interface QuickButton {
  label: string
  action: string
}

export interface Rate {
  value: string
  label: string
  /** hex RRGGBB */
  color: string
}

export interface Card {
  icon: string
  title: string
  text: string
  button: string
  action: string
  /** hex RRGGBB of the stripe on the left */
  color: string
}

export interface Board {
  brand: string
  tagline: string
  /** hex colours: top bar, brand text, page title */
  bar: string
  accent: string
  title: string
  menu: MenuItem[]
  /** rows of quick buttons, 1..3 buttons in a row */
  quick: QuickButton[][]
  heroTitle: string
  heroText: string
  rates: Rate[]
  cards: Card[]
  tipOn: boolean
  tipIcon: string
  tipLabel: string
  tipText: string
  footer: string
}

export const BTN_BACK = 'L2UI_CT1.Button_DF_Down'
export const BTN_FORE = 'L2UI_CT1.Button_DF'

/** Room of the board window in the client. */
export const AREA = { width: 760, height: 480 }

export const PALETTE = ['E9C46A', 'F2D38A', 'D9B26A', '7FC8F0', '8FD18F', 'C58AF0', 'F08A7F', 'EDE8DC', '9A9AA6']

export const ACTION_PRESETS: { label: string; action: string }[] = [
  { label: tr('Страница: Home'), action: 'bypass _bbstop;home.html' },
  { label: tr('Страница: Shop'), action: 'bypass _bbstop;merchant/main.html' },
  { label: tr('Страница: Teleport'), action: 'bypass _bbstop;gatekeeper/main.html' },
  { label: tr('Страница: Buffer'), action: 'bypass _bbstop;buffer/main.html' },
  { label: tr('Страница: Drop Search'), action: 'bypass _bbstop;dropsearch/main.html' },
  { label: tr('Лечение (Full Heal)'), action: 'bypass _bbsheal;home' },
  { label: tr('Автофарм: панель (нужен AutoPlay)'), action: 'bypass voice .play' },
  { label: tr('Автофарм: старт (нужен AutoPlay)'), action: 'bypass voice .play start' },
  { label: tr('Автофарм: стоп (нужен AutoPlay)'), action: 'bypass voice .play stop' },
  { label: tr('Набор баффов (id,уровень;…)'), action: 'bypass _bbsbuff;1068,3;1040,3;home' },
]

const HEX = /^[0-9a-fA-F]{6}$/

/** The text goes into attributes and between tags: the client engine knows no entities except nbsp. */
export function clean(s: string): string {
  return s.replace(/[<>"&\r\n\t]+/g, ' ').replace(/ {2,}/g, ' ').trim()
}

const hex = (c: string, fallback: string) => (HEX.test(c.trim()) ? c.trim().toUpperCase() : fallback)

const icon = (ref: string) => clean(ref).replace(/^icon\./i, '')

export function defaultBoard(): Board {
  const btn = (label: string, action: string): QuickButton => ({ label, action })
  return {
    brand: 'HIGH FIVE',
    tagline: 'Community',
    bar: 'D9B26A',
    accent: 'E9C46A',
    title: 'F2D38A',
    menu: [
      { icon: 'icon.etc_crystal_ball_gold_i00', label: 'Home', action: 'bypass _bbstop;home.html' },
      { icon: 'icon.etc_coins_gold_i00', label: 'Shop', action: 'bypass _bbstop;merchant/main.html' },
      { icon: 'icon.etc_scroll_of_return_i00', label: 'Teleport', action: 'bypass _bbstop;gatekeeper/main.html' },
      { icon: 'icon.skill1068', label: 'Buffer', action: 'bypass _bbstop;buffer/main.html' },
      { icon: 'icon.skill0003', label: 'Auto Hunt', action: 'bypass voice .play' },
      { icon: 'icon.etc_magic_book_blue_i00', label: 'Drop Search', action: 'bypass _bbstop;dropsearch/main.html' },
    ],
    quick: [
      [
        btn('Heal', 'bypass _bbsheal;home'),
        btn('Fighter', 'bypass _bbsbuff;1068,3;1040,3;1086,2;1077,3;1242,3;1240,3;1268,4;1036,2;1035,4;1044,3;1032,3;1073,2;home'),
        btn('Mage', 'bypass _bbsbuff;1059,3;1303,2;1040,3;1036,2;1035,4;1044,3;1032,3;1073,2;home'),
      ],
      [btn('Auto: Start', 'bypass voice .play start'), btn('Auto: Stop', 'bypass voice .play stop')],
    ],
    heroTitle: 'WELCOME, ADVENTURER',
    heroText: 'Fast leveling, fair drop, everything you need one click away.',
    rates: [
      { value: 'x1', label: 'EXP', color: 'E9C46A' },
      { value: 'x1', label: 'SP', color: 'E9C46A' },
      { value: 'x1', label: 'ADENA', color: 'E9C46A' },
      { value: 'x1', label: 'DROP', color: '7FC8F0' },
      { value: 'x1', label: 'SPOIL', color: '7FC8F0' },
    ],
    cards: [
      { icon: 'icon.etc_coins_gold_i00', title: 'Shop', text: 'Gear, jewels, scrolls', button: 'Open', action: 'bypass _bbstop;merchant/main.html', color: 'E9C46A' },
      { icon: 'icon.etc_scroll_of_return_i00', title: 'Teleport', text: '17 towns and villages', button: 'Go', action: 'bypass _bbstop;gatekeeper/main.html', color: '7FC8F0' },
      { icon: 'icon.skill1068', title: 'Buffer', text: '20 buffs, one-click sets', button: 'Open', action: 'bypass _bbstop;buffer/main.html', color: '8FD18F' },
      { icon: 'icon.etc_magic_book_blue_i00', title: 'Drop Search', text: 'Who drops what, where', button: 'Find', action: 'bypass _bbstop;dropsearch/main.html', color: 'C58AF0' },
    ],
    tipOn: true,
    tipIcon: 'icon.etc_royal_membership_i00',
    tipLabel: 'Tip:',
    tipText: 'use Quick Actions on the left to heal and buff from anywhere. Buffs and teleports are free.',
    footer: 'Lineage II is a trademark of NCSoft Corporation',
  }
}

const BTN = (label: string, action: string, w: number, h: number) =>
  `<button value="${clean(label)}" action="${clean(action)}" width=${w} height=${h} back="${BTN_BACK}" fore="${BTN_FORE}">`

// ---------------------------------------------------------------- generation

export function genNavigation(b: Board): string {
  const accent = hex(b.accent, 'E9C46A')
  const L: string[] = []
  L.push('<table width=190 cellpadding=0 cellspacing=0 bgcolor=0E0E12>')
  L.push(`<tr><td height=3 bgcolor=${hex(b.bar, 'D9B26A')}></td></tr>`)
  L.push('<tr><td height=12></td></tr>')
  L.push(`<tr><td align=center><font name="hs12" color=${accent}>${clean(b.brand)}</font></td></tr>`)
  L.push(`<tr><td align=center><font color=8C8C99>${clean(b.tagline)}</font></td></tr>`)
  L.push('<tr><td height=10></td></tr>')
  L.push('<tr><td align=center><img src="L2UI.SquareGray" width=160 height=1></td></tr>')
  L.push('<tr><td height=8></td></tr>')
  if (b.menu.length) {
    L.push('<tr><td align=center>')
    L.push('<table width=176 cellpadding=0 cellspacing=4>')
    for (const m of b.menu)
      L.push(
        `<tr><td width=36 height=36><img src="icon.${icon(m.icon)}" width=32 height=32></td><td height=36>${BTN(m.label, m.action, 132, 30)}</td></tr>`,
      )
    L.push('</table>')
    L.push('</td></tr>')
    L.push('<tr><td height=8></td></tr>')
  }
  const rows = b.quick.filter((r) => r.length > 0)
  if (rows.length) {
    L.push('<tr><td align=center><img src="L2UI.SquareGray" width=160 height=1></td></tr>')
    L.push('<tr><td height=8></td></tr>')
    L.push('<tr><td align=center><font color=6E6E7A>QUICK ACTIONS</font></td></tr>')
    L.push('<tr><td height=4></td></tr>')
    for (const row of rows) {
      const n = Math.min(3, row.length)
      const w = n === 1 ? 168 : n === 2 ? 84 : 54
      L.push('<tr><td align=center>')
      L.push('<table width=176 cellpadding=0 cellspacing=4>')
      L.push('<tr>')
      for (const q of row.slice(0, 3)) L.push(`<td width=${w} height=26>${BTN(q.label, q.action, w, 26)}</td>`)
      L.push('</tr>')
      L.push('</table>')
      L.push('</td></tr>')
    }
    L.push('<tr><td height=8></td></tr>')
  }
  L.push('</table>')
  return L.join('\n') + '\n'
}

function cardCell(c: Card): string[] {
  return [
    '<td width=262 bgcolor=17171D>',
    `<table width=262 cellpadding=0 cellspacing=0><tr><td width=3 bgcolor=${hex(c.color, 'E9C46A')}></td><td>`,
    '<table width=259 cellpadding=6 cellspacing=0><tr>',
    `<td width=38 height=40 valign=top><img src="icon.${icon(c.icon)}" width=32 height=32></td>`,
    `<td valign=top><font color=EDE8DC>${clean(c.title)}</font><br1><font color=7F7F8C>${clean(c.text)}</font></td>`,
    `<td width=64 align=right>${BTN(c.button, c.action, 60, 24)}</td>`,
    '</tr></table></td></tr></table>',
    '</td>',
  ]
}

export function genHome(b: Board): string {
  const accent = hex(b.accent, 'E9C46A')
  const L: string[] = []
  L.push('<html noscrollbar><body>')
  L.push('<table width=760 cellpadding=0 cellspacing=0><tr><td height=8></td></tr></table>')
  L.push('<table width=760 cellpadding=0 cellspacing=0>')
  L.push('<tr>')
  L.push('<td width=190 valign=top>%navigation%</td>')
  L.push('<td width=10></td>')
  L.push('<td width=560 valign=top>')
  L.push('')
  L.push('<table width=560 cellpadding=0 cellspacing=0 bgcolor=101014>')
  L.push(`<tr><td height=3 bgcolor=${hex(b.bar, 'D9B26A')}></td></tr>`)
  L.push('<tr><td height=14></td></tr>')
  L.push('<tr><td align=center><img src="L2UI_CH3.herotower_deco" width=256 height=32></td></tr>')
  L.push(`<tr><td align=center><font name="hs15" color=${hex(b.title, 'F2D38A')}>${clean(b.heroTitle)}</font></td></tr>`)
  L.push('<tr><td height=4></td></tr>')
  L.push(`<tr><td align=center><font color=9A9AA6>${clean(b.heroText)}</font></td></tr>`)
  L.push('<tr><td height=14></td></tr>')
  const rates = b.rates.slice(0, 6)
  if (rates.length) {
    const w = rates.length <= 5 ? 100 : Math.floor((530 - 6 * (rates.length + 1)) / rates.length)
    L.push('<tr><td align=center>')
    L.push(`<table width=530 cellpadding=0 cellspacing=6>`)
    L.push('<tr>')
    for (const r of rates)
      L.push(
        `<td width=${w} bgcolor=17171D align=center><table width=${w} cellpadding=6 cellspacing=0><tr><td align=center><font name="hs12" color=${hex(r.color, accent)}>${clean(r.value)}</font><br1><font color=7F7F8C>${clean(r.label)}</font></td></tr></table></td>`,
      )
    L.push('</tr>')
    L.push('</table>')
    L.push('</td></tr>')
    L.push('<tr><td height=10></td></tr>')
  }
  if (b.cards.length) {
    L.push('<tr><td align=center><img src="L2UI.SquareGray" width=520 height=1></td></tr>')
    L.push('<tr><td height=10></td></tr>')
    L.push('<tr><td align=center>')
    L.push('<table width=536 cellpadding=0 cellspacing=6>')
    for (let i = 0; i < b.cards.length; i += 2) {
      L.push('<tr>')
      L.push(...cardCell(b.cards[i]!))
      if (b.cards[i + 1]) L.push(...cardCell(b.cards[i + 1]!))
      else L.push('<td width=262></td>')
      L.push('</tr>')
    }
    L.push('</table>')
    L.push('</td></tr>')
    L.push('<tr><td height=10></td></tr>')
  }
  if (b.tipOn) {
    L.push('<tr><td align=center>')
    L.push('<table width=524 cellpadding=8 cellspacing=0 bgcolor=1A1712>')
    L.push(`<tr><td width=36 height=38><img src="icon.${icon(b.tipIcon)}" width=32 height=32></td>`)
    L.push(`<td><font color=${accent}>${clean(b.tipLabel)}</font> <font color=B8B3A7>${clean(b.tipText)}</font></td></tr>`)
    L.push('</table>')
    L.push('</td></tr>')
  }
  L.push('<tr><td height=14></td></tr>')
  L.push('</table>')
  L.push('')
  L.push('<table width=560 cellpadding=0 cellspacing=0><tr><td height=6></td></tr></table>')
  L.push('<table width=560 cellpadding=0 cellspacing=0 bgcolor=0E0E12>')
  L.push('<tr><td height=1 bgcolor=2A2A33></td></tr>')
  L.push('<tr><td height=8></td></tr>')
  L.push(`<tr><td align=center><font color=55555F>${clean(b.footer)}</font></td></tr>`)
  L.push('<tr><td height=8></td></tr>')
  L.push('</table>')
  L.push('')
  L.push('</td>')
  L.push('</tr>')
  L.push('</table>')
  L.push('</body></html>')
  return L.join('\n') + '\n'
}

/** The page the client sees: home.html with %navigation% replaced by the menu (the server does the same). */
export function genPreview(b: Board): string {
  return genHome(b).replace('%navigation%', genNavigation(b))
}

// ---------------------------------------------------------------- reading what is already on the server

/** Reads navigation.html/home.html written by this designer (or by hand in the same layout). null = does not look like ours. */
export function parseBoard(nav: string, home: string): Board | null {
  const b = defaultBoard()
  const brand = /<font name="hs12" color=(\w+)>([^<]*)<\/font><\/td><\/tr>\s*<tr><td align=center><font color=8C8C99>([^<]*)<\/font>/.exec(nav)
  if (!brand) return null
  b.accent = brand[1]!
  b.brand = brand[2]!
  b.tagline = brand[3]!
  b.bar = /<td height=3 bgcolor=(\w+)>/.exec(nav)?.[1] ?? b.bar

  b.menu = []
  const menuRe = /<td width=36 height=36><img src="icon\.([^"]*)"[^>]*><\/td><td height=36><button value="([^"]*)" action="([^"]*)"/g
  for (let m = menuRe.exec(nav); m; m = menuRe.exec(nav)) b.menu.push({ icon: `icon.${m[1]}`, label: m[2]!, action: m[3]! })

  b.quick = []
  const quickAt = nav.indexOf('QUICK ACTIONS')
  if (quickAt >= 0) {
    for (const row of nav.slice(quickAt).split('</tr>')) {
      const btns: QuickButton[] = []
      const re = /<td width=\d+ height=26><button value="([^"]*)" action="([^"]*)"/g
      for (let m = re.exec(row); m; m = re.exec(row)) btns.push({ label: m[1]!, action: m[2]! })
      if (btns.length) b.quick.push(btns)
    }
  }
  if (!b.menu.length && !b.quick.length) return null

  const title = /<font name="hs15" color=(\w+)>([^<]*)<\/font>/.exec(home)
  if (!title) return null
  b.title = title[1]!
  b.heroTitle = title[2]!
  b.heroText = /<font color=9A9AA6>([^<]*)<\/font>/.exec(home)?.[1] ?? ''
  b.rates = []
  const rateRe = /<font name="hs12" color=(\w+)>([^<]*)<\/font><br1><font color=7F7F8C>([^<]*)<\/font>/g
  for (let m = rateRe.exec(home); m; m = rateRe.exec(home)) b.rates.push({ color: m[1]!, value: m[2]!, label: m[3]! })
  b.cards = []
  const cardRe =
    /<td width=3 bgcolor=(\w+)><\/td><td>\s*<table[^>]*><tr>\s*<td width=38 height=40 valign=top><img src="icon\.([^"]*)"[^>]*><\/td>\s*<td valign=top><font color=EDE8DC>([^<]*)<\/font><br1><font color=7F7F8C>([^<]*)<\/font><\/td>\s*<td width=64 align=right><button value="([^"]*)" action="([^"]*)"/g
  for (let m = cardRe.exec(home); m; m = cardRe.exec(home))
    b.cards.push({ color: m[1]!, icon: `icon.${m[2]}`, title: m[3]!, text: m[4]!, button: m[5]!, action: m[6]! })
  const tip = /<td width=36 height=38><img src="icon\.([^"]*)"[^>]*><\/td>\s*<td><font color=\w+>([^<]*)<\/font> <font color=B8B3A7>([^<]*)<\/font>/.exec(home)
  b.tipOn = !!tip
  if (tip) {
    b.tipIcon = `icon.${tip[1]}`
    b.tipLabel = tip[2]!
    b.tipText = tip[3]!
  }
  b.footer = /<font color=55555F>([^<]*)<\/font>/.exec(home)?.[1] ?? ''
  return b
}

// ---------------------------------------------------------------- checks

export interface Estimate {
  navHeight: number
  homeHeight: number
  problems: string[]
  /** does not fit the window: saving is blocked */
  tooTall: boolean
}

/** Rough height of both pages (the board window is about 480 px): content that does not fit overlaps in the client. */
export function estimate(b: Board): Estimate {
  const problems: string[] = []
  const rows = b.quick.filter((r) => r.length)
  const nav = 3 + 12 + 18 + 16 + 10 + 1 + 8 + b.menu.length * 44 + 8 + (rows.length ? 1 + 8 + 16 + 4 + rows.length * 34 + 8 : 0)
  const cardRows = Math.ceil(b.cards.length / 2)
  const home =
    8 + 3 + 14 + 32 + 20 + 4 + 16 + 14 + (b.rates.length ? 52 + 10 : 0) + (b.cards.length ? 21 + cardRows * 64 + 10 : 0) + (b.tipOn ? 54 : 0) + 14 + 6 + 18 + 12
  if (nav + 8 > AREA.height) problems.push(tr('Левое меню ≈ {0} px высотой при окне {1}: часть кнопок не поместится. Уберите пункты или быстрые кнопки.', nav + 8, AREA.height))
  if (home > AREA.height) problems.push(tr('Стартовая страница ≈ {0} px при окне {1}: уберите карточки, плитку подсказки или рейты.', home, AREA.height))
  if (b.menu.length > 8) problems.push(tr('В меню больше 8 пунктов.'))
  if (b.rates.length > 6) problems.push(tr('Плиток рейтов больше 6: лишние не выводятся.'))
  for (const r of b.quick) if (r.length > 3) problems.push(tr('В ряду быстрых кнопок больше 3: лишние не выводятся.'))
  for (const m of b.menu) if (m.label.length > 14) problems.push(tr('Подпись «{0}» длиннее 14 знаков — не влезет в кнопку 132 px.', m.label))
  for (const r of b.quick) {
    const lim = r.length >= 3 ? 7 : r.length === 2 ? 11 : 24
    for (const q of r) if (q.label.length > lim) problems.push(tr('Подпись быстрой кнопки «{0}» длиннее {1} знаков.', q.label, lim))
  }
  for (const c of b.cards) {
    if (c.title.length > 22) problems.push(tr('Заголовок карточки «{0}» длиннее 22 знаков.', c.title))
    if (c.text.length > 30) problems.push(tr('Текст карточки «{0}» длиннее 30 знаков — перенесётся на вторую строку.', c.title))
    if (c.button.length > 8) problems.push(tr('Кнопка карточки «{0}»: подпись длиннее 8 знаков.', c.title))
  }
  const bad = (s: string) => /[^\x20-\x7E]/.test(s)
  const all = [b.brand, b.tagline, b.heroTitle, b.heroText, b.footer, b.tipText, ...b.menu.map((m) => m.label), ...b.cards.map((c) => c.title + c.text + c.button)]
  if (all.some(bad)) problems.push(tr('Есть не-латинские знаки: клиент HF английский, кириллица в Alt+B не проверена — в игре могут быть квадраты.'))
  const actions = [...b.menu.map((m) => m.action), ...b.quick.flat().map((q) => q.action), ...b.cards.map((c) => c.action)]
  if (actions.some((a) => !/^bypass\s+\S/.test(a.trim()))) problems.push(tr('Действие кнопки должно начинаться с «bypass …».'))
  const tooTall = nav + 8 > AREA.height || home > AREA.height
  return { navHeight: nav + 8, homeHeight: home, problems, tooTall }
}
