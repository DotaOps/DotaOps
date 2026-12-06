import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  experimental: {
    // Keep visited pages in the client router cache for 5 minutes, so going back to a page is
    // instant. Any mutation calls router.refresh(), which bypasses this cache.
    staleTimes: {
      dynamic: 300,
      static: 300
    }
  }
};

export default nextConfig;
