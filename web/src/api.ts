// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { tr } from './i18n'
// Typed client for the L2 Studio backend (same origin, see backend Main.routes).

export interface Pkg {
  key: string
  folder: string
  name: string
  size: number
  version: number
  count: number | null
  error: string | null
}

export interface Tex {
  name: string
  format: string
  w: number
  h: number
  mips: number
}

export interface TexHit extends Tex {
  pkg: string
  version: number
}

export interface PkgList extends Pkg {
  textures: Tex[]
}

export interface HistoryEntry {
  id: number
  time: string
  module: string
  action: string
  target: string
  file: string
  backup: string
  undone: boolean
  version?: number
  scaled?: boolean
}

export interface IndexStatus {
  running: boolean
  done: number
  total: number
  textures: number
}

export interface Status {
  clientRunning: boolean
  loginOnline: boolean
  gameOnline: boolean
  changes: number
  index: IndexStatus
  /** client files the sections need and cannot read yet */
  clientUnread?: string[]
  last: HistoryEntry | null
}

export type PathKey = 'serverDir' | 'clientDir' | 'mariadbDir' | 'myIni' | 'datEngineDir' | 'sandboxDir' | 'secretsFile' | 'mobiusDistDir' | 'serverJava'

export interface BuildInfo {
  server: string
  serverChronicle: string
  protocols: number[]
  serverSupported: boolean
  client: string
  clientChronicle: string
  clientSupported: boolean
  note: string
}

export interface ConfigInfo extends Record<PathKey, string> {
  port: number
  home: string
  clientOk: boolean
  clientProblem: string | null
  serverOk: boolean
  serverProblem: string | null
  checks: Record<PathKey, { ok: boolean; problem: string | null; optional: boolean }>
  ready: boolean
  layoutWarnings?: string[]
  firstRun: boolean
  ports: { db: number; login: number; game: number; link: number }
  build: BuildInfo
  changed?: Record<string, string>
}

export interface FsList {
  path: string
  parent: string | null
  places?: { name: string; path: string }[]
  dirs: string[]
  files: string[]
  cut?: boolean
  error?: string
}

export interface DatFile {
  name: string
  size: number
  title: string | null
  group: string
  unsupported: string | null
  dirty: boolean
}

export interface DatInfo {
  file: string
  tag: string
  columns: string[]
  total: number
  dirty: boolean
  modified: number
  added: number
  deleted: number
  stale: boolean
  title: string | null
  lastRow?: number | null
}

export interface DatRow {
  i: number
  orig: number
  vals: (string | null)[]
  changed: number[]
}

export interface DatRowFull extends DatRow {
  order: number[]
}

export interface DatRows {
  total: number
  all: number
  offset: number
  rows: DatRow[]
}

export type DatOp =
  | { op: 'set'; row: number; field: string; value: string }
  | { op: 'dup'; row: number }
  | { op: 'del'; row: number }

export interface DatSaved {
  saved: boolean
  summary: string
  namesChanged: boolean
  normalized: string[]
  history: HistoryEntry[]
}

export interface DatQuery {
  q?: string
  sort?: string
  desc?: boolean
  changed?: boolean
}

export type Sev = 'error' | 'warn' | 'info'

export interface ItemBrief {
  id: number
  name: string
  add: string | null
  type: string | null
  server: boolean
  client: boolean
  icon: string | null
  sev: Sev | null
  issues: number
}

export interface ItemProblem {
  id: number
  code: string
  sev: Sev
  title: string
  text: string
  name?: string
  icon?: string | null
}

export interface ItemCard extends ItemBrief {
  srv?: {
    name: string
    type: string
    file: string
    custom: boolean
    overrides: string | null
    sets: [string, string][]
    stats: [string, string][]
    extra: string[]
    skills: [number, number][]
  }
  cli?: {
    nameFile: string | null
    nameRow: number
    name: string | null
    add: string | null
    desc: string | null
    grpFile: string | null
    grpRow: number
    icons: string[]
    weight: string | null
  }
  problems: ItemProblem[]
  used: { kind: string; kindName: string; owner: string; file: string; detail: string }[]
  usedTotal: number
}

export interface NpcBrief {
  id: number
  name: string
  title: string | null
  level: string | null
  type: string | null
  typeName: string | null
  group: 'monster' | 'boss' | 'npc' | null
  server: boolean
  client: boolean
  sev: Sev | null
  issues: number
}

export interface NpcSkill {
  id: number
  level: number
  ai: boolean
  name: string | null
  icon: string | null
  server: boolean
}

export interface NpcCard extends NpcBrief {
  srv?: {
    name: string
    title: string
    displayId: number | null
    ssName: boolean
    ssTitle: boolean
    fakePlayer: boolean
    file: string
    custom: boolean
    overrides: string | null
    info: [string, string][]
    stats: [string, string][]
  }
  cli?: {
    clientId: number
    nameRow: number
    name: string | null
    nick: string | null
    nickColor: string | null
    grpRow: number
    className?: string
    mesh?: string
    textures?: string[]
    props?: NpcSkill[]
  }
  skills?: NpcSkill[]
  drops?: { kind: 'drop' | 'spoil'; group: string; itemId: number; name: string | null; icon: string | null; add: string | null; count: string; chance: string }[]
  minions?: { id: number; count: number; name: string | null }[]
  spawns: { file: string; where: string; count: number; respawn: string }[]
  spawnTotal: number
  spawnCount: number
  problems: ItemProblem[]
}

export type CheckKind = 'items' | 'npcs' | 'skills'

export interface HtmlIssue {
  code: string
  sev: Sev
  title: string
  hint: string
  line: number
  text: string
}

export interface HtmlLink {
  line: number
  kind: 'html' | 'chat' | 'multisell' | 'buylist' | 'other'
  target: string
  /** null = not checked */
  ok: boolean | null
  path: string | null
}

export interface HtmlLint {
  issues: HtmlIssue[]
  links: HtmlLink[]
  length: number
  max: number
  texturesChecked: boolean
  npcId: number | null
}

export interface HtmlFile extends HtmlLint {
  path: string
  id: number
  hash: string
  crlf: boolean
  text: string
}

export interface HtmlSaved {
  history: HistoryEntry
  hash: string
  next: string[]
}

export interface HtmlCheckSummary {
  summary: { code: string; sev: Sev; title: string; hint: string; count: number; files: number }[]
  files: number
  notUtf8: number
  texturesChecked: boolean
}

export interface SkillBrief {
  id: number
  name: string
  icon: string | null
  levels: number
  operate: string | null
  kind: 'active' | 'passive' | 'toggle' | ''
  routes: number
  server: boolean
  client: boolean
  sev: Sev | null
  issues: number
}

export interface SkillCard extends SkillBrief {
  levelList: { level: number; label: string; route: number; server: boolean; client: boolean }[]
  at: number
  srv?: {
    name: string
    file: string
    custom: boolean
    overrides: string | null
    icon: string | null
    routes: { route: number; group: number; size: number; name: string | null }[]
    /** tag, value at the level, table name (or ''), '1' when from enchantN */
    props: [string, string, string, string][]
    effects: string[]
    effectsEnchanted: boolean
    tables: number
    extra: string[]
  }
  cli?: {
    nameRow: number
    grpRow: number
    name: string | null
    desc: string | null
    enchName: string | null
    enchDesc: string | null
    icon: string | null
    operate: string
    mp: string
    range: string
    hitTime: string
    magic: string
    debuff: string
  }
  used: { kind: 'tree' | 'pet' | 'item' | 'npc'; linkId: number; owner: string; level: number; detail: string; icon: string | null; file?: string }[]
  npcTotal: number
  problems: ItemProblem[]
}

/** null value = remove the set/stat. */
export interface ItemUpdate {
  server?: { name?: string; sets?: Record<string, string | null>; stats?: Record<string, string | null> }
  client?: { name?: string; add?: string; desc?: string }
}

export interface ItemCreate {
  source: number
  id: number
  name: string
  add?: string
  desc?: string
}

export interface ItemSaved {
  id: number
  history: HistoryEntry[]
  next: string[]
}

export interface CheckSummary {
  summary: { code: string; sev: Sev; title: string; hint: string; count: number }[]
  serverItems: number
  clientItems: number
  both: number
  iconsChecked: boolean
  serverErrors: string[]
  buildMs: number
}

