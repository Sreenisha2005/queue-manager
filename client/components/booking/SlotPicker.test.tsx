import { render, screen, userEvent } from "@testing-library/react-native";

import { SlotPicker, type SlotPickerProps } from "./SlotPicker";

const noop = () => {};

const props: SlotPickerProps = {
  timeZone: "Asia/Kolkata",
  today: "2027-01-11",
  day: "2027-01-11",
  onDay: noop,
  slots: [],
  onChoose: noop,
  onAnyone: noop,
};

const at = (utc: string) => `2027-01-11T${utc}:00Z`;

describe("the time grid", () => {
  it("shows times in the salon's time zone", async () => {
    const onChoose = jest.fn();
    await render(<SlotPicker {...props} slots={[at("09:30"), at("09:45")]} onChoose={onChoose} />);

    expect(screen.getByRole("button", { name: "3:15 PM" })).toBeTruthy();
    await userEvent.setup().press(screen.getByRole("button", { name: "3:00 PM" }));
    expect(onChoose).toHaveBeenCalledWith(at("09:30"));
  });

  it("has a row for every hour from the first free time to the last", async () => {
    await render(<SlotPicker {...props} slots={[at("04:30"), at("07:30")]} />);

    // 10:00 AM to 1:00 PM in Kolkata, with nothing free at 11 and 12
    expect(screen.getAllByText(/^\d+ [AP]M$/).map((label) => label.props.children)).toEqual([
      "10 AM",
      "11 AM",
      "12 PM",
      "1 PM",
    ]);
  });

  it("strikes out the time that was just taken, and it can't be pressed", async () => {
    await render(<SlotPicker {...props} slots={[at("09:45")]} taken={at("09:30")} />);

    expect(screen.getByLabelText("3:00 PM, just taken")).toBeTruthy();
    expect(screen.queryByRole("button", { name: /3:00 PM/ })).toBeNull();
  });

  it("doesn't strike out a time on another day", async () => {
    await render(<SlotPicker {...props} slots={[at("09:45")]} taken="2027-01-12T09:30:00Z" />);

    expect(screen.queryByLabelText(/just taken/)).toBeNull();
  });
});

describe("a full day", () => {
  it("says so when the day is full", async () => {
    await render(<SlotPicker {...props} />);

    expect(screen.getByText("No times left on this day")).toBeTruthy();
    expect(screen.getByText("Pick another day.")).toBeTruthy();
    expect(screen.queryByRole("button", { name: "See times with anyone" })).toBeNull();
  });

  it("offers anyone when a stylist was chosen", async () => {
    const onAnyone = jest.fn();
    await render(<SlotPicker {...props} stylistChosen onAnyone={onAnyone} />);

    expect(screen.getByText("Pick another day, or see times with anyone.")).toBeTruthy();
    await userEvent.setup().press(screen.getByRole("button", { name: "See times with anyone" }));
    expect(onAnyone).toHaveBeenCalled();
  });

  it("isn't claimed while the times are still loading", async () => {
    await render(<SlotPicker {...props} slots={null} />);

    expect(screen.queryByText("No times left on this day")).toBeNull();
    expect(screen.getByText("Finding free times…")).toBeTruthy();
  });
});

describe("the day picker", () => {
  it("shows seven days with the chosen one selected", async () => {
    await render(<SlotPicker {...props} day="2027-01-12" />);

    expect(screen.getByRole("button", { name: "Tuesday 12 January", selected: true })).toBeTruthy();
    expect(screen.getAllByRole("button", { name: /January$/ })).toHaveLength(7);
  });

  it("goes on to later dates, and stops 30 days ahead", async () => {
    const onDay = jest.fn();
    const user = userEvent.setup();
    const view = await render(<SlotPicker {...props} onDay={onDay} />);

    await user.press(screen.getByRole("button", { name: "Later dates" }));
    expect(onDay).toHaveBeenLastCalledWith("2027-01-18");
    expect(screen.queryByRole("button", { name: "Earlier dates" })).toBeNull();

    // The last days on offer: 30 days from 11 January is 10 February.
    await view.rerender(<SlotPicker {...props} onDay={onDay} day="2027-02-10" />);
    expect(screen.getByRole("button", { name: "Wednesday 10 February" })).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Later dates" })).toBeNull();
    await user.press(screen.getByRole("button", { name: "Earlier dates" }));
    expect(onDay).toHaveBeenLastCalledWith("2027-02-03");
  });
});
