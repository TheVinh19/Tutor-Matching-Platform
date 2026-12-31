import { cn } from "@/lib/utils";
import type { CoverPreset } from "@/types/api";

/** A ready-made cover: two colors with drawings from a maths notebook on them, wide enough for the whole band. */
const draw = (from: string, to: string, line: string, spot: string) => `url("data:image/svg+xml,${encodeURIComponent(
  `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1600 400" preserveAspectRatio="xMidYMid slice"><defs><linearGradient id="g" x2="1" y2="1"><stop stop-color="${from}"/><stop offset="1" stop-color="${to}"/></linearGradient><pattern id="d" width="40" height="40" patternUnits="userSpaceOnUse"><path d="M40 0H0V40" fill="none" stroke="${line}" stroke-opacity=".13"/></pattern></defs><path fill="url(#g)" d="M0 0h1600v400H0z"/><path fill="url(#d)" d="M0 0h1600v400H0z"/>`
  + `<g fill="none" stroke="${line}" stroke-width="3" stroke-opacity=".5" stroke-linecap="round" stroke-linejoin="round"><path d="M520 330C600-40 700-40 780 330M480 260h350M650 350V40"/><path d="M930 270a130 130 0 0 1 260 0zM1060 270v-40M984 214l20 18M1136 214l-20 18"/><path d="M1310 170c40-26 80-26 110 0c30-26 70-26 110 0v150c-40-26-80-26-110 0c-30-26-70-26-110 0zM1420 170v150M1334 206c20-9 40-9 62 0M1334 242c20-9 40-9 62 0M1444 206c20-9 40-9 62 0"/><path d="M250 90l150 170H250z M250 235h25v25"/></g>`
  + `<g fill="${spot}"><circle cx="650" cy="52" r="9"/><circle cx="1060" cy="270" r="9"/><circle cx="250" cy="90" r="9"/></g></svg>`)}")`;

export const COVERS: Record<CoverPreset, [label: string, image: string]> = {
  "cover-1": ["Cam", draw("#FFD9BF", "#FEF0DC", "#C2410C", "#C2410C")],
  "cover-2": ["Xanh ngọc", draw("#CDEBEE", "#E6F0FA", "#0E7490", "#F7C32E")],
  "cover-3": ["Tím", draw("#E0D9F8", "#F1EEFB", "#6D4BC4", "#F7C32E")],
  "cover-4": ["Xanh đậm", draw("#1D3B53", "#2C6187", "#FFFFFF", "#F7C32E")],
};

/** What a tutor who chose none has, on their own page and on the public one. */
export const TUTOR_COVER: CoverPreset = "cover-4";

/** The band above a profile: 4:1, but never lower than 120px, so a phone cuts off its two ends. An uploaded picture (src) comes before a ready-made one. children: a button to change it. */
export function ProfileCover({ src, preset, children, className }: { src: string | null; preset: CoverPreset; children?: React.ReactNode; className?: string }) {
  return (
    <div className={cn("relative aspect-4/1 min-h-30 w-full bg-cover bg-center", className)} style={{ backgroundImage: src ? `url("${src}")` : COVERS[preset][1] }}>
      {children && <div className="absolute top-3 right-3 md:top-5 md:right-5">{children}</div>}
    </div>
  );
}
