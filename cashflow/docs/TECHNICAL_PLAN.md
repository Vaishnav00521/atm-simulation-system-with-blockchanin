# Technical plan

Written 2026-12-13. Read [PRODUCT_PLAN.md](PRODUCT_PLAN.md) first. Section 9 is the Phase 1 backlog.

## 1. Principles

1. **Never hold money.** No balances owed to users, no wallets. Payments go buyer → supplier through
   the supplier's own gateway account or UPI ID; we only record and confirm them.
2. **Legal rules are data, not code scattered around.** One rules engine, versioned, dated and tested
   against examples a CA has checked.
3. **Every business's data is separate.** Each row belongs to one business, and tests prove that one
   business can never read another's.
4. **Outside services sit behind interfaces.** Swapping a WhatsApp, SMS or GST provider means one new
   adapter, nothing else.
5. **Side effects go through an outbox.** Messages, webhooks and outside calls are queued in the same
   database transaction as the change that causes them, retried safely and never sent twice.
6. **One deployable application** with clear modules. Split it only when load or team size demands it.
7. **Boring, proven technology.**

## 2. Architecture

```
 Phone browser (PWA)        WhatsApp user           Buyer's accounts team
        │                        │                          │
        ▼                        ▼                          ▼
 ┌──────────────────────── Spring Boot application ────────────────────────┐
 │ identity · business · parties · invoicing · rules · reminders ·          │
 │ payments · recovery · buyer · gst · assistant · reporting · audit        │
 │                     outbox worker · scheduler                            │
 └───────┬──────────────┬──────────────┬──────────────┬─────────────────────┘
         ▼              ▼              ▼              ▼
     PostgreSQL     File storage    Redis (later)   Adapters ──▶ payment gateway, WhatsApp provider,
     (main data)    (PDFs, proof)   (rate limits,               SMS provider (DLT), GST provider,
                                     sessions)                  Tally import, Bhashini, LLM,
                                                                TReDS / lenders (Phase 4)
```

### Stack

| Part | Choice | Why |
| --- | --- | --- |
| Backend | Java 21, Spring Boot 3.5 | Same as the ATM project, whose security and tests carry over |
| Database | PostgreSQL 16, Flyway migrations | Row-level security available as a second guard on separation; JSON columns for provider payloads |
| Files | S3-compatible storage in an Indian region | Invoices, delivery proof, case files |
| Frontend | React, Vite, TanStack Query, react-i18next, installable PWA | Same as the ATM project; works on cheap Android phones |
| Messaging | WhatsApp Business API provider; SMS provider with DLT registration | Required channels in India |
| Payments | A payment gateway's payment links and webhooks (Razorpay, Cashfree or similar), or a plain UPI link to the supplier's UPI ID | The supplier's own account receives the money |
| PDFs | PDFBox, with an Indian-language font (Noto) | Hindi and other scripts on invoices and case files |
| Hosting | A cloud region in India (Mumbai or Hyderabad) | Keeps data in India, low latency |
| CI | GitHub Actions: tests, lint, build, secret scan, dependency audit | Already set up in the ATM project |

**Postgres instead of MySQL:** the ATM project uses MySQL. For a new product, PostgreSQL's row-level
security gives a second wall between businesses. If the team prefers MySQL, separation rests on the
application layer and its tests alone.

## 3. Modules (Java packages)

| Package | Owns | Phase |
| --- | --- | --- |
| `identity` | Users, phone OTP, passkeys, sessions, roles | 1 |
| `business` | Businesses (tenants), Udyam details, members, settings, subscription | 1 |
| `parties` | Buyers and suppliers a business deals with, contacts, agreements | 1 |
| `invoicing` | Invoices, lines, PDFs, imports | 1 |
| `rules` | Legal due dates and interest; rule sets with versions | 1 |
| `reminders` | Templates, schedules, sending, delivery status, opt-out | 1 |
| `payments` | Payment links, gateway webhooks, manual payments, allocation to invoices | 1 |
| `recovery` | Case files, evidence, interest statements, case tracking | 1 simple, 2 full |
| `reporting` | Dashboard figures, statements, exports | 1 |
| `audit` | Append-only record of every important action | 1 |
| `gst` | GSTIN checks, e-invoice (IRN), IMS matching | 2–3 |
| `buyer` | Supplier list, Udyam checks, payables calendar, audit report, invitations | 3 |
| `assistant` | WhatsApp and in-app assistant (proposes, never acts alone) | 3 |
| `procurement` | GeM help, tender alerts | 3 |
| `finance` | Partner hand-offs: TReDS, lenders, consent records | 4 |
| `forecast` | Cash-in forecasts, buyer payment behaviour | 4 |
| `common` | Errors, money, time, IDs, outbox, idempotency | 1 |

