# Testing and QA

## Run everything

```bash
(cd backend && ./mvnw verify)                        # API tests; needs Docker
npm run lint --workspace=frontend
npm run build

(cd backend && ./mvnw package -DskipTests)           # then the browser tests
cd frontend
npx playwright install chromium                      # once
npm run test:e2e
```

Parts of the suite:

```bash
(cd backend && ./mvnw test -Dtest=LedgerChainTest)
(cd backend && ./mvnw test -Dtest=ApprovalTest,SessionTest)
cd frontend && npx playwright test money.spec.js -g "withdraw"
```

The browser tests need ports 8081 and 5173 free, so stop `docker compose` and dev servers first.

## The layers

| Layer | Tool | Count | Proves |
| --- | --- | --- | --- |
| API | JUnit, Spring, Testcontainers | 185 tests, 33 classes | Rules, security and integrity against a real PostgreSQL |
| Web static checks | ESLint, Vite build | | The app compiles and follows hook rules |
| End to end | Playwright, Chromium | 22 tests | Main journeys through the real API |
| Load | k6 | 1 script | Behaviour under many users (not yet run) |

## The acceptance checks

| Check | Tests |
| --- | --- |
| 100 withdrawals at once never overdraw an account | `ConcurrentRequestsTest`, `ConcurrentPaymentsTest` |
| A request sent many times is charged once | `ConcurrentRequestsTest`, `PaymentEndpointTest` |
| Daily and weekly limits hold, the daily one also under concurrency | `PaymentEndpointTest`, `ConcurrentPaymentsTest` |
| One user cannot read or use another's account | `OtherAccountsTest`, `ScheduleEndpointTest`, `ExportTest` |
| Refresh tokens, approvals and codes work once | `SessionTest`, `ApprovalTest`, `TwoFactorTest` |
| An edited or removed ledger row fails verification | `LedgerChainTest` |

## API test classes

| Area | Classes (tests) |
| --- | --- |
| Money | `PaymentEndpointTest` (11), `ConcurrentPaymentsTest` (4), `ConcurrentRequestsTest` (2), `ScheduledPaymentsTest` (7), `ScheduleEndpointTest` (3) |
| Ledger | `LedgerChainTest` (10), `AdminTest` (1) |
| Sign-in | `RegistrationAndLoginTest` (8), `SessionTest` (18), `TwoFactorTest` (8), `PasskeyTest` (12), `ApprovalTest` (11), `ChallengeStoreTest` (2) |
| Protection | `AbuseLimitsTest` (8), `AccountProtectionTest` (8), `SecurityBehaviourTest` (9), `AccessRulesTest` (2), `OtherAccountsTest` (2), `TransportProtectionTest` (3), `ClientIpResolverTest` (4), `AttackGuardTest` (4), `AttackGuardWebTest` (3) |
| Keys and startup | `EncryptionKeyTest` (5), `StartupSecretsTest` (6), `AtmBlockchainApplicationTests` (1) |
| Oversight | `FraudAlertTest` (8), `SignInAlertAndAuditTest` (5) |
| Output | `ExportTest` (4), `ErrorFormatWebTest` (4) |
| Assistant and live updates | `AssistantTest` (6), `LanguageTest` (1), `LiveUpdatesTest` (4), `ConnectionLimitTest` (1) |

## How the API tests are set up

- One PostgreSQL container for the run; each Spring context gets its own fresh database with the
  owner and application accounts (`TestDatabase`), so grants are tested for real.
- `application-test.properties` raises some rate limits, turns scheduling off and allows deposits.
- Helpers: `LedgerTestSupport` (users, payments, tampering as the owner), `ApiTestSupport`
  (requests with approvals), `AuthTestSupport` (a browser with cookies), `SoftwareAuthenticator`
  (a passkey in software).

## Browser tests

| File | Covers |
| --- | --- |
| `e2e/money.spec.js` (12) | Withdrawal and receipt, live transfer, read-only assistant, large payment alert, privacy shield on scroll and touch, passkey prompt against the shield, no factor no withdrawal, authenticator approval and cancel, daily limit, an unanswered payment stays Processing, scheduled payment, blockchain screens gone |
| `e2e/sign-in.spec.js` (10) | Register, reload and sign out; second tab; authenticator sign-in; security phrase and password change; passkey sign-in; business app link; phone menu; the idle warning and "Logout Now"; keep-alive; hidden setup key and recovery codes |

The harness starts its own database container and the API from `backend/target/`, with its own keys and
raised limits. **Rebuild the jar after changing server code.** Passkeys use Chrome's virtual
authenticator. Failed runs keep a trace.

## Writing tests

- Test the refusal as well as the success.
- For anything with money: check balances, both ledger entries and verification.
- For anything per user: try it with a second user.
- For a fix or a protection: confirm that the test fails without it. For example, removing
  `for update` from the account lock must make the concurrency test fail.
- Do not depend on test order or the time of day.

## Manual checks before a release

- [ ] Register, add a passkey, withdraw, transfer to a second user
- [ ] Repeat with an authenticator app
- [ ] Reload, second tab, sign out everywhere
- [ ] Lock screen and idle sign-out
- [ ] A phone-width screen
- [ ] Each language in the menu and assistant
- [ ] `GET /api/admin/ledger/verify` shows no problems
- [ ] A backup restores ([BACKUP_AND_RESTORE.md](BACKUP_AND_RESTORE.md))

## Load testing

Only against a staging copy: [loadtest/README.md](../loadtest/README.md). Never against the live
service.

## Continuous integration

[ci.yml](../.github/workflows/ci.yml) runs on pull requests and pushes to `main`: API tests, web
lint and build, browser tests and a secret scan.

## Not covered

Load and soak behaviour, real devices and browsers other than Chromium, accessibility, a
penetration test, and the accuracy of translations.
