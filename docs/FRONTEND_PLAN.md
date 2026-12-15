# Frontend redesign plan: Global ATM and Dueflow

**Status (15 December 2026): built.** The plan below is kept as it was approved;
[Status](#status-what-was-built) records what differs. It covers both web apps:

- **Global ATM**: `frontend/` in this repository.
- **Dueflow**: `web/` in the separate `cashflow-platform` folder. It also covers the Phase 0
  interview questions, which are in `cashflow-platform/docs/PHASE_0_INTERVIEWS.md`.

The goal is an interface that looks expensive and feels alive: rich depth, deliberate motion and
real 3D on the entry pages. Every screen must still be fast, readable and honest about money.

[DESIGN.md](DESIGN.md) describes the ATM's design as built.

## Status: what was built

Built: the tokens, fonts, motion and component kits; both shells; every ATM and Dueflow screen;
the Dueflow landing page; the interview page; the Vault and Flow scenes with their posters; the
browser, accessibility, motion-off, no-WebGL and screenshot tests; and the size check in CI.
The ATM work is on the `frontend-redesign` branch, the Dueflow work on the `redesign` branch of
`cashflow-platform`.

Where the result differs from the plan:

| Plan | Built |
| --- | --- |
| Font budget 90 KB | 100 KB. The rupee sign needs a third file (14 KB) |
| Quick-action tiles open the ATM payment panel as a sheet | The panel stays on the dashboard, under the tiles |
| History under sticky day headers | Grouped by day, with the day heading each group of rows |
| Old page fades out as the new one rises | The new page rises; there is no exit animation |
| An acknowledged alert folds away | It dims and moves below the unseen ones, so it can still be read |
| Dueflow uses React Router view transitions | A CSS page entrance instead |
| New invoice and onboarding as sliding steps | One page each, with a stepper that shows progress, so nothing is hidden behind "Next" |
| Every new ATM text in all six languages | New navigation and assistant text is. New sentences on the screens themselves are English, like the text around them: translating only the new ones would give half-translated screens |
| Interview page in English and Hindi | English only, like the question file it reads |
| Landing footer links the terms and privacy notice | It says they are being prepared: the drafts are not ready to publish |

Not done yet: checks on real devices (a mid-range Android phone, an iPhone in Safari), the load
speed, layout shift and frame-rate budgets measured by hand, a screen reader pass by a person,
and a printed case file on paper.

## Contents

1. [Where we start](#1-where-we-start)
2. [Goals and guard rails](#2-goals-and-guard-rails)
3. [Design direction](#3-design-direction)
4. [Motion system](#4-motion-system)
5. [3D scenes](#5-3d-scenes)
6. [Global ATM, screen by screen](#6-global-atm-screen-by-screen)
7. [Dueflow, screen by screen](#7-dueflow-screen-by-screen)
8. [The interview page](#8-the-interview-page)
9. [Engineering](#9-engineering)
10. [Testing and acceptance](#10-testing-and-acceptance)
11. [Phases](#11-phases)
12. [Risks](#12-risks)
13. [Decisions needed](#13-decisions-needed)

## 1. Where we start

| | Global ATM | Dueflow |
| --- | --- | --- |
| Stack | React 19, Vite 7, Tailwind 3, framer-motion, lucide icons | React 19, Vite 7, one plain CSS file, no icons |
| Look | Black and zinc with emerald accents. A fixed sidebar and flat cards | Pale grey page, a green header bar, one 760px column of white cards |
| Fonts | Names Inter but never loads it, so the system font shows | System font |
| Motion | A few fades and the sidebar slide | None |
| Depth | Borders only; no light, shadow or layering | Borders only |
| Code size, compressed | 221 KB of JS and CSS | 100 KB |
| Languages | English, Hindi, Marathi, Gujarati, Spanish, Chinese | English, Hindi |

Both work and are tested: the ATM has 22 browser tests and Dueflow has 3 test files. Neither has a
visual identity yet: no type scale, colour system or component set. Each screen styles itself, so
spacing, sizes and button styles drift between pages.

## 2. Goals and guard rails

**Goals**

1. A distinct, premium identity for each product, plainly from the same family.
2. Depth everywhere: light, shadow, glass and layers, so screens feel like physical objects.
3. Motion that explains what happened: where something came from, what changed, what is waiting.
4. Real 3D on the entry pages (ATM sign-in, Dueflow landing and sign-in).
5. The Phase 0 interview questions on one scrolling page of cards.

**Guard rails.** These are not negotiable.

| Rule | Why |
| --- | --- |
| An amount on screen is always what the server confirmed. Nothing animates toward a value it has not confirmed | It is a money app. The existing test "an unanswered payment stays Processing" must keep passing |
| Success animations play only after a definite answer from the server | Same reason |
| Never make the user wait for an animation. A control works as soon as it is visible; no exit animation lasts more than 250 ms | Speed matters more than polish |
| Everything works with motion turned off (`prefers-reduced-motion`) and without WebGL | Motion sickness, old phones, battery |
| 3D is decoration. No information lives only inside a canvas | Screen readers, and translation |
| Security cues stay unmistakable: the anti-phishing phrase, approval dialog, idle warning and privacy shield | They must not blend into decoration |
| No API changes in this work | It is a frontend project. New data needs a separate decision |
| No outside servers: fonts and assets ship with the app, and the content security policy stays as strict as now | Privacy and security |
| WCAG 2.2 AA contrast, keyboard use and visible focus | Accessibility |
| Every text in the ATM navigation and assistant exists in all six languages; in Dueflow, in English and Hindi | Project rule |

## 3. Design direction

### 3.1 One family, two personalities

Both products share a type system, spacing, radii, depth model and motion language. Each has its
own palette:

- **Global ATM: Noir Aurum.** Obsidian black, champagne gold and jade. A private bank's vault at
  night. Dark, because it is used briefly, often in the evening, and gold reads as value on black.
- **Dueflow: Ivory Emerald.** Warm ivory paper, deep emerald and a little brass. A well-run
  merchant's ledger in daylight. Light, because owners use it on phones in workshops and offices
  in daylight, and its case files are printed.

Gold and brass are accents, used on about a tenth of the surface. Too much gold looks like a
casino or a crypto site, which is the wrong signal for both products.

### 3.2 Typography (both apps)

| Role | Font | Use |
| --- | --- | --- |
| Display | **Fraunces** (variable serif) | Page titles, the balance, hero headlines, big numbers on cards |
| Interface | **Inter** (variable) | Everything else |
| Numbers | Inter with tabular figures | Amounts line up in columns and do not jump while changing |
| Hindi, Marathi | **Noto Sans Devanagari**, and **Noto Serif Devanagari** for display | |
| Gujarati | **Noto Sans Gujarati** | |
| Chinese | The device's own font | Chinese font files are several megabytes |

All are open-licensed (SIL OFL) and served from the app itself. Each script loads only when a
page needs it (`unicode-range`), so an English page downloads no Devanagari.

Scale, with a 4 px base: 12, 14, **16** (body; 17 in Dueflow, which keeps its larger text for
older owners), 20, 24, 32, 44, 60. Display sizes use Fraunces' optical sizing and slightly tight
letter-spacing; capitals in labels get +6% tracking.

### 3.3 Global ATM palette: Noir Aurum

| Token | Value | Use | Contrast on darkest / lightest surface |
| --- | --- | --- | --- |
| `bg` | `#08080B` | Page | |
| `surface-1` | `#111116` | Cards | |
| `surface-2` | `#18181F` | Raised cards, dialogs | |
| `glass` | `rgba(24,24,31,0.62)` + 24 px blur | Panels over the ambient background | |
| `line` | `rgba(255,255,255,0.08)` | Borders | |
| `text` | `#F3EEE3` (ivory) | Main text | 17.3 / 15.3 |
| `text-2` | `#A8A296` | Secondary text | 7.9 / 7.0 |
| `text-3` | `#8C8679` | Hints, captions | 5.5 / 4.9 |
| `gold` | `#D8B76E` | Primary buttons, active item, focus ring | 10.4 / 9.2 |
| `gold-deep` / `gold-light` | `#B48D3E` / `#F2E1B0` | Gradient ends for gold foil | |
| `jade` | `#43B98F` | Money in, success | 8.2 / 7.2 |
| `garnet` | `#F0646A` | Errors, money refused | 6.4 / 5.7 |
| `amber` | `#F0AE45` | Warnings, pending | 10.3 / 9.1 |

Text on gold buttons is `#14110A` (9.8:1). Every pairing in the table passes AA for normal text.

### 3.4 Dueflow palette: Ivory Emerald

| Token | Value | Use | Contrast on ivory / white |
| --- | --- | --- | --- |
| `bg` | `#F7F3EA` (ivory) | Page | |
| `surface` | `#FFFFFF` | Cards | |
| `paper` | `#FBF8F1` | Invoice and case-file "paper" | |
| `line` | `#E6DFD0` | Borders | |
| `ink` | `#1B201C` | Main text | 14.9 / 16.5 |
| `muted` | `#5A625B` | Secondary text | 5.7 / 6.3 |
| `emerald` | `#0C5C45` | Primary buttons, links, active item | 7.2 / 8.0 (white on it: 8.0) |
| `emerald-tint` | `#E2EEE8` | Selected rows, paid badges | |
| `brass` | `#87651F` | Small accent text | 4.8 / 5.4 |
| `brass-light` | `#B08A3E` | Decorative lines, icons and large numbers only | 2.9 (not for small text) |
| `carmine` | `#B42318` | Overdue, errors | 5.9 / 6.6 |
| `amber` | `#8A5300` | On hold, warnings | 5.7 / 6.3 |

A dark variant ("Night Emerald") can follow later. It is not in this plan.

### 3.5 How screens get a "3D look"

There are three levels, from cheap to costly:

1. **Depth on every screen (no cost).** One light source, from the top left. Every surface has an
   elevation from 0 to 4, each with a soft shadow pair and a 1 px top highlight; glass panels
   have an inner gradient border. In the ATM the ambient background is a slow, dark gold-and-
   jade gradient mesh with fine grain. In Dueflow it is warm paper with a faint fibre texture.
2. **Interactive CSS 3D (small cost).** Cards tilt up to 6° toward the pointer, with a glare that
   follows it. Dialogs open with a slight perspective, and steps turn like pages. There is no tilt on
   touch screens or with motion turned off.
3. **WebGL scenes (real cost, entry pages only).** See [section 5](#5-3d-scenes).

### 3.6 Shared shapes

- Radii: 10 (inputs), 16 (cards), 24 (dialogs, hero cards), full (pills).
- Spacing: 4, 8, 12, 16, 24, 32, 48, 64, 96.
- Icons: lucide, 1.75 px stroke, at 16, 20 and 24 px.
- Focus: a 2 px ring in gold (ATM) or emerald (Dueflow), offset 2 px, always visible on keyboard
  focus.
- Hit areas: at least 44 × 44 px.

## 4. Motion system

### 4.1 Tokens

| Token | Value | For |
| --- | --- | --- |
| `instant` | 90 ms | Press feedback |
| `quick` | 160 ms | Hover, toggles, tooltips |
| `base` | 240 ms | Dialogs, sheets, list changes |
| `slow` | 480 ms | Page changes, hero entrances |
| `ambient` | 8–20 s loops | Background mesh, 3D idle movement |
| `ease-out` | `cubic-bezier(0.22, 1, 0.36, 1)` | Things arriving |
| `ease-in` | `cubic-bezier(0.55, 0, 1, 0.45)` | Things leaving (shorter than arrivals) |
| `ease-in-out` | `cubic-bezier(0.65, 0, 0.35, 1)` | Things moving across the screen |
| `spring` | stiffness 260, damping 26 | Dragged and tilted things, the sliding nav indicator |

### 4.2 Choreography rules

- Things enter from where they come from: a sheet from its edge, a detail from the card that
  opened it (shared element), a new history row from the top.
- Lists stagger by 30 ms per item, for at most 8 items; the rest appear together.
- Only `transform` and `opacity` are animated (plus `filter` on a few hero moments). Nothing
  animates layout properties.
- One hero motion per screen at a time.
- **With motion turned off,** movement becomes a fade of at most 120 ms. There is no parallax, tilt,
  number rolling or 3D, and the scenes show their still poster.

### 4.3 Catalogue

| Name | Where | What happens | Time | With motion off |
| --- | --- | --- | --- | --- |
| Page change | Both | Old page fades; new page rises 8 px and sharpens from a 4 px blur | 480 ms | Fade 120 ms |
| Nav indicator | Both | The gold or emerald marker slides to the chosen item | spring | Jumps |
| Reveal on scroll | Both | Card rises 12 px, turns from 6° to flat and fades in, once | 480 ms | Appears |
| Card tilt and glare | Balance card, stat cards, invoice paper | Follows the pointer | spring | None |
| Number roll | Balance, Dueflow totals | Digits roll to the new **confirmed** value; never in privacy mode | 600 ms | Changes at once |
| Live update | ATM history, balance | A gold glow sweeps across the row or card that changed | 900 ms | A static highlight for 2 s |
| Gauge fill | ATM limits | Ring fills to the share of today's limit used | 700 ms | Drawn full |
| Step turn | Sign-in, onboarding, new invoice | Steps slide sideways with slight perspective | 240 ms | Fade |
| Error nudge | Forms | Field shakes ±6 px twice; the message fades in | 300 ms | Colour only |
| Approval | ATM approval dialog | A ring draws around the passkey icon while the browser asks; on approval it closes into a seal | 600 ms | Static icons |
| Payment seal | ATM, after a confirmed payment | A gold ring draws, a check appears, the receipt button rises | 700 ms | Check only |
| Cash dispense | ATM withdrawal | Notes slide out of a CSS 3D slot; a receipt unrolls | 1.4 s | Static picture of the result |
| Skeleton | Both | Gold or emerald sheen sweeps across placeholders | 1.6 s loop | Static grey |
| Idle countdown | ATM | A ring drains with the seconds left | 30 s | The number only |
| Assistant orb | ATM | The button breathes slowly; replies stagger in | 4 s loop | Still |
| Paid | Dueflow invoice | The badge flips from Overdue to Paid; a brass line draws along the timeline | 700 ms | Changes at once |
| Drop zone | Dueflow import | Dashed border flows while a file is held over it | loop | Solid border |

## 5. 3D scenes

### 5.1 Global ATM: "The Vault" (sign-in page)

An obsidian bank card with a gold chip, a brushed-gold edge and an embossed "GLOBAL ATM" floats
above a dark mirror floor. A warm rim light passes slowly across it. Fine gold dust drifts in the
light, and the camera eases a few degrees toward the pointer.

When sign-in succeeds, the card turns face-on and the camera moves through it, a 700 ms move that
dissolves into the dashboard. Then the scene is removed and its memory freed. After a failed
attempt the card dims briefly; it never shows an alarming effect.

On phones the scene becomes a 220 px band above the form, with fewer particles and no reflection.

### 5.2 Dueflow: "The Flow" (landing and sign-in)

Paper invoices (thin sheets drawn at runtime with a ₹ amount and a due date) travel along a
gentle ribbon. As each arrives it folds into an emerald coin that settles on a growing stack. The
light is warm daylight on ivory. It is slow and calm: it should feel like money arriving, not
like a game.

On phones it shows 8 sheets instead of 24, at 30 frames a second. The public payment page that
buyers open has **no** 3D: it must load instantly and feel trustworthy.

### 5.3 How they are built

- **Only `three`**, used directly from one small React component per scene. React Three Fiber and
  its helpers would add about 50 KB and two more dependencies for two simple scenes.
- **No model or image files.** Geometry is built in code (rounded box, discs, planes along a
  curve); textures are drawn on a canvas at runtime; lighting comes from three's built-in room
  environment. Nothing is downloaded, and the content security policy needs no change.
- **Loaded lazily.** The scene's code is its own chunk, fetched after the page has painted, and
  only when 3D is allowed.
- **3D is allowed only when** WebGL 2 works, motion is not turned off, data saving is off, and the
  device reports at least 4 GB of memory (where it reports it). Otherwise the page shows a
  **poster**: the same composition in layered gradients and SVG, which costs almost nothing.
- **It stays light.** Pixel density is capped at 1.5. The loop stops when the tab is hidden or the
  canvas is off screen. After two seconds below 30 frames a second, the page swaps to the poster.
  A lost WebGL context also falls back to the poster. Everything is disposed when the page
  unmounts.
- The canvas is `aria-hidden`; the page's text and form never depend on it.

## 6. Global ATM, screen by screen

### 6.1 Shell

- **Desktop:** a glass rail on the left, 264 px wide, collapsible to 76 px (icons only). The active
  item has a gold marker that slides between items. The top bar holds the page title in Fraunces,
  a live-connection dot (the existing live updates), the privacy toggle and the language.
- **Phone:** a bottom bar with Dashboard, Schedules, Alerts (with its badge) and **Menu**. Menu
  opens a sheet with the rest: Activity, Settings, the business-app link, language and sign out.
  The button keeps the name "Open menu", so the phone-menu test still means the same thing.
- **Background:** the slow gradient mesh with grain and a soft vignette.

### 6.2 Sign-in and registration

- Desktop: the Vault fills the left 55%; the form is a glass card on the right. Phone: the Vault
  band (or poster) sits above the form.
- Steps (username → password → second factor) turn sideways. "Sign in with a passkey" is the
  primary gold button, with a slow sheen.
- The six-digit code field is six boxes that advance by themselves, accept a pasted code and
  stay masked as now.
- The security-phrase reminder and plain demo wording stay, set apart from the decoration.

### 6.3 Dashboard

- **Balance card:** a physical card in obsidian and gold foil that tilts and catches light. The
  balance is in large Fraunces numerals. Privacy mode frosts it, and the existing shield still
  covers it on scroll and touch.
- **Limits:** two rings, for today's and this week's withdrawals, filling to the share used.
- **Quick actions:** large tiles for Deposit, Withdraw and Transfer, which lift on hover. Each opens
  the payment panel as a side sheet on desktop and a bottom sheet on phones.
- **Payment panel:** a clear step order (amount → recipient → review → approve). The approval
  dialog uses the approval animation. A withdrawal plays the cash dispense, a confirmed payment
  the seal, and an unanswered one stays visibly "Processing".
- **History:** grouped by day under sticky headers. Money in is jade, money out ivory. New rows
  slide in with the live-update glow. Failed payments are clearly marked, never hidden.

### 6.4 Schedules

A vertical timeline of scheduled payments, each with a "next run" chip and countdown. New
schedules open in a side sheet with the approval step. The schedule rule is shown in plain words
next to the rule itself.

### 6.5 Account activity and alerts

- **Activity:** a timeline of sign-ins and security events. Each has an icon, the device and the
  time, and the newest is highlighted.
- **Alerts:** cards with a coloured edge by severity. Acknowledging one folds the card away and
  updates the badge in the menu.

### 6.6 Settings

Sections on the left (Profile, Security, Sessions, Language) and content on the right; on phones,
a list that opens each section. Security shows a checklist of what is set up (passkey,
authenticator app, security phrase, recovery codes), with a "Set up" button where something is
missing. Recovery codes and the setup key stay masked until "Show"; they then sharpen from blurred
rather than popping in.

### 6.7 Overlays

- **Lisa, the assistant:** a gold orb button in the corner opens a glass chat panel. Replies
  stagger in, with a typing indicator. It stays read-only, and says so.
- **Idle warning:** a centred dialog with a draining ring. "Stay logged in" keeps focus, as now.
- **Lock screen and privacy shield:** a full frosted blur with a gold lock that draws itself.
- **Anti-phishing banner:** a plain, solid panel with the phrase in large type. It is the one
  element that is never glass and never animated, so it cannot be mistaken for decoration.

## 7. Dueflow, screen by screen

### 7.1 Landing page (new, public)

Today a visitor who is not signed in sees only the sign-in form. The plan adds a landing page in
front of it:

1. **Hero:** "The Flow" scene, the headline "Get paid on time" in Fraunces, one sentence of
   explanation and a "Sign in" button.
2. **Three cards** that tilt: the legal due date, polite reminders and the case file.
3. **How it works:** three steps that light up one by one as the page scrolls, with a progress line
   between them.
4. A footer with the terms, the privacy notice and the language switch.

It may describe only what the trial build really does. Its wording is checked against the README
before release, and it shows "Trial" until the CA and the interviews are done.

### 7.2 Sign-in

A glass card over the hero (desktop) or under a short hero band (phone). The SMS code uses six
boxes, like the ATM.

### 7.3 Shell

- **Desktop:** a floating ivory glass bar with the business name in Fraunces. Navigation pills have
  an emerald marker that slides between them.
- **Phone:** a bottom bar with Home, Invoices, Buyers and Settings, within thumb reach. Invitations
  stay as cards at the top of the page.

### 7.4 Home

Totals as tilting stat cards, with numbers that roll once on load. An overdue total has a carmine
edge, and the next due payments are listed below. Charts (for example, money owed by age) come
only if the API already returns the figures. Otherwise they are a later, separate decision.

### 7.5 Invoices and new invoice

- **List:** cards on phones and a table on desktop. Status pills have a dot (Overdue in carmine, On
  hold in amber, Paid in emerald), and filter chips sit at the top. A floating "New invoice"
  button sits on phones.
- **New invoice:** a short stepper. On desktop, a live preview of the invoice as paper appears
  beside the form and updates as the owner types.

### 7.6 Invoice detail and case file

- **Invoice detail:** the invoice as a sheet of paper (tilting, with a soft shadow). A timeline
  shows created → reminders → paid, with its line drawn as events happen. Reminder messages
  appear as message bubbles. Marking it paid plays the "Paid" animation.
- **Case file:** on screen, a document look with a paper texture. **Printing stays plain:** the
  print styles remove all decoration and motion, as now.

### 7.7 Buyers, import and settings

- **Buyers:** cards with initials, the number of open invoices and a short payment-behaviour line
  from data the app already has.
- **Import:** a large drop zone with the flowing border, then a progress bar, then a result table
  that lists each row's errors.
- **Settings and onboarding:** onboarding becomes a stepper with a progress bar. Settings uses
  grouped cards.

### 7.8 Payment page for buyers (public)

It stays deliberately calm: ivory, emerald and the business name, and the UPI QR on a slightly
raised card. There is no 3D and no display font beyond the headline, and it shows "Paid" plainly
when paid. It must load fast on any phone and look trustworthy, not flashy.

## 8. The interview page

The questions in `PHASE_0_INTERVIEWS.md` become **one page that scrolls, with every question on
its own card**.

### 8.1 Where it lives

A separate page of the Dueflow web app, `web/interviews.html`, opened with `npm run dev` at
`http://localhost:5180/interviews.html`. Vite builds only `index.html` for production, so this
page never ships to customers. It is the founder's tool, not part of the product.

### 8.2 One source of truth

The page reads the Markdown file itself (Vite's `?raw` import; `server.fs.allow` lets the dev
server read `../docs`). A small parser of about 80 lines, with no dependency, turns:

| In the Markdown | On the page |
| --- | --- |
| `## Supplier interview (30–40 minutes)` | A section with its own tab and a time chip |
| `### Warm-up (5 min)` | A group heading with a time chip |
| `1. What does your business make…` | A question card numbered 1 (in the rules section, a rule card instead) |
| `*(If they're not sure, note it.)*` | A hint for the interviewer, in muted italics on the same card |
| Bullet lists ("Who to talk to") | Chip cards |
| Tables (record sheet, go/no-go, schedule) | Cards with label and value rows |

Editing the Markdown changes the page; there is never a second copy to keep in step. A test fails
if any numbered question in the file is missing from the page.

### 8.3 Layout

- **Header:** "Phase 0 interviews", the number of questions, and a progress ring for the current
  interview (questions marked as asked, out of the total).
- **Sticky tabs:** Rules · Who · Supplier · Buyer · CA · Lawyer · Record sheet · Go or no-go ·
  Schedule. The active tab follows the scroll, and a thin emerald-to-brass bar shows how far down
  you are.
- **One long scroll:** one column on phones and up to two on wide screens (rules and lists only;
  questions stay in one column, so they read in order).
- **Question card:** a large brass Fraunces number, the question at 20 px, and the hint beneath.
  Each card has an "Asked" toggle and a notes field that opens on demand.
- **Motion:** each card rises and turns flat as it scrolls in (the reveal), once. The card in the
  middle of the screen is slightly raised; asked cards settle with an emerald tick.
- **Interview mode:** a switch that hides the rules and lists and shows only the chosen
  interview's questions in larger type, for reading from a phone during a conversation.
- **Keys:** J and K move to the next and previous question; Space marks a question as asked.
- **Print:** a plain list on paper.

### 8.4 Notes and privacy

Interviews involve real people's names and money, and the interview rules say to keep them
private. So:

- Notes and ticks are kept **only in this browser** (local storage), one interview at a time.
  Nothing is sent anywhere; a test checks that the page makes no network requests besides its own
  files.
- "Export record sheet" downloads a Markdown file, laid out like the record sheet, to keep
  wherever you keep the interviews. "Start a new interview" clears the browser's copy after asking.

If you would rather have no notes on the page at all, it can be read-only cards: see
[decisions](#13-decisions-needed).

## 9. Engineering

### 9.1 New and changed files

**Global ATM (`frontend/src/`)**

| Path | Contents |
| --- | --- |
| `design/tokens.css` | Colours, type, radii, shadows, motion as CSS variables |
| `design/motion.js` | Durations, easings, shared animation variants, `useMotionAllowed()` |
| `components/ui/` | Button, Card, GlassPanel, Dialog, Sheet, Input, CodeInput, Badge, Toast, Skeleton, Amount, Gauge, Tilt, Reveal, PageTransition, EmptyState, PageHeader |
| `scenes/` | `SceneHost.jsx` (decides 3D or poster, lazy loads), `vault.js`, `VaultPoster.jsx` |
| `tailwind.config.js` | Maps Tailwind colours, fonts, radii and shadows to the tokens |
| Pages and components | Restyled with the kit; their logic, data calls and tests stay |

**Dueflow (`web/`)**

| Path | Contents |
| --- | --- |
| `src/styles/` | `styles.css` split into `tokens.css`, `base.css`, `components.css`, `motion.css`, `print.css` |
| `src/ui/` | The same component names in plain CSS, plus the existing `useLoad` and `useAction` |
| `src/scenes/` | `SceneHost.jsx`, `flow.js`, `FlowPoster.jsx` |
| `src/pages/Landing.jsx` | New landing page |
| `interviews.html`, `src/research/` | The interview page, its parser and its test |

Dueflow gets its 2D motion from CSS transitions, keyframes, React Router's view transitions and
one small reveal hook built on the browser's `IntersectionObserver`. It needs no animation library,
which keeps it light for low-cost phones.

### 9.2 Dependencies (each needs your approval)

| Package | App | Why | Approx. size, compressed |
| --- | --- | --- | --- |
| `three` | Both | The 3D scenes, loaded lazily on entry pages only | 130–170 KB, measured in phase 6 |
| `@fontsource-variable/fraunces`, `/inter`, `/noto-sans-devanagari`, `/noto-serif-devanagari`, `/noto-sans-gujarati` | Both (Gujarati in the ATM only) | Self-hosted, versioned fonts, with their licences | 40–90 KB per page in Latin; Indic files only when used |
| `lucide-react` | Dueflow | The same icons as the ATM | About 1 KB per icon used |
| `@axe-core/playwright` (development only) | Both | Automatic accessibility checks in the browser tests | Not shipped |

Nothing else is added. In particular there is no GSAP, React Three Fiber, smooth-scroll library or
font service.

### 9.3 Security

- The content security policy stays as it is. `three` needs no `eval`, no workers and no outside
  files. Fonts are served by the app, and canvases draw locally. This is checked against the
  production nginx image, where the policy applies, not only against the development server.
- No user data goes into a canvas texture. The Dueflow scene's invoices show made-up amounts.
- Masking of secrets, the privacy shield, the anti-phishing phrase and the idle timeout keep their
  behaviour and their tests.

### 9.4 Performance budgets

| Measure | Global ATM | Dueflow |
| --- | --- | --- |
| JS and CSS on first load, compressed (fonts and 3D not included) | ≤ 240 KB (221 now) | ≤ 120 KB (100 now) |
| Fonts on first load | ≤ 90 KB | ≤ 90 KB |
| 3D chunk, loaded after first paint | ≤ 200 KB | ≤ 200 KB |
| Largest content painted, mid-range phone on 4G | ≤ 2.5 s | ≤ 2.5 s (payment page ≤ 1.5 s) |
| Layout shift | < 0.05 | < 0.05 |
| Response to a tap | < 200 ms | < 200 ms |
| 3D frame rate | 60 on a laptop; at least 30 on a phone, otherwise the poster | Same |

A short Node script (no dependency) checks the build sizes in CI and fails if a budget is
exceeded. Load speed is measured by hand with Chrome's performance panel, on a real mid-range
Android phone.

### 9.5 Languages

Every new text goes into all six ATM language files (the rule covers the navigation and the
assistant; this plan applies it to every new text) and into Dueflow's English and Hindi. Layouts
are checked with long Marathi and Gujarati labels, which run about 30% longer than English.

## 10. Testing and acceptance

| Check | How |
| --- | --- |
| Nothing broke | Existing suites pass unchanged in meaning: the 185 API tests (no API change, so as a guard), the ATM's 22 browser tests and Dueflow's browser tests. Tests find elements by role and name, so the redesign keeps accessible names |
| Motion off | A Playwright project with `reducedMotion: 'reduce'` runs the main paths |
| No WebGL | A test turns WebGL off; the poster shows and sign-in works |
| Looks right | Screenshot tests of key screens at 390 px and 1440 px with animations off, in a Linux container so fonts render the same everywhere |
| Accessible | axe finds no serious problems on any page; checked by hand with the keyboard and a screen reader on sign-in, payment and approval |
| Money truth | Existing tests: an unanswered payment stays Processing, amounts match the server, privacy mode hides amounts |
| Interview page | It shows 44 question cards (20 supplier, 8 buyer, 8 CA, 8 lawyer) and every numbered question in the file; notes survive a reload; the export matches; it makes no network requests |
| Budgets | The size script passes |
| Real devices | A mid-range Android phone on 4G, an iPhone in Safari, Hindi and Gujarati, and a printed case file |

**Done** means all of the above pass, [DESIGN.md](DESIGN.md) describes the new design, and
[TESTING.md](TESTING.md) lists the new tests.

## 11. Phases

Before starting:

- Commit Dueflow's pending work. Its folder has many uncommitted changes that exist only on this
  computer.
- Create a new branch in each repository.
- Get the decisions in [section 13](#13-decisions-needed).

| Phase | Work | Delivers | Done when |
| --- | --- | --- | --- |
| **1. Design preview** | A clickable preview page per app: palette, type, components and three key screens each, with the main animations playing | Two preview pages for you to judge | You approve the look, or say what to change. **No product code changes until then** |
| **2. Foundations** | Tokens, fonts, motion tokens and the component kit in both apps; shells (rail, bars, bottom tabs, ambient background) | Both apps in the new look at the shell level | Lint, build and all existing tests pass; budgets hold |
| **3. Interview page** | Parser, cards, tabs, interview mode, notes and export | The page at `/interviews.html` | Its tests pass; checked on a phone |
| **4. Global ATM screens** | Section 6, screen by screen, with its animations | The redesigned ATM | All ATM tests pass, including motion-off and screenshots |
| **5. Dueflow screens** | Section 7, including the landing page and the calm payment page | The redesigned Dueflow | All Dueflow tests pass; the case file prints cleanly |
| **6. 3D scenes** | The Vault and the Flow, posters, gating and fallbacks | Real 3D on the entry pages | Frame rate and budgets hold; the no-WebGL test passes; the production image's security policy allows them |
| **7. Polish and proof** | Accessibility pass, real devices, language check, budgets in CI, documentation | A finished redesign | Section 10 is all green |

3D comes after the screens on purpose. Every page must look finished without it, because many
phones will see the poster.

## 12. Risks

| Risk | What reduces it |
| --- | --- |
| 3D is slow or drains the battery on cheap phones | Strict gating, frame-rate watch with swap to the poster, loop stops when hidden, lazy loading |
| Luxury tips into gaudy (casino or crypto feel) | Gold and brass on about a tenth of the surface; Phase 1 preview before any coding |
| Motion makes people dizzy or slows them down | Small distances, short times, motion-off honoured everywhere, nothing blocks input |
| Fancy visuals hide security cues | The anti-phishing banner, approval dialog and idle warning keep plain, distinct styles; their tests stay |
| Animations show money that is not real | The money-truth rules in section 2, kept by existing tests |
| Many tests need updating | Keep accessible names; change selectors only where the structure really changes, and say which |
| Six languages break layouts | Long-label checks; flexible widths; no text inside images or canvases |
| The scope creeps into new features | No API changes; new data is a separate decision |

## 13. Decisions needed

1. **Themes:** Noir Aurum for the ATM and Ivory Emerald for Dueflow. Approve them now, or judge
   them from the Phase 1 preview (recommended).
2. **Dependencies** in section 9.2: `three`, the Fontsource font packages, `lucide-react` for
   Dueflow, and `@axe-core/playwright` for tests.
3. **Interview page:** with notes kept only in your browser and exported as a file (recommended),
   or read-only cards.
4. **Dueflow landing page:** add a public landing page in front of sign-in (recommended), or keep
   sign-in as the first screen.
5. **ATM phone navigation:** a bottom bar plus a menu sheet (recommended), or the current slide-in
   sidebar.
