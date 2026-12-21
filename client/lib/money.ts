/** "₹2,500" from whole minor units (250000 paise). Decimals show only when they aren't zero. */
export function formatPrice(minor: number, currency: string): string {
  const style = { style: "currency", currency, currencyDisplay: "narrowSymbol" } as const;
  const digits = new Intl.NumberFormat("en-US", style).resolvedOptions().maximumFractionDigits ?? 2;
  const unit = 10 ** digits;
  const shown = minor % unit === 0 ? 0 : digits;
  return new Intl.NumberFormat("en-US", {
    ...style,
    minimumFractionDigits: shown,
    maximumFractionDigits: shown,
  }).format(minor / unit);
}