Modules talk through Java interfaces and application events, never by reaching into each other's tables.

## 4. Data model (Phase 1)

Every table except `users` has `business_id`, and every query filters on it. Money is `NUMERIC(14,2)`
in rupees, never floating point. Times are stored in UTC and shown in Indian time.

| Table | Main columns | Notes |
| --- | --- | --- |
| `users` | id, phone (unique, verified), name, language, created_at | One person can belong to several businesses |
| `businesses` | id, legal_name, trade_name, gstin, udyam_number, udyam_category (micro/small/medium), activity (manufacturing/services/trading), state, upi_id, plan | Category and activity decide whether the 45-day law applies |
| `memberships` | business_id, user_id, role (owner/staff/accountant/viewer) | Permissions follow the role |
| `parties` | id, business_id, kind (buyer/supplier), name, gstin, udyam_number, contact phone and email, language, notes | |
| `agreements` | id, business_id, party_id, written (bool), payment_days, document_file, valid_from, valid_to | Payment terms with this party, for the rules engine |
| `invoices` | id, business_id, party_id, number (unique per business), issue_date, delivery_date, accepted_date, objection_date, objection_cleared_date, subtotal, tax, total, status, due_date, rule_set_version | Due date is stored with the rule version that produced it |
| `invoice_lines` | invoice_id, description, hsn_sac, quantity, unit_price, tax_rate, amount | |
| `payments` | id, business_id, party_id, amount, received_at, method, source (gateway/manual), gateway_reference, proof_file, status | Gateway references are unique, so a repeated webhook changes nothing |
| `allocations` | payment_id, invoice_id, amount | One payment can settle several invoices, and the reverse |
| `reminder_schedules` | id, business_id, party_id or invoice_id, steps (JSON), paused | |
| `messages` | id, business_id, invoice_id, channel, template_id, language, to, status, provider_id, sent_at, delivered_at, read_at | Kept as evidence for case files |
| `templates` | id, channel, purpose, language, version, body, approved_by, approved_at, provider_template_id | Only approved versions can be sent |
| `cases` | id, business_id, party_id, status, opened_at, filed_at, reference, outcome, recovered_amount | |
| `case_items` | case_id, kind (invoice/po/delivery/agreement/message/payment/note), ref_id, file | |
| `consents` | id, user_id or party_id, purpose, given_at, withdrawn_at, text_version | For the data protection law and WhatsApp opt-in |
| `audit_events` | id, business_id, actor, action, target, details, ip, at | Append-only |
| `outbox` | id, kind, payload, status, attempts, next_attempt_at, last_error | Same pattern as the ATM project's chain outbox |
| `idempotency_keys` | business_id, key, request_hash, response, created_at | Every request that creates something |

## 5. The rules engine

The heart of the product, and where mistakes would hurt customers.

**Inputs:** the supplier's category and activity, whether the buyer has a written agreement and its
payment days, delivery date, acceptance or objection dates, payments received.

**Outputs:** whether the law applies; the legal due date; the interest due on any date; an explanation
in plain words ("Due 14 March: 45 days after acceptance on 28 January, as agreed in writing").

**How it is built:**
- A `RuleSet` with a version and the dates it is valid for, so old invoices keep the rules that applied
  when they were issued.
- Each rule is a small pure function with no database access, easy to test.
- The RBI bank rate is a dated table, updated when RBI changes it, with an alert if it is older than expected.
- **Test cases come from the CA:** a spreadsheet of real-looking examples with the answers the CA expects.
  Each becomes an automated test. The engine ships only when all pass and the CA signs the list.
