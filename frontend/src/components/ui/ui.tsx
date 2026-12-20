import type { ReactNode } from "react";

import { classNames } from "@/lib/utils";

/** Page title row. Keep `actions` to one primary and at most one secondary. */
export function PageHeader({
  actions,
  subtitle,
  title
}: Readonly<{
  actions?: ReactNode;
  subtitle?: ReactNode;
  title: ReactNode;
}>) {
  return (
    <header className="ui-page-header">
      <div>
        <h1 className="ui-page-title">{title}</h1>
        {subtitle ? <p className="ui-page-subtitle">{subtitle}</p> : null}
      </div>
      {actions ? <div className="ui-row">{actions}</div> : null}
    </header>
  );
}

export function Section({
  action,
  children,
  className,
  description,
  title
}: Readonly<{
  action?: ReactNode;
  children: ReactNode;
  className?: string;
  description?: ReactNode;
  title: ReactNode;
}>) {
  return (
    <section className={classNames("ui-section", className)}>
      <div className="ui-section-head">
        <div>
          <h2 className="ui-section-title">{title}</h2>
          {description ? <p className="ui-section-desc">{description}</p> : null}
        </div>
        {action}
      </div>
      {children}
    </section>
  );
}

export function EmptyState({ action, detail, title }: Readonly<{ action?: ReactNode; detail?: ReactNode; title: ReactNode }>) {
  return (
    <div className="ui-empty">
      <strong>{title}</strong>
      {detail ? <p>{detail}</p> : null}
      {action}
    </div>
  );
}

export function initials(value: string) {
  return (
    value
      .split(/\s+/)
      .map((part) => part.charAt(0))
      .join("")
      .slice(0, 2)
      .toUpperCase() || "?"
  );
}
