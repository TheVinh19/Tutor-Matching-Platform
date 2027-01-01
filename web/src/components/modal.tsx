"use client";
import { Dialog } from "@base-ui/react/dialog";
import { X } from "lucide-react";
import { cn } from "@/lib/utils";

/**
 * Popup with a title; the content scrolls under it and is mounted only while it is open. Base UI keeps the focus inside, closes on Esc
 * and gives the focus back to the button that opened it, or to the element focusAfter names. focusFirst: where it starts, else at the close button.
 * full: takes the whole screen of a phone.
 */
export function Modal({ title, open, onClose, wide, full, focusFirst, focusAfter, children }: {
  title: string; open: boolean; onClose: () => void; wide?: boolean; full?: boolean; focusFirst?: () => HTMLElement | null | undefined; focusAfter?: () => HTMLElement | null; children: React.ReactNode;
}) {
  return (
    <Dialog.Root open={open} onOpenChange={(next) => { if (!next) onClose(); }}>
      <Dialog.Portal>
        <Dialog.Backdrop className="fixed inset-0 z-40 bg-navy/60 transition-opacity duration-200 data-ending-style:opacity-0 data-starting-style:opacity-0" />
        <Dialog.Popup initialFocus={() => focusFirst?.() ?? true} finalFocus={() => focusAfter?.() ?? true} className={cn("fixed top-1/2 left-1/2 z-50 flex max-h-[90dvh] w-[calc(100%-2rem)] -translate-x-1/2 -translate-y-1/2 flex-col gap-4 rounded-2xl bg-white p-4 shadow-[0_12px_40px_rgb(29_59_83/0.25)] outline-none transition-all duration-200 data-ending-style:scale-95 data-ending-style:opacity-0 data-starting-style:scale-95 data-starting-style:opacity-0 sm:p-6",
          wide ? "max-w-3xl" : "max-w-lg", full && "max-sm:top-0 max-sm:left-0 max-sm:h-dvh max-sm:max-h-none max-sm:w-full max-sm:max-w-none max-sm:translate-none max-sm:rounded-none")}>
          <div className="flex items-start justify-between gap-3">
            <Dialog.Title className="text-xl font-semibold text-heading">{title}</Dialog.Title>
            <Dialog.Close aria-label="Đóng"
              className="-mt-1 flex size-9 shrink-0 items-center justify-center rounded-full text-heading hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none">
              <X className="size-5" aria-hidden />
            </Dialog.Close>
          </div>
          <div className="-mx-1 min-h-0 overflow-y-auto px-1 pb-1">{children}</div>
        </Dialog.Popup>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
