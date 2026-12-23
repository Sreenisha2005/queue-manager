import { View, type ViewStyle } from "react-native";

import { LinkText, Press, Txt } from "@/components/ui";
import { theme } from "@/theme";

const { color, border, size, space } = theme;

export type StepRow = { step: string; label: string; value: string };

type StepsProps = {
  rows: StepRow[];
  /** Index of the step being worked on. Those before it are finished. */
  current: number;
  wide: boolean;
  onChange: (index: number) => void;
};

/** The visit so far. Phones show only finished steps; wide screens keep all of them in view. */
export function Steps({ rows, current, wide, onChange }: StepsProps) {
  const row: ViewStyle = {
    flexDirection: "row",
    alignItems: "center",
    gap: space.sm,
    minHeight: wide ? size.stepRowWide : size.stepRow,
    paddingHorizontal: space.lg,
    borderBottomWidth: border.hairline,
    borderColor: color.line,
  };
  return (wide ? rows : rows.slice(0, current)).map(({ step, label, value }, i) =>
    i < current ? (
      <Press
        key={step}
        onPress={() => onChange(i)}
        label={`Change ${step}, ${value}`}
        style={(active) => ({ ...row, backgroundColor: active ? color.actionTint : color.page })}
      >
        {() => (
          <>
            <Label>{label}</Label>
            <Txt weight="bold" style={{ flex: 1 }}>
              {value}
            </Txt>
            <LinkText>Change</LinkText>
          </>
        )}
      </Press>
    ) : (
      <View key={step} style={[row, i === current && { backgroundColor: color.actionTint }]}>
        <Label>{label}</Label>
        {i === current && <Txt weight="bold">Choosing now</Txt>}
      </View>
    ),
  );
}

function Label({ children }: { children: string }) {
  return (
    <Txt tone="inkSoft" style={{ width: 72 }}>
      {children}
    </Txt>
  );
}
