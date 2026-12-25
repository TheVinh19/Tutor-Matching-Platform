"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Empty, ErrorBox } from "@/components/common";
import { CATEGORY_GROUPS } from "@/config/support";
import { TICKET_CATEGORY } from "@/config/labels";
import { matches } from "@/features/care/conversation";
import { useLoad } from "@/hooks/use-load";
import type { PublicFaq, TicketCategory } from "@/types/api";

/** Search and categories over the published FAQ. quiet: show no answer until something is asked for (the support page). */
export function FaqBrowser({ quiet }: { quiet?: boolean }) {
  const { data, error, reload } = useLoad<PublicFaq[]>("/v1/care/faqs");
  const [query, setQuery] = useState("");
  const [category, setCategory] = useState<TicketCategory | null>(null);
  const used = CATEGORY_GROUPS.flatMap((g) => g.items).filter((c) => data?.some((f) => f.category === c));
  const asked = query.trim() !== "" || category !== null;
  const found = data?.filter((f) => (!category || f.category === category) && matches(query.trim(), f.question, f.answer, f.tags)) ?? [];
  return (
    <div className="grid gap-3">
      <Input type="search" aria-label="Tìm câu hỏi thường gặp" placeholder="Tìm câu hỏi thường gặp, ví dụ: hoàn tiền" className="h-10 bg-white" value={query} onChange={(e) => setQuery(e.target.value)} />
      <div className="flex flex-wrap gap-1.5" role="group" aria-label="Chủ đề">
        {used.map((c) => (
          <Button key={c} size="sm" className="h-9" variant={category === c ? "default" : "outline"} aria-pressed={category === c} onClick={() => setCategory(category === c ? null : c)}>{TICKET_CATEGORY[c]}</Button>
        ))}
      </div>
      <ErrorBox error={error} onRetry={() => void reload()} />
      {(asked || !quiet) && data && (
        found.length === 0 ? <Empty>Chưa có câu trả lời cho nội dung này.</Empty> : (
          <ul className="grid gap-2">
            {found.map((f) => (
              <li key={f.id}>
                <details className="rounded-lg border bg-white px-3 text-sm">
                  <summary className="cursor-pointer rounded-md py-2.5 font-medium text-heading outline-none focus-visible:ring-2 focus-visible:ring-ring">{f.question}</summary>
                  <p className="pb-3 whitespace-pre-line text-muted-foreground wrap-anywhere">{f.answer}</p>
                </details>
              </li>
            ))}
          </ul>
        )
      )}
    </div>
  );
}
