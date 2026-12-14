# Load tests

## k6, against a staging copy

[k6/staging.js](k6/staging.js) signs up virtual users, switches on their authenticator, and has
them read balances and history and make approved payments. It fails if more than 1% of requests
fail, if 95% are not answered within 2 s (99% within 5 s), if a balance differs from what that
account's own payments make it, or if a repeated request is charged twice.

**It has not been run yet: there is no staging copy.** Its one-time codes were checked against
the published test values, and k6 accepts the script.

Never point it at the live service. It refuses `global-atm-backend.onrender.com` and every
`vercel.app` address, because the web app there forwards to the live API. It also needs
`STAGING_HOST` to repeat the host name.

### The staging copy

A separate API and database, with profiles `prod,demo` and its own secrets. Use a database you
can throw away: the accounts the test makes cannot be deleted from the ledger.

All virtual users come from one address, so raise the limits for that address **on staging only**:

```bash
APP_RATELIMIT_CREDENTIALSPERIP=100000
APP_RATELIMIT_REGISTRATIONSPERIPPERDAY=100000
APP_RATELIMIT_REGISTRATIONSPERDAY=100000
APP_RATELIMIT_ALLREQUESTSPERIP=1000000
APP_RATELIMIT_REQUESTSPERIP=1000000
APP_RATELIMIT_PAYMENTSPERIP=1000000
APP_RATELIMIT_OTPPERIP=100000
APP_ATTACKGUARD_STRIKES=0
```

### Running it

With [k6](https://k6.io) installed, on a computer whose clock is synchronised (the codes depend
on the time):

```bash
k6 run -e BASE_URL=https://staging-api.example.com -e STAGING_HOST=staging-api.example.com \
  -e USERS=50 -e RAMP_MINUTES=2 -e HOLD_MINUTES=5 loadtest/k6/staging.js
```

The minutes may add up to 8 at most, because the script does not renew its access tokens.
Afterwards, sign in as the administrator and check the ledger with
`GET /api/admin/ledger/verify`.

## LoadTest.java, on your own computer

[LoadTest.java](LoadTest.java) is the older generator, run by [run.sh](run.sh) against a
throwaway Docker copy. Use it for the business app (`app=cashflow`). Its demo bank mode predates
payment approvals, so its withdrawals and transfers are now refused.
