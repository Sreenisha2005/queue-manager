# Queue

Salon operations platform: bookings and walk-ins share stylists, and when a service
runs late the system finds who is affected and offers them a fix. Portfolio project:
depth and correctness over breadth.

## Source of truth
- Design: `docs/superpowers/specs/2026-12-17-queue-design.md`. It wins over everything else.
- Current plan: the newest file in `docs/superpowers/plans/`. Read its Global Constraints before any change.
- Nothing is built without an approved design and plan. New work starts with `/new-feature`.

## How work flows
- One GitHub Issue, one branch (`task-N-short-name` or `issue-N-short-name`), one pull request.
- Pull requests use `.github/pull_request_template.md`, with real test and scan results.
- Merges, pushes to `main`, releases and anything that publishes need the user's go-ahead.

## Stack
- `backend/`: Java 25, Spring Boot 4.2, Spring Modulith, plain SQL / Spring Data JDBC, Flyway.
- Database: PostgreSQL on Supabase (database only, no Supabase Auth, Data API or Realtime).
  Tests use embedded PostgreSQL and never touch Supabase.
- `client/`: Expo (React Native, TypeScript, Expo Router) for iPhone, Android and web.
- No Docker on the developer machine. No Redis, Kafka, Kubernetes or JPA.

## Rules that protect correctness
- Only the `scheduling` module writes to `time_block`. The database's exclusion constraint is
  the real guard against double booking; never weaken or bypass it.
- Business code gets the time from `SalonClock`, never `Instant.now()`.
- Every table has `org_id`, row-level security switched on, and org-scoped foreign keys.
- Screens send commands ("start", "delay"), never raw statuses. The backend decides.
- Every command saves its change, its history entry and its outgoing events in one transaction.
- Tests that prove who may see or change what are tagged `@Tag("access")`.
- Write the failing test first, and watch it fail.

## Security
- Never commit secrets, and never read or print `.env`. Connection details live only there.
- The pre-commit hook runs Betterleaks; never bypass it (`--no-verify` is off limits).
- Found secrets are never sent anywhere for validation (`--validate=false --analyze=false`).
- OWASP ZAP runs only passive scans, only against our own app started in CI.
- Keep personal data out of logs, URLs and public API responses.

## Commands
- Backend tests: `cd backend && ./gradlew build`
- Access tests only: `cd backend && ./gradlew test -PincludeTags=access`
- Secret scan of the whole history: `betterleaks git . --config .betterleaks.toml --validate=false --analyze=false --redact`
