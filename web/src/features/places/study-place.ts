import { useSyncExternalStore } from "react";
import type { Place } from "./place";
import { STUDY_PLACE } from "../../lib/keep.ts";

/**
 * Where the learner wants to study in person, while they look for a tutor. For this tab only and never in the URL: that ends up in logs, in
 * the history and in links people share. Signing out removes it (forget in keep.ts), and so does signing in as someone else.
 */
type Kept = { owner: string | null; place: Place };
const listeners = new Set<() => void>();
const subscribe = (listener: () => void) => { listeners.add(listener); return () => { listeners.delete(listener); }; };

// The text and what it says, so that the same place stays the same object.
let read: { text: string | null; kept: Kept | null } = { text: null, kept: null };
let owner: string | null = null;

function current(): Kept | null {
  try {
    const text = sessionStorage.getItem(STUDY_PLACE);
    if (text !== read.text) {
      const kept = JSON.parse(text ?? "null") as Kept | null;
      read = { text, kept: typeof kept?.place?.lat === "number" && typeof kept.place.lng === "number" ? kept : null };
    }
  } catch { /* a browser that stores nothing: what was chosen lasts until the page is left */ }
  return read.kept;
}

export function setStudyPlace(place: Place | null) {
  const kept = place && { owner, place };
  const text = kept && JSON.stringify(kept);
  try {
    if (text) sessionStorage.setItem(STUDY_PLACE, text);
    else sessionStorage.removeItem(STUDY_PLACE);
    read = { text, kept };
  } catch {
    read = { text: null, kept };
  }
  listeners.forEach((l) => l());
}

/** This account is signed in here now, or nobody (null), also when they signed out in another tab. What a guest chose becomes theirs, what someone else chose is dropped. */
export function claimStudyPlace(accountId: string | null) {
  owner = accountId;
  const kept = current();
  if (kept && kept.owner !== accountId) setStudyPlace(kept.owner === null ? kept.place : null);
}

export const useStudyPlace = (): Place | null => useSyncExternalStore(subscribe, () => current()?.place ?? null, () => null);
