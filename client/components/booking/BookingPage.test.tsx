import { act, render, screen, userEvent } from "@testing-library/react-native";

import * as api from "@/lib/api";
import { deviceTimeZone } from "@/lib/time";

import { BookingPage } from "./BookingPage";

jest.mock("@/lib/api", () => ({
  ...jest.requireActual("@/lib/api"),
  getSalon: jest.fn(),
  getSlots: jest.fn(),
  createBooking: jest.fn(),
}));
jest.mock("@/lib/time", () => ({ ...jest.requireActual("@/lib/time"), deviceTimeZone: jest.fn() }));
jest.mock("expo-crypto", () => ({
  getRandomValues: (bytes: Uint8Array) => jest.requireActual("node:crypto").webcrypto.getRandomValues(bytes),
}));

const { ApiError } = api;
const getSalon = jest.mocked(api.getSalon);
const getSlots = jest.mocked(api.getSlots);
const createBooking = jest.mocked(api.createBooking);

const priya = { id: "priya", name: "Priya" };
const ravi = { id: "ravi", name: "Ravi" };
const haircut = { id: "cut", name: "Haircut", durationMinutes: 45, priceMinor: 60000, staff: [priya, ravi] };
const glow: api.Salon = {
  slug: "glow",
  name: "Glow Salon",
  timeZone: "Asia/Kolkata",
  currency: "INR",
  services: [haircut, { id: "nails", name: "Nails", durationMinutes: 30, priceMinor: 40000, staff: [] }],
};
const three = "2027-01-11T09:30:00Z";
const quarterPast = "2027-01-11T09:45:00Z";
const booked: api.Booking = {
  id: "b1",
  serviceName: "Haircut",
  staffName: "Priya",
  start: three,
  end: "2027-01-11T10:15:00Z",
  priceMinor: 60000,
  currency: "INR",
};

let user: ReturnType<typeof userEvent.setup>;

beforeEach(() => {
  jest.useFakeTimers({ now: new Date("2027-01-11T04:30:00Z") });
  user = userEvent.setup({ advanceTimers: jest.advanceTimersByTime });
  jest.mocked(deviceTimeZone).mockReturnValue("Asia/Calcutta");
  getSalon.mockReset().mockResolvedValue(glow);
  getSlots.mockReset().mockResolvedValue([{ start: three }, { start: quarterPast }]);
  createBooking.mockReset().mockResolvedValue(booked);
});

afterEach(() => jest.useRealTimers());

const press = async (name: string | RegExp) => user.press(await screen.findByRole("button", { name }));

async function openDetails(stylist: RegExp = /^Priya/) {
  await render(<BookingPage slug="glow" />);
  await press(/^Haircut/);
  await press(stylist);
  await press("3:00 PM");
}

const book = () => press(/^Book \d/);

/** A failure the page must survive, in words the customer can act on. */
async function bookAndFail(code: string, fields?: Record<string, string>) {
  createBooking.mockRejectedValueOnce(new ApiError(code, fields));
  await openDetails();
  await user.type(screen.getByLabelText("Your name"), "Anu Thomas");
  await book();
}

describe("the steps", () => {
  it("hide a service that no stylist offers", async () => {
    await render(<BookingPage slug="glow" />);

    expect(await screen.findByRole("button", { name: /^Haircut/ })).toBeTruthy();
    expect(screen.queryByText("Nails")).toBeNull();
  });

  it("lead to a booking with the chosen stylist, ending with a clean start", async () => {
    await openDetails();
    await user.type(screen.getByLabelText("Your name"), "Anu Thomas");
    await user.type(screen.getByLabelText("Email (optional)"), "anu@example.com");
    await press("Book 3:00 PM with Priya, ₹600");

    expect(createBooking).toHaveBeenCalledWith(
      "glow",
      { serviceId: "cut", staffId: "priya", start: three, name: "Anu Thomas", email: "anu@example.com" },
      expect.stringMatching(/^[0-9a-f-]{36}$/),
    );
    expect(await screen.findByText("Booked")).toBeTruthy();
    for (const text of ["3:00 PM", "Monday 11 January", "Haircut", "Priya", "3:45 PM", "₹600"]) {
      expect(screen.getByText(text)).toBeTruthy();
    }

    await press("Book another visit");
    await press(/^Haircut/);
    await press(/^Anyone/);
    await press("3:00 PM");
    expect(screen.getByLabelText("Your name").props.value).toBe("");
  });

  it("put anyone first, and leave the choice to the salon", async () => {
    await render(<BookingPage slug="glow" />);
    await press(/^Haircut/);
    const names = (await screen.findAllByRole("button", { name: /^(Anyone|Priya|Ravi)/ })).map(
      (option) => option.props["aria-label"] ?? option.props.accessibilityLabel,
    );
    expect(names).toEqual(["Anyone, Whoever is free at your time", "Priya", "Ravi"]);

    await press(/^Anyone/);
    await press("3:00 PM");
    await user.type(screen.getByLabelText("Your name"), "Anu");
    await press("Book 3:00 PM with anyone, ₹600");
    expect(getSlots).toHaveBeenLastCalledWith("glow", { serviceId: "cut", day: "2027-01-11" });
    expect(createBooking.mock.calls[0][1]).not.toHaveProperty("staffId");
  });

  it("can be gone back to with Change", async () => {
    await openDetails();
    await press("Change stylist, Priya");
    await press(/^Ravi/);

    expect(getSlots).toHaveBeenLastCalledWith("glow", { serviceId: "cut", staffId: "ravi", day: "2027-01-11" });
  });

  it("ignore a slow answer for a day the visitor has left", async () => {
    let answerMonday: (slots: api.Slot[]) => void = () => {};
    getSlots.mockImplementationOnce(() => new Promise((resolve) => (answerMonday = resolve)));
    getSlots.mockResolvedValueOnce([{ start: "2027-01-12T04:30:00Z" }]);
    await render(<BookingPage slug="glow" />);
    await press(/^Haircut/);
    await press(/^Priya/);
    await press("Tuesday 12 January");
    await act(async () => answerMonday([{ start: three }]));

    expect(screen.getByRole("button", { name: "10:00 AM" })).toBeTruthy();
    expect(screen.queryByRole("button", { name: "3:00 PM" })).toBeNull();
  });
});

