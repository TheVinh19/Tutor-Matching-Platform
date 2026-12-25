"use client";
import { memo } from "react";
import katex from "katex";
import "katex/dist/katex.min.css";
import { mathParts } from "@/lib/math";
import { cn } from "@/lib/utils";

const KATEX = { throwOnError: false, trust: false, strict: "ignore", maxSize: 20, maxExpand: 200 } as const;

/**
 * Text of a question: line breaks are kept and formulas between dollar signs are drawn. A wrong formula shows its source in red.
 * KaTeX escapes the source, and trust: false refuses links, pictures and class names, so the text cannot add HTML of its own.
 * A formula wider than the screen scrolls inside the text, never the page.
 */
export const MathText = memo(function MathText({ text, className }: { text: string; className?: string }) {
  return (
    <span className={cn("block overflow-x-auto overflow-y-hidden py-px pr-0.5 whitespace-pre-line wrap-anywhere", className)}>
      {mathParts(text).map((part, i) => (part.math
        ? <span key={i} dangerouslySetInnerHTML={{ __html: katex.renderToString(part.text, KATEX) }} />
        : <span key={i}>{part.text}</span>))}
    </span>
  );
});
