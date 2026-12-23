import { useEffect, useEffectEvent, useState } from "react";

type Loaded<T> = { data?: T; error?: unknown };

/**
 * Loads something each time `key` changes; null loads nothing. An answer only counts for the key it
 * was asked for, so a slow answer for Monday never shows under Tuesday.
 */
export function useLoaded<T>(key: string | null, load: () => Promise<T>): Loaded<T> {
  const [answer, setAnswer] = useState<{ key: string } & Loaded<T>>();
  const start = useEffectEvent(load);

  useEffect(() => {
    if (key === null) return;
    let left = false;
    start().then(
      (data) => !left && setAnswer({ key, data }),
      (error: unknown) => !left && setAnswer({ key, error }),
    );
    return () => {
      left = true;
    };
  }, [key]);

  return answer?.key === key ? { data: answer?.data, error: answer?.error } : {};
}
