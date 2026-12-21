import { Platform } from "react-native";

import { ApiError, createBooking, getSalon, getSlots, setAppToken } from "./api";

const realOs = Platform.OS;
const fetchMock = jest.fn();

function answer(status: number, body: unknown) {
  return { ok: status < 400, status, json: async () => body };
}

function sent() {
  const [url, options] = fetchMock.mock.calls[0];
  return { url, ...options };
}

beforeEach(() => {
  fetchMock.mockReset().mockResolvedValue(answer(200, {}));
  globalThis.fetch = fetchMock;
});

afterEach(() => {
  Platform.OS = realOs;
  setAppToken(null);
  Reflect.deleteProperty(globalThis, "document");
});

const input = { serviceId: "s1", staffId: "p1", start: "2027-01-11T09:30:00Z", name: "Zoë 🌸" };

describe("requests", () => {
  it("reads a salon by its slug", async () => {
    fetchMock.mockResolvedValue(answer(200, { name: "Glow Salon" }));

    expect(await getSalon("glow")).toEqual({ name: "Glow Salon" });
    expect(sent().url).toBe("http://localhost:8080/api/public/salons/glow");
  });

  it("can't be steered to another address by a strange slug", async () => {
    await getSalon("../../owner?x=1");
    expect(sent().url).toBe("http://localhost:8080/api/public/salons/..%2F..%2Fowner%3Fx%3D1");
  });

  it("asks for a day's free times, and leaves the stylist out for anyone", async () => {
    fetchMock.mockResolvedValue(answer(200, { slots: [{ start: "2027-01-11T09:30:00Z" }] }));

    const slots = await getSlots("glow", { serviceId: "s1", day: "2027-01-11" });
    await getSlots("glow", { serviceId: "s1", staffId: "p1", day: "2027-01-11" });

    expect(slots).toEqual([{ start: "2027-01-11T09:30:00Z" }]);
    expect(fetchMock.mock.calls.map(([url]) => url.split("?")[1])).toEqual([
      "serviceId=s1&day=2027-01-11",
      "serviceId=s1&day=2027-01-11&staffId=p1",
    ]);
  });

  it("sends a booking with its key, and personal details only in the body", async () => {
    await createBooking("glow", input, "key-1");

    const request = sent();
    expect(request.method).toBe("POST");
    expect(request.url).toBe("http://localhost:8080/api/public/salons/glow/appointments");
    expect(request.headers["Idempotency-Key"]).toBe("key-1");
    expect(JSON.parse(request.body)).toEqual(input);
  });
});

describe("who is asking", () => {
  it("is an app with its token on phones, without cookies", async () => {
    Platform.OS = "android";
    setAppToken("token-1");
    await createBooking("glow", input, "key-1");

    expect(sent().headers).toMatchObject({ "X-Queue-Client": "app", "X-Auth-Token": "token-1" });
    expect(sent().credentials).toBe("omit");
  });

  it("is a browser with cookies and the CSRF header on the web", async () => {
    Platform.OS = "web";
    Object.assign(globalThis, { document: { cookie: "other=1; XSRF-TOKEN=abc%3D; last=2" } });
    await createBooking("glow", input, "key-1");

    expect(sent().credentials).toBe("include");
    expect(sent().headers["X-XSRF-TOKEN"]).toBe("abc=");
    expect(sent().headers["X-Queue-Client"]).toBeUndefined();
  });
});

describe("errors", () => {
  it("carry the API's code and field messages", async () => {
    fetchMock.mockResolvedValue(
      answer(400, { code: "INVALID_INPUT", detail: "Some details", fields: { name: "Please enter a name" } }),
    );

    const error = await createBooking("glow", input, "key-1").catch((e) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ code: "INVALID_INPUT", fields: { name: "Please enter a name" } });
  });

  it("are INTERNAL when the answer isn't one of ours", async () => {
    fetchMock.mockResolvedValue({
      ok: false,
      status: 502,
      json: async () => {
        throw new SyntaxError("<html>");
      },
    });
    await expect(getSalon("glow")).rejects.toMatchObject({ code: "INTERNAL" });
  });

  it("are NETWORK when the server can't be reached", async () => {
    fetchMock.mockRejectedValue(new TypeError("Failed to fetch"));
    await expect(getSalon("glow")).rejects.toMatchObject({ code: "NETWORK" });
  });

  it("are NETWORK when no answer comes", async () => {
    jest.useFakeTimers();
    fetchMock.mockImplementation(
      (_url, { signal }) =>
        new Promise((_resolve, reject) => signal.addEventListener("abort", () => reject(new Error("aborted")))),
    );
    const failed = expect(getSalon("glow")).rejects.toMatchObject({ code: "NETWORK" });
    await jest.advanceTimersByTimeAsync(20_000);
    await failed;
    jest.useRealTimers();
  });
});
