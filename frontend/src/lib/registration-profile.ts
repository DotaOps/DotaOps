import type { User } from "@supabase/supabase-js";

import { getApiAuthenticated, postApiAuthenticated } from "@/lib/api";
import type { BackendProfileResponse } from "@/lib/profile-mapping";

/** Automatic provisioning always starts at Player. Apply the requested self-service role after sign-in. */
export async function finishRegistrationProfile(
  user: Pick<User, "user_metadata">,
  accessToken: string
) {
  const profile = await getApiAuthenticated<BackendProfileResponse>("/me/profile", accessToken);

  if (user.user_metadata?.desired_role === "organizer" && profile.role === "player") {
    return postApiAuthenticated<BackendProfileResponse>("/me/profile/organizer", {}, accessToken);
  }

  return profile;
}
