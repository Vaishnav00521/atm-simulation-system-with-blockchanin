# Linking the ATM demo and the cash-flow app

Status, 13 December 2026: **stage 1 is built** (not committed). Stages 2 and 3 are not.

## Recommendation

**Link them one way, from the ATM demo to the cash-flow app. Keep sign-in and data separate.**

```
 ATM demo ("Demo bank")                     Cash-flow app (Vasool Saathi)
 username, password, passkeys    ── link ─▶  mobile number and code
 MySQL, test blockchain                      PostgreSQL, no blockchain
                                  no link back
```

The ATM app stays what it says it is: a demonstration with test money. Calling it an enterprise
banking application would promise something it cannot be, because running a real cash or crypto
service in India needs licences or registration.

## Why not merge them more closely

| Reason | Detail |
| --- | --- |
| Payment companies | Razorpay's partnership agreement lists virtual currency and cryptocurrency among prohibited products (Schedule II, item 39). Its merchant terms were not checked. A product that looks tied to a crypto app risks being refused when we want a payment gateway. |
| WhatsApp | Its Business policy forbids using WhatsApp for Business to sell or promote currency, including virtual currency. This matters once reminders are sent automatically. |
| Trust | A factory owner asked to enter their customers and unpaid bills should not meet a "crypto ATM" on the way. |
| Security | With a shared sign-in, a break-in at the demo reaches business data. The demo's old secrets are still waiting to be changed. |
| No shared users | An ATM demo account holder and a business owner are different people for different reasons. Nobody needs one account for both today. |

## Stage 0: before linking

| Task | Who |
| --- | --- |
| Decide what "enterprise" is for: showing your work, or selling to companies (see the last section) | You |
| Finish the ATM app's open security tasks | You |
| Commit both projects, so the change can be undone | You ask, Claude does |

## Stage 1: the link (built)

**What a visitor sees**, on the ATM sign-in page and in its side menu:

> **For businesses: get paid on time**
> Opens a separate app with its own sign-in.

**Changes, all in the ATM app:**

| File | Change |
| --- | --- |
| `atm-global-frontend/src/components/BusinessAppLink.jsx` | New: the link itself |
| `atm-global-frontend/src/App.jsx` | Menu entry below the existing pages; the menu now scrolls as one area so nothing is cut off |
| `atm-global-frontend/src/pages/Login.jsx` | A small card with the same two lines |
| `atm-global-frontend/src/locales/*.json` | The two lines in all six languages (a native speaker should check them) |
| `atm-global-frontend/Dockerfile`, `docker-compose.yml` | Build setting `VITE_CASHFLOW_URL` |
| `atm-global-frontend/e2e/sign-in.spec.js` | The tests below |

**Rules:**

- The address comes only from `VITE_CASHFLOW_URL`. When it is empty, nothing is shown.
- An ordinary link that opens a new tab, with `rel="noopener noreferrer"`.
- Nothing about the visitor goes in the address: no name, no account, no token.
- The cash-flow app does not change and does not link back.

**Done when:**

- with the setting, both places show the link and it opens the cash-flow app;
- without it, neither place shows anything;
- the address is exactly the configured one;
- the existing ATM tests still pass.

On this computer the setting is `http://localhost:8095`.

## Stage 2: making the link public

A public link needs a public cash-flow app, and it is not ready for that. As of 13 December 2026 the
software side is prepared (`cashflow-platform/docs/DEPLOY.md`); nothing is deployed.

- [ ] An SMS provider for sign-in codes. The server refuses to show codes on screen at a public address.
      *The sender is built and tested against a stand-in. No provider account or DLT registration.*
- [ ] Hosting with HTTPS, backups and a tested restore.
      *Built, and restore tested on one computer. No server.*
- [ ] Its **own domain**, not a subdomain of one the demo uses. Browsers treat sibling subdomains
      as one site, which weakens the protection on the sign-in cookie.
- [ ] Privacy notice and terms, checked by a lawyer.
      *Drafted. Not checked, and the app has no page for them yet.*
- [ ] A security review.
      *A first pass is done and its findings fixed. An independent one is still needed.*
- [ ] Before applying to a payment gateway, tell them about the demo and ask whether it matters.

## Stage 3: shared sign-in (only if a real need appears)

**Build this only if** real people need both apps often. Do not build it in advance.

- Use OpenID Connect (authorization code with PKCE), through a **third, separate sign-in service**.
  Neither app should vouch for the other's users.
- Choice: Keycloak, a ready-made server with an admin console, or Spring Authorization Server,
  which we would build and maintain ourselves. Prefer Keycloak. SMS-code sign-in is not built into
  it, so that needs an add-on or our own code.
- Accounts are joined only when a person signs in to both and asks. Never match them by name or
  phone number.
- Both sign-in systems must be rewritten, and there is one more server to patch and back up.
- Sharing identity between two services needs a clear notice and consent. Most duties under the
  data protection rules are expected to apply from May 2027.

## What we will not do

- **Share a database or call each other's APIs.** One holds test money, the other real business data.
- **Link from the cash-flow app to the demo.**
- **Show balances or coins from the demo in the cash-flow app.**

Features a company would expect (staff roles, activity history, several branches) belong in the
cash-flow app. It already has staff roles and records an activity history.

## To decide

What do you mean by "enterprise application"?

1. **A showcase of your work**, for employers, investors or clients. Stage 1 is enough. A one-page
   site listing both projects may serve this even better, and keeps the demo away from customers.
2. **Something to sell to companies.** Then the product to grow is the cash-flow app, and the ATM
   demo should not be part of it.

## Sources

Checked on 13 December 2026. Rules change, so check again before relying on them.

- [Razorpay partnership agreement, Schedule II](https://razorpay.com/partnership-services-and-collection-facilitation-agreement/)
- [WhatsApp Business Messaging Policy](https://business.whatsapp.com/policy) (dated 23 September 2026)
- [Government note on the data protection rules](https://pib.gov.in/PressReleasePage.aspx?PRID=2190655)
- [Taxmann on the timeline of those rules](https://www.taxmann.com/post/blog/analysis-indias-dpdp-act-and-rules/)
- [2026 guidelines for crypto service providers](https://www.mondaq.com/india/financial-services/1734190/update-aml-cft-guidelines-for-reporting-entities-providing-services-related-to-virtual-digital-assets-2026). They do not say how test networks are treated.
