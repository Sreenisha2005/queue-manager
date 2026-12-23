import { Platform } from "react-native";

/**
 * The backend's address. Set EXPO_PUBLIC_API_URL when building; it is public, so never a secret.
 * Without it, development uses this computer, and a built page calls the site it is served from.
 */
const BASE = process.env.EXPO_PUBLIC_API_URL ?? (__DEV__ ? "http://localhost:8080" : "");

const TIMEOUT_MS = 20_000;

export type Stylist = { id: string; name: string };

export type Service = {
  id: string;
  name: string;
  durationMinutes: number;
  priceMinor: number;
  staff: Stylist[];
};

export type Salon = {
  slug: string;
  name: string;
  timeZone: string;
  currency: string;
  services: Service[];
};

export type Slot = { start: string };

export type BookingInput = {
  serviceId: string;
  /** Left out for "anyone". */
  staffId?: string;
  start: string;
  name: string;
  email?: string;
  phone?: string;
};

export type Booking = {
  id: string;
  serviceName: string;
  staffName: string;
  start: string;
  end: string;
  priceMinor: number;
  currency: string;
};

/**
 * A refused or failed request. `code` is the API's error code (SLOT_TAKEN, RATE_LIMITED...), or
 * NETWORK when no answer came, in which case the request may still have gone through.
 */
export class ApiError extends Error {
  constructor(
    readonly code: string,
    readonly fields?: Record<string, string>,
  ) {
    super(code);
    this.name = "ApiError";
  }
}

let appToken: string | null = null;

/** The sign-in token that phone apps send. Browsers use a cookie instead. */
export function setAppToken(token: string | null) {
  appToken = token;
}

export function getSalon(slug: string): Promise<Salon> {
  return request(salonPath(slug));
}

export async function getSlots(
  slug: string,
  { serviceId, staffId, day }: { serviceId: string; staffId?: string; day: string },
): Promise<Slot[]> {
  const query = new URLSearchParams({ serviceId, day, ...(staffId && { staffId }) });
  const { slots } = await request<{ slots: Slot[] }>(`${salonPath(slug)}/slots?${query}`);
  return slots;
}

/** Sending the same input with the same key again returns the first booking, never a second one. */
export function createBooking(slug: string, input: BookingInput, idempotencyKey: string): Promise<Booking> {
  return request(`${salonPath(slug)}/appointments`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "Idempotency-Key": idempotencyKey },
    body: JSON.stringify(input),
  });
}

function salonPath(slug: string) {
  return `/api/public/salons/${encodeURIComponent(slug)}`;
}

type Options = { method?: string; headers?: Record<string, string>; body?: string };

async function request<T>(path: string, options: Options = {}): Promise<T> {
  const timeout = new AbortController();
  const timer = setTimeout(() => timeout.abort(), TIMEOUT_MS);
  try {
    let response: Response;
    let body: unknown;
    try {
      response = await fetch(BASE + path, {
        ...options,
        credentials: Platform.OS === "web" ? "include" : "omit",
        headers: { Accept: "application/json", ...options.headers, ...clientHeaders() },
        signal: timeout.signal,
      });
      body = await response.json().catch((error: unknown) => {
        // Not JSON is an answer we can't use; anything else means the connection broke midway.
        if (error instanceof SyntaxError) return null;
        throw error;
      });
    } catch {
      throw new ApiError("NETWORK");
    }
    if (response.ok && body !== null) return body as T;
    const problem = (body ?? {}) as { code?: string; fields?: Record<string, string> };
    throw new ApiError(problem.code ?? "INTERNAL", problem.fields);
  } finally {
    clearTimeout(timer);
  }
}

function clientHeaders(): Record<string, string> {
  if (Platform.OS !== "web") {
    return { "X-Queue-Client": "app", ...(appToken && { "X-Auth-Token": appToken }) };
  }
  const csrf = document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]*)/)?.[1];
  return csrf ? { "X-XSRF-TOKEN": decodeURIComponent(csrf) } : {};
}