- If the law does not apply (trader, medium enterprise, not registered), the invoice uses the agreed
  terms only, and no reminder mentions the law.

**Draft understanding, to be confirmed by the CA before any code relies on it:** with a written
agreement, payment is due on the agreed date, at most 45 days after the day of acceptance; without one,
within 15 days of the day of acceptance. Goods count as accepted on delivery unless the buyer objects
within 15 days. Late payment carries compound interest with monthly rests at three times the RBI bank rate.

## 6. Integrations

Each one is an interface in `common` with one adapter per provider and a fake adapter for tests.

| Interface | Phase | Notes |
| --- | --- | --- |
| `OtpSender` | 1 | SMS with a DLT-registered template; limited per phone and per IP |
| `MessageChannel` (WhatsApp, SMS, email) | 1 | Only approved templates; delivery status by webhook; honour opt-out; no messages at night |
| `PaymentLinks` | 1 | Create a link that pays into the **supplier's** account; webhooks verified by signature; repeated webhooks ignored |
| `InvoiceImport` (Excel, CSV, Tally) | 1 Excel, 2 Tally | Check every row and show errors before saving anything |
| `FileStore` | 1 | Private bucket; short-lived signed links; virus scan on upload |
| `GstProvider` | 2–3 | GSTIN lookup, e-invoice IRN, IMS through a licensed GST connection provider |
| `UdyamCheck` | 3 | Only through an official or licensed route; until then, the owner enters the number and uploads the certificate |
| `Translator`, `SpeechToText` | 3 | Bhashini |
| `LanguageModel` | 3 | Proposes actions only; no customer names or numbers beyond what the task needs |
| `FinancePartner` | 4 | TReDS platforms and lenders; consent recorded first |

**Payment confirmation:** an invoice is "paid" only from a verified gateway webhook or from a manual
entry by a member, marked as manual with optional proof. A screenshot alone never marks it paid.

## 7. Security and privacy

**Carried over from the ATM project:**
- Short-lived access tokens kept in memory; a rotating refresh cookie; sessions stored in the database
- Rate limits; confirmation before sensitive changes; passkeys
- Encrypted sensitive columns; audit trail; RFC 7807 errors that reveal nothing internal
- CSP and security headers; secret scanning; dependency audits

**New:**
- Phone OTP sign-in, limited per phone, per IP and per day; OTPs stored hashed, valid 5 minutes, usable once.
- Roles checked on the server for every request; separation between businesses enforced in the
  repository layer **and** by PostgreSQL row-level security, with tests that try to cross over.
- Webhooks: signature checked, timestamp window, idempotent processing.
- Uploads: type and size limits, virus scan, stored privately, served through expiring links.
- Alerts when a business's UPI ID or bank details change: confirmation by OTP, notice to the owner and,
  for invoices already sent, to the buyer.
- Data protection law: a privacy notice in plain language and Indian languages, consent recorded with
  its text version, data used only for the stated purpose, export and deletion on request, a breach
  plan, and a named person responsible.
- Data in India; backups encrypted, daily, tested by restoring them every month.
- An outside security test before the first paying customer.

## 8. Operations

| Area | Plan |
| --- | --- |
| Environments | Local (Docker Compose), staging, production; staging uses fake providers or sandboxes |
| Deployment | Container image from CI; database migrations run at start; quick rollback to the previous image |
| Monitoring | Health checks, error tracking, logs with a request ID, alerts for failed messages, webhooks and outbox backlog |
| Business alerts | Messages failing, gateway webhooks stopping, the RBI bank rate unchanged for too long |
| Backups | Daily database backups and file versioning; monthly restore test |
| Support | In-app help in Hindi and English; WhatsApp support number; issues tracked |

**Rough monthly running cost, Phase 1 pilot:** a small cloud server and managed database, storage, a
domain, and messages for about 10 suppliers. Expect a few thousand rupees a month; get real quotes from
providers before Phase 1, because message prices dominate as use grows.

## 9. Phase 1 backlog

