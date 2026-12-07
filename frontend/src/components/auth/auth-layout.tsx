import type { ReactNode } from "react";

import { publicFontClasses } from "@/components/public/fonts";
import { PublicFooter } from "@/components/public/public-footer";
import { PublicHeader } from "@/components/public/public-header";

import "@/components/public/public.css";
import "./auth.css";

/** The login and register pages: the public header and footer around the form. */
export function AuthLayout({
  children,
  mode
}: Readonly<{
  children: ReactNode;
  mode: "login" | "register";
}>) {
  return (
    <div className={`pb-page ${publicFontClasses}`}>
      <PublicHeader current={mode} />
      {children}
      <PublicFooter />
    </div>
  );
}
