# Cash-flow platform for India's small businesses

Working name, to be replaced. Plan written 2026-12-13.

**In one sentence:** one place where India's small manufacturers and service businesses send invoices,
get paid on time, recover overdue money, stay GST-compliant and borrow against what they are owed,
and where their large buyers stay within the law on paying them.

| Document | For | Contents |
| --- | --- | --- |
| [PRODUCT_PLAN.md](PRODUCT_PLAN.md) | Founders, advisers, investors | The problem and evidence, users, modules, business model, roadmap, risks |
| [TECHNICAL_PLAN.md](TECHNICAL_PLAN.md) | Developers | Architecture, data model, integrations, security, the Phase 1 backlog |
| [PHASE_0_INTERVIEWS.md](PHASE_0_INTERVIEWS.md) | Whoever runs the interviews | Who to talk to, interview guides, questions for the CA and the lawyer, go/no-go rules |

## Status

| Phase | State |
| --- | --- |
| 0. Talk to suppliers and buyers | Not started: **start here** |
| 1. Get-paid core and pilot | Waiting for Phase 0 |

No code is written for this product yet. It will reuse parts of the ATM project in this repository
(sign-in, security, ledger, outbox, PDFs, tests, CI); see [TECHNICAL_PLAN.md](TECHNICAL_PLAN.md#10-what-comes-from-the-atm-project).

## Rules for this plan

- **Evidence before building.** Each phase starts only when the one before has met its target.
- **Never hold customers' money.** Payments go from buyer to supplier directly; financing comes only from licensed partners.
- **A professional checks every legal statement** before it reaches a customer: in a reminder, a case file or a report.
- Figures from research are dated and sourced. Many come from news reports that quote official data:
  check the original before quoting one in a pitch.
