# Foundation and Booking Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A customer can open a salon's public page, see real available times and book one, and the database guarantees no stylist is ever double-booked.

**Architecture:** One Spring Boot application split into modules (checked by Spring Modulith) over PostgreSQL, with an Expo app (iPhone, Android and web from one codebase) that only talks to its API. Reserved staff time lives in one table, `time_block`, where an exclusion constraint rejects overlaps. Only the `scheduling` module writes to it.

**Tech Stack:** Java 25, Spring Boot 4.2.0, Spring Modulith 2.2.0, Spring Data JDBC / JdbcClient, Flyway, PostgreSQL on Supabase, embedded PostgreSQL for tests (`io.zonky.test:embedded-postgres` 2.2.3), Gradle (Groovy DSL), JUnit, Expo SDK 58 (React Native 0.89, Expo Router, TypeScript), jest-expo with React Native Testing Library, Playwright for the web build, GitHub Actions. Safety net: GitHub Issues and pull requests, Betterleaks 2.0.3, Semgrep, Dependabot, OWASP ZAP, TestSprite.

**Spec:** `docs/superpowers/specs/2026-12-17-queue-design.md`

## Where this fits

This covers steps 1 and 2 of the spec's build order. Each later step gets its own plan, written once the one before it works.

| Plan | Covers |
|---|---|
| **1 (this one)** | Foundation, booking |
| 2 | The working day: employee screen, start / delay / finish, breaks, private links, cancel and reschedule, outbox, live updates over WebSockets, push notifications, employee invites, owner setup screens |
| 3 | Walk-ins, call next, the forecast |
| 4 | Delays, switch offers, wait limit, owner's board |
| 5 | Email and reminders |
| 6 | Demo salons, deployment, Android and iPhone builds, README |

Two things are deliberately partial here. Spec rule 4.2(5), "the forecast is free", arrives in plan 3: until services can run late, forecast and plan are identical. The private link on the confirmation page arrives in plan 2.

## Global Constraints

