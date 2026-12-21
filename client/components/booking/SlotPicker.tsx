import { View } from "react-native";

import { LinkButton, Press, Txt } from "@/components/ui";
import { addDays, formatDate, formatHour, formatTime, salonDay, timeOfDay } from "@/lib/time";
import { theme } from "@/theme";

const { color, border, size, space } = theme;

/** How far ahead the salon takes bookings (design 4.2). The backend decides; this only saves empty pages. */
const DAYS_AHEAD = 30;
const DAYS_SHOWN = 7;

export type SlotPickerProps = {
  timeZone: string;
  /** Today and the chosen day, as YYYY-MM-DD in the salon's time zone. */
  today: string;
  day: string;
  onDay: (day: string) => void;
  /** Free starts from the backend, or null while they load. */
  slots: string[] | null;
  /** A start somebody else has just booked. */
  taken?: string;
  /** Whether one stylist was asked for, so "anyone" may have more times. */
  stylistChosen?: boolean;
  onChoose: (start: string) => void;
  onAnyone: () => void;
};

export function SlotPicker(props: SlotPickerProps) {
  const { timeZone, today, day, onDay, slots, stylistChosen, onChoose, onAnyone } = props;
  const taken = props.taken && salonDay(props.taken, timeZone) === day ? props.taken : undefined;
  return (
    <>
      <DayPicker today={today} day={day} onDay={onDay} />
      {slots === null ? (
        <Txt role="status" tone="inkSoft" style={{ paddingVertical: space.xl }}>
          Finding free times…
        </Txt>
      ) : slots.length === 0 ? (
        <EmptyDay stylistChosen={stylistChosen} onAnyone={onAnyone} />
      ) : (
        <TimeGrid slots={slots} taken={taken} timeZone={timeZone} onChoose={onChoose} />
      )}
    </>
  );
}

function DayPicker({ today, day, onDay }: Pick<SlotPickerProps, "today" | "day" | "onDay">) {
  const lastWeek = addDays(today, DAYS_AHEAD + 1 - DAYS_SHOWN);
  // Weeks count from today, and the last one ends on the last day, so every box can be pressed.
  let first = today;
  while (addDays(first, DAYS_SHOWN) <= day) first = addDays(first, DAYS_SHOWN);
  if (first > lastWeek) first = lastWeek;
  const days = Array.from({ length: DAYS_SHOWN }, (_, i) => addDays(first, i));

  return (
    <View style={{ marginBottom: space.sm }}>
      <View style={{ flexDirection: "row", borderWidth: border.hairline, borderColor: color.line }}>
        {days.map((date, i) => {
          const selected = date === day;
          return (
            <View key={date} style={{ flex: 1 }}>
              <Press
                onPress={() => onDay(date)}
                label={formatDate(date, "long")}
                selected={selected}
                style={(active) => ({
                  height: size.day,
                  alignItems: "center",
                  justifyContent: "center",
                  borderColor: color.line,
                  borderLeftWidth: i === 0 ? 0 : border.hairline,
                  backgroundColor: selected ? color.ink : active ? color.actionTint : color.page,
                })}
              >
                {() => (
                  <>
                    <Txt size="caption" tone={selected ? "onDark" : "ink"}>
                      {formatDate(date, "weekday")}
                    </Txt>
                    <Txt size="item" weight="bold" tone={selected ? "onDark" : "ink"}>
                      {Number(date.slice(8))}
                    </Txt>
                  </>
                )}
              </Press>
            </View>
          );
        })}
      </View>
      <View style={{ flexDirection: "row", gap: space.xl }}>
        {first > today && <LinkButton title="Earlier dates" onPress={() => onDay(addDays(first, -1))} />}
        {first < lastWeek && <LinkButton title="Later dates" onPress={() => onDay(addDays(first, DAYS_SHOWN))} />}
      </View>
    </View>
  );
}

const QUARTERS = [0, 15, 30, 45];

type TimeGridProps = { slots: string[]; taken?: string; timeZone: string; onChoose: (start: string) => void };

/** One row per hour, from the first free time to the last, so the shape of the day shows. */
function TimeGrid({ slots, taken, timeZone, onChoose }: TimeGridProps) {
  const cell = (start: string) => {
    const { hour, minute } = timeOfDay(start, timeZone);
    return hour * 60 + minute;
  };
  const free = new Map(slots.map((start) => [cell(start), start]));
  const gone = taken && cell(taken);
  const hours = [...free.keys(), ...(taken ? [cell(taken)] : [])].map((minutes) => Math.floor(minutes / 60));
  const firstHour = Math.min(...hours);
  const rows = Array.from({ length: Math.max(...hours) - firstHour + 1 }, (_, i) => firstHour + i);

  return rows.map((hour) => (
    <View
      key={hour}
      style={{
        flexDirection: "row",
        alignItems: "center",
        minHeight: size.hourRow,
        borderBottomWidth: border.hairline,
        borderColor: color.line,
      }}
    >
      <Txt size="caption" tone="inkSoft" style={{ width: 56 }}>
        {formatHour(hour)}
      </Txt>
      {QUARTERS.map((minute) => {
        const start = free.get(hour * 60 + minute);
        return (
          <View key={minute} style={{ flex: 1, padding: 2 }}>
            {start ? (
              <FreeTime label={formatTime(start, timeZone)} onPress={() => onChoose(start)} />
            ) : taken && gone === hour * 60 + minute ? (
              <TakenTime label={formatTime(taken, timeZone)} />
            ) : (
              <Txt aria-hidden tone="line" style={{ textAlign: "center" }}>
                ·
              </Txt>
            )}
          </View>
        );
      })}
    </View>
  ));
}

/** The grid shows "3:00"; the row says morning or afternoon, and screen readers hear "3:00 PM". */
const shortTime = (label: string) => label.replace(/ [AP]M$/, "");

function FreeTime({ label, onPress }: { label: string; onPress: () => void }) {
  return (
    <Press
      onPress={onPress}
      label={label}
      style={(active) => ({
        height: size.touch,
        alignItems: "center",
        justifyContent: "center",
        backgroundColor: active ? color.action : color.actionTint,
      })}
    >
      {(active) => (
        <Txt size="small" weight="bold" tone={active ? "onDark" : "action"}>
          {shortTime(label)}
        </Txt>
      )}
    </Press>
  );
}

function TakenTime({ label }: { label: string }) {
  return (
    <Txt
      role="img"
      aria-label={`${label}, just taken`}
      size="small"
      tone="alert"
      style={{ textAlign: "center", textDecorationLine: "line-through" }}
    >
      {shortTime(label)}
    </Txt>
  );
}

function EmptyDay({ stylistChosen, onAnyone }: Pick<SlotPickerProps, "stylistChosen" | "onAnyone">) {
  return (
    <View
      style={{
        borderTopWidth: border.hairline,
        borderBottomWidth: border.hairline,
        borderColor: color.line,
        paddingVertical: 28,
        marginTop: space.sm,
      }}
    >
      <Txt role="status" size="itemLarge" weight="bold">
        No times left on this day
      </Txt>
      <Txt>{stylistChosen ? "Pick another day, or see times with anyone." : "Pick another day."}</Txt>
      {stylistChosen && <LinkButton title="See times with anyone" onPress={onAnyone} />}
    </View>
  );
}