export interface SvcState {
  name: 'db' | 'login' | 'game'
  title: string
  port: number
  running: boolean
  pid: number | null
  portOpen: boolean
  state: 'stopped' | 'starting' | 'running' | 'stopping' | 'foreign'
  uptimeSec: number | null
  viaStudio: boolean
}

export interface LogProblem {
  level: 'WARNING' | 'SEVERE'
  time: string
  last?: string
  source: string
  message: string
  detail: string[]
  count: number
  file?: string
}

export interface CfgFile {
  path: string
  keys: number
  changed: number
  hasDefault: boolean
}

export interface CfgEntry {
  key: string
  value: string
  default: string | null
  comment: string
  line: number
}

export interface NpcDropItem {
  id: string
  min: string
  max: string
  chance: string
}

export interface NpcXml {
  id: number
  file: string
  attrs: { path: string; value: string; readOnly: boolean }[]
  drops: { groups: { chance: string; items: NpcDropItem[] }[]; items: NpcDropItem[]; spoil: NpcDropItem[] }
  skills: { id: string; level: string }[]
}

export interface NpcUpdate {
  attrs?: Record<string, string>
  drops?: NpcXml['drops']
  skills?: NpcXml['skills']
}

export interface ShopRow {
  kind: 'multisell' | 'buylist'
  file: string
  id: string
  entries: number
  npcs: number[]
}

export type ShopLine = Record<string, string>

export interface ShopFile {
  kind: 'multisell' | 'buylist'
  file: string
  hash: string
  listAttrs: Record<string, string>
  npcs: number[]
  entries: (ShopLine | { ingredients: ShopLine[]; productions: ShopLine[] })[]
  itemNames: Record<string, { name: string; icon: string | null }>
  npcNames: Record<string, string>
  editable: boolean
  readOnlyReason: string | null
  lostComments: number
}

export interface LogFile {
  file: string
  size: number
  mtime: number
}

export interface DbResult {
  columns: string[]
  rows: (string | null)[][]
  truncated?: boolean
  kind?: 'read' | 'write'
  backup?: string | null
}

export interface DbTable {
  name: string
  rows: number
  kb: number
}

export interface DbTableData {
  table: string
  columns: { name: string; type: string; key: string }[]
  total: number
  rows: (string | null)[][]
}

export interface DbBackup {
  file: string
  size: number
  mtime: number
}

export interface DbAction {
  time: string
  kind: string
  what: string
  affected?: string
}

export interface DropSimRow {
  kind: 'drop' | 'spoil'
  id: number
  name: string
  icon: string | null
  times: number
  perKill: number
  total: number
  avgPerKill: number
  min: number
  max: number
}

export interface DropSimResult {
  npcId: number
  npcName: string
  npcLevel: number
  npcType: string
  raid: boolean
  playerLevel: number
  kills: number
  emptyKills: number
  maxItemsPerKill: number
  rows: DropSimRow[]
  skipped: string[]
  notes: string[]
}

export interface DropSimReq {
  npcId: number
  playerLevel?: number
  kills: number
  champion?: boolean
  premium?: boolean
  spoil?: boolean
  drops?: NpcXml['drops']
}

export interface WhereRow {
  npcId: number
  name: string
  level: string | null
  type: string | null
  kind: 'drop' | 'spoil'
  spawns: number
  nominal: number
  perKill: number
  avgPerKill: number
  min: number
  max: number
  kills50: number
  kills90: number
  kills99: number
}

export interface WhereResult {
  itemId: number
  itemName: string | null
  icon: string | null
  sources: number
  shown: number
  kills: number
  need: number
  rows: WhereRow[]
}

export interface LabCheck {
  sev: 'error' | 'warn' | 'info'
  text: string
}

export interface BossBrief {
  id: number
  name: string
  level: string | null
  type: string
  spawns: number
  dbStatus: number | null
  dbRespawn: string | null
}

export interface ScriptConst {
  name: string
  value: number
  comment: string | null
  line: number
  resolved?: string | null
}

export interface BossScript {
  path: string
  brief?: boolean
  main?: boolean
  usesGrandBossManager?: boolean
  limits?: ScriptConst[]
  times?: ScriptConst[]
  items?: ScriptConst[]
  npcs?: ScriptConst[]
  statuses?: ScriptConst[]
  skills?: { name: string; id: number; level: number; comment: string | null; line: number; serverName: string | null; ok: boolean }[]
  conditions?: { line: number; text: string }[]
  requiredItems?: { name: string; id: number; item: string | null; line: number; dropSources?: number; shops?: number }[]
  zones?: { id: number; ok: boolean }[]
  doors?: { name: string; count: number }[]
}

export interface BossDossierData {
  id: number
  name: string
  title: string | null
  level: string | null
  type: string
  stats: [string, string][]
  info: [string, string][]
  skills: { id: number; level: number; name: string | null; icon: string | null; server: boolean; ai: boolean }[]
  minions: { id: number; count: number; name: string | null }[]
  spawnCount: number
  checks: LabCheck[]
  scripts: BossScript[]
  settings: { file: string; key: string; value: string; default: string | null; changed: boolean; comment: string }[]
  respawn: {
    ini: { key: string; value: string; default: string | null; comment: string }[]
    intervalH?: number
    randomH?: number
    minH?: number
    maxH?: number
    note?: string
    db: {
      dbUp: boolean
      table?: string
      row?: { status: number; respawnTime: string | null; currentHp: number; currentMp: number; x: string; y: string; z: string } | null
    }
  }
  instances: {
    id: number
    name: string | null
    file: string
    activityMin: string
    allowSummon: string
    emptyDestroySec: string
    exit: string
    reenter: string[]
    reenterStyle: string
    npcKinds: number
    doors: number
  }[]
}

export interface SiegeCastle {
  id: number
  name: string
  schedule: { enabled: boolean; day: string; hour: number; maxConcurrent: string }
  state?: {
    tax: number
    treasury: number
    registrationClosed: boolean
    owner: string | null
    guards: number
    functions: number
    doorUpgrades: number
    trapUpgrades: number
    clans: number[]
    siegeDate?: string
    siegeInDays?: number
  }
  upcoming: string[]
  towers: {
    key: string
    kind: 'flame' | 'control'
    x: number
    y: number
    z: number
    npcId: number
    npcName: string | null
    inBattlefield: boolean
    trapZones: { id: number; name: string | null; type: string | null }[]
  }[]
  maxMercenaries: string | null
  zones: Record<string, number>
  doors: { count: number; walls: number; hpTotal: number }
  npcs: { id: number; count: number; name: string | null; type: string | null }[]
  npcTotal: number
  checks: LabCheck[]
  errors: number
  warnings: number
}

export interface SiegeData {
  now: string
  zone: string
  dbUp: boolean
  global: Record<string, string>
  cycleWeeks: number
  lengthMin: number
  castles: SiegeCastle[]
  calendar: { castle: string; castleId: number; start: string; end: string; concurrent: number }[]
  globalChecks: LabCheck[]
}

export interface LevelMob {
  id: number
  name: string
  level: number
  spawns: number
  hp: number
  expPerKill: number
  kills: number
  adenaPerKill?: number
}

export interface LevelRow {
  level: number
  toNext: number
  best: LevelMob | null
  alts?: LevelMob[]
  kills?: number
}

export interface LevelSimResult {
  rateXp: number
  dynamic: boolean
  maxLevel: number
  mobs: number
  totalKills: number
  totalAdena: number
  rows: LevelRow[]
  checks: LabCheck[]
}

export interface EnchantRow {
  target: number
  stepChance: number
  firstTry: number
  reachable: boolean
  scrolls?: number
  itemsLost?: number
  p50?: number
  p90?: number
  p99?: number
}

export interface EnchantResult {
  groups: { name: string; ranges: string[] }[]
  scrolls: { id: number; grade: string; maxEnchant: number | null; bonusRate: number | null }[]
  group?: string
  mode?: string
  rows: EnchantRow[]
  checks?: LabCheck[]
}

