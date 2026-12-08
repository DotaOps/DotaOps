import type { Metadata } from "next";

import { AppShell } from "@/components/app-shell";
import { ErrorReporter } from "@/components/error-reporter";
import { appFontClasses } from "@/components/public/fonts";
import { TooltipLayer } from "@/components/ui/tooltip-layer";
import { getServerProfile } from "@/lib/server-session";

import "./globals.css";
import "../styles/ui.css";

export const metadata: Metadata = {
  title: "DotaOps",
  description: "Frontend for organizing Dota 2 tournaments and match analytics."
};

export default async function RootLayout({
  children
}: Readonly<{
  children: React.ReactNode;
}>) {
  // Read once per full page load; client-side navigation keeps the layout and this profile.
  const profile = await getServerProfile();

  return (
    <html className={appFontClasses} lang="en">
      <body>
        <AppShell initialProfile={profile}>{children}</AppShell>
        <TooltipLayer />
        <ErrorReporter />
      </body>
    </html>
  );
}
