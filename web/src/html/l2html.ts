// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
/**
 * L2 client HTML -> browser HTML for the preview. The client engine is a small HTML 3.2 renderer:
 * table/tr/td/font/a/center/br/br1/img plus its own button, edit, combobox, multiedit.
 * Colours and fonts of the dialog window are approximate (we do not have the client's skin rules);
 * layout, images from client textures and button sizes follow the source.
 */

const ATTR = /([a-zA-Z_]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>"']+))/g
const TAG = /<(\/?)([a-zA-Z][a-zA-Z0-9]*)([^>]*)>/g

export function parseAttrs(s: string): Record<string, string> {
  const out: Record<string, string> = {}
  ATTR.lastIndex = 0
  let m: RegExpExecArray | null
  while ((m = ATTR.exec(s))) {
    const k = m[1]?.toLowerCase()
    if (k && !(k in out)) out[k] = m[2] ?? m[3] ?? m[4] ?? ''
  }
  return out
}

const esc = (s: string) => s.replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;')

const texUrl = (ref: string) => `${location.origin}/api/tex/ref-image?ref=${encodeURIComponent(ref.trim())}`

/** hs12 -> 14px, hs15 -> 18px; other fonts by their name. */
function fontPx(name: string): string | null {
  const m = /^hs(\d+)$/i.exec(name)
  if (m) return `${Math.round(Number(m[1]) * 1.2)}px`
  if (/large/i.test(name)) return '16px'
  if (/small/i.test(name)) return '11px'
  return null
}

const STYLE = `
html{color-scheme:dark;scrollbar-width:thin;scrollbar-color:#4a4a58 transparent}
html,body{margin:0}
body{font:12px/1.35 Tahoma,Verdana,sans-serif;color:#d9ceb2;background:#0f0f14;padding:6px}
a{color:#e6b84f;text-decoration:none;cursor:pointer}a:hover{text-decoration:underline;color:#ffd978}
table{border-collapse:separate}
.l2b{display:inline-block;box-sizing:border-box;text-align:center;color:#e8dcc0;cursor:pointer;background:var(--f) 0 0/100% 100% no-repeat;vertical-align:middle;overflow:hidden;white-space:nowrap}
.l2b:active{background-image:var(--b)}
.l2b.nobg{background-color:#2a2a33;border:1px solid #4a4a56}
.l2img.missing{outline:1px dashed #d33;background:#300}
.bad{outline:1px dashed #d33}
input.l2e,textarea.l2e,select.l2e{background:#17171d;color:#e8dcc0;border:1px solid #4a4a56;font:12px Tahoma,sans-serif}
.br1{height:7px}
`

export interface PreviewOptions {
  width: number
  /** Fit-to-pane zoom, 0..1 */
  zoom?: number
}

/** Returns the full srcdoc. Bypass elements get data-i = their order in the document (same order as the linter's links). */
export function toPreview(src: string, opt: PreviewOptions): string {
  let i = 0
  const noComments = src.replace(/<!--[\s\S]*?-->/g, '').replace(/<script[\s\S]*?<\/script>/gi, '')
  const body = noComments.replace(TAG, (full, closing: string, rawName: string, rest: string) => {
    const name = rawName.toLowerCase()
    if (closing) return name === 'br1' || name === 'button' || name === 'edit' || name === 'combobox' || name === 'multiedit' ? '' : full
    const at = parseAttrs(rest)
    const byp = at.action && /^\s*bypass/i.test(at.action) ? ` data-i="${i++}" data-bypass="${esc(at.action)}" title="${esc(at.action)}"` : ''
    switch (name) {
      case 'br1':
        return '<div class="br1"></div>'
      case 'img': {
        const src2 = at.src && !at.src.includes('%') ? texUrl(at.src) : ''
        const w = at.width ? ` width="${esc(at.width)}"` : ''
        const h = at.height ? ` height="${esc(at.height)}"` : ''
        return `<img class="l2img" src="${src2}"${w}${h} onerror="this.classList.add('missing')">`
      }
      case 'button': {
        const w = at.width ? `width:${Number(at.width) || 0}px;` : ''
        const h = at.height ? `height:${Number(at.height) || 0}px;line-height:${(Number(at.height) || 0) - 2}px;` : ''
        const f = at.fore ? `--f:url(${texUrl(at.fore)});` : ''
        const b = at.back ? `--b:url(${texUrl(at.back)});` : ''
        return `<span class="l2b${at.fore ? '' : ' nobg'}" style="${w}${h}${f}${b}"${byp}>${esc(at.value ?? '')}</span>`
      }
      case 'edit':
        return `<input class="l2e" placeholder="${esc(at.var ?? '')}" style="width:${Number(at.width) || 100}px">`
      case 'multiedit':
        return `<textarea class="l2e" placeholder="${esc(at.var ?? '')}" style="width:${Number(at.width) || 100}px;height:${Number(at.height) || 40}px"></textarea>`
      case 'combobox':
        return `<select class="l2e" style="width:${Number(at.width) || 100}px">${(at.list ?? '')
          .split(';')
          .map((o) => `<option>${esc(o)}</option>`)
          .join('')}</select>`
      case 'a':
        return `<a${byp || ' href="#"'}>`
      case 'font': {
        const px = at.name ? fontPx(at.name) : null
        const color = at.color ? ` color="${esc(at.color)}"` : ''
        return `<font${color}${px ? ` style="font-size:${px}"` : ''}>`
      }
      case 'html':
      case 'head':
      case 'title':
        return full
      default:
        return full
    }
  })
  const script = `
document.addEventListener('click',function(e){var t=e.target.closest('[data-bypass]');e.preventDefault();
if(t)parent.postMessage({l2bypass:t.getAttribute('data-bypass'),i:Number(t.getAttribute('data-i'))},'*')})`
  // no doctype on purpose: quirks mode is closest to the old client renderer
  return `<meta charset="utf-8"><style>${STYLE}</style><body><div style="width:${opt.width}px;zoom:${opt.zoom ?? 1}">${body}</div><script>${script}<\/script>`
}
