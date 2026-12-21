import { useEffect, useRef, type ComponentRef, type ReactNode } from "react";
import { Platform, ScrollView, Text, useWindowDimensions, View } from "react-native";

import { Txt } from "@/components/ui";
import { theme } from "@/theme";

const { color, border, space, size, breakpoint } = theme;

type PageProps = {
  salon: string;
  status: string;
  /** The current step's heading. The confirmation has none: its status is the heading. */
  title?: string;
  /** When this changes, a new screen is showing: go to its top and move the keyboard focus there. */
  focusOn: string;
  steps?: (wide: boolean) => ReactNode;
  children: ReactNode;
};

/** The appointment book's frame: salon name over a heavy rule, the steps, and the current page. */
export function Page({ salon, status, title, focusOn, steps, children }: PageProps) {
  const wide = useWindowDimensions().width >= breakpoint.wide;
  const scroll = useRef<ComponentRef<typeof ScrollView>>(null);
  const heading = useRef<ComponentRef<typeof Text>>(null);
  const shown = useRef(focusOn);

  useEffect(() => {
    if (shown.current === focusOn) return; // the first screen: leave the focus where the browser puts it
    shown.current = focusOn;
    scroll.current?.scrollTo({ y: 0, animated: false });
    if (Platform.OS === "web") heading.current?.focus();
  }, [focusOn]);

  const side = wide ? space.xxxl : space.lg;
  const focusHere = { role: "heading", "aria-level": 2, tabIndex: -1, ref: heading } as const;
  return (
    <ScrollView ref={scroll} style={{ backgroundColor: color.page }} contentContainerStyle={{ flexGrow: 1 }}>
      <View
        style={{
          paddingHorizontal: side,
          paddingTop: wide ? 28 : 20,
          paddingBottom: wide ? 20 : space.lg,
          borderBottomWidth: border.headerRule,
          borderColor: color.ink,
          ...(wide && { flexDirection: "row", justifyContent: "space-between", alignItems: "baseline" }),
        }}
      >
        <Txt role="heading" aria-level={1} size={wide ? "titleWide" : "title"} weight="heavy">
          {salon}
        </Txt>
        <Txt tone="inkSoft" {...(!title && focusHere)} style={noOutline}>
          {status}
        </Txt>
      </View>
      <View style={wide ? { flexDirection: "row", flexGrow: 1 } : undefined}>
        {steps && <View style={wide ? stepsColumn : undefined}>{steps(wide)}</View>}
        <View
          style={{
            paddingHorizontal: side,
            paddingTop: wide ? space.xxl : space.xl,
            paddingBottom: wide ? space.xxxl : space.xxl,
            ...(wide && { flex: 1, maxWidth: size.paneMax }),
          }}
        >
          {title && (
            <Txt
              {...focusHere}
              size={wide ? "headingWide" : "heading"}
              weight="heavy"
              style={[{ marginBottom: space.md }, noOutline]}
            >
              {title}
            </Txt>
          )}
          {children}
        </View>
      </View>
    </ScrollView>
  );
}

const stepsColumn = {
  width: size.stepsColumn,
  borderRightWidth: border.hairline,
  borderColor: color.line,
  paddingTop: space.lg,
  paddingLeft: space.xxl,
};

/** Focus lands on headings only to tell screen readers where they are; there's nothing to press. */
const noOutline = { outlineWidth: 0 };
