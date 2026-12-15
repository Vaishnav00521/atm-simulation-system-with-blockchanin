# Design: interface and experience

How the web app looks and behaves. For how it is built, see [ARCHITECTURE.md](ARCHITECTURE.md).

## Principles

1. **Never guess about money.** A payment is Processing until the server gives a definite answer.
   Success is shown only when the server says so, and no animation moves toward a figure the server
   has not confirmed.
2. **Say that it is a demonstration.** The brand reads "Demo bank", cash dispensing is labelled
   "Simulated", and the sign-in page explains what the site is.
3. **Ask before money leaves.** The approval dialog names what is being approved.
4. **Assume the screen is seen by others.** Privacy mode, the privacy shield and the idle sign-out
   are on the main screens, not buried in settings.
5. **Decoration never carries information.** The 3D scene, tilt and glows can all be absent and
   nothing is lost.

## Visual language: Noir Aurum

Obsidian black, champagne gold and jade. The values are CSS variables in
[tokens.css](../frontend/src/design/tokens.css); [tailwind.config.js](../frontend/tailwind.config.js)
maps Tailwind names onto them. Change a colour in both files.

| Token | Value | Use |
| --- | --- | --- |
| `noir` | `#08080B` | Page |
| `noir-1`, `noir-2`, `noir-3` | `#111116`, `#18181F`, `#20202A` | Cards, raised cards and dialogs |
| `line` | white at 8% | Borders |
| `ivory`, `ivory-2`, `ivory-3` | `#F3EEE3`, `#A8A296`, `#8C8679` | Main, secondary and hint text |
| `gold` | `#D8B76E` | Primary buttons, chosen item, focus ring |
| `jade` | `#43B98F` | Money in, success |
| `garnet` | `#F0646A` | Errors, refused payments, sign out |
| `ochre` | `#F0AE45` | Warnings, unseen alerts |

Gold covers only a small part of any screen. The text colours pass WCAG AA on the dark surfaces.

**Type.** Fraunces for titles and large figures, Inter for everything else, Noto Devanagari and
Noto Gujarati for those scripts, and the device's own font for Chinese. All are served by the app,
and a page downloads only the scripts it shows. The rupee sign comes from a small Noto file, so
that an English page does not fetch a large one for that character.

**Depth.** One light from the top left, four elevations (`shadow-e1` to `shadow-e4`), glass panels
over a slow gold and jade background.

**Shapes.** Radius 10 for inputs, 16 for cards, 24 for dialogs, full for pills. Icons are
`lucide-react` at a 1.75 stroke.

## Motion

Durations are 90, 160, 240 and 480 ms; the easing curves and framer-motion variants are in
[motion.js](../frontend/src/design/motion.js).

| What | Where |
| --- | --- |
| New page rises and sharpens | Every route |
| Gold marker slides to the chosen item | Rail, bottom bar, settings sections |
| Card rises into view once | Dashboard |
| Tilt and glare | Balance card, with a mouse or trackpad only |
| Gold sweep or glow | A balance or history row that changed |
| Ring fills | Withdrawal limits, idle countdown |
| Ring draws around the passkey | Approval dialog |
| Gold ring and check | A payment the server confirmed |
| Notes and receipt leave a slot | A confirmed withdrawal |
| Field shakes | A refused sign-in or form |

With **reduced motion** turned on, movement becomes a fade of at most 120 ms: no tilt, glow sweep,
cash animation or 3D.

## The Vault (3D)

The sign-in page shows a bank card over a dark mirror floor, with drifting gold dust. After a
successful sign-in the camera moves through the card; after a refusal the lights dim briefly. It is
[vault.js](../frontend/src/scenes/vault.js), plain `three`, loaded after the page has painted.

A still **poster** takes its place when any of these is true
([capability.js](../frontend/src/scenes/capability.js)): no WebGL 2, reduced motion, data saver,
less than 4 GB of device memory. The page also falls back to the poster if it draws under 30 frames
a second for two seconds, or if the graphics context is lost. The loop stops while the tab is
hidden or the scene is off screen. On phones the scene is a 220 px band without the mirror.

## Layout

Wide screens:

```
┌────────────┬──────────────────────────────────────┐
│ Global ATM │ Screen name     Live  [👁]  language │
│ Demo bank  ├──────────────────────────────────────┤
│ Dashboard  │                                      │
│ Schedules  │             page content             │
│ Activity   │                                      │
│ Alerts (n) │                                      │
│ Settings   │                                      │
│ phrase     │                                      │
│ user       │                                  (✦) │
│ Sign out   │                            assistant │
└────────────┴──────────────────────────────────────┘
```

The rail can be collapsed to icons; the choice is remembered in the browser. Below 1024 px there is
no rail: a bottom bar holds Home, Schedules, Alerts and **Open menu**, and the menu sheet holds
Activity, Settings, the business app link, the security phrase, the language and Sign out.

