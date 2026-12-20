import { NextResponse, type NextRequest } from "next/server";

import { finishRegistrationProfile } from "@/lib/registration-profile";
import { getSupabaseServerClient } from "@/lib/supabase/server";

function redirectToLogin(status: "confirmed" | "failed" | "profile") {
  return new NextResponse(null, {
    headers: {
      "Cache-Control": "no-store",
      "Location": `/login?emailConfirmation=${status}`,
      "Referrer-Policy": "no-referrer"
    },
    status: 303
  });
}

export async function GET(request: NextRequest) {
  const supabase = await getSupabaseServerClient();
  const { searchParams } = request.nextUrl;
  const code = searchParams.get("code");
  const tokenHash = searchParams.get("token_hash");
  const type = searchParams.get("type");

  if (!supabase) {
    return redirectToLogin("failed");
  }

  let result;
  if (code) {
    result = await supabase.auth.exchangeCodeForSession(code);
  } else if (tokenHash && (type === "signup" || type === "email")) {
    result = await supabase.auth.verifyOtp({ token_hash: tokenHash, type });
  } else {
    return redirectToLogin("failed");
  }

  if (result?.error || !result?.data.session || !result.data.user) {
    return redirectToLogin("failed");
  }

  try {
    await finishRegistrationProfile(result.data.user, result.data.session.access_token);
    return redirectToLogin("confirmed");
  } catch {
    // The verified user can retry profile setup at the next email sign-in.
    await supabase.auth.signOut({ scope: "local" });
    return redirectToLogin("profile");
  }
}