describe("a time that is gone", () => {
  it.each([
    ["SLOT_TAKEN", "That time was just taken. Here's what's still free."],
    ["TOO_SOON", "That time is now too soon to book. Here's what's still free."],
    ["OUTSIDE_HOURS", "That time can't be booked any more. Here's what's still free."],
  ])("%s goes back to fresh times and keeps the details", async (code, message) => {
    await bookAndFail(code);
    getSlots.mockResolvedValue([{ start: quarterPast }]);

    expect(await screen.findByText(message)).toBeTruthy();
    expect(screen.getByText("We've kept your details.")).toBeTruthy();
    expect(getSlots).toHaveBeenCalledTimes(2);

    await press("3:15 PM");
    expect(screen.getByLabelText("Your name").props.value).toBe("Anu Thomas");
    await book();
    const [first, second] = createBooking.mock.calls;
    expect(second[1].start).toBe(quarterPast);
    expect(second[2]).not.toBe(first[2]);
  });
});

describe("a booking that fails", () => {
  it("is retried with the same key when the connection dropped", async () => {
    await bookAndFail("NETWORK");
    expect(await screen.findByText(/couldn't reach the salon/)).toBeTruthy();
    await book();

    const [first, second] = createBooking.mock.calls;
    expect(second).toEqual(first);
    expect(await screen.findByText("Booked")).toBeTruthy();
  });

  it("keeps its key when the same time is chosen again", async () => {
    await bookAndFail("NETWORK");
    await press(/^Change time/);
    await press("3:00 PM");
    await book();

    const [first, second] = createBooking.mock.calls;
    expect(second[2]).toBe(first[2]);
  });

  it.each([
    ["RATE_LIMITED", /^Too many booking attempts/],
    ["TRY_AGAIN", /^The salon is busy/],
    ["KEY_REUSED", /^Your booking already went through/],
    ["INTERNAL", /^Something went wrong/],
  ])("with %s says what to do", async (code, message) => {
    await bookAndFail(code);

    expect(await screen.findByText(message)).toBeTruthy();
    expect(screen.getByLabelText("Your name").props.value).toBe("Anu Thomas");
  });

  it("shows the reason below each field", async () => {
    await bookAndFail("INVALID_INPUT", { email: "Please enter a valid email address" });

    expect(await screen.findByText("Please enter a valid email address")).toBeTruthy();
  });

  it("starts over with fresh services when the salon has changed them", async () => {
    await bookAndFail("STAFF_NOT_QUALIFIED");

    expect(await screen.findByText(/^The salon has changed its services/)).toBeTruthy();
    expect(await screen.findByRole("button", { name: /^Haircut/ })).toBeTruthy();
    expect(getSalon).toHaveBeenCalledTimes(2);
  });

  it("doesn't reuse the last booking's key for another visit at the same time", async () => {
    // With "anyone", a second person can book the same time with the other stylist.
    await openDetails(/^Anyone/);
    await book();
    await press("Book another visit");
    await press(/^Haircut/);
    await press(/^Anyone/);
    await press("3:00 PM");
    await book();

    const [first, second] = createBooking.mock.calls;
    expect(second[1].start).toBe(first[1].start);
    expect(second[2]).not.toBe(first[2]);
  });

  it("is sent once, however often Book is pressed", async () => {
    let finish: (booking: api.Booking) => void = () => {};
    createBooking.mockImplementation(() => new Promise((resolve) => (finish = resolve)));
    await openDetails();
    const button = screen.getByRole("button", { name: /^Book \d/ });
    await user.press(button);
    expect(screen.getByRole("button", { name: "Booking…", disabled: true })).toBeTruthy();
    await user.press(button);

    expect(createBooking).toHaveBeenCalledTimes(1);
    await act(async () => finish(booked));
  });
});

describe("opening the page", () => {
  it("explains a link to no salon", async () => {
    getSalon.mockRejectedValue(new ApiError("NOT_FOUND"));
    await render(<BookingPage slug="nope" />);

    expect(await screen.findByText(/^We can't find this salon/)).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Try again" })).toBeNull();
  });

  it("can be tried again after a failure, for the salon and for its times", async () => {
    getSalon.mockRejectedValueOnce(new ApiError("NETWORK"));
    getSlots.mockRejectedValueOnce(new ApiError("NETWORK"));
    await render(<BookingPage slug="glow" />);
    await press("Try again");
    await press(/^Haircut/);
    await press(/^Priya/);
    await press("Try again");

    expect(await screen.findByRole("button", { name: "3:00 PM" })).toBeTruthy();
  });

  it("tells a visitor elsewhere that times are the salon's", async () => {
    const note = "Times are in the salon's time zone (Kolkata).";
    await openDetails();
    expect(screen.queryByText(note)).toBeNull();

    jest.mocked(deviceTimeZone).mockReturnValue("America/New_York");
    await press(/^Change time/);
    expect(screen.getByText(note)).toBeTruthy();
    await press("3:00 PM");
    expect(screen.getByText(note)).toBeTruthy();
    await book();
    expect(await screen.findByText("Booked")).toBeTruthy();
    expect(screen.getByText(note)).toBeTruthy();
  });
});
