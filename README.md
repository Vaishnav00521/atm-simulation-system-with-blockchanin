# Dueflow (working name)

Helps India's micro and small businesses get paid on time: record invoices, see when each one is
legally due, remind buyers, record payments and keep the evidence if a buyer does not pay.

**The app never holds anyone's money.** A buyer pays the seller directly through UPI.

**Status: an early build for trials on one computer. It is not ready for real users.**
See [what is missing](#what-is-missing).

## What works

- A public front page that says what the app does, with sign-in on it.
- Sign in with a mobile number and a 6-digit code.
- Business profile with Udyam details and a UPI ID. Invite staff or viewers.
- Buyers, invoices, part payments, reversing a wrong entry, buyer objections.
- [Import buyers and invoices from Excel](#importing-from-excel).
- Due date for each invoice, with the reason in plain words, and an interest estimate.
- Reminders written in English or Hindi, sent from your own WhatsApp or SMS app.
- A payment page for the buyer with a UPI button and QR code.
- A case file for each invoice that you print or save as PDF.
- Dashboard: money owed, overdue, how late, who owes most, reminders to send today.
- How each buyer has paid before ("paid late 3 of 4 times, 18 days on average"), from your own
  invoices only. Today's reminders ask first those who most often pay late.
- A 12-week estimate of money coming in, placing each open balance on its due date plus how late
  that buyer usually pays. It says it is an estimate.
- "Send today's reminders": each reminder in turn, with the button that opens WhatsApp or the
  messages app and "I sent it". Faster, not automatic: every message still needs your tap, and
  leaving halfway keeps what was marked sent.

Each of the last three has a switch (`FEATURE_PAYMENT_RECORD`, `FEATURE_FORECAST`,
`FEATURE_REMINDER_PASS`, all on unless set to `false`), described in [docs/DEPLOY.md](docs/DEPLOY.md).
- Download all your business data.

## Look and feel

Ivory and deep emerald, with a little brass. Text is larger than usual, for reading on a phone.
On a wide screen the four places sit in a bar at the top; on a phone, at the bottom.

- **The front page's 3D scene** (paper invoices becoming coins) is drawn only where the browser
  has WebGL 2, motion is not turned off, data saver is off and the device has 4 GB of memory or
  more. Everywhere else a still picture takes its place, and it also does if the scene runs
  slowly. The amounts in it are made up.
- **The buyer's payment page** has no 3D or flourishes, so that it loads fast and looks
  trustworthy.
- With **reduced motion** turned on, movement becomes a short fade.
- Fonts are served by the app itself; nothing is fetched from another site.

## Importing from Excel

Open **Invoices** or **Buyers**, then **Import from Excel**. Download the template, fill its
Buyers and Invoices sheets, and upload it.

- You see a preview with each due date before anything is saved.
- A row with a problem is named with its row number and left out; the other rows can still be saved.
- Buyers are matched by name and invoices by number. What is already saved is never changed, so
  uploading a corrected file again does not add anything twice.
- Part payments go in *Amount received* and *Received on*.
- At most 1,000 rows on each sheet, and 2 MB.

Other layouts, such as a Tally export, must be copied into the template. The reasons shown for
problem rows are in English only.

## Run it with Docker

Needs Docker Desktop.

```sh
cp .env.example .env      # then fill in DB_PASSWORD and OTP_PEPPER
docker compose up -d --build
```

Open <http://localhost:8095>. No SMS service is connected yet, so the sign-in code appears on the
screen. Stop with `docker compose down`; add `-v` to also delete the data.

This is a trial setup. For a public server (HTTPS, SMS, backups), see [docs/DEPLOY.md](docs/DEPLOY.md).

## Run it for development

Needs Java 21 or newer and Node 20.19 or newer.

```sh
./mvnw spring-boot:run            # API on port 8090, data kept in ./data
cd web && npm ci && npm run dev   # app on http://localhost:5180
```

### The interview page

With `npm run dev` running, <http://localhost:5180/interviews.html> shows the questions of
[the interview guide](docs/PHASE_0_INTERVIEWS.md) one card each: tick what you have asked, add
notes, and export a record sheet. It reads the guide itself, so editing the guide changes the page.
Notes stay in your browser and are never sent anywhere; export them, because clearing the browser's
data removes them. The page is not part of the built app.

## Tests

```sh
./mvnw verify                     # rules, API and access control; also PostgreSQL if Docker is running
cd web && npm run lint && npm run build && npm run check:size
./mvnw package -DskipTests && cd web && npx playwright install chromium && npm run test:e2e
BASE_URL=http://localhost:8095 npm run test:e2e   # in web/, against the Docker copy
npm run test:visual                               # in web/: screenshots; needs Docker
```

- `check:size` fails when the first download, the fonts or the 3D code grow past their limits.
- The browser tests include the screens without WebGL and with motion off, an automatic
  accessibility check, and phone checks: no sideways scrolling or zooming.
- The screenshot tests compare the main screens with the images in `web/e2e/visual/__screenshots__/`,
  using a made-up business, so they need no API. After an intended change run
  `npm run test:visual -- --update-snapshots` and look at the images.

## The payment-law rules are drafts

The due dates and interest follow our reading of the MSMED Act. **No chartered accountant or
lawyer has checked them.** Until one does:

- the app labels legal results as drafts, and reminders do not mention the law;
- the RBI Bank Rate list in [application.properties](src/main/resources/application.properties)
  is incomplete, so interest estimates may be wrong.

Set `RULES_CONFIRMED=true` only after that review.

## What is missing

From the [Phase 1 plan](docs/TECHNICAL_PLAN.md):

| Missing | Waiting on |
| --- | --- |
| A real SMS provider for sign-in codes (the sender is built, [settings](docs/DEPLOY.md)) | A provider account and DLT registration |
| Payment gateway that marks invoices paid automatically | Choosing a provider |
| Reminders sent automatically, with delivery status and quiet hours | WhatsApp and SMS provider |
| CA-checked rule examples | A chartered accountant |
| Checked terms and privacy notice ([drafts](docs/legal)), shown in the app with consent | A lawyer |
| Importing a Tally export as it is | Building it |
| Editing an invoice (today: cancel and enter it again, under a new number) | Building it |
| Invoice PDF and buyer statement PDF | Building it |
| One payment spread across several invoices | Building it |
| Passkeys; database row-level security | Building it |
| A real server, off-site copies of backups, monitoring ([guide](docs/DEPLOY.md)) | A host and a domain |
| Independent security review ([first pass](docs/SECURITY_REVIEW.md)), Hindi review by a native speaker, pilot suppliers | People |

## Layout

| Folder | Contents |
| --- | --- |
| `src/main/java/app/cashflow` | API (Spring Boot). The law is in `rules/` |
| `src/main/resources/db/migration` | Database schema (Flyway) |
| `web/` | App (React) |
| `docs/` | Product plan, technical plan, interview guide, deployment, security check, legal drafts |
| `ops/`, `docker-compose.prod.yml` | HTTPS, backups and restore for a public server |
