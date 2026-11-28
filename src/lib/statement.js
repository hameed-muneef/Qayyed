import { fmt, fmtDate, cur } from './format'
import { withRunning, balancesByCurrency } from './balance'
const esc = (s) => String(s ?? '').replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]))
const css = (thermal) => `.st{font-family:Cairo,Tahoma,sans-serif;color:#0F172A;font-size:${thermal ? 11 : 13}px;direction:rtl;background:#fff}
.st .h{display:flex;justify-content:space-between;align-items:center;background:linear-gradient(135deg,#0F172A,#1E3A8A);color:#fff;border-bottom:4px solid #10B981;padding:14px 16px;margin:-4px -4px 14px;border-radius:12px}
.st table{width:100%;border-collapse:collapse}.st th{background:#0F172A;color:#fff;padding:6px;text-align:right}
.st td{padding:7px 6px;border-bottom:1px solid #e2e8f0}.st tbody tr:nth-child(even) td{background:#F8FAFC}.st .bx{margin-top:14px;padding:12px 16px;border-radius:12px;background:#F1F5F9;border-right:5px solid #10B981}.st h3{margin:16px 0 6px;font-size:14px;color:#1E3A8A}.st .n{direction:ltr;unicode-bidi:isolate;display:inline-block}
.st .g{color:#047857}.st .r{color:#B91C1C}.st .f{margin-top:14px;text-align:center;color:#64748b;font-size:11px}`
export function statementBody({ shop, party, txs, thermal = false }) {
  const rows = withRunning(txs), bal = balancesByCurrency(txs)
  const logo = shop.logo ? `<img src="${shop.logo}" style="height:56px;border-radius:8px"/>` :
    `<div style="width:56px;height:56px;border-radius:12px;background:#10B981;color:#0F172A;font-size:30px;font-weight:700;display:flex;align-items:center;justify-content:center">${esc(shop.name?.[0] || 'ق')}</div>`
  return `<style>${css(thermal)}</style><div class="st">
<div class="h"><div style="display:flex;gap:10px;align-items:center">${logo}<div><b style="font-size:18px">${esc(shop.name)}</b><br>كشف حساب عبر تطبيق قَيِّد</div></div>
<div>التاريخ: <span class="n">${fmtDate(new Date())}</span></div></div>
<p style="display:flex;gap:14px;align-items:center;margin:0 0 10px"><b>العميل:</b><span>${esc(party.name)}</span>${party.phone ? `<span class="n">${esc(party.phone)}</span>` : ''}</p>
<table><thead><tr><th>التاريخ</th><th>التفاصيل</th><th>عليه</th><th>له</th><th>المتبقي</th></tr></thead><tbody>
${rows.map(t => `<tr><td><span class="n">${fmtDate(t.txDate)}</span></td><td>${esc(t.description)}</td>
<td class="r">${t.direction === 'gave' ? `<span class="n">${fmt(t.amount)}</span> ${esc(t.currency)}` : ''}</td>
<td class="g">${t.direction === 'took' ? `<span class="n">${fmt(t.amount)}</span> ${esc(t.currency)}` : ''}</td>
<td><span class="n">${fmt(t.running)}</span> ${esc(t.currency)} ${t.running > 0 ? '(عليه)' : t.running < 0 ? '(له)' : ''}</td></tr>`).join('')}
</tbody></table>
<h3>المتبقي الآن</h3><div class="bx">${Object.entries(bal).map(([c, v]) => `<div class="${v > 0 ? 'r' : 'g'}"><b class="n">${fmt(v)}</b> ${cur(c)} ${v > 0 ? 'عليه للمحل' : v < 0 ? 'له عند المحل' : 'تم السداد'}</div>`).join('')}</div>
<div class="f">حسابك محفوظ، وحقك مضمون: قَيِّد</div></div>`
}
// Thermal / print path: opens a print window (80mm). 
export function openStatement(args) {
  const w = window.open('', '_blank')
  if (!w) return alert('اسمح بفتح نافذة جديدة لتتم الطباعة')
  w.document.write(`<!doctype html><html lang="ar" dir="rtl"><head><meta charset="utf-8"><title>كشف حساب</title><style>@page{size:${args.thermal ? '80mm auto' : 'A4'};margin:${args.thermal ? '4mm' : '14mm'}}</style></head><body>${statementBody(args)}<script>window.onload=()=>setTimeout(()=>window.print(),300)</script></body></html>`)
  w.document.close()
}
// Real PDF file: render the RTL HTML to canvas (browser does Arabic shaping), paginate into A4, share or download.
export async function makeStatementPdf(args) {
  const [{ default: html2canvas }, { jsPDF }] = await Promise.all([import('html2canvas'), import('jspdf')])
  if (document.fonts?.ready) await document.fonts.ready
  const host = document.createElement('div')
  host.style.cssText = 'position:fixed;left:-10000px;top:0;width:794px;padding:40px;background:#fff'
  host.innerHTML = statementBody({ ...args, thermal: false })
  document.body.appendChild(host)
  try {
    const canvas = await html2canvas(host, { scale: 2, backgroundColor: '#fff' })
    const pdf = new jsPDF({ unit: 'pt', format: 'a4' })
    const pw = pdf.internal.pageSize.getWidth(), ph = pdf.internal.pageSize.getHeight()
    const ratio = pw / canvas.width, pageH = Math.floor(ph / ratio)
    for (let y = 0, i = 0; y < canvas.height; y += pageH, i++) {
      const c = document.createElement('canvas'); c.width = canvas.width; c.height = Math.min(pageH, canvas.height - y)
      c.getContext('2d').drawImage(canvas, 0, y, canvas.width, c.height, 0, 0, canvas.width, c.height)
      if (i) pdf.addPage()
      pdf.addImage(c.toDataURL('image/jpeg', 0.92), 'JPEG', 0, 0, pw, c.height * ratio)
    }
    return pdf.output('blob')
  } finally { host.remove() }
}
export async function shareOrDownloadPdf(args) {
  const blob = await makeStatementPdf(args)
  const file = new File([blob], `كشف-حساب-${args.party.name}.pdf`, { type: 'application/pdf' })
  if (navigator.canShare?.({ files: [file] })) {
    try { await navigator.share({ files: [file], title: 'كشف حساب' }); return 'shared' } catch (e) { if (e.name === 'AbortError') return 'cancelled' }
  }
  const a = document.createElement('a'); a.href = URL.createObjectURL(blob); a.download = file.name; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 3000)
  return 'downloaded'
}
