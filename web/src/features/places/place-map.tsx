"use client";
import "maplibre-gl/dist/maplibre-gl.css";
import { useEffect, useRef, useState } from "react";
import type { GeoJSONSource, Map as MapView, StyleSpecification } from "maplibre-gl";
import { MapPin } from "lucide-react";
import { BOUNDS, matchPoint, ring, vietnamese, type Point } from "@/features/places/place";
import { cn } from "@/lib/utils";

/** The only place that names the map service: it may stop without notice, then another style goes here. */
const STYLE = "https://tiles.openfreemap.org/styles/liberty";
const CIRCLE = "range";

const circle = (center: Point, km?: number) => ({
  type: "Feature" as const, properties: {},
  geometry: { type: "Polygon" as const, coordinates: km ? [ring(matchPoint(center), km)] : [] },
});

/**
 * A map under a pin that stands still: move the map, by hand or with the arrow keys, + and -. view: where to go; a new object moves the map there.
 * onMove: where the pin is and how close the map is. radiusKm draws how far a tutor travels, from the same point the server measures from.
 */
export function PlaceMap({ view, radiusKm, onMove, onFail, className }: {
  view: { center: Point; zoom: number }; radiusKm?: number; onMove: (center: Point, zoom: number) => void; onFail: () => void; className?: string;
}) {
  const box = useRef<HTMLDivElement>(null);
  const map = useRef<MapView | null>(null);
  const [ready, setReady] = useState(false);
  // What the map calls later must be the newest, without building the map again.
  const now = useRef({ view, radiusKm, onMove, onFail });
  useEffect(() => { now.current = { view, radiusKm, onMove, onFail }; });

  useEffect(() => {
    let gone = false;
    const stop = new AbortController();
    (async () => {
      const [{ Map: View, NavigationControl }, style] = await Promise.all([
        import("maplibre-gl"),
        fetch(STYLE, { signal: stop.signal }).then((r) => { if (!r.ok) throw new Error(`HTTP ${r.status}`); return r.json() as Promise<StyleSpecification>; }),
      ]);
      if (gone || !box.current) return;
      const { center, zoom } = now.current.view;
      const made = new View({
        container: box.current, style: vietnamese(style), center, zoom, minZoom: 9, maxZoom: 19, maxBounds: [...BOUNDS],
        // Zooming never moves the pin.
        scrollZoom: { around: "center" }, touchZoomRotate: { around: "center" }, doubleClickZoom: false, boxZoom: false,
        dragRotate: false, pitchWithRotate: false, touchPitch: false, attributionControl: { compact: true },
        locale: { "Map.Title": "Bản đồ. Dùng phím mũi tên để di chuyển, + và - để phóng to, thu nhỏ", "NavigationControl.ZoomIn": "Phóng to", "NavigationControl.ZoomOut": "Thu nhỏ", "AttributionControl.ToggleAttribution": "Nguồn bản đồ" },
      });
      map.current = made;
      made.touchZoomRotate.disableRotation();
      made.keyboard.disableRotation();
      made.addControl(new NavigationControl({ showCompass: false }), "top-right");
      const pin = () => { const { lat, lng } = made.getCenter(); return { lat, lng }; };
      const draw = () => made.getSource<GeoJSONSource>(CIRCLE)?.setData(circle(pin(), now.current.radiusKm));
      // A blocked tile server never says so: without its tiles there is nothing to pin on.
      const late = setTimeout(() => { if (!gone) now.current.onFail(); }, 15_000);
      made.on("remove", () => clearTimeout(late));
      made.on("load", () => {
        clearTimeout(late);
        const color = getComputedStyle(document.documentElement).getPropertyValue("--primary").trim();
        made.addSource(CIRCLE, { type: "geojson", data: circle(pin(), now.current.radiusKm) });
        made.addLayer({ id: `${CIRCLE}-fill`, type: "fill", source: CIRCLE, paint: { "fill-color": color, "fill-opacity": 0.1 } });
        made.addLayer({ id: `${CIRCLE}-line`, type: "line", source: CIRCLE, paint: { "line-color": color, "line-width": 2 } });
        setReady(true);
        now.current.onMove(pin(), made.getZoom());
      });
      made.on("move", draw);
      made.on("moveend", () => now.current.onMove(pin(), made.getZoom()));
    })().catch((e) => { if (!gone) { console.warn("Map not available", e); now.current.onFail(); } });
    return () => {
      gone = true;
      stop.abort();
      map.current?.remove();
      map.current = null;
    };
  }, []);

  useEffect(() => { map.current?.jumpTo(view); }, [view]);
  useEffect(() => {
    const made = map.current;
    if (!ready || !made) return;
    const { lat, lng } = made.getCenter();
    made.getSource<GeoJSONSource>(CIRCLE)?.setData(circle({ lat, lng }, radiusKm));
  }, [radiusKm, ready]);

  return (
    <div className={cn("relative overflow-hidden rounded-xl bg-muted ring-1 ring-border has-[canvas:focus-visible]:ring-2 has-[canvas:focus-visible]:ring-ring [&_canvas]:outline-none", className)}>
      <div ref={box} className="size-full" />
      {ready ? <MapPin className="pointer-events-none absolute top-1/2 left-1/2 size-9 -translate-x-1/2 -translate-y-full fill-primary text-white" aria-hidden />
        : <p role="status" className="absolute inset-0 grid place-items-center text-sm text-muted-foreground">Đang tải bản đồ…</p>}
    </div>
  );
}
