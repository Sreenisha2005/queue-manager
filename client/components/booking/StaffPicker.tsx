import type { Stylist } from "@/lib/api";

import { OptionRow } from "./OptionRow";

type StaffPickerProps = {
  stylists: Stylist[];
  /** Null for "anyone": the salon picks whoever is free. */
  onChoose: (stylist: Stylist | null) => void;
};

export function StaffPicker({ stylists, onChoose }: StaffPickerProps) {
  return (
    <>
      <OptionRow first name="Anyone" detail="Whoever is free at your time" onPress={() => onChoose(null)} />
      {stylists.map((stylist) => (
        <OptionRow key={stylist.id} first={false} name={stylist.name} onPress={() => onChoose(stylist)} />
      ))}
    </>
  );
}
