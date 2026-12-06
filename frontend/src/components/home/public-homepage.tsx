import {
  Activity,
  ArrowRight,
  BarChart3,
  CalendarDays,
  Clock,
  Shield,
  Trophy
} from "lucide-react";
import Link from "next/link";
import { HeroIcon } from "@/components/analytics/hero-icon";
import { AnimatedHomepageBackground } from "@/components/home/animated-homepage-background";
import { HeaderProfileLink } from "@/components/header-profile-link";
import { TeamLogo } from "@/components/stats/team-logo";
import { TournamentCover } from "@/components/tournaments/tournament-image";
import type { PublicHomepageData } from "@/lib/homepage-data";
import { featuredTournamentCard } from "@/lib/homepage-featured";
import { homepagePreviewCards, type HomePreviewCard } from "@/lib/homepage-preview";
import { tournamentReferenceTime } from "@/lib/tournament-phase";
import type { Tournament } from "@/lib/types";

function formatCount(value: number | null) {
  return value === null ? "No data" : String(value);
}

function formatDate(value: string | null | undefined) {
  if (!value) {
    return "Schedule pending";
  }

  const date = new Date(value);

  if (Number.isNaN(date.getTime())) {
    return "Schedule pending";
  }

  const months = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
  const month = months[date.getUTCMonth()] ?? "Jan";
  const day = String(date.getUTCDate()).padStart(2, "0");
  const year = date.getUTCFullYear();
  const hour = String(date.getUTCHours()).padStart(2, "0");
  const minute = String(date.getUTCMinutes()).padStart(2, "0");

  return `${month} ${day}, ${year}, ${hour}:${minute} UTC`;
}

function statusLabel(status: Tournament["status"]) {
  return status
    .split("_")
    .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
    .join(" ");
}

function PreviewMedia({ media }: Readonly<{ media: HomePreviewCard["media"] }>) {
  switch (media.kind) {
    case "hero":
      return <HeroIcon iconUrl={media.imageUrl} name={media.name} size={54} />;
    case "team":
      return <TeamLogo logoUrl={media.logoUrl} name={media.name} size={54} />;
    case "duration":
      return (
        <span aria-hidden="true" className="public-preview-glyph">
          <Clock size={26} />
        </span>
      );
  }
}

function PreviewCard({ card }: Readonly<{ card: HomePreviewCard }>) {
  const body = (
    <>
      <span className="public-preview-media">
        <PreviewMedia media={card.media} />
      </span>
      <span className="public-preview-text">
        <span className="public-preview-label">{card.label}</span>
        <strong className="public-preview-title">{card.title}</strong>
        {card.note ? (
          <span className="public-preview-note">{card.note}</span>
        ) : (
          <dl className="public-preview-stats">
            {card.stats.map((stat) => (
              <div key={stat.label}>
                <dt>{stat.label}</dt>
                <dd>{stat.value}</dd>
              </div>
            ))}
          </dl>
        )}
      </span>
      {card.href ? <ArrowRight aria-hidden="true" className="public-preview-arrow" size={16} /> : null}
    </>
  );

  return card.href ? (
    <Link className="public-preview-card" href={card.href}>
      {body}
    </Link>
  ) : (
    <article className="public-preview-card">{body}</article>
  );
}

function registrationLabel(tournament: Tournament) {
  if (tournament.teamsCount > 0) {
    return `${tournament.registrationsCount}/${tournament.teamsCount} teams`;
  }

  return `${tournament.registrationsCount} registered`;
}