- Java 25 through the Gradle toolchain. The machine has Java 27, so the build must download 25 itself.
- No Redis, Kafka, Kubernetes or JPA.
- Every table carries `org_id`, and foreign keys between business tables include it.
- Only the `scheduling` module writes to `time_block`.
- Business code never calls `Instant.now()`. It asks `SalonClock`.
- Times are stored as `timestamptz` and shown in the salon's time zone. Ranges include the start and exclude the end.
- Booking window: at least 30 minutes ahead, at most 30 days ahead. Start times every 15 minutes.
- Each command saves its change and its history entry in one transaction.
- API errors are `application/problem+json` with a `code` property.
- Money is whole minor units (`long`) plus a currency code.
- No Docker on this computer for now. GitHub's servers may use it (the ZAP scan does).
- The repository is public. Nothing secret is ever committed: Betterleaks must pass before every commit.
- Every task is a GitHub Issue, done on its own branch (`task-N-short-name`), and merged through a pull request using `.github/pull_request_template.md`. The user says when to merge.
- Every new table enables row-level security (enforced by `SchemaRulesTest`).
- Tests that prove who may see or change what are tagged `@Tag("access")` and run as their own required check.
- The running app uses Supabase. Tests never touch Supabase: they use embedded PostgreSQL of the same major version as the Supabase project.
- Only Supabase's database is used, not its Auth, Data API or Realtime. The app's tables live in the `queue` schema (Flyway `schemas: queue`, which also sets the connection's search path).
- The app connects through Supabase's **session** pooler on port 5432. The transaction pooler on 6543 breaks session features, and the direct address needs IPv6.
- Secrets never go in the repository. Local sample passwords come from `.env`, with placeholders in `.env.example`.

## Review Focus

1. **Clock changes:** a London salon on 28 March 2027 still opens at 09:00 local time, not an hour off. (Task 3)
2. **Stale page:** a slot picked 20 minutes after loading the page may now be under 30 minutes away. The customer gets a clear message and fresh times. (Tasks 5 and 8)
3. **Hand-made requests:** a start time such as 15:07 is refused, even though the page never offers it. (Task 5)
4. **Reused request key with different details:** refused, rather than silently returning the first booking. (Task 5)
5. **Real names:** accents, emoji and non-Latin scripts survive the round trip. Blank or 500-character names are refused politely. (Task 6)

## File Structure

```
backend/
  build.gradle, settings.gradle, gradlew*
  src/main/java/app/queue/
    QueueApplication.java
    shared/       SalonClock, TimeRange, Actor, ErrorCode, BusinessException, ApiErrorHandler, RateLimiter
    salon/        SalonDirectory + records;  internal/ JdbcSalonDirectory
    identity/     SignedInUser;              internal/ SecurityConfig, user lookup, SessionController
    scheduling/   StaffCalendar, BlockKind, SlotCalculator;  internal/ JdbcStaffCalendar
    history/      HistoryLog;                internal/ JdbcHistoryLog
    bookings/     Bookings + records;        internal/ BookingService, PublicBookingController, OwnerBookingController
    demo/         SampleSalon
  src/main/resources/application.yml, application-dev.yml, db/migration/V1..V4
  src/test/java/app/queue/   mirrors the above, plus support/IntegrationTest, support/TestClock
client/                      Expo app: iPhone, Android and web
  app/s/[slug].tsx           public booking page (web)
  app/staff/sign-in.tsx      staff sign-in (all platforms)
  app/staff/index.tsx        signed-in placeholder, replaced in plan 2
  components/booking/        ServicePicker, StaffPicker, SlotPicker, DetailsForm, Confirmation
  lib/api.ts, lib/time.ts, lib/session.ts
  e2e/booking.spec.ts
application-local.yml (git-ignored), .env.example, .gitignore, .gitattributes, .github/workflows/ci.yml, README.md
```

Code outside a module may use only the types directly in that module's package, never its `internal` package.

---

### Task 0: The safety net

Adapted from the OO Studio framework (spec section 16). Nothing else is built until this is in place, because the repository is public from its first push.

**Files:**
- Create: `.gitignore`, `.gitattributes`, `CLAUDE.md`, `.claude/skills/new-feature/SKILL.md`
- Create: `.githooks/pre-commit`, `.betterleaks.toml`
- Create: `.github/ISSUE_TEMPLATE/feature.yml`, `.github/ISSUE_TEMPLATE/bug.yml`, `.github/pull_request_template.md`, `.github/dependabot.yml`, `.github/workflows/security.yml`

- [ ] **Step 1: Install the GitHub CLI and sign in (user).** Run `winget install GitHub.cli`, then `gh auth login` in a new terminal. Claude never handles the GitHub password or token.

- [ ] **Step 2: Initialise the repository.** Run `git init -b main`. `.gitignore` covers `.env`, `.env.*` except `.env.example`, `application-local.yml`, `build/`, `.gradle/`, `node_modules/`, `.expo/`, `dist/`, `test-results/`. `.gitattributes` sets `* text=auto` and `gradlew text eol=lf`.

- [ ] **Step 3: Install Betterleaks 2.0.3** from its GitHub release (`betterleaks_2.0.3_windows_x64.zip`), after checking it against the release's `checksums.txt`. Copy the upstream default config into `.betterleaks.toml` and pin it, as its README recommends.

- [ ] **Step 4: Write the pre-commit hook** in `.githooks/pre-commit`, and run `git config core.hooksPath .githooks`:

```sh
git diff --cached | betterleaks stdin --git-diff --config .betterleaks.toml \
  --validate=false --analyze=false --redact
```

`--validate=false --analyze=false` means a found secret is never sent to anyone to check whether it works.

- [ ] **Step 5: Prove the hook works.** Stage a file containing a made-up key in a real key format, such as a fake `ghp_` GitHub token built at run time, and commit. Expected: commit refused, with the key shown redacted. Then remove the file. Expected: commit succeeds.

- [ ] **Step 6: Write `security.yml`.** It runs on pull requests and pushes to `main`, as two jobs:
  - `secrets`: Betterleaks 2.0.3 over the full history (`betterleaks git . --validate=false --analyze=false --redact`), downloaded and checked against its checksum.
  - `code-scan`: Semgrep 1.190.0 (`semgrep scan --config p/default --error`), from the pinned `semgrep/semgrep` image.

  Pin each GitHub Action to a full commit hash.

- [ ] **Step 7: Write `dependabot.yml`.** Three ecosystems, checked weekly: `gradle` in `/backend`, `npm` in `/client`, `github-actions` in `/`. For npm, ignore version updates to `expo`, `expo-*`, `react`, `react-dom`, `react-native` and `react-native-*`. Security updates still arrive for them, and Expo upgrades are done by hand with `npx expo install --fix`.

- [ ] **Step 8: Write the templates.**
  - **Feature issue:** what and why, who it's for, expected behaviour, limits, acceptance criteria.
  - **Bug issue:** what happened, what was expected, steps, severity.
  - **Pull request:** linked issue, summary, how it was built, test results, security scan results, known limits.

- [ ] **Step 9: Write `CLAUDE.md`.** Under 60 lines:
  - the spec and current plan are the source of truth
  - nothing is built without an approved plan
  - one issue, branch and pull request per task
  - the global constraints of this plan
  - never commit secrets or read `.env`
  - never run active ZAP scans against anything but our own app in CI
  - merges and releases need the user's go-ahead

- [ ] **Step 10: Write the `/new-feature` skill.** It follows the framework's 13 steps, using the skills already in use:
  1. Read the GitHub Issue with `gh issue view`.
  2. Read the spec and code.
  3. Brainstorm, then write the spec.
  4. Wait for approval.
  5. Write the plan, then build.
  6. Run the tests, Semgrep and Betterleaks.
  7. Open a pull request filled in from the template.

- [ ] **Step 11: Scan everything before going public.** Run `betterleaks git . --validate=false --analyze=false --redact`. Expected: no findings. Commit as `chore: safety net (secret checks, scanning, templates, project rules)`.

- [ ] **Step 12: Create the public repository (ask the user first, since this publishes the code).**
  - Run `gh repo create queue --public --source . --push`.
  - Turn on Dependabot alerts and security updates through `gh api`.
  - Confirm that secret scanning and push protection are on.
  - Add a ruleset on `main` that requires a pull request and the `secrets`, `code-scan`, `build` and `access` checks. The last two are named here and first run in Task 1.

- [ ] **Step 13: Create the issues.** Make one feature issue for each of Tasks 1-11, with its acceptance criteria taken from this plan, and a `plan-1` label. Expected: `gh issue list` shows 11.

---

### Task 1: A backend that starts, connects and checks itself

**Files:**
- Create: `.env.example`, `README.md`, `.github/workflows/ci.yml`
- Create: `backend/` Gradle project, `QueueApplication.java`, `application.yml`
- Create: `shared/package-info.java`, `shared/SalonClock.java`, `shared/TimeRange.java`
- Test: `support/IntegrationTest.java`, `support/TestClock.java`, `ModularityTest.java`, `HealthTest.java`, `shared/TimeRangeTest.java`

**Interfaces:**
- Produces:
  - `interface SalonClock { Instant now(UUID orgId); }` with a system-time bean
  - `record TimeRange(Instant start, Instant end)`: rejects `end <= start`; `boolean overlaps(TimeRange)`, `boolean contains(TimeRange)`, `Duration length()`
  - `@IntegrationTest`: composed annotation that starts the full app on a random port against one embedded PostgreSQL started once per test run (`EmbeddedPostgres.builder()`, binaries version matching Supabase's major version), with a fresh database per test class created from a migrated template
  - `TestClock implements SalonClock`: primary bean in tests, `void set(Instant)`, reset before each test to `2027-01-11T04:30:00Z` (Monday, 10:00 in Kolkata)

- [ ] **Step 1: Start the branch** `task-1-backend-skeleton` from `main`. The repository was set up in Task 0.

- [ ] **Step 2: Generate the backend** from start.spring.io: Gradle Groovy, Java 25, Boot 4.2.0, group `app`, package `app.queue`, dependencies `web,data-jdbc,flyway,postgresql,security,validation,actuator,session-jdbc,modulith`. Then:
  - set `springModulithVersion` to `2.2.0`
  - remove `spring-modulith-starter-jdbc` and the Modulith observability and actuator entries, because we write our own outbox in plan 2
  - add the `org.gradle.toolchains.foojay-resolver-convention` plugin to `settings.gradle`, which is what downloads Java 25
  - add test dependencies `io.zonky.test:embedded-postgres:2.2.3` and the `io.zonky.test.postgres:embedded-postgres-binaries-bom` pinned to Supabase's major version

- [ ] **Step 3: Write the failing tests**

```java
class ModularityTest {
  @Test void modulesRespectTheirBoundaries() {
    ApplicationModules.of(QueueApplication.class).verify();
  }
}

@IntegrationTest class HealthTest {
  @Test void reportsHealthyWithDatabase() {
    // GET /actuator/health -> 200, body status "UP"
  }
}

class TimeRangeTest {
  @Test void touchingRangesDoNotOverlap()   // 14:00-15:00 vs 15:00-15:45 -> false
  @Test void partlyCoveredRangesOverlap()   // 14:00-15:00 vs 14:59-15:45 -> true
  @Test void emptyOrBackwardsRangeIsRefused() // IllegalArgumentException
}
```

- [ ] **Step 4: Run** `cd backend && ./gradlew test`. Expected: FAIL (missing types, and health returns 401).

- [ ] **Step 5: Implement.** `shared` is declared `@ApplicationModule(type = OPEN)`. Until Task 4, a minimal security configuration permits `/actuator/health` and denies everything else. Only the health endpoint is exposed. The app reads `QUEUE_DB_URL`, `QUEUE_DB_USER` and `QUEUE_DB_PASSWORD` from the environment, loaded from `.env`. `.env.example` lists them with placeholders and a comment showing the session-pooler address format. Hikari pool size 10, under the free plan's connection limit.

- [ ] **Step 6: Run** `./gradlew test`. Expected: PASS. The first run downloads the PostgreSQL binaries once.

- [ ] **Step 6b: Connect to Supabase (user).** The user creates a Supabase project in the region nearest them, switches off its Data API, creates a `queue_app` database user that owns a `queue` schema, and puts the session-pooler connection details in `.env`. Claude never sees or types the password. Then run the app with `./gradlew bootRun`, open `http://localhost:8080/actuator/health`, and expect `UP`.

- [ ] **Step 7: Add CI** in `.github/workflows/ci.yml`. On push and pull request, on `ubuntu-latest`, set up Java 25 and run two jobs: `build` runs `./gradlew build -PexcludeTags=access` in `backend`, and `access` runs `./gradlew test -PincludeTags=access`. Until Task 4 adds access tests, `access` passes with nothing to run. CI uses embedded PostgreSQL too, so it needs no secrets. README covers prerequisites, setting up Supabase and `.env`, and how to run the app and tests.

- [ ] **Step 8: Commit** `feat: backend skeleton with module checks and CI`

---

### Task 2: The database refuses double bookings

**Files:**
- Create: `db/migration/V1__salon_and_people.sql`, `db/migration/V2__scheduling.sql`
- Create: `shared/ErrorCode.java`, `shared/BusinessException.java`, `scheduling/BlockKind.java`, `scheduling/StaffCalendar.java`, `scheduling/internal/JdbcStaffCalendar.java`
- Test: `scheduling/StaffCalendarTest.java`, `scheduling/DoubleBookingTest.java`, `SchemaRulesTest.java`, `support/Fixtures.java`

**Interfaces:**
- Consumes: `TimeRange`, `@IntegrationTest`
- Produces:
  - `enum BlockKind { APPOINTMENT, TICKET, WAIT_LIMIT, BREAK }`
  - `interface StaffCalendar`
    - `UUID reserve(UUID orgId, UUID staffId, TimeRange during, BlockKind kind, UUID appointmentId)`; `appointmentId` is null unless kind is `APPOINTMENT`
    - `void move(UUID orgId, UUID blockId, UUID newStaffId, TimeRange during)`
    - `void release(UUID orgId, UUID blockId)`
    - `Map<UUID, List<TimeRange>> reserved(UUID orgId, Collection<UUID> staffIds, TimeRange window)`: active only, sorted by start, with an entry for every requested id
  - `enum ErrorCode` with an HTTP status each: `SLOT_TAKEN` 409, `INVALID_START` 422, `TOO_SOON` 422, `TOO_FAR` 422, `OUTSIDE_HOURS` 422, `STAFF_NOT_QUALIFIED` 422, `KEY_REUSED` 422, `INVALID_INPUT` 400, `NOT_FOUND` 404, `RATE_LIMITED` 429, `TRY_AGAIN` 503
  - `BusinessException(ErrorCode code, String message)`, unchecked
  - `Fixtures.salon()` -> `record SalonIds(UUID orgId, UUID branchId, UUID staffA, UUID staffB)`, inserted with plain SQL

- [ ] **Step 1: Write the migrations.** Install `btree_gist` in the `extensions` schema, where Supabase keeps extensions, so the migration reads `CREATE EXTENSION IF NOT EXISTS btree_gist SCHEMA extensions;` and the connection's search path is `queue, extensions`. The embedded test database creates an `extensions` schema first so the same migration runs there. All ids are `uuid`. Every table except `organization` and `app_user` has `org_id uuid NOT NULL` and `UNIQUE (org_id, id)`, and references to business tables use `(org_id, x_id)`.

| Table | Columns beyond `id`, `org_id` |
|---|---|
| `organization` | `slug` unique, `name`, `currency char(3)` |
| `branch` | `name`, `time_zone` |
| `opening_hours` | `branch_id`, `weekday` 1-7, `opens time`, `closes time`, check `closes > opens` |
| `app_user` | `email` unique on `lower(email)`, `password_hash` |
| `membership` | `user_id`, `role` in (`OWNER`,`EMPLOYEE`), unique `(org_id, user_id)` |
| `staff_member` | `branch_id`, `user_id` nullable, `display_name`, `active` |
| `service` | `name`, `duration_min > 0`, `buffer_min >= 0`, `price_minor >= 0`, `active` |
| `staff_skill` | `staff_id`, `service_id`, primary key on all three |
| `shift` | `staff_id`, `weekday`, `starts time`, `ends time`, check `ends > starts` |
| `customer` | `name`, `email` nullable, `phone` nullable |
| `appointment` | `branch_id`, `customer_id`, `service_id`, `requested_staff_id` nullable, `price_minor`, `currency`, `duration_min`, `buffer_min`, `status` in (`CONFIRMED`,`CANCELLED`,`NO_SHOW`), `checked_in_at` nullable, `version int default 0`, `created_at` |

`V2__scheduling.sql`:

```sql
CREATE EXTENSION IF NOT EXISTS btree_gist SCHEMA extensions;

CREATE TABLE time_block (
  id             uuid PRIMARY KEY,
  org_id         uuid NOT NULL REFERENCES organization,
  staff_id       uuid NOT NULL,
  during         tstzrange NOT NULL,
  kind           text NOT NULL CHECK (kind IN ('APPOINTMENT','TICKET','WAIT_LIMIT','BREAK')),
  appointment_id uuid,
  active         boolean NOT NULL DEFAULT true,
  UNIQUE (org_id, id),
  FOREIGN KEY (org_id, staff_id) REFERENCES staff_member (org_id, id),
  FOREIGN KEY (org_id, appointment_id) REFERENCES appointment (org_id, id),
  CHECK ((kind = 'APPOINTMENT') = (appointment_id IS NOT NULL)),
  CHECK (NOT isempty(during) AND lower_inc(during) AND NOT upper_inc(during)),
  CONSTRAINT no_double_booking
    EXCLUDE USING gist (staff_id WITH =, during WITH &&) WHERE (active)
);
CREATE UNIQUE INDEX one_active_block_per_appointment
  ON time_block (appointment_id) WHERE active;
```

Add `V2_1__lock_supabase_roles.sql`:
- Enable row-level security on every table, with no policies. The app's own database user owns the tables, so it isn't affected.
- In a `DO` block, revoke everything on schema `queue` from the roles `anon` and `authenticated`, but only if those roles exist. They exist on Supabase but not in the test database.

- [ ] **Step 2: Write the failing tests**

```java
// StaffCalendarTest
backToBackReservationsAreAllowed()        // 14:00-15:00 then 15:00-15:45, same stylist
overlappingReservationIsRefused()         // code SLOT_TAKEN
sameTimeDifferentStylistIsAllowed()
releasedTimeCanBeReservedAgain()
movingOntoTakenTimeFailsAndKeepsOriginal() // SLOT_TAKEN, then reserved() shows the old place
cannotReserveAnotherSalonsStylist()       // org A + staff of org B -> NOT_FOUND, no row
reservedReturnsOnlyTheWindowSorted()

// SchemaRulesTest @Tag("access")
everyTableHasRowLevelSecurityOn()        // reads pg_class for schema queue; future tables included
supabasePublicRolesCannotReadAnything()  // creates anon in the test DB, re-runs the V2_1 revoke,
                                         // SET ROLE anon, SELECT from time_block -> permission denied

// DoubleBookingTest. Calls StaffCalendar directly, so no application-level check is involved
@Test void oneHundredSimultaneousReservationsLetExactlyOneThrough() {
  // 100 virtual threads released together by a CountDownLatch,
  // same stylist, 14:00-15:00, kind BREAK, each in its own transaction
  assertThat(succeeded).isEqualTo(1);
  assertThat(failedWith(SLOT_TAKEN)).isEqualTo(99);
  assertThat(activeBlocksInDatabase()).isEqualTo(1);
}
```

- [ ] **Step 3: Run** `./gradlew test --tests '*StaffCalendar*' --tests '*DoubleBooking*'`. Expected: FAIL.

- [ ] **Step 4: Implement `JdbcStaffCalendar`.** Uses `JdbcClient` and joins the caller's transaction. `move` is one `UPDATE`. `move` and `release` on a missing or inactive block throw `NOT_FOUND`. Translate database errors by SQLSTATE: `23P01` to `SLOT_TAKEN`, `23503` on the staff key to `NOT_FOUND`. Let a deadlock (`40P01`) through as Spring's own exception, since only the code that owns the transaction can retry it. In `DoubleBookingTest`, retry a deadlocked attempt up to 3 times, matching the spec.

- [ ] **Step 5: Run** the same command. Expected: PASS. Then run `DoubleBookingTest` 5 times with `--rerun` to check it is stable.

- [ ] **Step 6: Commit** `feat: staff calendar with database-enforced double-booking protection`

---

### Task 3: Salon details and the sample salon

**Files:**
- Create: `salon/SalonDirectory.java`, `salon/Salon.java`, `salon/ServiceOffering.java`, `salon/StaffMember.java`, `salon/internal/JdbcSalonDirectory.java`, `demo/SampleSalon.java`, `application-dev.yml`
- Test: `salon/SalonDirectoryTest.java`, `demo/SampleSalonTest.java`

**Interfaces:**
- Produces:
  - `record Salon(UUID orgId, UUID branchId, String slug, String name, ZoneId zone, String currency)`
  - `record ServiceOffering(UUID id, String name, Duration duration, Duration buffer, long priceMinor)`
  - `record StaffMember(UUID id, String displayName)`
  - `interface SalonDirectory`
    - `Salon bySlug(String slug)`, `Salon byOrg(UUID orgId)`
    - `List<ServiceOffering> services(UUID orgId)`, `ServiceOffering service(UUID orgId, UUID serviceId)`
    - `List<StaffMember> qualifiedStaff(UUID orgId, UUID serviceId)`: active only, by name
    - `List<TimeRange> workingTimes(UUID orgId, UUID staffId, LocalDate day)`: where shift and opening hours overlap
    - anything missing, or belonging to another salon, throws `NOT_FOUND`
  - `SampleSalon.create(String slug)` -> `UUID orgId`

**Sample salon:** Glow Salon, `Asia/Kolkata`, `INR`, open every day 10:00-20:00, all shifts the same.

| Service | Minutes | Buffer | Price | Who |
|---|---|---|---|---|
| Haircut | 45 | 0 | 60000 | Priya, Ravi |
| Hair colour | 60 | 0 | 250000 | Priya, Sana |
| Beard trim | 20 | 5 | 30000 | Ravi |
| Facial | 45 | 10 | 150000 | Sana |

Only Priya and Ravi cut hair, so that Ravi is the one real alternative for Anu in the demo story.

- [ ] **Step 1: Write the failing tests**

```java
// SalonDirectoryTest
workingTimeIsWhereShiftAndOpeningHoursOverlap() // open 10-20, shift 09-17 -> 10-17
dayOffGivesNoWorkingTime()
londonShiftStaysAtNineLocalOnClockChangeDay()
  // Europe/London, 09:00 shift: 2027-03-27 -> 09:00Z, 2027-03-28 -> 08:00Z
inactiveStaffAreNotOffered()
anotherSalonsServiceIsNotFound()

// SampleSalonTest
createsFourServicesAndThreeStylists()
onlyPriyaAndRaviCutHair()
twoSampleSalonsAreIndependent()   // slugs "glow-a", "glow-b", different ids
```

- [ ] **Step 2: Run** `./gradlew test --tests '*SalonDirectory*' --tests '*SampleSalon*'`. Expected: FAIL.
- [ ] **Step 3: Implement.** Convert local times with `ZonedDateTime.of(day, time, zone)`. In the `dev` profile only, create slug `glow` at startup if it is missing.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `feat: salon directory and sample salon`

---

### Task 4: Staff sign-in

**Files:**
- Create: `db/migration/V3__sessions.sql` (Spring Session's own PostgreSQL schema, copied from its jar; set `spring.session.jdbc.initialize-schema: never`)
- Create: `identity/SignedInUser.java`, `identity/internal/SecurityConfig.java`, `identity/internal/ClientAwareSessionIdResolver.java`, `identity/internal/SalonUserDetailsService.java`, `identity/internal/SessionController.java`, `shared/Actor.java`, `shared/RateLimiter.java`, `shared/ApiErrorHandler.java`
- Modify: `demo/SampleSalon.java`
- Test: `identity/SignInTest.java` (tagged `access`), `shared/RateLimiterTest.java`

**Interfaces:**
- Produces:
  - `record SignedInUser(UUID userId, UUID orgId, Role role, UUID staffId)`; `staffId` is null for an owner who doesn't cut hair; `enum Role { OWNER, EMPLOYEE }`
  - `record Actor(Kind kind, UUID userId)`, `enum Kind { CUSTOMER, EMPLOYEE, OWNER, SYSTEM }`, and `Actor.customer()`
  - `RateLimiter.check(String action, String clientKey, int max, Duration window)`: throws `RATE_LIMITED`
  - `POST /api/session {email, password}` -> 200 `{role, displayName, salonName}`; `GET /api/session` -> the same, or 401; `DELETE /api/session` -> 204
  - **Two kinds of client.** A request carrying `X-Queue-Client: app` is an app: its session id travels in the `X-Auth-Token` header (returned on sign-in) and no cookie is set. Any other request is a browser: session cookie, plus CSRF protection.

**Access rules:** `/api/public/**`, `POST /api/session` and health are open. `/api/owner/**` needs OWNER. `/api/staff/**` needs either role. Everything else is denied.

- [ ] **Step 1: Write the failing tests**

```java
// SignInTest
ownerSignsInAndSeesTheirSalon()
wrongPasswordAndUnknownEmailLookTheSame()   // same 401 body for both
emailIsNotCaseSensitive()
employeeCannotOpenOwnerApi()                // GET /api/owner/anything -> 403
signedOutSessionStopsWorking()
browserSignInWithoutCsrfTokenIsRefused()    // 403
sessionCookieIsHttpOnlyAndSameSiteLax()
appSignInReturnsTokenAndSetsNoCookie()      // X-Auth-Token header present, no Set-Cookie
appTokenWorksWithoutCsrf()
signedOutAppTokenStopsWorking()
unknownWebsiteIsRefusedByCors()             // Origin https://evil.example -> no CORS headers
knownWebOriginMaySendCookies()              // Origin http://localhost:8081 -> credentials allowed
eleventhAttemptInFiveMinutesIsBlocked()     // 429, code RATE_LIMITED

// RateLimiterTest
allowsUpToTheLimitThenRecoversAfterTheWindow()
countsClientsSeparately()
```

- [ ] **Step 2: Run** `./gradlew test --tests '*SignIn*' --tests '*RateLimiter*'`. Expected: FAIL.
- [ ] **Step 3: Implement.**
  - Passwords use Spring's `DelegatingPasswordEncoder`. Change the session id on sign-in.
  - `ClientAwareSessionIdResolver` implements Spring Session's `HttpSessionIdResolver`, choosing the header or cookie resolver by `X-Queue-Client`.
  - CSRF uses Spring Security's single-page-app setup (readable cookie plus header) for browsers. It is skipped for `/api/public/**`, which carries no signed-in identity, and for app requests, which carry no cookie a forged page could borrow.
  - CORS allows only the origins in `queue.web.origins` (dev: `http://localhost:8081`, the Expo web server), with credentials. Phone apps aren't affected by CORS.
  - Sign-in limit: 10 attempts per 5 minutes, per IP address and email together **(my call)**.
  - `RateLimiter` is an in-memory fixed window with expired entries removed. That is enough for the single server in the spec. It measures real time, not `SalonClock`.
  - `ApiErrorHandler` turns `BusinessException` into problem+json with `code`, and validation failures into `INVALID_INPUT` with a `fields` map. Unexpected errors return a plain 500 with no internal detail.
  - `SampleSalon` adds `owner@<slug>.example` plus `priya@`, `ravi@` and `sana@`, using the password in `queue.sample.password`. If that property is not set, it creates no logins.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `feat: staff sign-in for apps and browsers, with roles and rate limiting`

---

### Task 5: Finding times and booking them

**Files:**
- Create: `db/migration/V4__booking_support.sql`, `scheduling/SlotCalculator.java`, `history/HistoryLog.java`, `history/internal/JdbcHistoryLog.java`, `bookings/Bookings.java`, `bookings/BookingRequest.java`, `bookings/Booking.java`, `bookings/Slot.java`, `bookings/internal/BookingService.java`
- Test: `scheduling/SlotCalculatorTest.java`, `bookings/BookingRulesTest.java`, `bookings/BookingRaceTest.java`

**Interfaces:**
- Consumes: `SalonDirectory`, `StaffCalendar`, `SalonClock`, `Actor`
- Produces:
  - `static List<Instant> SlotCalculator.slots(List<TimeRange> working, List<TimeRange> reserved, Duration needed, ZoneId zone, Instant earliest, Instant latest)`: pure, starts on local :00, :15, :30 and :45
  - `HistoryLog.record(UUID orgId, Actor actor, String action, UUID subjectId, Map<String, ?> details)`: must run inside an existing transaction
  - `record BookingRequest(UUID serviceId, UUID staffId, Instant start, String customerName, String email, String phone)`; null `staffId` means "anyone"
  - `record Booking(UUID id, String serviceName, UUID staffId, String staffName, Instant start, Instant end, long priceMinor, String currency)`; `end` leaves out the buffer
  - `record Slot(Instant start, List<UUID> staffIds)`
  - `interface Bookings`
    - `List<Slot> availableSlots(UUID orgId, UUID serviceId, UUID staffId, LocalDate day)`
    - `Booking book(UUID orgId, BookingRequest request, UUID idempotencyKey, Actor actor)`

- [ ] **Step 1: Write the migration.**
  - `history_entry(id, org_id, occurred_at, actor_kind, actor_user_id, action, subject_id, details jsonb)`, with a trigger that rejects `UPDATE`. `DELETE` stays possible, because expired demo salons must be removable.
  - `idempotency_key(org_id, key uuid, request_hash text, appointment_id uuid, created_at, PRIMARY KEY (org_id, key))`, with the foreign key to `appointment` marked `DEFERRABLE INITIALLY DEFERRED`.

- [ ] **Step 2: Write the failing tests**

```java
// SlotCalculatorTest (no database)
emptyDayOffersEveryQuarterHour()          // 10:00-12:00, 45 min -> 10:00, 10:15 ... 11:15
lastSlotMayFinishExactlyAtClosing()       // 11:15-12:00 is included
bufferMustAlsoFitBeforeClosing()          // 45 + 10 min -> last is 11:00
slotsSkipReservedTime()                   // reserved 10:30-11:00, 30 min -> 10:00, 11:00, 11:15, 11:30
reservationEndingOffGridStartsAtNextQuarter() // reserved until 10:50 -> first is 11:00
slotsStayInsideTheBookingWindow()

// BookingRulesTest. The clock reads Monday 10:00 in Kolkata
bookingSavesAppointmentReservationAndHistoryTogether()
priceIsFixedAtBookingTime()               // later price change doesn't alter it
refuses29MinutesAheadAccepts30()          // TOO_SOON; the clock is set so 30 is on the grid
refusesMoreThan30DaysAhead()              // TOO_FAR
refusesStartOffTheQuarterHour()           // 15:07 -> INVALID_START
refusesOutsideWorkingTime()               // OUTSIDE_HOURS
refusesUnqualifiedStylist()               // Sana + Haircut -> STAFF_NOT_QUALIFIED
anyonePicksTheLeastBookedStylist()        // Priya has 60 min that day, Ravi 20 -> Ravi
anyoneTiesGoByName()                      // both free -> Priya
repeatedKeyReturnsTheFirstBooking()       // same id, one row
repeatedKeyWithDifferentDetailsIsRefused() // KEY_REUSED
refusedBookingLeavesNothingBehind()       // no customer, appointment, history or key rows
anotherSalonsServiceIsNotFound()

// BookingRaceTest
oneHundredPeopleBookOnePriyaSlot()        // 1 booking, 99 SLOT_TAKEN
oneHundredPeopleBookAnyoneForOneHaircutSlot() // 2 bookings (Priya and Ravi), 98 SLOT_TAKEN
sameKeySentTenTimesAtOnceMakesOneBooking()    // 10 identical answers, 1 row
```

- [ ] **Step 3: Run** `./gradlew test --tests '*SlotCalculator*' --tests '*Booking*'`. Expected: FAIL.

- [ ] **Step 4: Implement `SlotCalculator` and `availableSlots`.** For "anyone", merge every qualified stylist's slots by start time.

- [ ] **Step 5: Implement `book`.** The order matters:

```
load service and candidates (the chosen stylist, or everyone qualified,
  fewest reserved minutes that local day first, then by name)
check grid, 30-minute and 30-day limits, working time
for each candidate who passes:
  in ONE new transaction:
    insert idempotency key with a pre-generated appointment id, ON CONFLICT DO NOTHING
      nothing inserted -> same request hash: return that booking
                       -> different hash: KEY_REUSED
    insert customer, insert appointment
    StaffCalendar.reserve(...)
    HistoryLog.record(..., "BOOKED", ...)
  SLOT_TAKEN -> transaction rolled back, try the next candidate
  deadlock   -> retry this candidate, up to 3 times, then TRY_AGAIN
nobody left -> SLOT_TAKEN
```

  Each candidate needs its own transaction because PostgreSQL abandons a transaction after a constraint failure. Inserting the key first makes a simultaneous duplicate wait for the first request, then return its result. **A repeated key is looked up before any other check**, so a retry still succeeds after the slot has been taken by the original request or has slipped inside 30 minutes. With "anyone" and no candidate working at that time, the answer is `OUTSIDE_HOURS`.

- [ ] **Step 6: Run** the same command. Expected: PASS. Run `BookingRaceTest` 5 times with `--rerun`.
- [ ] **Step 7: Commit** `feat: availability and race-safe booking`

---

### Task 6: The booking API

**Files:**
- Create: `bookings/internal/PublicBookingController.java`, `bookings/internal/OwnerBookingController.java`
- Test: `bookings/PublicBookingApiTest.java`, `bookings/OwnerBookingApiTest.java` (tagged `access`)

**Interfaces:**
- Consumes: `Bookings`, `SalonDirectory`, `SignedInUser`, `RateLimiter`
- Produces:

```text
GET  /api/public/salons/{slug}
     -> { slug, name, timeZone, currency,
          services: [{ id, name, durationMinutes, priceMinor, staff: [{ id, name }] }] }
GET  /api/public/salons/{slug}/slots?serviceId=&day=YYYY-MM-DD[&staffId=]
     -> { slots: [{ start }] }
POST /api/public/salons/{slug}/appointments     header Idempotency-Key: <uuid>
     { serviceId, staffId?, start, name, email?, phone? }
     -> 201 { id, serviceName, staffName, start, end, priceMinor, currency }
POST /api/owner/appointments                    same body, header and answer
```

- [ ] **Step 1: Write the failing tests**

```java
// PublicBookingApiTest
showsServicesWithTheirStylists()
bookedTimeDisappearsFromSlots()
bookingReturns201WithTheSummary()
takenSlotReturns409WithCode()             // code SLOT_TAKEN
unknownSalonReturns404()
missingIdempotencyKeyReturns400()
namesKeepAccentsEmojiAndOtherScripts()    // "Zoë 🌸", "മീര"
blankAndOverlongNamesAreRefused()         // "   ", 101 characters -> INVALID_INPUT, fields.name
badEmailIsRefusedButEmailIsOptional()
twentyFirstBookingInAnHourIsBlocked()     // 429
responsesNeverContainStaffEmails()

// OwnerBookingApiTest
ownerBookingFollowsTheSameRules()         // overlap -> 409
ownerBookingIsRecordedAgainstTheOwner()   // history actor OWNER with user id
employeeCannotUseOwnerBooking()           // 403
ownerCannotBookAnotherSalonsService()     // 404
```

- [ ] **Step 2: Run** `./gradlew test --tests '*BookingApi*'`. Expected: FAIL.
- [ ] **Step 3: Implement.** Trim names, 1 to 100 characters. Phone is optional, up to 30 characters. Public limit: 20 bookings per IP address per hour **(my call)**, read from `queue.limits.bookings-per-hour` so the `dev` profile can raise it to 1000 for repeated browser tests. Set `server.forward-headers-strategy: native`, so the visitor's address is right behind Caddy. The organization always comes from the slug or the session, never from the request body.
- [ ] **Step 4: Run** `./gradlew build`. Expected: PASS, including `ModularityTest`.
- [ ] **Step 5: Commit** `feat: public and owner booking API`

---

### Task 7: Agree the look

The spec makes visual design its own step with mockups, before any frontend is built.

**Files:**
- Create: `docs/design/look.md`

- [ ] **Step 1: Show mockups** of the public booking page at phone and desktop width, and the staff sign-in screen on a phone, in two or three clearly different directions. Cover: choosing a service, choosing a stylist or "anyone", choosing a time, details, confirmation, no times left, and "that time was just taken".
- [ ] **Step 2: Wait for the user to choose.** Task 8 does not start without this.
- [ ] **Step 3: Record** the chosen colours, type, spacing and component styles in `docs/design/look.md`, as theme values the app will import, including text contrast of at least 4.5:1.
- [ ] **Step 4: Commit** `docs: agreed look`

---

### Task 8: The public booking page

**Files:**
- Create: `client/` (`npx create-expo-app@latest client`, the default TypeScript template with Expo Router), `app/s/[slug].tsx`, `theme.ts`, the five components in `components/booking/`, `lib/api.ts`, `lib/time.ts`, `playwright.config.ts`, `e2e/booking.spec.ts`
- Modify: `.github/workflows/ci.yml`, `README.md`
- Test: `client/lib/time.test.ts` and `client/components/booking/SlotPicker.test.tsx` (jest-expo), `client/e2e/booking.spec.ts` (Playwright on the web build)

**Interfaces:**
- Consumes: the Task 6 API and the look from Task 7
- Produces:
  - `lib/api.ts`: base address from `EXPO_PUBLIC_API_URL`; sends `X-Queue-Client: app` and the token on phones, `credentials: "include"` and the CSRF header on web. Exports `getSalon(slug)`, `getSlots(slug, { serviceId, staffId?, day })`, `createBooking(slug, input, idempotencyKey)`, and `class ApiError extends Error { code: string; fields?: Record<string, string> }`
  - `lib/time.ts`: `formatTime(iso: string, timeZone: string): string`, `salonToday(timeZone: string, now: Date): string` (YYYY-MM-DD)

- [ ] **Step 1: Set up** the project. Run the web version with `npx expo start --web` on port 8081 against the backend on 8080; the backend's CORS setting from Task 4 allows it. Booking pages are web-only routes, since customers never install the app.

- [ ] **Step 2: Write the failing tests**

```ts
// SlotPicker.test.tsx
showsTimesInTheSalonsTimeZone()
saysSoWhenTheDayIsFull()             // "No times left on this day"

// time.test.ts
formatTime("2027-01-11T09:30:00Z", "Asia/Kolkata")            // "3:00 PM"
salonToday("Asia/Kolkata", new Date("2027-01-11T20:00:00Z"))  // "2027-01-12"

// booking.spec.ts, against the real backend (dev profile) with the sample salon.
// Every test books tomorrow or later and takes the first free time, so it passes
// at any hour and on repeated runs
"books a haircut with Priya and shows the confirmation"
"books with anyone and shows who was assigned"
"shows a fresh list when the chosen time was just taken"
   // book the same slot through the API after the page loads, then submit.
   // Expect "That time was just taken. Here's what's still free." Typed details are kept
"explains when the chosen time is now too soon"    // intercept the POST and answer TOO_SOON
"double-clicking Book makes one booking"
"shows salon time when the visitor is in another time zone"  // browser set to America/New_York
"can be completed with the keyboard only"
"works at 360 px wide without sideways scrolling"
```

- [ ] **Step 3: Run** `npx jest` and `npx playwright test`. Expected: FAIL.
- [ ] **Step 4: Implement.** One page, four steps: service, stylist, time, details. Create the idempotency key when the details step opens, reuse it for retries, and replace it when the chosen time changes. On `SLOT_TAKEN` or `TOO_SOON`, return to the time step with refreshed slots. Show the salon's time zone when the visitor's differs. The page makes no scheduling decisions of its own.
- [ ] **Step 5: Run** both commands again. Expected: PASS.
- [ ] **Step 6: Extend CI** to type-check the app, run Jest, export the web build (`npx expo export --platform web`), and run Playwright on it against the backend using embedded PostgreSQL (a `e2e` profile). README gains the full "run it locally" steps.
- [ ] **Step 7: Commit** `feat: public booking page`

---

### Task 9: Staff sign-in on iPhone and Android

This proves early that the phone apps work, before plan 2 builds the employee's day on them.

**Files:**
- Create: `client/app/staff/sign-in.tsx`, `client/app/staff/index.tsx`, `client/lib/session.ts`
- Test: `client/app/staff/sign-in.test.tsx`, `client/lib/session.test.ts`

**Interfaces:**
- Consumes: the Task 4 session API, `lib/api.ts`
- Produces: `lib/session.ts`: `signIn(email, password): Promise<SessionInfo>`, `currentSession(): Promise<SessionInfo | null>`, `signOut(): Promise<void>`, with `type SessionInfo = { role: "OWNER" | "EMPLOYEE"; displayName: string; salonName: string }`. On phones the token is kept with `expo-secure-store`; on web nothing is stored, because the cookie does the job.

- [ ] **Step 1: Write the failing tests**

```ts
// session.test.ts (expo-secure-store mocked)
"keeps the token in secure storage after signing in on a phone"
"forgets the token after signing out"
"treats a 401 as signed out and clears the stored token"

// sign-in.test.tsx
"shows the salon and name after signing in"      // "Priya, Glow Salon"
"shows one message for a wrong email or password" // "That email and password don't match"
"disables the button while signing in"
"explains when too many attempts were made"       // RATE_LIMITED
```

- [ ] **Step 2: Run** `npx jest`. Expected: FAIL.
- [ ] **Step 3: Implement** the two screens in the agreed look. The signed-in screen only shows who you are and a sign-out button; plan 2 replaces it with the employee's day.
- [ ] **Step 4: Run** `npx jest`. Expected: PASS.
- [ ] **Step 5: Check on real phones (user).** Set `EXPO_PUBLIC_API_URL` to the computer's address on the home Wi-Fi, such as `http://192.168.1.20:8080`, run `npx expo start`, and scan the QR code with Expo Go on an Android phone and, if available, an iPhone. Sign in as Priya and expect "Priya, Glow Salon". If the phone can't connect, check both are on the same Wi-Fi and that Windows Firewall allows Java on private networks.
- [ ] **Step 6: Commit** `feat: staff sign-in in the Queue app`

---

### Task 10: Scan the running app (OWASP ZAP)

**Files:**
- Create: `.github/workflows/zap.yml`, `.zap/rules.tsv`, `docs/security/zap-baseline.md`
- Modify: `identity/internal/SecurityConfig.java`, if findings need it

- [ ] **Step 1: Write `zap.yml`.** On pushes to `main` and weekly:
  1. Start the backend with the `e2e` profile (embedded PostgreSQL) and serve the exported web build.
  2. Run `zaproxy/action-baseline`, pinned to a commit hash, against `http://localhost:8081/s/glow`, and run a second baseline against `http://localhost:8080/api/public/salons/glow`.
  3. Passive rules only.
- [ ] **Step 2: Run it** and read the report. Expected: no high-risk findings. Fix backend findings here, such as missing security headers, each with a test in `SignInTest` or a new `SecurityHeadersTest`.
- [ ] **Step 3: Record decisions.** In `.zap/rules.tsv`, mark any finding we accept or ignore, with its reason. Findings that belong to how the site will be hosted (served headers, HTTPS) become GitHub Issues labelled `plan-6`.
- [ ] **Step 4: Run it again.** Expected: passes. Write the summary in `docs/security/zap-baseline.md`.
- [ ] **Step 5: Commit** `ci: passive OWASP ZAP baseline scan`

---

### Task 11: Independent AI testing (TestSprite)

TestSprite adds to the tests; it never replaces them.

- [ ] **Step 1: Create a TestSprite account and API key (user).** Add the TestSprite MCP server to Claude Code at **user** level, following TestSprite's current official setup page, with the key kept out of this repository. Then check that its tools appear.
- [ ] **Step 2: Run it.** Ask it to test the booking page and the staff sign-in on the web build against a local backend. Give it the spec's booking rules (section 4.2) as the requirements.
- [ ] **Step 3: Sort the results.**
  - A real bug becomes a bug issue, with a normal automated test that reproduces it before it's fixed.
  - A wrong expectation is noted and dismissed.
- [ ] **Step 4: Record** the credits used and what it found in `docs/testing/testsprite-run-1.md`, so the user can decide whether it's worth continuing.
- [ ] **Step 5: Commit** `docs: first TestSprite run`

---

## Done when

- `./gradlew build`, Jest and Playwright all pass locally.
- Priya can sign in on an Android phone through Expo Go, and on an iPhone if one is available.
- With the backend connected to Supabase, opening `http://localhost:8081/s/glow` lets you book a haircut, and that time is gone when you look again.
- The 100-bookings test passes 5 times in a row.
- On GitHub, the `build`, `access`, `secrets` and `code-scan` checks are green on `main`, and the ZAP scan has no high-risk findings.
- All 11 issues are closed by merged pull requests.
