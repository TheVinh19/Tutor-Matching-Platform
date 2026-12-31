import { NativeSelect } from "@/components/common";
import { Input } from "@/components/ui/input";
import { LANGUAGE_LABEL, MODE_LABEL } from "@/config/labels";
import type { Catalog, Language, Mode } from "@/types/api";

export function ModeSelect({ value, onChange }: { value: Mode; onChange: (mode: Mode) => void }) {
  return (
    <NativeSelect value={value} onChange={(e) => onChange(e.target.value as Mode)}>
      {(Object.keys(MODE_LABEL) as Mode[]).map((m) => <option key={m} value={m}>{MODE_LABEL[m]}</option>)}
    </NativeSelect>
  );
}

/** Where the tutor teaches in person; pointless for one who only teaches online. */
export function AreaPicker({ catalog, value, onChange }: { catalog: Catalog | null; value: string[]; onChange: (codes: string[]) => void }) {
  return (
    <Choices legend="Địa bàn dạy trực tiếp" hint="Nên chọn: học sinh lọc theo khu vực chỉ thấy gia sư có địa bàn đó." value={value} onChange={onChange}
      options={catalog?.areas.map((a) => [a.code, `${a.name}, ${a.province}`]) ?? []} />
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
