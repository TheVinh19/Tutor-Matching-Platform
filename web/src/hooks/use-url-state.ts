"use client";
import { useSearchParams } from "next/navigation";
import { withParam } from "@/lib/url-state";

/**
 * One filter kept in the address, so a reload, the back button and a sent link show the same list. ok: an unknown value counts as the default.
 * push: the back button undoes it, for opening something rather than filtering. Never for what people type: it may hold a name.
 */
export function useUrlState<T extends string>(key: string, fallback: T, ok: (value: string) => boolean, push = false): [T, (value: T) => void] {
  const found = useSearchParams().get(key);
  const set = (value: T) => {
    const url = window.location.pathname + withParam(window.location.search, key, value, fallback);
    if (push) window.history.pushState(null, "", url);
    else window.history.replaceState(null, "", url);
  };
  return [found !== null && ok(found) ? (found as T) : fallback, set];
}
