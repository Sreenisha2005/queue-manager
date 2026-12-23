import { useId } from "react";
import { TextInput, View, type TextInputProps } from "react-native";

import { fontFamily, MainButton, Txt, useFocusRing } from "@/components/ui";
import { theme } from "@/theme";

const { color, border, radius, size, space, text } = theme;

export type Details = { name: string; email: string; phone: string };

type DetailsFormProps = {
  details: Details;
  onChange: (details: Details) => void;
  /** The backend's reason for refusing a field. It alone decides what is valid. */
  errors: Record<string, string>;
  submitLabel: string;
  busy: boolean;
  onSubmit: () => void;
};

export function DetailsForm({ details, onChange, errors, submitLabel, busy, onSubmit }: DetailsFormProps) {
  const field = (name: keyof Details) => ({
    value: details[name],
    onChangeText: (value: string) => onChange({ ...details, [name]: value }),
    error: errors[name],
    editable: !busy,
  });
  return (
    <>
      <Field label="Your name" autoComplete="name" autoCapitalize="words" {...field("name")} />
      <Field label="Email" optional autoComplete="email" inputMode="email" autoCapitalize="none" {...field("email")} />
      <Field label="Phone" optional autoComplete="tel" inputMode="tel" {...field("phone")} />
      <MainButton title={busy ? "Booking…" : submitLabel} onPress={onSubmit} disabled={busy} />
    </>
  );
}

type FieldProps = TextInputProps & { label: string; optional?: boolean; error?: string };

function Field({ label, optional, error, ...input }: FieldProps) {
  const { ring, ...focus } = useFocusRing();
  const errorId = useId();
  // Web only, and missing from React Native's types: ties the reason to the field for screen readers.
  const invalid = error ? { "aria-invalid": true, "aria-describedby": errorId } : {};
  return (
    <View style={{ marginBottom: space.lg }}>
      <Txt aria-hidden>
        {label}
        {optional && <Txt tone="inkSoft"> (optional)</Txt>}
      </Txt>
      <TextInput
        {...input}
        {...focus}
        {...invalid}
        aria-label={optional ? `${label} (optional)` : label}
        style={[
          text.body,
          {
            fontFamily: fontFamily("regular"),
            color: color.ink,
            backgroundColor: color.page,
            height: size.field,
            paddingHorizontal: space.md,
            borderRadius: radius.control,
            borderWidth: error ? border.notice : border.hairline,
            borderColor: error ? color.alert : color.fieldBorder,
          },
          ring,
        ]}
      />
      {error && (
        <Txt id={errorId} role="alert" size="small" tone="alert">
          {error}
        </Txt>
      )}
    </View>
  );
}
