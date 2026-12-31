"use client";
import { useState } from "react";
import { UserRound } from "lucide-react";
import { cn, initials } from "@/lib/utils";

// Static class names: Tailwind cannot see classes built at runtime.
const GROUND = ["bg-avatar-1", "bg-avatar-2", "bg-avatar-3", "bg-avatar-4"];
/** The same name always gets the same color. */
const ground = (name: string) => GROUND[[...name].reduce((sum, c) => sum + c.charCodeAt(0), 0) % GROUND.length];

/** A person's picture, or the first letter of their name while there is none or it does not load. Decorative: the name stands next to it. */
export function Avatar({ name, src, className }: { name?: string | null; src?: string | null; className?: string }) {
  const [broken, setBroken] = useState<string | null>(null);
  return (
    <span aria-hidden className={cn("flex size-10 shrink-0 items-center justify-center overflow-hidden rounded-full font-bold text-navy", ground(name ?? ""), className)}>
      {src && src !== broken ? <img src={src} alt="" loading="lazy" className="size-full object-cover" onError={() => setBroken(src)} />
        : name ? initials(name) : <UserRound className="size-1/2" />}
    </span>
  );
}
