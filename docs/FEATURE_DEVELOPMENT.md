# Feature development

How to add or change something without breaking what protects the money. Read
[ARCHITECTURE.md](ARCHITECTURE.md) first.

## Workflow

1. Write down what the feature does, who may use it and what can go wrong. Add it to
   [PRD.md](PRD.md) if it is a product change.
2. Branch from the current work. Do not commit to `main`: a push there deploys.
3. Write the test that would fail without the feature.
4. Build the server side, then the web side.
5. Run the checks in [TESTING.md](TESTING.md).
6. Update the documents that the change touches.
7. Open a pull request; CI must pass.

## Rules that must not be broken

| Rule | Why |
| --- | --- |
| Balances change only through `PaymentService` | It holds the locks, limits, approval and ledger entries |
| Amounts are `BigDecimal` and `NUMERIC(19,2)` | Floating point loses money |
| The user comes from the principal, never from the request | Otherwise one user can act as another |
| Another user's item answers 404 | It does not confirm that the item exists |
| Ledger, transactions and audit log are only added to | Verification depends on it |
| An applied migration is never edited | Flyway refuses to start, and environments diverge |
| `ledger.post` stays last in the payment | It holds the lock every payment needs |
| Secrets come from the environment and are never logged | |

## Adding an endpoint

1. Request and response records, with validation annotations, in the feature's package.
2. A method in that package's controller. Take `Principal`; put logic in a service.
3. Check [SecurityConfig](../backend/src/main/java/com/global/atm_blockchain/config/SecurityConfig.java):
   anything not listed as public needs a signed-in user, and `/api/admin/**` needs `ADMIN`.
4. Check that the endpoint falls under the right rate limit
   ([RateLimitInterceptor](../backend/src/main/java/com/global/atm_blockchain/auth/RateLimitInterceptor.java),
   [WebMvcSecurityConfig](../backend/src/main/java/com/global/atm_blockchain/config/WebMvcSecurityConfig.java)).
5. Write an audit event if it changes something or gives data out.
6. If it needs a new request header, add it to the CORS allowed headers.
7. Tests: success, not signed in, another user's data, invalid input.
8. Add it to [API.md](API.md).

## Changing the database

1. New file `backend/src/main/resources/db/migration/V4__short_name.sql` (the next free number).
2. `grant` exactly what `${appUser}` needs on new tables and columns.
3. Money columns `numeric(19,2)` with a check; times `timestamptz(6)`.
4. Update the entity; Hibernate validates it at startup.
5. Tables that the application must not rewrite need the `refuse_change` triggers and no update or
   delete grant.
6. Update [DATABASE.md](DATABASE.md).

## Adding a kind of payment

This touches the ledger, so take it step by step.

1. Add it to
   [PaymentType](../backend/src/main/java/com/global/atm_blockchain/payment/PaymentType.java).
2. New migration: widen the `transactions.type` check and the `transactions_parties` check.
3. In [PaymentService](../backend/src/main/java/com/global/atm_blockchain/payment/PaymentService.java):
   decide payer and payee, whether limits and approval apply, and which bank account takes the
   other side.
4. If it takes money out: add the approval action (and the `payment_approvals.action` check), and
   count it in the velocity limits.
5. Include anything new that was asked for in the request hash, so idempotency still tells
   requests apart.
6. Do not change the order or meaning of the fields that are hashed: old entries would stop
   verifying. A new form needs a new version marker and code that still checks the old one.
7. Tests: balances, both ledger sides, concurrency, duplicate, refusal, verification.

## Adding a screen

1. A page in `frontend/src/pages/`, loaded lazily in `App.jsx`, inside `ProtectedRoute`.
2. Fetch with TanStack Query (`api/queries.js`); refresh after changes.
3. Payments go through the existing hooks, which keep the idempotency key until the server gives a
   definite answer.
4. Anything needing approval uses `useApproval` (`withApproval`).
5. Respect privacy mode for amounts; label controls; show errors with `role="alert"`.
6. Text in the navigation or assistant goes into all six files in `i18n/locales/`.
7. A Playwright test for the main path.

## Changing the assistant

- It stays read-only. Do not give the model tools or a way to call the payment service.
- New answers without a model go in `AssistantService`, with text in every
  `assistant/messages*.properties`.
- Send the model only what the answer needs: it is an outside service.

## Adding a language

`frontend/src/i18n/languages.js`, `i18n/index.js`, an `i18n/locales/<code>.json`, the `Language` enum,
`assistant/messages_<code>.properties`, and the balance and history keywords in
`AssistantService`.

## Adding a setting

Add a typed field under `config/properties/`, its line in `application.properties`, an entry in
`.env.example`, and a row in [SETUP.md](SETUP.md#settings). Check `docker-compose.yml` and
`render.yaml` if deployments need it.

## Adding a dependency

Prefer none. If needed, take a maintained library with a clear licence, commit the lock file, and
leave updates to Dependabot.
