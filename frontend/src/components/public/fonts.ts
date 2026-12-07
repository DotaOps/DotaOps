import { Cinzel, Noto_Sans } from "next/font/google";

/** The typefaces of the whole app, from the landing page to the workspace. Both are self-hosted by `next/font`. */

/** Headings: Roman capitals. */
const displayFont = Cinzel({
  display: "swap",
  subsets: ["latin", "latin-ext"],
  variable: "--pb-font-display"
});

/** Body text, labels and buttons. */
const textFont = Noto_Sans({
  display: "swap",
  subsets: ["latin", "latin-ext"],
  variable: "--pb-font-text"
});

/** Put on `<html>` by the root layout: it defines the two font variables that `globals.css` reads. */
export const appFontClasses = `${displayFont.variable} ${textFont.variable}`;
