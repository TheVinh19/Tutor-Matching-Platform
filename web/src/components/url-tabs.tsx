"use client";
import { useState } from "react";
import { useSearchParams } from "next/navigation";
import { Tabs } from "@base-ui/react/tabs";

/** Tabs of one page, the chosen one in the URL (?tab=...). A tab is built when first opened, then stays, so nothing typed is lost.
 * initial: the tab while the URL names none; else the first. */
export function UrlTabs({ tabs, label, initial }: { tabs: { id: string; title: string; content: React.ReactNode }[]; label: string; initial?: string }) {
  const params = useSearchParams();
  const wanted = params.get("tab") ?? initial;
  const tab = tabs.find((t) => t.id === wanted)?.id ?? tabs[0].id;
  const [opened, setOpened] = useState([tab]);
  if (!opened.includes(tab)) setOpened([...opened, tab]);
  const open = (id: string) => {
    const next = new URLSearchParams(params);
    next.set("tab", id);
    window.history.pushState(null, "", `?${next}`);
  };
  return (
    <Tabs.Root value={tab} onValueChange={(id) => open(String(id))} className="grid min-w-0 grid-cols-1 gap-4">
      <Tabs.List aria-label={label} className="flex gap-1 overflow-x-auto overflow-y-hidden border-b">
        {tabs.map((t) => (
          <Tabs.Tab key={t.id} value={t.id}
            className="-mb-px h-10 shrink-0 border-b-2 border-transparent px-3 text-sm font-medium text-muted-foreground outline-none hover:text-heading focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset data-active:border-primary data-active:text-primary">
            {t.title}
          </Tabs.Tab>
        ))}
      </Tabs.List>
      {tabs.map((t) => <Tabs.Panel key={t.id} value={t.id} keepMounted className="outline-none">{opened.includes(t.id) && t.content}</Tabs.Panel>)}
    </Tabs.Root>
  );
}
