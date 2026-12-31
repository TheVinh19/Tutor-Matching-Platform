"use client";
import { ErrorBox, useAction } from "@/components/common";
import { COVERS } from "@/components/profile-cover";
import type { CoverPreset } from "@/types/api";

/** The ready-made covers as buttons. current: null while an uploaded one is shown. */
export function CoverChoice({ current, title, choose }: { current: CoverPreset | null; title: string; choose: (preset: CoverPreset) => Promise<unknown> }) {
  const { pending, error, run } = useAction();
  return (
    <div className="grid gap-2">
      <p className="text-sm font-medium">{title}</p>
      <div className="grid grid-cols-2 gap-2">
        {(Object.keys(COVERS) as CoverPreset[]).map((id) => (
          <button key={id} type="button" disabled={pending} aria-label={`Mẫu ${COVERS[id][0]}`} aria-pressed={id === current} onClick={() => void run(() => choose(id))}
            style={{ backgroundImage: COVERS[id][1] }}
            className="aspect-4/1 rounded-lg bg-cover ring-1 ring-border outline-none hover:ring-primary/50 focus-visible:ring-3 focus-visible:ring-ring aria-pressed:ring-2 aria-pressed:ring-primary aria-pressed:ring-offset-2" />
        ))}
      </div>
      <ErrorBox error={error} />
    </div>
  );
}
