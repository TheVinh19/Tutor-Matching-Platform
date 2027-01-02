"use client";
import Link from "next/link";
import { useState } from "react";
import { NotebookPen, Send } from "lucide-react";
import { Button, buttonVariants } from "@/components/ui/button";
import { useLoad } from "@/hooks/use-load";
import type { LibraryItem } from "@/types/api";
import { ItemPicker } from "../library/item-picker";

/** The homework a lesson plan goes with: a template of the library. give: where it is given from; left out in a template. */
export function HomeworkSlot({ value, onChange, give }: { value: string | null; onChange: (id: string | null) => void; give?: (itemId: string) => string }) {
  const [picking, setPicking] = useState(false);
  const [picked, setPicked] = useState<LibraryItem | null>(null);
  const loaded = useLoad<LibraryItem>(value && picked?.id !== value ? `/v1/coursework/library/items/${value}` : null);
  const item = picked?.id === value ? picked : loaded.data;
  return (
    <section className="grid grid-cols-[minmax(0,1fr)] gap-2">
      <h2 className="font-semibold text-heading">Bài tập về nhà <span className="font-normal text-muted-foreground">(tùy chọn)</span></h2>
      {value && <p className="flex items-center gap-2"><NotebookPen className="size-4 shrink-0 text-muted-foreground" aria-hidden />{loaded.error ? "Bài tập mẫu này không còn trong kho" : item ? <Link href={`/tutor/library/homework/${item.id}`} className="wrap-anywhere text-primary hover:underline">{item.title}</Link> : "Đang tải…"}</p>}
      <div className="flex flex-wrap gap-2">
        <Button type="button" size="sm" variant="outline" onClick={() => setPicking(true)}>{value ? "Đổi bài khác" : "Chọn bài tập mẫu"}</Button>
        {value && <Button type="button" size="sm" variant="ghost" onClick={() => onChange(null)}>Bỏ</Button>}
        {value && item && give && <Link href={give(value)} className={buttonVariants({ size: "sm" })}><Send aria-hidden /> Giao bài này</Link>}
      </div>
      <ItemPicker title="Chọn bài tập mẫu" kinds={["HOMEWORK"]} many={false} open={picking} onClose={() => setPicking(false)} onPick={([i]) => { setPicked(i); onChange(i.id); }} />
    </section>
  );
}
