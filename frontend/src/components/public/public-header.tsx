import Link from "next/link";

import { HeaderProfileLink } from "@/components/header-profile-link";
import { classNames } from "@/lib/utils";

/** The signed-in visitor, as the header shows them. */
export interface PublicHeaderAccount {
  avatarUrl: string | null;
  displayName: string;
}

/** The app's public areas: every link works without an account. */
export const PUBLIC_LINKS = [
  { href: "/turnirji", label: "Tournaments" },
  { href: "/stats", label: "Stats" },
  { href: "/draft-simulation", label: "Draft" }
] as const;

/**
 * The header of the public pages: the wordmark, the public areas, and the account links. A signed-in visitor gets
 * their profile and the dashboard instead of Login and Create account; the login and register pages leave out the
 * link to themselves.
 */
export function PublicHeader({
  account = null,
  current,
  overlay = false
}: Readonly<{
  account?: PublicHeaderAccount | null;
  current: "home" | "login" | "register";
  /** Lay the header over the top of the page's first section instead of above it. */
  overlay?: boolean;
}>) {
  return (
    <header className={classNames("pb-header", overlay && "pb-header-overlay")}>
      <Link className="pb-brand" href="/">
        DotaOps
      </Link>
      <nav aria-label="Public pages" className="pb-nav">
        {PUBLIC_LINKS.map((link) => (
          <Link href={link.href} key={link.href}>
            {link.label}
          </Link>
        ))}
      </nav>
      <div className="pb-account">
        {account ? (
          <>
            <HeaderProfileLink avatarUrl={account.avatarUrl} displayName={account.displayName} />
            <Link className="pb-button pb-button-compact" href="/dashboard">
              Open dashboard
            </Link>
          </>
        ) : (
          <>
            {current === "login" ? null : (
              <Link className="pb-account-link" href="/login">
                Login
              </Link>
            )}
            {current === "register" ? null : (
              <Link className="pb-button pb-button-compact" href="/register">
                Create account
              </Link>
            )}
          </>
        )}
      </div>
    </header>
  );
}
