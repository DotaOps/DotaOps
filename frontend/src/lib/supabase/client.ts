import { createBrowserClient, parseCookieHeader, serializeCookieHeader } from "@supabase/ssr";
import type { SupabaseClient } from "@supabase/supabase-js";

import { REMEMBER_COOKIE_NAME, sessionCookieOptions } from "./persistence";

let browserClient: SupabaseClient | null = null;

function getSupabaseConfig() {
  const supabaseUrl = process.env.NEXT_PUBLIC_SUPABASE_URL;
  const supabaseKey =
    process.env.NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY ||
    process.env.NEXT_PUBLIC_SUPABASE_ANON_KEY;

  if (!supabaseUrl || !supabaseKey) {
    return null;
  }

  return { supabaseUrl, supabaseKey };
}

export function createClient() {
  const config = getSupabaseConfig();

  if (!config) {
    throw new Error("Missing Supabase frontend environment variables.");
  }

  return createBrowserClient(config.supabaseUrl, config.supabaseKey, {
    cookies: {
      getAll() {
        return typeof document === "undefined"
          ? []
          : parseCookieHeader(document.cookie).map(({ name, value }) => ({ name, value: value ?? "" }));
      },
      setAll(cookies) {
        if (typeof document === "undefined") {
          return;
        }

        const remember = parseCookieHeader(document.cookie)
          .some(({ name, value }) => name === REMEMBER_COOKIE_NAME && value === "1");
        for (const { name, value, options } of cookies) {
          document.cookie = serializeCookieHeader(name, value, sessionCookieOptions(options, remember));
        }
      }
    }
  });
}

export function getSupabaseBrowserClient() {
  const config = getSupabaseConfig();

  if (!config) {
    return null;
  }

  if (!browserClient) {
    browserClient = createClient();
  }

  return browserClient;
}
