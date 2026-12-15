# Testing and QA

## Run everything

```bash
(cd backend && ./mvnw verify)                        # API tests; needs Docker
npm run lint --workspace=frontend
npm run build
npm run check:size --workspace=frontend              # after the build

(cd backend && ./mvnw package -DskipTests)           # then the browser tests
cd frontend
npx playwright install chromium                      # once
npm run test:e2e
npm run test:visual                                  # screenshots; needs Docker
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
| API | JUnit, Spring, Testcontainers | 247 tests, 39 classes | Rules, security and integrity against a real PostgreSQL |
| Web static checks | ESLint, Vite build | | The app compiles and follows hook rules |
| Size budgets | `scripts/check-size.js` | 3 budgets | The first download, the fonts and the 3D chunk stay small |
| End to end | Playwright, Chromium | 41 runs of 34 tests | Main journeys through the real API, some again with motion off |
| Screenshots | Playwright in a Linux container | 11 screens at 2 widths | The screens still look as approved |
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
| Controls | `AccountControlsTest` (17), `ControlsSwitchTest` (6), `NoticesTest` (11), `InsightsTest` (6), `RepeatFinderTest` (13), `RepeatSuggestionsTest` (3) |
| Assistant and live updates | `AssistantTest` (12), `LanguageTest` (1), `LiveUpdatesTest` (4), `ConnectionLimitTest` (1) |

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
| `e2e/controls.spec.js` (6) | Freezing, a refused withdrawal and unfreezing with the code; a lower limit at once and a higher one after a day; the monthly summary; skipping a run and the Notices tab; freezing from the phone menu; with the features switched off the screens do not offer them |
| `e2e/sign-in.spec.js` (10) | Register, reload and sign out; second tab; authenticator sign-in; security phrase and password change; passkey sign-in; business app link; phone menu; the idle warning and "Logout Now"; keep-alive; hidden setup key and recovery codes |
| `e2e/design.spec.js` (6) | No WebGL: the poster shows and sign-up works; motion off: no 3D; axe finds no serious problem on the main screens; the phone's bottom bar and menu; on a touch phone nothing scrolls sideways, runs off the edge (tables included), zooms or has a field under 16 px; an English page fetches only Latin fonts |

The `reduced-motion` project runs seven of the `controls`, `money` and `sign-in` tests again with motion turned
off.

The harness starts its own database container and the API from `backend/target/`, with its own keys and
raised limits. **Rebuild the jar after changing server code.** Passkeys use Chrome's virtual
authenticator. Failed runs keep a trace.

## Screenshot tests

`npm run test:visual` builds the app and compares eleven screens (sign-in, dashboard, frozen
dashboard, history, schedules, repeat offers, monthly summary, alerts, notices, security settings,
your limits), at a phone's and a laptop's width, with the images in
`e2e/visual/__screenshots__/`. It runs in the Playwright Linux image, so that fonts draw the same
on every machine, with a made-up account ([mock-api.js](../frontend/e2e/visual/mock-api.js)): no
API or database is needed. Continuous integration does not run it.

After an intended change in looks, rewrite the images and then look at them:

```bash
npm run test:visual -- --update-snapshots
```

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

[ci.yml](../.github/workflows/ci.yml) runs on pull requests and pushes to `main`. One workflow covers
both apps, and every job runs every time (a path filter that skips a job leaves a required check
waiting for ever):

| Job | Runs |
| --- | --- |
| Backend | `./mvnw verify` in `backend/` (includes the integration and contract tests) |
| Frontend | lint, build and the size budget |
| Browser tests (bank) | the Playwright suite, then `npm run test:connection` |
| Dueflow API / web / images | `./mvnw verify` in `cashflow/`; its lint, build, size budget and browser tests; both Docker images build |
| Both apps together | `docker-compose.integration.yml` up, then `scripts/integration-test/stack.test.mjs` |
| Secret scan | gitleaks over the checked-out files |

Not in CI: the visual screenshot tests (`npm run test:visual`) and the real-browser tour
(`scripts/integration-test/tour.mjs`), which both need a Linux image or a long wait for fresh
authenticator codes.

## Not covered

Load and soak behaviour, real devices and browsers other than Chromium, screen reader use by a
person, load speed and frame rate on a phone, a penetration test, and the accuracy of
translations.
