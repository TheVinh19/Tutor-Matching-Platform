"use client";
import { useEffect, useSyncExternalStore } from "react";
import { api, ApiError } from "@/lib/api";
import type { Catalog, SubjectLevel } from "@/types/api";

type State = { data: Catalog | null; error: ApiError | null; loading: boolean };
const NOTHING: State = { data: null, error: null, loading: true };

// One copy for the whole page: a list asks from every card. It changes only with a migration, so it is never asked for again on its own.
let state = NOTHING;
let asked = false;
const listeners = new Set<() => void>();
const set = (next: State) => { state = next; listeners.forEach((l) => l()); };
const subscribe = (listener: () => void) => { listeners.add(listener); return () => { listeners.delete(listener); }; };

async function reload() {
  asked = true;
  set({ ...state, loading: true });
  try {
    set({ data: await api<Catalog>("/v1/tutors/catalog"), error: null, loading: false });
  } catch (e) {
    asked = false; // the next page tries again
    set({ ...state, error: e instanceof ApiError ? e : new ApiError(0, "UNKNOWN", "Có lỗi xảy ra"), loading: false });
  }
}

/** Catalog + code-to-name helpers; falls back to the code while loading. */
export function useCatalog() {
  useEffect(() => { if (!asked) void reload(); }, []);
  const { data, error, loading } = useSyncExternalStore(subscribe, () => state, () => NOTHING);
  const find = (list: { code: string; name: string }[] | undefined, code: string) => list?.find((x) => x.code === code)?.name ?? code;
  return {
    catalog: data,
    error, loading, reload,
    subject: (code: string) => find(data?.subjects, code),
    level: (code: string) => find(data?.levels, code),
    area: (code: string) => {
      const a = data?.areas.find((x) => x.code === code);
      return a ? `${a.name}, ${a.province}` : code;
    },
    /** "THCS, THPT", lowest level first. */
    levels: (codes: string[]) => (data ? data.levels.map((l) => l.code).filter((c) => codes.includes(c)) : codes).map((c) => find(data?.levels, c)).join(", "),
    subjectLevel(s: SubjectLevel) {
      return `${find(data?.subjects, s.subjectCode)} ${find(data?.levels, s.levelCode)}`;
    },
  };
}
