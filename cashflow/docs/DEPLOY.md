# Putting Dueflow on a public server

This has been rehearsed on one computer over `https://localhost`, including backup and restore.
It has not been run on a real server with a real domain or SMS provider.

## 1. Before you start

Some of these take weeks, so begin with them.

| Needed | Why |
|---|---|
| A CA confirms the rules (due dates, interest, reminder wording) | The app says "draft" until then. After confirmation set `app.rules.confirmed=true` |
| A lawyer checks [the privacy notice](legal/PRIVACY_NOTICE.md) and [terms](legal/TERMS.md), and they are shown in the app | The app collects phone numbers and buyers' details. **The app has no page for them yet** |
| DLT registration with a telecom operator: your entity, a sender ID and the message template | Indian operators drop business SMS that is not registered. Ask for your operator's document list |
| An account with an SMS provider | Sends the sign-in code |
| A domain of its own | Not a subdomain next to the demo bank |
| A Linux server in an Indian region | At least 2 GB of memory; 4 GB is more comfortable, since it also builds the app |

## 2. Prepare the server

1. Install Docker Engine with the Compose plugin (2.24 or newer).
2. Open only ports 22, 80 and 443 in the firewall.
3. Point the domain at the server with an **A record only**. Do not add an AAAA (IPv6) record unless
   you have set up IPv6 in Docker: otherwise all IPv6 visitors appear to be one address and share
   one sign-in limit.
4. Copy the project to the server. Leave out `.env`, `data/`, `target/`, `backups/` and
   `node_modules/`.

## 3. Settings

Create `.env` in the project folder. Do not copy the one from your own computer.

```sh
DOMAIN=pay.example.in
DB_PASSWORD=          # openssl rand -hex 24   (database administrator, used by backups)
APP_DB_PASSWORD=      # openssl rand -hex 24   (the account the app uses)
OTP_PEPPER=           # openssl rand -base64 48
OTP_DAILY_LIMIT=500   # most codes a day; this caps the SMS bill
BACKUP_KEEP_DAYS=14

SMS_URL=
SMS_KEY_HEADER=authkey
SMS_KEY=
SMS_BODY=
SMS_SUCCESS=
```

Then `chmod 600 .env`.

### Switches

Three features that read your own records can each be turned off without a new release. They
are on unless set to `false` in `.env`:

```sh
FEATURE_PAYMENT_RECORD=true   # how each buyer has paid, and reminders ordered by it
FEATURE_FORECAST=true         # the 12-week estimate of money coming in
FEATURE_REMINDER_PASS=true    # "Send today's reminders", one after another
```

### The SMS settings

The server makes one `POST` with a JSON body. `{mobile}` is replaced by `91` and the ten digits,
`{code}` by the six-digit code. Keep the body in single quotes so that it is read as written.

This is what MSG91's flow API appears to expect. **It has not been tried against an account**, so
take the exact request from your provider's dashboard:

```sh
SMS_URL=https://control.msg91.com/api/v5/flow/
SMS_KEY_HEADER=authkey
SMS_KEY=your-auth-key
SMS_BODY='{"template_id":"YOUR_TEMPLATE_ID","recipients":[{"mobiles":"{mobile}","otp":"{code}"}]}'
```

`otp` must match the variable's name in your approved template.

`SMS_SUCCESS` is text that a good answer contains. Some providers answer "200 OK" even when they
refuse a message. After your first real message, look at what the provider answers and put the part
that means success here.

The server will not start on a public address without `SMS_URL`.

## 4. Start and check

```sh
dc() { docker compose -f docker-compose.yml -f docker-compose.prod.yml "$@"; }
dc up -d --build --wait
dc ps
```

The HTTPS certificate is fetched on the first start. Then:

1. Open `https://YOUR-DOMAIN/api/health`. It should show `{"status":"UP"}`.
2. Sign in with your own phone. The code must arrive by SMS and must not appear on the screen.
3. Check that the server sees your real address, not a `172.` one:
   ```sh
   dc exec db psql -U cashflow -c "select ip, created_at from otp_codes order by id desc limit 3"
   ```
4. Create a test invoice and open its payment link on another phone.

## 5. Backups

A dump is written to `backups/` when the service starts and then daily; old ones are removed after
`BACKUP_KEEP_DAYS`. `dc ps` shows the backup service as unhealthy if the newest is over 26 hours old.

**A backup on the same server is not enough.** Copy `backups/` somewhere else every day, encrypted,
since it holds everyone's data. The files belong to root, so copying them needs `sudo`.

| Task | Command |
|---|---|
| Back up now | `dc exec backup sh /ops/backup.sh once` |
| Prove the newest backup can be read (monthly) | `dc exec backup sh /ops/check-restore.sh` |
| Replace the live data with a backup | see below |

```sh
dc stop app
dc exec -e CONFIRM=yes backup sh /ops/restore.sh /backups/cashflow-YYYYMMDD-HHMMSS.dump
dc up -d --wait
```

On a new server: set up as above, start it, put the dump into `backups/`, then run those three lines.

## 6. Looking after it

- Have an outside service check `/api/health` every few minutes and message you.
- Before an update, back up. Then copy the new files and run `dc up -d --build --wait`.
- Security fixes: update the framework and images at least monthly.
- Logs are capped by size (200 MB a service). CERT-In asks for 180 days of logs kept in India; if
  your traffic fills that sooner, send logs to separate storage.
- A security incident may have to be reported to CERT-In within 6 hours. Agree with your lawyer who
  does it, before you need to.

## 7. If something goes wrong

Decide now who does each step, and keep their phone numbers somewhere other than the server.

1. **Stop the damage.** `dc stop https` takes the site offline and keeps the data.
2. **Keep the evidence.** `dc logs --no-color > incident.log`, and copy the newest backup aside.
3. **Cut off access.** Change `SMS_KEY`, `OTP_PEPPER`, `DB_PASSWORD`, `APP_DB_PASSWORD` and the server's
   SSH keys. To sign everyone out:
   `dc exec db psql -U cashflow -c "update sessions set revoked_at = now() where revoked_at is null"`
4. **Restore** if records were changed (section 5).
5. **Tell people.** CERT-In may require a report within 6 hours, and the people affected may have to
   be told. Your lawyer should have agreed the wording beforehand.
6. **Fix the cause** before bringing the site back.

Changing a database password also needs `alter role ... password ...` inside the database.

## Not on Vercel

This app is a Java server with a database, so it runs from Docker as described above. It is not
built by Vercel. The repository root has a `vercel.json` whose `ignoreCommand` skips every Vercel
build, because the same GitHub repository is also connected to a Vercel project for the demo bank
(a different app), and that project would otherwise try to build this branch with the demo bank's
build command and fail. If you ever want Vercel to build only the web part, set the project's root
directory to `web` and remove that file.

## 8. After it is live

- Once a month, take the security fixes of the base images:
  `dc build --pull --no-cache && dc pull db https && dc up -d`
- Request limits have defaults (see `AppProperties.Limits`). To change one, add it to the `app`
  service's `environment`, for example `APP_LIMITS_PERUSER: "400"`.
- Tell your payment gateway, before applying, that the demo bank links to this site.
- Set `VITE_CASHFLOW_URL=https://YOUR-DOMAIN` where the demo bank's frontend is built, and rebuild it.
