/** The part of a w x h picture to keep for a frame of that ratio (width / height). at: 0 keeps the top or left end, 1 the other. */
export function cropOf(w: number, h: number, ratio: number, at: number) {
  const width = Math.min(w, h * ratio);
  const height = Math.min(h, w / ratio);
  return { x: (w - width) * at, y: (h - height) * at, width, height };
}
