import { heroMetricLabel } from "@/components/analytics/personal/hero-mastery-trends";
import type { HeroMasteryNote, HeroMasteryNoteSeverity } from "@/lib/analytics-data";

const SEVERITY_ORDER: Record<HeroMasteryNoteSeverity, number> = { HIGH: 0, MEDIUM: 1, LOW: 2, INFO: 3 };

/** The backend's rule notes, most important first. A high or medium note is marked in the accent colour. */
export function HeroMasteryNotes({ notes }: Readonly<{ notes: HeroMasteryNote[] }>) {
  const shown = notes.filter((note) => note.message.trim());

  if (shown.length === 0) {
    return null;
  }

  const sorted = [...shown].sort((a, b) => SEVERITY_ORDER[a.severity] - SEVERITY_ORDER[b.severity]);

  return (
    <section className="an-subsection" data-testid="hero-mastery-notes">
      <div className="ui-section-head">
        <div>
          <h3 className="ui-section-title">What stands out</h3>
          <p className="ui-section-desc">Notes from fixed rules on your numbers, most important first.</p>
        </div>
      </div>
      <ul className="ui-card ui-card-flush an-notes">
        {sorted.map((note, index) => (
          <li key={`${note.category}-${note.metricName ?? "note"}-${index}`}>
            <span className={note.severity === "HIGH" || note.severity === "MEDIUM" ? "ui-pill ui-pill-accent" : "ui-pill"}>
              {heroMetricLabel(note.category)}
            </span>
            <p>{note.message}</p>
          </li>
        ))}
      </ul>
    </section>
  );
}
