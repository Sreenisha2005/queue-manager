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

## Run the backend

```sh
cd backend
./gradlew bootRun
```

Then open <http://localhost:8080/actuator/health>; it should say `{"status":"UP"}`. That is the
only open address until staff sign-in arrives; everything else is refused.

## Run the tests

```sh
cd backend
./gradlew build                      # everything
./gradlew test -PincludeTags=access  # only the access-control tests
```

Tests never touch Supabase. Each test class gets its own fresh database on an embedded
PostgreSQL of the same major version. On GitHub, every pull request runs two required checks:
`build` (all tests except access tests) and `access` (the access tests on their own).
