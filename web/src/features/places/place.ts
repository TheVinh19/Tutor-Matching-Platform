/** Pure rules about a place to study or to start from; no map library here, so they can be tested. */
export type Point = { lat: number; lng: number };
/** What the person types about it. The pin is what counts, the words are only shown (MAP03). */
export type Place = Point & { line: string; detail: string; ward: string; province: string };
/** How much of a Place is asked for: only the pin, also the ward and province, or also the street address. */
export type PlaceNeed = "pin" | "area" | "address";

/** West, south, east, north: the mainland and the islands near it. Beyond it the map writes foreign names on our sea and islands. */
export const BOUNDS = [102, 8, 109.6, 23.5] as const;
/** From here on the streets can be told apart, so a pin means something. */
export const PIN_ZOOM = 14;
export const CITIES: { name: string; point: Point }[] = [
  { name: "Hà Nội", point: { lat: 21.0285, lng: 105.8542 } },
  { name: "Đà Nẵng", point: { lat: 16.0678, lng: 108.2208 } },
  { name: "TP. Hồ Chí Minh", point: { lat: 10.7769, lng: 106.7009 } },
];
export const RADIUS = { min: 2, max: 20, start: 5 } as const;

export const inBounds = ({ lat, lng }: Point) => lng >= BOUNDS[0] && lat >= BOUNDS[1] && lng <= BOUNDS[2] && lat <= BOUNDS[3];
/** About 10 cm: more digits only look exact. */
export const tidy = ({ lat, lng }: Point): Point => ({ lat: Number(lat.toFixed(6)), lng: Number(lng.toFixed(6)) });

/** The point the server measures from: a grid of 0.002 degrees, so a tutor's home cannot be worked out (V13__travel_range.sql). */
export const matchPoint = ({ lat, lng }: Point): Point => tidy({ lat: Math.round(lat / 0.002) * 0.002, lng: Math.round(lng / 0.002) * 0.002 });

/** A circle of km around a point as a closed ring of [lng, lat]. */
export function ring({ lat, lng }: Point, km: number, corners = 64): [number, number][] {
  const north = km / 111.195;
  const east = north / Math.cos((lat * Math.PI) / 180);
  return Array.from({ length: corners + 1 }, (_, i) => {
    const turn = ((i % corners) / corners) * 2 * Math.PI;
    return [lng + east * Math.cos(turn), lat + north * Math.sin(turn)];
  });
}

/** The closest zoom at which a circle of km fits in a box of px. 78,271.5 is metres per pixel at zoom 0 on the equator, with tiles of 512. */
export const zoomFor = (km: number, lat: number, px = 300) => Math.log2((78_271.5 * Math.cos((lat * Math.PI) / 180) * px) / (km * 2200));

/**
 * What a move of the map does to the pin. Close enough: the pin is where the map is. Further away it only keeps the point it had, when the map
 * was zoomed around it; dragging that far out says nothing about a street.
 */
export function pinned(center: Point, zoom: number, before: Point | null): Point | null {
  if (!inBounds(center)) return null;
  if (zoom >= PIN_ZOOM) return tidy(center);
  return before && Math.abs(before.lat - center.lat) < 1e-5 && Math.abs(before.lng - center.lng) < 1e-5 ? before : null;
}

export type PlaceErrors = Partial<Record<"point" | "line" | "ward" | "province", string>>;
export function checkPlace(point: Point | null, words: Omit<Place, "lat" | "lng">, need: PlaceNeed): PlaceErrors {
  const errors: PlaceErrors = {};
  if (!point) errors.point = "Ghim vị trí trên bản đồ hoặc dùng vị trí hiện tại";
  if (need === "address" && !words.line.trim()) errors.line = "Nhập số nhà và tên đường";
  if (need !== "pin" && !words.ward.trim()) errors.ward = "Nhập phường hoặc xã";
  if (need !== "pin" && !words.province.trim()) errors.province = "Nhập tỉnh hoặc thành phố";
  return errors;
}

/** With a street address, not only a pin. */
export const whole = (p: Place) => !!(p.line && p.ward && p.province);
/** The place in one line: the street if it has one, else the ward; one that was only pinned has no name. */
export const placeName = (p: Pick<Place, "line" | "ward" | "province">) => [p.line, p.ward, p.province].filter(Boolean).join(", ") || "Vị trí đã ghim trên bản đồ";
/** Straight line, rounded by the server. */
export const fmtKm = (km: number) => (km < 1 ? "Cách dưới 1 km" : `Cách khoảng ${km} km`);
/** The ward and how far it is, for a list. */
export const placeArea = (p: { ward: string; province: string; km: number | null }) => [`${p.ward}, ${p.province}`, p.km !== null && fmtKm(p.km).toLowerCase()].filter(Boolean).join(", ");
/** Where a tutor teaches in person; null for one who only teaches online or has not said. */
export const teachesAt = (t: { teachingMode: string; ward: string | null; province: string | null }) => (t.teachingMode !== "ONLINE" && t.ward ? `${t.ward}, ${t.province}` : null);

/** Why the browser gave no position, by GeolocationPositionError.code. */
export const gpsProblem = (code?: number) => code === 1 ? "Trình duyệt chưa được phép lấy vị trí. Bạn vẫn ghim được trên bản đồ." : "Chưa lấy được vị trí hiện tại. Bạn vẫn ghim được trên bản đồ.";

type Layer = { type?: string; layout?: Record<string, unknown> };
/** The style with Vietnamese names. OpenFreeMap writes the Latin name with the local one under it, which on our sea is English and Chinese. */
export function vietnamese<S extends { layers: unknown[] }>(style: S): S {
  return {
    ...style,
    layers: (style.layers as Layer[]).map((layer) => {
      const text = layer.layout?.["text-field"];
      // Road numbers ("ref") have no language.
      if (!text || !JSON.stringify(text).includes("name")) return layer;
      return { ...layer, layout: { ...layer.layout, "text-field": ["coalesce", ["get", "name:vi"], ["get", "name"]] } };
    }),
  };
}
