# Queue

Runs a salon's day: bookings and walk-ins share the same stylists, and when a service runs
late, Queue works out who is affected, tells them, and offers a fix they can accept from
their phone.

Status: early build. See the [design](docs/superpowers/specs/2026-12-17-queue-design.md)
and the [current plan](docs/superpowers/plans/2026-12-18-foundation-and-booking.md).

## Safety net (set this up first)

Every commit is checked for secrets before it is made.

1. Install [Betterleaks](https://github.com/betterleaks/betterleaks/releases) 2.0.3 and put
   it on your `PATH`, or unpack it into `~/tools/betterleaks/`.
2. Turn on the project's hooks: `git config core.hooksPath .githooks`

On GitHub, every pull request also runs a full-history secret scan (Betterleaks) and a code
scan (Semgrep), and Dependabot watches the libraries.

## What you need

- **Java**: any recent JDK to start Gradle. The build downloads Java 25 by itself if it is
  missing (the Gradle toolchain resolver), so a machine with only Java 27 is fine.
- **Node.js 24** for the booking page and the apps.
- **No Docker.** Tests run their own PostgreSQL 17 (embedded, downloaded once by the build).
- **Git hooks** from the Safety net section above.

## Connect to Supabase (once)

The running app stores its data in a Supabase PostgreSQL database. Only the database is used:
not Supabase Auth, its Data API or Realtime.

1. Create a Supabase project in the region nearest you.
2. In the project settings, switch the **Data API off**.
3. In the SQL editor, create the app's own database user and its schema (pick a strong
   password and keep it to yourself):
   ```sql
   CREATE ROLE queue_app LOGIN PASSWORD '<your password>';
   CREATE SCHEMA queue AUTHORIZATION queue_app;
   ```
4. Copy `.env.example` to `.env` in the repository root and fill it in from
   **Connect > Session pooler** (port 5432, not the transaction pooler on 6543).
   `.env` is git-ignored and must never be committed.

## Run it locally

Two terminals: the backend on port 8080 and the booking page on port 8081.

**With a throwaway database (nothing to set up).** The backend starts on its own embedded
PostgreSQL with a fresh sample salon. Everything is gone when it stops.

```sh
cd backend
./gradlew bootTestRun
```

**Or with your Supabase database,** once `.env` is filled in. The `dev` profile creates the sample
salon if it is missing. In PowerShell, set the profile with `$env:SPRING_PROFILES_ACTIVE = 'dev'`
first.

```sh
cd backend
SPRING_PROFILES_ACTIVE=dev ./gradlew bootRun
```

**Then the booking page:**

```sh
cd client
npm install
npx expo start --web
```

Open <http://localhost:8081/s/glow> and book a haircut. The time you took is gone when you look
again. <http://localhost:8080/actuator/health> says `{"status":"UP"}` while the backend is healthy.

The page calls `http://localhost:8080` in development. A built page calls the site it is served
from, unless `EXPO_PUBLIC_API_URL` names another address at build time. That value ends up in the
page, so it must never hold a secret.

## Run the tests

```sh
cd backend
./gradlew build                      # everything
./gradlew test -PincludeTags=access  # only the access-control tests

cd client
npm run typecheck
npx jest                             # units and components
npx playwright install chromium      # once
npx playwright test                  # a real browser against the real backend
```

Tests never touch Supabase. Each backend test class gets its own fresh database on an embedded
PostgreSQL of the same major version. The browser tests build the page and start both servers
themselves, the backend with its test-only `e2e` profile on embedded PostgreSQL. They need ports
8080 and 8081 free, and refuse to run against a backend that is already there.

On GitHub, every pull request runs `build` (all backend tests except access tests), `access` (the
access tests on their own) and `client` (type check, lint, Jest, web export and browser tests).
