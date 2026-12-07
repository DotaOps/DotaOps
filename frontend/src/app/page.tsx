import { PublicHomepage } from "@/components/home/public-homepage";
import { getPublicHomepageData } from "@/lib/homepage-data";
import { getServerProfile } from "@/lib/server-session";
import { REMEMBER_COOKIE_NAME } from "@/lib/supabase/persistence";
import { cookies } from "next/headers";
import { redirect } from "next/navigation";

export default async function Home() {
  const [profile, cookieStore] = await Promise.all([getServerProfile(), cookies()]);
  const shouldRememberSession = cookieStore.get(REMEMBER_COOKIE_NAME)?.value === "1";

  if (profile && shouldRememberSession) {
    redirect("/dashboard");
  }

  const homepageData = await getPublicHomepageData();

  return (
    <PublicHomepage
      avatarUrl={profile?.avatarUrl ?? null}
      displayName={profile?.displayName || profile?.nickname || "Profile"}
      homepageData={homepageData}
      isAuthenticated={Boolean(profile)}
    />
  );
}
