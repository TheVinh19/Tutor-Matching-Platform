"use client";
import { useEffect, useSyncExternalStore } from "react";
import { api, ApiError } from "@/lib/api";
import type { Me } from "@/types/api";

type State = { me: Me | null; error: ApiError | null };
const NOTHING: State = { me: null, error: null };

// One copy for the whole page: the menu, the greeting and the profile show the same name, also right after it changes.
// Signing in or out loads a new page. When another tab does it, the next request from here loads this page again (see setPageAccount).
let state = NOTHING;
let asked = false;
const listeners = new Set<() => void>();

export async function reloadMe() {
  asked = true;
  try {
    const me = await api<Me>("/v1/identity/me");
    // A tutor's name and picture belong to the reviewed profile. Without them the menu falls back to the email.
    const card = me.role === "TUTOR" ? await api<Pick<Me, "fullName" | "avatarId">>("/v1/tutors/me/card").catch(() => ({ fullName: null, avatarId: null })) : null;
    state = { me: { ...me, ...card }, error: null };
  } catch (e) {
    state = { ...state, error: e instanceof ApiError ? e : new ApiError(0, "UNKNOWN", "Có lỗi xảy ra") };
  }
  listeners.forEach((l) => l());
}

const subscribe = (listener: () => void) => { listeners.add(listener); return () => { listeners.delete(listener); }; };

/** The signed-in account. Only where someone is signed in: for a guest the request would lead to the login page. */
export function useMe(): State {
  useEffect(() => { if (!asked) void reloadMe(); }, []);
  return useSyncExternalStore(subscribe, () => state, () => NOTHING);
}

/** The same without asking the server: null for a guest, and until something else on the page has asked. */
export const useKnownMe = (): Me | null => useSyncExternalStore(subscribe, () => state, () => NOTHING).me;

/** The id changes with the picture, so the browser never shows an old one. */
export const avatarOf = (me: Me | null) => (!me?.avatarId ? null : me.role === "TUTOR" ? `/bff/v1/tutors/photos/${me.avatarId}` : `/bff/v1/identity/me/photos/avatar?v=${me.avatarId}`);
export const coverOf = (me: Me | null) => (me?.coverId ? `/bff/v1/identity/me/photos/cover?v=${me.coverId}` : null);