Target: 10 pilot suppliers using it every week within 3 months. Each item is done when its tests pass,
it works in Hindi and English, and it works on a low-end Android phone.

| # | Item | Done when |
| --- | --- | --- |
| 1 | **Project setup**: new repository, modules from the ATM project, PostgreSQL, CI, Docker Compose, staging | A blank app deploys to staging from CI |
| 2 | **Sign-in with phone OTP**, sessions, passkeys optional | A new user signs up in under a minute; limits block repeated OTP requests |
| 3 | **Business set-up**: name, GSTIN, Udyam number and category, activity, UPI ID, language; invite staff | Owner and staff see the same business; staff can't change payment details |
| 4 | **Buyers**: add, import from Excel, record agreement and terms | Each buyer shows which payment rule applies and why |
| 5 | **Rules engine** with CA test cases | All CA examples pass; CA has signed the list |
| 6 | **Invoices**: create, edit until sent, PDF in Hindi or English, import from Excel | An invoice shows its legal due date and explanation |
| 7 | **Payment links** and verified webhooks; manual payments; allocation to invoices | A test payment in the gateway's sandbox marks the invoice paid exactly once |
| 8 | **Reminders**: approved templates in 2 languages, schedule per buyer, quiet hours, opt-out, delivery status | A reminder reaches a test phone by WhatsApp and SMS; a repeat run sends nothing twice |
| 9 | **Dashboard**: owed, overdue, due this week, by buyer and age; statement PDF | Figures match the ledger in tests |
| 10 | **Simple case file**: one PDF with invoice, agreement, reminders with times, payments and interest | A lawyer has reviewed the layout and wording |
| 11 | **Audit trail and data export** | Every change to invoices, payments and payment details is recorded; a business can download all its data |
| 12 | **Legal pages**: terms, privacy notice, consent screens | Lawyer has approved them |
| 13 | **Operations**: monitoring, backups, restore test, error tracking | A restore from backup has been done on staging |
| 14 | **Security review** of the whole flow, then fixes | No open high-severity findings |
| 15 | **Pilot support**: onboarding guide, WhatsApp support, weekly check-in notes | All 10 pilot suppliers onboarded |

**Out of Phase 1:** GST e-invoices, Tally import, buyer side, assistant, financing, Android app.

## 10. What comes from the ATM project

| Take | From | Changes needed |
| --- | --- | --- |
| Sessions, refresh cookies, passkeys, TOTP, rate limits, password confirmation | `auth/` | Add phone OTP; keep passkeys and TOTP as options |
| Security config, CORS, CSP, client IP handling | `config/`, `common/` | Little |
| Error format, request IDs, logging | `common/`, `exception/` | Little |
| Encrypted columns and key rotation | `security/` | Little |
| Outbox and retries | `chain/ChainOutbox` | Make it general |
| Idempotency keys | `payment/` | Reuse the pattern |
| Ledger and locking | `account/`, `payment/` | Use for invoice and payment allocation, not balances |
| PDFs and CSV | `service/PdfReceiptService`, `export/` | Indian-language fonts |
| Assistant that only proposes | `assistant/` | New commands and channels |
| Frontend session, API client, query setup, i18n | `atm-global-frontend/src` | New screens |
| Tests, Testcontainers, Playwright, CI, gitleaks | `src/test`, `e2e/`, `.github/` | Same approach |

**Leave behind:** blockchain, contract, wallet, cash simulation, Network, Bridge and Contracts pages.

**Before copying:** finish the ATM project's own open security tasks first.

## 11. Decisions still open

| Decision | Recommendation | Decide by |
| --- | --- | --- |
| Product name | Short, easy in Hindi and English, domain available, not taken by another business | Before Phase 1 |
| PostgreSQL or MySQL | PostgreSQL | Start of Phase 1 |
| Payment gateway, WhatsApp provider, SMS provider | Compare price, sandbox quality and support; pick one each | Start of Phase 1 |
| Cloud provider | Any with an Indian region and managed PostgreSQL | Start of Phase 1 |
| First industrial cluster | One you can visit weekly | End of Phase 0 |
| Pricing | Test the guesses with pilot users | End of Phase 1 |
