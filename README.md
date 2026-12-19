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
