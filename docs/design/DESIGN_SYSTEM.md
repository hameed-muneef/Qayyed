# QAYYID visual identity and design system (draft v0.1)

Status: **design proposal with HTML/CSS mockups rendered in Chromium and inspected by me.** They are pictures of intent, **not Compose output**. Real-device rendering of Arabic text, fonts, RTL mirroring and dark theme has **not** been verified. Arabic copy is draft (OD-21). All sample data is fictional.

Images: [design system sheet](mockups/00-design-system.png) and screen sheets `01` to `08` in [mockups/](mockups/). Regenerate with `mockups/src` (needs `@fontsource/ibm-plex-sans-arabic` and Playwright; see header of `shoot.mjs`).

## 1. Identity
Idea: **a trustworthy notebook**. Mark: a notebook page with a teal check and a rust underline (= what is settled, what is owed), in a navy rounded tile. Name set in Arabic calligraphic-neutral type with tashkeel (قَيِّد). Tagline under the logo on splash only. This identity does not reuse the legacy palette emphasis (bright emerald/red on slate, Cairo font, hero gradients on every screen): the new direction is calmer, flatter, with colour carrying meaning only.

## 2. Colour
Light and dark are two complete token sets (never mixed). Contrast ratios below were **computed** (WCAG formula) for the exact pairs.
| Role | Light | Dark | Contrast (light / dark) |
|---|---|---|---|
| Primary navy / accent | `#0B2A4A` | `#8DB8EC` | white on navy 14.54 / dark accent on surface 7.86 |
| Incoming, owed to me, payment received (teal) | `#0E6B61` on `#E3F3F0` | `#4FD1BF` on `#0F3A37` | 6.37 on white, 5.57 on tint / 8.64 |
| Outgoing, I owe, payment made (rust) | `#A8431F` on `#FBEAE4` | `#F4A28C` on `#3A1D14` | 6.02 on white, 5.16 on tint / 8.01 |
| Warning (amber) | `#7A5200` on `#FFF3D6` | `#F2C66D` on `#3A2C0B` | 6.28 / 10.08 |
| Error | `#B3261E` | (use rust family + icon) | 6.54 on white |
| Background / surface / border | `#F6F7F9` / `#FFFFFF` / `#E1E5EB` | `#0B1620` / `#122230` / `#243A4E` | |
| Text / secondary text | `#14202E` / `#4B5A6B` | `#E8EEF4` / `#A9B8C7` | 15.36, 7.06 / 15.63, 7.99 |
| Button text on teal / rust | white 6.37 / white 6.02 | `#06231F` 8.84 / `#2A0E06` 8.93 | all >= 4.5 |
All checked pairs meet WCAG AA for normal text. **Semantic rules:** teal = money in or due to me; rust = money out or due from me; recorded debts are neutral navy (a debt is not cash movement); amber = needs attention (overdue); colour is never the only signal: every state also has an icon, a sign (+/−) and a word.

## 3. Typography
Font: **IBM Plex Sans Arabic** (SIL OFL, free to embed), weights 400/600/700, bundled in the app (works offline; no font download). Not verified: shaping of diacritics and tabular figures on target devices; fall back to the platform Arabic font (Noto Sans Arabic).
Scale (sp): Display 32/40 · Number-large 28/36 · Title 24/32 · Section 20/28 · Body 16/24 · Label 14/20 semibold · Caption 12/16 (secondary info only). Numbers use Latin digits, tabular, wrapped in an LTR isolate so `1,250,000` and `+967 771 234 567` never reorder inside Arabic text (OD-19). Font scale up to 200 percent must not clip: layouts wrap and scroll.

## 4. Layout, shape, elevation
4 dp grid (4, 8, 12, 16, 24, 32); 16 dp screen margins; one column; bottom-anchored primary actions (one-hand use); touch targets >= 48 dp (primary buttons 56 dp); radii: card 16, button/field 14, chip full, bottom sheet 24; elevation only for floating things (FAB, sheets, dialogs), everything else uses 1 dp borders so low-end GPUs and dark theme stay clean. Motion: only short fades/slides (<= 200 ms) and a check animation on save; reduced-motion respected.

## 5. Components (Compose, Material 3 as base with our tokens)
Buttons: primary (navy), positive (teal), destructive-ish (rust, used only for cancel/reverse), outlined; 56 dp and 48 dp. Text field 56 dp with label above and visible helper/error text. Amount field: custom numeric pad (large, LTR digits, no system keyboard) with currency chips. Chips: filter and status. Cards: 16 dp radius, 1 dp border. Party row, transaction row (40 dp icon tile, title, subtitle with date and type word, signed amount), summary card (side accent bar, currencies stacked, never summed), bottom navigation (5 items, pill indicator), top bar (navy, title right, back chevron pointing right in RTL), bottom sheet, dialog, snackbar-style undo with countdown, empty state (illustration + one sentence + one action), loading skeleton, error state (icon + what happened + what is safe + next action), confirmation sheet (check, new balance, undo, share).

## 6. Icon system
Outline, 24 dp, 2 dp stroke, rounded joins. Mirror directional icons in RTL (back, forward, undo); do not mirror brand, phone, search, check, clock. Implementation: Material Symbols Rounded subset (Apache 2.0) or a custom vector set; the mockup icons are interim drawings. Transaction icons: up-right arrow = debt recorded or money out, down-left arrow = money in (paired with colour and word).

## 7. Copy rules (OD-21: native review required)
Plain words, no accounting jargon in UI: "دين عنده" / "ما تم دفعه" (customer), "دين له عندي" / "ما دفعته له" (supplier), not "قيد مدين/دائن"; "تصحيح" with an explanation instead of "reversal"; every destructive action explains what stays; never blame the user. Customer side: "لك عند العملاء", "الدين باقي عنده". Supplier side: "عليك للموردين", "الدين باقي له عندي" (owner wording, Telegram 32999100). Dialect: MSA-leaning, understood in Yemen, Egypt and the Gulf; terms to be tested with real merchants.

## 8. Accessibility checklist (to verify on device)
RTL mirrored layouts; TalkBack labels in Arabic for every icon-only control and amounts must be read naturally by TalkBack (to verify; add a spoken-form `contentDescription` if it reads digit by digit); focus order follows RTL reading order; min contrast AA both themes; 200 percent font scale; no information by colour alone; haptic and visual confirmation on save; works with one hand (primary action in the lower half).

## 9. Themes
Follow system by default with manual override (OD-33). Dark theme is a full token set (see sheet `07`). The splash/first-launch navy gradient is the only decorative surface.
