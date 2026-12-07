"use client";

import { useEffect } from "react";

/**
 * The home page's motion that follows the scroll position. The markup opts in:
 *
 * - `data-scroll-scene` on a section: the marked elements inside it move while the section crosses the viewport, from
 *   minus their distance to plus it (GSAP ScrollTrigger). The value `top` is for the section the page opens on: it
 *   starts at rest and moves as it leaves.
 * - `data-scroll-x` / `data-scroll-y` on an element inside a scene: the distance, in percent of the element's own size.
 * - `data-scroll-boost` on an element with a CSS animation: the animation runs faster while the page is scrolling and
 *   eases back to its own pace when the scrolling stops.
 * - `data-scroll-fade` on a title: it waits faded out below its place and comes in when it scrolls into view, and
 *   goes back to waiting when the page scrolls back above it (classes `lp-fade` and `is-in`, styled in home.css).
 *
 * GSAP loads after the page is interactive, and nothing moves or fades for a visitor who asked for reduced motion.
 */
export function ScrollMotion() {
  useEffect(() => {
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      return;
    }

    const stopFading = fadeInOnScroll();
    const stopBoosting = boostOnScroll();
    let cancelled = false;
    let revert: (() => void) | null = null;

    void Promise.all([import("gsap"), import("gsap/ScrollTrigger")]).then(([{ gsap }, { ScrollTrigger }]) => {
      if (cancelled) {
        return;
      }

      gsap.registerPlugin(ScrollTrigger);

      const context = gsap.context(() => {
        for (const scene of gsap.utils.toArray<HTMLElement>("[data-scroll-scene]")) {
          const opensThePage = scene.dataset.scrollScene === "top";

          for (const element of scene.querySelectorAll<HTMLElement>("[data-scroll-x], [data-scroll-y]")) {
            const x = Number(element.dataset.scrollX ?? 0);
            const y = Number(element.dataset.scrollY ?? 0);

            gsap.fromTo(
              element,
              opensThePage ? { xPercent: 0, yPercent: 0 } : { xPercent: -x, yPercent: -y },
              {
                ease: "none",
                scrollTrigger: {
                  end: "bottom top",
                  scrub: 0.5,
                  start: opensThePage ? "top top" : "top bottom",
                  trigger: scene
                },
                xPercent: x,
                yPercent: y
              }
            );
          }
        }
      });

      revert = () => context.revert();
    });

    return () => {
      cancelled = true;
      revert?.();
      stopFading();
      stopBoosting();
    };
  }, []);

  return null;
}

// How much faster a boosted animation runs per pixel scrolled, the most it may run, and what is left of the extra
// speed after each frame.
const BOOST_PER_PIXEL = 0.25;
const MAX_BOOST_RATE = 14;
const BOOST_DECAY = 0.94;

/** Speeds up the `data-scroll-boost` animations while the page scrolls; returns the function that stops doing so. */
function boostOnScroll() {
  const elements = [...document.querySelectorAll<HTMLElement>("[data-scroll-boost]")];
  let lastY = window.scrollY;
  let extra = 0;
  let frame = 0;

  const setRate = (rate: number) => {
    for (const element of elements) {
      for (const animation of element.getAnimations()) {
        animation.playbackRate = rate;
      }
    }
  };

  const step = () => {
    extra *= BOOST_DECAY;

    if (extra < 0.05) {
      extra = 0;
    }

    setRate(1 + extra);
    frame = extra > 0 ? requestAnimationFrame(step) : 0;
  };

  const onScroll = () => {
    const moved = Math.abs(window.scrollY - lastY);
    lastY = window.scrollY;
    extra = Math.min(Math.max(extra, moved * BOOST_PER_PIXEL), MAX_BOOST_RATE - 1);

    if (frame === 0 && extra > 0) {
      frame = requestAnimationFrame(step);
    }
  };

  window.addEventListener("scroll", onScroll, { passive: true });

  return () => {
    window.removeEventListener("scroll", onScroll);
    cancelAnimationFrame(frame);
    setRate(1);
  };
}

// A title comes in once its top is this far above the bottom edge of the viewport.
const FADE_IN_MARGIN = "0px 0px -12% 0px";

/** Takes hold of the `data-scroll-fade` elements below the first screen; returns the function that lets go of them. */
function fadeInOnScroll() {
  const observer = new IntersectionObserver(
    (entries) => {
      for (const entry of entries) {
        // In view, or already scrolled past: shown. Still below the viewport: waiting.
        entry.target.classList.toggle("is-in", entry.isIntersecting || entry.boundingClientRect.top < 0);
      }
    },
    { rootMargin: FADE_IN_MARGIN }
  );
  const held: HTMLElement[] = [];

  for (const element of document.querySelectorAll<HTMLElement>("[data-scroll-fade]")) {
    // What is on screen when the page opens stays as it is: hiding it now would make it blink.
    if (element.getBoundingClientRect().top >= window.innerHeight) {
      element.classList.add("lp-fade");
      observer.observe(element);
      held.push(element);
    }
  }

  return () => {
    observer.disconnect();

    for (const element of held) {
      element.classList.remove("lp-fade", "is-in");
    }
  };
}
