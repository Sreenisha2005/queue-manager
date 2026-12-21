/** The agreed look, copied from docs/design/look.md. Screens never write a colour or font by hand. */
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
