# User personas

**Status: [ASSUMPTION]** The personas below are working hypotheses derived from the target-user list in the master prompt. They are **not** based on user research. Validating them with 5 to 8 real merchants is a recommended step before final UI sign-off (see roadmap, Stage B).

## P1. Abu Khalid, grocery (baqala) owner, Yemen
Age 45-60. Android phone, mid/low-end, often 2 to 3 GB RAM. Writes debts in a paper notebook. Customers pay weekly or monthly, mixed YER and SAR. Unreliable mobile data and power. Reads Arabic only, uses voice notes, WhatsApp daily. Needs: record in seconds while serving, know who owes, remind without conflict. Fear: losing the notebook or the phone.

## P2. Mohamed, small retail shop, Egypt
Age 28-40. Comfortable with apps. Sells on credit to regulars. Single currency (EGP), occasional USD. Wants statements to send by WhatsApp, and a PDF that looks professional. Needs backups because he changes phones.

## P3. Um Saleh, wholesale/supplier, Saudi Arabia or UAE
Manages many customers (hundreds) and several suppliers. Multi-currency (SAR/AED/USD). Needs search, filters, reports, Excel export for her accountant. Some parties are both customer and supplier.

## P4. Employee-cashier (future, BUSINESS tier)
Not in v1 scope (OD-27). Recorded so the data model does not block it (an `actor` field on audit records).

## Design implications
Large type and tap targets; at most three steps to record; plain words; no mandatory account; works on low-end devices; clear backup habit; no jargon such as "ledger", "allocation", "reversal" in the UI (see DESIGN_SYSTEM copy rules).
