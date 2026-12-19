# Queue: design

**Status:** approved on 2026-12-18. Updated 2026-12-19: the database is hosted on Supabase, Docker is left out for now, and the frontend is Expo, so staff and owners get iPhone and Android apps.
**Date:** 2026-12-17
**Source:** the Intelligent Service Operations Platform report, plus the decisions made in conversation since. Where the two differ, this document wins.

Items marked **(my call)** were filled in by Claude and can be changed. Items marked **(agreed)** came out of the conversation.

---

## 1. What we're building and why

Queue runs a salon's day. Bookings and walk-ins share the same stylists, and when a service runs late the system works out who is affected, tells them, and offers a fix they can accept from their phone.

It is a portfolio project for a **backend-focused full-stack** role. It should stand out from the usual booking apps, solve a real problem, and actually work.

**The moment everything is built around (agreed):**

```
2:00  Priya starts Meera's hair colour, due to finish at 3:00
2:50  Priya taps "+25 min"
      -> Anu, booked with Priya at 3:00, is now looking at 3:25
      -> Anu's phone: wait until 3:25 / switch to Ravi at 3:05 / pick another time
      -> The owner's board flags the delay
2:52  Anu picks Ravi
      -> The system re-checks Ravi and moves Anu in one step
      -> Karan, a walk-in waiting for anyone, sees his wait go up
```

### Success looks like

1. A recruiter understands the project within a minute of opening the live link, without signing up.
2. It doesn't break when they poke at it.
3. The owner of this project can explain every hard decision in an interview.

### Not in the first version

Multiple branches in the interface, a manager role, WhatsApp, payments, customer accounts, customers adding themselves to the walk-in queue, rooms and equipment, analytics, machine-learning predictions, a customer app (customers use the web; the same code can become a customer app later), subscriptions, and a one-tap "stylist went home sick" flow (the owner can move those bookings one by one).

### What would make it a failure even if it runs

- Wide but shallow: many screens, none of them trustworthy.
- Technology added for the CV that the problem doesn't need.
- A demo that only works if you click in the right order.

---

## 2. Approaches considered

| Approach | Trade-off | Result |
|---|---|---|
| **A. Shared calendar of reserved time, plus a live forecast** | Plan and reality are separate, so we need clear rules for when a delay changes the plan | **Chosen (agreed)**, with a history log |
| B. Re-plan the whole day on every change | Smarter fixes, but shifts people who weren't affected and is hard to explain | Rejected: works against "nobody is moved without agreeing" |
| C. Event sourcing | Complete history, but more plumbing, and the overlap check depends on our code | Rejected: one salon doesn't need it |

---

## 3. People and what they can do

| Person | Signs in with | Can do |
|---|---|---|
| **Customer** | Private link or QR code in the phone's browser. No app, no account **(agreed)** | Book, see live status, check in, cancel, reschedule, answer a switch offer |
| **Employee** (stylist) | The Queue app on iPhone or Android **(agreed)**, or a browser. Email and password | See own day, add a walk-in, call next, start, report a delay, finish, take a break |
| **Owner** | The Queue app, or a desktop browser for the board. Email and password | Everything an employee can, plus setup, the live board, and moving bookings |

Employees see only their own schedule, plus the shared walk-in queue. They cannot change prices, hours, or other people's work.

---

## 4. The rules

### 4.1 Plan and forecast

- **The plan** is reserved staff time, stored in the database. Two active reservations for one stylist can never overlap.
- **The forecast** is what will probably happen, calculated from the plan plus live updates. It is never stored as the truth.
- **A delay only changes the forecast.** The plan changes only when a person does something: books, cancels, agrees to a switch, calls a walk-in, or finishes a service. The one exception is the wait limit (4.6), which reserves time for a walk-in who has none yet. It never moves anyone else.

### 4.2 Booking

A booking is accepted only if all of these hold, checked again at the moment of saving:

1. The service is offered, and the stylist can perform it.
2. The whole service plus its buffer fits inside opening hours and the stylist's shift.
3. The time is at least 30 minutes ahead and at most 30 days ahead **(my call)**.
4. The stylist's plan is free.
5. The stylist's forecast is free.

