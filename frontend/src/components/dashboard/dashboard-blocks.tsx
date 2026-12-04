import { ArrowRight } from "lucide-react";
import Link from "next/link";

export interface DashboardNextStep {
  action: { href: string; label: string };
  detail: string;
  title: string;
}

/** The one thing the viewer should do next. Gets the page's only accent. */
export function DashboardLead({ step }: { step: DashboardNextStep }) {
  return (
    <section aria-label="Next step" className="dash-lead">
      <span className="dash-label">Next step</span>
      <h2 className="dash-lead-title">{step.title}</h2>
      <p className="dash-lead-detail">{step.detail}</p>
      <div className="dash-lead-actions">
        <Link className="dash-button dash-button-primary" href={step.action.href}>
          {step.action.label}
          <ArrowRight aria-hidden="true" size={16} />
        </Link>
      </div>
    </section>
  );
}

export function DashboardStat({
  href,
  label,
  value
}: {
  href: string;
  label: string;
  value: number;
}) {
  return (
    <Link className="dash-card dash-stat" href={href}>
      <span className="dash-label">{label}</span>
      <strong className="dash-stat-value">{value}</strong>
    </Link>
  );
}
