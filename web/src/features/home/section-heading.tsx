/** Home-page section title in the serif of public pages, with a one-line subtitle. */
export function SectionHeading({ title, children }: { title: string; children?: React.ReactNode }) {
  return (
    <div className="max-w-2xl">
      <h2 className="font-serif text-3xl font-semibold text-balance text-heading">{title}</h2>
      {children && <p className="mt-2 text-muted-foreground">{children}</p>}
    </div>
  );
}
