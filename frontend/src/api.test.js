import { afterEach, describe, expect, it, vi } from "vitest";
import { apiFetch } from "./api";

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("apiFetch", () => {
  it("adds a CSRF token to write requests", async () => {
    vi.stubGlobal("document", { cookie: "" });
    const fetchMock = vi.fn(async (url) => {
      if (url === "/api/auth/csrf") {
        document.cookie = "XSRF-TOKEN=csrf-token";
        return new Response(JSON.stringify({ token: "csrf-token" }), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        });
      }
      return new Response(null, { status: 204 });
    });
    vi.stubGlobal("fetch", fetchMock);

    await apiFetch("/api/missions", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ droneId: "DRONE-001" }),
    });

    expect(fetchMock).toHaveBeenCalledTimes(2);
    const [url, options] = fetchMock.mock.calls[1];
    expect(url).toBe("/api/missions");
    expect(options.headers.get("X-XSRF-TOKEN")).toBe("csrf-token");
    expect(options.headers.get("Content-Type")).toBe("application/json");
    expect(options.credentials).toBe("same-origin");
  });

  it("does not submit a write when the CSRF token request fails", async () => {
    vi.stubGlobal("document", { cookie: "" });
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(null, { status: 503 })
    );
    vi.stubGlobal("fetch", fetchMock);

    await expect(apiFetch("/api/missions", { method: "POST" }))
      .rejects.toThrow("Unable to obtain CSRF token (503)");
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});
