import type { Metadata } from "next";

import { DiscordCallback } from "@/components/profile/discord-callback";

export const metadata: Metadata = {
  robots: { index: false },
  title: "Connecting Discord · DotaOps"
};

/** Where Discord returns the browser after its consent page; the address is registered with the Discord app. */
export default function DiscordCallbackPage() {
  return <DiscordCallback />;
}