Customers pick a stylist or "anyone" **(agreed)**. For "anyone", the system takes the free, qualified stylist with the fewest booked minutes that day **(my call)**. If that stylist is taken in the same instant, it tries the next one.

Bookable start times are every 15 minutes **(my call)**. Switch offers can start at any minute, which is how Ravi can take Anu at 3:05. Bookings made by the owner go through exactly the same rules.

**Breaks and shifts:** a break can only go into free time. A shift change that would strand existing bookings is refused, with a list of the bookings to move first.

**Changing a booking (my call):** customers can cancel any time before the service starts, and reschedule up to 2 hours before. If the salon is running late, the 2-hour limit doesn't apply.

### 4.3 Walk-ins

- A walk-in gets a **queue ticket, never an appointment (agreed)**. An employee or the owner adds it with a name, a service, and a stylist or "anyone".
- The screen then shows a QR code for the customer's live page. Email is optional.
- A waiting ticket holds no staff time. Time is reserved when the ticket is **called**, starting now.
- A walk-in can be called only if the full service fits before that stylist's next commitment, in both the plan and the forecast. A stylist with a booked customer still to be served can't call a walk-in who would run into that booking.

If a called customer doesn't appear, the employee taps "Not here". The first time, they return to the queue with their original join time. The second time, the ticket closes as a no-show **(my call)**.

### 4.4 Who gets a free stylist

When a stylist taps "Call next", the system suggests the first match:

1. Their own booked customer, if that customer is due.
2. A walk-in past the wait limit.
3. **Nobody yet**, if that stylist is part of a switch offer still open for a late booking. This lasts at most 5 minutes. The employee can override it.
4. The walk-in who has waited longest, can be served by this stylist, and fits in the time available.

Someone who has already been called, or whose service has started, never loses their stylist **(agreed)**.

A shorter service can go ahead of a longer one only when the longer one couldn't have used that gap anyway.

### 4.5 Delays and switch offers

A booking counts as **delayed** when its forecast start is 10 minutes or more after its planned start **(my call, adjustable)**. Each delayed customer who hasn't started gets an offer with:

- **Wait**, showing the new expected time.
- **Switch**, with up to two stylists who are qualified, free in both plan and forecast, and can start at least 5 minutes sooner than waiting.
- **Pick another time**, which opens the normal slot picker.

Rules:

- If several customers are delayed, offers are worked out in order of planned start, and two customers are never offered the same stylist time.
- An offer stays open for 5 minutes. No answer means they wait. They can ask for fresh options at any time.
- Choosing "wait" leaves the plan alone. They are asked again only if the delay grows by another 10 minutes.
- Accepting a switch re-checks everything and moves the booking in one step. If the stylist has been taken, nothing changes and the customer sees fresh options.
- The price stays what they booked **(my call)**.
- The owner can move a customer who agreed in person. The history records who did it and that consent was verbal.

### 4.6 The wait limit

**Agreed:** late bookings come first, but only until a walk-in has waited too long. The default limit is 45 minutes, and the owner can change it.

When a walk-in reaches the limit, the system reserves the earliest time that fits with a stylist who can serve them (or with the stylist they asked for). Because this is a real reservation, a switch or a new booking can't take it. If an earlier time opens up, the reservation moves earlier, never later. If the stylist holding that reservation starts running late, the system looks again for anyone who could take the walk-in sooner.

**What the limit does not do (my call):** it doesn't bump a customer out of the booking they already hold with that stylist. It stops *other* late bookings from switching in ahead of the walk-in.

If no time fits today, the owner is alerted and the customer's page says so plainly.

### 4.7 Forgotten taps

Live status is only as good as the taps behind it, so **(my call)**:

| Situation | What happens |
|---|---|
| 5 min past the expected finish, not marked done | Employee is asked "Still with Meera?": Done / +10 / +15 |
| 15 min past, still no answer | The owner's board shows an alert |
| Customer checked in, start time 5 min past, stylist idle | Employee is asked "Started?" |
| Tapped late | "Finished at..." and "Started at..." accept a time up to 60 minutes ago, recorded in the history |
| Booked customer 15 min late, not checked in | Employee can mark a no-show. It is never automatic |

While a service is overdue with no answer, the forecast assumes it ends 5 minutes from now.

---