export function PublicHomepage({
  avatarUrl = null,
  displayName = "Profile",
  homepageData,
  isAuthenticated = false
}: {
  avatarUrl?: string | null;
  displayName?: string;
  homepageData: PublicHomepageData;
  isAuthenticated?: boolean;
}) {
  const platformStats = [
    {
      icon: Trophy,
      label: "Public tournaments",
      value: formatCount(homepageData.publicTournamentCount)
    },
    {
      icon: CalendarDays,
      label: "Registrations open",
      value: formatCount(homepageData.registrationOpenCount)
    },
    {
      icon: Activity,
      label: "Active or published",
      value: formatCount(homepageData.activeOrPublishedCount)
    },
    {
      icon: BarChart3,
      label: "Analyzed matches",
      value: formatCount(homepageData.analyzedMatchesCount)
    }
  ];
  const referenceTime = tournamentReferenceTime();
  const featuredCards = homepageData.featuredTournaments
    .slice(0, 6)
    .map((tournament) => featuredTournamentCard(tournament, referenceTime));
  const previewCards = homepagePreviewCards({
    analyzedGames: homepageData.analyzedMatchesCount,
    averageGameSeconds: homepageData.averageDurationSeconds,
    topHero: homepageData.topHeroPreview,
    topTeam: homepageData.topTeamPreview
  });

  return (
    <div className="public-home">
      <AnimatedHomepageBackground />
      <header className="public-home-header">
        <Link href="/" className="public-brand">
          DotaOps
        </Link>
        <nav aria-label="Public navigation">
          {isAuthenticated ? (
            <HeaderProfileLink avatarUrl={avatarUrl} displayName={displayName} />
          ) : (
            <>
              <Link href="/turnirji">Tournaments</Link>
              <Link href="/login">Login</Link>
              <Link href="/register">Register</Link>
            </>
          )}
        </nav>
      </header>

      <main>
        <section className="public-hero">
          <div className="public-hero-backdrop" />
          <div className="public-hero-map" aria-hidden="true" />
          <div className="public-hero-radar" aria-hidden="true" />
          <div className="public-hero-particles" aria-hidden="true" />
          <div className="public-hero-copy">
            <span>Public Operations Hub</span>
            <h1>
              Dota 2 tournament operations <strong>&amp; analytics</strong>
            </h1>
            <p>
              A public command center for Dota 2 tournaments, team registration windows, and
              match insights. Browse the tournament catalog, then create an account when your
              roster is ready to operate.
            </p>
            <div className="public-hero-actions">
              <Link
                className="public-button public-button-primary"
                href={isAuthenticated ? "/dashboard" : "/register"}
              >
                {isAuthenticated ? "Open Dashboard" : "Create account"}
              </Link>
              <Link className="public-button public-button-secondary" href="/turnirji">
                Browse tournaments
              </Link>
              {!isAuthenticated && (
                <Link className="public-button public-button-secondary" href="/login">
                  Login
                </Link>
              )}
            </div>
          </div>
        </section>

        <section className="public-ticker" aria-label="Public platform statistics">
          <div className="public-ticker-track">
            {[0, 1].map((group) => (
              <div className="public-ticker-group" aria-hidden={group > 0} key={group}>
                {platformStats.map((stat) => {
                  const Icon = stat.icon;

                  return (
                    <span key={`${group}-${stat.label}`}>
                      <Icon size={14} /> {stat.label}: {stat.value}
                    </span>
                  );
                })}
              </div>
            ))}
          </div>
        </section>

        <section className="public-section public-spotlight" aria-labelledby="public-featured-heading">
          <div className="public-section-heading">
            <div>
              <span>Public tournaments</span>
              <h2 id="public-featured-heading">
                {featuredCards.length > 0 ? "Featured tournaments" : "Tournament feed warming up"}
              </h2>
              <p>
                {featuredCards.length > 0
                  ? "Open registrations, upcoming events and the latest results, with brackets, games and team stats."
                  : "No public tournaments are published yet."}
              </p>
            </div>
            <Link href="/turnirji">
              Full tournament hub <ArrowRight size={16} />
            </Link>
          </div>

          {featuredCards.length > 0 ? (
            <ul className="public-feature-grid">
              {featuredCards.map((card) => (
                <li key={card.id}>
                  <Link
                    aria-describedby={`featured-${card.id}-details`}
                    aria-labelledby={`featured-${card.id}-title featured-${card.id}-status`}
                    className="public-feature-card"
                    href={card.href}
                  >
                    <div className="public-feature-media">
                      <TournamentCover
                        className="public-feature-image"
                        imageUrl={card.imageUrl}
                        sizes="(max-width: 760px) 100vw, (max-width: 1180px) 50vw, 440px"
                        title={card.title}
                      />
                      <span
                        className={`public-feature-chip public-feature-chip-${card.phase}`}
                        id={`featured-${card.id}-status`}
                      >
                        {card.statusLabel}
                      </span>
                    </div>
                    <div className="public-feature-body">
                      <span className="public-feature-label">{card.formatLabel}</span>
                      <strong className="public-feature-title" id={`featured-${card.id}-title`}>
                        {card.title}
                      </strong>
                      <div className="public-feature-details" id={`featured-${card.id}-details`}>
                        {card.description ? <p className="public-feature-desc">{card.description}</p> : null}
                        <div className="public-feature-foot">
                          <dl className="public-feature-stats">
                            {card.stats.map((stat) => (
                              <div key={stat.label}>
                                <dt>{stat.label}</dt>
                                <dd>{stat.value}</dd>
                              </div>
                            ))}
                          </dl>
                          <ArrowRight aria-hidden="true" className="public-feature-arrow" size={16} />
                        </div>
                      </div>
                    </div>
                  </Link>
                </li>
              ))}
            </ul>
          ) : (
            <article className="public-empty-card">
              <Trophy size={32} />
              <h3>No public tournaments published yet.</h3>
              <p>Published tournament circuits will appear here as soon as organizers make them public.</p>
              <Link className="public-button public-button-secondary" href="/turnirji">
                Open tournaments
              </Link>
            </article>
          )}
        </section>

        <section className="public-section public-ops-section">
          <div className="public-landing-split">
            <div className="public-registration-panel">
              <h2>
                <CalendarDays size={22} /> Registration Windows
              </h2>
              {homepageData.upcomingTournaments.length > 0 ? (
                <div className="public-match-list">
                  {homepageData.upcomingTournaments.map((tournament) => (
                    <Link
                      className="public-match-row public-tournament-row"
                      href={`/turnirji/${tournament.slug}`}
                      key={tournament.id}
                    >
                      <span>{statusLabel(tournament.status)}</span>
                      <strong>
                        {tournament.title} <em>{tournament.format}</em>
                      </strong>
                      <small>
                        <Clock size={13} /> {formatDate(tournament.startsAt)}
                      </small>
                      <strong>
                        {registrationLabel(tournament)} <em>{tournament.organizer}</em>
                      </strong>
                    </Link>
                  ))}
                </div>
              ) : (
                <article className="public-empty-card public-empty-card-compact">
                  <h3>No upcoming public tournaments.</h3>
                  <p>Registration windows and published tournament schedules will be listed here.</p>
                </article>
              )}
            </div>

            <div className="public-analytics-panel">
              <div className="public-preview-head">
                <h2>
                  <BarChart3 size={22} /> Analytics Preview
                </h2>
                {homepageData.hasAnalyticsData ? (
                  <Link className="public-preview-more" href="/stats">
                    Open stats <ArrowRight size={15} />
                  </Link>
                ) : null}
              </div>
              {homepageData.hasAnalyticsData ? (
                <>
                  <p className="public-preview-scope">All public tournament games, as on the stats pages.</p>
                  <div className="public-preview-list">
                    {previewCards.map((card) => (
                      <PreviewCard card={card} key={card.key} />
                    ))}
                  </div>
                </>
              ) : (
                <article className="public-empty-card public-empty-card-compact">
                  <h3>Analytics will appear after tournament matches are available.</h3>
                  <p>Match insights will surface here once tournament results have been processed.</p>
                </article>
              )}
            </div>
          </div>
        </section>

        <section className="public-final-cta">
          <span className="public-final-cta-kicker">Team-ready tournament operations</span>
          <h2>Ready to join the operations?</h2>
          <p>
            Create an account to manage a team workspace, register for tournaments, or operate
            tournament circuits with structured team and tournament workflows.
          </p>
          <div>
            <Link
              className="public-button public-button-primary"
              href={isAuthenticated ? "/dashboard" : "/register"}
            >
              {isAuthenticated ? "Open Dashboard" : "Create account"}
            </Link>
            <Link className="public-button public-button-secondary" href="/turnirji">
              Public Tournaments
            </Link>
            {!isAuthenticated && (
              <Link className="public-button public-button-secondary" href="/login">
                Login
              </Link>
            )}
          </div>
        </section>
      </main>

      <footer className="public-footer">
        <div>
          <strong>DotaOps</strong>
          <p>(c) 2026 DotaOps Analytics Engine. All rights reserved.</p>
        </div>
        <nav aria-label="Footer links">
          <Link href="/turnirji">Public Tournaments</Link>
          {isAuthenticated ? (
            <>
              <Link href="/dashboard">Dashboard</Link>
              <Link href="/profile">Profile</Link>
            </>
          ) : (
            <>
              <Link href="/login">Login</Link>
              <Link href="/register">Register</Link>
            </>
          )}
          <span>
            <Shield size={16} /> Public hub
          </span>
        </nav>
      </footer>
    </div>
  );
}
