"use client";
import { useState } from "react";
import { ErrorBox, Skeleton, useAction } from "@/components/common";
import { AddPrompt, ProfileSection } from "@/components/profile-section";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { placeName } from "@/features/places/place";
import { PlaceDialog } from "@/features/places/place-dialog";
import { ADDRESSES } from "@/features/places/saved-addresses";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import type { SavedAddress } from "@/types/api";

const MAX = 10;

/** Places this learner studies at. A plan keeps its own copy, so nothing here changes one. */
export function AddressBook() {
  const { data, error, reload } = useLoad<SavedAddress[]>(ADDRESSES);
  const [editing, setEditing] = useState<SavedAddress | "new" | null>(null);
  const [removing, setRemoving] = useState<string | null>(null);
  const { pending, error: failed, run } = useAction();
  const old = editing === "new" ? null : editing;
  const act = (a: SavedAddress, request: { method: string; body?: unknown }) => run(async () => { await api(`${ADDRESSES}/${a.id}`, request); setRemoving(null); await reload(); });
  return (
    <ProfileSection title="Địa chỉ học">
      <ErrorBox error={error} onRetry={() => void reload()} />
      {!data && !error && <Skeleton className="h-16" />}
      {data && (
        <>
          <ul className="grid gap-2 empty:hidden">
            {data.map((a) => (
              <li key={a.id} className="grid gap-2 rounded-lg border p-3">
                <div className="min-w-0">
                  <p className="flex flex-wrap items-center gap-2 font-medium wrap-anywhere">{a.name}{a.isDefault && <Badge variant="secondary">Mặc định</Badge>}</p>
                  <p className="text-muted-foreground wrap-anywhere">{placeName(a.place)}</p>
                  {a.place.detail && <p className="text-muted-foreground wrap-anywhere">{a.place.detail}</p>}
                </div>
                {removing === a.id ? (
                  <div role="alert" className="flex flex-wrap items-center gap-2">
                    <span>Xóa địa chỉ này? Kỳ học đã đặt không đổi.</span>
                    <Button size="sm" variant="destructive" disabled={pending} onClick={() => void act(a, { method: "DELETE" })}>Xóa</Button>
                    <Button size="sm" variant="ghost" autoFocus onClick={() => setRemoving(null)}>Giữ lại</Button>
                  </div>
                ) : (
                  <div className="flex flex-wrap gap-2">
                    <Button size="sm" variant="outline" aria-label={`Sửa ${a.name}`} onClick={() => setEditing(a)}>Sửa</Button>
                    {!a.isDefault && <Button size="sm" variant="ghost" disabled={pending} aria-label={`Đặt ${a.name} làm mặc định`} onClick={() => void act(a, { method: "PUT", body: { name: a.name, place: a.place, makeDefault: true } })}>Đặt mặc định</Button>}
                    <Button size="sm" variant="ghost" aria-label={`Xóa ${a.name}`} onClick={() => setRemoving(a.id)}>Xóa</Button>
                  </div>
                )}
              </li>
            ))}
          </ul>
          <ErrorBox error={failed} />
          {data.length < MAX ? <AddPrompt onClick={() => setEditing("new")}>Thêm địa chỉ học trực tiếp</AddPrompt> : <p className="text-muted-foreground">Bạn đã lưu tối đa {MAX} địa chỉ.</p>}
          <p className="text-xs text-muted-foreground">Chỉ mình bạn thấy sổ này. Gia sư chỉ thấy địa chỉ đầy đủ của kỳ học đã chốt với họ.</p>
        </>
      )}
      <PlaceDialog title={old ? "Sửa địa chỉ học" : "Thêm địa chỉ học"} open={editing !== null} onClose={() => setEditing(null)} need="address" name={old?.name ?? ""} start={old?.place ?? null} submit="Lưu địa chỉ"
        onPick={async (place, _radius, name) => {
          await api(old ? `${ADDRESSES}/${old.id}` : ADDRESSES, { method: old ? "PUT" : "POST", body: { name, place, makeDefault: false } });
          await reload();
        }} />
    </ProfileSection>
  );
}
