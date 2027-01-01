"use client";
import { useState } from "react";
import { useKnownMe } from "@/features/identity/use-me";
import { keepText, keptText, searchKey } from "@/lib/keep";

/** What was typed in the search box of a list, kept for this tab and account until signing out. It may hold a name, so it is never in the address. */
export function useKeptText(list: string): [string, (text: string) => void] {
  const me = useKnownMe();
  const [typed, setTyped] = useState<string | null>(null);
  const key = me && searchKey(me.accountId, list);
  return [typed ?? (key ? keptText(key) : ""), (text) => { setTyped(text); if (key) keepText(key, text); }];
}
