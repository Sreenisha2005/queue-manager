import type { Service } from "@/lib/api";
import { formatPrice } from "@/lib/money";

import { OptionRow } from "./OptionRow";

type ServicePickerProps = {
  services: Service[];
  currency: string;
  onChoose: (service: Service) => void;
};

export function ServicePicker({ services, currency, onChoose }: ServicePickerProps) {
  return services.map((service, i) => (
    <OptionRow
      key={service.id}
      first={i === 0}
      name={service.name}
      detail={`${service.durationMinutes} min, ${oneOf(service.staff.map((stylist) => stylist.name))}`}
      price={formatPrice(service.priceMinor, currency)}
      onPress={() => onChoose(service)}
    />
  ));
}

/** "Priya", "Priya or Ravi", "Priya, Ravi or Sana". */
function oneOf(names: string[]) {
  return names.length < 2 ? names.join("") : `${names.slice(0, -1).join(", ")} or ${names.at(-1)}`;
}
