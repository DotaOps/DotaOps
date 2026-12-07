import type { CookieOptions } from "@supabase/ssr";

export const REMEMBER_COOKIE_NAME = "dotaops_remember";

export function sessionCookieOptions(options: CookieOptions, remember: boolean): CookieOptions {
  if (remember || (options.maxAge !== undefined && options.maxAge <= 0)) {
    return options;
  }

  return { ...options, expires: undefined, maxAge: undefined };
}
