import { NextResponse } from "next/server";

import { getDraftHeroes } from "@/lib/draft-heroes";

export const runtime = "nodejs";

export async function GET() {
  try {
    return NextResponse.json(await getDraftHeroes());
  } catch (error) {
    return NextResponse.json(
      {
        message: error instanceof Error ? error.message : "Draft heroes are unavailable."
      },
      { status: 500 }
    );
  }
}
