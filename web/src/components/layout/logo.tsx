import Link from "next/link";
import { GraduationCap } from "lucide-react";
import { cn } from "@/lib/utils";

export function Logo({ inverse }: { inverse?: boolean }) {
  return (
    <Link href="/" className={cn("flex items-center gap-2 text-lg font-extrabold", inverse ? "text-white" : "text-heading")}>
      <span className="flex size-8 shrink-0 items-center justify-center rounded-lg bg-primary text-white"><GraduationCap className="size-5" aria-hidden /></span>
      Lumi
    </Link>
  );
}
