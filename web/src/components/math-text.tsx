"use client";
import { memo } from "react";
import katex from "katex";
import "katex/dist/katex.min.css";
import { mathParts } from "@/lib/math";
import { cn } from "@/lib/utils";

const KATEX = { throwOnError: false, trust: false, strict: "ignore", maxSize: 20, maxExpand: 200 } as const;

/** The frame of a text with formulas: line breaks are kept, and a formula wider than the screen scrolls inside it, never the page. */
export const MATH_TEXT = "block overflow-x-auto overflow-y-hidden py-px pr-0.5 whitespace-pre-line wrap-anywhere";

/**
 * One formula. A wrong one shows its source in red. KaTeX escapes the source, and trust: false refuses links, pictures and class names, so the
 * text cannot add HTML of its own.
 */
export function Formula({ source }: { source: string }) {
  return <span dangerouslySetInnerHTML={{ __html: katex.renderToString(source, KATEX) }} />;
}

/** Text of a question, with the formulas between dollar signs drawn. */
export const MathText = memo(function MathText({ text, className }: { text: string; className?: string }) {
  return (
    <span className={cn(MATH_TEXT, className)}>
      {mathParts(text).map((part, i) => (part.math ? <Formula key={i} source={part.text} /> : <span key={i}>{part.text}</span>))}
    </span>
  );
});
