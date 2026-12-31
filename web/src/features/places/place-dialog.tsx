"use client";
import { useCallback, useEffect, useId, useRef, useState } from "react";
import { LocateFixed } from "lucide-react";
import { ErrorBox, useAction } from "@/components/common";
import { GuardedModal, useUnsaved } from "@/components/edit-dialog";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { PlaceMap } from "@/features/places/place-map";
import { checkPlace, CITIES, gpsProblem, inBounds, pinned, RADIUS, tidy, zoomFor, type Place, type PlaceErrors, type PlaceNeed, type Point } from "@/features/places/place";

type Props = {
  need: PlaceNeed; start: Place | null; submit?: string;
  /** With a radius: the dialog also asks how far a tutor travels. */
  radiusKm?: number;
  /** Throws when it fails; the dialog then stays open and says why. */
  onPick: (place: Place, radiusKm: number) => unknown;
  /** What stands above the map, such as saved addresses. */
  children?: React.ReactNode;
};

/** Choose a place: pin it on the map or use the current position, and type the address. Works without the map when that cannot be loaded. */
export function PlaceDialog({ title, open, onClose, ...rest }: Props & { title: string; open: boolean; onClose: () => void }) {
  return (
    <GuardedModal title={title} open={open} onClose={onClose} wide full>
      {(setDirty) => <PlaceForm {...rest} setDirty={setDirty} onClose={onClose} />}
    </GuardedModal>
  );
}

const NO_WORDS = { line: "", detail: "", ward: "", province: "" };
const FAR = { center: CITIES[2].point, zoom: 11 };

function PlaceForm({ need, start, submit = "Chọn vị trí này", radiusKm, onPick, children, setDirty, onClose }: Props & { setDirty: (dirty: boolean) => void; onClose: () => void }) {
  const form = useRef<HTMLFormElement>(null);
  const [point, setPoint] = useState<Point | null>(start && tidy(start));
  const [words, setWords] = useState(start ? { line: start.line, detail: start.detail, ward: start.ward, province: start.province } : NO_WORDS);
  const [radius, setRadius] = useState(radiusKm ?? RADIUS.start);
  const [view, setView] = useState(() => (start ? { center: tidy(start), zoom: radiusKm ? zoomFor(radiusKm, start.lat) : 16 } : FAR));
  const [failed, setFailed] = useState(false);
  const [locating, setLocating] = useState(false);
  const [gps, setGps] = useState<string | null>(null);
  const [errors, setErrors] = useState<PlaceErrors>({});
  const { pending, error, run } = useAction();

  const moved = !!point && (!start || Math.abs(point.lat - start.lat) > 1e-5 || Math.abs(point.lng - start.lng) > 1e-5);
  const typed = JSON.stringify(words) !== JSON.stringify(start ? { line: start.line, detail: start.detail, ward: start.ward, province: start.province } : NO_WORDS);
  useUnsaved(setDirty, moved || typed || (radiusKm !== undefined && radius !== radiusKm));
  useEffect(() => { form.current?.querySelector<HTMLElement>("[aria-invalid=true]")?.focus(); }, [errors]);

  const fail = useCallback(() => setFailed(true), []);
  const middle = useRef(view.center);
  const move = useCallback((center: Point, zoom: number) => {
    middle.current = center;
    setPoint((before) => pinned(center, zoom, before));
  }, []);
  const locate = () => {
    if (!("geolocation" in navigator)) return setGps(gpsProblem());
    setLocating(true);
    setGps(null);
    navigator.geolocation.getCurrentPosition(({ coords }) => {
      setLocating(false);
      const here = tidy({ lat: coords.latitude, lng: coords.longitude });
      if (!inBounds(here)) return setGps("Vị trí hiện tại nằm ngoài khu vực Lumi hỗ trợ.");
      setPoint(here);
      setView({ center: here, zoom: 16 });
      setGps(failed ? "Đã lấy vị trí hiện tại." : "Đã tới vị trí hiện tại. Kéo bản đồ nếu ghim chưa đúng chỗ.");
    }, (e) => { setLocating(false); setGps(gpsProblem(e.code)); }, { enableHighAccuracy: true, timeout: 10_000 });
  };
  const send = async () => {
    const wrong = checkPlace(point, words, need);
    setErrors(wrong);
    if (!point || Object.keys(wrong).length > 0) return;
    // The words are not on screen then, so they may not go with another point.
    const { line, detail, ward, province } = need === "pin" && moved ? NO_WORDS : words;
    if (await run(async () => onPick({ ...point, line: line.trim(), detail: detail.trim(), ward: ward.trim(), province: province.trim() }, radius))) {
      setDirty(false);
      onClose();
    }
  };
  const field = (name: keyof typeof NO_WORDS) => ({ name, value: words[name], error: name === "detail" ? undefined : errors[name], onChange: (value: string) => setWords((w) => ({ ...w, [name]: value })) });

  return (
    // Inside another form this one is a portal: its submit must not reach the outer form.
    <form ref={form} noValidate className="grid gap-4 text-sm" onSubmit={(e) => { e.preventDefault(); e.stopPropagation(); void send(); }}>
      {children}
      <div className="flex flex-wrap gap-2">
        <Button variant="outline" size="sm" disabled={locating} onClick={locate}><LocateFixed aria-hidden />{locating ? "Đang lấy vị trí…" : "Vị trí hiện tại"}</Button>
        {!failed && CITIES.map(({ name, point: center }) => (
          <Button key={name} variant="ghost" size="sm" onClick={() => {
            setView({ center, zoom: 12 });
            if (need !== "pin") setWords((w) => (w.province ? w : { ...w, province: name }));
          }}>{name}</Button>
        ))}
      </div>
      {gps && <p role="status" className="text-muted-foreground">{gps}</p>}
      {failed ? (
        <p role="status" className="rounded-lg bg-warning-soft px-3 py-2 text-warning">
          Không tải được bản đồ. Bạn vẫn dùng được vị trí hiện tại. {point ? "Đã có vị trí." : "Chưa có vị trí."}
        </p>
      ) : <PlaceMap view={view} radiusKm={radiusKm === undefined ? undefined : radius} onMove={move} onFail={fail} className="h-72 sm:h-80" />}
      {!failed && (
        <div className="flex flex-wrap items-center justify-between gap-2 text-muted-foreground">
          <p aria-live="polite">{point ? "Đã ghim. Kéo bản đồ nếu ghim chưa đúng chỗ." : "Kéo bản đồ tới gần chỗ của bạn, rồi phóng to để ghim."}</p>
          {!point && <Button size="sm" variant="outline" className="text-heading" onClick={() => setView({ center: middle.current, zoom: 16 })}>Phóng to để ghim</Button>}
        </div>
      )}
      {errors.point && !point && <p role="alert" className="text-destructive">{errors.point}</p>}
      {radiusKm !== undefined && (
        <RadiusField value={radius} onChange={(km) => {
          setRadius(km);
          if (point) setView({ center: point, zoom: zoomFor(km, point.lat) });
        }} />
      )}
      {need !== "pin" && (
        <div className="grid gap-4 sm:grid-cols-2">
          {need === "address" && <Words {...field("line")} label="Số nhà, tên đường" max={200} autoComplete="address-line1" className="sm:col-span-2" />}
          {need === "address" && <Words {...field("detail")} label="Tầng, căn hộ, chỉ đường" optional max={300} className="sm:col-span-2" />}
          <Words {...field("ward")} label="Phường, xã" max={100} />
          <Words {...field("province")} label="Tỉnh, thành phố" max={100} />
        </div>
      )}
      <ErrorBox error={error} />
      <div className="sticky -bottom-1 -mb-1 flex justify-end gap-2 border-t bg-white pt-3 pb-1">
        <Button type="submit" disabled={pending}>{pending ? "Đang lưu…" : submit}</Button>
      </div>
    </form>
  );
}

