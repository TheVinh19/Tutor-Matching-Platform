"use client";
import { useState } from "react";
import { UserRound } from "lucide-react";
import { cn, initials } from "@/lib/utils";

/** A person's picture, or the first letter of their name while there is none or it does not load. Decorative: the name stands next to it. */
export function Avatar({ name, src, className }: { name?: string | null; src?: string | null; className?: string }) {
  const [broken, setBroken] = useState<string | null>(null);
  return (
    <span aria-hidden className={cn("flex size-10 shrink-0 items-center justify-center overflow-hidden rounded-full bg-accent font-bold text-primary", className)}>
      {src && src !== broken ? <img src={src} alt="" className="size-full object-cover" onError={() => setBroken(src)} />
        : name ? initials(name) : <UserRound className="size-1/2" />}
    </span>
  );
}
