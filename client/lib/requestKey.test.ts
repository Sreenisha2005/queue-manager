import { newRequestKey } from "./requestKey";

// The native module isn't there under Jest; Node's own generator stands in.
jest.mock("expo-crypto", () => ({
  getRandomValues: (bytes: Uint8Array) => jest.requireActual("node:crypto").webcrypto.getRandomValues(bytes),
}));

describe("newRequestKey", () => {
  it("is a random version 4 UUID, as the API requires", () => {
    const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
    const keys = Array.from({ length: 50 }, newRequestKey);
    keys.forEach((key) => expect(key).toMatch(uuid));
    expect(new Set(keys).size).toBe(50);
  });
});