function Words({ name, label, value, error, optional, max, autoComplete, className, onChange }: {
  name: string; label: string; value: string; error?: string; optional?: boolean; max: number; autoComplete?: string; className?: string; onChange: (value: string) => void;
}) {
  const id = useId();
  return (
    <div className={className}>
      <label htmlFor={id} className="mb-1.5 block font-medium">
        {label} {optional ? <span className="font-normal text-muted-foreground">(tùy chọn)</span> : <span aria-hidden className="text-destructive">*</span>}
      </label>
      <Input id={id} name={name} value={value} maxLength={max} autoComplete={autoComplete ?? "off"} required={!optional} aria-invalid={!!error} aria-describedby={error && `${id}-error`} onChange={(e) => onChange(e.target.value)} />
      {error && <p id={`${id}-error`} className="mt-1 text-destructive">{error}</p>}
    </div>
  );
}

/** A slider and a number box for the same radius. The box may hold anything while it is typed in; leaving it brings the value back in range. */
function RadiusField({ value, onChange }: { value: number; onChange: (km: number) => void }) {
  const id = useId();
  const [text, setText] = useState<string | null>(null);
  const choose = (raw: string) => {
    const km = Math.round(Number(raw));
    if (raw && km >= RADIUS.min && km <= RADIUS.max) onChange(km);
  };
  return (
    <div className="grid gap-1.5">
      <label htmlFor={id} className="font-medium">Nhận dạy trong bán kính</label>
      <div className="flex items-center gap-3">
        <input type="range" aria-label="Kéo để chọn bán kính" min={RADIUS.min} max={RADIUS.max} step={1} value={value} onChange={(e) => { setText(null); onChange(Number(e.target.value)); }} className="h-9 min-w-0 flex-1 accent-primary" />
        <Input id={id} type="number" inputMode="numeric" min={RADIUS.min} max={RADIUS.max} step={1} value={text ?? String(value)} className="w-20 shrink-0"
          onChange={(e) => { setText(e.target.value); choose(e.target.value); }} onBlur={() => setText(null)} />
        <span>km</span>
      </div>
      <p className="text-xs text-muted-foreground">Từ {RADIUS.min} đến {RADIUS.max} km, tính theo đường thẳng. Đường đi thật thường dài hơn.</p>
    </div>
  );
}
