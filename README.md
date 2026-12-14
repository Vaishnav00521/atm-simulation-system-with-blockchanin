# Global ATM

A demonstration bank with a cash-machine style web interface: USD and ETH balances, deposits,
withdrawals and transfers, scheduled payments, statements, an assistant, and withdrawal of
test ether to a wallet of your own.

**It handles test money only.** It is built the way a real system would be, but it is not one:
see [Limitations](#limitations).

## How it fits together

```
React app (Vite) ──HTTPS──▶ Spring Boot API ──▶ database (H2 locally, MySQL elsewhere)
       ▲                        │    │
       └──── STOMP /ws ─────────┘    └──▶ GlobalATM contract (local Anvil or Sepolia)
```

- **The database ledger decides who owns what.** Every movement of money is a transaction with
  ledger entries, made under a lock on the accounts and protected by an `Idempotency-Key`
  against being sent twice.
- **The chain only pays out.** An ETH withdrawal is debited in the ledger first, then paid by
  the contract. A payment that the chain refuses is credited back.
- **The browser is told, not polled.** Balance changes and prices arrive over a WebSocket.

| Path | Contents |
| --- | --- |
| `src/` | The API: Java 21, Spring Boot 3.5, Flyway migrations, tests |
| `atm-global-frontend/` | The web app: React 19, Vite, TanStack Query, browser tests in `e2e/` |
| `contracts/` | The Solidity contract and its Foundry tests |
| `tools/` | Compiles and deploys the contract |
| `docs/` | The audit and the plan this code was rebuilt from |

## Run it

### Everything in Docker

Needs Docker. Starts MySQL, a local blockchain, the API and the web app, and deploys the contract.

```bash
cp .env.example .env        # set DB_ROOT_PASSWORD, JWT_SECRET and VAULT_AES_KEY
docker compose up --build
```

Open <http://localhost:5173> and register. New accounts receive play money.
`docker compose down` keeps the data; `docker compose down -v` deletes it.

### For development

Needs JDK 21 or newer and Node.js 20.19 or newer. No database setup: data is in memory and is
lost when the API stops.

```bash
./mvnw spring-boot:run      # API on http://localhost:8081
npm install && npm run dev  # web app on http://localhost:5173
```

No `.env` is needed: missing secrets are replaced by random ones for that run.

### With the blockchain, outside Compose

```bash
docker run --rm -p 127.0.0.1:8545:8545 --entrypoint anvil \
  ghcr.io/foundry-rs/foundry:stable --host 0.0.0.0

# in another terminal
cd tools && npm ci && node deploy.mjs    # writes the contract address and a key to ../.env
```

Then set `ONCHAIN_ENABLED=true` in `.env` and start the API. In the app, open **Wallet**,
link a wallet (MetaMask) and send ETH to it.

## Settings

Settings are environment variables. With the `local` profile the API also reads `.env`
([.env.example](.env.example) lists them).

| Variable | Needed | Meaning |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | in production | `prod` for MySQL and required secrets; add `demo` for play money and deposits, which are refused without it. Default `local` |
| `JWT_SECRET` | prod | Signs access tokens. Base64 of 32 or more random bytes |
| `VAULT_AES_KEY` | prod | Encrypts sensitive columns. 16, 24 or 32 characters |
| `VAULT_AES_KEY_PREVIOUS` | when changing the key | The old key; data is re-encrypted at startup |
| `DB_HOST`, `DB_PORT`, `DB_USER`, `DB_PASSWORD` | prod | MySQL |
| `PORT` | no | API port, default 8081 |
| `MAX_CONNECTIONS` | no | Connections the API holds open, default 10000. Each signed-in person uses about two |
| `DB_POOL_SIZE` | no | Database connections, default 10. Keep below what the database allows |
| `CORS_ALLOWED_ORIGINS` | prod | Addresses of the web app |
| `WEBAUTHN_RP_ID`, `WEBAUTHN_ORIGINS` | prod | Host name and address of the web app, for passkeys |
| `AUTH_COOKIE_SAMESITE`, `AUTH_COOKIE_PARTITIONED` | no | `None` and `true` when app and API are different sites (the prod default) |
| `TRUSTED_PROXIES` | no | Proxies whose `X-Forwarded-For` header is believed |
| `GEMINI_API_KEY`, `GEMINI_MODEL` | no | Lets the assistant answer free-form questions |
| `ONCHAIN_ENABLED` | no | Default `false` |
| `WEB3_RPC_URL`, `CHAIN_ID` | if on-chain | The node, and the chain it serves |
| `ETH_CONTRACT_ADDRESS`, `ETH_PRIVATE_KEY` | if on-chain | The contract and its operator's key |
| `VITE_API_URL` | for your own deployment | Address of the API, set when the web app is built |
| `VITE_CASHFLOW_URL` | no | Address of the separate [business app](docs/LINKING_PLAN.md). When set at build time, the sign-in page and menu link to it |

Raise `MAX_CONNECTIONS` only with the server's memory: in a local test, 10,000 signed-in people
used about 2.2 GB for the API. No request failed, but replies took up to 15 seconds while
everyone was still signing in.

## Deploying

- **API:** [render.yaml](render.yaml) describes a Render service built from the
  [Dockerfile](Dockerfile). Any host that runs a container works.
- **Web app:** [vercel.json](vercel.json) builds it on Vercel. It calls
  `https://global-atm-backend.onrender.com`. For another API, set `VITE_API_URL` **and**
  change the `connect-src` addresses in both `vercel.json` files, or the browser blocks it.
- **Database:** MySQL 8. Migrations run at startup. A database made by an earlier version of
  this project is upgraded in place, so take a backup first.
- **Sepolia:** fund a new test account, then in `tools/`, with `ETH_PRIVATE_KEY` set to its key,
  run `node deploy.mjs --env <file> --rpc <url> --fund <ETH>`. Give the API the same key and
  the contract address that was written. Mainnet is refused.

## Security

- Passwords have at least 10 characters and are stored with BCrypt. TOTP two-factor sign-in
  with recovery codes, and passkeys, are optional.
- Access tokens last 15 minutes and are kept in memory only. The refresh token is an HttpOnly
  cookie that changes on every use; reusing an old one ends the session.
- Sensitive changes ask for the password again, including a password change, which ends every
  session. The screen locks after five idle minutes.
- Sign-in, code and payment requests are rate limited.
- Money out is capped per day and per week (USD 5,000 and 20,000; ETH 1.5 and 5), and each
  on-chain withdrawal at 0.5 ETH.
- Account numbers, wallet addresses and TOTP secrets are encrypted in the database.
- Each user can read the audit trail of their own account.
- The assistant cannot move money. It only fills in a payment, which you then confirm.
- The API and the web app both send a Content Security Policy.
- No secrets are kept in the source; CI scans for them.

## Limitations

- Deposits and cash dispensing are simulated. The Network and Bridge pages are demonstrations.
- Ether sent to the contract is **not** detected or credited to an account.
- No identity checks, card networks or bank connections. The contract has not been audited.
- One key operates the contract. A real system would use a multisignature wallet or a custodian.
- Rate limits and pending passkey challenges are held in memory, so run one instance of the API.
- When the web app and the API are on different sites, browsers that block third-party cookies
  sign you out on reload. Serving both from one domain avoids this.
- Translations other than English have not been checked by native speakers.

## Tests

```bash
./mvnw verify                  # API; the MySQL and blockchain tests are skipped without Docker
cd contracts && forge test     # contract (needs Foundry)
npm run lint --workspace=atm-global-frontend && npm run build

./mvnw package -DskipTests     # then the browser tests:
cd atm-global-frontend && npx playwright install chromium && npm run test:e2e
```

## Author

Vaishnav
