"use client";
import { useMe } from "@/features/identity/use-me";

/** "Chào Hoa 👋", by the given name, which comes last in a Vietnamese name. */
export function Greeting() {
  const { me } = useMe();
  return <>Chào {me?.fullName?.trim().split(/\s+/).at(-1) ?? "bạn"} 👋</>;
}