Below 640 px each row of the history and schedule tables becomes a small block, so that amounts,
status and buttons are all on screen, and the top bar shows the live state as a dot.

## Screens

| Route | Screen | What it holds |
| --- | --- | --- |
| `/login` | Sign in and registration | The Vault beside the form (above it on phones). Username first, then the security phrase and password, then a six-box code if two-factor is on. "Sign in with a passkey" and "Create a demo account" |
| `/dashboard` | Dashboard | The balance card; what is left to withdraw today and this week; "Move money"; two limit rings (your own limit, and the bank's beside it); a solid red band while payments are frozen; the monthly summary with a table view; offers to turn repeating payments into schedules; transaction history grouped by day |
| `/schedules` | Scheduled Payments | A timeline of standing orders with each rule in words, a countdown, "Skip next run" and cancel; "New Schedule" opens a side sheet, filled in when it comes from an offer |
| `/activity` | Account Activity | A timeline of the user's audit events, newest highlighted, with search and filters |
| `/alerts` | Alerts | Two tabs. Security: cards with a coloured edge by kind; unseen ones first, each with "Mark as seen". Notices: what the account will do or did (a payment due tomorrow, a skipped or refused run), each with "Mark as read" |
| `/settings` | Settings | Profile Details, Security & MFA (with a checklist of what is set up, and Freeze payments), Your limits (lower than the bank's, a higher one waits a day), Sessions and Language. On phones, a list that opens each section |

Any other address goes to the dashboard. Screens are downloaded when first opened, with a spinner
in the meantime.

## Components that carry the behaviour

| Component | Behaviour |
| --- | --- |
| Move money (`TransactionPanel`) | Tiles for Withdraw and Transfer, and Deposit when the server allows it |
| Approval dialog | Titled "Approve withdrawal", "Approve transfer" or "Approve security change"; passkey button or a code field; Escape cancels |
| Payment states (`DispensingStateMachine`) | Processing, Success or Failed. A withdrawal adds a short "Dispensing cash. Simulated" step. Success offers a receipt |
| Transaction history | Successful and Failed views, type filter, details dialog, receipt, CSV and PDF statement |
| Lock screen | "Privacy Shield Active": password or code to return, or sign out |
| Assistant (`LisaAI`) | A floating button that opens a chat that says it is read-only; two starter questions; optional voice input that only fills the text box |

The shared parts (buttons, cards, dialogs, sheets, fields, gauges) are in
[components/ui](../frontend/src/components/ui/). Dialogs and sheets keep focus inside and give it
back when they close.

## Key flows

### Sign in

```
username ─▶ Continue ─▶ security phrase shown ─▶ password ─▶ (code) ─▶ dashboard
    └─▶ Sign in with a passkey ─▶ system prompt ─▶ dashboard
```

The phrase is shown for unknown names too, so it does not reveal who has an account.

### Pay

```
amount, recipient ─▶ approval (passkey or code) ─▶ Processing ─▶ Success ─▶ receipt
                                  │                     └─────▶ Failed (with the reason)
                                  └─▶ cancel: nothing happens
```

If the connection drops, the state stays Processing. Pressing again reuses the same idempotency
key, so the money cannot move twice.

A user with neither a passkey nor an authenticator is told to set one up before paying.

### Stepping away

| Trigger | Result |
| --- | --- |
| Window loses focus, tab hidden, or 120 seconds idle on the dashboard | Lock screen. A system passkey prompt does not count |
| Nine minutes idle anywhere | A 30 second countdown, then sign out. The warning stays until "Stay Logged In" or "Logout Now" is chosen |
| Mouse, keys, touch or scrolling | Resets the timers, except once the idle warning shows. Tabs share the idle time |

## Secrets on screen

The authenticator setup key and the recovery codes are shown as `*` with a "Show" button (and
copy buttons, so they can be saved without being shown). Code and password fields hide what is
typed.

The security-phrase panel is deliberately plain: solid, never glass and never animated, so it is
not mistaken for decoration.

## Privacy mode

A switch in the top bar hides amounts and shortens the username.

## Languages

English, Spanish, Chinese, Hindi, Marathi and Gujarati. They cover the navigation, the assistant
and the business app link; other text is English. The choice is remembered in the browser.
Amounts are formatted by currency (`en-IN` for INR).

## Accessibility

Labelled inputs and icon buttons, a skip link, a visible gold focus ring, `role="dialog"` with
Escape and focus kept inside, `role="alert"` and `role="status"` for messages, `aria-live` in the
chat, `aria-pressed` on toggles. The 3D canvas is hidden from screen readers. Text fields are at
least 16 px on touch screens, so that a phone does not zoom in on them.

A browser test fails on any serious or critical problem that axe finds on the main screens. No
screen reader testing has been done by a person.

## Known design gaps

- Most of the interface is not translated.
- There are no admin screens.
- The settings form allows a 40 character security phrase; the API allows 100.
- There is no light theme.
