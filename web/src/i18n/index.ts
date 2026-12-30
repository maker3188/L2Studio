// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { createElement, Fragment, isValidElement, type ReactNode } from 'react'

/**
 * Interface languages. The source language is Russian: the Russian text is the key, en.json / pt-BR.json hold translations.
 * The service puts the chosen language into <html lang="…">; it is read once, changing it reloads the window.
 */
export const LANGS = [
  { id: 'ru', name: 'Русский', locale: 'ru-RU' },
  { id: 'en', name: 'English', locale: 'en-US' },
  { id: 'pt-BR', name: 'Português (Brasil)', locale: 'pt-BR' },
] as const
export type Lang = (typeof LANGS)[number]['id']

const current = LANGS.find((l) => l.id === document.documentElement.lang) ?? LANGS[0]
export const LANG: Lang = current.id
/** For dates and numbers. */
export const LOCALE: string = current.locale

let dict: Record<string, string> = {}

/** Must finish before any other module of the interface is imported: many texts are module constants. */
export async function loadLanguage(): Promise<void> {
  if (LANG === 'en') dict = (await import('./en.json')).default
  else if (LANG === 'pt-BR') dict = (await import('./pt-BR.json')).default
}

/** Text with {0}, {1}… filled in. */
export function tr(text: string, ...args: unknown[]): string {
  const s = dict[text] ?? text
  return args.length ? s.replace(/\{(\d+)\}/g, (m, i) => (Number(i) < args.length ? String(args[Number(i)]) : m)) : s
}

/** The same for JSX: arguments may be elements; null, undefined and booleans render nothing. */
export function trx(text: string, ...args: ReactNode[]): ReactNode {
  const parts = (dict[text] ?? text).split(/\{(\d+)\}/).map((p, i) => (i % 2 ? args[Number(p)] : p))
  if (parts.some((p) => isValidElement(p) || Array.isArray(p))) return createElement(Fragment, null, ...parts)
  return parts.map((p) => (p == null || typeof p === 'boolean' ? '' : String(p))).join('')
}