## 5. How the forecast works

The forecast is a **pure function**: the same inputs always give the same answer, and it never touches the database. That makes it easy to test and easy to explain.

**Inputs:** the current time, shifts, reservations, services under way, waiting tickets, and the salon's settings.

**Steps:**

1. For each stylist, find when they're next free: the expected finish of the current service plus buffer, or now.
2. Walk through their reservations in order. Each one starts at its planned time or when the stylist is free, whichever is later. Breaks keep their length but can slide.
3. Compare forecast and planned starts to find delayed bookings.
4. Place waiting walk-ins one at a time into the earliest gap that fits. Walk-ins past the limit go first, then the longest waiting.

**Outputs:** expected start for every booking, expected wait for every walk-in, delayed bookings, and free gaps. Customers see waits rounded to 5 minutes, worded "about 20 min".

**When it runs:** whenever a screen asks for it, after every change, and once a minute to catch things that happen only because time passes, such as reaching the wait limit. The background check creates offers, alerts and wait-limit reservations. Running it twice has the same effect as running it once.

---

## 6. Data

Every table below carries an organization ID. Branch exists in the data from day one, though the interface shows only one.

| Table | Holds |
|---|---|
| `organization`, `branch` | The business, its time zone, opening hours and settings |
| `app_user`, `membership` | Logins and roles (owner, employee) |
| `staff_member`, `staff_skill`, `shift` | Stylists, what they can do, when they work |
| `service` | Name, duration, buffer, price |
| `customer` | Name, optional email and phone. No login |
| `appointment` | Customer, service, requested stylist (or none), agreed price, booking status, check-in time, version |
| `queue_ticket` | Customer, service, requested stylist (or none), join time, status, times missed |
| **`time_block`** | **The plan:** stylist, time range, and what it's for |
| `service_session` | The real service: stylist, started, expected finish, finished |
| `switch_offer` | Options shown, state, expiry |
| `access_link` | Hashed token, the one visit it opens, expiry, revoked time |
| `history_entry` | Who did what and when. Only ever added to |
| `outbox_event`, `notification` | Messages waiting to go out, and their delivery state |
| `idempotency_key` | Stops a double-tap creating two bookings |

### Status is split up, not one giant list

- **Appointment:** confirmed, cancelled, no-show. Check-in is a timestamp. Started and finished come from `service_session`. "Delayed" comes from the forecast and isn't stored.
- **Ticket:** waiting -> called -> in service -> done, or left, or no-show.
- **Offer:** open -> accepted, waiting chosen, expired, or replaced.

### Rules the database enforces itself

```sql
-- One stylist, no overlapping reservations
ALTER TABLE time_block ADD CONSTRAINT no_double_booking
  EXCLUDE USING gist (staff_id WITH =, during WITH &&)
  WHERE (active);

-- One service at a time per stylist
CREATE UNIQUE INDEX one_active_service
  ON service_session (staff_id) WHERE finished_at IS NULL;

-- One open offer per appointment
CREATE UNIQUE INDEX one_open_offer
  ON switch_offer (appointment_id) WHERE state = 'OPEN';
```

The first rule needs PostgreSQL's `btree_gist` extension. Time ranges include the start and exclude the end, so 2:00-3:00 and 3:00-3:45 don't clash. The buffer is part of the range.

### What happens to a reservation when a service finishes

- **Early:** the reservation is cut short, which frees the rest.
- **Late:** the reservation stays as planned. The forecast already accounts for the overrun.

---

## 7. Handling simultaneous actions

| Situation | Protection |
|---|---|
| Many people book the same slot | `no_double_booking` lets one through. The others get "just taken" and fresh times |
| Two stylists tap "Call next" together | Each locks a different ticket (`FOR UPDATE SKIP LOCKED`) |
| Anu accepts Ravi as someone else takes him | The move is a single update. If it's rejected, she keeps her original place |
| Two people change the same booking | Version number. The second is told it changed |
| Double-tap, or a retry after a dropped connection | Idempotency key returns the first result |
| Database deadlock | Retried up to 3 times, then a clear error |

Every command saves its change, its history entry and its outgoing messages in **one transaction**.

---

## 8. Technical design

### Stack

