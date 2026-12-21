import { View } from "react-native";

import { Press, Txt } from "@/components/ui";
import { theme } from "@/theme";

const { color, border, size, space } = theme;

type OptionRowProps = {
  name: string;
  detail?: string;
  price?: string;
  first: boolean;
  onPress: () => void;
};

/** One ruled line to choose from: a service or a stylist. */
export function OptionRow({ name, detail, price, first, onPress }: OptionRowProps) {
  return (
    <Press
      onPress={onPress}
      label={[name, detail, price].filter(Boolean).join(", ")}
      style={(active) => ({
        flexDirection: "row",
        alignItems: "center",
        gap: space.md,
        minHeight: size.option,
        paddingVertical: space.sm,
        borderColor: color.line,
        borderBottomWidth: border.hairline,
        borderTopWidth: first ? border.hairline : 0,
        backgroundColor: active ? color.action : color.page,
      })}
    >
      {(active) => (
        <>
          <View style={{ flex: 1 }}>
            <Txt size="item" weight="bold" tone={active ? "onDark" : "ink"}>
              {name}
            </Txt>
            {detail && (
              <Txt size="small" tone={active ? "onDark" : "inkSoft"}>
                {detail}
              </Txt>
            )}
          </View>
          {price && (
            <Txt size="item" tone={active ? "onDark" : "ink"}>
              {price}
            </Txt>
          )}
        </>
      )}
    </Press>
  );
}
