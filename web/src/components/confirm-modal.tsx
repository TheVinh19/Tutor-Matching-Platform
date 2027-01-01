"use client";
import { ErrorBox } from "@/components/common";
import { Modal } from "@/components/modal";
import { Button } from "@/components/ui/button";

/** Asks once more before something with consequences; children say what changes and for whom. It cannot be closed while the request is on its way. */
export function ConfirmModal({ title, action, variant, open, pending, error, onConfirm, onClose, children }: {
  title: string; action: string; variant?: "destructive"; open: boolean; pending: boolean; error: Error | null; onConfirm: () => void; onClose: () => void; children: React.ReactNode;
}) {
  return (
    <Modal title={title} open={open} onClose={() => { if (!pending) onClose(); }}>
      <div className="grid gap-4 text-sm">
        {children}
        <ErrorBox error={error} />
        <div className="flex flex-wrap gap-2">
          <Button variant={variant} disabled={pending} onClick={onConfirm}>{pending ? "Đang lưu…" : action}</Button>
          <Button variant="outline" disabled={pending} onClick={onClose}>Xem lại</Button>
        </div>
      </div>
    </Modal>
  );
}
