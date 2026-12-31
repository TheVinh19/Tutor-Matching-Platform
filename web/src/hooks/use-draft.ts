"use client";
import { useState } from "react";
import { rebase } from "@/lib/rebase";

/** The state of a form over saved content that may be loaded again while someone types: see rebase. */
export function useDraft<T extends object>(saved: T) {
  const [form, setForm] = useState(saved);
  const [base, setBase] = useState(saved);
  if (JSON.stringify(base) !== JSON.stringify(saved)) {
    setBase(saved);
    setForm(rebase(form, base, saved));
  }
  return [form, setForm] as const;
}
