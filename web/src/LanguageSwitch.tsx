// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useState } from 'react'
import { Globe, Loader2 } from 'lucide-react'
import { api, ApiError } from './api'
import { useToast } from './ui'
import { LANG, LANGS, tr } from './i18n'
import { allowLeave } from './nav/nav'

/** Language of the whole studio. Texts of the service are cached, so it restarts and the window reloads itself. */
export function LanguageSwitch() {
  const toast = useToast()
  const [busy, setBusy] = useState(false)

  const change = async (lang: string) => {
    if (lang === LANG) return
    if (!window.confirm(tr('Сменить язык? Студия перезапустится: несохранённые правки пропадут.'))) return
    setBusy(true)
    try {
      const before = (await api.ping()).pid
      await api.setLanguage(lang)
      for (let i = 0; i < 80; i++) {
        await new Promise((r) => setTimeout(r, 700))
        const p = await api.ping().catch(() => null)
        if (p && p.pid !== before) {
          allowLeave()
          window.location.reload()
          return
        }
      }
      toast('err', tr('Студия не перезапустилась за минуту — запустите её ярлыком'))
    } catch (e) {
      toast('err', e instanceof ApiError ? e.message : String(e))
    }
    setBusy(false)
  }

  return (
    <label className="flex items-center gap-1" title={tr('Язык')}>
      {busy ? <Loader2 size={12} className="animate-spin" /> : <Globe size={12} />}
      <select
        aria-label={tr('Язык')}
        className="cursor-pointer bg-ink-900 text-[11px] text-ink-300 outline-none hover:text-gold-300"
        value={LANG}
        disabled={busy}
        onChange={(e) => void change(e.target.value)}
      >
        {LANGS.map((l) => (
          <option key={l.id} value={l.id}>
            {l.name}
          </option>
        ))}
      </select>
    </label>
  )
}
