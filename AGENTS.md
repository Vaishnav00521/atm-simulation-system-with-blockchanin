# Instructions for AI coding agents

Global ATM is a demonstration bank with **simulated money**: a Spring Boot API (Java 21) in
`backend/`, a React app in `frontend/`, PostgreSQL underneath. There is no blockchain, although the
Java package is still `com.global.atm_blockchain`.

Read [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) before changing code.

## Ask first

- Pushing, merging or anything on `main` (a push there deploys).
- Deploying, or sending any request or load to a deployed address.
- Deleting or resetting data, including `docker compose down -v`.
- Committing, unless you were asked to.
- Adding a dependency or an outside service.

If a request is unclear or disagrees with the code, ask. Do not guess.

## Never

- Change balances anywhere but `PaymentService`.
- Use `float` or `double` for money.
- Take the user's identity from a request parameter or body.
- Update or delete ledger entries, transactions or audit events, or weaken their grants and triggers.
- Edit a migration that already exists; add the next one.
- Print, log or commit a secret. Do not read out the contents of `.env`.
- Give the assistant tools or any way to move money.
- Disable a test or protection to make a build pass.

## Commands

```bash
(cd backend && ./mvnw verify)                   # API tests (Docker must be running)
(cd backend && ./mvnw test -Dtest=LedgerChainTest)   # one class
npm run lint --workspace=frontend
npm run build
(cd backend && ./mvnw package -DskipTests)      # needed before browser tests
cd frontend && npm run test:e2e                 # ports 8081 and 5173 must be free
docker compose up --build                       # whole app on http://localhost:5173
node scripts/integration-env.mjs && docker compose -f docker-compose.integration.yml up --build -d
node --test scripts/integration-test/stack.test.mjs   # bank + Dueflow + gateway, with that stack up
node scripts/integration-test/tour.mjs                # the same stack in two real browsers, with screenshots
npm run test:connection --workspace=frontend          # the connection screens, with a pretend bank
```

Windows: `mvnw.cmd`.

## Where things are

Java paths are under `backend/src/main/java/com/global/atm_blockchain/`; one package per feature.

| Task | Start at |
| --- | --- |
| Payments | `payment/PaymentService.java` |
| Ledger and verification | `ledger/` |
| Sign-in, approvals, rate limits | `auth/` |
| Who may call what | `config/SecurityConfig.java` |
| Schema | `backend/src/main/resources/db/migration/` |
| Web requests and token refresh | `frontend/src/api/` |
| Screens | `frontend/src/pages/` |
| Settings | `backend/src/main/resources/application.properties`, `.env.example` |

## Conventions

- Match the code around you. Comments say why, not what.
- Controllers stay thin; logic goes in services.
- Errors are thrown as `ApiException` and leave as problem JSON.
- Another user's item is 404.
- Every behaviour change has a test, including the refusal case.
- Text in the navigation and assistant exists in all six languages.
- New settings go into `.env.example` and [docs/SETUP.md](docs/SETUP.md).

## Before saying it is done

1. Run the checks that cover what you changed, and report failures with their output.
2. Say what you did not run.
3. Update the documents the change affects: [API](docs/API.md), [database](docs/DATABASE.md),
   [security](docs/SECURITY.md), [setup](docs/SETUP.md).

Full workflow: [docs/FEATURE_DEVELOPMENT.md](docs/FEATURE_DEVELOPMENT.md).
