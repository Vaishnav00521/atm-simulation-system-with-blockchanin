# Global ATM

A demonstration bank with a cash-machine style web interface: withdrawals and transfers on a
PostgreSQL ledger, scheduled payments, statements, fraud alerts and a read-only assistant.

**The money is simulated.** It is built the way a real system would be, but it is not one:
see [Limitations](#limitations).

## Highlights

- **Double-entry ledger.** Every movement is two entries that add to zero, written under row locks.
  A request sent twice moves money once, and a balance cannot go negative.
- **Tamper evident.** Entries form a SHA-256 hash chain, checked on a schedule against a copy of
  the latest hash kept outside the database. The API's database account cannot rewrite history.
- **Approval for money leaving.** A passkey or authenticator code, bound to the amount and
  recipient, usable once.
- **Protection.** Daily and weekly limits, rate limits, temporary blocking of attacking addresses,
  fraud alerts, a ten minute idle timeout, an append-only audit log, encrypted columns and backups.
- **Read-only assistant** that answers about your own balance and history.

```
React app (Vite) ──HTTPS──▶ Spring Boot API ──▶ PostgreSQL
       ▲                        │
       └──── STOMP /ws ─────────┘
```

Java 21, Spring Boot 3.5, PostgreSQL 17, Flyway, React 19, Vite, Tailwind, Playwright.

## Quick start

Needs Docker.

```bash
cp .env.example .env   # set DB_OWNER_PASSWORD, DB_PASSWORD, JWT_SECRET and VAULT_AES_KEY
docker compose up --build
```

Open <http://localhost:5173> and register. New accounts receive play money. To withdraw or
transfer, first add a passkey or an authenticator app in Settings.

`docker compose down` keeps the data; `docker compose down -v` deletes it.

For development without rebuilding images:

```bash
docker compose up -d db     # PostgreSQL on localhost:5432
cd backend && ./mvnw spring-boot:run   # API on http://localhost:8081
npm install && npm run dev  # web app on http://localhost:5173
```

All settings are described in [docs/SETUP.md](docs/SETUP.md).

## Tests

```bash
(cd backend && ./mvnw verify)   # API; needs Docker
npm run lint --workspace=frontend && npm run build
```

Browser and load tests, and what each proves: [docs/TESTING.md](docs/TESTING.md).

## Documentation

| Document | Read it for |
| --- | --- |
| [Product requirements](docs/PRD.md) | What the product is and must do |
| [Design](docs/DESIGN.md) | Screens, flows and visual language |
| [Architecture](docs/ARCHITECTURE.md) | How the parts fit and how money moves |
| [Database](docs/DATABASE.md) | Tables, grants, migrations and the hash chain |
| [API](docs/API.md) | Every endpoint, error and rate limit |
| [Implementation](docs/IMPLEMENTATION.md) | The five phases, their results and what is left |
| [Frontend plan](docs/FRONTEND_PLAN.md) | The redesign of both web apps, with motion and 3D: plan and status |
| [Enhancement plan](docs/ENHANCEMENT_PLAN.md) | Next features for both apps: controls, insights, risk scoring, automatic reminders; what is built so far |
| [Setup](docs/SETUP.md) | Install, configure and deploy |
| [Feature development](docs/FEATURE_DEVELOPMENT.md) | How to change the project safely |
| [Authentication and security](docs/SECURITY.md) | Sign-in, approvals, data protection and limits |
| [MCP](docs/MCP.md) | Connecting AI coding tools |
| [Integrations](docs/INTEGRATIONS.md) | Outside services and what is sent to them |
| [Testing and QA](docs/TESTING.md) | Test suites and release checks |
| [Debugging](docs/DEBUGGING.md) | Common errors and how to investigate |
| [Backup and restore](docs/BACKUP_AND_RESTORE.md) | Encrypted backups and the restore drill |
| [AGENTS.md](AGENTS.md) | Rules for AI coding agents |

## Layout

```text
atm-blockchain/
├── backend/                 Spring Boot API
│   ├── src/main/java/…      code, one package per feature
│   ├── src/main/resources/  settings, assistant messages, migrations (db/migration/)
│   ├── src/test/            API tests, in the same feature packages
│   ├── db/init/             creates the application's database account
│   ├── Dockerfile
│   └── pom.xml, mvnw
├── frontend/                React web app
│   ├── src/                 api, components, context, hooks, i18n, lib, pages
│   ├── e2e/                 browser tests
│   └── Dockerfile, nginx.conf
├── docs/                    documentation
├── loadtest/                k6 test for a staging copy
├── scripts/                 encrypted backup and restore
├── docker-compose.yml       the whole application on one machine
└── .env.example             settings; copy to .env
```

## Limitations

- All money is simulated: deposits and cash dispensing are pretend.
- No identity checks, card networks or bank connections.
- One hash chain covers the whole ledger, so money is written one payment at a time.
- The checkpoint file protects against changes to the database only. Someone who controls both
  the server and the database can rewrite both.
- Rate limits, blocked addresses and pending passkey challenges are held in memory, so run one
  instance of the API.
- Someone who loses their only passkey can still sign in with the password, but cannot move
  money: nobody can remove the passkey for them yet. Adding an authenticator app too avoids this.
- Translations cover the navigation and assistant only, and other than English have not been
  checked by native speakers.
- Capacity has not been measured on this version.

## Author

Vaishnav
