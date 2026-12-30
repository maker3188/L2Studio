// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
import { useEffect, useRef, useState } from 'react'
import { ArrowRight, Copy, Download, ImageUp, Minus, Plus, RotateCcw, Upload } from 'lucide-react'
import { api, ApiError, groupOf, imageUrl, shortName, type Mode, type Tex } from '../api'
import { Badge, Button, Empty, Seg, formatBadgeTone, useToast } from '../ui'
import { tr, trx } from '../i18n'

const REPLACEABLE = new Set(['DXT1', 'DXT3', 'DXT5', 'RGBA8'])

type Bg = 'checker' | 'dark' | 'light'

export function Inspector(props: {
  pkg: string
  version: number
  tex: Tex | null
  clientRunning: boolean
  onReplaced: (version: number) => void
  onUndo: (id: number) => void
}) {
  const { pkg, version, tex, clientRunning, onReplaced, onUndo } = props
  const toast = useToast()
  const [zoom, setZoom] = useState(0) // 0 = fit
  const [bg, setBg] = useState<Bg>('checker')
  const [mode, setMode] = useState<Mode>('rgba')
  const [mip, setMip] = useState(0)
  const [pending, setPending] = useState<{ file: File; url: string; w: number; h: number } | null>(null)
  const [busy, setBusy] = useState(false)
  const [drag, setDrag] = useState(false)
  const fileInput = useRef<HTMLInputElement>(null)

  useEffect(() => {
    setMip(0)
    setPending((p) => {
      if (p) URL.revokeObjectURL(p.url)
      return null
    })
  }, [tex?.name, pkg])

  if (!tex) {
    return (
      <Empty icon={<ImageUp size={36} />} title={tr('Выберите текстуру')}>
        {trx('Кликните по картинке в сетке или найдите её через {0}. Стрелки на клавиатуре листают сетку.', <b>Ctrl+K</b>)}
      </Empty>
    )
  }

  const canReplace = REPLACEABLE.has(tex.format)
  const mw = Math.max(1, tex.w >> mip)
  const mh = Math.max(1, tex.h >> mip)
  const box = 300
  const fitScale = Math.max(1, Math.min(8, Math.floor(box / Math.max(mw, mh)) || 1))
  const scale = zoom === 0 ? (Math.max(mw, mh) > box ? box / Math.max(mw, mh) : fitScale) : zoom
  const url = imageUrl(pkg, tex.name, version, mip, mode)

  const pickFile = async (file: File | undefined) => {
    if (!file) return
    if (!file.type.startsWith('image/')) {
      toast('err', tr('Нужна картинка: PNG, JPG или BMP'))
      return
    }
    const u = URL.createObjectURL(file)
    const img = new Image()
    img.onload = () => {
      setPending((p) => {
        if (p) URL.revokeObjectURL(p.url)
        return { file, url: u, w: img.naturalWidth, h: img.naturalHeight }
      })
    }
    img.onerror = () => toast('err', tr('Не удалось открыть картинку'))
    img.src = u
  }

  const sameRatio = pending ? Math.abs(pending.w / pending.h - tex.w / tex.h) < 0.01 : true

  const doReplace = async () => {
    if (!pending) return
    setBusy(true)
    try {
      const e = await api.replace(pkg, tex.name, pending.file)
      URL.revokeObjectURL(pending.url)
      setPending(null)
      onReplaced(e.version ?? Date.now())
      toast('ok', tr('Заменено: {0}{1}. Бэкап сделан.', shortName(tex.name), e.scaled ? tr(' (картинка подогнана по размеру)') : ''), {
        label: tr('Отменить'),
        run: () => onUndo(e.id),
      })
    } catch (err) {
      toast('err', err instanceof ApiError ? err.message : String(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="flex h-full flex-col">
      {/* header */}
      <div className="border-b border-ink-700 px-4 py-3">
        <div className="flex items-center gap-2">
          <div className="min-w-0 flex-1 truncate text-[15px] font-semibold text-ink-100" title={tex.name}>
            {shortName(tex.name)}
          </div>
          <Badge tone={formatBadgeTone(tex.format)}>{tex.format}</Badge>
        </div>
        <div className="mt-0.5 truncate font-mono text-[11px] text-ink-400" title={tex.name}>
          {tex.name}
        </div>
      </div>

      {/* preview */}
      <div
        className={`relative flex h-[340px] shrink-0 items-center justify-center overflow-auto ${
          bg === 'checker' ? 'checker' : bg === 'light' ? 'checker-light' : 'bg-ink-950'
        }`}
      >
        <img
          key={url}
          src={url}
          alt={tex.name}
          draggable={false}
          className={scale >= 2 ? 'pixelated' : ''}
          style={{ width: mw * scale, height: mh * scale, maxWidth: 'none' }}
        />
        {scale >= 2 && Math.max(mw, mh) <= 128 && (
          <div
            className="absolute bottom-2 left-2 flex flex-col items-center gap-1 rounded-md bg-ink-950/90 p-2 ring-1 ring-ink-600"
            title={tr('Настоящий размер — так текстура выглядит в игре. Большое превью растянуто в несколько раз, поэтому видны пиксели')}
          >
            <img src={url} alt="" draggable={false} style={{ width: mw, height: mh, maxWidth: 'none' }} />
            <span className="text-[10px] text-ink-300">{tr('в игре · 1:1')}</span>
          </div>
        )}
        {scale >= 2 && (
          <span className="absolute top-2 right-2 rounded bg-ink-950/80 px-1.5 py-0.5 text-[10px] text-ink-300">
            {trx('увеличено {0}×', Number.isInteger(scale) ? scale : scale.toFixed(1))}
          </span>
        )}
      </div>

      {/* view controls */}
      <div className="flex flex-wrap items-center gap-2 border-b border-ink-700 px-3 py-2">
        <div className="flex items-center gap-1">
          <button className="grid size-6 place-items-center rounded text-ink-300 hover:bg-ink-700" title={tr('Уменьшить')} onClick={() => setZoom(Math.max(0, (zoom || Math.round(scale)) - 1))}>
            <Minus size={14} />
          </button>
          <button className="h-6 min-w-12 rounded px-1 text-xs text-ink-200 hover:bg-ink-700" title={tr('Вписать')} onClick={() => setZoom(0)}>
            {zoom === 0 ? tr('вписать') : `${zoom}×`}
          </button>
          <button className="grid size-6 place-items-center rounded text-ink-300 hover:bg-ink-700" title={tr('Увеличить')} onClick={() => setZoom(Math.min(16, (zoom || Math.round(scale)) + 1))}>
            <Plus size={14} />
          </button>
        </div>
        <Seg<Mode>
          value={mode}
          onChange={setMode}
          options={[
            { value: 'rgba', label: 'RGBA' },
            { value: 'rgb', label: 'RGB', title: tr('Без прозрачности') },
            { value: 'alpha', label: 'A', title: tr('Только альфа-канал') },
          ]}
        />
        <Seg<Bg>
          value={bg}
          onChange={setBg}
          options={[
            { value: 'checker', label: '▦', title: tr('Шахматка') },
            { value: 'dark', label: '■', title: tr('Тёмный фон') },
            { value: 'light', label: '□', title: tr('Светлый фон') },
          ]}
        />
      </div>

      <div className="flex-1 overflow-y-auto">
        {/* info */}
        <dl className="grid grid-cols-[90px_1fr] gap-x-3 gap-y-1.5 px-4 py-3 text-xs">
          <dt className="text-ink-400">{tr('Размер')}</dt>
          <dd className="text-ink-100">
            {tex.w} × {tex.h}
          </dd>
          <dt className="text-ink-400">{tr('Формат')}</dt>
          <dd className="text-ink-100">{tex.format}</dd>
          <dt className="text-ink-400">{tr('Mip-уровни')}</dt>
          <dd className="flex flex-wrap gap-1">
            {Array.from({ length: tex.mips }, (_, i) => (
              <button title={tr('Показать уменьшенную копию этого размера')}
                key={i}
                onClick={() => setMip(i)}
                className={`rounded px-1.5 py-px text-[11px] ${mip === i ? 'bg-gold-900 text-gold-300' : 'bg-ink-700 text-ink-300 hover:text-ink-100'}`}
              >
                {Math.max(1, tex.w >> i)}
              </button>
            ))}
          </dd>
          <dt className="text-ink-400">{tr('Группа')}</dt>
          <dd className="truncate text-ink-100">{groupOf(tex.name) || '—'}</dd>
          <dt className="text-ink-400">{tr('Пакет')}</dt>
          <dd className="truncate text-ink-100">{pkg}</dd>
        </dl>

        <div className="flex gap-2 px-4 pb-3">
          <Button
            onClick={() => {
              void navigator.clipboard.writeText(tex.name)
              toast('info', tr('Имя скопировано: {0}', tex.name))
            }}
            title={tr('Для html: src/back/fore')}
          >
            <Copy size={14} />{' '}{tr('Имя')}
          </Button>
          <a href={imageUrl(pkg, tex.name, version, mip, mode)} download={`${shortName(tex.name)}.png`}>
            <Button title={tr('Скачать картинку в PNG')}>
              <Download size={14} /> PNG
            </Button>
          </a>
        </div>

        {/* replace */}
        <div className="border-t border-ink-700 px-4 py-3">
          <div className="mb-2 text-xs font-semibold tracking-wide text-ink-300 uppercase">{tr('Замена')}</div>
          {!canReplace ? (
            <div className="rounded-md bg-ink-800 p-3 text-xs text-ink-400">
              {trx('Формат {0} пока только для просмотра. Заменять можно DXT1, DXT3, DXT5 и RGBA8 — это 98% текстур клиента.', tex.format)}
            </div>
          ) : pending ? (
            <div className="anim-in space-y-3">
              <div className="flex items-center justify-center gap-3">
                <Thumb url={url} label={tr('было')} />
                <ArrowRight size={16} className="text-ink-400" />
                <Thumb url={pending.url} label={tr('станет')} />
              </div>
              <div className="text-center text-xs text-ink-400">
                {pending.w}×{pending.h} → {tex.w}×{tex.h}, {tex.format}
                {pending.w !== tex.w || pending.h !== tex.h ? tr(' · будет подогнана') : ''}
              </div>
              {!sameRatio && (
                <div className="rounded-md bg-red-500/10 p-2 text-xs text-red-300">
                  {trx('Другие пропорции — картинка исказится. Сервис откажет: подгоните её под {0}×{1}.', tex.w, tex.h)}
                </div>
              )}
              {clientRunning && (
                <div className="rounded-md bg-amber-500/10 p-2 text-xs text-amber-300">
                  {tr('Игра запущена — закройте клиент перед заменой.')}
                </div>
              )}
              <div className="flex gap-2">
                <Button title={tr('Записать картинку в пакет клиента. Копия пакета сохранится')} variant="primary" disabled={busy || clientRunning || !sameRatio} onClick={doReplace} className="flex-1 justify-center">
                  <Upload size={14} /> {busy ? tr('Заменяю…') : tr('Заменить')}
                </Button>
                <Button title={tr('Не заменять: убрать выбранный файл')}
                  variant="ghost"
                  onClick={() => {
                    URL.revokeObjectURL(pending.url)
                    setPending(null)
                  }}
                >
                  <RotateCcw size={14} />{' '}{tr('Отмена')}
                </Button>
              </div>
            </div>
          ) : (
            <div
              onDragOver={(e) => {
                e.preventDefault()
                setDrag(true)
              }}
              onDragLeave={() => setDrag(false)}
              onDrop={(e) => {
                e.preventDefault()
                setDrag(false)
                void pickFile(e.dataTransfer.files[0])
              }}
              onClick={() => fileInput.current?.click()}
              className={`cursor-pointer rounded-lg border border-dashed p-5 text-center transition-colors ${
                drag ? 'border-gold-500 bg-gold-900/40' : 'border-ink-500 hover:border-ink-400 hover:bg-ink-800'
              }`}
            >
              <ImageUp size={22} className="mx-auto mb-2 text-ink-400" />
              <div className="text-xs text-ink-200">{tr('Перетащите PNG сюда или кликните')}</div>
              <div className="mt-1 text-[11px] text-ink-400">
                {trx('Лучше {0}×{1}; другой размер с теми же пропорциями подгоню. Сжатие {2} и mip — автоматически, бэкап — тоже.', tex.w, tex.h, tex.format)}
              </div>
              <input
                ref={fileInput}
                type="file"
                accept="image/png,image/jpeg,image/bmp"
                className="hidden"
                onChange={(e) => {
                  void pickFile(e.target.files?.[0])
                  e.target.value = ''
                }}
              />
            </div>
          )}
        </div>
      </div>
    </div>
  )
}

function Thumb({ url, label }: { url: string; label: string }) {
  return (
    <div className="text-center">
      <div className="checker grid size-24 place-items-center overflow-hidden rounded-md ring-1 ring-ink-600">
        <img src={url} alt={label} className="pixelated max-h-24 max-w-24" />
      </div>
      <div className="mt-1 text-[11px] text-ink-400">{label}</div>
    </div>
  )
}
