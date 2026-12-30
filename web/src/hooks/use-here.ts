"use client";
import { usePathname, useSearchParams } from "next/navigation";

/** This page with its filters, to come back to after signing in. null on the front page: from there people go to their own area. */
export function useHere(): string | null {
  const pathname = usePathname();
  const params = useSearchParams();
  return pathname === "/" ? null : params.size ? `${pathname}?${params}` : pathname;
}
