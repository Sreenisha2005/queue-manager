import {
  addDays,
  clocksDiffer,
  formatDate,
  formatHour,
  formatTime,
  salonDay,
  salonToday,
  timeOfDay,
  zoneCity,
} from "./time";

describe("formatTime", () => {
  it("shows the salon's time, whatever the device's time zone is", () => {
    expect(formatTime("2027-01-11T09:30:00Z", "Asia/Kolkata")).toBe("3:00 PM");
  });

  it("shows midnight and noon as 12", () => {
    expect(formatTime("2027-01-11T00:05:00Z", "UTC")).toBe("12:05 AM");
    expect(formatTime("2027-01-11T12:00:00Z", "UTC")).toBe("12:00 PM");
  });

  it("follows the salon's clock change", () => {
    expect(formatTime("2027-03-27T09:00:00Z", "Europe/London")).toBe("9:00 AM");
    expect(formatTime("2027-03-28T08:00:00Z", "Europe/London")).toBe("9:00 AM");
  });
});

describe("the salon's day", () => {
  it("is already tomorrow in Kolkata at 20:00 UTC", () => {
    expect(salonToday("Asia/Kolkata", new Date("2027-01-11T20:00:00Z"))).toBe("2027-01-12");
  });

  it("is still yesterday in New York at 02:00 UTC", () => {
    expect(salonToday("America/New_York", new Date("2027-01-11T02:00:00Z"))).toBe("2027-01-10");
  });

  it("can be read from an appointment's start", () => {
    expect(salonDay("2027-01-11T20:00:00Z", "Asia/Kolkata")).toBe("2027-01-12");
  });

  it("counts days across months, years and clock changes", () => {
    expect(addDays("2026-12-31", 1)).toBe("2027-01-01");
    expect(addDays("2027-03-27", 2)).toBe("2027-03-29");
    expect(addDays("2027-03-01", -1)).toBe("2027-02-28");
  });

  it("is written short in rows and long on the confirmation", () => {
    expect(formatDate("2026-12-23", "short")).toBe("Wed 23 Dec");
    expect(formatDate("2026-12-23", "long")).toBe("Wednesday 23 December");
    expect(formatDate("2026-12-23", "weekday")).toBe("Wed");
  });
});

describe("the time grid", () => {
  it("places a start by the salon's hour and minute", () => {
    expect(timeOfDay("2027-01-11T09:45:00Z", "Asia/Kolkata")).toEqual({ hour: 15, minute: 15 });
    expect(timeOfDay("2027-01-11T00:00:00Z", "UTC")).toEqual({ hour: 0, minute: 0 });
  });

  it("labels hours without minutes", () => {
    expect([0, 10, 12, 15].map(formatHour)).toEqual(["12 AM", "10 AM", "12 PM", "3 PM"]);
  });
});

describe("a visitor somewhere else", () => {
  const winter = new Date("2027-01-11T09:30:00Z");

  it("has a different clock in another time zone", () => {
    expect(clocksDiffer("Asia/Kolkata", "America/New_York", winter)).toBe(true);
  });

  it("has the same clock when the zone only has another name", () => {
    // Browsers still report India's zone by its old name.
    expect(clocksDiffer("Asia/Kolkata", "Asia/Calcutta", winter)).toBe(false);
  });

  it("is told the salon's city", () => {
    expect(zoneCity("Asia/Kolkata")).toBe("Kolkata");
    expect(zoneCity("America/New_York")).toBe("New York");
  });
});
