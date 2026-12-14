# Design: interface and experience

How the web app looks and behaves. For how it is built, see [ARCHITECTURE.md](ARCHITECTURE.md).

## Principles

1. **Never guess about money.** A payment is Processing until the server gives a definite answer.
   Success is shown only when the server says so.
2. **Say that it is a demonstration.** The brand reads "Demo bank", cash dispensing is labelled
   "Simulated", and the sign-in page explains what the site is.
3. **Ask before money leaves.** The approval dialog names what is being approved.
4. **Assume the screen is seen by others.** Privacy mode, the privacy shield and the idle sign-out
   are on the main screens, not buried in settings.

## Visual language

Dark interface, styled with Tailwind utility classes.

| Element | Style |
| --- | --- |
| Page | `bg-black`, `text-zinc-300` |
| Card | `bg-zinc-950`, `border-zinc-800`, `rounded-2xl` or `rounded-3xl` |
| Primary button | `bg-emerald-600`, lighter on hover |
| Secondary button | `bg-zinc-900` with a zinc border |
| Input | `bg-black`, zinc border, emerald border on focus |
| Success | emerald |
| Warning, unseen alerts | amber |
| Error, sign out | red |
| Font | Inter, falling back to the system font |
| Scrollbars | 5px thin, turning emerald on hover (`custom-scrollbar`) |

[tailwind.config.js](../atm-global-frontend/tailwind.config.js) also defines `brand` colours.
The screens mostly use Tailwind's own zinc and emerald instead.

Icons come from `lucide-react`; motion from `framer-motion`.

## Layout

```
┌────────────┬──────────────────────────────────┐
│ GLOBAL ATM │                                  │
│ Demo bank  │                                  │
│            │          page content            │
│ Dashboard  │                                  │
│ Scheduled  │                                  │
│ Activity   │                                  │
│ Alerts (n) │                                  │
│ phrase     │                                  │
│ language   │                                  │
│ user  [👁] │                            (✦)   │
│ Settings   │                       assistant  │
│ Sign out   │                                  │
└────────────┴──────────────────────────────────┘
```

On narrow screens the sidebar becomes a drawer, opened by an "Open menu" button in a top bar.

## Screens

| Route | Screen | What it holds |
| --- | --- | --- |
| `/login` | Sign in and registration | Two panels on wide screens. Username first, then the security phrase and password, then a code if two-factor is on. "Sign in with a passkey" and "Create a demo account" |
| `/dashboard` | Dashboard | Live or Connecting status and Refresh; balance, left to withdraw today, left this week; "Move money"; limit bars (amber above 80%); transaction history |
| `/schedules` | Scheduled Payments | Table of standing orders with cancel; a form with three frequencies, all at 12:00 server time |
| `/activity` | Account Activity | The user's audit events, 15 a page, with a search box and action filters |
| `/alerts` | Alerts | Fraud alerts, 20 a page, each with "Mark as seen" |
| `/settings` | Settings | "Profile Details" and "Security & MFA": security phrase, password, authenticator, passkeys, sessions |

Any other address goes to the dashboard. Screens are downloaded when first opened, with a spinner
in the meantime.

## Components that carry the behaviour

| Component | Behaviour |
| --- | --- |
| Move money (`TransactionPanel`) | Tabs for Withdraw and Transfer, and Deposit when the server allows it |
| Approval dialog | Titled "Approve withdrawal", "Approve transfer" or "Approve security change"; passkey button or a code field; Escape cancels |
| Payment states (`DispensingStateMachine`) | Processing, Success or Failed. A withdrawal adds a short "Dispensing cash. Simulated" step. Success offers a receipt |
| Transaction history | Successful and Failed views, type filter, details dialog, receipt, CSV and PDF statement |
| Lock screen | "Privacy Shield Active": password or code to return, or sign out |
| Assistant (`LisaAI`) | A floating button that opens a chat; two starter questions; optional voice input that only fills the text box |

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

## Privacy mode

A switch beside the username hides amounts and shortens the username.

## Languages

English, Spanish, Chinese, Hindi, Marathi and Gujarati. They cover the navigation, the assistant
and the business app link; other text is English. The choice is remembered in the browser.
Amounts are formatted by currency (`en-IN` for INR).

## Accessibility

Present: labelled inputs and icon buttons, `role="dialog"` with Escape on dialogs, `role="alert"`
and `role="status"` for messages, `aria-live` in the chat, `aria-pressed` on toggles.

Not done: no accessibility audit, screen reader testing or contrast check has been run.

## Known design gaps

- Most of the interface is not translated.
- There are no admin screens.
- The settings form allows a 40 character security phrase; the API allows 100.
