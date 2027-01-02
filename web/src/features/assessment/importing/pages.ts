/** x, y, width, height; each a part of the page, from 0 to 1. */
export type Box = [number, number, number, number];
export type Turns = 0 | 1 | 2 | 3;
/** A page as the tutor put it right: turned clockwise by quarter turns, and then only this part of it. */
export type Shape = { turns: Turns; crop: Box | null };
/** index: of the page in the file. ocr: read the picture even when the file has text. */
export type Page = Shape & { fileId: string; index: number; removed: boolean; ocr: boolean };
export const MAX_PAGES = 30;

export const pageKey = ({ fileId, index }: Pick<Page, "fileId" | "index">) => `${fileId}:${index}`;

const turned = ([x, y, w, h]: Box, turns: number): Box => (turns === 0 ? [x, y, w, h] : turned([1 - y - h, x, h, w], turns - 1));

/** From the page as it was uploaded to the one the tutor sees. */
export function toShown({ turns, crop }: Shape, box: Box): Box {
  const [x, y, w, h] = turned(box, turns);
  return crop ? [(x - crop[0]) / crop[2], (y - crop[1]) / crop[3], w / crop[2], h / crop[3]] : [x, y, w, h];
}

/** And back: what is kept of a place, so that another turn or crop later changes nothing about it. */
export function toOriginal({ turns, crop }: Shape, [x, y, w, h]: Box): Box {
  const box: Box = crop ? [crop[0] + x * crop[2], crop[1] + y * crop[3], w * crop[2], h * crop[3]] : [x, y, w, h];
  const [left, top, width, height] = turned(box, (4 - turns) % 4), at = (v: number) => Math.min(1, Math.max(0, v));
  return [at(left), at(top), at(left + width) - at(left), at(top + height) - at(top)];
}

export function moved<T>(all: T[], i: number, by: 1 | -1): T[] {
  return all[i + by] === undefined ? all : all.with(i, all[i + by]).with(i + by, all[i]);
}
