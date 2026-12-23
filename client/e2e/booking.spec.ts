import { randomUUID } from "node:crypto";

import { expect, test, type Page } from "@playwright/test";

const API = "http://localhost:8080/api/public/salons/glow";
const TAKEN = "That time was just taken. Here's what's still free.";

/** Free times are the only buttons named just "3:00 PM". */
const freeTimes = (page: Page) => page.getByRole("button", { name: /^\d+:\d\d [AP]M$/ });
const bookButton = (page: Page) => page.getByRole("button", { name: /^Book \d/ });

/** Option rows are named by their whole text ("Anyone, Whoever is free…"), so match the start. */
const STYLIST = { Priya: /^Priya/, Ravi: /^Ravi/, Anyone: /^Anyone/ } as const;

async function openTimes(page: Page, stylist: keyof typeof STYLIST) {
  await page.goto("/s/glow");
  await page.getByRole("button", { name: /^Haircut/ }).click();
  await page.getByRole("button", { name: STYLIST[stylist] }).click();
  await firstDayWithTimes(page);
}

/** Tomorrow, or the next day that still has times, so the tests pass at any hour and when repeated. */
async function firstDayWithTimes(page: Page) {
  const days = page.getByRole("button", { name: /^\w+day \d+ \w+$/ });
  for (let i = 1; i < 7; i++) {
    await days.nth(i).click();
    await expect(freeTimes(page).first().or(page.getByText("No times left on this day"))).toBeVisible();
    if (await freeTimes(page).count()) return;
  }
  throw new Error("No free time in the next six days");
}

/** Opens the details step for the first free time, and returns that time ("3:00 PM"). */
async function chooseFirstTime(page: Page) {
  const time = (await freeTimes(page).first().getAttribute("aria-label"))!;
  await freeTimes(page).first().click();
  await expect(page.getByRole("heading", { name: "Your details" })).toBeVisible();
  return time;
}

const bookings = (page: Page) => {
  const sent: Record<string, unknown>[] = [];
  page.on("request", (request) => {
    if (request.method() === "POST") sent.push(request.postDataJSON());
  });
  return sent;
};

test("books a haircut with Priya and shows the confirmation", async ({ page, request }) => {
  await openTimes(page, "Priya");
  const time = await chooseFirstTime(page);
  const sent = bookings(page);
  await page.getByLabel("Your name").fill("Zoë 🌸 മീര");
  await page.getByLabel("Email (optional)").fill("zoe@example.com");
  await page.getByRole("button", { name: `Book ${time} with Priya, ₹600` }).click();

  await expect(page.getByRole("heading", { name: "Booked" })).toBeVisible();
  for (const text of [time, "Haircut", "Priya", "₹600"]) {
    await expect(page.getByText(text, { exact: true })).toBeVisible();
  }
  // And that time is gone when the next visitor looks.
  const { serviceId, staffId, start } = sent[0] as Record<string, string>;
  const day = new Date(start).toLocaleDateString("en-CA", { timeZone: "Asia/Kolkata" });
  const after = await request.get(`${API}/slots`, { params: { serviceId, staffId, day } });
  expect((await after.json()).slots).not.toContainEqual({ start });
});

test("books with anyone and shows who was assigned", async ({ page }) => {
  await openTimes(page, "Anyone");
  await chooseFirstTime(page);
  await page.getByLabel("Your name").fill("Anu");
  await page.getByRole("button", { name: /^Book .* with anyone, ₹600$/ }).click();

  await expect(page.getByRole("heading", { name: "Booked" })).toBeVisible();
  await expect(page.getByText(/^(Priya|Ravi)$/)).toBeVisible();
});

test("shows a fresh list when the chosen time was just taken", async ({ page, request }) => {
  await openTimes(page, "Priya");
  const time = await chooseFirstTime(page);
  await page.getByLabel("Your name").fill("Anu Thomas");
  await page.getByLabel("Phone (optional)").fill("98000 00000");

  // Somebody else books the very same time, through the API, just before this visitor does.
  await page.route("**/appointments", async (route) => {
    const other = await request.post(`${API}/appointments`, {
      headers: { "Idempotency-Key": randomUUID() },
      data: { ...route.request().postDataJSON(), name: "Karan" },
    });
    expect(other.status()).toBe(201);
    await route.continue();
  }, { times: 1 });
  await bookButton(page).click();

  await expect(page.getByRole("alert")).toContainText(TAKEN);
  await expect(page.getByLabel(`${time}, just taken`)).toBeVisible();
  await expect(page.getByRole("button", { name: time, exact: true })).toHaveCount(0);

  await chooseFirstTime(page);
  await expect(page.getByLabel("Your name")).toHaveValue("Anu Thomas");
  await expect(page.getByLabel("Phone (optional)")).toHaveValue("98000 00000");
  await bookButton(page).click();
  await expect(page.getByRole("heading", { name: "Booked" })).toBeVisible();
});