| Part | Choice | Why |
|---|---|---|
| Backend | Java 25, Spring Boot, Gradle | Java 25 has long-term support. The installed Java 27 doesn't, so the build will fetch 25 itself |
| Structure | One application in separate modules, checked by Spring Modulith | Clear boundaries without running several services |
| Database | PostgreSQL hosted on **Supabase (agreed)**, Flyway migrations | Its overlap rule is the heart of the design. Only Supabase's database is used (my call): the backend owns sign-in, rules and live updates, so Supabase Auth, its automatic Data API and Realtime are not used |
| Test database | Embedded PostgreSQL (zonky), same major version as Supabase | Tests need a throwaway database. Without Docker this runs PostgreSQL directly on the machine and in CI, with no network delay and no risk to real data |
| Data access | Spring Data JDBC for simple records, plain SQL for scheduling | Time ranges and locks are clearer in SQL than hidden behind JPA |
| Frontend | **Expo (agreed)**: React Native, TypeScript, Expo Router | One codebase gives the iPhone app, the Android app and the web pages. Chosen over Flutter because customer pages open fast from the same code and the iPhone app can be tested from Windows with Expo Go |
| Live updates | WebSockets (Spring's plain WebSocket support, JSON messages) | Built into React Native and browsers, so phones and web share one mechanism |
| Push notifications | Expo push service | Reaches staff when the app is in the background. iPhone push needs Apple's paid developer account |
| App builds | EAS Build and EAS Update | Builds the iPhone app in the cloud without a Mac, and ships fixes without waiting for store review |
| Email | A provider behind an interface, with Mailpit for local testing | Easy to swap |
| Tests | JUnit, embedded PostgreSQL, jqwik, Playwright | Section 10 |
| Running it | Decided at step 7. **No Docker for now (agreed)** | |

Exact versions are the current stable releases when the project is set up (Expo SDK 58 at the time of writing). No Redis, Kafka or Kubernetes, because nothing here needs them.

### Modules

```
identity      logins, roles, sessions
salon         branch, hours, settings, services, staff, skills, shifts
scheduling    time blocks, availability, forecast       <- the core
bookings      appointments, switch offers
walkins       tickets, calling, wait limit
visits        start, delay, finish, check-in
access        private links
messaging     outbox, email, reminders, live updates
history       the timeline
demo          sandbox salons and the demo clock
```

Only `scheduling` may write to `time_block`. Other modules ask it to reserve, move or release.

### How live updates travel

1. A command commits, including a row in the outbox.
2. A worker picks it up within about a second.
3. It tells connected screens "something changed", with a version number and no details.
4. Each screen fetches its current state again.

Because screens always re-fetch, a missed message or dropped connection fixes itself on reconnect.

Phones pause an app's connection once it goes into the background. So the important events (a booking moved to you, a delay the owner must see) also go out as push notifications, and the app re-fetches whenever it comes back to the front.

### Time

Nothing in the business rules asks the computer for the time directly. It asks the salon's clock. That makes tests exact and lets each demo salon run its own time. Times are stored in UTC and shown in the salon's time zone.

### API outline

```text
Public      GET  /api/public/salons/{slug}
            GET  /api/public/salons/{slug}/slots
            POST /api/public/salons/{slug}/appointments
Visit link  POST /api/visit/session            (exchange token for a cookie)
            GET  /api/visit
            POST /api/visit/check-in | cancel | reschedule
            POST /api/visit/options            (ask for fresh options)
            POST /api/visit/offers/{id}/accept | wait
Employee    GET  /api/staff/me/day
            POST /api/staff/tickets
            POST /api/staff/me/call-next
            POST /api/staff/tickets/{id}/not-here
            POST /api/staff/visits/{id}/start | delay | finish
            POST /api/staff/appointments/{id}/check-in | no-show
            POST /api/staff/me/breaks
Owner       GET  /api/owner/board
            GET  /api/owner/history
            POST /api/owner/appointments
            POST /api/owner/appointments/{id}/move
            ...  /api/owner/services | staff | shifts | settings
Live        WS   /api/live   (one socket; it carries changes for whatever this sign-in
                              or visit link may see. Apps send their token in the first
                              message, never in the address; browsers use their cookie)
Push        POST /api/staff/me/push-token
```

Screens send commands like "start" or "delay". They never set a status directly. Errors carry a code, such as `SLOT_TAKEN` or `OFFER_EXPIRED`, so the screen can respond properly.

---

## 9. Security

- **Private links:** a random 256-bit token, stored only as a hash. It sits after the `#` in the web address, so it never reaches server logs. The page swaps it for a secure cookie that opens that one visit and nothing else. It expires 24 hours after the visit, and staff can cancel and reissue it **(my call)**.
- **Staff logins:** hashed passwords, and sign-ins kept on the server so signing out or removing an employee ends them at once. The apps hold a sign-in token in the phone's secure storage and send it in a header. Browsers get a session cookie that scripts can't read, with protection against forged requests. The owner invites employees, who set their own password.
- **Separation between salons:** every query is limited to the signed-in salon, and foreign keys include the organization ID, so a record can't point into another salon.
- **Supabase:** the app's tables live in a `queue` schema that Supabase's automatic Data API does not expose, the Data API is switched off, and the backend connects with its own database user through Supabase's session pooler, which works on IPv4. The connection details live only in `.env`.
- **Rate limits** on public booking, link exchange, sign-in and demo creation.
- **Customer pages** never show other customers' names, staff contact details or internal notes.

---

## 10. Testing

The tests are part of what makes this project stand out, so the important ones are named here.

| Test | Proves |
|---|---|
| 100 simultaneous bookings for one stylist and time: exactly 1 succeeds | No double booking |
| The same test with the application-level checks turned off | The database protects us even if the code has a bug |
| Two stylists call next together, 100 times | No ticket is called twice |
| Anu accepts Ravi while a walk-in is called to him | One wins, and nobody ends up without a stylist |
| Thousands of random salon days through the forecast (jqwik) | No overlaps, nobody forecast before their planned time, no walk-in placed outside a shift |
| The 2:50 story from section 1, start to finish | The whole flow works |
| A walk-in reaches 45 minutes while bookings run late | The wait limit holds |
| Expired link, cancelled link, link used for another visit | All refused |
| Employee opens another stylist's day, or another salon's data | All refused |
| Email provider fails, then recovers | The message is retried and not lost. Each carries a unique key so a provider that supports it can drop duplicates |
| Booking cancelled | Its reminder is never sent |
| Screen loses connection and returns | Shows the current state |

All of these run automatically on every push through GitHub Actions.

---

## 11. Screens

These show content, not the final look. The visual design is a separate step with mockups before the frontend is built.

**Customer's live page (phone)**

```
Glow Salon
Hi Anu. Haircut, 3:00 PM with Priya

Priya is running late. New time: about 3:25

[ Wait for Priya, about 3:25    ]
[ Switch to Ravi at 3:05        ]
[ Pick another time             ]

Please choose by 2:55, or we'll keep you with Priya.
```

**Employee's day (Queue app on a phone)**

```
NOW   Meera, hair colour    2:00 - 3:00
      [ Done ]   [ +10 ]  [ +15 ]  [ +25 ]

NEXT  Anu, haircut          3:00, checked in
THEN  Break                 3:45

Walk-ins waiting: 3          [ Add walk-in ]
```

**Owner's board (desktop browser, or the app on a tablet)**

```
NEEDS ATTENTION
  Priya is 25 min behind. Anu has been offered options, waiting for her answer

         2:00      2:30      3:00      3:30      4:00
Priya    [Meera colour.......|~~late~~]
                             [Anu haircut.....]
Ravi     [Dev beard..........]      free
Sana     [Leela facial..............]     [Break]

WALK-INS    Karan   waiting 32 min, about 25 min to go
            Tara    waiting 8 min, about 40 min to go
```

Also: public booking page, sign-in, owner setup (services, staff, shifts, settings), and the day's history.

---

## 12. The demo

The live link opens the web version of the same app, with **three screens side by side**: Priya's phone, Anu's phone and the owner's board. A button, "Make Priya run late", starts the story. Visitors can then use any screen freely.

- Each visitor gets a **private copy** of the sample salon, so nobody can spoil it for the next person.
- Each copy has its own clock starting at 2:45 PM, so it works at any hour. A "skip 5 minutes" button moves it forward.
- The demo uses the same commands and rules as the real product. Nothing is faked.
- The three screens are signed in automatically. That shortcut works only for demo salons and can never open a real one.
- Demo salons never send real email. Messages appear in an on-screen inbox.
- Copies are deleted after 2 hours, with limits on how many can exist at once.

---

## 13. Notifications

| When | Sent to |
|---|---|
| Booking confirmed, moved or cancelled | Customer |
| 24 hours before | Customer |
| Delay with options | Customer |
| Booking moved to or from a stylist | Both stylists: push notification and on screen |
| Delay, overdue service, no time for a walk-in | Owner: on the board, and a push notification for the serious ones |

Customers get email if they gave an address, and the live page always updates. If a customer has no email, the employee sees "Tell Anu in person" beside the delay. Messages are saved before sending, retried on failure, and cancelled if the booking changes.

---

## 14. The report's open decisions, answered

| Decision | Answer for the first version |
|---|---|
| First business type | Salon |
| Booking assignment | Customer chooses a stylist or "anyone" |
| Reassignment | Customer agrees, or the owner records verbal agreement |
| Delay source | Employee updates, plus the forecast |
| Walk-in model | Separate tickets, shared staff time |
| Customer identity | Guest only |
| Link permissions | View, check in, cancel, reschedule, answer offers |
| Link expiry | 24 hours after the visit |
| Notifications | Email: confirmation, 24-hour reminder, changes and delays |
| WhatsApp | Later |
| Employees at several branches | Later |
| Rooms and equipment | Later |
| Appointment and walk-in priority | Section 4.4, with the wait limit |
| Manager permissions | No manager role yet |
| Payments | None |
| Customer app | Responsive website |
| Subscriptions | None |

---

## 15. Build order

Each step ends with something that works and is tested.

1. **Foundation:** project setup, automated checks, database, sign-in, sample salon.
2. **Booking:** available times, the public booking page, and the 100-bookings test.
3. **The working day:** employee screen, start / delay / finish, private links, history, live updates.
4. **Walk-ins:** tickets, call next, the forecast, estimated waits.
5. **When the day goes wrong:** delay detection, offers, switching, the wait limit, the owner's board.
6. **Messages:** email, reminders, retries.
7. **Demo and launch:** private demo salons, deployment, an Android install file, an iPhone TestFlight build, and a README that explains the hard decisions.

Step 5 is what makes the project special. If time runs short, trim step 6 before touching step 5.

---

## 16. How we work

Adapted from the OO Studio AI Development, Testing and Security Framework **(agreed)**. Claude Code builds, independent tools check, GitHub coordinates, and the user approves important decisions and releases.

- **Public GitHub repository (agreed).** Each plan task is a GitHub Issue and lands through a pull request that lists its tests and scan results.
- **Secrets:** Betterleaks checks staged changes before every commit and the full history in CI. GitHub's push protection is a second check. Found secrets are never sent anywhere for validation.
- **Code scanning:** Semgrep on every pull request.
- **Libraries:** Dependabot for Gradle, npm and GitHub Actions. Expo's packages get security fixes only, because they must be upgraded together with `npx expo install --fix`.
- **Running-app scan:** OWASP ZAP baseline (passive) scan in CI against the app started there, only ever against our own app.
- **AI testing:** TestSprite once there are screens to test. It adds to the normal tests and never replaces them; the race tests stay ordinary code.
- **Access control, adapted from the framework's Supabase section:** the app never talks to Supabase from the browser, so permissions are enforced by the backend. Those tests form one suite that must pass before any merge. In addition, every table has row-level security switched on with no rules for Supabase's public roles, so nothing leaks even if the Data API is switched on by mistake.
- **Project instructions** in `CLAUDE.md`, and a `/new-feature` skill that runs a GitHub Issue through spec, approval, build, tests and scans.

## 17. Left to the builder

Class and package layout inside modules, exact column types, the email provider, wording of minor messages, and visual details within the approved look.

**To settle at step 7:** whether to pay for Apple's developer account ($99 a year, needed for iPhone push and TestFlight), where to host the backend and what it may cost per month. Supabase's free plan pauses a project after a week without use, which would take the demo down, so the launch needs either a paid plan or a regular keep-alive.
