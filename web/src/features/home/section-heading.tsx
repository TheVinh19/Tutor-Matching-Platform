/** Centered home-page section title: small orange eyebrow, h2, one-line subtitle. */
export function SectionHeading({ eyebrow, title, children }: { eyebrow: string; title: string; children?: React.ReactNode }) {
  return (
    <div className="mx-auto max-w-2xl text-center">
      <p className="text-xs font-bold tracking-widest text-primary uppercase">{eyebrow}</p>
      <h2 className="mt-2 text-3xl font-extrabold text-heading">{title}</h2>
      {children && <p className="mt-3 text-muted-foreground">{children}</p>}
    </div>
  );
}
