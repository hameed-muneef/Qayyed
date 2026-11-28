import { fmt, fmtDate, cur } from './format'
import { withRunning, balancesByCurrency } from './balance'
const esc = (s) => String(s ?? '').replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]))
// Builds a standalone RTL HTML statement. Opened in a new window and printed / saved as PDF,
// which is shareable on WhatsApp and printable (A4 or 58/80mm thermal via the system print dialog).
export function statementHtml({ shop, party, txs, thermal = false }) {
  const rows = withRunning(txs)
  const bal = balancesByCurrency(txs)
  const logo = shop.logo ? `<img src="${shop.logo}" style="height:56px;border-radius:8px"/>` :
    `<div style="width:56px;height:56px;border-radius:12px;background:#0F172A;color:#10B981;font-size:30px;display:flex;align-items:center;justify-content:center">${esc(shop.name?.[0] || 'ق')}</div>`
  return `<!doctype html><html lang="ar" dir="rtl"><head><meta charset="utf-8"><title>كشف حساب - ${esc(party.name)}</title>
<style>@page{size:${thermal ? '80mm auto' : 'A4'};margin:${thermal ? '4mm' : '14mm'}}
body{font-family:Cairo,Tahoma,sans-serif;color:#0F172A;font-size:${thermal ? 11 : 13}px}
.h{display:flex;justify-content:space-between;align-items:center;border-bottom:3px solid #0F172A;padding-bottom:10px;margin-bottom:12px}
table{width:100%;border-collapse:collapse}th{background:#0F172A;color:#fff;padding:6px;text-align:right}
td{padding:6px;border-bottom:1px solid #e2e8f0}.n{direction:ltr;unicode-bidi:isolate;display:inline-block}
.g{color:#047857}.r{color:#DC2626}.f{margin-top:14px;text-align:center;color:#64748b;font-size:11px}</style></head><body>
<div class="h"><div style="display:flex;gap:10px;align-items:center">${logo}<div><b style="font-size:18px">${esc(shop.name)}</b><br>كشف حساب عبر تطبيق قَيِّد</div></div>
<div>التاريخ: <span class="n">${fmtDate(new Date())}</span></div></div>
<p><b>العميل:</b> ${esc(party.name)} ${party.phone ? `&nbsp; <span class="n">${esc(party.phone)}</span>` : ''}</p>
<table><thead><tr><th>التاريخ</th><th>البيان</th><th>عليه</th><th>له</th><th>الرصيد</th></tr></thead><tbody>
${rows.map(t => `<tr><td><span class="n">${fmtDate(t.txDate)}</span></td><td>${esc(t.description)}</td>
<td class="r">${t.direction === 'gave' ? `<span class="n">${fmt(t.amount)}</span> ${esc(t.currency)}` : ''}</td>
<td class="g">${t.direction === 'took' ? `<span class="n">${fmt(t.amount)}</span> ${esc(t.currency)}` : ''}</td>
<td><span class="n">${fmt(t.running)}</span> ${esc(t.currency)} ${t.running > 0 ? '(عليه)' : t.running < 0 ? '(له)' : ''}</td></tr>`).join('')}
</tbody></table>
<h3>الرصيد الحالي</h3>${Object.entries(bal).map(([c, v]) => `<div class="${v > 0 ? 'r' : 'g'}"><b class="n">${fmt(v)}</b> ${cur(c)} ${v > 0 ? 'مستحق للمحل' : v < 0 ? 'مستحق للعميل' : 'مسدد'}</div>`).join('')}
<div class="f">حسابك محفوظ، وحقك مضمون — قَيِّد</div>
<script>window.onload=()=>setTimeout(()=>window.print(),300)</script></body></html>`
}
export function openStatement(args) {
  const w = window.open('', '_blank')
  if (!w) return alert('اسمح بالنوافذ المنبثقة لعرض الكشف')
  w.document.write(statementHtml(args)); w.document.close()
}
