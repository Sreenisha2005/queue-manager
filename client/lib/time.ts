/**
 * Dates and times as the salon sees them. A "day" is a plain YYYY-MM-DD in the salon's time zone,
 * and never becomes an instant here: only the backend decides which times a day has.
 */

type Parts = Record<"year" | "month" | "day" | "hour" | "minute", number>;

function partsIn(timeZone: string, at: Date): Parts {
  const parts = new Intl.DateTimeFormat("en-US", {
    timeZone,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  }).formatToParts(at);
  return Object.fromEntries(parts.map(({ type, value }) => [type, Number(value)])) as Parts;
}

const twoDigits = (n: number) => String(n).padStart(2, "0");

const dayOf = ({ year, month, day }: Parts) => `${year}-${twoDigits(month)}-${twoDigits(day)}`;

/** "3:00 PM". Built by hand, because engines differ in the space they put before AM and PM. */
export function formatTime(iso: string, timeZone: string): string {
  const { hour, minute } = timeOfDay(iso, timeZone);
  return `${hour % 12 || 12}:${twoDigits(minute)} ${hour < 12 ? "AM" : "PM"}`;
}

/** "3 PM", for the rows of the time grid. */
export function formatHour(hour: number): string {
  return `${hour % 12 || 12} ${hour < 12 ? "AM" : "PM"}`;
}

export function timeOfDay(iso: string, timeZone: string): { hour: number; minute: number } {
  const { hour, minute } = partsIn(timeZone, new Date(iso));
  return { hour, minute };
}

export function salonToday(timeZone: string, now: Date): string {
  return dayOf(partsIn(timeZone, now));
}

export function salonDay(iso: string, timeZone: string): string {
  return salonToday(timeZone, new Date(iso));
}

export function addDays(day: string, days: number): string {
  const date = new Date(`${day}T00:00:00Z`);
  date.setUTCDate(date.getUTCDate() + days);
  return date.toISOString().slice(0, 10);
}

const WEEKDAYS = ["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"];
const MONTHS = [
  "January",
  "February",
  "March",
  "April",
  "May",
  "June",
  "July",
  "August",
  "September",
  "October",
  "November",
  "December",
];

/** "Wed", "Wed 23 Dec" or "Wednesday 23 December". */
export function formatDate(day: string, style: "weekday" | "short" | "long"): string {
  const date = new Date(`${day}T00:00:00Z`);
  const weekday = WEEKDAYS[date.getUTCDay()];
  const month = MONTHS[date.getUTCMonth()];
  if (style === "weekday") return weekday.slice(0, 3);
  return style === "short"
    ? `${weekday.slice(0, 3)} ${date.getUTCDate()} ${month.slice(0, 3)}`
    : `${weekday} ${date.getUTCDate()} ${month}`;
}

/** Whether two time zones show a different time at that moment. Zones can have several names. */
export function clocksDiffer(zone: string, otherZone: string, at: Date): boolean {
  const [a, b] = [partsIn(zone, at), partsIn(otherZone, at)];
  return dayOf(a) !== dayOf(b) || a.hour !== b.hour || a.minute !== b.minute;
}

/** "Kolkata" for "Asia/Kolkata". */
export function zoneCity(timeZone: string): string {
  return timeZone.slice(timeZone.lastIndexOf("/") + 1).replaceAll("_", " ");
}

/** The visitor's own time zone. */
export function deviceTimeZone(): string {
  return Intl.DateTimeFormat().resolvedOptions().timeZone;
}
