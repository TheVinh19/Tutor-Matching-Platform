"use client";
import { useCallback, useEffect, useState } from "react";
import { Check } from "lucide-react";

/** A short word that something worked, read out too. Put toast once on the page and call say(...). */
export function useToast() {
  const [text, setText] = useState("");
  useEffect(() => {
    if (!text) return;
    const timer = setTimeout(() => setText(""), 4000);
    return () => clearTimeout(timer);
  }, [text]);
  const toast = (
    <div role="status" className="pointer-events-none fixed inset-x-4 bottom-7 z-50 flex justify-center">
      {text && <p className="flex items-center gap-2.5 rounded-lg bg-heading px-4 py-3 text-sm text-white shadow-[0_12px_40px_rgb(29_59_83/0.25)]"><Check className="size-4 shrink-0" aria-hidden />{text}</p>}
    </div>
  );
  return { toast, say: useCallback((words: string) => setText(words), []) };
}
