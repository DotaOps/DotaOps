import { Cinzel, Noto_Sans } from "next/font/google";

/**
 * The typefaces of the public pages (home, login, register). Both are self-hosted by `next/font`; the workspace keeps
 * its own font stack.
 */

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

/** Put on the page's root element: it defines the two font variables that `public.css` reads. */
export const publicFontClasses = `${displayFont.variable} ${textFont.variable}`;
