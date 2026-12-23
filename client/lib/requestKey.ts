import { getRandomValues } from "expo-crypto";

/**
 * The Idempotency-Key for one booking: a random (version 4) UUID.
 *
 * Not randomUUID(), which browsers only offer on HTTPS and localhost: opening the page on a phone
 * over the home network would fail.
 */
export function newRequestKey(): string {
  const bytes = getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("");
  return [hex.slice(0, 8), hex.slice(8, 12), hex.slice(12, 16), hex.slice(16, 20), hex.slice(20)].join("-");
}
