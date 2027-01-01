import { useState } from "react";
import { MapPin } from "lucide-react";
import { NativeSelect } from "@/components/common";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { LANGUAGE_LABEL, MODE_LABEL } from "@/config/labels";
import { PlaceDialog } from "@/features/places/place-dialog";
import { RADIUS } from "@/features/places/place";
import type { Language, Mode, TravelRange } from "@/types/api";

export function ModeSelect({ value, onChange }: { value: Mode; onChange: (mode: Mode) => void }) {
  return (
    <NativeSelect value={value} onChange={(e) => onChange(e.target.value as Mode)}>
      {(Object.keys(MODE_LABEL) as Mode[]).map((m) => <option key={m} value={m}>{MODE_LABEL[m]}</option>)}
    </NativeSelect>
  );
}

export const rangeText = (r: { ward: string; province: string; radiusKm: number }) => `${r.ward}, ${r.province}, bán kính ${r.radiusKm} km`;

/** Where the tutor sets out from and how far they go; pointless for one who only teaches online. onChange may save at once, and throws when that fails. */
export function TravelRangeField({ value, onChange }: { value: TravelRange | null; onChange: (range: TravelRange) => unknown }) {
  const [open, setOpen] = useState(false);
  return (
    <div className="grid justify-items-start gap-1.5 text-sm">
      <p className="font-medium">Phạm vi dạy trực tiếp</p>
      <p className={value ? "" : "text-warning"}>{value ? rangeText(value) : "Chưa chọn. Học sinh tìm học trực tiếp chưa thấy bạn."}</p>
      <Button variant="outline" size="sm" onClick={() => setOpen(true)}><MapPin aria-hidden />{value ? "Đổi phạm vi" : "Chọn trên bản đồ"}</Button>
      <p className="text-xs text-muted-foreground">Ghim nơi bạn xuất phát, thường là nhà. Học sinh chỉ thấy tên phường và khoảng cách làm tròn, không thấy điểm này.</p>
      <PlaceDialog title="Phạm vi dạy trực tiếp" open={open} onClose={() => setOpen(false)} need="area" submit="Lưu phạm vi"
        start={value && { ...value, line: "", detail: "" }} radiusKm={value?.radiusKm ?? RADIUS.start}
        onPick={({ lat, lng, ward, province }, radiusKm) => onChange({ lat, lng, ward, province, radiusKm })} />
    </div>
  );
}

export function LanguagePicker({ value, onChange }: { value: Language[]; onChange: (languages: Language[]) => void }) {
  return <Choices legend="Ngôn ngữ giảng dạy" hint="Ngôn ngữ bạn dùng để giảng bài." value={value} onChange={onChange} options={Object.entries(LANGUAGE_LABEL) as [Language, string][]} />;
}

function Choices<T extends string>({ legend, hint, options, value, onChange }: {
  legend: string; hint: string; options: [T, string][]; value: T[]; onChange: (value: T[]) => void;
}) {
  return (
    <fieldset>
      <legend className="mb-1.5 text-sm font-medium">{legend} <span className="font-normal text-muted-foreground">(tùy chọn)</span></legend>
      <p className="mb-1 text-xs text-muted-foreground">{hint}</p>
      <div className="grid text-sm sm:grid-cols-2">
        {options.map(([code, label]) => (
          <label key={code} className="flex min-h-9 items-center gap-2">
            <input type="checkbox" className="size-4 accent-primary" checked={value.includes(code)}
              onChange={() => onChange(value.includes(code) ? value.filter((c) => c !== code) : [...value, code])} />
            {label}
          </label>
        ))}
      </div>
    </fieldset>
  );
}

/** The year the tutor began to teach: digits only, as a number field also takes "e" and turns with the mouse wheel. */
export function SinceInput({ value, onChange, ...props }: { value: number | null; onChange: (year: number | null) => void } & Omit<React.ComponentProps<"input">, "value" | "onChange" | "type">) {
  return <Input {...props} inputMode="numeric" maxLength={4} placeholder="2020" className="max-w-32" value={value ?? ""} onChange={(e) => { const digits = e.target.value.replace(/\D/g, ""); onChange(digits ? Number(digits) : null); }} />;
}
