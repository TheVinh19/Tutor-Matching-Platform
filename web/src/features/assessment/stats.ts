import type { StatCount } from "@/types/api";

/** From how many answers on a rate says something about a question. */
export const ENOUGH = 5;

/** In whole percent, or null where nothing is marked yet. */
export const rate = (part: number, of: number) => (of === 0 ? null : Math.round((part / of) * 100));
export const rateText = (part: number, of: number) => (of === 0 ? "Chưa có" : `${rate(part, of)}% (${part}/${of})`);

/** "Sai 2 · Bỏ trống 1", without what there is none of. Waiting ones are not among the answers the rate is of. */
export function others(c: StatCount) {
  return [[c.partial, "Đúng một phần"], [c.wrong, "Sai"], [c.blank, "Bỏ trống"], [c.waiting, "Chờ chấm"]].filter(([n]) => n).map(([n, name]) => `${name} ${n}`).join(" · ");
}

/** "45 giây", "2 phút", "2 phút 5 giây". */
export function spent(seconds: number) {
  const minutes = Math.floor(seconds / 60), rest = seconds % 60;
  return [minutes && `${minutes} phút`, (rest || !minutes) && `${rest} giây`].filter(Boolean).join(" ");
}
