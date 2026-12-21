import { useState, type ComponentProps, type ReactNode } from "react";
import { Platform, Pressable, Text, View, type TextStyle, type ViewStyle } from "react-native";

import { theme } from "@/theme";

const { color, text, font, space, size, border, radius } = theme;

/** Browsers show the system font until ours has loaded; phones load it before the first screen. */
export const fontFamily = (weight: keyof typeof font) =>
  Platform.OS === "web" ? `${font[weight]}, system-ui, sans-serif` : font[weight];

type TxtProps = ComponentProps<typeof Text> & {
  size?: keyof typeof text;
  weight?: keyof typeof font;
  tone?: keyof typeof color;
};

export function Txt({ size: style = "body", weight = "regular", tone = "ink", ...props }: TxtProps) {
  return (
    <Text {...props} style={[text[style], { fontFamily: fontFamily(weight), color: color[tone] }, props.style]} />
  );
}

/** The keyboard focus outline. A mouse click focuses too, but browsers only mark keyboard focus. */
export function useFocusRing() {
  const [ringed, setRinged] = useState(false);
  return {
    ring: ringed ? focusRing : noRing,
    onFocus: (event: { target: unknown }) => {
      const target = event.target as { matches?: (selector: string) => boolean } | null;
      setRinged(target?.matches?.(":focus-visible") ?? true);
    },
    onBlur: () => setRinged(false),
  };
}

const focusRing: ViewStyle = {
  outlineStyle: "solid",
  outlineWidth: 3,
  outlineColor: color.ink,
  outlineOffset: 2,
  zIndex: 1,
};
const noRing: ViewStyle = { outlineWidth: 0 };

type PressProps = {
  onPress: () => void;
  /** What a screen reader says, when the visible text isn't enough. */
  label?: string;
  selected?: boolean;
  disabled?: boolean;
  /** `active` while pressed or under the pointer. */
  style: (active: boolean) => ViewStyle;
  children: (active: boolean) => ReactNode;
};

/** Everything that can be pressed, so focus, hover and naming work the same everywhere. */
export function Press({ onPress, label, selected, disabled, style, children }: PressProps) {
  const [hovered, setHovered] = useState(false);
  const { ring, ...focus } = useFocusRing();
  const chosen = Platform.OS === "web" ? { "aria-pressed": selected } : { "aria-selected": selected };
  return (
    <Pressable
      role="button"
      aria-label={label}
      disabled={disabled}
      onPress={onPress}
      onHoverIn={() => setHovered(true)}
      onHoverOut={() => setHovered(false)}
      style={({ pressed }) => [style(!disabled && (pressed || hovered)), ring]}
      {...focus}
      {...(selected !== undefined && chosen)}
    >
      {({ pressed }) => children(!disabled && (pressed || hovered))}
    </Pressable>
  );
}

export function LinkButton({ title, onPress }: { title: string; onPress: () => void }) {
  return (
    <Press
      onPress={onPress}
      style={() => ({ minHeight: size.touch, justifyContent: "center", alignSelf: "flex-start" })}
    >
      {() => <LinkText>{title}</LinkText>}
    </Press>
  );
}

export function LinkText({ children }: { children: ReactNode }) {
  return (
    <Txt weight="medium" tone="action" style={underlined}>
      {children}
    </Txt>
  );
}

const underlined: TextStyle = { textDecorationLine: "underline" };

export function MainButton({ title, onPress, disabled }: { title: string; onPress: () => void; disabled?: boolean }) {
  return (
    <Press
      onPress={onPress}
      disabled={disabled}
      style={(active) => ({
        minHeight: size.button,
        paddingHorizontal: space.md,
        paddingVertical: space.sm,
        alignItems: "center",
        justifyContent: "center",
        borderRadius: radius.control,
        backgroundColor: disabled ? color.actionTint : active ? color.ink : color.action,
      })}
    >
      {() => (
        <Txt size="button" weight="bold" tone={disabled ? "inkSoft" : "onDark"} style={{ textAlign: "center" }}>
          {title}
        </Txt>
      )}
    </Press>
  );
}

/** Something the visitor must know. Screen readers say it as soon as it appears. */
export function Notice({ message, detail }: { message: string; detail?: string }) {
  return (
    <View
      role="alert"
      style={{
        borderWidth: border.notice,
        borderColor: color.alert,
        padding: space.md,
        marginBottom: space.lg,
      }}
    >
      <Txt weight="bold" tone="alert">
        {message}
      </Txt>
      {detail && <Txt size="small">{detail}</Txt>}
    </View>
  );
}
