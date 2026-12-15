# Product plan

Written 2026-12-13. Research figures are as found in December 2026; see [Sources](#sources).

## 1. The problem

India's micro and small businesses do the work, send the invoice and then wait. While they wait they
borrow at high rates, delay their own suppliers, or stop hiring.

| Fact | Figure | Source |
| --- | --- | --- |
| Money owed to small businesses and paid late | About ₹8.1 lakh crore | Economic Survey, via Business Standard |
| Overdue money on the government's old complaint portal (Samadhaan) still unpaid | ₹22,097 crore of ₹55,244 crore filed, to December 2025 | YourStory / Ministry data |
| Cases on the new online dispute portal (ODR) | 14,814 registered, 26 resolved, by 10 March 2026 | YourStory / Ministry statement |
| Registered small businesses that have ever borrowed from a formal lender | 3.6 crore of 8.7 crore | SIDBI MSME Pulse, July 2026 |
| Credit gap of small businesses | About ₹30 lakh crore (24% of need); 35% for women-owned firms | SIDBI–CRISIL |
| Small businesses naming compliance costs as a problem | 37% | WTC Mumbai survey 2026 |

The law is on the supplier's side, but it is hard to use:

- **The MSMED Act** sets the payment deadline for goods and services bought from a registered micro or
  small enterprise: the agreed date, never more than 45 days after acceptance, or 15 days when nothing
  was agreed. Late payment carries compound interest at three times the RBI bank rate. A supplier can
  take the buyer to the state's MSME council, now through the online dispute portal.
- **Since April 2024 the income-tax law** (section 43B(h) of the old Act) lets a buyer deduct a payment
  to such a supplier only in the year it is actually paid, if it is paid late. Buyers have a tax reason
  to pay on time.
- Both apply to suppliers registered on **Udyam** as **micro or small** enterprises that **make goods or
  provide services**. Retail and wholesale traders are excluded, and medium enterprises are reported to
  be excluded from the tax rule.

Suppliers rarely use these rights. The Economic Survey notes that they fear losing the customer, and
the dispute portal resolves few cases.

> **To confirm with a CA (see [Phase 0](PHASE_0_INTERVIEWS.md#questions-for-the-ca)):** the new
> Income-tax Act took effect in April 2026, so the section number has probably changed; how "acceptance"
> is counted; and the current RBI bank rate.

## 2. Who it is for

| User | Who | What they want |
| --- | --- | --- |
| **Supplier** (first customer) | Micro or small manufacturer or service business, registered on Udyam, selling to other businesses. Fabrication, packaging, printing, components, IT and staffing services, contractors | Get paid on time without spoiling the relationship |
| **Owner's helpers** | Accountant, family member, staff | Enter invoices, follow up, prepare files |
| **Buyer** (second customer) | Accounts or finance team of a mid-size or large company that buys from small suppliers | Pay small suppliers within the legal limit, keep the tax deduction, pass the tax audit |
| **CA** (channel) | Chartered accountant serving many small businesses | Clean records from clients; a reason to recommend a tool |
| **Partners** | Payment gateway, WhatsApp and SMS providers, GST connection provider, invoice-financing platforms, lenders | Volume and well-prepared customers |

**Not for, at first:** retail shops and traders (not covered by the 45-day law), consumers, medium
enterprises.

**First region:** one industrial cluster you can visit in person, chosen in Phase 0. Expand to other
clusters, then other states, once the first works.

## 3. What makes it different

| Existing tools | What they do | What they miss |
| --- | --- | --- |
| Ledger apps (Khatabook, OkCredit) | Record dues, send reminders; free | Nothing about the law, recovery or buyers. Loss-making: Khatabook lost ₹116 crore in FY24, OkCredit ₹23 crore in FY25 |
| Billing and accounting (Vyapar, Tally, Zoho) | Invoices, GST, accounts | Collections and recovery are an afterthought |
| Government portals (dispute portal, TReDS, GeM) | Powerful but separate, form-heavy, slow | Help to use them; joining them up |

This platform is different in three ways:

1. **The law is built in.** Every invoice has its legal deadline and interest, and every reminder says so
   politely.
2. **Recovery done properly.** When reminders fail, a complete, time-stamped case file ready for the
   dispute portal.
3. **Both sides.** Buyers use it to stay compliant and invite their suppliers. Suppliers invite their
   buyers. Each side brings the other, and a free ledger app can't copy this easily.

## 4. Modules

Built in the order of the [roadmap](#7-roadmap). Each module stands on the ones before it.

### 4.1 Get paid (core, Phase 1)

- Create GST-ready invoices, or import them from Excel or Tally.
- Record for each buyer whether a written agreement exists and its payment terms.
- **Legal due date and interest** on every invoice, calculated by a rules engine that a CA has checked.
- Reminders by WhatsApp and SMS, in the buyer's language, on a schedule the owner controls: polite
  before the due date, firmer after. Every template is approved by a professional.
- A UPI payment link in each reminder. The money goes **straight to the supplier**.
- **Payment confirmation from the gateway**, never from a screenshot, and part-payment matching.
- A dashboard: owed, overdue, due this week, by buyer and by age.
- Statements of account for a buyer, as PDF.

### 4.2 Recovery (Phase 1 simple, Phase 2 full)

- **Case file** for an overdue invoice: invoice, purchase order, delivery proof, agreement, every
  reminder with its time, payments received and the interest due.
- **Interest calculator** under the MSMED Act, with the bank rate kept up to date.
- A step-by-step guide to filing on the online dispute portal, with each field prepared for the owner
  to copy and submit. We do not file on their behalf unless the portal and the law allow it.
- A legal notice drafted by a **partner lawyer**, never by the software alone.
- Case tracking: dates, documents asked for, outcome, money recovered.

### 4.3 Buyer compliance (Phase 3)

- Import the supplier list; check each supplier's Udyam registration and category.
- A payables calendar warning before each legal deadline.
- A year-end report of payments to micro and small suppliers, in the form the tax audit needs.
- Invite suppliers to receive payment updates on the platform. This is how the network grows.
- Priced per company: the highest-paying customer.

### 4.4 GST made simple (Phase 2 basics, Phase 3 more)

- Invoices with the right GST fields; export to Tally and for the CA.
- E-invoices (IRN) through a **licensed GST connection provider**, for firms above the e-invoicing
  threshold (₹5 crore turnover; a cut to ₹2 crore is proposed but not notified).
- Matching purchase invoices in GST's Invoice Management System (IMS): accept, reject or query.

### 4.5 Financing through licensed partners (Phase 4)

- Help to register on an RBI-licensed invoice-financing platform (TReDS), then send accepted invoices
  there to be paid early. Since June 2026 central public-sector companies must pay small suppliers
  through TReDS.
- Working-capital offers from licensed lenders, using invoice history shared with the owner's consent,
  for example through the Account Aggregator system.
- **The platform never lends and never holds money.** Earning from loan referrals brings duties under
  RBI's digital lending rules; take legal advice first.

### 4.6 Government orders (Phase 3)

- Help with registering on GeM, the government marketplace, where small businesses win about 45% of orders.
- Tender alerts matched to the business, and a document checklist for each bid.
- Delivered orders flow into invoices, reminders and financing.

### 4.7 Assistant on WhatsApp (Phase 3)

- Text or voice in Hindi, Marathi, Gujarati and English first: "Who owes me money this week?", "Send
  Sharma Traders a reminder", "Invoice of ₹45,000 to Mehta Industries".
- **It only proposes; the owner confirms every action**, as with the ATM project's assistant.
- Indian-language speech and translation from Bhashini; a large language model to understand requests.

### 4.8 Forecasts and buyer insights (Phase 4)

- Expected money in over 30, 60 and 90 days, from each buyer's actual payment history.
- "This buyer pays 20 days late on average; ask for an advance."
- Only from the owner's own data. Figures across businesses only with consent, aggregated and without
  names. **No public list of bad payers:** it invites defamation claims and breaks data protection law.

### 4.9 Trust and security (all phases)

Sign-in with phone OTP and optional passkeys, roles for staff, audit trail, encrypted sensitive fields,
data kept in India, compliance with the Digital Personal Data Protection Act, alerts when a buyer's or
supplier's bank details change (a common fraud), and an easy way to export and delete data.

## 5. Business model

To be tested with pilot users. Figures are starting guesses.

| Who pays | What | Starting guess |
| --- | --- | --- |
| Supplier | Free: a few invoices a month. Paid: unlimited, WhatsApp reminders, staff, Tally | ₹299–999 a month |
| Supplier | Recovery case file with lawyer's notice | A fee per case, or a small share of money recovered if the law allows |
| Buyer | Compliance dashboard and audit report | ₹5,000–50,000 a year by number of suppliers |
| CA | Dashboard across clients | Free; CAs bring customers |
| Partners | Financing referrals | Fees within RBI's rules, in Phase 4 |

**Main costs:** WhatsApp and SMS messages (charged per message or conversation), hosting, GST provider
fees, lawyer and CA time, and sales. Message costs must stay well below what a supplier pays.

## 6. Measuring success

| Kind | Measure |
| --- | --- |
| Impact | Rupees recovered for suppliers; days of waiting saved; cases resolved; invoices financed |
| Product | Share of invoices paid by the legal date; reminders that lead to payment; weekly active businesses |
| Business | Paying suppliers and buyers; suppliers brought in by each buyer; monthly revenue; customers who stay after 3 months |

Measure the baseline in Phase 0: how long each pilot supplier waits today.

## 7. Roadmap

| Phase | When | Build | Target to move on |
| --- | --- | --- | --- |
| **0. Evidence** | Weeks 1–3 | Nothing. 20 supplier and 5 buyer interviews; CA and lawyer answers | See [go/no-go](PHASE_0_INTERVIEWS.md#go-or-no-go) |
| **1. Get paid** | Months 1–3 | 4.1, simple case file, Hindi and English, phone-friendly web app | 10 pilot suppliers using it weekly; average wait measurably shorter |
| **2. Recover** | Months 3–6 | Full 4.2, GST basics 4.4, Tally import, payment-change alerts | First paying suppliers; first money recovered through a case file |
| **3. Network** | Months 6–12 | Buyer side 4.3, assistant 4.7, GeM help 4.6, more GST | One buyer brings 20 or more suppliers |
| **4. Finance** | Year 2 | Financing partners 4.5, forecasts 4.8, more languages and states | First invoices financed through a partner |

## 8. Team and funding

| Need | When | Who |
| --- | --- | --- |
| Building the software | From Phase 1 | You, with Claude doing most of the coding |
| Talking to customers and selling | From Phase 0 | You at first; a co-founder or salesperson from Phase 2 |
| CA adviser | From Phase 0 | Checks the rules engine, templates and reports |
| Lawyer | From Phase 0 | Terms, privacy policy, notices, financing rules |
| Customer support in local languages | From Phase 2 | Part-time at first |

**Funding:** run Phase 0 and 1 on very little money. After the pilot, look at incubators and government
startup schemes such as the Startup India Seed Fund Scheme (check current terms), then angel investors.
Pilot results, in rupees recovered, are what convince them.

**Company setup:** start as a sole proprietor; register a company before signing partners or taking
investment, and GST when required. Ask your CA.

## 9. Risks

| Risk | What we do |
| --- | --- |
| Suppliers fear angering buyers, so they don't send reminders | Polite templates; owner controls tone and timing; the buyer-side product makes on-time payment the buyer's own goal. Tested in Phase 0 |
| A wrong legal statement harms a customer | CA and lawyer approve every rule and template; rules engine with tests; legal wording versioned |
| Data leak | Security from the ATM project, encryption, least access, outside security test before launch, data protection compliance |
| Message costs too high | Prefer free channels where possible; limit messages per plan; measure cost per recovered rupee |
| A large competitor copies features | The two-sided network and recovery done well; move fast in one cluster |
| Financing rules | Partners only; legal advice before Phase 4 |
| Selling to companies is slow | Start with suppliers, who decide quickly; reach buyers through CAs and suppliers' introductions |
| Founder alone | Find a co-founder during Phase 1 |

## 10. What is not in scope

- Holding money, wallets, lending from our own funds.
- Cryptocurrency or blockchain: it adds nothing here and would make trust harder.
- Consumers and retail shops.
- A public list of businesses that pay late.

## Sources

- [Business Standard: ₹8.1 trillion of MSME payments delayed (Economic Survey)](https://www.business-standard.com/budget/news/delayed-payments-continue-to-hit-msmes-8-1-trillion-stuck-eco-survey-126012901139_1.html)
- [MARC: MSME report India 2026 (SIDBI figures)](https://pulse.marcglocal.com/insights/msme-report-india-2026/)
- [YourStory: the MSME dispute portal (September 2026)](https://yourstory.com/2026/09/msme-odr-portal-small-businesses-recover-delayed-payments)
- [PIB: Ministry of MSME release](https://pib.gov.in/PressReleasePage.aspx?PRID=2302977)
- [Cashfree: the 45-day rule](https://www.cashfree.com/blog/msme-45-days-payment-rule-section-43bh-explained/)
- [Business Standard: the 45-day rule](https://www.business-standard.com/finance/personal-finance/45-day-msme-payment-rule-impact-and-details-of-section-43b-h-explained-124032600333_1.html)
- [KNN: TReDS discounting reaches ₹3.47 lakh crore](https://knnindia.co.in/news/newsdetails/msme/msme-payment-reforms-gain-momentum-as-treds-discounting-reaches-rs-347-lakh-crore-cii)
- [RBI TReDS Directions, 2026](https://rbi.org.in/scriptS/BS_ViewMasDirections.aspx?id=13526)
- [Business Standard: lenders on RBI's lending network (ULI)](https://www.business-standard.com/finance/news/lenders-onboarded-on-uli-rises-to-64-from-36-last-year-125122900906_1.html)
- [Sahamati: Account Aggregator](https://sahamati.org.in/)
- [KNN: GeM, small businesses' share of orders in FY26](https://knnindia.co.in/news/newsdetails/msme/gem-crosses-rs-184-trillion-gmv-msmes-account-for-47-of-orders-in-fy26)
- [Tally: e-invoicing limit](https://tallysolutions.com/gst/e-invoicing-limit-india/)
- [Accountune: GST rules from April 2026](https://accountune.com/gst-new-rules-april-2026-small-business-india)
- [WTC Mumbai: MSME survey 2026](https://wtcmumbai.org/uploads/pdf/MSME_Survey_Report_2026.pdf)
- [RIS: MSME digitalisation report](https://www.ris.org.in/sites/default/files/Publication/MSME_Digitalisation_Report.pdf)
- [Indian Startup Times: Khatabook](https://www.indianstartuptimes.com/?p=24718)
- [Inc42: OkCredit FY25](https://inc42.com/buzz/tiger-global-backed-okcredit-narrows-fy25-loss-by-34-to-inr-23-cr/?login=1)