export interface CraftRow {
  id: number
  recipeId: number
  recipeName: string | null
  name: string
  type: string
  craftLevel: number
  success: number
  mp: string
  ingredients: { id: number; count: number; name: string | null; price: number }[]
  products: { id: number; count: number; name: string | null; price: number; sellable: boolean }[]
  cost: number
  value: number
  ratio: number
  flags: LabCheck[]
}

export interface CraftResult {
  total: number
  matched: number
  withErrors: number
  withWarnings: number
  arbitrage: number
  rows: CraftRow[]
}

export interface CalendarEvent {
  epoch: number
  when: string
  kind: 'siege' | 'boss' | 'raid' | 'olympiad' | 'reset'
  title: string
  detail: string
  conflict?: string
}

export interface CalendarResult {
  days: number
  now: string
  dbUp: boolean
  events: CalendarEvent[]
  notes: string[]
}

export interface SandboxState {
  exists: boolean
  creating: boolean
  root: string
  db: string
  dbUp: boolean
  createdAt?: string
  services: { name: string; title: string; port: number; running: boolean; pid: number | null; state: string }[]
}

export interface ClickerNpc {
  id: number
  name: string
  type: string
  spawns: number
  entry: string
  pages: number
  links: number
  issues: { sev: 'error' | 'warn' | 'info'; text: string }[]
}

export interface ClickerResult {
  summary: {
    npcs: number
    withDialog: number
    withoutDialog: number
    pages: number
    buttons: number
    npcsWithErrors: number
    npcsWithWarnings: number
    scriptButtons: number
    byKind: Record<string, number>
    missingShopItems: number[]
  }
  items: ClickerNpc[]
  total: number
  notes: string[]
}

export interface AutoBackupState {
  enabled: boolean
  intervalHours: number
  keep: number
  count: number
  totalBytes: number
  last: { file: string; size: number; mtime: number } | null
  nextAt: number | null
  lastError: string
  running: boolean
  dbUp: boolean
  freeBytes: number
}

export interface ReadinessResult {
  overall: 'ok' | 'warn' | 'error'
  at: string
  dbUp: boolean
  counts: { ok: number; warn: number; error: number; skip: number }
  sections: { id: string; title: string; status: 'ok' | 'warn' | 'error' | 'skip'; summary: string; details: string[]; where: string }[]
}

export interface QuestRow {
  name: string
  id: number
  title: string
  minLevel?: number | null
  disabled: boolean
  issues: { sev: 'error' | 'warn' | 'info'; text: string }[]
  npcs?: { id: number; role: string; name: string | null; spawns: number }[]
  items?: { id: number; name: string | null }[]
  html?: string[]
}

export interface DropBulkReq {
  select: { item?: number; q?: string; levelMin?: number; levelMax?: number; types?: string[]; spawnedOnly?: boolean; all?: boolean }
  op: { type: 'scale' | 'set' | 'add' | 'remove' | 'count'; item?: number; factor?: number; chance?: number; min?: number; max?: number; kind?: 'any' | 'drop' | 'spoil' }
  apply?: boolean
  limit?: number
}

export interface DropBulkResult {
  matched: number
  changed: number
  unchanged: number
  blocked: number
  warnings: number
  applied: boolean
  written: number
  failed: number
  rows: { id: number; name: string; level: number; type: string; changes: string[]; warnings?: string[] }[]
  rowsShown: number
  errors: string[]
  next?: string[]
}

export interface SkillXml {
  id: number
  name: string
  file: string
  levels: number
  tables: { name: string; values: string[]; perLevel: boolean; numeric: boolean }[]
  props: { tag: string; value: string }[]
}

export interface SkillBatchResult {
  matched: number
  changed: number
  applied: boolean
  written: number
  failed: number
  rows: { id: number; name: string; levels: number; before: string[]; after: string[] }[]
  errors: string[]
  next?: string[]
}

export interface NpcCopyResult {
  id: number
  plan: { action: string; file: string }[]
  warnings: string[]
  applied: boolean
  history?: HistoryEntry[]
  errors?: string[]
  next?: string[]
}

export type ArmorPart = 'chest' | 'legs' | 'head' | 'gloves' | 'feet' | 'shield'
export type ArmorSkillKind = 'skill' | 'shield_skill' | 'enchant6skill'
export type ArmorStat = 'str' | 'dex' | 'con' | 'int' | 'wit' | 'men'
export interface ArmorIssue {
  sev: 'error' | 'warn' | 'info'
  text: string
}
export interface ArmorSetRow {
  file: string
  ordinal: number
  idAttr: string | null
  chest: number
  name: string | null
  icon: string | null
  issues: ArmorIssue[]
}
export interface ArmorSetFull extends ArmorSetRow {
  parts: Record<ArmorPart, { id: number; name: string | null; icon: string | null }[]>
  skills: Record<ArmorSkillKind, { id: number; level: number; name: string | null }[]>
  stats: Record<ArmorStat, number>
}
export interface ArmorSetBody {
  idAttr?: string
  expectChest?: number
  parts: Partial<Record<ArmorPart, number[]>>
  skills: Partial<Record<ArmorSkillKind, { id: number; level: number }[]>>
  stats: Partial<Record<ArmorStat, number>>
}
export interface ArmorSaved {
  file: string
  ordinal: number
  history: HistoryEntry
  next: string[]
}

export interface RecipeIssue {
  sev: 'error' | 'warn' | 'info'
  text: string
}
export interface RecipeItem {
  id: number
  count: number
  name: string | null
  icon: string | null
}
export interface RecipeRow {
  ord: number
  id: number
  recipeId: number
  name: string | null
  type: string | null
  level: number
  success: number
  line: number
  product: RecipeItem | null
  issues: RecipeIssue[]
}
export interface RecipeClient {
  name: string
  recipeId: number
  level: number
  product: RecipeItem
  mp: number
  success: number
  ingredients: RecipeItem[]
  same: boolean
}
export interface RecipeFull extends RecipeRow {
  scroll: RecipeItem
  ingredients: RecipeItem[]
  rare: (RecipeItem & { rarity: number }) | null
  mp: number | null
  hp: number | null
  alt: { XP: number | null; SP: number | null; GIM: number | null }
  masterwork: { enabled: boolean; rate: number }
  maxLevel: { dwarven: number; common: number }
  clientNote: string | null
  client: RecipeClient | null
}
export interface RecipeList {
  total: number
  withErrors: number
  withWarnings: number
  fileIssues: string[]
  orphanScrolls: { id: number; name: string }[]
  clientNote: string | null
  rows: RecipeRow[]
}
export interface RecipeBody {
  expectId?: number
  id?: number
  recipeId: number
  name: string
  type: 'dwarven' | 'common'
  level: number
  success: number
  ingredients: { id: number; count: number }[]
  product: { id: number; count: number }
  rare?: { id: number; count: number; rarity: number }
  mp?: number
  hp?: number
  alt?: { XP?: number; SP?: number; GIM?: number }
}
export interface RecipeSaved {
  ord: number
  id: number
  history: HistoryEntry
  next: string[]
}

export interface ClassIssue {
  sev: 'error' | 'warn' | 'info'
  text: string
}
export interface ClassRow {
  id: number
  name: string
  parent: number
  tier: number
  root: number
  skills: number
  errors: number
  warnings: number
}
export interface ClassList {
  total: number
  withErrors: number
  withWarnings: number
  common: number
  overrides: string[]
  fileIssues: string[]
  rows: ClassRow[]
}
export interface ClassItem {
  id: number
  count: number
  name: string | null
  icon: string | null
  equipped?: boolean
}
export interface ClassPoint {
  x: number
  y: number
  z: number
}
export interface ClassLearn {
  skillId: number
  level: number
  name: string | null
  icon: string | null
  getLevel: number
  sp: number
  how: 'auto' | 'npc' | 'fs' | 'none'
  /** autoGet, learnedByNpc, learnedByFS */
  flags: [boolean, boolean, boolean]
  from: number
  file: string
  items: ClassItem[]
  pre: { id: number; lvl: number; name: string | null }[]
  extra: string[]
  overrides: number | null
}
export interface MapRegions {
  region: number
  originX: number
  originY: number
  regions: [number, number][]
}
export interface MapTerritory {
  name: string
  file: number
  minZ: number
  maxZ: number
  pts: number[]
  banned: boolean
  disabled: boolean
  /** index among territory + banned_territory of its file (for saving) */
  ord: number
  npcs: [number, number][]
}
export interface MapLayers {
  files: string[]
  /** id → [name, level, type] */
  npcs: Record<string, [string, number, string]>
  /** [npcId, x, y, z, fileIdx, respawnSec, disabled 0|1, ord in file] */
  points: number[][]
  territories: MapTerritory[]
  /** [name, x, y, z] */
  teleports: [string, number, number, number][]
  issues: string[]
  issuesTotal: number
}
export interface MapZone {
  name: string
  id: number
  type: string
  shape: string
  minZ: number
  maxZ: number
  rad: number
  pts: number[]
  file: string
}
export interface MapZones {
  zones: MapZone[]
  issues: string[]
}
export interface MapPointRef {
  file: string
  ord: number
  id: number
  x0: number
  y0: number
}
export interface MapEditResult {
  history: HistoryEntry
  next: string[]
}
export interface MapBosses {
  /** [id, x, y, z, 'raid' | 'grand', name, level] */
  bosses: [number, number, number, number, 'raid' | 'grand', string, number][]
  notes: string[]
}

