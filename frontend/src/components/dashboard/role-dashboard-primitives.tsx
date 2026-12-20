import Link from "next/link";
import type { ReactNode } from "react";

import type {
  DashboardAction,
  DashboardAlert,
  DashboardKpi,
  DashboardTone,
  RosterPlayer
} from "@/lib/role-dashboard-data";
import { classNames } from "@/lib/utils";

export function RoleActionButton({
  action,
  variant = "panel"
}: Readonly<{
  action: DashboardAction;
  variant?: "primary" | "panel" | "secondary";
}>) {
  const Icon = action.icon;
  const className = classNames(
    "role-action-button",
    `role-action-${variant}`,
    action.tone && `role-tone-${action.tone}`,
    action.disabled && "is-disabled"
  );
  const content = (
    <>
      <Icon size={18} />
      <span>{action.label}</span>
    </>
  );

  if (action.href && !action.disabled) {
    return (
      <Link className={className} href={action.href}>
        {content}
      </Link>
    );
  }

  return (
    <button className={className} type="button" disabled={action.disabled}>
      {content}
    </button>
  );
}

export function RoleKpiGrid({
  columns = "four",
  items
}: Readonly<{
  columns?: "three" | "four" | "five";
  items: DashboardKpi[];
}>) {
  return (
    <section className={classNames("role-kpi-grid", `role-kpi-${columns}`)} aria-label="Dashboard KPIs">
      {items.map((item) => (
        <RoleKpiCard item={item} key={item.label} />
      ))}
    </section>
  );
}

export function RoleKpiCard({ item }: Readonly<{ item: DashboardKpi }>) {
  const Icon = item.icon;

  return (
    <article className={classNames("role-kpi-card", `role-tone-${item.tone}`)}>
      <div className="role-kpi-heading">
        <span>{item.label}</span>
        <Icon size={20} />
      </div>
      <div className="role-kpi-value-row">
        <strong>{item.value}</strong>
        {typeof item.progress === "number" ? (
          <div className="role-progress-track" aria-hidden="true">
            <span style={{ width: `${item.progress}%` }} />
          </div>
        ) : null}
      </div>
      {item.detail ? <p>{item.detail}</p> : null}
    </article>
  );
}

export function FormChips({ values }: Readonly<{ values: Array<"W" | "L"> }>) {
  if (values.length === 0) {
    return <span className="role-inline-empty-state">No form data yet.</span>;
  }

  return (
    <div className="role-form-chips" aria-label="Recent form">
      {values.map((value, index) => (
        <span className={value === "W" ? "is-win" : "is-loss"} key={`${value}-${index}`}>
          {value}
        </span>
      ))}
    </div>
  );
}

export function StatusChip({
  children,
  tone = "muted"
}: Readonly<{
  children: ReactNode;
  tone?: DashboardTone;
}>) {
  return <span className={classNames("role-status-chip", `role-tone-${tone}`)}>{children}</span>;
}

export function RolePanel({
  action,
  children,
  className,
  eyebrow,
  title
}: Readonly<{
  action?: ReactNode;
  children: ReactNode;
  className?: string;
  eyebrow?: string;
  title: string;
}>) {
  return (
    <section className={classNames("role-panel", className)}>
      <div className="role-panel-header">
        <div>
          {eyebrow ? <p>{eyebrow}</p> : null}
          <h2>{title}</h2>
        </div>
        {action ? <div>{action}</div> : null}
      </div>
      {children}
    </section>
  );
}

export function AlertsPanel({ alerts }: Readonly<{ alerts: DashboardAlert[] }>) {
  return (
    <RolePanel title="Tactical Alerts" className="role-alert-panel">
      <div className="role-alert-list">
        {alerts.length === 0 ? (
          <RoleEmptyState
            detail="Tournament and match alerts will appear when available."
            title="No active alerts."
          />
        ) : alerts.map((alert) => (
          <article className={classNames("role-alert", `role-tone-${alert.tone}`)} key={alert.title}>
            <strong>{alert.title}</strong>
            <p>{alert.detail}</p>
          </article>
        ))}
      </div>
    </RolePanel>
  );
}

export function RoleEmptyState({
  className,
  detail,
  title
}: Readonly<{
  className?: string;
  detail: string;
  title: string;
}>) {
  return (
    <div className={classNames("role-empty-state", className)}>
      <strong>{title}</strong>
      <p>{detail}</p>
    </div>
  );
}

export function PlayerAvatar({ player }: Readonly<{ player: RosterPlayer }>) {
  return (
    <span className="role-player-avatar" aria-hidden="true">
      {player.avatarCode}
    </span>
  );
}
