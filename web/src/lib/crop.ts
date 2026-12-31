/** Which part of a picture shows in a frame. x, y: 0 keeps the left or top end, 1 the other. zoom: 1 fits the picture as large as it goes. */
export type View = { x: number; y: number; zoom: number };
export const CENTERED: View = { x: 0.5, y: 0.5, zoom: 1 };

/** The part of a w x h picture to keep for a frame of that ratio (width / height). */
export function cropOf(w: number, h: number, ratio: number, { x, y, zoom }: View) {
  const width = Math.min(w, h * ratio) / zoom;
  const height = Math.min(h, w / ratio) / zoom;
  return { x: (w - width) * x, y: (h - height) * y, width, height };
}

/** The view after dragging the picture by dx, dy, in parts of the frame's width and height. It never leaves a gap at an edge. */
export function dragged(w: number, h: number, ratio: number, view: View, dx: number, dy: number): View {
  const cut = cropOf(w, h, ratio, view);
  // Less than half a pixel to spare is rounding, not room to move.
  const to = (at: number, by: number, spare: number) => (spare < 0.5 ? at : Math.min(1, Math.max(0, at - by / spare)));
  return { ...view, x: to(view.x, dx * cut.width, w - cut.width), y: to(view.y, dy * cut.height, h - cut.height) };
}
