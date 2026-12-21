import { formatPrice } from "./money";

describe("formatPrice", () => {
  it("leaves out decimals when they are zero", () => {
    expect(formatPrice(60000, "INR")).toBe("₹600");
    expect(formatPrice(250000, "INR")).toBe("₹2,500");
  });

  it("keeps decimals that matter", () => {
    expect(formatPrice(59950, "INR")).toBe("₹599.50");
  });

  it("knows currencies without decimals", () => {
    expect(formatPrice(1500, "JPY")).toBe("¥1,500");
  });
});
