import { View } from "react-native";

import { LinkButton, Txt } from "@/components/ui";
import type { Booking } from "@/lib/api";
import { formatPrice } from "@/lib/money";
import { formatDate, formatTime, salonDay } from "@/lib/time";
import { theme } from "@/theme";

const { color, border, space } = theme;

type ConfirmationProps = { booking: Booking; timeZone: string; onAgain: () => void };

/** What the backend saved, not what the visitor picked: with "anyone" it names the stylist. */
export function Confirmation({ booking, timeZone, onAgain }: ConfirmationProps) {
  const rows = [
    ["Service", booking.serviceName],
    ["Stylist", booking.staffName],
    ["Ends", formatTime(booking.end, timeZone)],
    ["Price", formatPrice(booking.priceMinor, booking.currency)],
  ];
  return (
    <>
      <Txt size="display" weight="heavy" style={{ marginBottom: space.xs }}>
        {formatTime(booking.start, timeZone)}
      </Txt>
      <Txt size="heading" weight="heavy" style={{ marginBottom: space.md }}>
        {formatDate(salonDay(booking.start, timeZone), "long")}
      </Txt>
      <View style={{ borderTopWidth: border.hairline, borderColor: color.line, marginBottom: space.lg }}>
        {rows.map(([label, value]) => (
          <View
            key={label}
            style={{
              flexDirection: "row",
              paddingVertical: space.md,
              borderBottomWidth: border.hairline,
              borderColor: color.line,
            }}
          >
            <Txt tone="inkSoft" style={{ width: 88 }}>
              {label}
            </Txt>
            <Txt weight="bold" style={{ flex: 1 }}>
              {value}
            </Txt>
          </View>
        ))}
      </View>
      <LinkButton title="Book another visit" onPress={onAgain} />
    </>
  );
}