test("explains when the chosen time is now too soon", async ({ page }) => {
  await openTimes(page, "Priya");
  await chooseFirstTime(page);
  await page.getByLabel("Your name").fill("Anu Thomas");
  await page.route("**/appointments", (route) =>
    route.fulfill({
      status: 422,
      contentType: "application/problem+json",
      headers: { "Access-Control-Allow-Origin": "http://localhost:8081", "Access-Control-Allow-Credentials": "true" },
      json: { status: 422, code: "TOO_SOON", detail: "That time is less than 30 minutes away" },
    }),
  );
  await bookButton(page).click();

  await expect(page.getByRole("alert")).toContainText("That time is now too soon to book.");
  await expect(freeTimes(page).first()).toBeVisible();
  await chooseFirstTime(page);
  await expect(page.getByLabel("Your name")).toHaveValue("Anu Thomas");
});

test("double-clicking Book makes one booking", async ({ page }) => {
  await openTimes(page, "Priya");
  await chooseFirstTime(page);
  await page.getByLabel("Your name").fill("Anu Thomas");
  const sent = bookings(page);
  await bookButton(page).dblclick();

  await expect(page.getByRole("heading", { name: "Booked" })).toBeVisible();
  expect(sent).toHaveLength(1);
});

test("shows the server's reason when the name is missing", async ({ page }) => {
  await openTimes(page, "Priya");
  await chooseFirstTime(page);
  await bookButton(page).click();

  await expect(page.getByRole("alert")).toHaveText("Please enter a name");
  await expect(page.getByLabel("Your name")).toHaveAttribute("aria-invalid", "true");
});

test("keeps the customer's details out of addresses and browser storage", async ({ page, context }) => {
  const addresses: string[] = [];
  page.on("request", (request) => addresses.push(request.url()));
  await openTimes(page, "Priya");
  await chooseFirstTime(page);
  await page.getByLabel("Your name").fill("Secretname");
  await page.getByLabel("Email (optional)").fill("secret@example.com");
  await page.getByLabel("Phone (optional)").fill("5550123");
  await bookButton(page).click();
  await expect(page.getByRole("heading", { name: "Booked" })).toBeVisible();

  const stored = await page.evaluate(() => JSON.stringify([{ ...localStorage }, { ...sessionStorage }]));
  const everything = [...addresses, page.url(), stored, JSON.stringify(await context.cookies())].join("\n");
  expect(everything).not.toMatch(/secret|5550123/i);
});

test.describe("a visitor in New York", () => {
  test.use({ timezoneId: "America/New_York" });

  test("shows salon time when the visitor is in another time zone", async ({ page }) => {
    await openTimes(page, "Priya");

    await expect(page.getByText("Times are in the salon's time zone (Kolkata).")).toBeVisible();
    // Glow opens at 10 AM. In New York time every slot would be at night or early morning.
    const times = await freeTimes(page).evaluateAll((all) => all.map((time) => time.getAttribute("aria-label")!));
    for (const time of times) expect(time).toMatch(/^(1[01]:\d\d AM|12:\d\d PM|[1-7]:\d\d PM)$/);
  });
});

test("can be completed with the keyboard only", async ({ page }) => {
  const tabTo = async (name: RegExp) => {
    for (let i = 0; i < 60; i++) {
      await page.keyboard.press("Tab");
      const focused = page.locator(":focus");
      const label = (await focused.getAttribute("aria-label")) ?? (await focused.innerText());
      if (name.test(label)) {
        await expect(focused).toHaveCSS("outline-width", "3px");
        return;
      }
    }
    throw new Error(`Tab never reached ${name}`);
  };

  await page.goto("/s/glow");
  await expect(page.getByRole("button", { name: /^Haircut/ })).toBeVisible();
  await tabTo(/^Haircut/);
  await page.keyboard.press("Enter");
  await expect(page.getByRole("heading", { name: "Choose a stylist" })).toBeFocused();
  await tabTo(/^Ravi/);
  await page.keyboard.press("Enter");
  // The day after tomorrow, then the first time on it.
  await tabTo(/day \d+ /);
  await tabTo(/day \d+ /);
  await tabTo(/day \d+ /);
  await page.keyboard.press("Space");
  await expect(freeTimes(page).first()).toBeVisible();
  await tabTo(/^\d+:\d\d [AP]M$/);
  await page.keyboard.press("Enter");
  await tabTo(/^Your name$/);
  await page.keyboard.type("Anu Thomas");
  await tabTo(/^Book \d/);
  await page.keyboard.press("Enter");

  await expect(page.getByRole("heading", { name: "Booked" })).toBeFocused();
});

test.describe("on a small phone", () => {
  test.use({ viewport: { width: 360, height: 740 } });

  test("works at 360 px wide without sideways scrolling", async ({ page }) => {
    const fits = async () => {
      const tooWide = await page.evaluate(() =>
        [...document.querySelectorAll("#root *")]
          .filter((e) => e.getBoundingClientRect().right > window.innerWidth + 0.5 || e.scrollWidth > window.innerWidth)
          .map((e) => e.textContent),
      );
      expect(tooWide).toEqual([]);
    };
    await page.goto("/s/glow");
    await expect(page.getByRole("button", { name: /^Hair colour/ })).toBeVisible();
    await fits();
    await page.getByRole("button", { name: /^Haircut/ }).click();
    await fits();
    await page.getByRole("button", { name: /^Priya/ }).click();
    await firstDayWithTimes(page);
    await fits();
    await chooseFirstTime(page);
    await fits();
    await page.getByLabel("Your name").fill("Anu Thomas");
    await bookButton(page).click();
    await expect(page.getByRole("heading", { name: "Booked" })).toBeVisible();
    await fits();
  });
});
