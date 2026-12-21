# Queue: the agreed look

**Direction: Day book.** Chosen by the project owner on 21 December 2026 from three mocked-up directions.

The screens look like a salon's appointment book: white pages, black type, ruled lines and
ballpoint blue for anything you can press. Free times sit in a grid with one row per hour, so
the shape of the day is visible at a glance.

This covers the public booking page (Task 8) and staff sign-in (Task 9). The employee's day and
the owner's board reuse these values. Their extra colours, such as running late or needs
attention, are agreed when those screens are designed.

## Theme values

Copy this into `client/theme.ts`. Sizes are in px on the web and density-independent units on
phones. Screens use these names and never write a colour or font by hand.

```ts
export const theme = {
  color: {
    page: "#ffffff",
    ink: "#14181f",        // main text, heavy rule, selected day
    inkSoft: "#555d6b",    // labels, secondary text
    onDark: "#ffffff",     // text on ink or action
    line: "#c9d0dc",       // ruled lines, decoration only
    fieldBorder: "#757d8c",
    action: "#1f3fbf",     // links, free times, main button
    actionTint: "#e9eefc", // free time background, current step
    alert: "#b3261e",      // taken time, errors
  },
  font: {
    regular: "SchibstedGrotesk_400Regular",
    medium: "SchibstedGrotesk_500Medium",
    bold: "SchibstedGrotesk_700Bold",
    heavy: "SchibstedGrotesk_800ExtraBold",
  },
  // size, line height and letter spacing. The font for each is in the Type table below.
  text: {
    display: { fontSize: 44, lineHeight: 44, letterSpacing: -1.3 },
    brand: { fontSize: 48, lineHeight: 48, letterSpacing: -1 },
    title: { fontSize: 28, lineHeight: 31, letterSpacing: -0.6 },
    titleWide: { fontSize: 36, lineHeight: 40, letterSpacing: -0.7 },
    heading: { fontSize: 22, lineHeight: 30, letterSpacing: -0.2 },
    headingWide: { fontSize: 28, lineHeight: 36, letterSpacing: -0.3 },
    itemLarge: { fontSize: 20, lineHeight: 28, letterSpacing: 0 },
    item: { fontSize: 18, lineHeight: 26, letterSpacing: 0 },
    button: { fontSize: 17, lineHeight: 24, letterSpacing: 0 },
    body: { fontSize: 16, lineHeight: 24, letterSpacing: 0 },
    small: { fontSize: 15, lineHeight: 22, letterSpacing: 0 },
    caption: { fontSize: 14, lineHeight: 18, letterSpacing: 0 },
  },
  space: { xs: 4, sm: 8, md: 12, lg: 16, xl: 24, xxl: 32, xxxl: 48 },
  radius: { none: 0, control: 2 },
  border: { hairline: 1, notice: 2, headerRule: 3 },
  size: {
    touch: 44,        // smallest height of anything pressable
    field: 48,
    hourRow: 48,
    stepRow: 52,
    stepRowWide: 68,
    button: 54,
    day: 60,
    option: 68,
    stepsColumn: 400, // left column on wide screens
    paneMax: 720,
  },
  breakpoint: { wide: 800 },
} as const;
```

## Type

One typeface, **Schibsted Grotesk** (open font licence), from
`@expo-google-fonts/schibsted-grotesk`. React Native needs one font family per weight, so set
the family and never `fontWeight`. Until it loads, use the system sans-serif font.

| Style | Font | Used for |
|---|---|---|
| `display` | heavy | The booked time on the confirmation |
| `brand` | heavy | "Queue" on staff sign-in |
| `title`, `titleWide` | heavy | Salon name |
| `heading`, `headingWide` | heavy | The current step, such as "Choose a time" |
| `itemLarge` | bold | "No times left on this day" |
| `item` | bold for names, regular for prices | Services and stylists |
| `button` | bold | Main button |
| `body` | regular; bold for chosen values, medium for links | Everything else |
| `small` | regular; bold for times | Service length and stylists, times, notice detail |
| `caption` | regular | Hour labels, weekday names |

The day number inside a day button is `item` in bold. Write text in sentence case. Use
"3:00 PM" for times and "₹2,500" for prices (no decimals when they are zero).

## Layout

**Phone (from 360 wide).** One column with 16 side padding. The salon name sits above a 3 px
ink rule. Finished steps stack below it as ruled rows (label, value, "Change"), then the current
step. Later steps are not shown. Nothing scrolls sideways at 360.