export interface ClassTreeBody {
  rev: string
  file?: string
  orig?: { skillId: number; level: number } | null
  delete?: boolean
  skillId?: number
  level?: number
  getLevel?: number
  sp?: number
  autoGet?: boolean
  learnedByNpc?: boolean
  learnedByFS?: boolean
  items?: { id: number; count: number }[]
  pre?: { id: number; lvl: number }[]
}
export interface ClassCard {
  id: number
  name: string
  parent: number
  listParent: number
  tier: number
  root: number
  base: boolean
  chain: { id: number; name: string; files: string[] }[]
  children: { id: number; name: string }[]
  issues: ClassIssue[]
  template: { file: string; stats: Record<string, string>; points: ClassPoint[]; rev: string } | null
  equipment: ClassItem[] | null
  equipRev: string
  tree: ClassLearn[]
  treeRevs: Record<string, string>
  overrides: string[]
}

export interface QuestResult {
  summary: { quests: number; disabled: number; withErrors: number; withWarnings: number }
  rows: QuestRow[]
  total: number
  notes: string[]
}

export interface ProjectInfo {
  id: string
  name: string
  dir: string
  serverDir: string
  clientDir: string
  active: boolean
}

export interface ProjectCandidate {
  path: string
  name?: string
  problem: string | null
  what?: string
  chronicle?: string
  supported?: boolean
  usedBy?: string[]
}

export interface ProjectScan {
  servers: ProjectCandidate[]
  clients: ProjectCandidate[]
}

export interface ProjectList {
  active: string
  projects: ProjectInfo[]
  leftOnDisk?: string
}

export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message)
  }
}

export interface AiStatus {
  running: boolean
  installed: boolean
  version: string | null
  models: { name: string; bytes: number; params: string; tools: boolean; loaded: boolean }[]
  model: string
  ctx: number
  ctxOptions: number[]
  busy: boolean
}

export interface AiProposal {
  id: string
  title: string
  target: string
  changes: { label: string; from: string; to: string }[]
  note: string
}

export interface AiJob {
  id: number
  state: 'loading' | 'thinking' | 'tools' | 'answering' | 'done' | 'error' | 'stopped'
  text: string
  error: string | null
  steps: { tool: string; title: string; output: string | null }[]
  refs: { kind: 'item' | 'npc' | 'skill'; id: number; name: string }[]
  proposals: AiProposal[]
  ms: number
}

async function call<T>(method: string, path: string, body?: BodyInit, type?: string): Promise<T> {
  const headers: Record<string, string> = { 'X-L2Studio': '1' }
  if (type) headers['Content-Type'] = type
  let res: Response
  try {
    res = await fetch(path, { method, headers, body })
  } catch {
    throw new ApiError(0, tr('Нет связи с L2 Studio (сервис закрыт?)'))
  }
  const text = await res.text()
  let data: unknown = null
  try {
    data = text ? JSON.parse(text) : null
  } catch {
    data = null
  }
  if (!res.ok) {
    const msg = data && typeof data === 'object' && 'error' in data ? String((data as { error: unknown }).error) : res.statusText
    throw new ApiError(res.status, msg)
  }
  return data as T
}

