import Link from "next/link";

import { PUBLIC_LINKS } from "@/components/public/public-header";

/** The footer of the public pages: the wordmark, the public links, the trademark notice and the thesis credit. */
export function PublicFooter({ isAuthenticated = false }: Readonly<{ isAuthenticated?: boolean }>) {
  const accountLinks = isAuthenticated
    ? [
        { href: "/dashboard", label: "Dashboard" },
        { href: "/profile", label: "Profile" }
      ]
    : [
        { href: "/login", label: "Login" },
        { href: "/register", label: "Create account" }
      ];

  return (
    <footer className="pb-footer">
      <Link className="pb-brand" href="/">
        DotaOps
      </Link>
      <nav aria-label="Footer" className="pb-footer-nav">
        {[...PUBLIC_LINKS, ...accountLinks].map((link) => (
          <Link href={link.href} key={link.href}>
            {link.label}
          </Link>
        ))}
      </nav>
      <p>
        Dota 2 and its hero art are property of Valve Corporation. DotaOps is not affiliated with or endorsed by Valve.
        Match data comes from OpenDota.
      </p>
      <p>Diploma thesis project, UM FERI, 2026.</p>
    </footer>
  );
}