**Wide (800 and up).** All four steps stay in a 400 px left column: finished steps with
"Change", the current one on `actionTint` with "Choosing now", later ones as labels only. The
current step fills the right side, at most 720 wide with 48 side padding.

**Moving on.** Choosing a service, stylist or time goes straight to the next step, with no
"Next" button. "Change" goes back to that step.

## Components

| Component | Style |
|---|---|
| Step row | At least 52 high (68 wide), 1 px `line` below. Label 72 wide in `inkSoft`, value bold, "Change" as a link |
| Option row (service, stylist) | Full width, at least 68 high, `line` rules above the first and below each. Name bold, detail below in `small` and `inkSoft`, price on the right. "Anyone" comes first |
| Day picker | Seven equal boxes in a 1 px `line` frame, 60 high, weekday above the date. Selected: `ink` background, `onDark` text. "Later dates" is a link below |
| Time grid | One row per opening hour, 48 high with a `line` rule. Hour label 56 wide, then four equal columns for :00, :15, :30 and :45 |
| Free time | 44 high, 2 px gap around it, `actionTint` background, bold `action` text. Read aloud with AM or PM, such as "3:00 PM" |
| Unavailable time | A `line` dot. Decoration: hidden from screen readers and not focusable |
| Just-taken time | Struck through in `alert`, not pressable |
| Notice | 2 px `alert` border, square corners. Message bold in `alert`, extra line in `ink`. Announced to screen readers when it appears |
| Empty day | Ruled above and below, 28 padding. `itemLarge` message, a `body` line, then a link |
| Field | Label above, "(optional)" in `inkSoft`. 48 high, 1 px `fieldBorder`, 2 radius, 12 side padding |
| Main button | Full width, 54 high, `action` background, bold `onDark` text, 2 radius |
| Link button | Underlined medium `action` text, at least 44 high to press |
| Summary (confirmation) | Ruled rows: label 88 wide in `inkSoft`, value bold |

There are no shadows, gradients, icons or rounded cards.

These states weren't in the mockups, so they are **(my call)**:

- **Keyboard focus:** 3 px `ink` outline, 2 px outside the control.
- **Pressed or hovered:** free times and option rows take an `action` background with `onDark`
  text. The main button turns `ink`.
- **Button while working:** `actionTint` background, `inkSoft` text, not pressable.
- **Field with an error:** 2 px `alert` border and the reason below in `small`, `alert`.

## Screen wording

| Where | Words |
|---|---|
| Steps | "Choose a service", "Choose a stylist", "Choose a time", "Your details" |
| Anyone | "Anyone", with "Whoever is free at your time" |
| No times | "No times left on this day", "Pick another day, or see times with anyone.", link "See times with anyone" (only when a stylist was chosen) |
| Time just taken | "That time was just taken. Here's what's still free.", "We've kept your details." |
| Main button | "Book 3:00 PM with Priya, ₹600" |
| Confirmation | "Booked", the time and date, then service, stylist, end and price. Link: "Book another visit" |
| Staff sign-in | "Queue", "Staff sign-in", "Email", "Password", "Sign in" |

A time that became too soon uses the same notice as a time just taken, with its own message.
On an empty day with "Anyone" chosen, say only "Pick another day."

## Contrast

Calculated with the WCAG 2 formula. Text needs at least 4.5:1, and field borders and focus
outlines need 3:1.

| Text or edge | On | Ratio | Used for |
|---|---|---|---|
| `ink` | `page` | 17.79:1 | Main text, focus outline |
| `inkSoft` | `page` | 6.63:1 | Labels, secondary text |
| `ink` | `actionTint` | 15.33:1 | Current step, wide screens |
| `inkSoft` | `actionTint` | 5.72:1 | Current step label, button while working |
| `action` | `page` | 8.32:1 | Links |
| `action` | `actionTint` | 7.17:1 | Free times |
| `onDark` | `action` | 8.32:1 | Main button, pressed times |
| `onDark` | `ink` | 17.79:1 | Selected day, pressed button |
| `alert` | `page` | 6.53:1 | Notice, taken time, field errors |
| `fieldBorder` | `page` | 4.14:1 | Field border (needs 3:1) |

`line` (1.55:1 on white) is decoration. It never carries text or marks where a control is by
itself.
