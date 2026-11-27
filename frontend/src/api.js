function readCookie(name) {
  if (typeof document === "undefined" || !document.cookie) return null;
  const prefix = `${name}=`;
  const cookie = document.cookie
    .split(";")
    .map((item) => item.trim())
    .find((item) => item.startsWith(prefix));

  return cookie ? decodeURIComponent(cookie.slice(prefix.length)) : null;
}

export async function apiFetch(url, options = {}) {
  const method = (options.method || "GET").toUpperCase();
  const headers = new Headers(options.headers || {});

  if (!["GET", "HEAD", "OPTIONS", "TRACE"].includes(method)) {
    let csrfToken = readCookie("XSRF-TOKEN");
    if (!csrfToken) {
      const response = await fetch("/api/auth/csrf", {
        credentials: "same-origin",
      });
      if (!response.ok) {
        throw new Error(`Unable to obtain CSRF token (${response.status})`);
      }

      const payload = await response.json().catch(() => ({}));
      csrfToken = readCookie("XSRF-TOKEN") || payload?.token;
    }

    if (!csrfToken) {
      throw new Error("The server did not provide a CSRF token.");
    }
    headers.set("X-XSRF-TOKEN", csrfToken);
  }

  return fetch(url, {
    ...options,
    headers,
    credentials: "same-origin",
  });
}
