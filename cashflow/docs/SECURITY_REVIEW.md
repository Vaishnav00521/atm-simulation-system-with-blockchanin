# Security check, 13 December 2026

A first pass by the AI assistant that also helped write the code. **It is not the independent review
needed before launch**, and no penetration test has been done.

## What was checked

- Reading of the sign-in code, access checks on each endpoint, the public payment page, reminders,
  payments, export and the Excel import.
- Libraries: `npm audit` for the web app (no findings); the Java libraries and the system packages
  inside the app's two images against osv.dev.
- Secrets: gitleaks over the folder (its one finding is the local `.env`, which git ignores).
- The production setup over `https://localhost`: redirect to HTTPS, headers, secure cookie, and the
  visitor address recorded behind two proxies (a faked header was ignored).

## Found and fixed

| Problem | Fix |
|---|---|
| Spring Boot 3.5.10 and its Tomcat had known flaws, several rated critical | Spring Boot 3.5.16, and newer Tomcat, Jackson, PostgreSQL driver, Log4j API and Commons Lang |
| Requests sent all at once got past the sign-in code limits, so a number could be flooded with texts | Codes are issued one at a time (test added) |
| No cap on the total SMS bill | Daily limit |
| Anyone could add your number to their businesses until you could not create your own | The limit now counts what you created (test added) |
| Old codes, with phone and network addresses, were never deleted | Deleted after two days |
| A real server with no SMS provider would start and silently send nothing | It now refuses to start |
| The trial setting for an insecure cookie could reach a server | The production setup forces secure cookies |

## Still open

| Item | Risk |
|---|---|
| Three scanner findings remain in Spring 6.2 (fixed only in 7.0.9). They concern XSLT views, streamed server events and JSP error pages, none of which the app uses | Low. Revisit when moving to Spring Boot 4 |
| Knowing a number is enough to use up its code allowance and block its sign-in for a while | Nuisance |
| The link of an unpaid invoice works until the invoice is paid, cancelled or the link replaced | Anyone holding the link sees names and amounts |
| Request limits are held in memory and assume one server | Must change before running two |
| Lists are not split into pages | Slow for very large accounts |
| Backups stay unencrypted on the same server | A lost or broken-into server takes them too. Copy them elsewhere, encrypted |
| Nothing raises an alarm: an attack or a failed backup is seen only by someone who looks | Add monitoring before launch |
| The database and HTTPS images are used as published; base images are not pinned by digest | Pull fresh copies and rebuild every month |
