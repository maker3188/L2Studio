// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import type { ReactNode } from 'react'
import { Check, Copy, ExternalLink, Loader2, Play } from 'lucide-react'
import type { AiStatus } from '../api'
import { Badge, Button, useToast } from '../ui'
import { tr } from '../i18n'

/** Sizes are from the Ollama library; `ram` is a rough need of free memory (with the video memory). */
const MODELS = [
  { name: 'llama3.1:8b', gb: '4.9', ram: 6, about: tr('Золотая середина. На ней студия проверена.'), tested: true },
  { name: 'granite4:micro', gb: '2.1', ram: 4, about: tr('Для слабого ПК: быстрее, но отвечает проще.'), tested: false },
  { name: 'gpt-oss:20b', gb: '14', ram: 16, about: tr('Для мощного ПК: лучше понимает сложные вопросы.'), tested: false },
]
const base = (n: string) => n.split('-')[0]

function Step({ n, done, now, title, children }: { n: number; done: boolean; now: boolean; title: string; children: ReactNode }) {
  return (
    <li className={`flex gap-4 rounded-lg p-4 ring-1 ${now ? 'bg-ink-850 ring-gold-600' : 'bg-ink-900 ring-ink-700'}`}>
      <span className={`grid size-7 shrink-0 place-items-center rounded-full text-[13px] font-semibold ${done ? 'bg-emerald-500/15 text-emerald-300' : now ? 'bg-gold-600 text-ink-950' : 'bg-ink-700 text-ink-300'}`}>{done ? <Check size={15} /> : n}</span>
      <div className="min-w-0 flex-1">
        <h3 className="text-[14px] font-semibold text-ink-100">{title}</h3>
        <div className="mt-1 text-[12.5px] leading-relaxed text-ink-300">{children}</div>
      </div>
    </li>
  )
}

const link = 'inline-flex h-8 items-center gap-1.5 rounded-md bg-ink-700 px-3 text-[12.5px] font-medium text-ink-100 hover:bg-ink-600'

/** How to get the assistant running: shown until it works, later from the button of the section. */
export function AiSetup({ st, starting, onStart }: { st: AiStatus; starting: boolean; onStart: () => void }) {
  const toast = useToast()
  const step = !st.installed ? 1 : !st.running ? 2 : st.models.length === 0 ? 3 : 0
  const copy = (t: string) => void navigator.clipboard.writeText(t).then(() => toast('ok', tr('Скопировано: {0}', t)))
  return (
    <div className="mx-auto max-w-3xl px-6 py-8">
      <h2 className="text-lg font-semibold text-ink-100">{step ? tr('Подключите помощника за три шага') : tr('Модели и подключение')}</h2>
      <p className="mt-1.5 text-[13px] leading-relaxed text-ink-300">
        {tr('Помощник работает на вашем ПК через бесплатную программу Ollama. Интернет нужен один раз, чтобы её скачать. Вопросы и файлы сервера никуда не отправляются.')}
      </p>
      <ol className="mt-5 space-y-3">
        <Step n={1} done={st.installed} now={step === 1} title={tr('Установите Ollama')}>
          <p>{tr('Скачайте установщик для Windows и запустите. Регистрация не нужна.')}</p>
          <a className={`${link} mt-2.5`} href="https://ollama.com/download/windows" target="_blank" rel="noreferrer" title={tr('Откроется официальный сайт Ollama')}>
            <ExternalLink size={13} /> ollama.com/download
          </a>
        </Step>
        <Step n={2} done={st.running} now={step === 2} title={tr('Запустите её')}>
          <p>{st.running ? tr('Работает, версия {0}.', st.version ?? '') : tr('После установки Ollama обычно запускается сама. Если нет — запустите отсюда.')}</p>
          {!st.running && st.installed && (
            <div className="mt-2.5">
              <Button title={tr('Запустить Ollama на этом компьютере. Интернет не нужен')} variant="primary" disabled={starting} onClick={onStart}>
                {starting ? <Loader2 size={14} className="animate-spin" /> : <Play size={14} />} {tr('Запустить Ollama')}
              </Button>
            </div>
          )}
        </Step>
        <Step n={3} done={st.models.length > 0} now={step === 3} title={tr('Скачайте модель')}>
          <p>{tr('Модель — это «мозг» помощника. Выберите одну, скопируйте команду, вставьте её в «Терминал» Windows и нажмите Enter. Когда загрузка закончится, студия заметит это сама.')}</p>
          <div className="mt-3 space-y-2">
            {MODELS.map((m) => {
              const cmd = `ollama pull ${m.name}`
              const has = st.models.some((x) => x.name === m.name || base(x.name) === m.name)
              return (
                <div key={m.name} className="rounded-md bg-ink-800 p-3 ring-1 ring-ink-600">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-[13px] font-semibold text-ink-100">{m.name}</span>
                    {has ? <Badge tone="green">{tr('установлена')}</Badge> : m.tested ? <Badge tone="gold">{tr('советуем')}</Badge> : <Badge>{tr('со студией не проверялась')}</Badge>}
                    <span className="ml-auto text-[12px] text-ink-300">{tr('загрузка {0} ГБ · нужно около {1} ГБ свободной памяти', m.gb, m.ram)}</span>
                  </div>
                  <div className="mt-1">{m.about}</div>
                  {!has && (
                    <button onClick={() => copy(cmd)} title={tr('Скопировать команду')} className="mt-2 flex w-full items-center gap-2 rounded bg-ink-950 px-2.5 py-1.5 text-left font-mono text-[12.5px] text-gold-300 ring-1 ring-ink-700 hover:ring-gold-600">
                      <span className="flex-1">{cmd}</span>
                      <Copy size={13} className="text-ink-300" />
                    </button>
                  )}
                </div>
              )
            })}
          </div>
          <p className="mt-3">
            {tr('Подойдёт и другая модель, если в библиотеке у неё есть пометка tools: без неё помощник не увидит ваш сервер.')}{' '}
            <a className="text-gold-300 hover:underline" href="https://ollama.com/search?c=tools" target="_blank" rel="noreferrer" title={tr('Откроется официальный сайт Ollama')}>
              {tr('Все модели с tools')}
            </a>
          </p>
          <p className="mt-1.5">{tr('Удалить ненужную модель: {0}', 'ollama rm <…>')}</p>
        </Step>
      </ol>
    </div>
  )
}