const q = (params: Record<string, string | number | undefined>) =>
  Object.entries(params)
    .filter(([, v]) => v !== undefined && v !== '')
    .map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(String(v))}`)
    .join('&')

export interface LearnField {
  name: string
  type: string
  guess?: string
  /** new = the standard file has no such field, type = its type differs */
  origin?: 'new' | 'type'
  was?: string
  samples?: string[]
}
export interface LearnFile {
  file: string
  status: string
  accepted: boolean
  chronicle?: string
  problem?: string
  verified?: 'same' | 'equal' | 'readonly'
  confidence?: string
  records?: number
  rivals?: number
  fields?: LearnField[]
  nearest?: { chronicle: string; records: number; field?: string }
}
export interface LearnEvent {
  time: string
  file: string
  kind: 'added' | 'changed' | 'removed'
  status?: string
  ready?: boolean
  own?: boolean
  same?: boolean
  rowsAdded?: number
  rowsRemoved?: number
  rowsChanged?: number
  newColumns?: string[]
}
export interface LearnState {
  problem: string | null
  running: boolean
  progress: { stage?: string; done?: number; of?: number; file?: string }
  error: string | null
  watch: boolean
  cleanDir: string
  chronicle: string
  chronicleFixed: boolean
  studied: boolean
  at: string | null
  events: LearnEvent[]
  files?: LearnFile[]
}
export interface LearnDiff {
  file: string
  against: 'base' | 'clean'
  noReference?: boolean
  same?: boolean
  added?: number
  removed?: number
  changed?: number
  newColumns?: string[]
  goneColumns?: string[]
  rows?: { kind: string; key: string; title: string; fields: [string, string, string][]; more: number }[]
}
export interface LearnAddons {
  noReference?: boolean
  added?: [string, number][]
  changed?: [string, number][]
  removed?: [string, number][]
}

export interface MobiusPlanFile {
  id: string
  action: string
  why?: string | null
  taken?: number
  conflicts: { line: number; mine: string; theirs: string }[]
  places: number
}
export interface MobiusState {
  problem: string | null
  chronicle: string
  web: string
  baseDate: string | null
  baseBy: string | null
  checkedAt: string | null
  commits: { id: string; date: string; title: string }[] | null
  auto: boolean
  jarBase?: string | null
  sourceDir: string
  last: { time: string; backup: string } | null
  running: boolean
  stage: string
  error: string | null
  serverUp: boolean
  done: { kind: string; files?: number; dir?: string; title?: string } | null
  plan: {
    share: number
    mine: number
    count: Record<string, number>
    files: MobiusPlanFile[]
    java: number
    jars: string[]
    sql: string[]
    ownCode?: string[]
    javaOld?: [number, number]
  } | null
}
export interface MobiusBuildInfo {
  id: string
  title: string
  client: boolean
}

export interface PackUnit {
  id: string
  kind: 'xml' | 'file' | 'texture' | 'dat'
  label: string
  file: string
  supported: boolean
  reason: string
  entries: number[]
}

export interface PackPreviewOp {
  id: string
  type: string
  label: string
  file: string
  status: 'ok' | 'new' | 'same' | 'conflict' | 'blocked' | 'missing'
  detail: string
}

export interface PackPreview {
  token: string
  name: string
  author: string
  description: string
  created: string
  studio: string
  target: { server?: string; chronicle?: string }
  warnings: string[]
  ops: PackPreviewOp[]
}

export interface PackApplyResult {
  applied: number
  results: { id: string; label: string; result: 'applied' | 'skipped' | 'error'; detail?: string }[]
}

async function buildPack(meta: { name: string; author: string; description: string }, ids: string[]): Promise<{ blob: Blob; filename: string }> {
  let res: Response
  try {
    res = await fetch('/api/packs/build', { method: 'POST', headers: { 'X-L2Studio': '1', 'Content-Type': 'application/json' }, body: JSON.stringify({ ...meta, ids }) })
  } catch {
    throw new ApiError(0, tr('Нет связи с L2 Studio (сервис закрыт?)'))
  }
  if (!res.ok) {
    let msg = res.statusText
    try {
      msg = String(((await res.json()) as { error?: unknown }).error ?? msg)
    } catch {
      // not json
    }
    throw new ApiError(res.status, msg)
  }
  const m = /filename="([^"]+)"/.exec(res.headers.get('Content-Disposition') ?? '')
  const base = meta.name.replace(/[^\p{L}\p{N}._-]+/gu, '_').replace(/^_+|_+$/g, '')
  return { blob: await res.blob(), filename: base ? `${base}.l2pack` : (m?.[1] ?? 'pack.l2pack') }
}

export interface SpawnRow {
  file: string
  ord: number
  spawnOrd: number
  where: string
  id: number
  name: string
  count: string
  respawnDelay: string
  respawnRandom: string
  chaseRange: string
  x: string
  y: string
  z: string
  period: string
  territory: boolean
  disabled: boolean
}

export interface SpawnList {
  total: number
  all: number
  rows: SpawnRow[]
  folders: string[]
  issues: string[]
  canToggle: boolean
}

export interface SpawnBulkResult {
  matched: number
  changed: number
  unchanged: number
  skipped: number
  files: number
  field: string
  applied: boolean
  examples: { file: string; id: number; name: string; from: string; to: number }[]
}

export interface SpawnFilter {
  q: string
  folder: string
  kind: '' | 'territory' | 'point' | 'disabled'
}

export type SpawnOp = 'mulCount' | 'mulRespawn' | 'setCount' | 'setRespawn'

export interface QuestListRow {
  file: string
  id: number
  name: string
  minLevel: number
  numbers: number
  rewards: number
}

export interface QuestConst {
  line: number
  type: string
  name: string
  value: string
}

export interface QuestCall {
  line: number
  call: string
  k: number
  text: string
  editable: { arg: number; value: string }[]
  item?: { id: number; name: string; icon: string }
}

export interface QuestCard {
  file: string
  params: QuestConst[]
  others: QuestConst[]
  calls: QuestCall[]
}

/** What a quest script mentions, and the quests that mention an NPC or an item. Roles: start, talk, kill, spawn; item. */
export interface QuestLinks {
  quests: { file: string; name: string; roles: string[]; minLevel: number | null }[]
  npcs: { id: number; name: string | null; roles: string[] }[]
  items: { id: number; name: string | null }[]
}

export type QuestChange =
  | { line: number; name: string; old: string; value: string }
  | { line: number; call: string; k: number; arg: number; old: string; value: string }

export interface ZoneRow {
  file: string
  ord: number
  name: string
  id: string
  type: string
  shape: string
  minZ: string
  maxZ: string
  rad: string
  nodes: number
  spawns: number
  stats: Record<string, string>
  disabled: boolean
}

export interface ZoneList {
  total: number
  all: number
  rows: ZoneRow[]
  types: Record<string, number>
  files: Record<string, boolean>
  issues: string[]
}

export interface ZoneCard {
  file: string
  ord: number
  attrs: Record<string, string>
  stats: { name: string; val: string }[]
  nodes: [string, string][]
  spawns: Record<string, string>[]
}

export interface ZoneFilter {
  q: string
  type: string
  file: string
  kind: '' | 'disabled'
}

export type ZoneOp = 'setStat' | 'mulStat' | 'setZ'

export interface ZoneBulkResult {
  matched: number
  changed: number
  unchanged: number
  skipped: number
  files: number
  applied: boolean
  examples: { file: string; name: string; from: string; to: string }[]
}

export interface ZoneNew {
  file: string
  name: string
  type: string
  shape: string
  minZ: string
  maxZ: string
  rad?: string
  nodes: [number, number][]
  stats: Record<string, string>
}

export interface RaidBoss {
  id: number
  name: string
  level: string
  hasSpawn: boolean
  amount?: number
  x?: number
  y?: number
  z?: number
  heading?: number
  delay?: number
  random?: number
  respawnTime?: number
  state?: 'alive' | 'dead'
  respawnAt?: string
  hp?: string
}

export interface RaidList {
  /** "files": bosses are entries of spawns/ (servers since 12.2026); absent: table raidboss_spawnlist */
  source?: 'files'
  dbUp: boolean
  gameOnline: boolean
  bosses: RaidBoss[]
}

export interface RaidBulkResult {
  changed: number
  applied: boolean
  examples: { id: number; name: string; delayFrom: number; delayTo: number; randomFrom: number; randomTo: number }[]
  next?: string[]
}

const J = 'application/json'

export const api = {
  questList: (qq: string, offset: number, limit: number) => call<{ total: number; all: number; rows: QuestListRow[] }>('GET', `/api/quests/list?${q({ q: qq, offset, limit })}`),
  questCard: (file: string) => call<QuestCard>('GET', `/api/quests/card?${q({ file })}`),
  questLinks: (p: { npc?: number; item?: number; file?: string }) => call<QuestLinks>('GET', `/api/quests/links?${q({ npc: p.npc, item: p.item, file: p.file })}`),
  questEdit: (file: string, changes: QuestChange[]) => call<{ changed: number }>('POST', '/api/quests/edit', JSON.stringify({ file, changes }), J),
  zoneList: (f: ZoneFilter, offset: number, limit: number) => call<ZoneList>('GET', `/api/zones/list?${q({ ...f, offset, limit })}`),
  zoneCard: (file: string, ord: number, name: string) => call<ZoneCard>('GET', `/api/zones/zone?${q({ file, ord, name })}`),
  zoneEdit: (z: Pick<ZoneRow, 'file' | 'ord' | 'name'>, body: { set?: Record<string, string>; stats?: Record<string, string | null>; nodes?: [number, number][] }) =>
    call<{ changed: number }>('POST', '/api/zones/edit', JSON.stringify({ file: z.file, ord: z.ord, name: z.name, ...body }), J),
  zoneDelete: (z: Pick<ZoneRow, 'file' | 'ord' | 'name'>) => call<{ changed: number }>('POST', '/api/zones/delete', JSON.stringify({ file: z.file, ord: z.ord, name: z.name }), J),
  zoneAdd: (z: ZoneNew) => call<{ changed: number }>('POST', '/api/zones/add', JSON.stringify(z), J),
  zoneToggle: (file: string, enabled: boolean) => call<{ changed: number }>('POST', '/api/zones/toggle', JSON.stringify({ file, enabled }), J),
  zoneBulk: (filter: ZoneFilter, op: ZoneOp, stat: string, value: string, addMissing: boolean, dryRun: boolean) =>
    call<ZoneBulkResult>('POST', '/api/zones/bulk', JSON.stringify({ filter, op, stat, value, addMissing, dryRun }), J),
  altbModel: () => call<{ model: Record<string, unknown> | null }>('GET', '/api/altb/model'),
  altbSaveModel: (model: unknown) => call<{ ok: boolean }>('POST', '/api/altb/model', JSON.stringify({ model }), J),
  raidList: () => call<RaidList>('GET', '/api/raid/list'),
  raidEdit: (id: number, set: Record<string, string>) => call<{ summary: string; next: string[] }>('POST', '/api/raid/edit', JSON.stringify({ id, set }), J),
  raidAdd: (b: { id: number; x: number; y: number; z: number; delay: number; random: number }) =>
    call<{ summary: string; next: string[] }>('POST', '/api/raid/add', JSON.stringify(b), J),
  raidDelete: (id: number) => call<{ summary: string }>('POST', '/api/raid/delete', JSON.stringify({ id }), J),
  raidBulk: (op: 'mulRespawn' | 'setRespawn', value: number, dryRun: boolean) =>
    call<RaidBulkResult>('POST', '/api/raid/bulk', JSON.stringify({ op, value, dryRun }), J),
  raidReset: () => call<{ summary: string }>('POST', '/api/raid/reset', JSON.stringify({}), J),
  spawnList: (f: SpawnFilter, offset: number, limit: number) => call<SpawnList>('GET', `/api/spawns/list?${q({ ...f, offset, limit })}`),
  spawnEdit: (row: Pick<SpawnRow, 'file' | 'ord' | 'id'>, set: Record<string, string>) =>
    call<{ changed: number }>('POST', '/api/spawns/edit', JSON.stringify({ file: row.file, ord: row.ord, id: row.id, set }), J),
  spawnDelete: (row: Pick<SpawnRow, 'file' | 'ord' | 'id'>) => call<{ changed: number }>('POST', '/api/spawns/delete', JSON.stringify({ file: row.file, ord: row.ord, id: row.id }), J),
  spawnAdd: (file: string, spawnOrd: number, id: number, count: number, respawnDelay: number) =>
    call<{ changed: number }>('POST', '/api/spawns/add', JSON.stringify({ file, spawnOrd, id, count, respawnDelay }), J),
  spawnToggle: (file: string, enabled: boolean) => call<{ changed: number }>('POST', '/api/spawns/toggle', JSON.stringify({ file, enabled }), J),
  spawnBulk: (filter: SpawnFilter, op: SpawnOp, value: number, dryRun: boolean) =>
    call<SpawnBulkResult>('POST', '/api/spawns/bulk', JSON.stringify({ filter, op, value, dryRun }), J),
  learn: (full: boolean) => call<LearnState>('GET', `/api/learn${full ? '?full=1' : ''}`),
  learnChronicles: () => call<string[]>('GET', '/api/learn/chronicles'),
  learnStart: () => call<LearnState>('POST', '/api/learn/start'),
  learnStop: () => call<LearnState>('POST', '/api/learn/stop'),
  learnWatch: (on: boolean) => call<LearnState>('POST', `/api/learn/watch?on=${on ? 1 : 0}`),
  learnAccept: (file: string) => call<LearnState>('POST', `/api/learn/accept?${q({ file })}`),
  learnRevoke: (file: string) => call<LearnState>('POST', `/api/learn/revoke?${q({ file })}`),
  learnRename: (file: string, field: string, name: string) => call<LearnState>('POST', `/api/learn/rename?${q({ file, field, name })}`),
  learnRebase: () => call<LearnState>('POST', '/api/learn/rebase'),
  learnClean: (dir: string) => call<LearnState>('POST', `/api/learn/clean?${q({ dir })}`),
  learnChronicle: (name: string) => call<LearnState>('POST', `/api/learn/chronicle?${q({ name })}`),
  learnDiff: (file: string) => call<LearnDiff>('GET', `/api/learn/diff?${q({ file })}`),
  learnAddons: () => call<LearnAddons>('GET', '/api/learn/addons'),
  mobius: () => call<MobiusState>('GET', '/api/mobius'),
  mobiusBuilds: () => call<MobiusBuildInfo[]>('GET', '/api/mobius/builds'),
  mobiusCheck: () => call<MobiusState>('POST', '/api/mobius/check'),
  mobiusBase: (date: string) => call<MobiusState>('POST', `/api/mobius/base?${q({ date })}`),
  mobiusSettings: (s: { auto?: boolean; sourceDir?: string }) => call<MobiusState>('POST', '/api/mobius/settings', JSON.stringify(s), J),
  mobiusPrepare: () => call<MobiusState>('POST', '/api/mobius/prepare'),
  mobiusApply: (choice: Record<string, string>, jars: boolean) => call<MobiusState>('POST', '/api/mobius/apply', JSON.stringify({ choice, jars }), J),
  mobiusRollback: () => call<MobiusState>('POST', '/api/mobius/rollback'),
  mobiusStop: () => call<MobiusState>('POST', '/api/mobius/stop'),
  mobiusClean: (id: string, dir: string) => call<MobiusState>('POST', '/api/mobius/clean', JSON.stringify({ id, dir }), J),
  packCandidates: () => call<{ units: PackUnit[] }>('GET', '/api/packs/candidates'),
  packBuild: buildPack,
  packPreview: (file: Blob) => call<PackPreview>('POST', '/api/packs/preview', file, 'application/octet-stream'),
  packApply: (token: string, ids: string[], overwrite: boolean) =>
    call<PackApplyResult>('POST', '/api/packs/apply', JSON.stringify({ token, ids, overwrite }), 'application/json'),
  projects: () => call<ProjectList>('GET', '/api/projects'),
  projectScan: () => call<ProjectScan>('GET', '/api/projects/scan'),
  projectInspect: (kind: 'server' | 'client', path: string) => call<ProjectCandidate>('GET', `/api/projects/inspect?${q({ kind, path })}`),
  projectCreate: (req: { name: string; serverDir: string; clientDir: string }) =>
    call<{ id: string; name: string; restart: boolean }>('POST', '/api/projects/create', JSON.stringify({ ...req, switch: true }), 'application/json'),
  projectRename: (id: string, name: string) => call<ProjectList>('POST', '/api/projects/rename', JSON.stringify({ id, name }), 'application/json'),
  projectRemove: (id: string) => call<ProjectList>('POST', '/api/projects/remove', JSON.stringify({ id }), 'application/json'),
  setLanguage: (lang: string) => call<{ restart: boolean }>('POST', '/api/language', JSON.stringify({ lang }), 'application/json'),
  projectSwitch: (id: string) => call<{ restart: boolean }>('POST', '/api/projects/switch', JSON.stringify({ id }), 'application/json'),
  ping: () => call<{ app: string; version: string; pid: number; project: string }>('GET', '/api/ping'),
  serverStatus: () => call<{ services: SvcState[] }>('GET', '/api/server/status'),
  dropBulk: (req: DropBulkReq) => call<DropBulkResult>('POST', '/api/lab/dropbulk', JSON.stringify(req), 'application/json'),
  questDossier: (q: string, problems: boolean) =>
    call<QuestResult>('POST', '/api/lab/quests', JSON.stringify({ q, problems }), 'application/json'),
  readiness: () => call<ReadinessResult>('GET', '/api/lab/readiness'),
  clickerSim: (q: string, problems: boolean) =>
    call<ClickerResult>('POST', '/api/sim/clicker', JSON.stringify({ q, problems }), 'application/json'),
  sandbox: () => call<SandboxState>('GET', '/api/sandbox'),
  sandboxCreate: () => call<SandboxState>('POST', '/api/sandbox/create'),
  sandboxStart: (name: string) => call<SandboxState>('POST', `/api/sandbox/start?${q({ name })}`),
  sandboxStop: (name: string, force = false) =>
    call<SandboxState>('POST', `/api/sandbox/stop?${q({ name, force: force ? 1 : undefined })}`),
  sandboxLog: (name: string, kb = 48) => call<{ text: string }>('GET', `/api/sandbox/log?${q({ name, kb })}`),
  serverStart: (name: string) => call<{ services: SvcState[] }>('POST', `/api/server/start?${q({ name })}`),
  serverStop: (name: string, force = false) =>
    call<{ services: SvcState[] }>('POST', `/api/server/stop?${q({ name, force: force ? 1 : undefined })}`),
  serverRestart: (name: string) => call<{ services: SvcState[] }>('POST', `/api/server/restart?${q({ name })}`),
  serverReload: (kind: string, arg = '') =>
    call<{ ok: boolean; message: string }>('POST', `/api/server/reload?${q({ kind, arg })}`),
  serverProblems: (name: string) =>
    call<{ items: LogProblem[]; total: number; scanned: string[] }>('GET', `/api/server/problems?${q({ name })}`),
  cfgFiles: () => call<{ files: CfgFile[] }>('GET', '/api/cfg/files'),
  cfgFile: (path: string) => call<{ path: string; hash: string; hasDefault: boolean; entries: CfgEntry[] }>('GET', `/api/cfg/file?${q({ path })}`),
  cfgSet: (path: string, changes: Record<string, string>, hash: string) =>
    call<{ history: HistoryEntry; hash: string; changed: number; next: string[] }>(
      'POST',
      `/api/cfg/set?${q({ path })}`,
      JSON.stringify({ changes, hash }),
      'application/json',
    ),
  serverLogs: (name: string) => call<LogFile[]>('GET', `/api/server/logs?${q({ name })}`),
  serverLog: (name: string, file: string, kb = 64) =>
    call<{ file: string; size: number; text: string }>('GET', `/api/server/log?${q({ name, file, kb })}`),
  dbStatus: () => call<{ up: boolean; database?: string; user?: string }>('GET', '/api/db/status'),
  dbTables: () => call<{ tables: DbTable[] }>('GET', '/api/db/tables'),
  dbTable: (name: string, text: string, offset: number, limit = 100) =>
    call<DbTableData>('GET', `/api/db/table?${q({ name, q: text, offset, limit })}`),
  dbQuery: (sql: string, write: boolean, confirm: boolean) =>
    call<DbResult>('POST', '/api/db/query', JSON.stringify({ sql, write, confirm }), 'application/json'),
  dbCharacters: (text: string) => call<DbResult>('GET', `/api/db/characters?${q({ q: text })}`),
  dbAccess: (charId: number, level: number) => call<DbResult>('POST', `/api/db/access?${q({ charId, level })}`),
  autoBackup: () => call<AutoBackupState>('GET', '/api/db/autobackup'),
  autoBackupSet: (b: { enabled?: boolean; intervalHours?: number; keep?: number }) =>
    call<AutoBackupState>('POST', '/api/db/autobackup', JSON.stringify(b), 'application/json'),
  dbBackups: () => call<DbBackup[]>('GET', '/api/db/backups'),
  dbBackup: (label: string) => call<{ file: string }>('POST', `/api/db/backup?${q({ label })}`),
  dbRestore: (file: string) => call<{ restored: string; safety: string }>('POST', `/api/db/restore?${q({ file })}`),
  dbActions: () => call<DbAction[]>('GET', '/api/db/actions'),
  status: () => call<Status>('GET', '/api/status'),
  config: () => call<ConfigInfo>('GET', '/api/config'),
  saveConfig: (c: Partial<Record<PathKey, string>>) => call<ConfigInfo>('POST', '/api/config', JSON.stringify(c), 'application/json'),
  detectConfig: (force: boolean) => call<ConfigInfo>('POST', '/api/config/detect', JSON.stringify({ force }), 'application/json'),
  configCandidates: (key: PathKey) => call<{ key: string; candidates: string[] }>('GET', `/api/config/candidates?key=${key}`),
  fsList: (path: string, ext: string) => call<FsList>('GET', `/api/fs/list?path=${encodeURIComponent(path)}&ext=${encodeURIComponent(ext)}`),
  packages: () => call<Pkg[]>('GET', '/api/tex/packages'),
  list: (pkg: string) => call<PkgList>('GET', `/api/tex/list?${q({ pkg })}`),
  search: (text: string, limit = 400) => call<{ total: number; items: TexHit[] }>('GET', `/api/tex/search?${q({ q: text, limit })}`),
  replace: (pkg: string, name: string, file: Blob) =>
    call<HistoryEntry>('POST', `/api/tex/replace?${q({ pkg, name })}`, file, 'application/octet-stream'),
  rebuildIndex: () => call<IndexStatus>('POST', '/api/index/rebuild'),
  resolveTex: (ref: string) => call<TexHit>('GET', `/api/tex/resolve?${q({ ref })}`),
  datFiles: () => call<{ problem: string | null; files: DatFile[] }>('GET', '/api/dat/files'),
  datOpen: (file: string) => call<DatInfo>('GET', `/api/dat/open?${q({ file })}`),
  datRows: (file: string, query: DatQuery, offset: number, limit: number) =>
    call<DatRows>(
      'GET',
      `/api/dat/rows?${q({ file, q: query.q, sort: query.sort, desc: query.desc ? 1 : undefined, changed: query.changed ? 1 : undefined, offset, limit })}`,
    ),
  datRow: (file: string, i: number) => call<DatRowFull>('GET', `/api/dat/row?${q({ file, i })}`),
  datEdit: (file: string, ops: DatOp[]) => call<DatInfo>('POST', '/api/dat/edit', JSON.stringify({ file, ops }), 'application/json'),
  datDiscard: (file: string) => call<DatInfo>('POST', `/api/dat/discard?${q({ file })}`),
  datSave: (file: string) => call<DatSaved>('POST', `/api/dat/save?${q({ file })}`),
  items: (p: { q?: string; type?: string; issues?: string; offset: number; limit: number }) =>
    call<{ total: number; all: number; rows: ItemBrief[]; iconsChecked: boolean }>('GET', `/api/items?${q(p)}`),
  itemCard: (id: number) => call<ItemCard>('GET', `/api/items/card?${q({ id })}`),
  itemFreeId: () => call<{ id: number }>('GET', '/api/items/freeid'),
  itemUpdate: (id: number, body: ItemUpdate) => call<ItemSaved>('POST', `/api/items/update?${q({ id })}`, JSON.stringify(body), 'application/json'),
  itemCreate: (body: ItemCreate) => call<ItemSaved>('POST', '/api/items/create', JSON.stringify(body), 'application/json'),
  checkSummary: (kind: CheckKind = 'items') => call<CheckSummary>('GET', `/api/check/${kind}`),
  checkList: (code: string, offset: number, limit: number, kind: CheckKind = 'items') =>
    call<{ code: string; hint: string; total: number; rows: ItemProblem[] }>('GET', `/api/check/${kind}?${q({ code, offset, limit })}`),
  npcs: (p: { q?: string; group?: string; issues?: string; offset: number; limit: number }) =>
    call<{ total: number; all: number; rows: NpcBrief[] }>('GET', `/api/npcs?${q(p)}`),
  shops: (kind: string, text: string) => call<{ total: number; rows: ShopRow[] }>('GET', `/api/shops?${q({ kind, q: text })}`),
  shopFile: (kind: string, file: string) => call<ShopFile>('GET', `/api/shops/file?${q({ kind, file })}`),
  shopSave: (kind: string, file: string, body: { listAttrs?: Record<string, string>; npcs: number[]; entries: ShopFile['entries']; hash: string }) =>
    call<{ history: HistoryEntry; hash: string; next: string[] }>('POST', `/api/shops/save?${q({ kind, file })}`, JSON.stringify(body), 'application/json'),
  npcXml: (id: number) => call<NpcXml>('GET', `/api/npcs/xml?${q({ id })}`),
  npcNames: (items: number[], skills: number[]) =>
    call<{ items: Record<string, { name: string; icon: string | null }>; skills: Record<string, string> }>(
      'GET',
      `/api/npcs/names?${q({ items: items.join(','), skills: skills.join(',') })}`,
    ),
  npcUpdate: (id: number, body: NpcUpdate) =>
    call<{ id: number; history: HistoryEntry; next: string[] }>('POST', `/api/npcs/update?${q({ id })}`, JSON.stringify(body), 'application/json'),
  npcCard: (id: number) => call<NpcCard>('GET', `/api/npcs/card?${q({ id })}`),
  dropWhere: (itemId: number, playerLevel?: number, need?: number) =>
    call<WhereResult>('POST', '/api/sim/where', JSON.stringify({ itemId, playerLevel, need }), 'application/json'),
  labBosses: () => call<{ dbUp: boolean; bosses: BossBrief[] }>('GET', '/api/lab/bosses'),
  labBoss: (id: number) => call<BossDossierData>('GET', `/api/lab/boss?${q({ id })}`),
  labSieges: () => call<SiegeData>('GET', '/api/lab/sieges'),
  levelSim: (above: number, below: number) =>
    call<LevelSimResult>('POST', '/api/sim/levels', JSON.stringify({ above, below }), 'application/json'),
  enchantSim: (group: string, mode: string) =>
    call<EnchantResult>('POST', '/api/sim/enchant', JSON.stringify({ group, mode }), 'application/json'),
  craftSim: (q: string, problems: boolean, sort: string) =>
    call<CraftResult>('POST', '/api/sim/craft', JSON.stringify({ q, problems, sort, limit: 300 }), 'application/json'),
  calendarSim: (days: number) => call<CalendarResult>('POST', '/api/sim/calendar', JSON.stringify({ days }), 'application/json'),
  dropSim: (body: DropSimReq) => call<DropSimResult>('POST', '/api/sim/drop', JSON.stringify(body), 'application/json'),
  htmlFiles: (p: { q?: string; offset: number; limit: number }) =>
    call<{ total: number; all: number; rows: { id: number; path: string }[] }>('GET', `/api/html/files?${q(p)}`),
  htmlFile: (p: { path?: string; id?: number }) => call<HtmlFile>('GET', `/api/html/file?${q(p)}`),
  htmlLint: (path: string, text: string) => call<HtmlLint>('POST', '/api/html/lint', JSON.stringify({ path, text }), 'application/json'),
  htmlSave: (path: string, text: string, hash: string) =>
    call<HtmlSaved>('POST', `/api/html/save?${q({ path })}`, JSON.stringify({ text, hash }), 'application/json'),
  htmlCheck: () => call<HtmlCheckSummary>('GET', '/api/check/html'),
  htmlCheckList: (code: string) =>
    call<{ code: string; hint: string; total: number; rows: { path: string; line: number; text: string }[] }>('GET', `/api/check/html?${q({ code, limit: 1000 })}`),
  skills: (p: { q?: string; kind?: string; issues?: string; offset: number; limit: number }) =>
    call<{ total: number; all: number; rows: SkillBrief[] }>('GET', `/api/skills?${q(p)}`),
  skillXml: (id: number) => call<SkillXml>('GET', `/api/skills/xml?${q({ id })}`),
  skillUpdate: (id: number, body: { tables?: Record<string, string[]>; props?: Record<string, string>; levels?: number }) =>
    call<{ id: number; history: HistoryEntry; next: string[] }>('POST', `/api/skills/update?${q({ id })}`, JSON.stringify(body), 'application/json'),
  skillBatch: (body: { table: string; op: 'scale' | 'add' | 'set'; value: number; from?: number; to?: number; select: { ids?: number[]; q?: string; all?: boolean }; apply?: boolean }) =>
    call<SkillBatchResult>('POST', '/api/skills/batch', JSON.stringify(body), 'application/json'),
  skillCopy: (id: number, newId: number, name: string) =>
    call<{ id: number; file: string; history: HistoryEntry; next: string[] }>('POST', `/api/skills/copy?${q({ id })}`, JSON.stringify({ newId, name }), 'application/json'),
  skillFreeId: (from: number) => call<{ id: number }>('GET', `/api/skills/freeid?${q({ from })}`),
  npcCopy: (id: number, body: { newId: number; name: string; title: string; html: boolean; lists: boolean; teleports: boolean; apply: boolean }) =>
    call<NpcCopyResult>('POST', `/api/npcs/copy?${q({ id })}`, JSON.stringify(body), 'application/json'),
  npcFreeId: (from: number) => call<{ id: number }>('GET', `/api/npcs/freeid?${q({ from })}`),
  armorSets: (q: string, problems: boolean) =>
    call<{ total: number; withErrors: number; withWarnings: number; rows: ArmorSetRow[] }>('POST', '/api/armorsets', JSON.stringify({ q, problems }), 'application/json'),
  armorSet: (file: string, ord: number) => call<ArmorSetFull>('GET', `/api/armorsets/get?${q({ file, ord })}`),
  armorSetUpdate: (file: string, ord: number, body: ArmorSetBody) =>
    call<ArmorSaved>('POST', `/api/armorsets/update?${q({ file, ord })}`, JSON.stringify(body), 'application/json'),
  armorSetCreate: (body: ArmorSetBody) => call<ArmorSaved>('POST', '/api/armorsets/create', JSON.stringify(body), 'application/json'),
  armorSetDelete: (file: string, ord: number, chest: number) => call<ArmorSaved>('POST', `/api/armorsets/delete?${q({ file, ord, chest })}`),
  recipes: (body: { q: string; problems: boolean; type: string }) => call<RecipeList>('POST', '/api/recipes', JSON.stringify(body), 'application/json'),
  mapRegions: () => call<MapRegions>('GET', '/api/map/regions'),
  mapLayers: () => call<MapLayers>('GET', '/api/map/layers'),
  mapBosses: () => call<MapBosses>('GET', '/api/map/bosses'),
  mapZones: () => call<MapZones>('GET', '/api/map/zones'),
  mapMovePoint: (body: MapPointRef & { x: number; y: number; z: number }) =>
    call<MapEditResult>('POST', '/api/map/point/move', JSON.stringify(body), 'application/json'),
  mapDeletePoint: (body: MapPointRef) => call<MapEditResult>('POST', '/api/map/point/delete', JSON.stringify(body), 'application/json'),
  mapAddPoint: (body: { id: number; x: number; y: number; z: number; respawn: number }) =>
    call<MapEditResult>('POST', '/api/map/point/add', JSON.stringify(body), 'application/json'),
  mapSaveTerritory: (body: { file: string; ord: number; pts0: number[]; pts: number[] }) =>
    call<MapEditResult>('POST', '/api/map/territory', JSON.stringify(body), 'application/json'),
  classes: () => call<ClassList>('GET', '/api/classes'),
  classCard: (id: number) => call<ClassCard>('GET', `/api/classes/card?${q({ id })}`),
  classEquipment: (id: number, body: { rev: string; items: { id: number; count: number; equipped: boolean }[] }) =>
    call<{ history: HistoryEntry; next: string[] }>('POST', `/api/classes/equipment?${q({ id })}`, JSON.stringify(body), 'application/json'),
  classTreeSkill: (id: number, body: ClassTreeBody) =>
    call<{ history: HistoryEntry; next: string[] }>('POST', `/api/classes/tree?${q({ id })}`, JSON.stringify(body), 'application/json'),
  classPoints: (id: number, body: { rev: string; points: ClassPoint[] }) =>
    call<{ history: HistoryEntry; next: string[] }>('POST', `/api/classes/points?${q({ id })}`, JSON.stringify(body), 'application/json'),
  recipe: (ord: number) => call<RecipeFull>('GET', `/api/recipes/get?${q({ ord })}`),
  recipeFreeId: () => call<{ id: number }>('GET', '/api/recipes/freeid'),
  recipeUpdate: (ord: number, body: RecipeBody) => call<RecipeSaved>('POST', `/api/recipes/update?${q({ ord })}`, JSON.stringify(body), 'application/json'),
  recipeCreate: (body: RecipeBody) => call<RecipeSaved>('POST', '/api/recipes/create', JSON.stringify(body), 'application/json'),
  recipeDelete: (ord: number, id: number) => call<RecipeSaved>('POST', `/api/recipes/delete?${q({ ord, id })}`),
  recipeToClient: (ord: number, id: number) =>
    call<{ added: boolean; row: number; history: HistoryEntry; next: string[] }>('POST', `/api/recipes/client?${q({ ord, id })}`),
  skillCard: (id: number, level: number) => call<SkillCard>('GET', `/api/skills/card?${q({ id, level })}`),
  aiStatus: () => call<AiStatus>('GET', '/api/ai/status'),
  aiStart: () => call<AiStatus>('POST', '/api/ai/start'),
  aiSettings: (body: { model?: string; ctx?: number }) => call<AiStatus>('POST', '/api/ai/settings', JSON.stringify(body), 'application/json'),
  aiUnload: () => call<AiStatus>('POST', '/api/ai/unload'),
  aiAsk: (messages: { role: 'user' | 'assistant'; text: string }[]) => call<AiJob>('POST', '/api/ai/ask', JSON.stringify({ messages }), 'application/json'),
  aiJob: (id: number) => call<AiJob>('GET', `/api/ai/job?${q({ id })}`),
  aiStop: () => call<AiJob>('POST', '/api/ai/stop'),
  aiApply: (id: string) => call<{ title: string; history: number[] }>('POST', '/api/ai/apply', JSON.stringify({ id }), 'application/json'),
  history: () => call<HistoryEntry[]>('GET', '/api/history'),
  undo: (id: number) => call<HistoryEntry>('POST', `/api/history/undo?${q({ id })}`),
}

export type Mode = 'rgba' | 'rgb' | 'alpha'

export const thumbUrl = (pkg: string, name: string, v: number) => `/api/tex/thumb?${q({ pkg, name, v })}`

export const imageUrl = (pkg: string, name: string, v: number, mip = 0, mode: Mode = 'rgba') =>
  `/api/tex/image?${q({ pkg, name, v, mip, mode })}`

export const shortName = (full: string) => full.slice(full.lastIndexOf('.') + 1)

export const groupOf = (full: string) => {
  const parts = full.split('.')
  return parts.length > 2 ? parts.slice(1, -1).join('.') : ''
}

export const fmtBytes = (n: number) =>
  n < 1024 ? tr('{0} Б', n) : n < 1048576 ? tr('{0} КБ', (n / 1024).toFixed(0)) : tr('{0} МБ', (n / 1048576).toFixed(1))
