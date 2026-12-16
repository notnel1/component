import { useCallback, useEffect, useState } from "react";
import { useSearchParams } from "react-router";

/**
 * Keeps filters, sort, paging and tabs in the URL so every view can be bookmarked or shared.
 */
export function useSearchState() {
  const [params, setParams] = useSearchParams();

  const get = useCallback((key: string, fallback = "") => params.get(key) ?? fallback, [params]);
  const getAll = useCallback((key: string) => params.getAll(key), [params]);

  const set = useCallback(
    (changes: Record<string, string | string[] | null | undefined>, resetPage = true) => {
      setParams(
        (current) => {
          const next = new URLSearchParams(current);
          for (const [key, value] of Object.entries(changes)) {
            next.delete(key);
            if (Array.isArray(value)) value.forEach((v) => next.append(key, v));
            else if (value !== null && value !== undefined && value !== "") next.set(key, value);
          }
          if (resetPage && !("page" in changes)) next.delete("page");
          return next;
        },
        { replace: true },
      );
    },
    [setParams],
  );

  return { params, get, getAll, set };
}

/** Returns value only after it has stopped changing for `delay` ms (used for search-as-you-type). */
export function useDebounced<T>(value: T, delay: number): T {
  const [debounced, setDebounced] = useState(value);
  useEffect(() => {
    const timer = setTimeout(() => setDebounced(value), delay);
    return () => clearTimeout(timer);
  }, [value, delay]);
  return debounced;
}
